from pathlib import Path
from playwright.sync_api import sync_playwright
import json,sys
base='http://127.0.0.1:5173'
out=Path(__file__).parent/sys.argv[1]
out.mkdir()
with sync_playwright() as pw:
    browser=pw.chromium.launch(channel='msedge' if 'Edge' in sys.argv[1] else 'chromium')
    page=browser.new_page(viewport={'width':int(sys.argv[2]) if len(sys.argv)>2 else 393,'height':852},has_touch=True,is_mobile=True)
    errors=[]
    page.on('pageerror',lambda exc:errors.append(str(exc)[:120]))
    page.on('console',lambda msg:errors.append(msg.text[:120]) if msg.type=='error' else None)
    page.on('frameattached', lambda frame:errors.append('frame attached'))
    response=page.goto(base+'/#/pages/index/index',wait_until='networkidle')
    page.locator('.goods-card').first.wait_for()
    page.wait_for_timeout(650)
    page.screenshot(path=out/'home.png')
    page.locator('.goods-card').first.scroll_into_view_if_needed()
    page.screenshot(path=out/'cards.png')
    data={'viewport':page.viewport_size,'framingPolicy':response.headers.get('x-frame-options'),'browser':browser.version,'shortcuts':page.locator('.links').inner_text(),'frames':len(page.frames)-1,
          'iframes':page.locator('iframe').count(),'errors':errors,'groupCards':page.locator('.group-buy-card').count(),
          'mainAssetReportedInScreenshot':page.evaluate("performance.getEntriesByType('resource').some(e=>e.name.includes('main.7ee886d8.js'))")}
    page.locator('.goods-card .add-btn' if sys.argv[1].startswith('before') else '.goods-card .select-buy').first.tap()
    page.wait_for_timeout(1100)
    data['afterAdd']=page.url.split('#')[-1]
    if not sys.argv[1].startswith('before'):
        assert page.locator('.quick-sheet').is_visible()
        page.screenshot(path=out/'sku.png')
        page.locator('.quick-close').tap()
        page.locator('.links').scroll_into_view_if_needed()
        page.locator('.links').get_by_text('限时拼团').tap()
        page.wait_for_load_state('networkidle')
        page.wait_for_timeout(850)
        assert 'pagesC/group-buy/index' in page.url
        data['groupPage']=page.url.split('#')[-1]
        page.screenshot(path=out/'groups.png')
        assert not errors and not data['mainAssetReportedInScreenshot']
    print(data)
    (out/'result.json').write_text(json.dumps(data,ensure_ascii=False,indent=2),'utf8')
    browser.close()
