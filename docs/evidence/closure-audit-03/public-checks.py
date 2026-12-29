import json,sys,time
from pathlib import Path
from playwright.sync_api import sync_playwright
out=Path(__file__).parent/sys.argv[1]
out.mkdir(exist_ok=False)
app='http://127.0.0.1:5173/#/pages/category/category'
results={}
with sync_playwright() as pw:
    b=pw.chromium.launch()
    seller=b.new_page(viewport={'width':1366,'height':900})
    for page in ['login','forgot-password']:
        seller.goto('http://127.0.0.1:5174/'+page)
        seller.wait_for_load_state('networkidle')
        dead=[]
        for link in seller.locator('a:not([href])').all():
            label=link.inner_text().strip()
            if label not in ['系统反馈','申请商户入驻','隐私政策','服务条款']:continue
            before=(seller.url,len(seller.context.pages),seller.locator('body').inner_text())
            link.click()
            seller.wait_for_timeout(300)
            after=(seller.url,len(seller.context.pages),seller.locator('body').inner_text())
            if before==after:dead.append(label)
        results[page]=dead
        seller.screenshot(path=out/(page+'.png'),clip={'x':690,'y':580,'width':670,'height':320})
    t=b.new_page(viewport={'width':393,'height':852})
    t.set_default_timeout(6000)
    t.goto(app)
    t.wait_for_load_state('networkidle')
    cats=t.locator('.sidebar-item')
    def inspect(label):
        t.wait_for_timeout(1300)
        t.screenshot(path=out/(label+'.png'))
        results[label]=dict(images=t.locator('.goods-card img').evaluate_all('els=>els.map(e=>[e.complete,e.naturalWidth])'),active=t.locator('.sidebar-item.active').inner_text(),goods=t.locator('.goods-name').all_inner_texts())
    for n in [1,2,0]:
        cats.nth(n).click()
        t.wait_for_load_state('networkidle')
        inspect('category'+str(n))
    def delay(route):
        res=route.fetch()
        time.sleep(.95)
        route.fulfill(response=res)
    t.route('**/api/pub/product/page*',delay)
    with t.expect_request('**/api/pub/product/page*'):
        cats.nth(1).click()
    cats.nth(2).click()
    t.wait_for_timeout(1900)
    inspect('fast-switch')
    t.unroute('**/api/pub/product/page*',delay)
    t.goto('http://127.0.0.1:5173/#/pages/index/index')
    t.wait_for_load_state('networkidle')
    t.wait_for_timeout(1500)
    results['images']=t.locator('.goods-card').evaluate_all('''els=>els.map(card=>({title:card.querySelector('.goods-name').innerText,pixels:card.querySelector('img')?.naturalWidth,art:!!card.querySelector('.orchard-img')}))''')
    print(results)
    (out/'results.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),'utf8')
    b.close()
