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
        results[page]=[]
        assert seller.get_by_text('申请商户入驻',exact=True).count()==0
        for label in ['隐私政策','服务条款','系统反馈']:
            seller.get_by_text(label,exact=True).first.click()
            dialog=seller.locator('dialog[open]')
            dialog.wait_for(timeout=5000)
            assert dialog.locator('h2').inner_text()==label and len(dialog.locator('p').inner_text())>18
            results[page].append(label)
            if label=='隐私政策':dialog.screenshot(path=out/(page+'.png'))
            dialog.get_by_text('关闭',exact=True).click()
    t=b.new_page(viewport={'width':393,'height':852})
    t.set_default_timeout(6000)
    t.goto(app)
    t.wait_for_load_state('networkidle')
    cats=t.locator('.sidebar-item')
    def inspect(label):
        t.wait_for_timeout(4000)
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
    assert results['category2']['goods'] and results['category2']['goods']==results['fast-switch']['goods']
    print(results)
    (out/'results.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),'utf8')
    b.close()
