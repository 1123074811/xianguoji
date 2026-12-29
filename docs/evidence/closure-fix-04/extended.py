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
api('u/order/'+group['orderNo']+'/cancel',{},user)
assert order_state()==['6\t0','8\t2'] and stock()==original
assert sql('SELECT COUNT(*) FROM refund WHERE status=3 AND amount=8')=='1'
record('disband',disabledAndEndedBlocked=True,orders=order_state(),refunds=1,stock=stock())
def separate():
        sql("""
        UPDATE delivery_setting SET time_slots=JSON_ARRAY(JSON_OBJECT('label','明日上午','start','09:00','end','12:00')),
        service_area=JSON_OBJECT('center',JSON_ARRAY(120,30),'radius',2000) WHERE id=1;
        INSERT INTO user_address(id,user_id,consignee,phone,province,city,district,detail,longitude,latitude)
        VALUES(1,(SELECT MIN(id) FROM user),'Test','','','','','Test address',120,30);
        """)
        slots=api('pub/delivery-setting')['availableSlots']
        api('u/cart',dict(skuId=2,quantity=2),user)
        item=api('u/cart/list',token=user)['items'][0]
        dto=dict(deliveryType=1,addressId=1,cartItemIds=[item['id']],deliveryTime=slots[0],payMethod='mock')
        quote=api('u/order/preview',dto,user)
        n=api('u/order/submit',dict(dto,expectedAmount=str(quote['payAmount'])),user)['orderNo']
        order='u/order/'+n
        api(order+'/pay',{},user)
        api('admin/order/'+n+'/accept',{},staff)
        api('admin/order/'+n+'/delivery',dict(courier='Test',phone='00000000000',eta='明日 10:00'),staff)
        api('admin/order/'+n+'/ship',dict(deliveryType=1),staff)
        api(order+'/confirm',{},user)
        done=api(order,token=user)
        assert done['delivery']['signedBy']=='buyer' and done['delivery']['eta']=='明日 10:00'

        values=[]
        for _ in range(2):
            req=dict(orderNo=n,type=1,orderItemId=done['items'][0]['id'],quantity=1,reason='Test')
            rid=api('u/refund',req,user)['refundNo']
            for i in range(2):api('admin/refund/'+rid+'/approve',{},staff)
            values.append(str(api('u/refund/'+rid,token=user)['amount']))
        assert values==['10.00','10.00']
        denied('u/refund',req,user,4090)
        result=api(order,token=user)
        assert result['items'][0]['availableQuantity']==0 and len(result['afterSales'])==2
        record('multiple',paid=str(done['payAmount']),refunds=values,remaining=result['items'][0]['availableQuantity'],status=result['status'],stock=stock())
