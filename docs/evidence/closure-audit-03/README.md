# 鲜果记商用闭环复查

结论为继续内测，暂缓开放拼团和真实交易。此次只检查，不修改业务代码、审核库、部署配置或现有镜像。问题等级按交易与服务影响划分。

## 范围与判读

基线为 Git 54bd332 加当前工作区。审核项目的用户端、服务端、商家端镜像 ID 分别为 55f574089920、bdfa449aa26c、fc649f1e71f0，与隔离环境对应的 buyer-test 标签一致。本轮用 Chromium 访问根目录 Compose 的 [分类页](http://127.0.0.1:5173/#/pages/category/category) 和 [商家登录](http://127.0.0.1:5174/login)，仅做访客浏览和界面点击。测试屏幕为买家 393 × 852、商家 1366 × 860。订单号和测试昵称等在截图中遮挡。

领券、开团、参团、模拟支付、退款等写操作仅在临时 Compose 内完成。环境用项目的 schema 和测试种子初始化，独立数据库和 Redis，测试通知指向本机接收器。两名模拟买家、一名测试商家。标准流程先以 2 件单价 10 元的商品使用 8.5 折券，实付 17 元。后续增加专门的边界场景。模拟支付和短信按项目要求保留，未发起真实支付。

[6 个审核服务健康状态](health.txt) · [最终隔离结果](scan08/result.json) · [访客结果](guest02/results.json) · [隔离启动脚本](run-isolated.py) · [隔离检查脚本](checks.py) · [访客脚本](public-checks.py) · [礼盒图片脚本](image-check.py)。结果中 orders 每行依次是订单状态和支付状态。拼团实例 1 表示进行中，2 表示成功。数字为实测业务状态，未做吞吐量测量。检查脚本运行完成代表取证结束，下面列出的异常仍然存在。

## P0 交易和库存

| 编号 | 触发与实际结果 | 期望与验收 |
|---|---|---|
| G1 | 两人团开团后第二人参团。两张订单状态和支付状态均为 0，实例已经成功。再取消第一张订单，实例仍为成功、人数仍为 2。[订单页仍显示正在拼团](scan08/group-list.png) | 明确付款与占位规则。未付款不得触发可履约的成团成功。取消、超时、失败同步人数和订单，退款与恢复库存只执行一次。 |
| G2 | 另建一个当前有效的两人团，只有一人支付，商家接单成功。实例仍为 1/2，订单已进备货状态 2。见 activeEarlyAcceptance | 在接单和出库前检查成团条件，并验证成团失败时不会误发货。 |
| G3 | 普通订单后商品总库存、唯一 SKU、Redis 均为 8。开团后分别为 8、7、7，参团后为 8、6、6。取消后才恢复一致，均为 7。见 launch、group、cancel | 商品详情、SKU、可售缓存随同一笔交易变更，补测最后一件、并发、取消、失败回补。这次没有实测超卖。 |
| G4 | 隔离库安排明天开始的活动。列表会过滤活动时间，但调用正常开团接口仍创建成功，见 future | 业务操作校验开始和结束时间。测试覆盖前一秒、开始、结束和已停用状态。此项只验证接口。 |
| G5 | 订单页点查看拼团，真实人数 1，页面却显示 0/0，详情请求 0 次，邀请按钮缺失。按代码生成的无 # 路径打开后落到首页，补 # 后仍只有占位数据。有效分享码经接口核实。[详情](scan08/group-entry.png) · [分享页](scan08/share-hash.png) | 从开团、查看、复制邀请到好友登录、参团、支付全程走页面。邀请按钮缺失，所以链接测试按代码构造，未声称已完成剪贴板点击。 |

定位见 [拼团创建、扣库存与结算](../../../xianguoji-server/src/main/java/com/xianguoji/server/module/promo/service/impl/GroupBuyServiceImpl.java) 第 107、117、189、213、516 行附近，[支付与接单](../../../xianguoji-server/src/main/java/com/xianguoji/server/module/order/service/impl/OrderServiceImpl.java) 第 343、611 行，[拼团详情](../../../user-front/src/pagesC/group-buy/detail.vue) 第 129、153 行和 [分享页](../../../user-front/src/pagesC/group-buy/share.vue) 第 215、252 行。两个页面在 onMounted 从 page.options 读参数，建议统一改为 onLoad 并加入缺参、加载失败和重试态。订单列表的拼团中还将全部订单分页后再按未付款过滤，存在漏掉后续页记录的风险，未造超过一页的订单验证。

## P1 用户能够看到的异常

| 编号 | 实际复现 | 定位与验收 |
|---|---|---|
| O1 | 支付 17 元后，订单状态 1、支付状态 1，仍列入[待付款](scan08/paid-in-unpaid.png)。买了同一 SKU 两件却写共 1 件。未付款拼团订单也使用实付标签。 | [订单服务](../../../xianguoji-server/src/main/java/com/xianguoji/server/module/order/service/impl/OrderServiceImpl.java) 第 961 行 pending 含待接单。[订单页](../../../user-front/src/pages/order/order.vue) 第 69 行统计了商品行数。待付款仅列未支付单，已付款待接单应进入待发货或单独分组。件数按 quantity 求和。 |
| O2 | 真实待付款响应延迟 900 毫秒，再点已完成。已完成接口总数 0，[页面仍展示待接单](scan08/tab-switch.png)。 | 订单页第 194 行 loading 时直接返回。新筛选要能替换旧请求，旧响应不能写入新页。 |
| C1 | 为真实商品响应加 950 毫秒延迟，先点进口鲜果，再切精品礼盒。选中礼盒却展示 4 件进口水果。[正常](guest02/category2.png) · [错位](guest02/fast-switch.png) | [分类页](../../../user-front/src/pages/category/category.vue) 第 113 行存在同类问题。分类、订单都未伪造响应内容。 |
| M1 | 点击测试系统通知，详情接口直读有内容，页面发出 0 次详情请求并提示[消息不存在或已删除](scan08/message.png)。 | [消息详情](../../../user-front/src/pagesC/message/detail.vue) 第 44 行使用与拼团页相同的参数读取方式。应验证通知正文、跳转和已读状态。 |
| R1 | 普通配送单实付 24 元含配送费 4 元。对其中一件退 10 元，重复审批后核对退款成功、订单恢复已完成。退款/售后列表找不到它。[截图](scan08/partial-history.png) | 部分退款将订单恢复状态 5，售后筛选只查 7 和 8。按退款记录查询，保留已处理、部分退款、驳回及复核历史。驳回列表遗漏为代码推断。 |
| V1 | 构造刚过期但仍为未使用状态的券，个人信息返回 1 张，券包可用 0 张、失效 1 张。 | [个人信息](../../../xianguoji-server/src/main/java/com/xianguoji/server/module/user/service/impl/UserServiceImpl.java) 第 52 行只看状态，[券包](../../../xianguoji-server/src/main/java/com/xianguoji/server/module/promo/service/impl/PromoServiceImpl.java) 第 147 行还看时间。统一条件。 |
| I1 | 发票申请后商家回复请补充开票相关信息，待处理列表变 0。用户页收到回复后只展示文字，无补充或重新提交入口。 | [发票处理](../../../xianguoji-server/src/main/java/com/xianguoji/server/module/buyer/InvoiceController.java) 和 [用户账单](../../../user-front/src/pagesC/buyer/index.vue) 第 60 行。前半段为接口实测，后半段为代码核对。建议区分待补资料、处理中、已开具和驳回，可追溯票据或外部开票结果。 |

## 商家端无效入口

- [创建优惠券](scan08/draft.png) 填入名称点保存草稿。出现开发中提示，写请求为 0，重新加载后名称为空。[实现](../../../merchant-front/src/views/CouponCreate.vue) 第 354 行。
- [登录](guest02/login.png) 的申请商户入驻、隐私政策、服务条款、系统反馈及[找回密码](guest02/forgot-password.png)的后三项共 7 处。逐一点击后 URL、窗口数、可见正文均未改变。源码为无链接事件的 a 标签。单店模式可撤下入驻入口，政策和反馈应有真实去向。
- 代码核对发现[记住我](../../../merchant-front/src/views/Login.vue) 第 94、148、177 行只绑定了勾选值，没有传入登录流程。未用真实账号做跨浏览器重启实验。

## 商业规则与阶段性缺口

- 需确认拼团是否包邮。当前基础配送费 4 元，免邮门槛 39 元，配送拼团单商品 8 元、运费 0、实付 8 元。普通配送单 20 元收 4 元。拼团的[结算页](../../../user-front/src/pagesB/checkout/index.vue)第 342 行固定为零，服务端同样只用团价。若活动包邮，应在活动规则明确展示，若无特例应复用报价逻辑。
- 查看物流与查看详情在订单页共用跳转。已有状态、预约时间和异常反馈，但未见完整配送轨迹或签收凭证。自配送可先支持出发时间、联系人、预计送达、签收和异常处理。接第三方配送时再支持承运方和轨迹回传。
- 会员兑换商品是 [固定三个券档](../../../xianguoji-server/src/main/java/com/xianguoji/server/module/buyer/BuyerController.java)，账单最近 100 笔、工单 50 条、积分明细各 30 条。长期运营需要历史翻页与查询。每单仅一次成功退款为明示业务限制，多商品分次售后需先确定规则。
- 从现有数据库表和商家页面看，生鲜经营还可补采购批次、到货验收、损耗报废、保质期提醒、盘点与出入库流水。如已有外部进销存系统，优先定义同步和对账接口。
- 正式收款前需另验支付回调、失败补偿、退款对账、短信送达、开票交付、条款与客服联络渠道。生产环境还需备份恢复演练和真机回归。此前[全量 Maven 结果](../orchard-live-01/README.md)有 3 个失败、178 个错误，本轮未重跑，不能据此断言当前数量不变。

## 验证范围和复现

首轮观察到礼盒图片短暂空白。独立复测[首张](gift01/gift-1.png)与[后续](gift01/gift-10.png)显示图片最终有内容，未判为永久缺图。没有用此次观察推断性能指标。

在项目根目录使用 Python 3.12、Playwright Chromium 与 Docker Desktop。运行前确认本地 buyer-test 标签对应审核镜像。脚本依赖项目现有模拟测试种子，输出目录必须是新的。隔离脚本复用 [docker-e2e.py](../../../scripts/docker-e2e.py) 中支付前的测试夹具，在首次模拟付款后进入专项检查，退出时删除临时栈。本轮并未重跑整个历史套件。

```powershell
$dir = 'docs/evidence/closure-audit-03'
$run = Get-Date -Format yyyyMMdd-HHmmss
py -3.12 -X utf8 "$dir/public-checks.py" "guest-$run"
py -3.12 -X utf8 "$dir/image-check.py" "image-$run"
py -3.12 -X utf8 "$dir/run-isolated.py" "scan-$run"
```

scan08 共输出 18 组观察结果，无脚本异常，临时环境已销毁。早期 scan01 至 scan07 属于调试记录，含脚本参数、选择器、金额序列化和模拟支付过密触发限流等中断。最终脚本将交易场景分开执行。本轮未验证微信真机、生产支付、外部配送和高并发，也未覆盖全部页面及所有角色。未对用户端、商家端或服务端业务代码做修改。
