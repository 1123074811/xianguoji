"""Run in a new evidence directory. Only the isolated demo page is exercised."""
from pathlib import Path
import sys,json
from playwright.sync_api import sync_playwright
p=Path(__file__).resolve().parent
save=Path(sys.argv[1]); save.mkdir(parents=True,exist_ok=False)
url=sys.argv[2] if len(sys.argv)>2 else (p/'index.html').as_uri()
errors=[];other=[];results=[]
with sync_playwright() as w:
 b=w.chromium.launch()
 t=b.new_page(viewport={'width':1330,'height':1020},reduced_motion='reduce')
 t.set_default_timeout(2400)
 t.on('pageerror',lambda e:errors.append(str(e)[:100]))
 t.on('request',lambda r:other.append(r.url[:40]) if r.url.startswith('http') and r.url!=url else None)
 response=t.goto(url)
 if url.startswith('http'):assert response.status==200 and response.body()==(p/'index.html').read_bytes()
 def ok(msg):
  assert not errors,errors
  results.append(msg);print(msg,flush=True)
 def snap(name):
  t.wait_for_timeout(120)
  t.screenshot(path=save/(name+'.png'))
 def fresh():
  t.evaluate('localStorage.clear()');t.reload()
 def btn(a):
  return t.locator('main button[data-a="'+a+'"]').first
 def c(*acts):
  for a in acts:btn(a).click()
 def see(s):
  assert s in t.locator('main').inner_text().replace('\n',''),(s,t.locator('main').inner_text()[:400])
 def check(js):
  assert t.evaluate(js),js
 def bounds():
  faults=t.evaluate("""[...document.querySelectorAll('.screen,.scroll,.top,.foot,nav,.tile,.seg')].filter(x=>x.scrollWidth>x.clientWidth+1).map(x=>[x.className,x.innerText.slice(0,24),x.scrollWidth-x.clientWidth])""")
  assert not faults,faults
 try:
  for i in range(6):
   t.locator('header [data-a="scene:'+str(i)+'"]').click()
   bounds();snap('board'+str(i))
  ok('Six desktop scenes at 1330x1020')
  t.set_viewport_size({'width':393,'height':852});fresh();snap('home')
  c('me');snap('me');c('settings','notifications','toggle:alert');t.reload();c('me','settings','notifications')
  check("!D.prefs.alert");c('toggle:alert','back','account','devices','kick');see('未登录其他设备')
  c('back','phone','sms');t.locator('main input').fill(t.evaluate('views[0].sms'));c('bind');see('0002')
  c('back','privacy','toggle:auth','withdraw','confirm:withdraw');see('登录体验账号')
  c('terms','back','privacytext','back','agree','sign');check("!D.prefs.auth && !D.prefs.foot")
  c('me','settings','account','close','confirm:close');see('登录体验账号')
  fresh();c('detail:4','back','me','settings');see('3 B');c('clearcache');see('0 B')
  ok('Preferences persist, other device signed out, simulated SMS rebind, terms, consent withdrawal, closure, 3 -> 0 bytes')
  fresh();c('alerts','watch:2','watch:10','lower','restock');snap('subscriptions');c('messages','filter:3');see('降价了');see('到货了');snap('messages')
  c('read:0');see('智利车厘子');c('messages','allread');check('unread()===0')
  c('back','bag');see('价格已变更');assert btn('checkout').is_disabled()
  c('accept:0','lab','off','back','clearbad');check("D.bag.length===1 && sum(D.bag)===3890")
  ok('SKU alerts, deep links, read state, price acceptance and delisted item removal')
  fresh();c('points','redeem:0');see('467 积分');c('coupons');see('5 元无门槛券');check('growth()===567')
  ok('100 points redeemed for a coupon, growth unchanged')
  fresh();c('bag','bagqty:0:1','lab','low','back');see('库存不足');assert btn('checkout').is_disabled()
  c('accept:0','lab','restore','back','checkout','submit','back','cancel');see('已取消')
  check("stock(2)===101 && coupons().length===3")
  ok('Low inventory correction and unpaid cancellation')
  fresh();t.context.tracing.start(screenshots=True,snapshots=True)
  c('bag','checkout','ship:1','address','addr:2');assert btn('submit').is_disabled();see('超出配送范围')
  c('address','addr:0','slot:1');see('59.80')
  t.evaluate("let submitButton=document.querySelector('[data-a=submit]'); submitButton.click(); submitButton.click()")
  check("D.orders.length===4 && D.orders[0].paid===5980 && stock(2)===100 && coupons().length===2")
  c('timeout');see('支付超时');check("stock(2)===101 && coupons().length===3")
  c('again','ship:1','submit','failure','pay','ready','issue');snap('exception');c('recover','finish')
  check("growth()===626 && level()===2 && stock(2)===100")
  c('write:1005','stars:4')
  t.locator('textarea').fill('草莓酸甜，香气很足')
  t.locator('input[type=file]').set_input_files(str(save/'home.png'));c('publish','follow:0')
  t.locator('textarea').fill('冷藏后口感也很好');c('publishExtra','reply:0','reviews:1');see('商家回复');snap('review')
  ok('Out-of-zone block, 69.80 - 10 = 59.80, repeated click, timeout releases stock and coupon, retry, redelivery, growth 567 -> 626, photo/review/follow-up/reply')
  t.context.tracing.stop(path=save/'delivery.zip')
  fresh();c('bag','checkout','submit','pay','ready','late','recover','finish');see('已完成')
  c('finance','invoice:1004','issuebill','issuebill');see('已开具')
  ok('Pickup delay, reschedule, verification, statement and invoice')
  fresh();c('orders','order:1003','refund:1003','reason:0')
  t.locator('input[type=file]').set_input_files(str(save/'home.png'))
  c('claim','reject','appeal','approve');see('已退款');check("growth()===508 && D.orders[0].refunded===5900");snap('refunded')
  c('orders','order:1002','refund:1002','fullsel:1','claim','approve');check("D.orders[1].refunded===19800")
  ok('Photo claim, rejection, appeal, 59 partial refund, growth 567 -> 508, separate 198 full refund')
  fresh();c('chat','talk:查订单','talk:申请人工','queue');see('正在排队');c('ticket')
  t.locator('textarea').fill('请求协助查询自提时间');c('create','handle:0','rate:0:满意');see('评价 · 满意')
  t.reload();c('chat');see('#1003');c('talk:申请人工','queue','join','endstaff','rate:1:满意');see('人工会话');ok('Assistant request, queue, ticket, service rating, history')
  for i in range(4):
   fresh();c('me','lab','error:'+str(i),'retry' if i!=3 else 'catalog')
   if i!=3:t.wait_for_timeout(450);see('今日鲜选')
   bounds()
  ok('Four recovery states')
  for width,height in [(320,695),(360,800),(393,852),(430,932),(768,1024),(1280,800)]:
   t.set_viewport_size({'width':width,'height':height});fresh();bounds()
   if width<801:
    for a in ['detail:1','bag','checkout','back','orders','order:1003','refund:1003','back','chat:1003','back','back','me','settings','account']:
     c(a);bounds()
   ok(str(width)+'x'+str(height)+' horizontal bounds')
  assert not other,other
  ok('No uncaught errors or external HTTP calls')
  (save/'checks.json').write_text(json.dumps({'url':url if url.startswith('http') else 'offline','browser':b.version,'checks':results},indent=2),encoding='utf8')
 except:
  print(errors);snap('failure');raise
 finally:b.close()
