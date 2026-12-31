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
           TEST_PAY_KEY=secrets.token_hex(32),
           TEST_PAY_IMAGE=os.environ.get('TEST_PAY_IMAGE','xianguoji-payment:local'),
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
  payment:
    image: ${TEST_PAY_IMAGE}
    environment:
      PAYMENT_SECRET: ${TEST_PAY_KEY}
      PAYMENT_TEST: "1"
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
      payment: {condition: service_healthy}
    ports: ["127.0.0.1::8080"]
    environment:
      TZ: Asia/Shanghai
      SPRING_PROFILES_ACTIVE: prod
      PAYMENT_MOCK_URL: http://payment:8090
      PAYMENT_OFFLINE: "true"
      PAYMENT_SECRET: ${TEST_PAY_KEY}
      BUYER_ALERT_DELAY_MS: "900"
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


def use_test_buyer(buyer,user):
    import base64
    mask = 'xgj2025'
    encoded = base64.b64encode(bytes(ord(c)^ord(mask[i%len(mask)]) for i,c in enumerate(user))).decode()
    buyer.evaluate("t => localStorage.setItem('token',t)",encoded)

def browser_coupon(user):
    """Use the isolated stack's seeded coupon for the subsequent checkout."""
    from playwright.sync_api import sync_playwright
    user_url = 'http://' + compose('port','user','80')
    assert user_url.startswith('http://127.0.0.1:')
    output = ROOT / 'docs' / 'evidence' / os.environ.get('EVIDENCE_RUN', PROJECT)
    evidence = os.environ.get('TEST_EVIDENCE') == '1'
    with sync_playwright() as pw:
        browser = pw.chromium.launch()
        try:
            buyer = browser.new_page(viewport={'width':393, 'height':852})
            buyer.set_default_timeout(12000)
            buyer.goto(user_url + '/')
            buyer.wait_for_url('**/pages/index/index**')
            use_test_buyer(buyer,user)
            buyer.reload()
            ticket = buyer.locator('.claim-ticket').first
            ticket.wait_for()
            assert '8.5折' in ticket.inner_text()
            assert ticket.bounding_box()['y'] + ticket.bounding_box()['height'] < buyer.locator('.tab-bar').bounding_box()['y']
            with buyer.expect_response('**/api/u/coupon/1/receive') as result:
                ticket.locator('.claim').click()
            assert result.value.ok
            buyer.get_by_text('已领取',exact=True).first.wait_for()
            buyer.locator('.tab-bar').get_by_text('我的',exact=True).click()
            buyer.locator('.wallet').get_by_text('1',exact=True).wait_for()
            buyer.wait_for_load_state('networkidle')
            widths = buyer.locator('.panel').evaluate_all('(els) => els.map(el=>el.clientWidth)')
            assert len(widths) == 5 and len(set(widths)) == 1, widths
            if evidence:
                output.mkdir(exist_ok=True,parents=True)
                buyer.wait_for_timeout(1700)
                buyer.screenshot(path=output/'profile-member.png',mask=[buyer.locator('.who .name')],mask_color='#d3e9de')
            buyer.locator('.wallet').click()
            buyer.locator('.tab-item.active').get_by_text('已领取',exact=True).wait_for()
            buyer.get_by_text('Test coupon',exact=True).first.wait_for()
            if evidence:
                buyer.wait_for_load_state('networkidle')
                buyer.screenshot(path=output/'coupon-owned.png')
            buyer.get_by_text('去使用',exact=True).first.click()
            buyer.wait_for_url('**/pages/index/index**')
            buyer.locator('.hero').wait_for()
            print('PASS browser coupon: claim -> profile (5 aligned panels) -> owned -> shop',flush=True)
        finally:
            browser.close()

