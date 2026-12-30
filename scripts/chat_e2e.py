"""Chat regression checks invoked with TEST_CHAT=1 by docker-e2e.py on its disposable stack."""
import base64
import json
import os
import secrets
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen


def verify_chat(api, sql, redis, compose, no, user, staff_login, browser_mode):
    staff = staff_login['token']
    uid = int(sql("SELECT user_id FROM `order` LIMIT 1"))
    url = 'http://' + compose('port','app','8080') + '/api/'
    assert url.startswith('http://127.0.0.1:')
    session = 'admin/chat/session?userId=' + str(uid)
    reply = 'admin/chat/reply?userId=' + str(uid)

    def put(path, ids, token):
        req = Request(url+path, data=json.dumps(ids).encode(), method='PUT',
                      headers={'Authorization':'Bearer '+token,'Content-Type':'application/json',
                               'User-Agent':'XGJ-Integration-Test/1.0'})
        with urlopen(req,timeout=10) as response:
            assert json.load(response)['code']==0

    def rejected(path, data, token):
        try:
            api(path,data,token)
        except HTTPError as exc:
            code=json.load(exc)['code']
        except RuntimeError as exc:
            code=int(str(exc).split(': ')[1].split()[0])
        else:
            raise AssertionError('unexpected success '+path)
        assert code in [4090,4030,4040],code

    def ask(text, **extra):
        api('u/chat/send',dict(msgType='text',content=text,**extra),user)
        return api('u/chat/messages?size=1',token=user)['list'][0]

    def snapshot():
        return sql("""SELECT status,pay_amount,pay_status,(SELECT COUNT(*) FROM refund),
                    (SELECT stock FROM product_sku WHERE id=2),(SELECT status FROM user_coupon LIMIT 1)
                    FROM `order` ORDER BY id""")

    before=snapshot()
    sql(f"INSERT INTO `order`(order_no,user_id,status,pay_status,delivery_type,goods_amount,pay_amount,delivery_fee) VALUES ('other87654321',{uid+100},3,1,1,21,21,0),('second87654321',{uid},3,1,1,21,21,0)")
    options=ask('申请售后')['cards']
    assert [x['orderNo'] for x in options if x['kind']=='order']==['second87654321',no]
    assert options[0]['afterSale']
    assert '配送中' in ask('查询此订单',orderNo='second87654321')['content']
    rejected('u/chat/send',dict(msgType='text',content='查订单',orderNo='other87654321'),user)
    assert '未找到' in ask('订单 other87654321')['content']
    assert '备货中' in ask('查询此订单',orderNo=no)['content']
    sql("DELETE FROM `order` WHERE order_no IN ('second87654321','other87654321')")
    print('PASS multiple orders, switching, foreign order hidden and explicit binding denied',flush=True)
    assert '备货中' in ask('查订单')['content']
    assert '17.00' in ask('退款进度')['content']
    rejected('u/chat/send',dict(msgType='text',content='查订单',orderNo='unknown'),user)
    assert '未找到' in ask('查询订单 87654321009876')['content']
    assert '0 张未使用' in ask('怎么用优惠券')['content']
    assert ask('这个规格还有货吗',productId=1,skuId=2)['cards'][0]['skuId']==2
    assert '39.00' in ask('配送与自提')['content']
    assert 'Test pickup' in ask('自提点')['content']
    assert '营业' in ask('营业时间')['content']
    sql('UPDATE shop SET is_open=0 WHERE id=1')
    assert '当前休息' in ask('营业时间')['content']
    sql('UPDATE shop SET is_open=1 WHERE id=1')
    assert '当前营业' in ask('营业时间')['content']
    print('PASS shop closed and reopened based on stored status',flush=True)
    snack=ask('我想买点零食')
    assert '没找到符合条件的在售零食' in snack['content'] and not snack.get('cards')
    sql("INSERT INTO category(id,parent_id,name,status) VALUES(901,0,'休闲零食',1),(902,901,'饼干',1)")
    assert sql("SELECT name FROM category WHERE id=901")=='休闲零食'
    sql("INSERT INTO product(id,name,category_id,main_image,min_price,max_price,total_stock,status) VALUES(901,'燕麦饼干',902,'/static/images/logo.png',12,12,3,1)")
    sql("INSERT INTO product_sku (id,product_id,spec_name,price,stock,status) VALUES(901,901,'200g',12,3,1)")
    shortage=ask('23元以内买两盒零食')
    assert not shortage.get('cards') and '超出 ¥1.00' in shortage['content']
    result=ask('24元以内买两盒零食')
    cards=result.get('cards') or []
    assert [(c['skuId'],c['subtotal']) for c in cards]==[(901,'24.00')],result['content']
    assert not ask('预算改到23元').get('cards')
    assert ask('那一盒呢')['cards'][0]['title']=='燕麦饼干'
    assert ask('改到24元')['cards'][0]['skuId']==901
    sql("UPDATE category SET status=0 WHERE id=901")
    assert not ask('第一个还有吗').get('cards')
    assert not ask('我想买点零食').get('cards')
    sql("UPDATE category SET status=1 WHERE id=901")
    sql("UPDATE product_sku SET stock=0 WHERE id=901")
    assert not ask('我想买点零食').get('cards')
    sql('DELETE FROM product_sku WHERE id=901')
    sql('DELETE FROM product WHERE id=901')
    sql('DELETE FROM category WHERE id IN (901,902)')
    print('PASS snack search: no match, category, subtotal 24, budget 23, hidden parent and sold out',flush=True)
    assert ask('不要转人工')['actorKind']=='ASSISTANT'
    assert '18.00' not in ask('18元以内推荐两盒水果')['content']
    assert not ask('18元以内推荐两盒水果').get('cards')
    sql("INSERT INTO product_sku (id,product_id,spec_name,price,stock,status) VALUES(3,1,'1kg',12,3,1),(4,1,'off',1,9,0)")
    cards=ask('30元以内推荐两盒水果')['cards']
    assert [r['subtotal'] for r in cards]==['20.00','24.00'],cards
    assert not ask('第二款改成三盒').get('cards')
    assert ask('预算改到36元')['cards'][0]['subtotal']=='36.00'
    assert not ask('改成4盒').get('cards')
    assert ask('那两盒呢')['cards'][0]['skuId']==3
    assert ask('第一个呢')['cards'][0]['subtotal']=='20.00'
    assert '备货中' in ask('查订单')['content']
    assert '哪种商品' in ask('第一款改成三盒')['content']
    ask('30元以内推荐两盒水果')
    sql("UPDATE chat_session SET updated_at=NOW()-INTERVAL 11 MINUTE")
    assert '哪种商品' in ask('那两盒呢')['content']
    ask('18元以内推荐两盒水果')
    assert [c['subtotal'] for c in ask('改到24元')['cards']]==['20.00','24.00']
    ask('30元以内推荐两盒水果')
    print('PASS quantity, budget, selected SKU, back to first choice, empty results, topic switch, expiry',flush=True)
    sql('UPDATE product_sku SET price=14 WHERE id=3')
    updated=ask('第二个还有吗')['cards'][0]
    assert updated['price']=='14.00' and updated['subtotal']=='28.00', updated
    sql('UPDATE product_sku SET price=16 WHERE id=3')
    assert not ask('第二个还有吗').get('cards')
    sql('UPDATE product_sku SET price=12 WHERE id=3')
    print('PASS repriced second SKU from 12 to 14 to 16, subtotal 28 then over budget',flush=True)
    sql('UPDATE product_sku SET stock=0 WHERE id=3')
    assert '售罄' in ask('第二个还有吗')['content']
    sql('DELETE FROM product_sku WHERE id IN (3,4)')
    print('PASS live order, refund, delivery, pickup, shop, budget, quantity, disabled SKU and stock refresh',flush=True)

    api('admin/chat/faq',dict(question='怎么保存',aliases='保存方法',answer='隔离测试答案',source='fixture'),staff)
    faq=api('admin/chat/faq',token=staff)[0]
    assert '隔离测试答案' not in ask('怎么保存')['content']
    path='admin/chat/faq/'+str(faq['id'])
    api(path+'/publish?version=1',{},staff)
    assert '隔离测试答案' in ask('保存方法')['content']
    api(path+'/withdraw?version=2',{},staff)
    assert '隔离测试答案' not in ask('保存方法')['content']
    print('PASS FAQ draft, publish, alias match and withdrawal',flush=True)

    data=dict(msgType='text',content='查订单',clientMessageId='replay')
    sent=api('u/chat/send',data,user)
    assert api('u/chat/send',data,user)['id']==sent['id']
    rejected('u/chat/send',dict(data,content='changed'),user)
    assert sql("SELECT COUNT(*) FROM chat_message WHERE client_id='replay'")=='1'
    sql(f"""INSERT INTO chat_message(user_id,sender_type,content,created_at,is_read)
        VALUES """+','.join(f"({uid},1,'old{i}',NOW(),0)" for i in range(205)))
    latest=api('u/chat/messages?size=100',token=user)['list']
    last=latest[-1]['id']
    assert last==int(sql('SELECT MAX(id) FROM chat_message'))
    assert sql(f'SELECT is_read FROM chat_message WHERE id={last}')=='0'
    put('u/chat/read',[last],user)
    assert sql(f'SELECT is_read FROM chat_message WHERE id={last}')=='1'
    assert sql(f'SELECT is_read FROM chat_message WHERE id={last-1}')=='0'
    older=api('u/chat/messages?size=100&beforeId='+str(latest[0]['id']),token=user)['list']
    assert older[-1]['id']==latest[0]['id']-1
    for i in range(0,205,40):
        assert len(api(f'u/chat/messages?size=40&afterId={last-205+i}',token=user)['list'])==min(40,205-i)
    print('PASS idempotent retry, changed payload conflict, 205 same-second messages, cursor and sparse read',flush=True)

    # Match the staff password policy even when the random hex has no letters.
    password=secrets.token_hex(14)+'Aa1'
    api('admin/staff',dict(username='helper',name='店员',password=password,role='admin',phone='13800000009'),staff)
    key,answer=secrets.token_hex(16),secrets.token_hex(2)
    redis('SET','captcha:'+key,answer,'EX','60')
    staff2=api('pub/admin/login',dict(username='helper',password=password,captchaKey=key,captchaCode=answer))['token']
    def status():
        return api('u/chat/session',token=user)
    original=ask('查订单')
    payload=dict(msgType='text',content='有帮助',replyToId=original['id'],clientMessageId='helpful')
    feedback=api('u/chat/send',payload,user)
    assert api('u/chat/send',payload,user)['id']==feedback['id']
    rejected('u/chat/send',dict(payload,content='没解决',clientMessageId='oldReply'),user)
    old=ask('怎么联系人工客服')
    assert '不客气' in ask('谢谢')['content']
    rejected('u/chat/send',dict(msgType='text',content=old['cards'][0]['request'],replyToId=old['id']),user)
    assert status()['state']=='AI_ACTIVE'
    print('PASS feedback retry deduplicated and stale feedback or stale application rejected',flush=True)
    first=ask('能帮我看看吗')
    assert first['cards'][0].get('recovery') and not first['cards'][0].get('confirm')
    assert ask('还是那个问题')['cards'][0]['confirm']
    assert '继续' in ask('暂时不用')['content']
    assert not ask('帮我看看')['cards'][0].get('confirm')
    sql("UPDATE chat_message SET created_at=DATE_SUB(NOW(),INTERVAL 11 MINUTE) ORDER BY id DESC LIMIT 1")
    assert not ask('帮我看看')['cards'][0].get('confirm')
    assert '备货中' in ask('谢谢，查订单')['content']
    assert not ask('能帮我看看吗')['cards'][0].get('confirm')
    assert status()['state']=='AI_ACTIVE'
    print('PASS consecutive misses prompt for consent, refusal, expiry and answered question reset the prompt',flush=True)
    assert ask('怎么联系人工客服')['cards'][0]['confirm']
    assert '继续' in ask('不用了')['content']
    assert status()['state']=='AI_ACTIVE'
    ask('你好')
    ask('好')
    assert status()['state']=='AI_ACTIVE'
    assert ask('怎么联系人工客服')['cards'][0]['confirm']
    sql("UPDATE chat_message SET created_at=DATE_SUB(NOW(),INTERVAL 11 MINUTE) ORDER BY id DESC LIMIT 1")
    ask('好的')
    assert status()['state']=='AI_ACTIVE'
    assert ask('坏了，怎么办')['cards'][0]['confirm']
    assert '申请已提交' in ask('好')['content']
    version=status()['version']
    assert status()['state']=='QUEUED'
    assert api('admin/chat/users?filter=QUEUED',token=staff)['list'][0]['reason']=='售后咨询'
    assert api(session,dict(action='claim',version=version),staff)=='HUMAN_ACTIVE'
    assert api(session,dict(action='close',version=version+1),staff)=='CLOSED'
    ask('查订单')
    initial=status()
    assert initial['state']=='AI_ACTIVE'
    print('PASS chat yes/no only answers the latest explicit offer, generic or expired confirmations never queued',flush=True)
    for q in ['人工客服几点上班','怎么联系人工客服','我还是没解决','有一盒坏了，只退一盒']:
        offer=ask(q)
        assert offer['actorKind']=='ASSISTANT' and offer['cards'][0]['kind']=='requestStaff'
        assert status()==initial
    assert '申请' in offer['cards'][0]['request']
    assert '备货中' in ask('不要转人工，查订单')['content']
    assert status()==initial
    for action in ['handoff','resume','claim','close']:
        rejected('u/chat/session',dict(action=action,version=initial['version']),user)
    assert status()==initial
    record=dict(msgType='text',content=offer['cards'][0]['request'],version=initial['version'],clientMessageId='ask_staff',orderNo=no)
    mid=api('u/chat/send',record,user)['id']
    assert api('u/chat/send',record,user)['id']==mid
    rejected('u/chat/send',dict(record,clientMessageId='stale_offer'),user)
    rows=api('u/chat/messages?size=2',token=user)['list']
    assert [r['actorKind'] for r in rows]==['BUYER','ASSISTANT']
    assert '申请已提交' in rows[1]['content']
    s=status()
    assert s['version']==initial['version']+1
    print('PASS ambiguous hours, complaint and unresolved question stay with AI until request, old switches blocked',flush=True)
    print('PASS request persisted as buyer message with one AI confirmation, duplicate and stale versions checked',flush=True)
    assert s['state']=='QUEUED' and s['offline']
    api('admin/chat/presence?available=true',{},staff)
    assert not api('u/chat/session',token=user)['offline']
    api('admin/chat/presence?available=false',{},staff)
    assert api('u/chat/session',token=user)['offline']
    print('PASS offline queue and explicit on-duty presence',flush=True)
    rejected('u/chat/session',dict(action='resume',version=s['version']),user)
    assert status()==s
    row=api('admin/chat/users?filter=QUEUED',token=staff)['list'][0]
    assert row['reason']=='售后咨询' and row['orderNo']==no
    assert ask('转人工')['actorKind']=='BUYER'
    assert status()==s
    assert api('admin/chat/users?filter=QUEUED',token=staff)['total']==1
    assert ask('订单进度')['actorKind']=='BUYER'

    def claim(token):
        try:
            return api(session,dict(action='claim',version=s['version']),token)
        except HTTPError as exc:
            assert json.load(exc)['code']==4090
        except RuntimeError as exc:
            assert '4090' in str(exc)
        return 'conflict'

    with ThreadPoolExecutor(2) as pool:
        results=list(pool.map(claim,[staff,staff2]))
    assert sorted(results)==['HUMAN_ACTIVE','conflict'],results
    winner,other=(staff,staff2) if results[0]=='HUMAN_ACTIVE' else (staff2,staff)
    rejected(reply,dict(msgType='text',content='blocked'),other)
    v=s['version']+1
    rejected('u/chat/session',dict(action='resume',version=v),user)
    assert ask('返回智能助手')['actorKind']=='BUYER'
    assert status()['state']=='HUMAN_ACTIVE' and status()['version']==v
    print('PASS buyer cannot interrupt active staff or switch back by text or session action',flush=True)
    target=api('admin/chat/agents',token=winner)[0]['id']
    api(session,dict(action='transfer',targetId=target,version=v),winner)
    rejected(reply,dict(msgType='text',content='stale',version=v),winner)
    info=dict(msgType='text',content='客服回复',version=v+1,clientMessageId='staff_retry')
    mid=api(reply,info,other)['id']
    assert api(reply,info,other)['id']==mid
    assert sql(f'SELECT COUNT(*) FROM message WHERE chat_message_id={mid}')=='1'
    put('u/chat/read',[mid],user)
    assert sql(f'SELECT is_read FROM message WHERE chat_message_id={mid}')=='1'
    api(session,dict(action='requeue',version=v+1),other)
    assert api('admin/chat/users?filter=QUEUED',token=staff)['list'][0]['reason']=='售后咨询'
    assert api(session,dict(action='claim',version=v+2),other)=='HUMAN_ACTIVE'
    assert api(session,dict(action='close',version=v+3),other)=='CLOSED'
    assert ask('查订单')['actorKind']=='ASSISTANT' and status()['state']=='AI_ACTIVE'
    print('PASS complaint, offline queue, dual claim, transfer, stale reply rejection, one notification and staff closure',flush=True)
    if browser_mode:
        browser_chat(compose, user, staff_login, no, sql)
        fid=sql("SELECT id FROM chat_attachment WHERE staff_id IS NULL LIMIT 1")
        assert api('u/chat/attachment/'+fid,token=user).startswith('data:image/png;base64,')
        rejected('admin/chat/attachment/'+fid+'?userId='+str(uid+1),None,staff)
        rejected('u/chat/send',dict(msgType='image',images=['chat:'+fid]),user)
        print('PASS wrong thread attachment denied and photo reuse rejected',flush=True)
    assert snapshot()==before
    print('PASS consultation preserves stock, coupon, order, amount and refund count',flush=True)


