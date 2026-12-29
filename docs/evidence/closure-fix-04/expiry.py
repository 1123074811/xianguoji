from playwright.sync_api import sync_playwright
from urllib.parse import urlsplit
from pathlib import Path
import json
results={}
def record(name,**facts):
    results[name]=facts
    (out/'result.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),'utf8')
    print('AUDIT',name,facts,flush=True)

def check(label,action):
    try: action()
    except Exception as ex:
        record(label+'_exception',error=type(ex).__name__,step=ex.__traceback__.tb_next.tb_lineno if ex.__traceback__.tb_next else None)
        if isinstance(ex,HTTPError):
            print('HTTP error code',json.load(ex).get('code'),flush=True)
        print('Incomplete:',label, type(ex).__name__, str(ex)[:200],flush=True)

assert PROJECT.startswith('xgj-e2e-')
url='http://'+compose('port','user','80')
merchant='http://'+compose('port','merchant','80')
assert all(x.startswith('http://127.0.0.1:') for x in (merchant,url,base))
def pending():
    return api('u/order/page?page=1&size=10&tab=pending',token=user)['list']
def stock():
    data=api('pub/product/1')
    return dict(product=data['totalStock'],sku=int(sql('SELECT stock FROM product_sku WHERE id=2')),redis=int(redis('GET','xgj:stock:sku:2')))
def order_state():
    return sql('SELECT status,pay_status FROM `order` WHERE group_buy_instance_id IS NOT NULL ORDER BY id').splitlines()

staff=staff_login['token']
phone='13800000002'
api('pub/auth/sms/send',dict(phone=phone))
other=api('pub/auth/login/sms',dict(phone=phone,code='1234'))['token']
sql("INSERT INTO group_buy_activity(id,product_id,sku_id,group_price,group_size,start_time,end_time) VALUES(1,1,2,8,2,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY)")
details=dict(deliveryType=2,pickupPointId=1,payMethod='mock')
def denied(path,body,token,code):
    try: api(path,body,token)
    except HTTPError as ex:
        assert json.load(ex)['code']==code,ex.code
        return True
    raise AssertionError('Request should fail')
launch='u/group-buy/launch'
for status,end in [(0,'NOW()+INTERVAL 1 DAY'),(1,'NOW()')]:
    sql(f'UPDATE group_buy_activity SET status={status},end_time={end} WHERE id=1')
    denied(launch,dict(details,activityId=1),user,6004)
sql('UPDATE group_buy_activity SET end_time=NOW()+INTERVAL 1 DAY WHERE id=1')
original=stock()
group=api(launch,dict(details,activityId=1),user)
joined=api('u/group-buy/'+str(group['instanceId'])+'/join',details,other)
api('u/order/'+joined['orderNo']+'/pay',{},other)
sql("UPDATE group_buy_instance SET expire_at=NOW()-INTERVAL 1 MINUTE WHERE status=1")
for _ in range(105):
    if sql('SELECT status FROM group_buy_instance')=='3':break
    time.sleep(3)
assert sql('SELECT status,current_size FROM group_buy_instance')=='3\t0'
assert order_state()==['6\t0','8\t2'] and stock()==original
assert sql('SELECT COUNT(*) FROM refund WHERE status=3 AND amount=8')=='1'
record('expiry',orders=order_state(),refunds=1,amount=8,stock=stock(),size=0)
