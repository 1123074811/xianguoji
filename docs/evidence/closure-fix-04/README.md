# 鲜果记 P0、P1、P2 闭环验收

基线为 [上轮审计](../closure-audit-03/README.md) 的 Git 54bd332 加原工作区改动。复用此前的[隔离基线](../closure-audit-03/scan08/result.json)及[访客基线](../closure-audit-03/guest02/results.json)。原审计仅明列 P0、P1。本轮将无效商家入口、配送计价与履约、会员运营、历史查询、分次售后、门店库存管理作为 P2。真实收款、短信仍模拟。

## P0　拼团和库存

| 场景 | 修复与实测 |
|---|---|
| 占位、付款与履约 | 旧版未付款即成团、单人已付款可接单。现在两人占位仍在[等待付款](verify04/group-success.png)，单人付款时接单被拒，两个模拟支付完成后允许接单。成团通知在事务提交后推送。 |
| 取消与过期 | 两名未付款买家取消团长单后，人数清零、两单取消、库存从 6 恢复到 8。团员已付 8 元时，团长取消与[调度扫描过期](expiry01/result.json)分别实测一次，各仅退一笔，商品、SKU、Redis 均为 8。普通未付款订单仍走 15 分钟超时。 |
| 活动与库存边界 | 未来、已结束、停用活动拒绝开团。最后 1 件由两名买家并发开团，1 成功、1 库存不足，取消后 3 处均恢复到 1。未测大并发和精确到毫秒的开始边界。 |
| 真实浏览器 | 旧版[详情显示 0/0](../closure-audit-03/scan08/group-entry.png)。修复路由、分享链接、同页刷新，验证[开团结算](extra02/launch.png) → [详情](verify04/group-entry.png)复制邀请 → 另一已登录浏览器[参团](extra02/join.png) → [两人已成团](extra02/formed.png)。访客分享页单独验证，未跑从未登录到短信登录后自动续接的完整链路。 |

[专项数据](verify04/result.json) · [分次退款、抢最后一件、浏览器成团和台账](extra02/result.json) · [超时脚本](expiry.py)。orders 字段每行依次是订单状态、支付状态。过期测试在隔离库调整实例截止时间，等候服务每 5 分钟执行的扫描任务。

## P1　用户体验与交易记录

- 2 件同规格商品按合计件数显示。17 元已支付订单退出[待付款](verify04/paid-in-unpaid.png)。真实待付款响应延迟 900 毫秒后切换[已完成](verify04/tab-switch.png)，旧响应不会再覆盖。分类延迟 950 毫秒后快速切换，结果与[正常进入礼盒](guest01/category2.png)一致，见[快速切换](guest01/fast-switch.png)。
- [消息详情](verify04/message.png)发起 1 次详情请求，正文、已读状态、点击相关内容进入工单均已核对。刚过期的券不计入可用数，个人页和券包均为 0。
- [部分退款历史](verify04/partial-history.png)保留原已完成订单。发票支持补充抬头、重新提交、处理中、驳回与已开具。实测补充后商家回填 HTTPS 示例链接，核对用户账单状态，未连接税务平台或验证真实票据。
- 商家优惠券[草稿](verify04/draft.png)按员工在当前浏览器保存，重载恢复名称。登录记忆分本次会话和本机持久保存，单测覆盖登出。单店模式去除入驻入口，[登录](guest01/login.png)和[找回密码](guest01/forgot-password.png)各 3 个说明入口可打开、关闭。反馈提供联系指引，登录后进入帮助中心提交。

## P2　运营功能与边界

- 按普通配送规则报价，8 元拼团商品另收 4 元，合计 12 元，自提免配送费。门店可维护配送员、电话、预计送达、图片凭证，记录[发出与签收](verify04/delivery.png)。[首次签收截图](verify03/delivery.png)出现签收早于出发 1 秒，统一时间来源后验证签收不早于出发、与完成时间一致，商家上传的凭证与买家端下载内容逐字节相同。第三方实时物流未接入。
- 实付 24 元含运费 4 元，分两次各退 10 元，重复审批未重复退款，剩余可申请 0 件，第三次被拒。部分退款按实付比例向下取分，不分摊运费，折扣分摊可能有分币尾差。历史退款缺明细需人工核对。换货驳回释放 1 件额度，补发重复处理仅扣一次，买家确认后结束。换货交接由门店线下安排。
- [会员设置](verify04/loyalty.png)支持三级名称、权益、成长门槛和兑换券增改、库存、上下架。测试二级门槛调整到 220，库存 1 的奖励重复兑换后只扣一次，剩余 0。检索后工单两页分别为 50、1 条，账单为 100、1 条，成长明细为 30、30 条，各自无重叠。
- 商家商品管理打开[库存台账](extra02/inventory.png)。可售库存 4，采购批次验收 3 件后为 7，报废 2 件后为 5，实盘为 1。重放报废请求未重复扣减，过期库存快照拒绝写入，商品编辑保留原 SKU 编号和实时库存。可核查前 7 天至未来 3 天到期的入库批次。现有库存为期初，未回填旧流水。按规格记录可售变动，未自动按批次分配销售或隔离过期余货，门店须核对实存并登记损耗。

## 环境与复现

本机根目录 Compose [最终状态](health-final.txt)，更新前保留 before-closure04 三个应用镜像。保留审核库卷，[增量建表](../../../database/migrations/V20261229__closure.sql)由[启动脚本](../../../scripts/start-docker.ps1)执行。除增量建表外本机只做访客和健康检查。交易、库存及造数使用临时 Compose、独立 MySQL、Redis、模拟支付、短信和本地告警接收器，脚本结束销毁。

[测试和构建摘要](tests.txt) · [访客数据](guest01/results.json) · [主回归](../../../scripts/docker-e2e.py) · [隔离入口](run-isolated.py) · [专项脚本](checks.py) · [扩展脚本](extended.py) · [访客脚本](public-checks.py)。买家 Chromium 393 × 852，商家 1366 × 860，公开登录页 1366 × 900。部分截图已遮挡，手机号、订单与图片均为测试数据。两套主回归有重复场景，不累计成独立用例。主回归 flow39、verify04 和 Maven 复验使用最终服务端镜像对应代码。integration38、extra02、expiry01 在最后的签收时间及凭证路径修正前运行。没有做性能测量、生产备份恢复、真实支付对账、真机或全量 Maven 验证，[以往的全量测试问题](../orchard-live-01/README.md)仍须单独复核。

根目录 PowerShell，需本地 buyer-test 镜像、Docker Desktop、Python 3.12、Playwright Chromium。每次使用新目录，不能指向既有证据目录。

```powershell
$dir = 'docs/evidence/closure-fix-04'
$id = Get-Date -Format yyyyMMdd-HHmmss
py -3.12 -X utf8 "$dir/public-checks.py" "guest-$id"
py -3.12 -X utf8 "$dir/run-isolated.py" "verify-$id"
py -3.12 -X utf8 "$dir/run-isolated.py" "extra-$id" extended
py -3.12 -X utf8 "$dir/run-isolated.py" "expiry-$id" expiry
```
