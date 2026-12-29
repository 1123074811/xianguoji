from playwright.sync_api import sync_playwright
from pathlib import Path
import json,sys
out=Path(__file__).parent/sys.argv[1]
out.mkdir(exist_ok=False)
root='http://127.0.0.1:5173/#/'
stats=[]
with sync_playwright() as p:
 b=p.chromium.launch(args=['--disable-features=OverlayScrollbar'])
 for width,height in [(393,852),(360,800),(430,932),(320,640)]:
  t=b.new_page(viewport=dict(width=width,height=height))
  errors=[]
  t.on('pageerror', lambda error:errors.append(str(error)[:90]))
  for key in ('index','profile'):
   t.goto(root+'pages/'+key+'/'+key)
   t.wait_for_load_state('networkidle')
   t.wait_for_timeout(400)
   boxes=t.evaluate('''() => {
     let d={}
     for(const selector of ['.hero','.coupon-card','.claim-ticket','.links','.goods-card','.orchard-pass','.order-section','.extras','.service-section','.tab-bar','.main-scroll']){
       const items=[...document.querySelectorAll(selector)].map(x=>{const a=x.getBoundingClientRect();return [a.x,a.y,a.width,a.height].map(Math.round)})
       if(items.length)d[selector]=items
     }
     d.scrolls=[...document.querySelectorAll('*')].filter(n=>n.scrollHeight>n.clientHeight+1&&['auto','scroll'].includes(getComputedStyle(n).overflowY)).map(n=>[n.className,n.scrollHeight,n.clientHeight,getComputedStyle(n).scrollbarWidth,getComputedStyle(n,'::-webkit-scrollbar').display])
     return d
   }''')
   if sys.argv[1] != 'baseline':
    assert not errors,errors
    assert all(row[-2:] == ['none','none'] for row in boxes['scrolls'])
    if key == 'index':
     x,y,cw,ch=boxes['.claim-ticket'][0]
     assert y+ch < boxes['.tab-bar'][0][1]
     assert len({tuple(c[2:]) for c in boxes['.goods-card']}) == 1
    else:
     assert len({(boxes[c][0][0],boxes[c][0][2]) for c in ['.orchard-pass','.order-section','.extras','.service-section']}) == 1
   if width==393:print(key,str(boxes)[:730])
   t.screenshot(path=out/f'{key}-{width}.png')
   t.mouse.move(width/2,height*.6)
   t.mouse.wheel(0,6000)
   t.wait_for_timeout(460)
   bottom=t.evaluate('''()=>Math.max(0,...[...document.querySelectorAll('*')].map(x=>x.scrollTop||0))''')
   if width==393:t.screenshot(path=out/f'{key}-bottom.png')
   if sys.argv[1] != 'baseline' and boxes['scrolls']:
    assert bottom>=boxes['scrolls'][0][1]-boxes['scrolls'][0][2]-1, (key,width,bottom)
   stats.append(dict(width=width,height=height,page=key,boxes=boxes,scrollTop=bottom,errors=errors.copy()))
  t.close()
 b.close()
(out/'sizes.json').write_text(json.dumps(stats,ensure_ascii=False,indent=1),'utf8')
