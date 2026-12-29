# 鲜果记购买路径复验

## 为什么改

旧版游客点加号进入登录页，登录用户点多规格商品加号进入详情页。随后点立即购买，会先向购物袋写入一次再以购物袋行号结算。见[原首页](beforeEdge/home.png)、[游客路由](beforeEdge/result.json)、[登录用户路由与请求](beforeBuy/result.json)。

[Shopify 商品卡选项](https://help.shopify.com/en/manual/online-store/storefront-search/search-and-discovery-recommendations)允许用户从弹层选规格、加购、直接结账或展开详情。[Baymard 生鲜研究](https://baymard.com/research-articles/grocery-add-to-cart-buttons)关注列表里已购数量的反馈。[京东购物流程](https://help.jd.com/user/issue/34-18.html)保留购物车调整数量与确认订单的步骤。本次统一使用文字「选购」，单规格也先展示数量与小计，减少误加。参考 [Shopify 直接结账](https://help.shopify.com/zh-CN/manual/online-store/dynamic-checkout/dynamic-checkout)拆出单次购买，服务端独立预览与校验。

## 本机审核

根目录 Compose 的 [H5 首页](http://127.0.0.1:5173/#/pages/index/index) 使用原审核数据，本轮未在这里下单或添加活动。[服务与镜像](health.txt)记录 6 个健康服务、新旧镜像和 HTTP 结果。

- Edge 159.0.4402.78，393 × 852，游客打开[首页](afterEdge/home.png)，点草莓「选购」，原页打开[规格面板](afterEdge/sku.png)，300g 为 ¥39.90，500g 为 ¥59.00。关闭后点首个快捷入口「限时拼团」，进入[拼团专区](afterEdge/groups.png)。审核库 5 条活动均为状态 0，当前时间窗内 0 条，接口 total=0。商家端在商品编辑的「拼团设置」维护活动。
- 同路径 Chromium 145.0.7632.6，[393 宽](afterChrome/sku.png)、[320 宽](small/sku.png)通过。见 [Edge](afterEdge/result.json)、[Chromium](afterChrome/result.json)、[窄屏](small/result.json)。三轮未捕获页面异常、控制台 error 或新嵌入框架。
- 原截图的 frame-ancestors 与 main.7ee886d8.js 错误在新旧干净 Edge 均未复现。资源列表未发现该脚本，无法凭截图断定是哪段代码触发。[MDN 说明](https://developer.mozilla.org/zh-CN/docs/Web/HTTP/Reference/Headers/Content-Security-Policy/frame-ancestors)中 none 禁止页面被嵌入，保留此策略和 X-Frame-Options DENY。原用户配置若仍报错，请对照禁用扩展的 InPrivate 窗口并查看报错脚本的完整 URL。

## 隔离交易

临时 Compose、合成用户和商品、模拟短信与支付、独立 MySQL 和 Redis。完成后移除测试栈。[检查脚本](check.py)和[原始结果](after70/result.json)中 plus 表示同一位置新旧按钮的对照。

|操作|实际结果|
|---|---|
|点选购、切换规格|未跳转，0 次购物袋写入。默认有货 500g，2kg 售罄禁选，1kg 数量上限 3。[选 2 份小计 ¥36](after70/chosen.png)|
|确认加袋|1 次请求，1kg × 2，[卡片及底栏同步显示 2](after70/added.png)|
|单买|同规格单买 1 份，袋中仍保留 2 份。[详情选 500g × 2](after70/details.png)也能单独结算。游客选 2 份后模拟短信登录，回到该规格与数量的结算页|
|拼团|从[专区](after70/groups.png)按活动指定的 [1kg ¥15](after70/group-quote.png) 开团，第二位用户通过分享码参团。模拟支付各 ¥15，[两人成团](after70/group-complete.png)，状态 2，库存 3 → 2 → 1，最终数据库与 Redis 均为 1|
|直购提交与撤销|¥18 − ¥2.70 = ¥15.30。混合来源、超库存、过期报价及重复请求被拒绝。仅生成 1 个非拼团订单，数据库和 Redis 库存 1 → 0 → 1，取消后优惠券恢复可用，提交时同规格购物袋仍有 2 份|
|订单入口|[我的拼团](after70/my-groups.png)在第二排可见，新用户无订单时可直接回专区|

[构建与回归摘要](tests.txt)为日志筛选结果。前端 52 项通过，后端选定 6 个测试类 75 项通过，H5、微信小程序和后端构建完成。H2 单测模拟库存协作，库存变更由隔离 MySQL 和 Redis 核实。常规隔离流程记录 40 条 PASS，含[购物袋结算](flow70/checkout.png)、[模拟支付](flow70/payment.png)、[退款](flow70/refunded.png)及重复审批。构建日志有 Sass 弃用和静态资源提示，fruit.webp 实际请求 200。未验证真实支付、短信、真机小程序或所有浏览器扩展组合。未做性能对比。after64 至 after69 和 flow68 为中间轮次，以 after70 和 flow70 为准。

## 复验方式

Windows PowerShell，从仓库根目录执行。需已安装项目依赖、Playwright 浏览器、Edge、Docker，根目录 Compose 已启动。隔离脚本需本次构建的 xianguoji-server、xianguoji-user、xianguoji-merchant 三个 buyer-test 标签。再次执行时使用新的证据目录名。

```powershell
py -3.12 -X utf8 docs/evidence/home-06/review.py checkEdge01 393
py -3.12 -X utf8 docs/evidence/home-06/review.py checkSmall01 320
py -3.12 -X utf8 docs/evidence/home-06/run.py repeat01
$env:TEST_IMAGE='xianguoji-server:buyer-test'
$env:TEST_BROWSER='1'
$env:TEST_EVIDENCE='0'
$env:EVIDENCE_RUN='home-06/flowRepeat01'
py -3.12 -X utf8 scripts/docker-e2e.py
Push-Location user-front
npm.cmd test
npm.cmd run build:h5
npm.cmd run build:mp-weixin
Pop-Location
Push-Location xianguoji-server
mvn.cmd -B '-Dtest=CartServiceImplTest,OrderServiceImplTest,GroupBuyServiceTest,PromoServiceImplTest,StockRedisHelperTest,DeliveryWindowsTest' test
Pop-Location
```

[首页只读复验脚本](review.py)和[隔离启动脚本](run.py)可复跑。原始含环境信息的日志留在本机，仅摘录脱敏结果。
