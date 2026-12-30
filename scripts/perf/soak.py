"""Local closed-loop load and endurance checks. No URL, token or external database inputs."""
import argparse
import asyncio
import collections
import csv
import gzip
import hashlib
import importlib.util
import ipaddress
import json
import math
import os
import re
import statistics
import subprocess
import sys
import tempfile
import time
from datetime import datetime, timezone
from pathlib import Path

import aiohttp

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("stack", ROOT/'scripts/docker-e2e.py')
st = importlib.util.module_from_spec(spec)
spec.loader.exec_module(st)
clock = time.perf_counter
USERS = 256
MIX = ('product','session','history','product','faq','history','cart','product','session','coupon')
QUESTIONS = {'faq':'生鲜支持七天无理由退货吗','coupon':'怎么用优惠券','plan':'查积分和优惠券'}
SLO = dict(p95ms=1000, p99ms=2500, maxErrorRate=.001, planP95ms=5000,
           maxSampleGapSec=150, maxTailGrowthMiB=128)
SEED = """
CREATE TABLE digits(d INT);
INSERT INTO digits VALUES(0),(1),(2),(3),(4),(5),(6),(7),(8),(9);
INSERT INTO user(id,phone,nickname,status,register_time)
SELECT n,CONCAT('138',LPAD(n,8,'0')),CONCAT('synthetic-',n),1,NOW()
FROM (SELECT 1+a.d+10*b.d+100*c.d n FROM digits a,digits b,digits c) x WHERE n<=256;
INSERT INTO chat_message(user_id,sender_type,actor_kind,content,is_read)
SELECT u.id,0,'BUYER',CONCAT('seed-',u.id),1 FROM user u,digits a,digits b;
INSERT INTO chat_session(user_id,last_id) SELECT user_id,MAX(id) FROM chat_message GROUP BY user_id;
INSERT INTO chat_rollout(revision,mode,percentage,testers,staff_id) VALUES(1,'MODEL',100,'',0);
"""
def now():
    return datetime.now(timezone.utc).isoformat(timespec='seconds')


def save(name, data):
    path = out/name
    tmp = path.with_suffix('.writing')
    tmp.write_text(json.dumps(data, ensure_ascii=False, indent=2),encoding='utf8')
    tmp.replace(path)


def log(name, obj):
    with (out/name).open('a',encoding='utf8') as f:
        print(json.dumps(obj,ensure_ascii=False),file=f)


def docker(*args):
    return subprocess.check_output(['docker',*args],encoding='utf8',timeout=30).strip()


