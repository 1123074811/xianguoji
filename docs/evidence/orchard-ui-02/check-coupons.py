from playwright.sync_api import sync_playwright
from pathlib import Path
import json,sys
out=Path(__file__).parent/sys.argv[1]
out.mkdir(exist_ok=False)
root='http://127.0.0.1:5173/#/'
with sync_playwright() as p:
    b=p.chromium.launch(args=['--disable-features=OverlayScrollbar'])
    stats=[]
    for w,h in [(393,852),(320,640),(360,800),(430,932)]:
        t=b.new_page(viewport={'width':w,'height':h},has_touch=True)
        t.set_default_timeout(6500)
        t.goto(root+'pages/index/index')
        t.wait_for_load_state('networkidle')
        ticket=t.locator('.claim-ticket').first
        ticket.wait_for()
        action=ticket.bounding_box()
        assert action['height']+action['y']<=t.locator('.tab-bar').bounding_box()['y']
        x=t.locator('.claim-ticket .validity').first
        assert x.evaluate('n=>n.scrollWidth<=n.clientWidth+1')
        t.mouse.move(w/2,action['y']+15)
        t.mouse.wheel(2000,0)
        t.wait_for_timeout(450)
        dx=t.evaluate("()=>Math.max(...Array.from(document.querySelectorAll('*'),n=>n.scrollLeft))")
        assert dx>0
        t.get_by_text('全部优惠券',exact=True).tap()
        t.wait_for_url('**/coupons/index**')
        t.wait_for_load_state('networkidle')
        t.wait_for_timeout(350)
        t.screenshot(path=out/f'available-{w}.png')
        cards=t.locator('.coupon-card')
        assert cards.count()>0
        first=cards.first.bounding_box()
        assert first['width'] < w and first['x']>0
        stats.append(dict(width=w,available=cards.count(),scrollLeft=dx,first=first))
        assert first['height']>0
        assert t.evaluate('()=>document.body.scrollWidth')<=w
        cards.first.get_by_text('领取',exact=True).tap()
        t.wait_for_url('**/pages/login/login**')
        t.close()
    b.close()
    print(stats)
    (out/'coupon.json').write_text(json.dumps(stats,indent=2),'utf8')
