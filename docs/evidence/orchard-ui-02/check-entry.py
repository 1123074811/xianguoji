from playwright.sync_api import sync_playwright
from pathlib import Path
import json,sys
out=Path(__file__).parent/sys.argv[1]
out.mkdir(exist_ok=False)
root='http://127.0.0.1:5173/#/pages/index/index'
with sync_playwright() as p:
    b=p.chromium.launch()
    steps=[]
    for selector,route,target in [
        ('.claim-ticket .terms','coupons/index','.coupon-card'),
        ('.claim-ticket .claim','login/login',None),
        ('.goods-card .goods-name','goods-detail/index','.goods-title'),
        ('.goods-card .add-btn','login/login',None),
        ('.links > uni-view','login/login',None),
        ('.section-header .more-btn','coupons/index','.coupon-card'),
    ]:
        t=b.new_page(viewport={'width':393,'height':852},has_touch=True)
        t.set_default_timeout(7000)
        requests=[]
        t.on('request',lambda req:requests.append(req.method) if '/receive' in req.url else None)
        t.goto(root)
        t.locator(selector).first.tap()
        t.wait_for_url('**/'+route+'**')
        if target: t.locator(target).first.wait_for()
        assert not requests
        steps.append(dict(tap=selector,route=route,receiveRequests=len(requests)))
        t.close()
    b.close()
    print(steps)
    (out/'actions.json').write_text(json.dumps(steps,indent=2),'utf8')