def start():
    template = (ROOT/'docker-compose.yml').read_text('utf8')
    planner = template.split('  planner:\n',1)[1].split('\n  intent:',1)[0]
    planner = planner.replace('    networks: [inference]\n','').replace('./.temp/agent-models/',ROOT.as_posix()+'/.temp/agent-models/')
    planner = planner.replace('    restart: unless-stopped\n','')
    config = st.CONFIG.replace('    image: ${TEST_IMAGE}', '    image: ${TEST_IMAGE}\n    mem_limit: 768m')
    config = config.replace('      BUYER_ALERT_DELAY_MS: "900"',"""      CHAT_INTENT_URL: http://intent:8000/intent
      CHAT_PLANNER_ENABLED: "true"
      CHAT_DAILY_LIMIT: "1000"
      CHAT_MINUTE_LIMIT: "6" """)
    config += """
  intent:
    image: xianguoji-intent:local
    mem_limit: 384m
    read_only: true
  planner:
""" + planner
    config=config.replace('    image:', '    logging: {driver: local, options: {max-size: "10m", max-file: "2"}}\n    image:')
    assert 'external:' not in config and 'env_file' not in config and st.PROJECT.startswith('xgj-e2e-')
    schema=(ROOT/'database/schema.sql').read_text('utf8')
    tables=re.findall(r'^CREATE TABLE .*?^\) ENGINE=.*?;$',schema,re.M|re.S)
    assert len(tables)>=36 and not any('INSERT INTO' in t for t in tables)
    policy=(ROOT/'database/migrations/V20270101__buyer_policies.sql').read_text('utf8')
    (st.folder/'init.sql').write_text('SET NAMES utf8mb4;\n'+'\n'.join(tables)+st.SEED+SEED+policy,'utf8')
    (st.folder/'sink.js').write_text(st.SINK,'utf8')
    yml=st.folder/'compose.yaml'
    yml.write_text(config,encoding='utf8')
    st.compose('up','-d','--wait','--wait-timeout','180','--pull','never')
    address()
    assert st.api('pub/product/1')['name']=='Test product'
    keys=st.redis('--scan','--pattern','*hotspot:*:/api').splitlines()
    assert len(keys)==1, 'cannot identify disposable test client'
    ip=keys[0].split('hotspot:')[1].rsplit(':/api',1)[0]
    assert ipaddress.ip_address(ip).is_private
    if args.mode=='burst':
        asyncio.run(limit_probe())
    # Only exempt this isolated load source from the shared-IP counter, never alter the review stack.
    config=config.replace('      CHAT_PLANNER_ENABLED:',f'      HOTSPOT_WHITELIST_IPS: "{ip}"\n      CHAT_PLANNER_ENABLED:')
    yml.write_text(config,encoding='utf8')
    st.compose('up','-d','--no-deps','--wait','--wait-timeout','150','--pull','never','app')
    address()
    images={s:docker('inspect','--format','{{.Image}}',st.compose('ps','-q',s))
            for s in ('app','mysql','redis','planner','intent','sink')}
    assert images['app']==expected_image
    save('environment.json',dict(project=st.PROJECT,utc=now(),images=images,
        docker=docker('info','--format','{{.ServerVersion}} {{.NCPU}} {{.MemTotal}}'),
        git=subprocess.check_output(['git','rev-parse','HEAD'],cwd=ROOT,encoding='utf8').strip(),
        python=sys.version,aiohttp=aiohttp.__version__,users=USERS,initialMessages=USERS*100,
        mix=MIX,thresholds=SLO,mode=args.mode,seconds=args.seconds,rate=args.rate,
        clientKeepaliveSec=4,appMiB=768,profile='prod',singleLoadIpExempt=True,modelDaily=1000,perBuyerMinute=6,
        scriptHash=hashlib.sha256(Path(__file__).read_bytes()).hexdigest()))


def address():
    st.base='http://'+st.compose('port','app','8080')
    assert re.fullmatch(r'http://127\.0\.0\.1:\d+',st.base) and not st.base.endswith(':18080')


async def limit_probe():
    async with aiohttp.ClientSession(headers={'User-Agent':'XGJ-LoadTest'}) as h:
        async def one():
            async with h.get(st.base+'/api/pub/product/1') as r:
                obj=await r.json()
                return [r.status,obj['code']]
        rows=[]
        for _ in range(11):
            rows.extend(await asyncio.gather(*(one() for _ in range(32))))
        save('default-limit.json',rows)
        print('default limiter',collections.Counter(x[0] for x in rows),flush=True)


async def request(path, token=None, data=None):
    headers={'Authorization':'Bearer '+token} if token else {}
    async with client.request('POST' if data is not None else 'GET',st.base+'/api/'+path,
                              headers=headers,json=data,allow_redirects=False) as r:
        if r.status>=500:
            raise ValueError('http'+str(r.status))
        obj=await r.json()
        if r.status!=200 and not obj.get('code'):
            raise ValueError('http'+str(r.status))
        if obj['code']!=0:
            raise ValueError('code'+str(obj['code']))
        return obj['data']


async def login():
    # Populate synthetic mock verification fixtures without touching the SMS provider.
    phones=[f'138{i:08d}' for i in range(1,USERS+1)]
    st.redis('MSET',*[item for phone in phones for item in ('sms:code:'+phone,'1234')])
    sessions=[]
    for phone in phones:
        obj=await request('pub/auth/login/sms',data={'phone':phone,'code':'1234'})
        assert int(obj['userInfo']['id'])==len(sessions)+1
        sessions.append(obj)
    return sessions