def browser_chat(compose,user,staff_login,no,sql):
    from playwright.sync_api import sync_playwright
    base='http://'+compose('port','user','80')
    merchant='http://'+compose('port','merchant','80')
    assert all(host.startswith('http://127.0.0.1:') for host in (base,merchant))
    out=Path(__file__).resolve().parents[1]/'docs/evidence'/os.environ.get('EVIDENCE_RUN','chat-browser')
    out.mkdir(exist_ok=True,parents=True)
    errors=[]
    with sync_playwright() as pw:
        browser=pw.chromium.launch(headless=True)
        buyer=browser.new_page(viewport={'width':393,'height':852})
        seller=browser.new_page(viewport={'width':1440,'height':900})
        for page in (buyer,seller):
            page.set_default_timeout(15000)
            page.on('response',lambda r: print('read confirm',r.status,r.url.split('/api/')[-1].split('?')[0],flush=True) if '/chat/read' in r.url else None)
            page.on('pageerror',lambda err:errors.append(str(err)[:120]))
            page.route('http://127.0.0.1:18080/**',lambda r:r.abort())
            page.route_web_socket('ws://127.0.0.1:18080/**',lambda ws:None)
        try:
            buyer.goto(base+'/')
            buyer.wait_for_url('**/pages/index/index**')
            mask='xgj2025'
            encoded=base64.b64encode(bytes(ord(c)^ord(mask[i%len(mask)]) for i,c in enumerate(user))).decode()
            buyer.evaluate("t => localStorage.setItem('token',t)",encoded)
            buyer.goto(base+'/#/pagesB/order-detail/index?orderNo='+no)
            buyer.reload()
            buyer.get_by_text('咨询此订单',exact=True).click()
            buyer.get_by_text('正在咨询订单尾号',exact=False).wait_for()
            field=buyer.locator('.msg-input input')
            field.fill('什么时候送到')
            field.press('Enter')
            buyer.get_by_text('这单选择了到店自提',exact=False).last.wait_for()
            buyer.wait_for_load_state('networkidle')
            buyer.screenshot(path=out/'buyer-order.png')
            buyer.get_by_text('查看订单详情',exact=False).last.click()
            buyer.get_by_text('申请售后',exact=True).first.wait_for()
            buyer.go_back()
            buyer.get_by_text('推荐水果',exact=True).click()
            buyer.get_by_text('小计 ¥10.00',exact=False).last.wait_for()
            buyer.wait_for_load_state('networkidle')
            buyer.screenshot(path=out/'buyer-product.png')
            assert buyer.locator('.header-nav').get_by_text('转人工',exact=True).count()==0
            for i,(q,subtotal,condition) in enumerate([
                ('30元以内推荐两盒水果','20.00','2 份，总预算 ¥30'),
                ('第一款改成三盒','30.00','3 份，总预算 ¥30'),
                ('预算改到25元',None,'3 份，总预算 ¥25'),
                ('那两盒呢','20.00','2 份，总预算 ¥25')]):
                field.fill(q)
                field.press('Enter')
                buyer.get_by_text(q,exact=True).last.wait_for()
                buyer.wait_for_load_state('networkidle')
                row=buyer.locator('.is-merchant').last
                text=row.locator('.bubble-text').inner_text()
                totals=row.locator('.sku .choice-action').all_text_contents()
                assert condition in text,(q,text)
                assert (not totals if subtotal is None else len(totals)==1 and '小计 ¥'+subtotal in totals[0]),totals
                if subtotal is None:
                    assert '小计为 ¥30.00' in text and '超出 ¥5.00' in text
                    assert row.locator('.bubble-text').evaluate("""el => {
                        const walker=document.createTreeWalker(el,NodeFilter.SHOW_TEXT);
                        while (walker.nextNode()) {
                            const node=walker.currentNode;
                            const start=node.data.indexOf('¥5.00');
                            if(start<0) continue;
                            const range=document.createRange();
                            range.setStart(node,start);
                            range.setEnd(node,start+5);
                            return range.getClientRects().length===1;
                        }
                        return false;
                    }""")
                buyer.wait_for_function("() => document.querySelector('.msg-input input').value === ''")
                print('REFINE',q,text,totals,flush=True)
                buyer.screenshot(path=out/f'refine-{i}.png')
            # Enter the next draft while the first response is still on its way.
            def next_draft(route):
                field.fill('还想看看其他商品')
                route.continue_()
            buyer.route('**/api/u/chat/send',next_draft,times=1)
            field.fill('第一款还有吗')
            field.press('Enter')
            buyer.get_by_text('第一款还有吗',exact=True).last.wait_for()
            buyer.wait_for_load_state('networkidle')
            assert field.input_value()=='还想看看其他商品'
            field.fill('')
            print('PASS browser: submitted text cleared after input sync, concurrent draft preserved',flush=True)
            print('PASS browser: same product edits 20 to 30, hidden at budget 25, then 20 for two',flush=True)
            feedback=buyer.locator('.feedback')
            assert feedback.count()==1
            feedback.get_by_text('没解决',exact=True).click()
            buyer.locator('.staff-offer').wait_for()
            assert sql('SELECT state FROM chat_session')=='AI_ACTIVE' and feedback.count()==0
            buyer.wait_for_load_state('networkidle')
            buyer.screenshot(path=out/'feedback-followup.png')
            buyer.locator('.keep-chat').click()
            buyer.locator('.staff-offer').wait_for(state='hidden')
            buyer.locator('.shortcuts').get_by_text('查订单',exact=True).click()
            feedback.get_by_text('有帮助',exact=True).click()
            feedback.wait_for(state='hidden')
            assert '很高兴' in buyer.locator('.is-merchant .bubble-text').last.inner_text()
            for idx,(q,marker) in enumerate([('能帮我看看吗','自提点在哪'),('还是那个问题','还是没能帮到你'),
                    ('我想买点零食','没找到符合条件的在售零食'),('谢谢，解决了','很高兴')]):
                field.fill(q)
                field.press('Enter')
                buyer.get_by_text(q,exact=True).last.wait_for()
                buyer.wait_for_load_state('networkidle')
                result=buyer.locator('.is-merchant .bubble-text').last.inner_text()
                assert marker in result,result
                assert sql('SELECT state FROM chat_session')=='AI_ACTIVE'
                assert buyer.locator('.staff-offer').count()==int(idx<2)
                print('AFTER',q,result,flush=True)
                if idx in (1,3):
                    buyer.screenshot(path=out/f'after-{idx}.png')
            print('PASS browser: latest answer feedback, decline, repeated miss, unavailable snacks and thanks',flush=True)
            buyer.get_by_text('找店员',exact=True).click()
            apply=buyer.locator('.staff-offer').get_by_text('申请人工客服',exact=True)
            apply.wait_for()
            assert sql('SELECT state FROM chat_session')=='AI_ACTIVE'
            buyer.locator('.staff-offer').get_by_text('暂时不用',exact=True).click()
            buyer.get_by_text('好的，我会继续为你解答。',exact=True).last.wait_for()
            assert sql('SELECT state FROM chat_session')=='AI_ACTIVE'
            field.fill('怎么联系人工客服？')
            field.press('Enter')
            apply.wait_for()
            assert buyer.locator('.staff-offer').count()==1
            buyer.wait_for_load_state('networkidle')
            buyer.screenshot(path=out/'buyer-offer.png')
            apply.click()
            buyer.get_by_text('等待人工接待',exact=True).wait_for()
            buyer.locator('.queue-note').filter(has_text='暂无店员在线').wait_for()
            assert buyer.locator('.header-nav').get_by_text('返回智能助手',exact=True).count()==0
            assert apply.count()==0 and sql('SELECT state FROM chat_session')=='QUEUED'
            buyer.wait_for_load_state('networkidle')
            buyer.screenshot(path=out/'buyer-waiting.png')
            print('PASS browser: ask, decline, ask again and confirm by message, offline queue only after consent',flush=True)
            buyer.reload()
            buyer.get_by_text('等待人工接待',exact=True).wait_for()
            field.fill('请帮忙确认自提时间')
            field.press('Enter')
            buyer.get_by_text('请帮忙确认自提时间',exact=True).wait_for()
            seller.goto(merchant+'/login',wait_until='domcontentloaded')
            seller.evaluate("""v=>{localStorage.setItem('admin_token',v.token);
                localStorage.setItem('admin_info',JSON.stringify(v.userInfo))}""",staff_login)
            seller.goto(merchant+'/chat')
            seller.get_by_text('请帮忙确认自提时间',exact=True).first.click()
            seller.get_by_text('买家正在等待接待',exact=False).wait_for()
            seller.wait_for_load_state('networkidle')
            seller.screenshot(path=out/'merchant-queue.png')
            seller.get_by_role('button',name='接待咨询').click()
            reply=seller.get_by_placeholder('输入回复内容',exact=False)
            answer='收到，正在为您核实自提时间。'
            buyer.context.set_offline(True)
            try:
                with buyer.expect_event('requestfailed',predicate=lambda r: '/api/u/chat/' in r.url):
                    reply.fill(answer)
                    reply.press('Enter')
                    seller.get_by_text(answer,exact=True).last.wait_for()
                assert buyer.get_by_text(answer,exact=True).count()==0
                assert sql("SELECT is_read FROM chat_message WHERE actor_kind='STAFF' ORDER BY id DESC LIMIT 1")=='0'
            finally:
                buyer.context.set_offline(False)
            buyer.get_by_text(answer,exact=True).wait_for()
            assert buyer.get_by_text(answer,exact=True).count()==1
            print('PASS buyer offline poll failed, staff reply unread, reconnect delivered once without reload',flush=True)
            buyer.locator('.msg-row').filter(has_text='请帮忙确认自提时间').get_by_text('已读',exact=True).wait_for()
            seller.locator('[data-mid]').filter(has_text='收到，正在为您核实自提时间。').get_by_text('已读',exact=True).wait_for()
            buyer.wait_for_load_state('networkidle')
            assert buyer.locator('.header-nav').get_by_text('人工客服',exact=True).count()==1
            assert buyer.locator('.header-nav').get_by_text('返回智能助手',exact=True).count()==0
            buyer.screenshot(path=out/'buyer-human.png')
            seller.screenshot(path=out/'merchant-service.png')
            rows=sql("SELECT actor_kind,is_read FROM chat_message ORDER BY id DESC LIMIT 3").splitlines()
            assert rows[0]=='STAFF\t1' and rows[2]=='BUYER\t1',rows
            assert int(sql("SELECT COUNT(*) FROM chat_message WHERE content LIKE 'old%' AND is_read=0"))>0
            logo=Path(__file__).resolve().parents[1]/'user-front/src/static/images/logo.png'
            seller.locator('input[type=file]').set_input_files(str(logo))
            seller.get_by_text('待发送图片',exact=True).wait_for()
            seller.get_by_role('button',name='发送',exact=True).click()
            buyer.locator('.chat-image img').last.wait_for(state='attached')
            buyer.wait_for_function("Array.from(document.querySelectorAll('.chat-image img')).some(i=>i.naturalWidth>0)")
            with buyer.expect_file_chooser() as chooser:
                buyer.locator('.tool-btn').click()
            chooser.value.set_files(str(logo))
            seller.locator('[data-mid]:not(.flex-row-reverse) img[src^="data:image/png"]').last.wait_for()
            assert seller.locator('[data-mid] img[src^="data:image/png"]').count()==2
            buyer.wait_for_load_state('networkidle')
            assert seller.locator('img[alt="咨询图片"]').last.evaluate('(i)=>i.naturalWidth>0 && i.getBoundingClientRect().bottom <= i.closest("[data-mid]").parentElement.getBoundingClientRect().bottom')
            seller.screenshot(path=out/'merchant-photo.png')
            assert sql("SELECT COUNT(*) FROM chat_attachment WHERE message_id IS NOT NULL")=='2'
            print('PASS authenticated image round trip and attachment binding',flush=True)
            seller.get_by_role('button',name='结束接待').click()
            buyer.get_by_text('本次服务已结束',exact=True).wait_for()
            buyer.locator('.shortcuts').get_by_text('查订单',exact=True).click()
            buyer.get_by_text('智能客服',exact=True).wait_for()
            with buyer.expect_file_chooser() as image_question:
                buyer.locator('.tool-btn').click()
            image_question.value.set_files(str(logo))
            apply.wait_for()
            assert sql('SELECT state FROM chat_session')=='AI_ACTIVE'
            buyer.wait_for_load_state('networkidle')
            buyer.screenshot(path=out/'buyer-image-offer.png')
            print('PASS uploaded image remains with assistant until buyer applies',flush=True)
            seller.get_by_role('button',name='消费者知识库').click()
            seller.get_by_text('隔离测试答案',exact=True).wait_for()
            seller.screenshot(path=out/'merchant-faq.png')
            assert not errors,errors
            print('PASS browser: order navigation, product, handoff, reload, claim, reply, visible read, close, reopen, FAQ',flush=True)
        except Exception:
            buyer.screenshot(path=out/'debug-buyer.png')
            seller.screenshot(path=out/'debug-seller.png')
            print('page errors',errors,flush=True)
            raise
        finally:
            browser.close()