def browser_refund(no, user, staff_login):
    """Drive both clients with their test sessions. Never send an API request to the review database."""
    from playwright.sync_api import sync_playwright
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
            use_test_buyer(buyer,user)
            result_url = user_url + '/#/pagesB/payment-result/index?status=success&orderNo=' + no
            buyer.goto(result_url)
            buyer.reload()
            buyer.get_by_text('模拟支付成功',exact=True).wait_for()
            assert buyer.locator('.price-box .price').inner_text() == '17.00'
            assert buyer.locator('.result-container .header-nav').count()==0
            if evidence:
                buyer.screenshot(path=output/'payment.png')
            for scene, route, label in [
                ('member','buyer/index?tab=member','成长与权益'),
                ('points','buyer/index?tab=points','我的券包'),
                ('settings','settings/index','通知与隐私')]:
                buyer.goto(user_url + '/#/pagesC/'+route)
                buyer.reload()
                buyer.get_by_text(label).first.wait_for()
                buyer.wait_for_timeout(400)
                if evidence:
                    buyer.screenshot(path=output/(scene+'.png'))
            print('PASS browser: membership, points store and settings',flush=True)
            buyer.goto(user_url + '/#/pagesB/order-detail/index?orderNo='+no)
            buyer.reload()
            assert buyer.get_by_text('订单详情',exact=True).count()==1
            buyer.get_by_text('申请售后', exact=True).first.click()
            if evidence:
                buyer.locator('.refund-sheet').wait_for()
                buyer.screenshot(path=output/'apply.png')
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
            seller.goto(staff_url+'/finance')
            link = seller.locator('aside a[href="/finance"]')
            link.wait_for()
            seller.evaluate('async () => {await document.fonts.ready}')
            assert link.locator('.material-symbols-outlined').bounding_box()['width'] <= 32
            assert link.bounding_box()['height'] <= 60
            seller.get_by_text('核对模拟账单', exact=True).click()
            seller.get_by_text('共核对 1 笔，发现 0 笔差异', exact=False).wait_for()
            seller.get_by_text('¥17.00',exact=True).first.wait_for()
            if evidence:
                seller.screenshot(path=output/'finance.png')
            print('PASS finance browser: reconciled one simulation receipt, zero differences',flush=True)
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
            def loaded_logo(row):
                img = row.locator('img[src="/images/logo.png"]').first
                img.wait_for()
                assert img.evaluate("async el => {await el.decode(); return el.naturalWidth > 0}")
            loaded_logo(seller.locator('tbody'))
            if evidence:
                seller.screenshot(path=output/'dashboard.png',full_page=True)
            print('PASS browser: campaign, chat and paid item revenue',flush=True)
            seller.get_by_role('button',name=re.compile('查看商品')).click()
            seller.wait_for_url('**/goods')
            seller.get_by_role('columnheader',name='库存',exact=True).wait_for()
            goods_row = seller.locator('tbody tr').filter(has_text='Test product')
            goods_row.wait_for()
            loaded_logo(goods_row)
            stock = goods_row.locator('td').nth(3).inner_text().strip()
            assert stock == '8 件' and goods_row.locator('td.text-error').count() == 0, goods_row.inner_text()
            assert sql('SELECT total_stock FROM product WHERE id=1') == '8'
            print('PASS goods inventory column and database both 8 before refund approval',flush=True)
            if evidence:
                seller.screenshot(path=output/'goods.png')
            # 保留图片失败回退覆盖，独立于正常静态资源的加载。
            seller.route('**/images/logo.png', lambda route: route.abort())
            seller.reload(wait_until='domcontentloaded')
            goods_row.get_by_text('nutrition', exact=True).wait_for(state='attached')
            assert not goods_row.locator('img').count()
            seller.unroute('**/images/logo.png')
            print('PASS browser: dashboard and goods logo decoded, missing product image falls back',flush=True)
            seller.goto(staff_url+'/reports',wait_until='domcontentloaded')
            seller.get_by_text('当前库存快照',exact=True).wait_for()
            assert seller.locator('option[value=pdf]').count() == 0
            if evidence:
                seller.screenshot(path=output/'reports.png')
            map_requests = []
            seller.on('request', lambda req: map_requests.append('maps') if urlsplit(req.url).path == '/maps' else None)
            seller.goto(staff_url+'/shipping',wait_until='domcontentloaded')
            seller.get_by_label('配送半径').wait_for()
            assert not map_requests
            print('PASS browser: same-origin delivery settings work without a third-party map',flush=True)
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


