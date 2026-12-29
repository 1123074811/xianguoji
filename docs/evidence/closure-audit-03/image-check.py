from playwright.sync_api import sync_playwright
from pathlib import Path
import sys,json
out=Path(__file__).parent/sys.argv[1]
out.mkdir(exist_ok=False)
with sync_playwright() as p:
    b=p.chromium.launch()
    t=b.new_page(viewport={'width':393,'height':852})
    t.set_default_timeout(7000)
    t.goto('http://127.0.0.1:5173/#/pages/category/category')
    t.wait_for_load_state('networkidle')
    t.get_by_text('精品礼盒',exact=True).first.click()
    t.get_by_text('精品水果礼盒',exact=True).wait_for()
    t.wait_for_load_state('networkidle')
    checks=[]
    for i in [1,5,10]:
        t.wait_for_timeout(i*1000)
        t.screenshot(path=out/f'gift-{i}.png')
        checks.append(t.locator('.goods-card').first.evaluate('''c=>({title:c.querySelector('.goods-name').innerText,image:!!c.querySelector('uni-image'),width:c.querySelector('img')?.naturalWidth||0,background:!![...c.querySelectorAll('*')].find(e=>getComputedStyle(e).backgroundImage.includes('url(')&&!e.closest('.add-btn'))})'''))
    print(checks)
    (out/'image.json').write_text(json.dumps(checks,ensure_ascii=False,indent=2),'utf8')
    b.close()
