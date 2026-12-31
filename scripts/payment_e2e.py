"""Run only from TEST_PAYMENT=1 scripts/docker-e2e.py in the disposable stack."""
import __main__ as s
import hashlib
import hmac
import json
import time
from concurrent.futures import ThreadPoolExecutor
from urllib.error import HTTPError
from urllib.request import Request, urlopen


def wallet(query):
    return s.compose("exec", "-T", "payment", "python", "-c", """
import sqlite3, sys
with sqlite3.connect('/ledger/wallet.db') as db:
    print(db.execute(sys.argv[1]).fetchall())
""", query)


def denied(call):
    try:
        call()
    except HTTPError as exc:
        assert exc.code in (400, 401, 403, 409), exc.code
        return
    except RuntimeError as exc:
        assert '5000' not in str(exc)
        return
    raise AssertionError("unexpected success")


def notify(row, valid=True):
    body = json.dumps(row).encode()
    now = str(int(time.time()))
    sig = hmac.new(s.ENV['TEST_PAY_KEY'].encode(), b'notify\n'+now.encode()+b'\n'+body, hashlib.sha256).hexdigest()
    req = Request(s.base+'/api/pub/payment/mock', data=body, headers={
        'X-Time':now, 'X-Signature':sig if valid else '00'*32, 'Content-Type':'application/json'})
    with urlopen(req, timeout=10) as res:
        assert json.load(res)['code'] == 0