separate()
print('Cooling down between payments',flush=True)
time.sleep(65)
with sync_playwright() as pw:
    browser=pw.chromium.launch()
    def page(token):
        p=browser.new_page(viewport={'width':393,'height':852})
        p.set_default_timeout(9500)
        p.goto(url+'/')
        p.wait_for_load_state('networkidle')
        use_test_buyer(p,token)
        return p
    def pickup(p,name):
        p.get_by_text('到店自提',exact=True).first.click()
        p.get_by_text('请选择自提点',exact=True).first.click()
        p.locator('.pickup-card').first.click()
        p.locator('.address-info').filter(has_text='Test pickup').first.wait_for()
        p.locator('.bottom-bar .price').filter(has_text='¥8').first.wait_for()
        p.wait_for_timeout(650)
        p.screenshot(path=out/(name+'.png'),mask=[p.locator('.address-info')])
        p.get_by_text('提交订单',exact=True).first.click()
        p.wait_for_url('**/group-buy/detail**')
    buyer=page(user)
    buyer.goto(url+'/#/pagesB/checkout/index?groupBuyActivityId=1')
    buyer.reload()
    pickup(buyer,'launch')
    buyer.context.grant_permissions(['clipboard-read','clipboard-write'],origin=url)
    buyer.locator('.btn-share').first.click()
    buyer.wait_for_timeout(700)
    link=buyer.evaluate('navigator.clipboard.readText()')
    assert link.startswith(url+'/#/pagesC/group-buy/share?code=')
    friend=page(other)
    friend.goto(link)
    friend.reload()
    friend.locator('.btn-join').first.click()
    pickup(friend,'join')
    friend.locator('.status-success').wait_for()
    buyer.locator('.status-success').wait_for(timeout=22000)
    buyer.screenshot(path=out/'formed.png',mask=[buyer.locator('.member .name,.share-card')])
    assert order_state()[-2:]==['1\t1','1\t1']
    record('ui',formed=True,orders=order_state()[-2:],stock=stock())
    seller=browser.new_page(viewport={'width':1366,'height':860})
    seller.set_default_timeout(9000)
    seller.goto(merchant+'/login')
    seller.evaluate("v=>{localStorage.setItem('admin_token',v.token);localStorage.setItem('admin_info', JSON.stringify(v.userInfo))}",staff_login)
    seller.goto(merchant+'/goods')
    seller.get_by_text('库存台账',exact=True).first.click()
    panel=seller.locator('dialog.ledger')
    panel.locator('form').wait_for()
    import datetime
    expiry=str(datetime.date.fromisoformat(sql('SELECT CURDATE()'))+datetime.timedelta(days=2))
    panel.locator('input').nth(0).fill('3')
    panel.locator('input').nth(1).fill('A001')
    panel.locator('input').nth(2).fill(expiry)
    panel.locator('input').nth(3).fill('测试验收')
    panel.get_by_text('确认登记').click()
    panel.get_by_text('登记成功').wait_for()
    panel.get_by_text('效期核查').wait_for()
    assert set(stock().values())=={7}
    loss=dict(skuId=2,kind='loss',quantity=2,expected=7,note='损耗',requestId='loss-record-0001')
    for _ in range(2):api('admin/inventory',loss,staff)
    assert set(stock().values())=={5}
    denied('admin/inventory',dict(loss,requestId='loss-record-0002'),staff,4090)
    api('admin/inventory',dict(loss,requestId='count-record-0001',kind='count',expected=5,quantity=1,note='盘点'),staff)
    assert set(stock().values())=={1}
    panel.get_by_text('刷新',exact=True).click()
    panel.locator('tbody tr').first.filter(has_text='盘点').wait_for()
    panel.screenshot(path=out/'inventory.png')
    ledger=api('admin/inventory?productId=1',token=staff)
    values=[x['balance'] for x in ledger['entries'][:3]]
    assert values==[1,5,7] and len(ledger['alerts'])==1
    update=dict(skus=[dict(id=2,price=10,stock=8,specName='500g',isDefault=1)])
    request=Request(base+'/api/admin/product/1',headers={'Content-Type':'application/json','Authorization':'Bearer '+staff},
                    method='PUT',data=json.dumps(update).encode())
    with urlopen(request,timeout=15) as response:assert json.load(response)['code']==0
    assert sql('SELECT id FROM product_sku WHERE product_id=1')=='2' and set(stock().values())=={1}
    record('ledger',receipt=7,loss=5,count=1,alerts=len(ledger['alerts']),duplicateIgnored=True,staleRejected=True,skuPreserved=True)
    browser.close()
from concurrent.futures import ThreadPoolExecutor
def last(token):
    try:
        order=api(launch,dict(details,activityId=1),token)
        return (token,order['orderNo'])
    except HTTPError as ex:
        assert json.load(ex)['code']==6001
        return None
with ThreadPoolExecutor(max_workers=2) as pool:
    won=[v for v in pool.map(last,[user,other]) if v]
assert len(won)==1 and set(stock().values())=={0}
actor,n=won[0]
api('u/order/'+n+'/cancel',{},actor)
assert set(stock().values())=={1}
record('lastUnit',requests=2,success=len(won),outOfStock=1,afterCancel=stock())

