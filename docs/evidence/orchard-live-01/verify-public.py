from playwright.sync_api import sync_playwright
import json, subprocess, urllib.request,sys,datetime
from pathlib import Path
dest=Path(sys.argv[1])
dest.mkdir(exist_ok=False,parents=True)
def run(*cmd):
 return subprocess.check_output(cmd,encoding='utf8').strip()
status={'time':datetime.datetime.now().astimezone().isoformat(),'base':run('git','rev-parse','HEAD')}
status['compose']=sorted(run('docker','compose','ps','--format','{{.Service}} {{.Health}}').splitlines())
assert len(status['compose'])==6 and all(l.endswith(' healthy') for l in status['compose'])
status['images']={n:run('docker','image','inspect','--format','{{.Id}}','xianguoji-'+n+':local') for n in ('user','server','merchant')}
for url in ['http://127.0.0.1:5173/', 'http://127.0.0.1:5174/login','http://127.0.0.1:18080/actuator/health','http://127.0.0.1:5173/api/pub/delivery-setting','http://127.0.0.1:5173/api/pub/product/3','http://127.0.0.1:5173/static/orchard/fruit.webp','http://127.0.0.1:5173/static/orchard/sky.webp']:
 with urllib.request.urlopen(url,timeout=10) as response:
  status[url]=response.status
  if url.endswith('health'):
   assert json.load(response)['status']=='UP'
  if url.endswith('delivery-setting'):
   status['availableSlots']=json.load(response)['data']['availableSlots']
  if url.endswith('/3'):
   assert json.load(response)['data']['id']==3
with sync_playwright() as pw:
 b=pw.chromium.launch()
 status['chromium']=b.version
 status['checks']=[]
 for width,height in [(393,852),(360,800),(430,932)]:
  page=b.new_page(viewport={'width':width,'height':height})
  errors=[]
  page.on('pageerror',lambda error: errors.append(type(error).__name__))
  for key,route,label in [('home','pages/index/index','今日鲜选'),('profile','pages/profile/profile','我的订单'),('detail','pagesA/goods-detail/index?id=3','规格选择')]:
   page.goto('http://127.0.0.1:5173/#/'+route)
   page.get_by_text(label,exact=True).first.wait_for(timeout=9000)
   page.wait_for_timeout(850)
   scroll=page.evaluate('document.documentElement.scrollWidth')
   status['checks'].append([key,width,height,scroll,len(errors)])
   assert scroll<=width and not errors,(key,width,scroll,errors)
   if width==393: page.screenshot(path=dest/(key+'-after.png'))
  page.close()
 b.close()
(dest/'checks.json').write_text(json.dumps(status,ensure_ascii=False,indent=2),'utf8')
print(status['compose'],status['availableSlots'],status['checks'])