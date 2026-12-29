# 鲜果记 V2 交互原型与验收记录

[本机 Docker 入口](http://127.0.0.1:5189/) · [离线单文件](../../prototype/orchard-v2/index.html) · [回放脚本](../../prototype/orchard-v2/verify.py) · [17 条检查记录](browser/checks.json) · [配送与评价操作轨迹](browser/delivery.zip)

## 范围和入口

基线为 54bd332 工作区的 V1 本机预览。393 × 852 视口下对比 [V1 首页](baseline.png)、[V2 首页](browser/home.png)、[V1 我的](baseline-me.png)、[V2 我的](browser/me.png)。正式 H5 与商家端、原有 Compose、审核库均未改动。

桌面顶部切换六组场景。三块屏幕共享本页数据，点击每块右上角图标可单独体验。手机宽度直接进入单屏。设置或右上角可重置 V2。刷新会回到首页并保留本机状态，建议在同一标签页演练。

| 范围 | 入口与操作 |
| --- | --- |
| P0 商品、购物袋 | [逛店选果](browser/board0.png) 中搜索、切换规格、加购。在「场景演练」模拟改价、库存不足、售罄和下架，返回购物袋更新或移除。 |
| P0 订单、配送、自提 | [下单履约](browser/board2.png) 可选择时段、地址和门店。范围外地址拦截，运费按门槛计算。提交后演练支付失败、超时、取消、备货、自提核销、逾期改约、[配送异常](browser/exception.png)和补送。 |
| P0 售后、客服 | [售后服务](browser/board3.png) 可选坏果数量、上传示例凭证、部分或全额退款、驳回申诉和[退款进度](browser/refunded.png)。会话中向小果申请人工并确认，可排队、模拟接待或转留言工单，查看历史与评价。 |
| P0 账户、隐私、设置 | [账户设置](browser/board4.png) 可模拟换绑、查看及退出其他设备、注销、退出登录、查看演示协议、撤回授权。开关写入本机，缓存仅计算浏览记录的 UTF-8 大小。 |
| P0 消息、财务、异常 | [场景演练](browser/board5.png) 可查看分类消息、已读与跳转、支付退款净额及模拟发票。断网、加载失败、无数据与商品不存在均有恢复入口。 |
| P1 会员等级、成长体系、积分商城 | [会员权益](browser/board1.png) 展示等级、成长进度和兑换记录。每笔已完成订单按扣券后的商品实付整元累计，退款重算。示例升级门槛为 300 和 600，积分兑券不影响成长。 |
| P1 降价提醒、到货提醒 | [开启订阅](browser/subscriptions.png) 后模拟草莓降价、车厘子补货，从 [消息中心](browser/messages.png) 回到商品。通知偏好影响新消息。 |
| P1 商品评价 | 已完成订单内选择商品、星级、配图，发布后可 [追评与模拟商家回复](browser/review.png)。 |

## 实测

- 本机独立 Compose 服务 prototype 为 healthy，端口 5189。原有 app、intent、merchant、mysql、redis、user 六个服务均为 healthy。Chromium 145.0.7632.6 访问 HTTP 200，响应与离线 HTML 逐字节相同。SHA-256 为 `690ab99237c3b32e0957366daf7d4ffbdd60d18011817ee6fa767a9de469a5bd`。
- 商品 69.80 元减 10 元，实付 59.80 元。对同一提交按钮连续触发两次只新增一单。草莓库存 101 → 100，优惠券 3 → 2，模拟超时后分别回到 101 和 3。重新结算后完成补送和收货，成长值 567 → 626，升级至金果。
- 独立场景中 100 积分兑换 5 元券后剩余 467，成长仍为 567。另一场景按一份蓝莓申请 59 元，驳回、申诉、通过后成长 567 → 508。另单全额退款 198 元。开关刷新后保留，一条浏览记录缓存从 3 B 清至 0 B。
- 1330 × 1020 下检查六组桌面画面。320 × 695、360 × 800、393 × 852、430 × 932、768 × 1024 验证主要购买与设置路径的横向边界，1280 × 800 验证初始布局。回放中未捕获页面异常，未观察到入口外 HTTP 请求。

## 演示边界

商品基于 V1 保存的本机公开数据快照，选取六款水果，图片为生成的设计示意。初始订单、库存事件、服务区、会员等级和积分政策均为演示方案，未启用其他 P1 或 P2 模块。金额由本地数据计算。客服为本地规则，身份、位置、消息、支付、短信、申诉、履约、对账和开票均在浏览器模拟。图片只在当前会话预览，协议为示例文本。请勿输入真实资料。

未接入实际商户、外部通道或生产后端。脚本只验证原型交互，未覆盖跨标签页并发、服务器幂等、全量 SKU 库存事务、真实税务对账、真机与其他浏览器。独立 HTML 无应用构建步骤。

## 本机复验

在仓库根目录运行，需本机 Nginx 镜像、Python 3.12、Playwright 和 Chromium。回放只使用新浏览器上下文。省略脚本末尾 URL 可验证离线文件。

```powershell
docker compose -p xianguoji-orchard-v2 -f docker-compose.yml -f docs/prototype/orchard-v2/preview.yml up -d --no-deps --pull never prototype
py -3.12 -X utf8 docs/prototype/orchard-v2/verify.py (Join-Path 'docs/evidence' ('orchard-v2-check-'+(Get-Date -Format yyyyMMdd-HHmmss))) http://127.0.0.1:5189/
py -3.12 -m playwright show-trace docs/evidence/orchard-v2/browser/delivery.zip
```