def cart_and_group_checks(user, staff, uid):
    """Only called from TEST_CART on this script's disposable test stack."""
    from concurrent.futures import ThreadPoolExecutor
    from threading import Barrier

    def buyer(path, data=None):
        return api('u/' + path, data, user)

    def inventory():
        db = int(sql('SELECT stock FROM product_sku WHERE id=2'))
        assert db == int(redis('GET', 'xgj:stock:sku:2'))
        return db

    for initial in (0, 1):
        if initial:
            sql('UPDATE cart_item SET quantity=1')
        gate = Barrier(8)
        def add_one(_):
            gate.wait(timeout=5)
            buyer('cart', dict(skuId=2, quantity=1))
        with ThreadPoolExecutor(8) as pool:
            list(pool.map(add_one, range(8)))
        assert buyer('cart/count') == initial + 8
    rejected('u/cart', dict(skuId=2, quantity=2), user, 6001)
    assert buyer('cart/count') == 9
    print('PASS atomic insert/increment, quantity badge and rollback at stock limit')

    sql('UPDATE cart_item SET quantity=2')
    item = buyer('cart/list')['items'][0]
    pickup = dict(cartItemIds=[item['id']], deliveryType=2, pickupPointId=1)
    for start, end, discount in [(-2, -1, 0), (1, 2, 0), (-1, 1, 5)]:
        sql(f"""DELETE FROM promotion_rule;
            INSERT INTO promotion_rule(name,min_amount,discount,start_time,end_time,status)
            VALUES('offer',15,5,DATE_ADD(NOW(),INTERVAL {start} DAY),DATE_ADD(NOW(),INTERVAL {end} DAY),1)""")
        assert buyer('cart/list')['discountAmount'] == discount
        assert buyer('order/preview',pickup)['payAmount'] == 20 - discount
    redis('SET','xgj:stock:sku:2','10')
    sql('UPDATE promotion_rule SET end_time=NOW()-INTERVAL 1 HOUR')
    rejected('u/order/submit',dict(pickup,expectedAmount=15,payMethod='mock'),user,4090)
    assert inventory() == 10 and sql('SELECT COUNT(*) FROM `order`') == '0'
    print('PASS expired, scheduled and active promotions, stale quote rejected before commit')

    sql('UPDATE product_sku SET stock=1 WHERE id=2')
    rejected('u/order/preview',pickup,user,6001)
    sql('UPDATE product_sku SET status=0,stock=10 WHERE id=2')
    assert buyer('cart/list')['totalAmount'] == 0
    rejected('u/order/preview',pickup,user,6005)
    sql(f"INSERT INTO cart_item(user_id,product_id,sku_id,quantity) VALUES({uid+1},1,2,1)")
    ids = [int(row) for row in sql('SELECT id FROM cart_item').splitlines()]
    buyer('cart/remove',dict(ids=ids))
    assert not buyer('cart/list')['items'] and int(sql('SELECT user_id FROM cart_item')) == uid+1
    print('PASS low stock, disabled SKU and owner-scoped batch removal')

    sql(f"""UPDATE product_sku SET status=1 WHERE id=2;
        INSERT INTO user_address(id,user_id,consignee,phone,province,city,district,detail,longitude,latitude)
        VALUES(1,{uid},'Tester','13800000001','','','','Test address',120,30);
        UPDATE delivery_setting SET min_order_amount=30 WHERE id=1;
        INSERT INTO group_buy_activity(id,product_id,sku_id,group_price,start_time,end_time)
        VALUES(1,1,2,9,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY)""")
    group = dict(deliveryType=1,addressId=1,activityId=1,expectedAmount=13,
                 payMethod='mock',requestKey='checkout-0001')
    assert api('pub/group-buy/quote/1?deliveryType=1')['minOrderAmount'] == 30
    rejected('u/group-buy/launch',group,user,4001)
    assert inventory() == 10
    sql('UPDATE delivery_setting SET min_order_amount=9 WHERE id=1')
    def launch(data):
        return buyer('group-buy/launch',data)['orderNo']
    with ThreadPoolExecutor(8) as pool:
        numbers = list(pool.map(launch, [group] * 8))
    no = numbers[0]
    assert len(set(numbers)) == 1 and launch(group) == no and inventory() == 9
    assert buyer('order/'+no)['payAmount'] == 13
    assert sql('SELECT COUNT(*) FROM group_buy_instance') == '1'
    assert sql('SELECT COUNT(*) FROM `order`') == '1'
    assert api('admin/order/page?keyword=13800000001',token=staff)['total'] == 1
    rejected('u/group-buy/launch',dict(group,expectedAmount=12),user,4090)
    rejected('u/group-buy/launch',{k:v for k,v in group.items() if k!='requestKey'},user,4090)
    second = launch(dict(group,requestKey='checkout-0002'))
    assert second != no and inventory() == 8
    for number in (no, second):
        buyer('order/'+number+'/cancel',{})
        assert buyer('order/'+number)['status'] == 6
    assert inventory() == 10
    print('PASS minimum, concurrent launches, changed payload, legacy replay, new intent, search and cancellation')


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
    if os.environ.get('TEST_PAYMENT') == '1':
        from payment_e2e import run
        run(user,staff)
        return
    customers = api('admin/customer/page?size=20',token=staff)
    assert customers['total'] == 1 and customers['list'][0]['orderCount'] == 0
    customer = customers['list'][0]
    if os.environ.get('TEST_CART') == '1':
        return cart_and_group_checks(user, staff, int(customer['id']))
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
        except HTTPError as exc:
            assert exc.code==400 and json.load(exc)['code']==4000
        except RuntimeError as exc:
            assert ': 4000 ' in str(exc)
        else:
            raise AssertionError('Missing range check: '+path)
    print('PASS analytics: empty orders, masked phone, empty page and range validation',flush=True)
    if browser_mode:
        browser_coupon(user)
    else:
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
    try:
        api('u/order/submit',dict(dto,payMethod='mock',expectedAmount=16),user)
        raise AssertionError('accepted stale amount')
    except HTTPError as exc:
        assert exc.code == 400 and json.load(exc)['code']==4090
    except RuntimeError as exc:
        assert '4090' in str(exc), str(exc)
    assert sql("SELECT stock FROM product_sku WHERE id=2")=='10'
    assert sql("SELECT status FROM user_coupon")=='0'
    assert api('u/cart/list',token=user)['items'][0]['id']==item['id']
    print('PASS stale quote rejected, stock, coupon and cart preserved',flush=True)
    no = api('u/order/submit',dict(dto,payMethod='mock',expectedAmount=17),user)['orderNo']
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
    assert api('u/payment/'+no,token=user)['amount']==17
    payment = api(order+'/pay',{'payMethod':'MOCK'},user)
    repeat = api(order+'/pay',{'payMethod':'MOCK'},user)
    assert repeat['payNo']==payment['payNo'] and repeat['state']=='PAID'
    print('PASS gateway payment and idempotent replay',flush=True)
    assert payment['payChannel']=='MOCK' and payment['payNo']
    state(1,1)
    sales(2,17)
    assert api('admin/customer/'+str(customer['id']),token=staff)['totalSpend'] == 17
    assert api('admin/stat/dashboard',token=staff)['todayRevenue'] == 17
    assert api('admin/stat/analysis/customer-segments',token=staff)['avgLtv'] == 17
    api('admin/order/'+no+'/accept',{},staff)
    state(2,1)
    if os.environ.get('TEST_AGENT')=='1':
        from agent_e2e import verify_agent
        assert PROJECT.startswith('xgj-e2e-') and base.startswith('http://127.0.0.1:')
        verify_agent(api,sql,redis,compose,no,user,staff,Path(os.environ['EVIDENCE_RUN']))
        return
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

    buyer_checks(user,staff)
    sql("UPDATE `order` SET pickup_point_id=1,pickup_code='123456' WHERE order_no='SERVICE4'")
    pickup='u/order/SERVICE4'
    buyer_order=api(pickup,token=user)
    assert buyer_order['pickupPoint']['name']=='Test pickup' and buyer_order['pickupCode']=='123456'
    assert not api('admin/order/SERVICE4',token=staff).get('pickupCode')
    orders=api('admin/order/page',token=staff)['list']
    assert any(x['orderNo']=='SERVICE4' for x in orders) and all(not x.get('pickupCode') for x in orders)
    rejected(pickup+'/confirm',{},user,6002)
    verify='admin/order/SERVICE4/pickup-verify'
    rejected(verify,dict(pickupCode='123455'),staff,4001)
    assert api(pickup,token=user)['status']==4
    if browser_mode:
        browser_pickup(user,staff_login)
    else:
        api(verify,dict(pickupCode=buyer_order['pickupCode']),staff)
    rejected(verify,dict(pickupCode=buyer_order['pickupCode']),staff,6002)
    done=api(pickup,token=user)
    assert done['status']==5 and done['finishedAt'] and not done.get('pickupCode')
    assert sql("SELECT COUNT(*) FROM order_status_log l JOIN `order` o ON o.id=l.order_id WHERE o.order_no='SERVICE4' AND l.to_status=5")=='1'
    print('PASS pickup code buyer only, no direct confirmation, wrong code blocked, one completion, replay rejected',flush=True)
    if not browser_mode:
        timeout_checks(user)
        delivery_checks(user,staff)
    account_checks(user)

