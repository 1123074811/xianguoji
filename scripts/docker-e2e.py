"""Run against an ephemeral Compose project only. Requires Docker Desktop and Python 3.10+."""
import json
import os
import re
import secrets
import socket
import subprocess
import tempfile
import time
from decimal import Decimal
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
PROJECT = "xgj-e2e-" + secrets.token_hex(5)
PASSWORD = secrets.token_hex(16)
ENV = dict(os.environ, TEST_PASSWORD=PASSWORD, TEST_JWT=secrets.token_hex(32),
           TEST_IMAGE=os.environ.get("TEST_IMAGE", "xianguoji-server:local"))
def loopback_port():
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        return sock.getsockname()[1]

ENV['TEST_USER_PORT'] = str(loopback_port())
ENV['TEST_MERCHANT_PORT'] = str(loopback_port())
while ENV['TEST_MERCHANT_PORT'] == ENV['TEST_USER_PORT']:
    ENV['TEST_MERCHANT_PORT'] = str(loopback_port())
CONFIG = r"""
services:
  mysql:
    image: mysql:9.1
    environment:
      TZ: Asia/Shanghai
      MYSQL_DATABASE: xianguoji
      MYSQL_ROOT_PASSWORD: ${TEST_PASSWORD}
    volumes:
      - ./init.sql:/docker-entrypoint-initdb.d/01-schema.sql:ro
    command: --lower-case-table-names=1 --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci
    healthcheck:
      test: ["CMD-SHELL", "MYSQL_PWD=\"$${MYSQL_ROOT_PASSWORD}\" mysql --protocol=TCP -h127.0.0.1 -uroot xianguoji -e 'SELECT 1'"]
      interval: 2s
      retries: 60
  redis:
    image: redis:7-alpine
    environment:
      REDISCLI_AUTH: ${TEST_PASSWORD}
    command: ["sh","-c",'exec redis-server --requirepass "$${REDISCLI_AUTH}"']
    healthcheck:
      test: ["CMD-SHELL", "redis-cli ping | grep -q PONG"]
      interval: 2s
      retries: 20
  sink:
    image: node:22-alpine
    command: ["node","/sink.js"]
    volumes:
      - ./sink.js:/sink.js:ro
  app:
    image: ${TEST_IMAGE}
    depends_on:
      mysql: {condition: service_healthy}
      redis: {condition: service_healthy}
      sink: {condition: service_started}
    ports: ["127.0.0.1::8080"]
    environment:
      TZ: Asia/Shanghai
      SPRING_PROFILES_ACTIVE: prod
      XIANGUOJI_DEMO_ENABLED: "true"
      SPRING_APPLICATION_JSON: '{"xianguoji":{"init-admin":{"enabled":true},"sms":{"provider":"mock"}}}'
      ADMIN_INIT_PASSWORD: ${TEST_PASSWORD}
      MYSQL_HOST: mysql
      MYSQL_USER: root
      MYSQL_PASSWORD: ${TEST_PASSWORD}
      REDIS_HOST: redis
      REDIS_PASSWORD: ${TEST_PASSWORD}
      JWT_SECRET: ${TEST_JWT}
      WECHAT_APPID: test
      WECHAT_SECRET: test
      CORS_ALLOWED_ORIGINS: http://127.0.0.1:${TEST_USER_PORT},http://127.0.0.1:${TEST_MERCHANT_PORT}
      XIANGUOJI_UPLOAD_LOCAL: "true"
      SECURITY_ALERT_WEBHOOK: http://sink:8081/alerts
    healthcheck:
      test: ["CMD-SHELL", "wget -qO- http://127.0.0.1:8080/actuator/health | grep -q UP"]
      interval: 2s
      retries: 60
"""
# Only synthetic events are delivered inside the test network.
SINK = r"""
const counts = {};
require('http').createServer((req, res) => {
  let raw = '';
  req.on('data', b => raw += b);
  req.on('end', () => {
    const text = JSON.parse(raw).text.content;
    const kind = text.includes('recover "quoted"\nline') ? 'recover' : 'reject';
    counts[kind] = (counts[kind] || 0) + 1;
    console.log(kind, counts[kind]);
    if (kind === 'recover' && counts[kind] === 1) res.statusCode = 503;
    res.end(JSON.stringify({errcode: kind === 'reject' ? 123 : 0}));
  });
}).listen(8081);
"""
SEED = """
INSERT INTO delivery_setting(id,base_fee,free_amount) VALUES(1,4,39);
INSERT INTO shop(id,name,is_open) VALUES(1,'Test shop',1);
INSERT INTO pickup_point(id,name,address,status) VALUES(1,'Test pickup','Test address',1);
INSERT INTO product(id,name,category_id,main_image,min_price,max_price,total_stock,status)
VALUES(1,'Test product',1,'/static/images/logo.png',10,10,10,1);
INSERT INTO product_sku(id,product_id,spec_name,price,stock,status,is_default)
VALUES(2,1,'500g',10,10,1,1);
INSERT INTO coupon(id,name,type,amount,min_amount,total,valid_type,valid_days,scope,scope_product_ids,status)
VALUES(1,'Test coupon',2,0.85,10,5,2,7,2,'[1]',1);
"""

