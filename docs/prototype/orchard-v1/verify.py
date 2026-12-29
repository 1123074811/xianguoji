from pathlib import Path
from playwright.sync_api import sync_playwright
import sys,json
root=Path(__file__).resolve().parent
p=root/'index.html'
save=Path(sys.argv[1]);save.mkdir(exist_ok=True,parents=True)
log=[]
with sync_playwright() as w:
 b=w.chromium.launch()
 t=b.new_page(viewport={'width':1400,'height':1000},reduced_motion='reduce')
 t.set_default_timeout(3000)
 errors=[];requests=[]
 t.on('pageerror',lambda x:errors.append(str(x)[:120]))
 t.on('request',lambda r:requests.append(r.url[:48]) if r.url.startswith('http') else None)
 def snap(f):
  t.wait_for_timeout(250)
  t.screenshot(path=save/(f+'.png'))
 def click(act,k=0):
  t.locator('.frame').nth(k).locator(f'button[data-a="{act}"]').first.click()
 def check(text,k=0):
  assert text in t.locator('.frame').nth(k).inner_text().replace('\n',''),(text,t.locator('.frame').nth(k).inner_text()[:500])
 def scene(n):
  t.locator('header').locator(f'[data-a="scene:{n}"]').click()
 def size(width,height):
  t.set_viewport_size({'width':width,'height':height});t.reload();t.wait_for_timeout(180)
 def bounds():
  assert t.evaluate("document.documentElement.scrollWidth<=innerWidth+1&&[...document.querySelectorAll('.scroll,.foot,.tabbar,.bar')].every(a=>a.scrollWidth<=a.clientWidth+1)"),t.evaluate("[...document.querySelectorAll('.scroll,.foot,.tabbar,.bar')].map(a=>[a.className,a.scrollWidth,a.clientWidth])")
 t.goto(p.as_uri())
 snap('preview');bounds()
 scene(1);snap('board-1');bounds()
 scene(2);snap('board-2');bounds()
 scene(0);click('quick:1');check('109.70',2)
 log.append('Desktop 1400x1000: 3 scenes, linked bag total 109.70')
 size(393,852);snap('home');bounds()
 click('search');t.locator('input').fill('丹东');assert t.locator('.product').count()==1
 click('detail:1');click('like');click('spec:1');click('qty:1');click('add');click('bag');check('187.80')
 click('edit:2:-1');check('128.80');click('coupons');click('claim:1');click('back');check('118.80')
 click('checkout');click('deliver:1');click('address');click('addr:0');check('118.80');click('pay');check('配送中')
 click('progress');check('已完成');click('refund');click('reason:0');snap('refund');click('submitRefund');check('售后审核中');snap('review')
 click('progress');check('已退款');click('orders');click('me');click('catalog:4');check('丹东99草莓')
 log.append('Mobile: search, favorite, switch SKU, 2 x 59 + 69.80 = 187.80, minus one and 10 coupon = 118.80, delivery, receive, full refund')
 size(393,852);click('detail:0');click('buy');click('deliver:1');assert t.locator('[data-a=pay]').is_disabled()
 click('deliver:0');click('stores');click('store:1');click('pay');check('备货中');click('progress');check('待自提');check('滨江分点')
 assert len(t.locator('.code strong').inner_text().replace(' ',''))==6
 snap('pickup');click('chat');click('say:查订单');check('19.90');click('say:找店员');check('申请人工客服');snap('chat');click('say:暂时不用');check('继续为你解答')
 click('say:找店员');t.locator('.form input').fill('好');t.locator('.form button').click();check('等待人工接待');click('back');click('progress');check('已完成')
 log.append('Mobile: 19.90 minimum delivery block, pickup switch, mock ready, 6-digit code, contextual chat, decline, confirm by text, queue, redeem')
 for width,height in [(320,695),(360,800),(393,852),(430,932),(768,1024),(1280,800)]:
  size(width,height);bounds()
  if width<761:
   for act in ['detail:1','bag','checkout','back','orders','order:0','chat','back','orders','me','coupons']:
    click(act);bounds()
  log.append(f'{width}x{height} horizontal bounds OK')
 assert not errors and not requests,(errors,requests)
 log.append('No uncaught browser exceptions or HTTP requests')
 print(json.dumps(log,ensure_ascii=False))
 (save/'checks.json').write_text(json.dumps(log,ensure_ascii=False,indent=2),encoding='utf8')
 b.close()