def rejected(path,data,token,code):
    try:
        api(path,data,token)
        raise AssertionError('unexpected success '+path)
    except HTTPError as exc:
        body=json.load(exc)
        assert exc.code==400 and body['code']==code,(exc.code,body['code'],path)

def delivery_checks(user,staff):
    sql("""
        UPDATE delivery_setting SET time_slots=JSON_ARRAY(JSON_OBJECT('label','明日上午','start','09:00','end','12:00')),
        service_area=JSON_OBJECT('center',JSON_ARRAY(120,30),'radius',2000) WHERE id=1;
        INSERT INTO user_address(id,user_id,consignee,phone,province,city,district,detail,longitude,latitude)
        VALUES(1,(SELECT MIN(id) FROM user),'Test','','','','','Test address',120,30),
              (2,(SELECT MIN(id) FROM user),'Test','','','','','Far address',121,30);
    """)
    slots=api('pub/delivery-setting')['availableSlots']
    tomorrow=sql("SELECT DATE_FORMAT(NOW()+INTERVAL 1 DAY,'%Y-%m-%d')")
    assert slots==[tomorrow+' 09:00–12:00'],slots
    api('u/cart',dict(skuId=2,quantity=2),user)
    item=api('u/cart/list',token=user)['items'][0]
    dto=dict(deliveryType=1,addressId=1,cartItemIds=[item['id']],deliveryTime=slots[0],payMethod='mock')
    quote=api('u/order/preview',dto,user)
    assert quote['deliveryFee']==4 and quote['payAmount']==24
    rejected('u/order/submit',dict(dto,addressId=2),user,4001)
    rejected('u/order/submit',dict(dto,deliveryTime='2000-01-01 09:00–12:00'),user,4000)
    assert sql('SELECT stock FROM product_sku WHERE id=2')=='10'
    no=api('u/order/submit',dict(dto,expectedAmount=24),user)['orderNo']
    order='u/order/'+no
    assert api(order,token=user)['deliveryTime']==slots[0]
    api(order+'/pay',{'payMethod':'MOCK'},user)
    api('admin/order/'+no+'/accept',{},staff)
    api('admin/order/'+no+'/ship',dict(deliveryType=2),staff)
    assert api(order,token=user)['status']==3
    api(order+'/confirm',{},user)
    done=api(order,token=user)
    assert done['status']==5 and done['payAmount']==24 and done['deliveryFee']==4
    assert sql('SELECT stock FROM product_sku WHERE id=2')=='8' and redis('GET','xgj:stock:sku:2')=='8'
    print('PASS dated slot, stale and out-of-zone rejection, 20 + 4 fee, delivered, stock 8 SQL and Redis',flush=True)

