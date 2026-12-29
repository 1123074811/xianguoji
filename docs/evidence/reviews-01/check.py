from pathlib import Path
from playwright.sync_api import sync_playwright
from urllib.parse import urlsplit
import sys,json
phase,channel,w=sys.argv[1:4]
out=Path(__file__).parent/(phase+'-'+channel+'-'+w)
out.mkdir()
url='http://127.0.0.1:5173/#/pagesA/goods-detail/index?id=3'
with sync_playwright() as pw:
    browser=pw.chromium.launch(channel=channel)
    page=browser.new_page(viewport={'width':int(w),'height':852},has_touch=True,is_mobile=True)
    page.set_default_timeout(9000)
    errors=[]
    frames=[]
    failed=[]
    page.on('console',lambda m:errors.append(m.text[:100]) if m.type=='error' else None)
    page.on('pageerror',lambda err:errors.append(str(err)[:100]))
    page.on('frameattached',lambda frame:frames.append('frame'))
    page.on('response',lambda r:failed.append([urlsplit(r.url).hostname,r.status]) if r.status>=400 else None)
    resp=page.goto(url,wait_until='networkidle')
    page.locator('.review-card').first.wait_for(state='attached')
    def show(selector):
        page.locator(selector).first.evaluate("""el=>{
          el.scrollIntoView({block:'start'});
          for(let p=el.parentElement;p;p=p.parentElement) if(p.scrollTop>0){p.scrollTop-=36;break}
        }""")
        page.wait_for_timeout(480)
    show('.reviews-section')
    if phase!='before':
        page.locator('.avatar-img.ready').first.wait_for()
    page.screenshot(path=out/'reviews.png')
    def metrics():
        return page.locator('.review-card').evaluate_all("""cards=>cards.map(c=>{
          const rect=s=>c.querySelector(s)?.getBoundingClientRect(), a=rect('.avatar,.avatar-img'),d=rect('.review-time'),n=rect('.username')
          return {avatar:[a.width,a.height],nameHeight:n.height,overflow:Math.max(0,Math.round(d.right-c.getBoundingClientRect().right),c.scrollWidth-c.clientWidth),
           time:c.querySelector('.review-time').textContent,overlap:n.right>d.left+1}
        })""")
    report=dict(browser=browser.version,url=url,width=w,height=852,errors=errors,frames=frames,httpErrors=failed,first=metrics(),
        policy=resp.headers.get('content-security-policy'),extensionFiles=page.evaluate(r"""performance.getEntriesByType('resource').filter(e=>/main\.7ee886d8|SideBar\.d70b0916/.test(e.name)).length"""))
    def save():
        (out/'result.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),'utf8')
        print(out.name, 'overflow', [x['overflow'] for x in report['first']], 'preview', report.get('preview'), errors, failed)
    save()
    if phase!='before':
        assert len(report['first'])==3
        for row in report['first']:
            width,height=row['avatar']
            assert 0<width==height<48 and not row['overflow'] and not row['overlap']
            assert len(row['time'])==10 and row['nameHeight']<height
        btn=page.locator('.reviews-section .more')
        show('.reviews-section .more')
        btn.first.tap()
        page.locator('.review-card').nth(3).wait_for()
        show('.reviews-section .review-card:nth-child(4)')
        page.locator('.review-card').nth(3).locator('.avatar-img.ready').wait_for()
        report['expanded']=metrics()
        page.screenshot(path=out/'expanded.png')
        assert len(report['expanded'])==4
        assert page.locator('.reviews-section .photo').count()==3
        btn.first.tap()
        page.wait_for_timeout(350)
        report['collapsed']=page.locator('.review-card').count()
        assert report['collapsed']==3
        show('.reviews-section')
        page.locator('.reviews-section .photo').first.tap()
        page.wait_for_timeout(700)
        viewer=page.locator('uni-movable-view img').first
        viewer.wait_for()
        report['preview']=viewer.evaluate('img=>img.naturalWidth>0')
        assert report['preview']
        page.screenshot(path=out/'preview.png')
        save()
        assert not errors and not frames and not failed
    browser.close()