async def operation(kind, idx, key):
    token=sessions[idx]['token']
    if kind=='product':
        item=await request('pub/product/1')
        assert item['name']=='Test product' and item['id']==1 and item['minPrice']==10
    elif kind=='session':
        assert (await request('u/chat/session',token))['state']=='AI_ACTIVE'
    elif kind=='history':
        msgs=(await request('u/chat/messages?size=10',token))['list']
        assert len(msgs)==10 and msgs[-1]['id']>msgs[0]['id']
        assert all(m['content']==f'seed-{idx+1}' for m in msgs if m['content'].startswith('seed-'))
    elif kind=='cart':
        assert not (await request('u/cart/list',token))['items']
    else:
        sent=await request('u/chat/send',token,dict(msgType='text',content=QUESTIONS[kind],clientMessageId=key))
        assert sent['actorKind']=='BUYER'
        deadline=clock()+42
        while True:
            msgs=(await request('u/chat/messages?size=1&afterId='+str(sent['id']),token))['list']
            if msgs:
                break
            if kind!='plan' or clock()>deadline:
                raise TimeoutError()
            await asyncio.sleep(.25)
        reply=msgs[0]
        assert reply['actorKind']=='ASSISTANT' and reply['id']>sent['id']
        cards={x['kind'] for x in reply.get('cards') or []}
        if kind=='faq':
            assert 'faq' in cards and '鲜活易腐' in reply['content']
        elif kind=='coupon':
            assert 'coupons' in cards and '0 张' in reply['content']
        else:
            assert {'points','coupons'}<=cards and '0 张' in reply['content']


def stats(rows, elapsed):
    vals=sorted(t for _,_,t,err in rows if not err)
    def q(p):
        return vals[math.ceil(len(vals)*p)-1] if vals else None
    return dict(n=len(rows),failed=len(rows)-len(vals),okPerSec=round(len(vals)/elapsed,2),
                p50=statistics.median(vals) if vals else None,p95=q(.95),p99=q(.99),maxMs=q(1),
                errors=dict(collections.Counter(e for _,_,_,e in rows if e)))


async def measure(name, n, count, kinds=MIX, pace=0, offset=0):
    started=clock()
    rows=[]
    peak=active=0
    async def worker(i):
        nonlocal peak,active
        for j in range(i,count,n):
            if pace:
                await asyncio.sleep(max(0,started+j/pace-clock()))
            kind=kinds[j%len(kinds)]
            tick=clock()
            active+=1
            peak=max(peak,active)
            err=''
            try:
                await operation(kind,i+offset,f'{name}-{j}')
            except Exception as exc:
                err=str(exc) if re.fullmatch('(code|http)[0-9]+',str(exc)) else type(exc).__name__
            finally:
                active-=1
            rows.append((round(tick-started,4),kind,round((clock()-tick)*1000,3),err))
    await asyncio.gather(*(worker(i) for i in range(n)))
    elapsed=clock()-started
    with gzip.open(out/(name+'.csv.gz'),'wt',encoding='utf8',newline='') as f:
        w=csv.writer(f)
        w.writerow(['offsetSec','businessOp','elapsedMs','error'])
        w.writerows(rows)
    summary=dict(name=name,utc=now(),workers=n,peak=peak,elapsed=round(elapsed,3),
                 **stats(rows,elapsed),byKind={k:stats([r for r in rows if r[1]==k],elapsed) for k in kinds})
    log('windows.jsonl',summary)
    print(name,summary['n'],summary['failed'],summary['p95'],summary['okPerSec'],flush=True)
    return summary