def timeout_checks(user):
    # Isolated fixture was repriced and restocked by the alert test.
    sql("UPDATE product_sku SET price=10,stock=10 WHERE id=2")
    redis('SET','xgj:stock:sku:2','10')
    coupon=next(x for x in api('u/coupon/list?status=0',token=user) if x['couponId']==1)
    for expired in (False,True):
        api('u/cart',dict(skuId=2,quantity=2),user)
        item=api('u/cart/list',token=user)['items'][0]
        payload=dict(deliveryType=2,pickupPointId=1,cartItemIds=[item['id']],userCouponId=coupon['id'],
                     expectedAmount=17,payMethod='mock')
        no=api('u/order/submit',payload,user)['orderNo']
        path='u/order/'+no
        assert api(path,token=user)['status']==0
        assert sql('SELECT stock FROM product_sku WHERE id=2')=='8'
        assert sql('SELECT status FROM user_coupon WHERE coupon_id=1')=='1'
        if expired:
            sql(f"UPDATE `order` SET created_at=NOW()-INTERVAL 16 MINUTE WHERE order_no='{no}'")
            for _ in range(75):
                if api(path,token=user)['status']==6: break
                time.sleep(1)
        else:
            api(path+'/cancel',{},user)
        result=api(path,token=user)
        assert result['status']==6 and result['payStatus']==0
        assert sql('SELECT stock FROM product_sku WHERE id=2')=='10'
        assert redis('GET','xgj:stock:sku:2')=='10'
        assert sql('SELECT status FROM user_coupon WHERE coupon_id=1')=='0'
        print('PASS', 'scheduled timeout' if expired else 'buyer cancellation',
              'unpaid order, inventory restored in SQL and Redis, coupon available', flush=True)
        if not expired: time.sleep(5)

def account_checks(user):
    try:
        api('u/buyer/close',dict(text='确认注销'),user)
        raise AssertionError('closed with pending orders')
    except HTTPError as exc:
        assert exc.code==400 and json.load(exc)['code']==4001
    assert len(api('u/buyer/devices',token=user))==1
    def login(number):
        api('pub/auth/sms/send',dict(phone=number))
        return api('pub/auth/login/sms',dict(phone=number,code='1234'))['token']
    def revoked(session):
        try:
            api('u/buyer/devices',token=session)
            raise AssertionError('revoked device accepted')
        except HTTPError as exc:
            assert exc.code==401
    alternate=login('13800000002')
    api('pub/auth/sms/send',dict(phone='13800000003'))
    api('u/buyer/phone',dict(phone='13800000003',code='1234'),alternate)
    assert sql("SELECT COUNT(*) FROM user WHERE phone='13800000003'")=='1'
    api('u/buyer/close',dict(text='确认注销'),alternate)
    revoked(alternate)
    assert sql("SELECT COUNT(*) FROM user WHERE phone IS NULL AND status=0")=='1'
    print('PASS mock phone rebind, closure and refusal with pending orders',flush=True)
    api('u/buyer/withdraw',{},user)
    revoked(user)
    assert sql('SELECT COUNT(*) FROM buyer_session')=='0'
    assert sql('SELECT COUNT(*) FROM buyer_preference WHERE alerts=0 AND history=0')=='1'
    print('PASS withdrawal clears sessions and stops alerts and history',flush=True)

