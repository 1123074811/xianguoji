"""Only browser-local overrides. No changes to Docker data."""
import sys,json
from pathlib import Path
from playwright.sync_api import sync_playwright

out=Path(__file__).parent/sys.argv[1]
out.mkdir()
with sync_playwright() as pw:
    browser=pw.chromium.launch(channel='msedge')
    page=browser.new_page(viewport={'width':320,'height':852},is_mobile=True,has_touch=True)
    page.set_default_timeout(9000)
    calls=[]
    errors=[]
    page.on('pageerror',lambda err:errors.append(str(err)[:100]))
    def reviews(route):
        calls.append(1)
        res=route.fetch()
        body=res.json()
        if len(calls)==1:
            body['code']=500
            body['msg']='模拟评价加载失败'
        else:
            a,b,c=body['data']['list']
            a.update(userName='测试超长昵称'*9, userAvatar='/test-missing-avatar.png',
                     content='LongText'*28, merchantReply='回复'*60)
            b.update(userName='不应显示',userAvatar='/test-secret.png',isAnonymous=1)
        route.fulfill(response=res,json=body)
    page.route('**/api/pub/review/product/3?*',reviews)
    page.route('**/test-missing-avatar.png',lambda r:r.fulfill(status=200,content_type='image/png',body=b'invalid'))
    page.goto('http://127.0.0.1:5173/#/pagesA/goods-detail/index?id=3',wait_until='networkidle')
    button=page.get_by_text('评价加载失败，点击重试')
    button.scroll_into_view_if_needed()
    page.wait_for_timeout(2000)
    page.screenshot(path=out/'retry.png')
    button.tap()
    card=page.locator('.review-card').first
    card.wait_for()
    card.evaluate("el=>el.scrollIntoView({block:'start'})")
    page.wait_for_load_state('networkidle')
    page.wait_for_timeout(400)
    page.screenshot(path=out/'fallback.png')
    assert len(calls)==2 and not errors
    assert card.locator('.avatar').inner_text().strip()=='测'
    assert card.locator('.avatar-img').evaluate('el=>getComputedStyle(el).opacity')=='0'
    assert page.locator('.review-card').nth(1).locator('.username').inner_text()=='匿名用户'
    assert page.locator('.review-card').nth(1).locator('.avatar-img').count()==0
    assert card.locator('.username').evaluate('el=>el.scrollWidth>el.clientWidth')
    assert card.evaluate('el=>el.scrollWidth===el.clientWidth')
    assert card.locator('.username').bounding_box()['height']<22
    print('PASS retry after simulated error, avatar fallback, anonymous, ellipsis, long text, no overflow')
    browser.close()