async def races():
    token=sessions[-1]['token']
    before=int(st.sql('SELECT COUNT(*) FROM chat_message WHERE user_id=256'))
    replies=await asyncio.gather(*(request('u/chat/send',token,dict(msgType='text',content=QUESTIONS['faq'],
        clientMessageId='repeat-001')) for _ in range(32)),return_exceptions=True)
    after=int(st.sql('SELECT COUNT(*) FROM chat_message WHERE user_id=256'))
    n=sum(isinstance(r,dict) for r in replies)
    replay=dict(attempts=32,ok=n,unique=len({r['id'] for r in replies if isinstance(r,dict)}),added=after-before)
    save('replay.json',replay)
    st.redis('SET','xgj:stock:sku:2','10')
    st.sql('UPDATE coupon SET total=32 WHERE id=1')

    async def prepare(s):
        token=s['token']
        await request('u/coupon/1/receive',token,{})
        claim=(await request('u/coupon/list?status=0',token))[0]
        await request('u/cart',token,dict(skuId=2,quantity=2))
        item=(await request('u/cart/list',token))['items'][0]
        dto=dict(deliveryType=2,pickupPointId=1,cartItemIds=[item['id']],userCouponId=claim['id'])
        assert (await request('u/order/preview',token,dto))['payAmount']==17
        return token,dict(dto,payMethod='mock',expectedAmount=17)

    def snapshot():
        raw=st.sql('SELECT stock,(SELECT COUNT(*) FROM `order`),(SELECT COUNT(*) FROM `order` WHERE status=0 AND pay_status=0 AND pay_amount=17 AND goods_amount=20 AND coupon_amount=3),(SELECT COUNT(*) FROM `order` WHERE status=6 AND pay_status=0),(SELECT COUNT(*) FROM user_coupon WHERE status=1),(SELECT COUNT(*) FROM user_coupon WHERE status=0) FROM product_sku WHERE id=2')
        return list(map(int,raw.split()))+[int(st.redis('GET','xgj:stock:sku:2'))]

    buyers=[await prepare(s) for s in sessions[:32]]
    start=clock()
    async def submit(token,dto):
        try:
            no=(await request('u/order/submit',token,dto))['orderNo']
            return 'ok',no,round((clock()-start)*1000,3)
        except Exception as exc:
            return (str(exc) if isinstance(exc,ValueError) else type(exc).__name__),None,round((clock()-start)*1000,3)
    orders=await asyncio.gather(*(submit(*b) for b in buyers))
    results=collections.Counter(r[0] for r in orders)
    allocated=snapshot()
    async def cancel(i,no):
        return await request('u/order/'+no+'/cancel',buyers[i][0],{})
    cancels=await asyncio.gather(*(cancel(i,no) for i,(_,no,_) in enumerate(orders) if no for _ in range(2)),return_exceptions=True)
    restored=snapshot()
    report=dict(orderResults=results,elapsedMs=[r[2] for r in orders],cancelRequests=len(cancels),
                cancelRejected=[str(e) for e in cancels if isinstance(e,ValueError)],
                columns='sqlStock orders unpaid17 cancelled used available redisStock',
                allocated=allocated,restored=restored)
    save('stock.json',report)
    print('replay',replay,'orders',report)
    return (n==32 and replay['unique']==1 and replay['added']==2 and
            results=={'ok':5,'code6001':27} and allocated==[0,5,5,0,5,27,0] and
            restored==[10,5,0,5,0,32,10] and not any(isinstance(e,Exception) and
                str(e)!='code6002' for e in cancels))


async def burst():
    rows=[]
    snapshots=[sample()]
    for n in (1,16,64,128,256):
        rows.append(await measure(f'mix{n}',n,100 if n==1 else 10240))
    snapshots.append(sample())
    for n in (1,8,32,64,128):
        rows.append(await measure(f'plan{n}',n,n,('plan',)))
        log('model.jsonl',dict(step=n,counts=outcomes()))
    snapshots.append(sample())
    st.compose('stop','planner')
    await asyncio.sleep(5)
    offline=await measure('offline',8,8,('plan',),offset=160)
    down=outcomes()
    st.compose('up','-d','--no-deps','--wait','--wait-timeout','120','--pull','never','planner')
    recover=await measure('planRecovery',8,8,('plan',),offset=176)
    snapshots.append(sample())
    after=snapshots[-1]['inference']
    baseline=snapshots[-2]['inference']
    save('recovery.json',dict(normal=baseline,offline=down,recovered=after))
    races_ok=await races()
    snapshots.append(sample())
    limits=collections.Counter(r[0] for r in json.loads((out/'default-limit.json').read_text()))
    checks={w['name']:check(w) for w in rows}
    checks.update(limiter=set(limits)=={200,429},healthy=all(x['healthy'] and not x['memoryEvents']['oom'] for x in snapshots),
        model=baseline.get('MATCH Qwen3-0.6B-Q8',0)>0 and
              baseline.get('MATCH Qwen3-0.6B-Q8',0)+baseline.get('REUSED Qwen3-0.6B-Q8',0)==233
              and sum(baseline.values())==233,races=races_ok,
        fallback=offline['failed']==0 and down.get('FALLBACK -',0)-baseline.get('FALLBACK -',0)==8,
        recovery=check(recover) and after.get('MATCH Qwen3-0.6B-Q8',0)>down.get('MATCH Qwen3-0.6B-Q8',0)
        and sum(after.get(k,0)-down.get(k,0) for k in ('MATCH Qwen3-0.6B-Q8','REUSED Qwen3-0.6B-Q8'))==8)
    save('status.json',dict(state='PASS' if all(checks.values()) else 'FAIL',checks=checks,utc=now()))
    print(checks)
    if not all(checks.values()):
        raise RuntimeError('failed burst criteria')