def buyer_checks(user,staff):
    def buyer(path,data=None):
        return api('u/buyer/'+path,data,user)
    assert buyer('member')['growth']==20
    assert len(buyer('devices'))==1
    buyer('settings',dict(alerts=False,history=False))
    api('u/footprint/1',{},user)
    assert sql("SELECT COUNT(*) FROM footprint")=='0'
    review_id=api('pub/review/product/2')['list'][0]['id']
    buyer('review/'+str(review_id),dict(text='Fresh'))
    assert api('pub/review/product/2')['list'][0]['followup']=='Fresh'
    print('PASS buyer device, history disabled and review followup',flush=True)
    buyer('alerts',dict(skuId=2,enable=True))
    sql("UPDATE product_sku SET price=9 WHERE id=2")
    time.sleep(2)
    assert len(buyer('alerts'))==1
    buyer('settings',dict(alerts=True,history=True))
    def wait_alert():
        for _ in range(20):
            if not buyer('alerts'): return
            time.sleep(.35)
        raise AssertionError('alert not delivered')
    wait_alert()
    sql("UPDATE product_sku SET stock=0 WHERE id=2")
    buyer('alerts',dict(skuId=2,enable=True))
    sql("UPDATE product_sku SET stock=1 WHERE id=2")
    wait_alert()
    assert sql("SELECT COUNT(*) FROM message WHERE link_url LIKE '%skuId=2' AND type=3")=='2'
    print('PASS price and restock alerts exactly once, pause and resume',flush=True)
    # Historical fixture needs a matching original charge in both ledgers.
    compose('exec','-T','payment','python','-c',"""
import sqlite3
with sqlite3.connect('/ledger/wallet.db') as db:
    db.execute("INSERT INTO wallet(ref,parent,cents,state,trade) VALUES('fixture101','',2100,'PAID','fixtureTrade101')")
""")
    sql("""UPDATE `order` SET pay_method='MOCK',pay_trade_no='fixtureTrade101' WHERE id=101;
           INSERT INTO payment_order(order_no,pay_no,channel,cents,state,trade_no)
           VALUES('RECONCILE','fixture101','MOCK',2100,'PAID','fixtureTrade101')""")
    claim=dict(orderNo='RECONCILE',type=1,orderItemId=102,quantity=1,reason='Bad fruit')
    first=api('u/refund',claim,user)['refundNo']
    api('admin/refund/'+first+'/reject',dict(reason='Need evidence'),staff)
    rejected=api('u/order/RECONCILE',token=user)
    assert rejected['status']==5 and rejected['rejectReason']=='Need evidence'
    assert buyer('member')['growth']==20
    no=api('u/refund',dict(claim,reason='复核 · Bad fruit',images=['/static/images/logo.png']),user)['refundNo']
    assert first!=no and api('admin/order/RECONCILE',token=staff)['refundImages']==['/static/images/logo.png']
    print('PASS rejected refund restores order, resubmission with attachment has a new number',flush=True)
    assert api('admin/order/RECONCILE',token=staff)['refundAmount']==Decimal('6.66')
    for _ in range(2): api('admin/refund/'+no+'/approve',{},staff)
    assert buyer('member')['growth']==13
    assert buyer('bills')[0]['refunded']==Decimal('6.66')
    assert sum(x['revenue'] for x in api('admin/stat/top-products',token=staff))==Decimal('13.34')
    buyer('invoice/RECONCILE',dict(text='Test'))
    assert api('admin/invoice',token=staff)[0]['amount']==Decimal('14.34')
    api('admin/invoice/RECONCILE',dict(text='Done'),staff)
    assert buyer('bills')[0]['reply']=='Done'
    print('PASS partial refund 6.66, paid 21, item net 13.34, invoice 14.34 and duplicate approval',flush=True)
    sql("INSERT INTO `order`(order_no,user_id,status,pay_status,delivery_type,goods_amount,pay_amount) VALUES('EARN',(SELECT MIN(id) FROM user),5,1,2,600,600)")
    for _ in range(2): buyer('redeem',dict(index=0,requestKey='test-redemption'))
    member=buyer('member')
    assert (member['growth'],member['points'])==(613,513)
    assert len(member['spent'])==1 and sql("SELECT COUNT(*) FROM user_coupon WHERE status=0 AND coupon_id<>1")=='1'
    print('PASS 613 growth, 513 points, one coupon for repeated redemption',flush=True)

    for status, mode in [(4,2),(3,1)]:
        order='SERVICE'+str(status)
        sql(f"INSERT INTO `order`(order_no,user_id,status,pay_status,delivery_type,goods_amount,pay_amount) VALUES('{order}',(SELECT MIN(id) FROM user),{status},1,{mode},8,8)")
        for _ in range(2): api('u/order/'+order+'/fulfillment',dict(text='Test request'),user)
        assert api('admin/order/requests',token=staff)[0]['orderNo']==order
        for _ in range(2): api('admin/order/'+order+'/fulfillment',dict(text='Test reply'),staff)
        assert api('admin/order/requests',token=staff)==[]
        result=api('u/order/'+order,token=user)
        assert result['status']==status and len(result['updates'])==2
        assert not result['updates'][0]['requested'] and result['updates'][1]['requested']
        assert sql(f"SELECT COUNT(*) FROM message WHERE link_url LIKE '%={order}'")=='1'
    print('PASS pickup reschedule and delivery issue, reply and notification once, order status preserved',flush=True)
    api('u/feedback',dict(type='other',content='Test feedback'),user)
    tid=str(api('admin/tickets',token=staff)[0]['id'])
    api('admin/tickets/'+tid,dict(text='Test solved'),staff)
    assert not api('admin/tickets',token=staff)
    buyer('tickets/'+tid+'/5',{})
    ticket=buyer('tickets')[0]
    assert ticket['rating']==5 and ticket['reply']=='Test solved' and ticket['status']==1
    print('PASS ticket, merchant reply and user rating',flush=True)

