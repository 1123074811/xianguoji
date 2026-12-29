from playwright.sync_api import sync_playwright
import json
assert PROJECT.startswith('xgj-e2e-')
url='http://'+compose('port','user','80')
assert url.startswith('http://127.0.0.1:') and url!='http://127.0.0.1:5173'
sql('''UPDATE product SET is_recommend=1,max_price=18,total_stock=13 WHERE id=1;
    INSERT INTO product_sku(id,product_id,spec_name,price,stock,status,is_default,sort)
    VALUES(3,1,'1kg',18,3,1,0,2),(4,1,'2kg',32,0,1,0,3);
    INSERT INTO group_buy_activity(id,product_id,sku_id,group_price,start_time,end_time,status,group_size,valid_hours)
    VALUES(1,1,3,15,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 2 DAY,1,2,12);''')
results={}
def record(name,**data):
    results[name]=data
    print('CHECK',name,data,flush=True)
    (out/'result.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),'utf8')
with sync_playwright() as pw:
    browser=pw.chromium.launch()
    page=browser.new_page(viewport={'width':393,'height':852},has_touch=True,is_mobile=True)
    page.set_default_timeout(8000)
    errors=[]
    page.on('pageerror',lambda e:errors.append(str(e)[:90]))
    page.on('console',lambda msg:errors.append(msg.text[:90]) if msg.type=='error' else None)
    page.goto(url+'/',wait_until='networkidle')
    use_test_buyer(page,user)
    redis('SET','xgj:stock:sku:3','3')
    redis('SET','xgj:stock:sku:2','10')
    page.reload(wait_until='networkidle')
    add=page.locator('.goods-card .add-btn' if out.name.startswith('before') else '.goods-card .select-buy').first
    add.wait_for()
    page.screenshot(path=out/'home.png')
    req=[]
    page.on('request',lambda r:req.append(r.post_data_json) if r.method=='POST' and r.url.endswith('/api/u/cart') else None)
    add.tap()
    page.wait_for_timeout(1150)
    record('plus',path=page.url.split('#')[-1],errors=errors,posts=len(req))
    page.screenshot(path=out/'plus.png')
    if out.name.startswith('before'):
        assert 'goods-detail' in page.url and not req
        page.locator('.buy-now').first.tap()
        page.wait_for_timeout(1300)
        record('buy',path=page.url.split('#')[-1],cartPosts=req,items=len(api('u/cart/list',token=user)['items']))
        browser.close()
    else:
        def snap(name):
            page.wait_for_timeout(420)
            page.screenshot(path=out/(name+'.png'))
        def home():
            page.goto(url+'/#/pages/index/index')
            page.reload(wait_until='networkidle')
            page.locator('.goods-card').first.wait_for()
        assert 'goods-detail' not in page.url and not req
        assert page.locator('.quick-sheet').is_visible()
        assert page.locator('.choice.sold').is_disabled()
        sold=page.locator('.choice.sold').bounding_box()
        page.touchscreen.tap(sold['x']+12,sold['y']+12)
        assert '500g' in page.locator('.choice.chosen').inner_text()
        page.locator('.choice').filter(has_text='1kg').tap()
        plus=page.locator('.stepper uni-view').last
        for _ in range(4):plus.tap()
        assert page.locator('.stepper uni-text').inner_text()=='3'
        page.locator('.stepper uni-view').first.tap()
        assert '36.00' in page.locator('.subtotal').inner_text()
        snap('chosen')
        page.locator('.quick-sheet .confirm').tap()
        page.locator('.bag-note').first.wait_for()
        assert req==[dict(skuId=3,quantity=2)],req
        bag=api('u/cart/list',token=user)['items']
        assert len(bag)==1 and bag[0]['quantity']==2 and bag[0]['skuId']==3
        record('bag',posts=req,qty=bag[0]['quantity'],soldBlocked=True,limit=3)
        page.wait_for_timeout(1650)
        snap('added')
        add.tap()
        page.locator('.choice').filter(has_text='1kg').tap()
        assert '袋中 2' in page.locator('.quick-sheet .stock').inner_text()
        page.locator('.quick-sheet .direct').tap()
        page.wait_for_url('**/checkout/index?skuId=3&quantity=1')
        page.locator('.goods-item').first.wait_for()
        assert '1kg' in page.locator('.goods-item').first.inner_text()
        assert len(req)==1 and api('u/cart/list',token=user)['items']==bag
        snap('direct')
        home()
        page.locator('.goods-card .goods-name').first.tap()
        page.locator('.buy-tabs').wait_for()
        page.locator('.detail-step uni-view').last.tap()
        page.locator('.buy-tabs .tab').last.tap()
        assert page.locator('.spec-item').count()==1 and '1kg' in page.locator('.spec-item').inner_text()
        page.locator('.buy-tabs .tab').first.tap()
        assert page.locator('.detail-step uni-text').inner_text()=='2'
        snap('details')
        page.locator('.buy-now').first.tap()
        page.wait_for_url('**/checkout/index?skuId=2&quantity=2')
        page.locator('.goods-item').first.wait_for()
        assert '500g' in page.locator('.goods-item').first.inner_text()
        assert len(req)==1 and api('u/cart/list',token=user)['items']==bag
        record('detail',productPage=True,quantity=2,cartUnchanged=True)
        home()
        page.locator('.links').get_by_text('限时拼团').tap()
        page.locator('.launch').wait_for()
        snap('groups')
        page.locator('.launch').tap()
        page.wait_for_url('**/checkout/index?groupBuyActivityId=1')
        page.locator('.gb-banner').wait_for()
        assert '1kg' in page.locator('.goods-item').first.inner_text()
        page.get_by_text('到店自提',exact=True).first.tap()
        page.wait_for_timeout(550)
        assert '15.00' in page.locator('.bottom-bar .price').inner_text()
        snap('group-quote')
        record('group',quote=15,spec='1kg',console=errors)
        page.get_by_text('请选择自提点',exact=True).first.tap()
        page.locator('.pickup-card').first.tap()
        page.locator('.address-info').filter(has_text='Test pickup').first.wait_for()
        page.get_by_text('提交订单',exact=True).first.wait_for()
        page.locator('.submit-btn').tap()
        page.wait_for_url('**/group-buy/detail?id=*')
        page.wait_for_timeout(1100)
        assert page.locator('.action-bar').bounding_box()['y']+page.locator('.action-bar').bounding_box()['height'] <= 852
        page.screenshot(path=out/'launched.png',mask=[page.locator('.gb-detail .code')])
        assert sql("SELECT COUNT(*) FROM `order` WHERE pay_amount=15 AND group_buy_instance_id IS NOT NULL AND pay_status=1")=='1'
        record('launch',paid=15,orders=1)
        assert sql("SELECT stock FROM product_sku WHERE id=3")=='2'
        code=sql("SELECT share_code FROM group_buy_instance LIMIT 1")
        phone='13800000009'
        api('pub/auth/sms/send',{'phone':phone})
        second=api('pub/auth/login/sms',{'phone':phone,'code':'1234'})['token']
        guest=browser.new_page(viewport={'width':393,'height':852},has_touch=True,is_mobile=True)
        guest.set_default_timeout(8500)
        guest.on('pageerror',lambda err:errors.append(str(err)[:100]))
        guest.goto(url+'/',wait_until='networkidle')
        use_test_buyer(guest,second)
        guest.reload(wait_until='networkidle')
        guest.locator('.links').get_by_text('限时拼团').tap()
        guest.locator('.code input').fill(code.lower())
        guest.locator('.lookup').tap()
        guest.locator('.btn-join').tap()
        guest.locator('.gb-banner').wait_for()
        guest.get_by_text('到店自提',exact=True).first.tap()
        guest.get_by_text('请选择自提点',exact=True).first.tap()
        guest.locator('.pickup-card').first.tap()
        guest.locator('.address-info').filter(has_text='Test pickup').first.wait_for()
        guest.get_by_text('提交订单',exact=True).first.wait_for()
        guest.locator('.submit-btn').tap()
        guest.wait_for_url('**/group-buy/detail?id=*')
        guest.wait_for_timeout(1100)
        assert sql("SELECT COUNT(*) FROM `order` WHERE pay_amount=15 AND group_buy_instance_id IS NOT NULL AND pay_status=1")=='2'
        assert sql('SELECT status FROM group_buy_instance LIMIT 1')=='2'
        assert sql("SELECT stock FROM product_sku WHERE id=3")=='1' and redis('GET','xgj:stock:sku:3')=='1'
        record('joined',viaCode=True,orders=2,paidTotal=30,status=2,stock=1)
        guest.screenshot(path=out/'group-complete.png',mask=[guest.locator('.code-text')])
        assert not errors,errors
        api('u/coupon/1/receive', {}, user)
        claim = api('u/coupon/list?status=0',token=user)[0]
        dto=dict(deliveryType=2,pickupPointId=1,directBuy=dict(skuId=3,quantity=1),userCouponId=claim['id'])
        quote=api('u/order/preview',dto,user)
        assert Decimal(quote['payAmount'])==Decimal('15.30')
        auth={'Authorization':'Bearer '+user}
        for change in [dict(directBuy=dict(skuId=3,quantity=2)),dict(cartItemIds=[bag[0]['id']]),dict(directBuy=dict(skuId=3,quantity=0))]:
            assert page.request.post(url+'/api/u/order/preview',headers=auth,data=dict(dto,**change)).json()['code']!=0
        purchase=dict(dto,payMethod='mock',expectedAmount=15.30)
        assert page.request.post(url+'/api/u/order/submit',headers=auth,data=dict(purchase,expectedAmount=11)).json()['code']!=0
        assert sql('SELECT stock FROM product_sku WHERE id=3')=='1' and sql('SELECT status FROM user_coupon LIMIT 1')=='0'
        no=api('u/order/submit',purchase,user)['orderNo']
        assert page.request.post(url+'/api/u/order/submit',headers=auth,data=purchase).json()['code']!=0
        assert sql('SELECT COUNT(*) FROM `order` WHERE group_buy_instance_id IS NULL')=='1'
        assert sql('SELECT stock FROM product_sku WHERE id=3')=='0' and redis('GET','xgj:stock:sku:3')=='0'
        assert sql('SELECT status FROM user_coupon LIMIT 1')=='1'
        assert api('u/cart/list',token=user)['items'][0]['quantity']==2
        record('direct',unit=18,qty=1,discount=2.70,payable=15.30,inBag=2,duplicateRejected=True,stock=0)
        api('u/order/'+no+'/cancel',{},user)
        assert sql('SELECT stock FROM product_sku WHERE id=3')=='1' and redis('GET','xgj:stock:sku:3')=='1'
        assert sql('SELECT status FROM user_coupon LIMIT 1')=='0'
        record('cancel',stock=1,couponRestored=True,errors=errors)
        # Guest selects a SKU and quantity before login; login must retain the purchase intent.
        anon=browser.new_page(viewport={'width':393,'height':852},has_touch=True,is_mobile=True)
        anon.set_default_timeout(10000)
        anon.goto(url+'/',wait_until='networkidle')
        anon.locator('.goods-card .select-buy').first.tap()
        anon.locator('.stepper uni-view').last.tap()
        anon.locator('.quick-sheet .direct').tap()
        anon.locator('.agreement-checkbox').tap()
        anon.locator('.phone-prefix').wait_for()
        anon.locator('.input-group input').fill('13800000008')
        with anon.expect_response('**/api/pub/auth/sms/send') as sms:
            anon.locator('.get-code-btn').tap()
        assert sms.value.json()['code']==0
        anon.locator('.code-group input').fill('1234')
        anon.locator('.login-btn').tap()
        anon.wait_for_url('**/checkout/index?skuId=2&quantity=2')
        anon.locator('.goods-item').first.wait_for()
        assert '500g' in anon.locator('.goods-item').first.inner_text()
        assert len(api('u/cart/list',token=user)['items'])==1
        assert sql('SELECT COUNT(*) FROM cart_item')=='1'
        record('login',returnedToCheckout=True,quantity=2,sku=2)
        anon.goto(url+'/#/pages/index/index')
        anon.reload(wait_until='networkidle')
        anon.locator('.select-buy').first.tap()
        anon.locator('.choice').filter(has_text='1kg').tap()
        anon.locator('.quick-close').tap()
        anon.locator('.links').get_by_text('限时拼团').tap()
        anon.locator('.mine').tap()
        anon.wait_for_url('**/pages/order/order**')
        active=anon.locator('.tab-item.active').filter(has_text='我的拼团')
        active.wait_for()
        anon.wait_for_timeout(550)
        anon.screenshot(path=out/'my-groups.png')
        assert active.bounding_box()['x'] < 393
        anon.locator('.browse-groups').tap()
        anon.locator('.mine').wait_for()
        record('orders',opened=True,returnedToGroups=True)
        print('HOME OK',flush=True)
        browser.close()