async def exercise():
    global client,sessions
    async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=15),
            connector=aiohttp.TCPConnector(limit=320,keepalive_timeout=4),headers={'User-Agent':'XGJ-LoadTest'}) as client:
        sessions=await login()
        warm=await measure('warm',16,160)
        assert not warm['failed'],warm
        if args.mode=='burst':
            await burst()
        else:
            await endurance()



def outcomes():
    rows=st.sql("SELECT outcome,COALESCE(model,'-'),COUNT(*) FROM chat_inference GROUP BY outcome,model")
    return {s+' '+m:int(n) for s,m,n in (r.split('\t') for r in rows.splitlines())}


def sample():
    cgroup=st.compose('exec','-T','app','sh','-c',
        'cat /sys/fs/cgroup/memory.current;grep "^usage_usec" /sys/fs/cgroup/cpu.stat;grep "^Threads:" /proc/1/status;cat /sys/fs/cgroup/memory.events')
    lines=cgroup.splitlines()
    ids=st.compose('ps','-aq').splitlines()
    info=docker('inspect','--format','{{.Name}} {{.RestartCount}} {{.State.OOMKilled}} {{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{else}}na{{end}}',*ids)
    states=[s.split() for s in info.splitlines()]
    ok=len(states)==6 and all(x[1:4]==['0','false','running'] and
        x[4]==('na' if '-sink-' in x[0] else 'healthy') for x in states)
    redis=dict(line.split(':',1) for line in st.redis('INFO','memory').splitlines() if ':' in line)
    sql=st.sql("SHOW GLOBAL STATUS WHERE Variable_name IN ('Threads_connected','Max_used_connections','Aborted_connects','Innodb_deadlocks')")
    data=dict(utc=now(),wall=time.time(),appMiB=round(int(lines[0])/1048576,2),
              cpuUsec=int(lines[1].split()[1]),threads=int(lines[2].split()[1]),
              memoryEvents={k:int(v) for k,v in (s.split() for s in lines[3:])},
              redisBytes=int(redis['used_memory']),states=states,healthy=ok,
              mysql=dict(s.split('\t') for s in sql.splitlines()),inference=outcomes())
    log('resources.jsonl',data)
    return data


def check(w):
    return (w['failed']/w['n']<=SLO['maxErrorRate'] and w['p95'] is not None and
            (w['p95']<=SLO['planP95ms'] if w['name'].startswith('plan') else
             w['p95']<=SLO['p95ms'] and w['p99']<=SLO['p99ms']))


async def renew():
    for s in sessions:
        data=await request('pub/auth/refresh',data=dict(refreshToken=s['refreshToken']))
        s.update(token=data['token'],refreshToken=data['refreshToken'])