def browser_pickup(user, staff_login):
    from playwright.sync_api import sync_playwright
    user_url = 'http://' + compose('port','user','80')
    staff_url = 'http://' + compose('port','merchant','80')
    assert all(url.startswith('http://127.0.0.1:') for url in (user_url, staff_url))
    output = ROOT / 'docs' / 'evidence' / os.environ.get('EVIDENCE_RUN',PROJECT)
    with sync_playwright() as pw:
        browser = pw.chromium.launch()
        try:
            buyer = browser.new_page(viewport={'width':390,'height':844})
            buyer.set_default_timeout(10000)
            buyer.goto(user_url + '/')
            use_test_buyer(buyer,user)
            buyer.goto(user_url+'/#/pagesB/order-detail/index?orderNo=SERVICE4')
            buyer.reload()
            buyer.get_by_text('123456',exact=True).wait_for()
            buyer.get_by_text('Test address',exact=True).wait_for()
            buyer.get_by_text('申请自提改约 ›',exact=True).click()
            buyer.locator('uni-modal textarea,uni-modal input').first.fill('明天上午十点')
            buyer.get_by_text('确定',exact=True).last.click()
            buyer.get_by_text('已提交，等待商家回复').wait_for()
            seller = browser.new_page()
            seller.set_default_timeout(10000)
            seller.goto(staff_url+'/login',wait_until='domcontentloaded')
            seller.evaluate("""v=>{localStorage.setItem('admin_token',v.token);
                localStorage.setItem('admin_info', JSON.stringify(v.userInfo))}""",staff_login)
            seller.goto(staff_url+'/orders')
            seller.get_by_text('明天上午十点').first.click()
            seller.get_by_text('自提改约与逾期处理').first.click()
            seller.get_by_placeholder('请输入处理说明').fill('已改到明天上午十点，到店请出示自提码')
            seller.get_by_text('通知用户',exact=True).last.click()
            seller.get_by_text('已改到明天上午十点').first.wait_for()
            buyer.reload()
            buyer.get_by_text('已改到明天上午十点').first.wait_for()
            if os.environ.get('TEST_EVIDENCE')=='1':
                buyer.screenshot(path=output/'pickup.png')
            assert seller.get_by_text('123456',exact=True).count()==0
            seller.get_by_text('核销自提码',exact=True).first.click()
            seller.get_by_placeholder('输入自提码').fill('123456')
            with seller.expect_response(lambda r:r.url.endswith('/api/admin/order/SERVICE4/pickup-verify')) as verified:
                seller.get_by_text('核销',exact=True).last.click()
            assert verified.value.json()['code']==0
            seller.get_by_text('已核销',exact=True).first.wait_for()
            buyer.reload()
            buyer.get_by_text('已完成',exact=True).first.wait_for()
            assert buyer.get_by_text('123456',exact=True).count()==0
            if os.environ.get('TEST_EVIDENCE')=='1':
                buyer.screenshot(path=output/'collected.png')
                seller.locator('div.bg-white').filter(has_text='订单进度').last.screenshot(path=output/'merchant-collected.png')
            print('PASS browser: pickup code, request, merchant inbox, reply, verification and buyer sees completed',flush=True)
            browser_checkout(buyer,user_url,user,output)
            browser_offline(buyer,seller,user_url,staff_url,user,staff_login['token'],output)
        finally:
            browser.close()

def browser_checkout(buyer,user_url,user,output):
    def snap(name):
        if os.environ.get('TEST_EVIDENCE')=='1':
            buyer.wait_for_timeout(320)
            buyer.screenshot(path=output/(name+'.png'))
    sql("UPDATE product_sku SET price=10,stock=10 WHERE id=2")
    redis('SET','xgj:stock:sku:2','10')
    api('u/cart',dict(skuId=2,quantity=2),user)
    cart=api('u/cart/list',token=user)['items'][0]
    preview_url='**/api/u/order/preview'
    buyer.route(preview_url,lambda route: route.abort())
    buyer.goto(user_url+'/#/pagesB/checkout/index?cartItemIds='+str(cart['id']))
    buyer.reload()
    retry=buyer.get_by_text('结算信息加载失败，点击重试',exact=True)
    retry.wait_for()
    assert buyer.get_by_text('提交订单',exact=True).count()==0
    snap('checkout-retry')
    buyer.unroute(preview_url)
    retry.click()
    buyer.get_by_text('Test product',exact=True).first.wait_for()
    buyer.get_by_text('提交订单',exact=True).first.wait_for()
    assert buyer.locator('.bottom-bar .price').inner_text()=='¥24.00'
    buyer.get_by_text('网络错误',exact=True).first.wait_for(state='hidden')
    snap('checkout')
    print('PASS browser: interrupted quote blocks submit, retry returns total 24.00',flush=True)
    buyer.get_by_text('到店自提',exact=True).first.click()
    buyer.get_by_text('请选择自提点',exact=True).first.click()
    buyer.locator('.pickup-card').first.wait_for()
    buyer.get_by_text('暂未提供营业时间',exact=True).wait_for()
    assert buyer.get_by_text('营业中',exact=True).count()==0
    snap('stores')
    buyer.locator('.search-inner input').fill('No matching store')
    buyer.get_by_text('没有匹配门店，点击清空搜索').click()
    buyer.locator('.pickup-card').first.click()
    buyer.locator('.address-info').filter(has_text='Test pickup').first.wait_for()
    buyer.get_by_text('提交订单',exact=True).first.wait_for()
    buyer.locator('.coupon-row').click()
    buyer.get_by_text('Test coupon',exact=True).first.click()
    buyer.locator('.bottom-bar .price').filter(has_text='¥17').first.wait_for()
    buyer.get_by_text('提交订单',exact=True).first.wait_for()
    assert buyer.locator('.bottom-bar .price').inner_text()=='¥17.00'
    snap('checkout-pickup')
    with buyer.expect_response(lambda r:r.url.endswith('/api/u/order/submit')) as response:
        buyer.get_by_text('提交订单',exact=True).first.click()
    result=response.value.json()
    assert result['code']==0,result.get('code')
    no=result['data']['orderNo']
    buyer.get_by_text('确认模拟支付',exact=True).first.wait_for()
    snap('cashier')
    awaiting=api('u/order/'+no,token=user)
    assert awaiting['status']==0 and awaiting['payStatus']==0 and awaiting['payAmount']==17
    buyer.get_by_text('确认模拟支付',exact=True).first.click()
    buyer.get_by_text('模拟支付成功',exact=True).first.wait_for()
    snap('cashier-paid')
    assert buyer.locator('.price-box .price').inner_text()=='17.00'
    paid=api('u/order/'+no,token=user)
    assert paid['status']==1 and paid['payStatus']==1 and paid['payAmount']==17
    assert paid['pickupPoint']['name']=='Test pickup' and not paid.get('pickupCode')
    assert sql("SELECT stock FROM product_sku WHERE id=2")=='8' and redis('GET','xgj:stock:sku:2')=='8'
    assert sql("SELECT status FROM user_coupon WHERE coupon_id=1")=='1'
    assert not api('u/cart/list',token=user)['items']
    print('PASS browser: checkout, select store, coupon, submit, mock pay 17, cart emptied, stock 8',flush=True)

