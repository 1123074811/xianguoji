from playwright.sync_api import sync_playwright
from pathlib import Path
import sys
out=Path(__file__).parent/sys.argv[1]
out.mkdir(exist_ok=False)
with sync_playwright() as p:
    b=p.chromium.launch()
    for w,h in [(393,852),(320,640)]:
        page=b.new_page(viewport={'width':w,'height':h})
        page.goto('http://127.0.0.1:5173/#/pages/category/category')
        page.wait_for_load_state('networkidle')
        page.screenshot(path=out/f'category-{w}.png')
        assert page.locator('.goods-card').count()>0
        assert page.evaluate('()=>document.body.scrollWidth')<=w
        assert page.locator('.goods-card').evaluate_all('(els)=>new Set(els.map(el=>el.clientHeight)).size')==1
        print(page.locator('.goods-card').count(),page.evaluate('()=>document.body.scrollWidth'))
        page.close()
    b.close()
