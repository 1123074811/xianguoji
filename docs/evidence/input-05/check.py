from playwright.sync_api import sync_playwright
import json
assert PROJECT.startswith('xgj-e2e-')
url='http://'+compose('port','user','80')
merchant='http://'+compose('port','merchant','80')
assert url.startswith('http://127.0.0.1:')
before=out.name.startswith('before')
results={}
def record(key,value):
    results[key]=value
    (out/'result.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),'utf8')
    print(key,value,flush=True)

with sync_playwright() as pw:
    b=pw.chromium.launch()
    page=b.new_page(viewport={'width':393,'height':852})
    page.set_default_timeout(7000)
    errors=[]
    page.on('pageerror',lambda exc:errors.append(type(exc).__name__))
    page.goto(url+'/')
    page.wait_for_load_state('networkidle')
    use_test_buyer(page,user)
    page.goto(url+'/#/pagesC/address/index')
    page.reload()
    page.wait_for_load_state('networkidle')
    phone=page.locator('.form-grid input').nth(1)
    name=page.locator('.form-grid input').first
    detail=page.locator('.form-item textarea').last
    name.fill('111')
    phone.fill('1'*26)
    detail.fill('1'*48)
    requests=[]
    page.on('request',lambda req:requests.append(1) if req.method=='POST' and req.url.endswith('/u/address') else None)
    page.locator('.save-btn').click()
    page.wait_for_timeout(350)
    record('form',dict(phoneLength=len(phone.input_value()),posts=len(requests),pageErrors=errors))
    page.screenshot(path=out/'form.png')
    auth={'Authorization':'Bearer '+user}
    endpoint=url+'/api/u/address'
    valid=dict(consignee='测试收件人',phone='13800000001',province='浙江省',city='杭州市',district='西湖区',detail='文三路100号',isDefault=1)
    res=page.request.post(endpoint,headers=auth,data=dict(valid,phone='1'*26))
    record('phone26',dict(status=res.status,code=res.json()['code'],saved=len(api('u/address/list',token=user))))
    if before:
        b.close()
    else:
        assert res.status==400 and len(phone.input_value())<=11 and not requests and not errors
        assert page.locator('.field-error').is_visible()
        phone.fill(valid['phone'])
        page.locator('.save-btn').click()
        assert '联系人' in page.locator('.field-error').inner_text()
        paste=page.locator('.paste-row textarea').last
        paste.fill('收件人：测试收件人\n手机号：13800000001\n地区：浙江省杭州市西湖区\n详细地址：文三路100号')
        page.locator('.paste-btn').click()
        page.wait_for_timeout(1650)
        page.locator('.save-btn').click()
        page.locator('.address-card').first.wait_for()
        page.wait_for_timeout(1800)
        page.screenshot(path=out/'saved.png',mask=[page.locator('.address-list .phone')])
        rows=api('u/address/list',token=user)
        assert len(rows)==1 and rows[0]['isDefault']==1 and len(requests)==1
        key=str(rows[0]['id'])
        record('saved',dict(count=len(rows),default=rows[0]['isDefault'],posts=len(requests)))
        bad=[dict(consignee='111'),dict(consignee='甲'*33),dict(phone='12345678901'),dict(detail='111'),
             dict(detail='街'*129),dict(city='市'*33),dict(tag='字'*17),dict(district=' '),dict(province='省'*33),
             dict(longitude=181,latitude=20),dict(latitude=32),dict(isDefault=2)]
        for change in bad:
            for method,path in [('POST',endpoint),('PUT',endpoint+'/'+key)]:
                res=page.request.fetch(path,method=method,headers=auth,data=dict(valid,**change))
                assert res.status==400 and res.json()['code']==4000,(method,list(change),res.status)
        assert api('u/address/list',token=user)==rows
        record('badAddress',dict(invalidCreate=len(bad),invalidUpdate=len(bad),unchanged=True))
        good=dict(valid,consignee="O'Neil",longitude=120.1234567,latitude=30.2876543,detail='路'*128)
        assert page.request.put(endpoint+'/'+key,headers=auth,data=good).status==200
        assert api('u/address/list',token=user)[0]['consignee']==good['consignee']
        assert page.request.put(endpoint+'/'+key,headers=auth,data=valid).status==200
        assert api('u/address/list',token=user)[0].get('longitude') is None
        record('edit',dict(apostrophe=True,detail128=True,clearCoordinates=True))
        assert page.request.post(endpoint,headers=auth,data=dict(valid,detail='文三路101号',isDefault=0)).json()['code']==0
        second=next(str(row['id']) for row in api('u/address/list',token=user) if str(row['id'])!=key)
        assert page.request.put(endpoint+'/'+second+'/default',headers=auth).json()['code']==0
        assert [str(x['id']) for x in api('u/address/list',token=user) if x['isDefault']]==[second]
        assert page.request.delete(endpoint+'/'+second,headers=auth).json()['code']==0
        assert [str(x['id']) for x in api('u/address/list',token=user) if x['isDefault']]==[key]
        record('default',dict(switched=True,reassignedOnDelete=True))
        cases=[('put','user/profile' ,dict(nickname='甲'*65)),('put','user/profile',dict(gender=5)),
               ('post','cart',dict(quantity=10000,skuId=2)),('put','cart/selected',dict(ids=[2],selected=2)),
               ('post','feedback',dict(content='测试',contact='字'*65)),
               ('post','order/preview',dict(deliveryType=1,userRemark='字'*256)),
               ('post','group-buy/launch',dict(activityId=1,deliveryType=3)),
               ('post','refund',dict(orderNo='X',type=3,reason='测试'))]
        for method,path,data in cases:
            res=page.request.fetch(url+'/api/u/'+path,method=method.upper(),headers=auth,data=data)
            assert res.status==400 and res.json()['code']==4000,(path,res.status)
        record('fields',len(cases))
        assert page.request.get(url+'/api/pub/product/page?size=101').status==400
        assert page.request.get(url+'/api/pub/product/page?page=0').status==400
        assert page.request.get(url+'/api/pub/product/page?size=100').status==200
        assert page.request.get(endpoint+'/list').status==401
        assert page.request.get(url+'/api/pub/product/page',headers={'Origin':'https://example.invalid'}).status==403
        assert page.request.post(endpoint,headers=auth,data={'detail':'a'*(513*1024)}).status==413
        headers=page.request.get(url+'/').headers
        assert headers['x-frame-options']=='DENY' and 'script-src' in headers['content-security-policy']
        assert 'no-store' in page.request.get(endpoint+'/list',headers=auth).headers['cache-control']
        record('network',dict(pageBounds=True,unauthenticated=401,unlistedOrigin=403,body513KiB=413,htmlPolicy=True,noStore=True))
        admin={'Authorization':'Bearer '+staff_login['token']}
        for payload in [dict(name='字'*129),dict(skus=[dict(price='9.999',specName='盒')]),dict(skus=[dict(price=9,stock=-1,specName='包')])]:
            res=page.request.put(merchant+'/api/admin/product/1',headers=admin,data=payload)
            assert res.status==400 and res.json()['code']==4000
        assert page.request.put(merchant+'/api/admin/product/1',headers=admin,data=dict(description='<p>商品<strong>鲜果</strong></p>')).status==200
        assert '<strong>鲜果</strong>' in api('pub/product/1')['description']
        record('merchant',dict(invalidProduct=3,richText=True))
        for path,payload in [('category',dict(name='甲'*33)),('coupon',dict(name='甲'*65)),('group-buy',dict(groupSize=1)),('pickup-point',dict(longitude=181))]:
            res=page.request.post(merchant+'/api/admin/'+path,headers=admin,data=payload)
            assert res.status==400 and res.json()['code']==4000,(path,res.status)
        record('merchantLimits',4)
        seller=b.new_page(viewport={'width':1366,'height':860})
        seller.set_default_timeout(9000)
        seller.on('pageerror',lambda exc: errors.append(type(exc).__name__))
        seller.goto(merchant+'/login',wait_until='domcontentloaded')
        account=seller.locator('#account')
        assert account.get_attribute('maxlength')=='32'
        account.screenshot(path=out/'account.png')
        seller.evaluate("v=>{localStorage.setItem('admin_token',v.token);localStorage.setItem('admin_info', JSON.stringify(v.userInfo))}",staff_login)
        seller.goto(merchant+'/campaign/coupon/create',wait_until='domcontentloaded')
        title=seller.get_by_placeholder('请输入优惠券名称',exact=False).first
        assert title.get_attribute('maxlength')=='64'
        title.fill('示例优惠券')
        seller.screenshot(path=out/'coupon.png',clip=dict(x=260,y=0,width=1100,height=415))
        seller.goto(merchant+'/goods/edit/1',wait_until='domcontentloaded')
        assert seller.get_by_placeholder('请输入商品名称').first.get_attribute('maxlength')=='128'
        editor=seller.locator('.editor-content').first
        editor.get_by_text('鲜果',exact=True).first.wait_for()
        editor.screenshot(path=out/'editor.png')
        record('merchantUi',dict(account=32,coupon=64,product=128,richText=True))
        png=(out/'form.png').read_bytes()
        for mime in ('image/png','image/jpeg'):
            res=page.request.post(merchant+'/api/admin/file/upload',headers=admin,
                multipart={'file':dict(name='proof.png',mimeType=mime,buffer=png)})
            assert res.json()['code']==(0 if mime=='image/png' else 4000),(mime,res.status,res.json()['code'])
        record('upload',dict(png=True,inconsistentMimeRejected=True))
        res=page.request.post(url+'/api/u/order/preview',headers=auth,data={'deliveryType':1.5})
        if out.name.startswith('strict'):
            assert res.status==400 and res.json()['code']==4000
        record('fractionalInteger',dict(status=res.status,code=res.json()['code']))
        staffUrl=merchant+'/api/admin/staff'
        import secrets
        password=secrets.token_hex(10)+'Ab9'
        res=page.request.post(staffUrl,headers=admin,data=dict(name='Test',role='packer',username='packertest',password=password))
        assert res.status==200 and res.json()['code']==0,res.status
        sid=sql("SELECT id FROM staff WHERE username='packertest'")
        key=secrets.token_hex(16)
        answer=secrets.token_hex(2)
        redis('SET','captcha:'+key,answer,'EX','60')
        login=api('pub/admin/login',dict(username='packertest',password=password,captchaKey=key,captchaCode=answer))
        packer={'Authorization':'Bearer '+login['token']}
        assert page.request.get(staffUrl+'/me/security',headers=packer).status==200
        res=page.request.get(merchant+'/api/admin/inventory?productId=1',headers=packer)
        assert res.status in (400,403) and res.json()['code']!=0,res.status
        def loginAgain():
            key=secrets.token_hex(16)
            redis('SET','captcha:'+key,answer,'EX','60')
            return api('pub/admin/login',dict(username='packertest',password=password,captchaKey=key,captchaCode=answer))
        def refreshStatus(session):
            return page.request.post(merchant+'/api/pub/auth/refresh',data=dict(refreshToken=session['refreshToken'])).status
        other=loginAgain()
        assert page.request.post(staffUrl+'/me/logout-others',headers=packer).json()['code']==0
        assert page.request.get(staffUrl+'/me/security',headers=packer).status==200
        def staffHeaders(session):
            return {'Authorization':'Bearer '+session['token']}
        oldAccess=page.request.get(staffUrl+'/me/security',headers=staffHeaders(other)).status
        oldRefresh=refreshStatus(other)
        extra=loginAgain()
        assert page.request.post(merchant+'/api/admin/auth/logout',headers=staffHeaders(extra)).json()['code']==0
        ownRefresh=refreshStatus(extra)
        record('exit',dict(otherAccess=oldAccess,otherRefresh=oldRefresh,logoutRefresh=ownRefresh))
        if out.name.startswith('sessions'):
            assert (oldAccess,oldRefresh,ownRefresh)==(401,401,401)
            live=loginAgain()
            renewed=api('pub/auth/refresh',dict(refreshToken=live['refreshToken']))
            assert refreshStatus(live)==401
            assert page.request.get(staffUrl+'/me/security',headers=staffHeaders(renewed)).status==200
            assert page.request.post(merchant+'/api/admin/auth/logout',headers=staffHeaders(renewed)).json()['code']==0
            assert page.request.get(staffUrl+'/me/security',headers=staffHeaders(live)).status==401
            assert refreshStatus(renewed)==401
            record('rotation',dict(renewed=True,usedRefreshRejected=True,logoutRevokedBoth=True))
        assert page.request.put(staffUrl+'/'+sid,headers=admin,data={'status':0}).status==200
        assert page.request.get(staffUrl+'/me/security',headers=packer).status==401
        res=page.request.post(merchant+'/api/pub/auth/refresh',data=dict(refreshToken=login['refreshToken']))
        assert res.status==401,res.status
        record('staff',dict(ownInfo=True,inventoryDenied=True,disabledSessionRejected=True,disabledRefreshRejected=True))
        assert not errors
        b.close()
        print('checks OK')