def browser_offline(buyer,seller,user_url,staff_url,user,staff,output):
    time.sleep(5.2)
    dto=dict(deliveryType=2,pickupPointId=1,directBuy=dict(skuId=2,quantity=1))
    dto['expectedAmount']=str(api('u/order/preview',dto,user)['payAmount'])
    no=api('u/order/submit',dto,user)['orderNo']
    buyer.goto(user_url+'/#/pagesB/order-detail/index?orderNo='+no)
    buyer.reload()
    buyer.get_by_text('继续付款',exact=True).first.click()
    buyer.get_by_text('到店付款',exact=True).first.click()
    buyer.get_by_text('确认到店付款',exact=True).first.click()
    buyer.get_by_text('订单已提交，到店付款',exact=True).first.wait_for()
    if os.environ.get('TEST_EVIDENCE')=='1':
        buyer.wait_for_timeout(350)
        buyer.screenshot(path=output/'offline.png')
    path='admin/order/'+no
    assert api(path,token=staff)['payStatus']==0
    api(path+'/accept',{},staff)
    api(path+'/ship',dict(deliveryType=2),staff)
    seller.goto(staff_url+'/orders/'+no)
    collect=seller.get_by_text('确认线下收款',exact=True).first
    collect.wait_for()
    assert not seller.get_by_text('核销自提码',exact=True).count()
    seller.get_by_text('线下待收款',exact=True).first.wait_for()
    collect.click()
    ack=seller.get_by_text('已收到款项',exact=True).first
    ack.wait_for()
    if os.environ.get('TEST_EVIDENCE')=='1':
        seller.wait_for_timeout(350)
        seller.screenshot(path=output/'confirm-collection.png')
    ack.click()
    seller.get_by_text('核销自提码',exact=True).first.wait_for()
    assert api(path,token=staff)['payStatus']==1
    seller.get_by_text('线下已收款',exact=True).first.wait_for()
    if os.environ.get('TEST_EVIDENCE')=='1':
        seller.wait_for_timeout(350)
        seller.screenshot(path=output/'after-collection.png')
    print('PASS browser: resume pending order, choose pay in store, staff acknowledgement unlocks pickup verification',flush=True)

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
        if os.environ.get('TEST_AGENT') == '1':
            planner = (ROOT/'docker-compose.yml').read_text('utf8').split('  planner:\n',1)[1].split('\n  intent:',1)[0]
            planner = planner.replace('    networks: [inference]\n','').replace('./.temp/agent-models/',ROOT.as_posix()+'/.temp/agent-models/')
            CONFIG = CONFIG.replace('      CHAT_INTENT_URL:', '      CHAT_PLANNER_ENABLED: "true"\n      CHAT_INTENT_URL:')
            CONFIG = CONFIG.replace('xianguoji-intent:local',ENV['TEST_IMAGE'].replace('xianguoji-server:', 'xianguoji-intent:'))
            CONFIG += '\n  planner:\n'+planner
    if not __debug__:
        raise RuntimeError('Assertions must be enabled')
    with tempfile.TemporaryDirectory(prefix=PROJECT) as tmp:
        folder = Path(tmp)
        schema = (ROOT/'database/schema.sql').read_text(encoding='utf8')
        tables = re.findall(r'^CREATE TABLE .*?^\) ENGINE=.*?;$', schema, re.M|re.S)
        assert len(tables) >= 36 and not any('INSERT INTO' in t for t in tables)
        policies = (ROOT/'database/migrations/V20270101__buyer_policies.sql').read_text('utf8')
        (folder/'init.sql').write_text('SET NAMES utf8mb4;\n'+'\n'.join(tables)+SEED+'\n'+policies,encoding='utf8')
        (folder/'compose.yaml').write_text(CONFIG,encoding='utf8')
        (folder/'sink.js').write_text(SINK,encoding='utf8')
        try:
            compose('up','-d','--wait','--wait-timeout','170','--pull','never')
            base = 'http://'+compose('port','app','8080')
            assert base.startswith('http://127.0.0.1:')
            print('PASS isolated stack ready',flush=True)
            checkout()
            if not browser_mode and os.environ.get('TEST_PAYMENT')!='1' and os.environ.get('TEST_INTENT')!='baseline' and os.environ.get('TEST_AGENT')!='1' and os.environ.get('TEST_CART')!='1':
                alert_test()
                verify_demo_disabled()
        except Exception:
            for line in compose('logs','--no-color','--tail','150','app').splitlines():
                if any(x in line for x in ['Caused by:', ' ERROR ', 'Exception:', '[S-17]']):
                    print(line[:210])
            raise
        finally:
            compose('down','--volumes','--timeout','12')
