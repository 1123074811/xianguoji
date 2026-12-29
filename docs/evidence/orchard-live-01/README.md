# 鲜果记用户端 V2 实装验收

2026-12-28 · 工作区基于 `54bd332` · [原型范围](../orchard-v2/README.md) · [构建与测试摘要](results.txt) · [镜像、请求与浏览器记录](public9/checks.json)

本轮覆盖 P0 购物、履约、售后、消息、设置与账户，以及 P1 会员等级、成长、积分商城、降价提醒、到货提醒和商品评价。未增加 P2。以下结果对应本地 Docker 演示环境，不能据此判定可生产上线。

## 实际页面和基线

在根目录 Compose 以访客身份打开 [首页](http://127.0.0.1:5173/#/pages/index/index)、[我的](http://127.0.0.1:5173/#/pages/profile/profile)、[商品 3](http://127.0.0.1:5173/#/pagesA/goods-detail/index?id=3)。同入口对比使用 393 × 852。最终版另测 360 × 800 和 430 × 932，Chromium 145 的 9 组检查均无页面级横向溢出及未捕获异常。未检查所有内部容器。

| 场景 | 修改前 | 复验 |
| --- | --- | --- |
| 首页、会员入口与商品卡 | [首页](home-before.png) | [首页](public9/home-after.png) |
| 个人中心与权益入口 | [我的](profile-before.png) | [我的](public9/profile-after.png) |
| 商品图片、规格和提醒 | [商品详情](detail-before.png) | [商品详情](public9/detail-after.png) |
| 售后弹层重复标题 | [双标题](flow3/apply.png) | [单标题和凭证入口](flow9/apply.png) |
| 无营业时间的门店显示营业中 | [门店列表](flow7/stores.png) | [显示时间未提供](flow9/stores.png) |
| 结算文案、金额和无效优惠行 | [改前](flow7/checkout-pickup.png) | [改后](flow9/checkout-pickup.png) |
| 自提缺少门店位置，商家可见核销码，时段无日期 | [页面](flow4/pickup.png) · [接口及代码基线](fulfillment-before.json) | [用户自提](flow9/pickup.png) · [商家核销](flow9/merchant-collected.png) · [可预约时段](public9/checks.json) |

两端使用相同的模拟订单服务及临时数据，买家浏览器视口 390 × 844，商家默认视口 1280 × 720。页面中的 Test 商品、固定自提码、订单编号等只存在于隔离用例中。演示素材沿用 V2 水果插图，非商品实拍。历史中间截图保留供排查，最终图在 `public9` 和 `flow9`。

## 已复验的业务结果

| 操作 | 结果 |
| --- | --- |
| 结算中断和重试 | 仅中断预览请求，[禁止提交](flow9/checkout-retry.png)。恢复请求再点击重试，[20 元商品加 4 元配送费](flow9/checkout.png)。切到自提，搜索无结果后清空，选店、用券，浏览器提交并模拟支付 17 元。购物袋清空，优惠券已使用，MySQL、Redis 库存均为 8。 |
| 金额变化和取消 | 实际应付 17，提交预期 16 被拒，商品、券、库存保持原状。另测用户取消和 16 分钟前的未付订单被定时任务取消，两次库存均从 8 恢复到 10，券恢复可用。 |
| 配送 | 按北京时间返回带日期的未来时段。超范围地址和过期时段均被拒。有效订单实付 24 元，按原订单配送方式出库并确认收货，库存均为 8。配送异常重复申请及商家重复处理只发送一次回复通知。 |
| 自提 | [买家申请改约](flow9/pickup.png)，商家在订单管理收到待办并答复。商家列表和详情不返回核销码。买家直接确认、错码和重复核销均被拒，正确核销只写一条完成记录，[买家页面不再展示码](flow9/collected.png)。门店信息读取当前门店记录。改约和补送由商家手动回复安排，未对接运力或预约容量。 |
| 售后与账单 | [模拟实付 17](flow9/payment.png) → 买家申请 → 商家审批 → [买家确认已退款](flow9/refunded.png)。重复审批未重复回补。另一笔实付 21 元含运费 1 元，驳回后附图片路径申请复核，退款 6.66，商品净额 13.34，开票申请净额 14.34。当前每单允许一次成功退款。 |
| 会员与券 | [会员中心](flow9/member.png)和[积分商城](flow9/points.png)可打开。按每笔已完成订单扣除运费与退款后的商品金额向下取整，退款后成长 20 → 13，另加 600 元后为 613。同一兑换请求执行两次只发一张券，成长值 613、积分 513。原型的 300、600 成长门槛及 100、180、320 积分兑券沿用为默认业务规则。 |
| 订阅、评价与客服 | 价格降低、售罄后补货各产生一条站内消息。暂停期间保留订阅。完成订单可评价，匿名、重复和商品归属有检查，追评可回读。工单提交、商家答复、买家评分通过接口验证。本轮未重测 AI 转人工全过程。 |
| 账号与隐私 | [设置](flow9/settings.png)可打开，停止足迹后无新增记录。模拟短信换绑、注销、未完成交易阻止注销、撤回后旧登录失效均通过。升级前无设备标识的用户需重新登录。 |

## 验收边界

- 根目录 6 个服务均 healthy。H5、商家登录、健康检查、商品、配送设置和两份静态素材均为 HTTP 200。旧库由[启动脚本](../../../scripts/start-docker.ps1)重复执行[只建缺失表的迁移](../../../database/migrations/V20261228__buyer.sql)，新增 8 张表。交易与故障演练只写临时 Compose，使用合成账号、模拟短信和支付，以及内部告警接收器。测试结束后销毁临时栈和卷。
- 服务端跳过测试打包、商家前端、H5 和微信小程序编译成功。用户端 Vitest 49/49、商家端 37/37，后端专项 94/94。隔离接口模式记录 35 行 PASS，浏览器模式 39 行 PASS，存在重叠，不能相加计作独立用例。商家浏览器在切换页面时记录 15 条 ERR_ABORTED，含字体、地图及接口请求，未观察到该流程的页面异常。用户端另有主动中断结算请求的恢复测试。
- 全量 Maven 基线 688 项，10 失败、182 错误。复跑 691 项，3 失败、178 错误、0 跳过。失败涉及 URL 校验和转义断言。错误中 173 项为 IllegalState，存在 Testcontainers 无法连接 Docker 和测试配置在 profile 文件内声明 spring.profiles.active 两种启动错误，另有 4 项 Mockito 多余桩及 1 项员工密码用例异常。未将全量结果标为通过。
- 支付、短信均为模拟通道，开票仅含申请与人工答复。未实测微信真机、真实税务开票、外部配送、真实资金、全量页面离线恢复或性能提升。发票、隐私条款、积分规则和退款次数限制上线前需业务复核。未推送代码。

## 复验命令

在项目根目录的 PowerShell 使用已安装的 JDK 17、Maven、Node、Python 3.12 和 Playwright Chromium。根目录启动会使用本机审核库。选择新的输出目录，避免覆盖证据。浏览器与接口脚本会自行创建临时库。以下命令使用已经构建的 local 镜像，源代码更新后使用 `./scripts/start-docker.ps1 -Rebuild`。

```powershell
./scripts/start-docker.ps1
$stamp = Get-Date -Format yyyyMMdd-HHmmss
py -3.12 -X utf8 docs/evidence/orchard-live-01/verify-public.py "docs/evidence/review-$stamp"
$env:TEST_IMAGE = 'xianguoji-server:local'
$env:TEST_BROWSER = '0'
py -3.12 -X utf8 scripts/docker-e2e.py
$env:TEST_BROWSER = '1'
$env:TEST_EVIDENCE = '1'
$env:EVIDENCE_RUN = "review-$stamp/browser"
py -3.12 -X utf8 scripts/docker-e2e.py
Push-Location user-front
npm.cmd test
npm.cmd run build:mp-weixin
Pop-Location
Push-Location merchant-front
npm.cmd test
Pop-Location
Push-Location xianguoji-server
mvn.cmd -B "-Dtest=CartServiceImplTest,AuthServiceImplTest,JwtUtilTest,OrderNoUtilTest,ReviewServiceTest,GroupBuyServiceTest,DeliveryWindowsTest,ShopServiceTest" test
mvn.cmd -B test
Pop-Location
```

[公开页面复验脚本](verify-public.py)记录视口、页面宽度、未捕获异常数、镜像 ID 和 HTTP 状态。[隔离交易和浏览器脚本](../../../scripts/docker-e2e.py)中的 `browser_refund`、`browser_pickup` 和 `browser_checkout` 可回放操作。保留脱敏 PASS 行与原始日志摘要，未收集登录令牌或真实支付资料到报告。