def run(user, staff):
    assert s.PROJECT.startswith('xgj-e2e-') and s.base.startswith('http://127.0.0.1:')
    api, sql, redis = s.api, s.sql, s.redis
    redis('SET','xgj:stock:sku:2','10')

    def order(**extra):
        dto = dict(deliveryType=2, pickupPointId=1, directBuy=dict(skuId=2, quantity=1), **extra)
        dto['expectedAmount']=str(api('u/order/preview',dto,user)['payAmount'])
        return api('u/order/submit', dto, user)['orderNo']

    def pay(no, channel='MOCK'):
        return api('u/order/'+no+'/pay', dict(payMethod=channel),user)

    def ask(no,expected):
        api('u/chat/send',dict(msgType='text',content='这单付款了吗',orderNo=no),user)
        answer=api('u/chat/messages?size=1',token=user)['list'][0]['content']
        assert expected in answer, answer[:90]
        print('PASS payment support: '+expected)

    def status(no):
        v = api('u/order/'+no,token=user)
        return v['status'],v['payStatus']

    def refund(no):
        r = api('u/refund',dict(orderNo=no,type=1,reason='Integration test'),user)['refundNo']
        api('admin/refund/'+r+'/approve',{},staff)
        return r

    def stocks(n):
        assert sql('SELECT stock FROM product_sku WHERE id=2') == redis('GET','xgj:stock:sku:2') == str(n)

    no = order()
    assert set(api('u/payment/'+no,token=user)['methods'])=={'MOCK','OFFLINE'}
    denied(lambda:pay(no,'WECHAT'))
    denied(lambda:pay(no,'ALIPAY'))
    denied(lambda:api('admin/payment/ledger',token=user))
    denied(lambda:pay(no,'ZERO'))
    wallet("INSERT INTO fault VALUES('drop')")
    with ThreadPoolExecutor(max_workers=8) as pool:
        results = list(pool.map(lambda _:pay(no),range(8)))
    assert len({p['payNo'] for p in results})==1 and all(p['state']=='PAID' for p in results)
    ref = results[0]['payNo']
    assert wallet("SELECT count(*),sum(cents) FROM wallet")== '[(1, 1000)]'
    assert status(no)==(1,1)
    stocks(9)
    ask(no,"模拟支付已确认")
    trade = sql("SELECT trade_no FROM payment_order WHERE pay_no='"+ref+"'")
    row = dict(ref=ref,trade=trade,cents=1000,state='PAID',parent='')
    denied(lambda:notify(row,False))
    denied(lambda:notify(dict(row,cents=900)))
    assert sql('SELECT COUNT(*) FROM payment_notify')=='0'
    notify(row)
    notify(row)
    assert sql('SELECT COUNT(*) FROM payment_notify')=='1'
    assert sql("SELECT COUNT(*) FROM payment_attempt WHERE action='CONFIRM'")=='1'
    print('PASS 8 simultaneous pay requests, dropped callback, one 10.00 charge; disabled live/zero, invalid signature, amount and buyer finance access denied; duplicate notification deduplicated')
    wallet("INSERT INTO fault VALUES('fail')")
    r = refund(no)
    assert status(no)==(7,1)
    stocks(9)
    assert sql("SELECT retries FROM payment_refund WHERE refund_no='"+r+"'")=='1'
    for _ in range(30):
        if status(no)==(8,2):
            break
        time.sleep(1)
    assert status(no)==(8,2)
    stocks(10)
    assert wallet("SELECT count(*),sum(cents) FROM wallet WHERE parent<>''")=='[(1, 1000)]'
    print('PASS refund failed first attempt, stock retained, recovered through scheduled query/retry, one 10.00 refund, SQL and Redis stock 9 -> 10')
    no = order()
    wallet("INSERT INTO fault VALUES('fail')")
    denied(lambda:pay(no))
    assert status(no)==(0,0)
    api('u/order/'+no+'/cancel',{},user)
    assert status(no)==(6,0) and wallet("SELECT count(*) FROM wallet WHERE state='CLOSED'")=='[(1,)]'
    denied(lambda:pay(no))
    stocks(10)
    print('PASS failed charge cancelled, gateway closed, stock recovered once')
    time.sleep(5.2)  # independent purchase after the order submission debounce
    no = order()
    offline=pay(no,'OFFLINE')
    assert pay(no,'OFFLINE')['payNo']==offline['payNo']
    collect = 'admin/payment/'+no+'/collect'
    assert status(no)==(1,0)
    ask(no,"已选择线下付款")
    denied(lambda:api(collect,{},staff))
    prefix = 'admin/order/'+no
    api(prefix+'/accept',{},staff)
    api(prefix+'/ship',dict(deliveryType=2),staff)
    code=api('u/order/'+no,token=user)['pickupCode']
    verify=lambda:api(prefix+'/pickup-verify',dict(pickupCode=code),staff)
    denied(verify)
    denied(lambda:api(collect,{},user))
    assert status(no)==(4,0)
    api(collect,{},staff)
    api(collect,{},staff)
    assert status(no)==(4,1)
    ask(no,"已确认收款")
    verify()
    assert status(no)==(5,1)
    r=refund(no)
    assert status(no)==(7,1)
    confirm='admin/payment/refund/'+r+'/confirm'
    api(confirm,{},staff)
    denied(lambda:api(confirm,{},staff))
    assert status(no)==(8,2)
    stocks(9)
    print('PASS offline: cannot collect early, buyer blocked, pickup blocked before collection, collected once, verified and refunded only after staff acknowledgement')
    def reconcile():
        api('admin/payment/reconcile',{},staff)
        return api('admin/payment/ledger',token=staff)
    ledger=reconcile()
    assert ledger['bill'][0]['differences']==0 and ledger['bill'][0]['checked_count']==2
    assert len(ledger['totals'])==2 and all(x['collected']==x['refunded']==1000 for x in ledger['totals'])
    wallet("UPDATE wallet SET cents=cents+1 WHERE ref='"+ref+"'")
    wallet("INSERT INTO wallet(ref,parent,cents,state,trade) VALUES('onlyRemote','',1,'PAID','external')")
    wallet("DELETE FROM wallet WHERE parent<>''")
    for _ in range(2):
        ledger=reconcile()
        assert ledger['bill'][0]['differences']==3 and len(ledger['exceptions'])==3
    path='admin/payment/exceptions/'+str(ledger['exceptions'][0]['id'])+'/resolve'
    denied(lambda:api(path,dict(note=''),staff))
    api(path,dict(note='Test reviewed'),staff)
    assert len(api('admin/payment/ledger',token=staff)['exceptions'])==2
    print('PASS separated channel receipts/refunds, matched 2 gateway records, detected cent discrepancy and both missing directions; repeated run deduplicated, resolution logged')

    # Simulate an order created before the independent ledger existed.
    sql("""INSERT INTO `order`(order_no,user_id,status,pay_status,delivery_type,goods_amount,pay_amount,pay_method,pay_trade_no)
           VALUES('OLDDEMO',(SELECT MIN(id) FROM user),1,1,2,10,10,'MOCK','MOCK250101000000000001')""")
    old=refund('OLDDEMO')
    assert status('OLDDEMO')==(8,2)
    assert sql("SELECT channel FROM payment_refund WHERE refund_no='"+old+"'")=='LEGACY_MOCK'
    assert wallet("SELECT count(*) FROM wallet WHERE ref='"+old+"'")=='[(0,)]'
    print('PASS historical mock only: explicit legacy ledger and no wallet transfer')

    time.sleep(5.2)
    no=order()
    wallet("INSERT INTO fault VALUES('lost')")
    denied(lambda:pay(no))
    assert status(no)==(0,0)
    denied(lambda:api('u/order/'+no+'/cancel',{},user))
    found=api('u/payment/'+no+'/query',{},user)
    assert (found['status'],found['payStatus'],found['amount'])==(1,1,10)
    stocks(8)
    print('PASS lost response plus lost callback: cancellation refused after charge, query recovers 10.00 payment')
    time.sleep(5.2)
    sql("UPDATE coupon SET type=1, amount=10 WHERE id=1")
    api('u/coupon/1/receive',{},user)
    coupon=api('u/coupon/list?status=0',token=user)[0]['id']
    no=order(userCouponId=coupon)
    free=api('u/payment/'+no,token=user)
    assert free['methods']==['ZERO'] and free['amount']==0
    denied(lambda:pay(no,'MOCK'))
    receipt=pay(no,'ZERO')
    assert status(no)==(1,1) and receipt['state']=='PAID'
    assert wallet("SELECT count(*) FROM wallet WHERE ref='"+receipt['payNo']+"'")=='[(0,)]'
    stocks(7)
    ask(no,'无需付款')
    api('admin/order/'+no+'/reject',dict(reason='test'),staff)
    assert status(no)==(8,2) and sql("SELECT status FROM user_coupon WHERE id="+str(coupon))=='0'
    stocks(8)
    print('PASS 10.00 - 10.00 = 0: no gateway charge, rejection restores inventory and coupon')

    # Delivery follows the same staff-confirmation rule as pickup.
    time.sleep(5.2)
    sql("""UPDATE delivery_setting SET time_slots=JSON_ARRAY(JSON_OBJECT('label','明日上午','start','09:00','end','12:00')),
           service_area=JSON_OBJECT('center',JSON_ARRAY(120,30),'radius',2000) WHERE id=1;
           INSERT INTO user_address(id,user_id,consignee,phone,province,city,district,detail,longitude,latitude)
           VALUES(1,(SELECT MIN(id) FROM user),'Test','','','','','Test address',120,30)""")
    dto=dict(addressId=1,deliveryType=1,deliveryTime=api('pub/delivery-setting')['availableSlots'][0],
             directBuy=dict(skuId=2,quantity=1))
    quote=api('u/order/preview',dto,user)
    assert quote['payAmount']==14 and quote['deliveryFee']==4
    no=api('u/order/submit',dict(dto,expectedAmount=14),user)['orderNo']
    pay(no,'OFFLINE')
    api('admin/order/'+no+'/accept',{},staff)
    api('admin/order/'+no+'/ship',dict(deliveryType=1),staff)
    assert status(no)==(3,0)
    denied(lambda:api('u/order/'+no+'/confirm',{},user))
    denied(lambda:api('admin/order/'+no+'/complete',{},staff))
    api('admin/payment/'+no+'/collect',{},staff)
    api('u/order/'+no+'/confirm',{},user)
    assert status(no)==(5,1)
    stocks(7)
    print('PASS delivery COD: 10.00 plus fee 4.00, buyer and staff blocked before collection, completed after collection')
    time.sleep(5.2)
    no=order()
    pay(no,'OFFLINE')
    api('admin/order/'+no+'/reject',dict(reason='test'),staff)
    assert status(no)==(6,0) and sql("SELECT COUNT(*) FROM payment_refund WHERE order_no='"+no+"'")=='0'
    stocks(7)
    print('PASS rejected offline order: stock returned without a refund')

    sql("""INSERT INTO group_buy_activity(id,product_id,sku_id,group_price,start_time,end_time)
           VALUES(1,1,2,9,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY)""")
    no=api('u/group-buy/launch',dict(deliveryType=2,pickupPointId=1,activityId=1,
           expectedAmount=9,requestKey='pay-group-001'),user)['orderNo']
    group=api('u/payment/'+no,token=user)
    assert group['group'] and group['methods']==['MOCK'] and group['amount']==9
    denied(lambda:pay(no,'OFFLINE'))
    wallet("INSERT INTO fault VALUES('delay')")
    receipt=pay(no)
    assert status(no)==(1,1)
    ref=receipt['payNo']
    for _ in range(20):
        if sql("SELECT COUNT(*) FROM payment_notify WHERE pay_no='"+ref+"'")=='1':
            break
        time.sleep(1)
    assert sql("SELECT COUNT(*) FROM payment_notify WHERE pay_no='"+ref+"'")=='1'
    assert sql("SELECT COUNT(*) FROM payment_attempt WHERE pay_no='"+ref+"' AND action='CONFIRM'")=='1'
    stocks(6)
    print('PASS group order: 9.00, offline blocked, delayed real simulator callback did not repeat settlement')
