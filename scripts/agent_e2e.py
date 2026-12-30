"""Opt-in isolated checks for the local customer service agent."""
import json
import time
from pathlib import Path
from urllib.error import HTTPError


def verify_agent(api, sql, redis, compose, no, user, staff, out):
    def ask(q):
        mid=api('u/chat/send',dict(msgType='text',content=q),user)['id']
        start=time.monotonic()
        while True:
            last=api('u/chat/messages?size=1',token=user)['list'][0]
            if last['id']>mid and last['actorKind']=='ASSISTANT':break
            assert time.monotonic()-start<13,q
            time.sleep(.1)
        print('QA',q,last['content'][:130],[(x.get('kind'),x.get('action')) for x in last.get('cards') or []],flush=True)
        return last
    policy='admin/chat/rollout'
    rev=api(policy,token=staff)['policy']['revision']
    api(policy,dict(mode='MODEL',revision=rev,percentage=100,testers=''),staff)
    def snapshot():
        return sql("SELECT status,pay_amount,pay_status,(SELECT COUNT(*) FROM refund),(SELECT COUNT(*) FROM cart_item),(SELECT stock FROM product_sku WHERE id=2),(SELECT status FROM user_coupon),(SELECT COUNT(*) FROM invoice_request) FROM `order` LIMIT 1")

    def confirm(last, action, value):
        return dict(msgType='text',content='确认提交申请',confirmAction=action,actionInput=value,
                    version=api('u/chat/session',token=user)['version'],replyToId=last['id'],clientMessageId='test-'+str(last['id']))

    def reject(payload):
        try:
            api('u/chat/send',payload,user)
        except HTTPError as error:
            assert error.code==400
            return
        raise AssertionError('expired or incorrect action accepted')

    def submit(payload):
        first=api('u/chat/send',payload,user)
        assert api('u/chat/send',payload,user)['id']==first['id']
        reject(dict(payload,clientMessageId='duplicate'+str(first['id'])))

    initial=snapshot()
    results=[]
    for question in ['这单到哪了？再告诉我还有几张优惠券','帮我把这单改成明天下午自提','我有多少积分，能换什么？','请给这笔订单开张发票','帮我申请退其中一盒，另一盒我留着','你们营业时间是几点','查订单和优惠券','查积分和优惠券']:
        last=ask(question)
        results.append(dict(question=question,reply=last['content'].replace(no,'[test-order]'),cards=[x['kind'] for x in last.get('cards') or []]))
    assert initial==snapshot()
    out.mkdir(parents=True,exist_ok=True)
    assert not (out/'tasks.json').exists()
    (out/'tasks.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf8')
    assert set(results[0]['cards'])=={'order','coupons'}
    assert results[2]['cards']==['points']
    assert all(results[i]['cards']==['detail'] for i in [1,3,4])
    report=api(policy,token=staff)
    (out/'model.json').write_text(json.dumps(report['latest'],ensure_ascii=False,indent=2),encoding='utf8')
    assert any(row['model']=='Qwen3-0.6B-Q8' for row in report['latest']),report['latest']
    print('PASS real planner, buyer order, coupon and member data, ineligible writes blocked',flush=True)
    api('admin/chat/faq',dict(question='怎样冷藏保存鲜果',aliases='',answer='隔离测试知识回复',source='fixture'),staff)
    path='admin/chat/faq/'+str(api('admin/chat/faq',token=staff)[0]['id'])
    api(path+'/publish?version=1',{},staff)
    answer=ask('怎么冷藏保存鲜果')
    assert answer['content']=='隔离测试知识回复' and answer['cards'][0]['version']==2
    assert api(policy,token=staff)['latest'][0]['model']=='BGE-FAQ'
    api(path+'/withdraw?version=2',{},staff)
    assert ask('怎么冷藏保存鲜果')['content']!='隔离测试知识回复'
    print('PASS semantic published FAQ citation and withdrawal',flush=True)
    entries=api('admin/chat/faq',token=staff)
    policies=[e for e in entries if e['status']=='PUBLISHED']
    assert len(policies)==16
    evidence=[]
    for entry in policies:
        for phrase in [entry['question'],*entry['aliases'].split(',')]:
            reply=ask(phrase+'？')
            assert reply['content'].startswith(entry['answer']),phrase
            assert any(c.get('id')==entry['id'] for c in reply['cards'] if c['kind']=='faq'),phrase
            assert all(c['kind'] not in ('order','action') for c in reply['cards'])
            evidence.append(dict(query=phrase,title=entry['question'],reply=reply['content']))
    (out/'policies.json').write_text(json.dumps(evidence,ensure_ascii=False,indent=2),encoding='utf8')
    print('PASS exact questions and aliases:',len(evidence),flush=True)
    assert '模拟' in ask('支付会真的扣款吗')['content']
    assert '模拟' in ask('为何收不到短信验证码')['content']
    progress=ask('查退款进度')
    assert 'order' in [x['kind'] for x in progress['cards']]
    assert '实付 ¥17.00' in progress['content'] and '暂未查到退款申请' in progress['content']
    assert '全额退款' not in progress['content']
    assert 'points' in [x['kind'] for x in ask('还有多少积分')['cards']]
    assert api('u/chat/session',token=user)['state']=='AI_ACTIVE'
    assert snapshot()==initial
    print('PASS all 16 policy questions with citations, no writes, live inquiries and simulated channels',flush=True)
    rule=next(e for e in policies if '无理由' in e['question'])
    api('admin/chat/faq/'+str(rule['id'])+'/withdraw?version=1',{},staff)
    sql((Path(__file__).resolve().parents[1]/'database/migrations/V20270101__buyer_policies.sql').read_text('utf8'))
    assert sql('SELECT COUNT(*) FROM support_faq')=='17'
    assert sql("SELECT COUNT(*) FROM support_faq WHERE status='PUBLISHED'")=='15'
    assert rule['answer'] not in ask(rule['question'])['content']
    print('PASS restarting seed preserves withdrawn policy',flush=True)

    # Only stop the planner attached to this disposable Compose project.
    compose('stop','planner')
    fallback=ask('查订单和优惠券')
    assert {x['kind'] for x in fallback['cards']}=={'order','coupons'}
    latest=api(policy,token=staff)['latest'][0]
    assert latest['outcome']=='FALLBACK',latest
    assert initial==snapshot()
    print('PASS offline planner falls back without counting as model match',flush=True)
    assert ask('怎么查看降价提醒')['cards'][0]['kind']=='alerts'
    assert ask('服务工单在哪')['cards'][0]['kind']=='tickets'

    # The fixture is an accepted paid pickup order. Stage the two eligible states independently.
    sql("UPDATE `order` SET status=4 WHERE order_no='"+no+"'")
    changed=confirm(ask('我想改约自提'),'PICKUP_CHANGE','明天下午两点')
    sql("UPDATE `order` SET status=5 WHERE order_no='"+no+"'")
    reject(changed)
    sql("UPDATE `order` SET status=4 WHERE order_no='"+no+"'")
    pickup=confirm(ask('我想改约自提'),'PICKUP_CHANGE','明天下午三点')
    reject(dict(pickup,confirmAction='INVOICE'))
    submit(pickup)
    assert sql("SELECT COUNT(*) FROM order_status_log WHERE remark LIKE '申请自提改约%'")=='1'
    expired=confirm(ask('我想改约自提'),'PICKUP_CHANGE','明天下午四点')
    sql("UPDATE chat_message SET created_at=NOW()-INTERVAL 11 MINUTE WHERE id="+str(expired['replyToId']))
    reject(expired)
    sql("UPDATE `order` SET status=5 WHERE order_no='"+no+"'")
    invoice=confirm(ask('我要开发票'),'INVOICE','个人')
    assert sql('SELECT COUNT(*) FROM invoice_request')=='0'
    submit(invoice)
    assert sql("SELECT COUNT(*) FROM invoice_request WHERE title='个人'")=='1'
    print('PASS pickup and invoice explicit confirmation, expiry, idempotency and wrong action',flush=True)
    # Split the same test order into two distinct lines while preserving 2 units and the total.
    split_order_lines(sql)
    options=ask('只退一件')
    assert len(options['cards'])==2
    first,second=options['cards']
    assert first['amount']=='6.80' and second['amount']=='10.20'
    refund=confirm(options,'PARTIAL','隔离测试申请')
    reject(refund)
    reject(dict(refund,actionItemId=999999))
    refund['actionItemId']=second['item']
    sql('UPDATE order_item SET price=11 WHERE id='+str(second['item']))
    reject(refund)
    sql('UPDATE order_item SET price=12 WHERE id='+str(second['item']))
    print('PASS ambiguous, forged and repriced refund line rejected',flush=True)
    assert sql('SELECT COUNT(*) FROM refund')=='0'
    reject(dict(refund,version=refund['version']+1))
    reject(dict(refund,orderNo=no))
    submit(refund)
    assert snapshot().split('\t')==['7','17.00','1','1','0','8','1','1']
    status=ask('查退款进度')
    assert status['cards'][0]['title'].startswith('蓝莓 · 两盒装 × 1')
    progress=status['content']
    assert '实付 ¥17.00' in progress and '¥10.20' in progress and '待审核' in progress and '全额退款' not in progress
    print('snapshot',snapshot(),flush=True)
    assert sql('SELECT item_id FROM refund_line')==str(second['item'])
    assert sql('SELECT amount,status FROM refund')=='10.20\t0'
    assert sql('SELECT status FROM user_coupon')=='1'
    assert sql('SELECT stock FROM product_sku WHERE id=2')=='8' and redis('GET','xgj:stock:sku:2')=='8'
    assert sql("SELECT COUNT(*) FROM chat_tool_run WHERE outcome='SUBMITTED'")=='3'
    ref=sql('SELECT refund_no FROM refund')
    api('admin/refund/'+ref+'/approve',{},staff)
    assert snapshot().split('\t')==['5','17.00','1','1','0','8','1','1']
    status=ask('查退款进度')
    assert status['cards'][0]['title'].startswith('蓝莓 · 两盒装 × 1')
    progress=status['content']
    assert '实付 ¥17.00' in progress and '¥10.20' in progress and '已退款' in progress and '全额退款' not in progress
    print('after approve',snapshot(),flush=True)
    assert sql("SELECT amount,status,refund_channel FROM refund")=='10.20\t3\tMOCK'
    assert sql('SELECT status FROM user_coupon')=='1'
    assert redis('GET','xgj:stock:sku:2')==sql('SELECT stock FROM product_sku WHERE id=2')
    print('PASS selected partial 10.20 of 17.00, explicit mock approval, coupon retained, stock reconciled',flush=True)
    remaining=ask('只退一件')['cards']
    assert len(remaining)==1 and remaining[0]['item']==first['item']
    assert remaining[0]['amount']=='6.80'
    reject(dict(confirm(ask('只退一件'),'PARTIAL','隔离测试'),actionItemId=second['item']))
    assert sql('SELECT COUNT(*) FROM refund')=='1'
    assert ask('草莓压坏了怎么办')['cards'][0]['kind']=='requestStaff'
    assert api('u/chat/session',token=user)['state']=='AI_ACTIVE'
    ask('暂时不用人工客服')
    assert api('u/chat/session',token=user)['state']=='AI_ACTIVE'
    assert ask('漏发怎么办')['cards'][0]['kind']=='requestStaff'
    api('u/chat/send',dict(msgType='text',content='好的'),user)
    assert api('u/chat/session',token=user)['state']=='QUEUED'
    print('PASS already refunded line excluded and staff handoff only after consent',flush=True)


def split_order_lines(sql):
    # Test fixture only. Reuse the existing SKU with distinct snapshot labels and prices.
    sql("""UPDATE order_item SET price=8,subtotal=8,quantity=1,product_name='草莓',spec_name='250g';
        INSERT INTO order_item(order_id,product_id,sku_id,product_name,spec_name,image,price,quantity,subtotal)
        SELECT order_id,product_id,sku_id,'蓝莓','两盒装',image,12,1,12 FROM order_item LIMIT 1""")
