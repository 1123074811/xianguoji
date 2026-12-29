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
with sync_playwright() as pw:
    browser=pw.chromium.launch()
    buyer=browser.new_page(viewport={'width':393,'height':852})
    buyer.set_default_timeout(6500)
    buyer.goto(url+'/')
    buyer.wait_for_load_state('networkidle')
    use_test_buyer(buyer,user)
    def visit(path):
        buyer.goto(url+'/#/'+path)
        buyer.reload()
        buyer.wait_for_load_state('networkidle')
        buyer.wait_for_timeout(400)
    def snap(name):
        buyer.screenshot(path=out/(name+'.png'),mask=[buyer.locator('.order-no,.member .name,.share-card')])
    def paid():
        rows=pending()
        visit('pages/order/order')
        buyer.get_by_text('待付款',exact=True).first.click()
        buyer.wait_for_load_state('networkidle')
        buyer.wait_for_timeout(400)
        snap('paid-in-unpaid')
        record('pending',containsPaid=any(x['orderNo']==no for x in rows),status=api('u/order/'+no,token=user)['status'],payStatus=api('u/order/'+no,token=user)['payStatus'],visible=buyer.locator('.order-card .status').all_inner_texts(),stock=stock())
    visit('pages/order/order')
    record('quantity',quantity=sum(i['quantity'] for i in api('u/order/'+no,token=user)['items']),text=buyer.locator('.total-info .count').all_inner_texts())
    check('pending',paid)
    def race():
        visit('pages/order/order')
        def delay(route):
            resp=route.fetch()
            time.sleep(.9)
            route.fulfill(response=resp)
        buyer.route('**/api/u/order/page*',delay)
        with buyer.expect_request('**/api/u/order/page*'):
            buyer.get_by_text('待付款',exact=True).first.click()
        buyer.get_by_text('已完成',exact=True).first.click()
        buyer.wait_for_timeout(1700)
        buyer.unroute('**/api/u/order/page*',delay)
        snap('tab-switch')
        record('tabs',active=buyer.locator('.tabs-sticky .tab-item.active').inner_text(),visible=buyer.locator('.order-card .status').all_inner_texts(),completed=api('u/order/page?tab=done',token=user)['total'])
    check('tabs',race)

    def draft():
        seller=browser.new_page(viewport={'width':1366,'height':860})
        seller.set_default_timeout(7000)
        seller.route('http://127.0.0.1:18080/**',lambda route:route.abort())
        seller.route_web_socket('ws://127.0.0.1:18080/**',lambda ws:None)
        seller.goto(merchant+'/login',wait_until='domcontentloaded')
        seller.evaluate("v=>{localStorage.setItem('admin_token',v.token);localStorage.setItem('admin_info', JSON.stringify(v.userInfo))}",staff_login)
        seller.goto(merchant+'/campaign/coupon/create',wait_until='domcontentloaded')
        title=seller.get_by_placeholder('请输入优惠券名称',exact=False).first
        title.fill('夏日尝鲜测试券')
        posts=[]
        seller.on('request',lambda req:posts.append(req.method) if req.method in ['POST','PUT','PATCH'] else None)
        seller.get_by_text('保存草稿',exact=True).first.click()
        seller.wait_for_timeout(450)
        tip='保存草稿功能开发中' in seller.locator('body').inner_text()
        seller.screenshot(path=out/'draft.png',clip=dict(x=260,y=0,width=1100,height=415))
        seller.reload(wait_until='domcontentloaded')
        record('draft',developmentToast=tip,saveRequests=len(posts),valueAfterReload=title.input_value())
        seller.goto(merchant+'/settings',wait_until='domcontentloaded')
        seller.locator('.loyalty summary').click()
        seller.locator('.reward').first.wait_for()
        seller.locator('.loyalty').screenshot(path=out/'loyalty.png')
        settings=api('admin/loyalty',token=staff_login['token'])
        levels=settings['levels']
        levels[1]['threshold']=220
        api('admin/loyalty/levels',levels,staff_login['token'])
        gift=dict(settings['gifts'][0],cost=1,stock=1)
        api('admin/loyalty/gift',gift,staff_login['token'])
        member=api('u/buyer/member',token=user)
        assert member['levels'][1]['threshold']==220 and member['gifts'][0]['stock']==1
        record('member',threshold=member['levels'][1]['threshold'],stock=member['gifts'][0]['stock'])
    check('draft',draft)
    sql("INSERT INTO group_buy_activity(id,product_id,sku_id,group_price,group_size,start_time,end_time) VALUES(1,1,2,8,2,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY)")
    details=dict(deliveryType=2,pickupPointId=1,payMethod='mock')
    group=api('u/group-buy/launch',dict(details,activityId=1),user)
    gid=str(group['instanceId'])
    record('launch',orders=order_state(),stock=stock())
    def messages():
        sql("INSERT INTO message(user_id,type,title,content,link_url) SELECT user_id,1,'审核测试消息','测试工单已回复','/pagesC/buyer/index?tab=tickets' FROM `order` WHERE group_buy_instance_id IS NULL LIMIT 1")
        row=next(x for x in api('u/message/page',token=user)['list'] if x['title']=='审核测试消息')
        direct=api('u/message/'+str(row['id']),token=user)
        visit('pagesC/message/index')
        requests=[]
        buyer.on('request',lambda r:requests.append(1) if '/api/u/message/'+str(row['id'])==urlsplit(r.url).path else None)
        buyer.get_by_text('审核测试消息',exact=True).first.click()
        buyer.wait_for_url('**/message/detail**')
        buyer.wait_for_timeout(1000)
        snap('message')
        record('message',exists=direct['title']==row['title'],rendered=buyer.locator('.detail-card').count(),missing='消息不存在或已删除' in buyer.locator('body').inner_text(),detailRequests=len(requests))
        assert api('u/message/'+str(row['id']),token=user)['isRead']==1
        buyer.locator('.link-btn').click()
        buyer.wait_for_url('**/buyer/index?tab=tickets')
        record('messageRoute',read=True,tab='tickets')
    check('message',messages)
    def share():
        visit('pages/order/order')
        requests=[]
        buyer.on('request',lambda r:requests.append(1) if '/api/u/group-buy/'+gid==urlsplit(r.url).path else None)
        buyer.get_by_text('查看拼团',exact=True).first.click()
        buyer.wait_for_url('**/group-buy/detail**')
        buyer.wait_for_timeout(950)
        snap('group-entry')
        record('groupEntry',detailRequests=len(requests),actual=api('u/group-buy/'+gid,token=user)['currentSize'],visible=buyer.locator('.participants .section-title').inner_text(),copyButton=buyer.locator('.btn-share').count())
        friend=browser.new_page(viewport={'width':393,'height':852})
        links=[]
        friend.on('request',lambda r:links.append(1) if '/api/pub/group-buy/share/' in r.url else None)
        route='/pagesC/group-buy/share?code='+group['shareCode']
        buyer.context.grant_permissions(['clipboard-read','clipboard-write'],origin=url)
        buyer.locator('.btn-share').first.click()
        buyer.wait_for_timeout(450)
        actual=buyer.evaluate('navigator.clipboard.readText()')
        assert actual==url+'/#'+route, 'share URL differs'
        for path,name in [(actual[len(url):],'hash')]:
            friend.goto(url+path)
            friend.wait_for_load_state('networkidle')
            friend.wait_for_timeout(500)
            friend.screenshot(path=out/('share-'+name+'.png'),mask=[friend.locator('.leader-name,.leader-avatar,.member,.code-display')])
            record(name,landingHash=urlsplit(friend.url).fragment.split('?')[0],invitePage=friend.locator('.share-page').count(),detailRequests=len(links),showsProduct=friend.locator('.product-name').all_inner_texts(),shareValid=api('pub/group-buy/share/'+group['shareCode'])['currentSize']==1)
    check('share',share)
    phone='13800000002'
    api('pub/auth/sms/send',dict(phone=phone))
    other=api('pub/auth/login/sms',dict(phone=phone,code='1234'))['token']
    api('u/group-buy/'+gid+'/join',details,other)
    def settled():
        visit('pagesC/group-buy/detail?id='+gid)
        snap('group-success')
        record('group',instanceStatus=api('u/group-buy/'+gid,token=user)['status'],orders=order_state(),stock=stock(),label=buyer.locator('.status-card').inner_text())
        visit('pages/order/order')
        buyer.get_by_text('拼团中',exact=True).first.click()
        buyer.wait_for_timeout(750)
        snap('group-list')
        record('groupList',labels=buyer.locator('.order-card .status').all_inner_texts(),payNow=buyer.get_by_text('立即支付',exact=True).count())
    check('settled',settled)
    def cancel():
        orders=pending()
        n=next(x['orderNo'] for x in orders if x.get('groupBuyInstanceId'))
        api('u/order/'+n+'/cancel',{},user)
        instance=api('u/group-buy/'+gid,token=other)
        record('cancel',instanceStatus=instance['status'],size=instance['currentSize'],orders=order_state(),stock=stock())
    check('cancel',cancel)
    def early():
        sql("INSERT INTO group_buy_activity(id,product_id,sku_id,group_price,group_size,start_time,end_time) VALUES(2,1,2,8,2,NOW()+INTERVAL 1 DAY,NOW()+INTERVAL 2 DAY)")
        try:
            api('u/group-buy/launch',dict(details,activityId=2),user)
            raise AssertionError('future group launched')
        except (HTTPError,RuntimeError):
            record('future',accepted=False)
    check('early',early)
    def expired():
        sql("INSERT INTO user_coupon(user_id,coupon_id,status,expire_at) SELECT user_id,coupon_id,0,NOW()-INTERVAL 2 MINUTE FROM user_coupon WHERE status=1 LIMIT 1")
        record('expired',profileCount=api('u/user/profile',token=user)['couponCount'],usable=len(api('u/coupon/list?status=0',token=user)),expired=len(api('u/coupon/list?status=2',token=user)))
    check('expired',expired)
    def aftersale():
        staff=staff_login['token']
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
        png=(out/'message.png').read_bytes()
        submitted=buyer.request.post(merchant+'/api/admin/file/upload',headers={'Authorization':'Bearer '+staff},
            multipart={'file':dict(name='proof.png',mimeType='image/png',buffer=png)})
        assert submitted.ok
        proof=submitted.json()['data']
        api('admin/order/'+n+'/delivery',dict(courier='Test',phone='00000000000',eta='明日 10:00',proof=proof),staff)
        api('admin/order/'+n+'/ship',dict(deliveryType=1),staff)
        api(order+'/confirm',{},user)
        done=api(order,token=user)
        assert done['delivery']['signedBy']=='buyer' and done['delivery']['eta']=='明日 10:00'
        ref=done['delivery']['proof']
        assert ref.startswith('/static/admin/') and buyer.request.get(url+ref).body()==png
        def stamp(x):return str(x).replace('T',' ')[:19]
        assert stamp(done['deliveredAt'])<=stamp(done['delivery']['signedAt'])==stamp(done['finishedAt'])
        record('proof',sameBytes=True,chronological=True)
        visit('pagesB/order-detail/index?orderNo='+n)
        buyer.screenshot(path=out/'delivery.png',mask=[buyer.locator('.row .value')])
        api('u/buyer/invoice/'+n,dict(text='Test'),user)
        api('admin/invoice/'+n,dict(text='请补充开票相关信息',state='more'),staff)
        bill=next(x for x in api('u/buyer/bills',token=user) if x['orderNo']==n)
        assert bill['invoiceState']=='more'
        api('u/buyer/invoice/'+n,dict(text='Test updated'),user)
        api('admin/invoice/'+n,dict(text='已处理',state='issued',document='https://example.invalid/demo.pdf'),staff)
        bill=next(x for x in api('u/buyer/bills?q='+n,token=user) if x['orderNo']==n)
        record('invoice',state=bill['invoiceState'],document=bool(bill.get('document')),deliverySignedBy=done['delivery']['signedBy'])
        assert bill['invoiceState']=='issued'
        info=api('u/buyer/member',token=user)
        redeem=dict(index=0,requestKey='loyalty-sample',giftId=1,revision=info['gifts'][0]['revision'])
        for _ in range(2):api('u/buyer/redeem',redeem,user)
        member=api('u/buyer/member',token=user)
        record('redemption',stock=member['gifts'][0]['stock'],spent=len(member['spent']))
        assert len(member['spent'])==1 and member['gifts'][0]['stock']==0
        rid=api('u/refund',dict(orderNo=n,type=1,orderItemId=done['items'][0]['id'],quantity=1,reason='Bad fruit'),user)['refundNo']
        for _ in range(2):
            api('admin/refund/'+rid+'/approve',{},staff)
        state=api(order,token=user)
        refund=api('u/refund/'+rid,token=user)
        history=api('u/order/page?tab=aftersale',token=user)
        record('partial',paid=str(done['payAmount']),deliveryFee=str(done['deliveryFee']),refunded=str(refund['amount']),orderStatus=state['status'],refundStatus=state['refundStatus'],historyContains=any(o['orderNo']==n for o in history['list']),stock=stock())
        visit('pages/order/order')
        buyer.get_by_text('退款/售后',exact=True).click()
        buyer.wait_for_timeout(750)
        snap('partial-history')
        a=dict(itemId=done['items'][0]['id'],quantity=1,kind='resend',reason='缺件')
        api('u/buyer/replacement/'+n,dict(a,kind='replace'),user)
        first=api('admin/replacements',token=staff)[0]
        assert first['kind']=='replace'
        api('admin/replacements/'+str(first['id']),dict(state='rejected',text='改为补发'),staff)
        assert api(order,token=user)['items'][0]['availableQuantity']==1
        record('exchangeRejected',available=1)
        api('u/buyer/replacement/'+n,a,user)
        rep=api('admin/replacements',token=staff)[0]
        before=stock()
        for _ in range(2):api('admin/replacements/'+str(rep['id']),dict(state='sent',text='门店配送'),staff)
        api('u/buyer/received/'+str(rep['id']),{},user)
        detail=api(order,token=user)
        record('replacement',before=before,after=stock(),received=detail['replacements'][0]['state'],available=detail['items'][0]['availableQuantity'])
        assert before['sku']==stock()['sku']+1 and detail['items'][0]['availableQuantity']==0

    def window():
        sql("INSERT INTO group_buy_activity(id,product_id,sku_id,group_price,group_size,start_time,end_time) VALUES(3,1,2,8,2,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY)")
        group=api('u/group-buy/launch',dict(details,activityId=3),user)
        g=str(group['instanceId'])
        time.sleep(1.4)
        n=sql('SELECT order_no FROM `order` WHERE group_buy_instance_id='+g)
        api('u/order/'+n+'/pay',{},user)
        try:
            api('admin/order/'+n+'/accept',{},staff_login['token'])
            raise AssertionError('premature acceptance')
        except (HTTPError,RuntimeError):
            pass
        ins=api('u/group-buy/'+g,token=user)
        record('activeEarlyAcceptance',size=ins['currentSize'],target=ins['targetSize'],instance=ins['status'],orderStatus=api('u/order/'+n,token=user)['status'])
        joined=api('u/group-buy/'+g+'/join',details,other)
        api('u/order/'+joined['orderNo']+'/pay',{},other)
        api('admin/order/'+n+'/accept',{},staff_login['token'])
        ins=api('u/group-buy/'+g,token=user)
        record('paidGroup',size=ins['currentSize'],instance=ins['status'],order=api('u/order/'+n,token=user)['status'])
        assert ins['status']==2
    check('activeGroup',window)
    # Separate the synthetic payment scenarios by a full minute.
    time.sleep(65)
    check('afterSale',aftersale)
    def shipping():
        slot=api('pub/delivery-setting')['availableSlots'][0]
        activity=api('u/group-buy/launch',dict(deliveryType=1,addressId=1,deliveryTime=slot,payMethod='mock',activityId=1),user)
        n=sql('SELECT order_no FROM `order` WHERE group_buy_instance_id='+str(activity['instanceId']))
        order=api('u/order/'+n,token=user)
        record('shipping',baseFee=sql('SELECT base_fee FROM delivery_setting LIMIT 1'),freeThreshold=sql('SELECT free_amount FROM delivery_setting LIMIT 1'),deliveryType=order['deliveryType'],goods=str(order['goodsAmount']),pay=str(order['payAmount']),fee=str(order.get('deliveryFee')))
    time.sleep(2)
    check('shipping',shipping)
    def pages():
        uid='(SELECT MIN(id) FROM user)'
        rows=','.join(f"('RECORD{i:03}',{uid},5,1,2,1,1)" for i in range(101))
        sql('INSERT INTO `order`(order_no,user_id,status,pay_status,delivery_type,goods_amount,pay_amount) VALUES'+rows)
        rows=','.join(f"({uid},'TICKET{i:03}')" for i in range(51))
        sql('INSERT INTO feedback(user_id,content) VALUES'+rows)
        for path,term,size,field in [('tickets','TICKET',50,'content'),('bills','RECORD',100,'orderNo'),('member','RECORD',30,'orderNo')]:
            def fetch(i):
                data=api('u/buyer/'+path+'?q='+term+'&page='+str(i),token=user)
                return data['earned'] if path=='member' else data
            one,two=fetch(1),fetch(2)
            assert len(one)==size and len(two)==(30 if path=='member' else 1)
            assert not {x[field] for x in one}.intersection(x[field] for x in two)
            record(path+'Pages',first=len(one),second=len(two),overlap=0)
    check('historyPages',pages)
    browser.close()
    assert not results['pending']['containsPaid'] and not results['tabs']['visible']
    assert results['group']['instanceStatus']==1 and results['cancel']['instanceStatus']==3
    assert results['message']['rendered']==1 and results['groupEntry']['detailRequests']>0
    assert results['partial']['historyContains'] and results['expired']['profileCount']==0
    assert len(set(results['group']['stock'].values()))==1 and results['draft']['valueAfterReload']
    assert float(results['shipping']['fee'])==4
    assert not any(name.endswith('_exception') for name in results), 'Inspect incomplete scenarios'