async def endurance():
    await renew()
    assert not (await measure('preheat',128,1280))['failed']
    assert not (await measure('modelWarm',1,1,('plan',)))['failed']
    samples=[await asyncio.to_thread(sample)]
    all_ms=[]
    start_at=time.time()
    last_refresh=clock()
    total=failed=plans=messages=0
    issues=set()
    gaps=[]
    i=0
    while time.time()-start_at<args.seconds:
        if (out/'STOP').exists():
            raise InterruptedError('stopped by operator')
        if clock()-last_refresh>=3600:
            await renew()
            last_refresh=clock()
        window_start=clock()
        windows=[]
        probe=asyncio.create_task(asyncio.to_thread(sample))
        if i%2==0:
            # Reserve the last account for a real model question, in parallel with regular traffic.
            model=asyncio.create_task(measure(f'plan_{i}',1,1,('plan',),offset=255))
            plans+=1
        windows.append(await measure(f'w{i}',128,60*args.rate,pace=args.rate,offset=(i%2)*127))
        if i%2==0:
            windows.append(await model)
        await asyncio.sleep(max(0,window_start+60-clock()))
        if i%10==9:
            windows.append(await measure(f'peak{i}',128,640))
        samples.append(await probe)
        i+=1
        gaps.append(samples[-1]['wall']-samples[-2]['wall'])
        for w in windows:
            if not check(w):
                issues.add('latencyOrErrors')
            total+=w['n']
            failed+=w['failed']
            messages+=sum(x['n'] for k,x in w['byKind'].items() if k in QUESTIONS)
        if max(gaps)>SLO['maxSampleGapSec'] or min(gaps)<0:
            issues.add('clockOrGap')
        if any(not x['healthy'] or x['memoryEvents']['oom'] for x in samples[-2:]):
            issues.add('health')
        elapsed=time.time()-start_at
        progress=dict(state='RUNNING',utc=now(),elapsed=round(elapsed,2),target=args.seconds,
                      windows=i,total=total,failed=failed,plans=plans,peakMiB=max(s['appMiB'] for s in samples),
                      maxSampleGapSec=round(max(gaps),2),issues=sorted(issues))
        save('status.json',progress)
        if windows[0]['failed']>windows[0]['n']*.05:
            raise RuntimeError('high error rate')
    samples.append(await asyncio.to_thread(sample))
    final=samples[-1]
    if not final['healthy'] or final['memoryEvents']['oom'] or final['wall']-samples[-2]['wall']>SLO['maxSampleGapSec']:
        issues.add('finalHealthOrGap')
    if sum(n for k,n in final['inference'].items() if k.startswith('MATCH ') and not k.endswith('-'))!=plans+1:
        issues.add('model')
    counts=st.sql("SELECT SUM(actor_kind='BUYER'),SUM(actor_kind='ASSISTANT') FROM chat_message")
    buyer,assistant=map(int,counts.split())
    expected=messages+32+256+1
    if buyer-25600!=expected or assistant!=expected:
        issues.add('messages')
    size=max(1,len(samples)//4)
    growth=statistics.median(s['appMiB'] for s in samples[-size:])-statistics.median(s['appMiB'] for s in samples[:size])
    if growth>SLO['maxTailGrowthMiB']:
        issues.add('memory')
    if i*60<args.seconds*.98 or elapsed<args.seconds:
        issues.add('insufficientCoverage')
    for file in out.glob('*.csv.gz'):
        if file.name.startswith(('warm','preheat','modelWarm')):
            continue
        with gzip.open(file,'rt',encoding='utf8') as stream:
            all_ms.extend(float(row['elapsedMs']) for row in csv.DictReader(stream) if not row['error'])
    all_ms.sort()
    assert len(all_ms)==total-failed
    progress.update(p50=statistics.median(all_ms),p95=all_ms[math.ceil(.95*len(all_ms))-1],
                    p99=all_ms[math.ceil(.99*len(all_ms))-1],okPerSec=round(len(all_ms)/elapsed,3))
    progress.update(state='FAIL' if issues else ('PASS' if args.seconds>=86400 else 'SMOKE_ONLY'),
                    issues=sorted(issues),growthMiB=round(growth,2),expected=expected,
                    buyersExcludingSeed=buyer-25600,assistants=assistant,results=final['inference'])
    save('status.json',progress)
    print(progress)
    if issues:
        raise RuntimeError('failed endurance criteria')


if __name__=='__main__':
    if not __debug__:
        sys.exit('assertions required')
    parser=argparse.ArgumentParser()
    parser.add_argument('mode',choices=['burst','soak'])
    parser.add_argument('run',type=str)
    parser.add_argument('--seconds',type=int,default=86400)
    parser.add_argument('--rate',type=int,default=12)
    args=parser.parse_args()
    assert re.fullmatch('[a-zA-Z0-9_-]+',args.run)
    assert 60<=args.seconds<=86400 and args.seconds%60==0 and 1<=args.rate<=30
    image_tag=os.environ.get('TEST_IMAGE','xianguoji-server:local')
    assert re.fullmatch(r'xianguoji-server:[a-zA-Z0-9_-]+',image_tag)
    out=ROOT/'.temp/soak-01'/args.run
    out.mkdir(parents=True)
    (out/'runner.py.txt').write_bytes(Path(__file__).read_bytes())
    save('status.json',dict(state='STARTING',utc=now(),target=args.seconds,project=st.PROJECT))
    expected_image=docker('image','inspect',image_tag,'--format','{{.Id}}')
    st.ENV['TEST_IMAGE']=image_tag
    with tempfile.TemporaryDirectory(prefix=st.PROJECT) as tmp:
        st.folder=Path(tmp)
        print(now(),st.PROJECT,flush=True)
        try:
            start()
            asyncio.run(exercise())
        except BaseException as exc:
            report=json.loads((out/'status.json').read_text('utf8'))
            if report['state']!='FAIL':
                report.update(state='ABORTED',utc=now(),reason=type(exc).__name__)
                save('status.json',report)
            raise
        finally:
            if (st.folder/'compose.yaml').exists():
                st.compose('down','--volumes','--timeout','12')
            print('cleaned',now())