def compose(*args):
    cmd = ['docker','compose','-p',PROJECT,'-f',str(folder/'compose.yaml'),*args]
    return subprocess.check_output(cmd, env=ENV, encoding='utf8').strip()

def redis(*args):
    return compose('exec','-T','redis','redis-cli','--raw',*args)

def sql(query):
    return compose('exec','-T','mysql','sh','-c',
                   'export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"; exec mysql --default-character-set=utf8mb4 -uroot -N xianguoji -e "$1"', 'test', query)

def api(path, data=None, token=None):
    headers = {'Content-Type':'application/json', 'User-Agent':'XGJ-Integration-Test/1.0'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    request = Request(base + '/api/' + path, headers=headers,
                      data=None if data is None else json.dumps(data).encode())
    with urlopen(request, timeout=15) as response:
        result = json.load(response, parse_float=Decimal)
    if result['code'] != 0:
        raise RuntimeError(f"{path}: {result['code']} {result.get('msg')}")
    return result.get('data')


def browser_refund(no, user, staff_login):
    """Drive both clients with their test sessions. Never send an API request to the review database."""
    from playwright.sync_api import sync_playwright
    import base64
    from urllib.parse import urlsplit
    user_url = 'http://' + compose('port','user','80')
    staff_url = 'http://' + compose('port','merchant','80')
    assert all(url.startswith('http://127.0.0.1:') for url in (user_url, staff_url))

    with sync_playwright() as pw:
        browser = pw.chromium.launch(headless=True)
        try:
            buyer = browser.new_page(viewport={'width':390,'height':844})
            buyer.set_default_timeout(12000)
            output = ROOT / 'docs' / 'evidence' / os.environ.get('EVIDENCE_RUN',PROJECT)
            evidence = os.environ.get('TEST_EVIDENCE') == '1'
            if evidence:
                output.mkdir(parents=True, exist_ok=True)
            # Start from an authenticated session issued by this test stack.
            buyer.on("pageerror", lambda e: print("buyer page error",str(e)[:120]))
            buyer.goto(user_url + '/')
            buyer.wait_for_url("**/pages/index/index**")
            # The H5 shell can render without ever requesting the product.
            with buyer.expect_response(lambda r: r.url.endswith('/api/pub/product/1')) as product:
                buyer.goto(user_url + '/#/pagesA/goods-detail/index?id=1')
            assert product.value.status == 200
            for attempt in range(2):
                if attempt:
                    buyer.reload()
                assert buyer.locator('.goods-title').inner_text().strip() == 'Test product'
                assert buyer.locator('.spec-item.active').inner_text().strip() == '500g'
                assert buyer.locator('.carousel .indicator').inner_text().strip() == '1/1'
            buyer.get_by_text('已售 2 件',exact=True).wait_for()
            if evidence:
                buyer.screenshot(path=output/'detail.png')
            print('PASS browser: guest product details and reload', flush=True)
            mask = 'xgj2025'
            encoded = base64.b64encode(bytes(ord(c)^ord(mask[i%len(mask)]) for i,c in enumerate(user))).decode()
            buyer.evaluate("t => localStorage.setItem('token',t)",encoded)
            result_url = user_url + '/#/pagesB/payment-result/index?status=success&orderNo=' + no
            buyer.goto(result_url)
            buyer.reload()
            buyer.get_by_text('模拟支付成功',exact=True).wait_for()
            assert buyer.locator('.price-box .price').inner_text() == '17.00'
            if evidence:
                buyer.screenshot(path=output/'payment.png')
            buyer.goto(user_url + '/#/pagesB/order-detail/index?orderNo='+no)
            buyer.reload()
            buyer.get_by_text('申请售后', exact=True).first.click()
            with buyer.expect_response(lambda r: r.url.endswith('/api/u/refund')) as response:
                buyer.get_by_text('提交申请', exact=True).last.click()
            assert response.value.status == 200, (response.value.status, response.value.text()[:100])
            refund = response.value.json()['data']['refundNo']
            buyer.get_by_text('退款中', exact=True).first.wait_for()
            print('PASS browser: buyer refund submitted',flush=True)

            seller = browser.new_page()
            seller.set_default_timeout(12000)
            seller.on("pageerror", lambda e: print("seller page error",str(e)[:120]))
            seller.on('requestfailed',lambda req: print('Failed:',urlsplit(req.url).path,req.failure))
            # Never let a stale build send test traffic to the review API.
            seller.route('http://127.0.0.1:18080/**',lambda route: route.abort())
            seller.route_web_socket('ws://127.0.0.1:18080/**',lambda ws: None)
            # 不依赖第三方字体 CDN。等待业务元素及断言，不将外部资源加载计入交易结果。
            seller.goto(staff_url+'/login',wait_until='domcontentloaded')
            seller.evaluate("""v=>{localStorage.setItem('admin_token',v.token);
                localStorage.setItem('admin_info', JSON.stringify(v.userInfo))}""",staff_login)
            seller.goto(staff_url+'/campaign')
            seller.get_by_text('用券订单实付',exact=True).wait_for()
            seller.get_by_text('¥17',exact=True).first.wait_for()
            if evidence:
                seller.screenshot(path=output/'campaign.png')
            seller.locator('.el-segmented').get_by_text('拼团', exact=True).click()
            seller.locator('.el-segmented').get_by_text('优惠券', exact=True).click()
            seller.goto(staff_url+'/chat')
            seller.get_by_role('heading', name='在线客服', exact=True).first.wait_for()
            seller.goto(staff_url+'/analysis',wait_until='domcontentloaded')
            seller.locator('tbody').get_by_text('Test product', exact=True).wait_for()
            seller.evaluate("document.fonts.ready")
            assert seller.evaluate("""Array.from(document.querySelectorAll('.material-symbols-outlined'))
                .some(i => i.offsetWidth > 0 && i.offsetWidth <= parseFloat(getComputedStyle(i).fontSize)+1)""")
            assert seller.get_by_text('利润率', exact=True).count() == 0
            seller.get_by_text('商品实收',exact=True).first.wait_for()
            assert '¥17' in seller.locator('tbody').inner_text()
            seller.get_by_role('button',name='今日',exact=True).click()
            seller.locator('tbody').get_by_text('Test product', exact=True).wait_for()
            if evidence:
                seller.screenshot(path=output/'analysis.png',full_page=True)
            seller.goto(staff_url+'/dashboard',wait_until='domcontentloaded')
            seller.get_by_text('7日订单趋势',exact=True).wait_for()
            seller.get_by_text('过去30天',exact=True).click()
            seller.get_by_text('30日订单趋势',exact=True).wait_for()
            assert '17.00' in seller.locator('tbody').inner_text()
            seller.locator('tbody').get_by_text('nutrition',exact=True).wait_for(state='attached')
            assert not seller.locator('tbody img').count()
            if evidence:
                seller.screenshot(path=output/'dashboard.png',full_page=True)
            print('PASS browser: campaign, chat and paid item revenue',flush=True)
            seller.get_by_role('button',name=re.compile('查看商品')).click()
            seller.wait_for_url('**/goods')
            seller.get_by_role('columnheader',name='库存',exact=True).wait_for()
            goods_row = seller.locator('tbody tr').filter(has_text='Test product')
            goods_row.wait_for()
            goods_row.get_by_text('nutrition', exact=True).wait_for(state='attached')
            stock = goods_row.locator('td').nth(3).inner_text().strip()
            assert stock == '8 件' and goods_row.locator('td.text-error').count() == 0, goods_row.inner_text()
            assert sql('SELECT total_stock FROM product WHERE id=1') == '8'
            print('PASS goods inventory column and database both 8 before refund approval',flush=True)
            if evidence:
                seller.screenshot(path=output/'goods.png')
            seller.goto(staff_url+'/reports',wait_until='domcontentloaded')
            seller.get_by_text('当前库存快照',exact=True).wait_for()
            assert seller.locator('option[value=pdf]').count() == 0
            if evidence:
                seller.screenshot(path=output/'reports.png')
            seller.goto(staff_url+'/shipping',wait_until='domcontentloaded')
            seller.get_by_role('button',name=re.compile('配送设置')).first.click()
            seller.get_by_text('已完成 0 / 0 单',exact=True).wait_for()
            if evidence:
                seller.get_by_text('近7天下单 · 已付配送单完成率',exact=True).locator('../..').screenshot(path=output/'shipping.png')
            seller.goto(staff_url+'/orders/'+no)
            print('Merchant order page loaded',flush=True)
            seller.get_by_text('同意退款',exact=True).first.click()
            seller.get_by_text('确认退款',exact=True).last.click()
            seller.get_by_text('已退款',exact=True).first.wait_for()
            buyer.reload()
            buyer.get_by_text('已退款',exact=True).first.wait_for()
            buyer.goto(result_url)
            buyer.reload()
            buyer.get_by_text('已退款',exact=True).first.wait_for()
            assert buyer.get_by_text('模拟支付成功',exact=True).count() == 0
            if evidence:
                buyer.screenshot(path=output/'refunded.png')
            print('PASS browser: payment state from server overrides status=success after refund',flush=True)
            print('PASS browser: merchant approval and buyer sees refunded',flush=True)
            return refund
        finally:
            browser.close()


def checkout():
    # The disposable test instance uses the real login handlers and synthetic credentials.
    phone = '13800000001'
    api('pub/auth/sms/send', {'phone':phone})
    user = api('pub/auth/login/sms', {'phone':phone, 'code':'1234'})['token']
    key = secrets.token_hex(16)
    answer = secrets.token_hex(2)
    redis('SET', 'captcha:' + key, answer, 'EX', '60')
    staff_login = api('pub/admin/login', {'username':'admin','password':PASSWORD,
                'captchaKey':key,'captchaCode':answer})
    staff = staff_login['token']
    print('PASS mock SMS login and test merchant login', flush=True)
    customers = api('admin/customer/page?size=20',token=staff)
    assert customers['total'] == 1 and customers['list'][0]['orderCount'] == 0
    customer = customers['list'][0]
    assert customer['totalSpend'] == 0 and customer['lastOrderTime'] is None
    assert customer['phone'] == '138****0001'
    empty = api('admin/customer/page?page=2',token=staff)
    assert empty['total'] == 1 and not empty['list']
    assert api('admin/stat/analysis/kpi?days=7', token=staff)['totalRevenue'] == 0
    assert api('admin/stat/analysis/customer-segments', token=staff)['avgLtv'] == 0
    assert api('admin/stat/todo', token=staff)['pendingReview'] == 0
    for path in ('customer/page?size=101', 'stat/order-trend?days=367',
                 'stat/analysis/revenue-trend?months=0','stat/top-products?limit=-1'):
        try:
            api('admin/'+path,token=staff)
        except RuntimeError as exc:
            assert ': 4000 ' in str(exc)
        else:
            raise AssertionError('Missing range check: '+path)
    print('PASS analytics: empty orders, masked phone, empty page and range validation',flush=True)
    api('u/coupon/1/receive', {}, user)
    claim = api('u/coupon/list?status=0', token=user)[0]
    redis('SET','xgj:stock:sku:2','10')
    api('u/cart', {'skuId':2,'quantity':2}, user)
    item = api('u/cart/list', token=user)['items'][0]
    assert item['quantity'] == 2 and item['selected'] == 1
    dto = {'deliveryType':2,'pickupPointId':1,'cartItemIds':[item['id']],
           'userCouponId':claim['id']}
    quote = api('u/order/preview',dto,user)
    assert quote['items'][0]['productId'] == 1
    assert Decimal(quote['goodsAmount']) == 20 and Decimal(quote['couponAmount']) == 3
    assert Decimal(quote['payAmount']) == 17
    print('PASS coupon, cart, quote: 20 - 3 = 17',flush=True)
    no = api('u/order/submit',dict(dto,payMethod='mock'),user)['orderNo']
    order = 'u/order/' + no
    def state(status, paid):
        obj = api(order,token=user)
        assert (obj['status'],obj['payStatus']) == (status,paid), (obj['status'],obj['payStatus'])
        assert Decimal(obj['payAmount']) == 17
        print('PASS order state',status,'pay status',paid,flush=True)
    def sales(qty, amount):
        assert api('pub/product/1')['sales'] == qty
        assert api('pub/product/page?sort=sales')['list'][0]['sales'] == qty
        ranking = api('admin/stat/analysis/product-performance?days=1',token=staff)
        assert sum(r['sales'] for r in ranking) == qty
        assert sum(r['revenue'] for r in ranking) == amount
        assert sum(r['amount'] for r in api('admin/stat/analysis/category-distribution?days=1',token=staff)) == amount
        assert api('admin/coupon/stats',token=staff)['couponRevenue'] == amount
        print(f'PASS catalog, sales rank, categories and coupon orders: qty={qty}, paid={amount}',flush=True)
    state(0,0)
    sales(0,0)
    assert not api('u/cart/list',token=user)['items']
    assert sql('SELECT stock,sales FROM product_sku WHERE id=2') == '8\t2'
    assert redis('GET','xgj:stock:sku:2') == '8'
    assert sql('SELECT status FROM user_coupon') == '1'
    payment = api(order+'/pay',{},user)
    assert payment['payChannel']=='MOCK' and payment['payNo']
    state(1,1)
    sales(2,17)
    assert api('admin/customer/'+str(customer['id']),token=staff)['totalSpend'] == 17
    assert api('admin/stat/dashboard',token=staff)['todayRevenue'] == 17
    assert api('admin/stat/analysis/customer-segments',token=staff)['avgLtv'] == 17
    api('admin/order/'+no+'/accept',{},staff)
    state(2,1)
    if os.environ.get('TEST_INTENT') == 'baseline':
        from intent_e2e import evaluate,HOLDOUT
        evaluate(api,user,'baseline')
        evaluate(api,user,'holdout-baseline',HOLDOUT)
        return
    if os.environ.get('TEST_INTENT') == 'model':
        from intent_e2e import exercise
        exercise(api,sql,compose,user,staff_login,customer['id'],browser_mode)
    if os.environ.get('TEST_CHAT') == '1':
        from chat_e2e import verify_chat
        verify_chat(api, sql, redis, compose, no, user, staff_login, browser_mode)
    if browser_mode:
        refund = browser_refund(no, user, staff_login)
    else:
        refund = api('u/refund',{'orderNo':no,'type':1,'reason':'Integration test'},user)['refundNo']
        state(7,1)
        review = api('admin/order/'+no,token=staff)
        assert review['refundNo'] == refund and review['refundReason'] == 'Integration test'
        assert api('u/refund/'+refund,token=user)['status'] == 0
        api('admin/refund/'+refund+'/approve',{},staff)
    approve = 'admin/refund/'+refund+'/approve'
    state(8,2)
    if os.environ.get('TEST_CHAT') == '1':
        api('u/chat/send',{'msgType':'text','content':'退款进度','orderNo':no},user)
        msg = api('u/chat/messages?size=1',token=user)['list'][0]
        assert '已退款' in msg['content'] and '模拟退款申请' in msg['content'] and '17.00' in msg['content']
        print('PASS chat refund status and mock amount',flush=True)
    assert api('admin/stat/dashboard',token=staff)['todayRevenue'] == 0
    assert api('admin/customer/page',token=staff)['list'][0]['totalSpend'] == 0
    print('PASS analytics: paid amount 17, refunded amount excluded',flush=True)
    info = api('u/refund/'+refund,token=user)
    assert info['status']==3 and info['orderNo']==no and Decimal(info['amount'])==17
    assert info['refundChannel']=='MOCK' and info['refundTransactionId']
    api(approve,{},staff)
    assert sql('SELECT stock,sales FROM product_sku WHERE id=2') == '10\t0'
    assert sql('SELECT total_stock,sales FROM product WHERE id=1') == '10\t0'
    assert redis('GET','xgj:stock:sku:2') == '10'
    assert sql('SELECT status, order_id IS NULL, used_at IS NULL FROM user_coupon') == '0\t1\t1'
    assert sql('SELECT COUNT(*) FROM refund') == '1'
    assert sql('SELECT GROUP_CONCAT(to_status ORDER BY id) FROM order_status_log') == '0,1,2,7,8'
    sales(0,0)
    sql("""
        INSERT INTO product(id,name,category_id,main_image,min_price,max_price,total_stock,status)
            VALUES(2,'B',1,'/static/images/logo.png',10,10,9,1),(3,'C',1,'/static/images/logo.png',10,10,9,1);
        INSERT INTO group_buy_activity(id,product_id,sku_id,group_price,start_time,end_time,total_join_count,success_count)
            VALUES(1,1,2,9,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY,999,999);
        INSERT INTO group_buy_participant(instance_id,user_id) VALUES(1,1),(1,2);
        INSERT INTO group_buy_instance(id,activity_id,leader_id,target_size,status,expire_at)
            VALUES(1,1,1,2,2,NOW());
        INSERT INTO `order`(id,order_no,user_id,status,pay_status,delivery_type,goods_amount,pay_amount,delivery_fee,group_buy_instance_id)
            VALUES(101,'RECONCILE',(SELECT MIN(id) FROM user),5,1,1,30,21.00,1,1);
        INSERT INTO order_item(id,order_id,product_id,sku_id,product_name,spec_name,image,price,quantity,subtotal)
            VALUES(101,101,1,2,'A','500g','',10,1,10),(102,101,2,3,'B','500g','',10,1,10),
                  (103,101,3,4,'C','500g','',10,1,10);
        INSERT INTO review(order_id,order_item_id,product_id,user_id,rating,images,is_hidden)
            VALUES(101,101,1,1,5,'["pic"]',0),(102,104,1,1,2,'[]',0),(103,105,1,1,1,NULL,1);
    """)
    rows = api('admin/stat/top-products',token=staff)
    assert [r['revenue'] for r in rows] == list(map(Decimal,['6.67','6.66','6.67'])), rows
    assert api('admin/stat/shipping',token=staff) == {'orders':1,'completed':1}
    assert api('admin/group-buy/stats',token=staff)['revenue'] == Decimal('21.00')
    summary = api('pub/product/1')['reviewSummary']
    assert summary == api('pub/review/product/1/summary')
    assert summary == dict(totalCount=2,avgRating=3.5,goodCount=1,middleCount=0,badCount=1,withImageCount=1), summary
    activity = api('pub/group-buy/page')['list'][0]
    assert activity['totalJoinCount'] == 2 and activity['successCount'] == 1, activity
    assert activity == api('pub/group-buy/by-product/1')
    print('PASS group activity counted 2 participants and 1 success despite invalid stored counters',flush=True)
    review = dict(orderId=101, orderItemId=102, rating=4, content='Reviewed', isAnonymous=1)
    api('u/review',review,user)
    for invalid, code in [(review,4001), (dict(review, orderId=102, orderItemId=103),4040)]:
        try:
            api('u/review',invalid,user)
        except HTTPError as error:
            assert error.code == 400 and json.load(error)['code'] == code
        else:
            raise AssertionError('Repeated or mismatched review accepted')
    assert api('pub/product/2')['reviewSummary']['avgRating'] == 4
    assert api('pub/review/product/2')['list'][0]['userName'] == '匿名用户'
    assert sql('SELECT COUNT(*) FROM review WHERE order_item_id=102') == '1'
    assert api('admin/review/page?filter=bad',token=staff)['total'] == 2
    assert api('admin/review/page?filter=withImage',token=staff)['total'] == 1
    assert api('admin/review/page?filter=pendingReply',token=staff)['total'] == 4
    print('PASS admin filters for low rating, images and pending replies',flush=True)
    print('PASS completed order review, anonymous author, duplicate and mismatched order rejected',flush=True)
    print('PASS split after delivery fee, paid group order, shipping completion and visible review average 3.5',flush=True)
    import csv
    import io
    import zipfile
    def export(kind, fmt):
        req = Request(base+'/api/admin/report/export',
                      headers={'Authorization':'Bearer '+staff,'Content-Type':'application/json'},
                      data=json.dumps(dict(reportType=kind,format=fmt)).encode())
        with urlopen(req, timeout=15) as response:
            return response.read()
    def records(kind):
        return list(csv.DictReader(io.StringIO(export(kind,'csv').decode('utf-8-sig'))))
    assert {r['商品ID']:r['销量'] for r in records('inventory')} == {'1':'1','2':'1','3':'1'}
    assert any(Decimal(r['优惠金额']) == 3 for r in records('sales'))
    with zipfile.ZipFile(io.BytesIO(export('sales','xlsx'))) as book:
        sheet = book.read('xl/worksheets/sheet1.xml')
        strings = book.read('xl/sharedStrings.xml') if 'xl/sharedStrings.xml' in book.namelist() else b''
        assert b'RECONCILE' in sheet + strings and no.encode() in sheet + strings
        assert '优惠金额'.encode() in sheet + strings and book.testzip() is None
    print('PASS exported inventory sales, coupon discount in CSV and readable XLSX worksheet',flush=True)
    print('PASS refund 17, duplicate approval, stock, sales, coupon and transition history',flush=True)

def verify_demo_disabled():
    """Restart only the isolated API with the normal prod default and the same test data."""
    config = folder / 'compose.yaml'
    config.write_text(CONFIG.replace('      XIANGUOJI_DEMO_ENABLED: "true"\n', ''), encoding='utf8')
    compose('up','-d','--no-deps','--wait','--wait-timeout','120','--pull','never','app')
    global base
    base = 'http://'+compose('port','app','8080')
    assert base.startswith('http://127.0.0.1:')
    phone = '13800000001'
    for path, payload in [
        ('pub/auth/sms/send', {'phone':phone}),
        ('pub/auth/login/sms', {'phone':phone, 'code':'1234'}),
        ('pub/admin/reset-password', {'username':'admin', 'phone':phone, 'code':'1234',
                                      'newPassword':secrets.token_hex(12)}),
    ]:
        try:
            api(path, payload)
        except HTTPError as exc:
            body = json.load(exc)
            assert exc.code == 400 and body['code'] == 4001 and '演示通道已关闭' in body['msg']
        else:
            raise AssertionError(f'Demo endpoint unexpectedly active: {path}')
    print('PASS prod default rejects mock SMS send, login and admin reset',flush=True)

def alert_test():
    stream = 'xgj:sec:events'
    recovery = redis('XADD',stream,'*','type','IP_BANNED','detail','recover "quoted"\nline')
    rejected = redis('XADD',stream,'*','type','IDOR_ATTEMPT','detail','reject')
    deadline = time.monotonic()+100
    while time.monotonic()<deadline:
        if redis('XLEN',stream+':failed') == '1':
            break
        time.sleep(2)
    else:
        raise RuntimeError('Missing failed event: '+compose('logs','--no-color','sink')[-300:])
    failed = redis('XRANGE',stream+':failed','-','+').splitlines()
    assert rejected in failed and recovery not in failed and '3' in failed
    assert redis('XPENDING',stream,'sec-alerter').splitlines()[0]=='0'
    assert redis('HLEN',stream+':attempts') == '0'
    log = compose('logs','--no-color','sink')
    print(log,flush=True)
    assert log.count('recover ') == 2 and log.count('reject ') == 3
    print('PASS 503 retry, business error quarantine after 3 attempts, pending=0',flush=True)

if __name__ == '__main__':
    browser_mode = os.environ.get('TEST_BROWSER') == '1'
    if browser_mode:
        for client in ('user','merchant'):
            image = ENV['TEST_IMAGE'].replace('xianguoji-server:', 'xianguoji-'+client+':')
            port = ENV['TEST_USER_PORT'] if client == 'user' else ENV['TEST_MERCHANT_PORT']
            CONFIG += f"""
  {client}:
    image: {image}
    ports: ["127.0.0.1:{port}:80"]
    depends_on:
      app: {{condition: service_healthy}}
"""
    if os.environ.get('TEST_INTENT') == 'model':
        CONFIG = CONFIG.replace('      TZ: Asia/Shanghai\n      SPRING_PROFILES_ACTIVE:', '''      TZ: Asia/Shanghai
      CHAT_INTENT_URL: http://intent:8000/intent
      CHAT_MINUTE_LIMIT: 60
      CHAT_DAILY_LIMIT: 100
      CHAT_INTENT_TIMEOUT_MS: 1800
      SPRING_PROFILES_ACTIVE:''')
        CONFIG += '''
  intent:
    image: xianguoji-intent:local
    read_only: true
'''
    if not __debug__:
        raise RuntimeError('Assertions must be enabled')
    with tempfile.TemporaryDirectory(prefix=PROJECT) as tmp:
        folder = Path(tmp)
        schema = (ROOT/'database/schema.sql').read_text(encoding='utf8')
        tables = re.findall(r'^CREATE TABLE .*?^\) ENGINE=.*?;$', schema, re.M|re.S)
        assert len(tables) >= 36 and not any('INSERT INTO' in t for t in tables)
        (folder/'init.sql').write_text('SET NAMES utf8mb4;\n'+'\n'.join(tables)+SEED,encoding='utf8')
        (folder/'compose.yaml').write_text(CONFIG,encoding='utf8')
        (folder/'sink.js').write_text(SINK,encoding='utf8')
        try:
            compose('up','-d','--wait','--wait-timeout','170','--pull','never')
            base = 'http://'+compose('port','app','8080')
            assert base.startswith('http://127.0.0.1:')
            print('PASS isolated stack ready',flush=True)
            checkout()
            if not browser_mode and os.environ.get('TEST_INTENT')!='baseline':
                alert_test()
                verify_demo_disabled()
        except Exception:
            for line in compose('logs','--no-color','--tail','150','app').splitlines():
                if any(x in line for x in ['Caused by:', ' ERROR ', 'Exception:', '[S-17]']):
                    print(line[:210])
            raise
        finally:
            compose('down','--volumes','--timeout','12')
