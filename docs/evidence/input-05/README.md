# 鲜果记输入校验、网络边界与员工会话复验

本轮以 [最终测试摘要](tests-final.txt)、[最终浏览器与接口记录](sessions057/result.json) 和 [部署抽查](health-final.txt) 为准。其他编号目录保留中间轮次。测试使用独立 Compose 项目、临时 MySQL / Redis、合成用户与商品、模拟收款及短信、本地告警接收器。未向审核库发测试订单。登录凭证、完整日志及演示账号手机号未收录。

## 复现与对照

| 同一场景 | 修改前 | 最终结果 |
| --- | --- | --- |
| Chromium 393 × 852，在 `/#/pagesC/address/index` 输入 26 位数字手机号、纯数字姓名与详情后点保存 | [输入框接受 26 位](before051/form.png) | [最多 11 位并显示手机号提示](sessions057/form.png)，未发起保存，页面异常 0 |
| 其余地址字段有效，仅手机号 26 位，直接提交新增接口 | [HTTP 500，业务码 5000](before051/result.json) | [HTTP 400，业务码 4000](sessions057/result.json)，均未写入 |
| 配送方式传小数 | [进入业务校验，4001](after054/result.json) | 反序列化阶段返回 4000 |
| 员工退出其他设备、退出本机后分别用旧刷新凭证续签 | [200、200](logoutBaseline/result.json) | [401、401](sessions057/result.json)，保留设备仍可用，正常轮换后旧刷新凭证作废 |
| 审核库演示买家 | 写入前该账号地址 0 条 | [总数 1、默认 1、演示标记 1、坐标和门店相符 1](health-final.txt) |

旧版页面复现时没有选齐地区，页面自身未提交。500 对照来自补齐其他字段后直接请求同一接口。该结果证明超长输入的异常处理有问题，不能单凭 500 推断发生了 SQL 注入。用户截图中的浏览器扩展脚本异常在干净 Chromium 未复现。

## 覆盖与结果

- 地址新增与编辑共用服务端约束。联系人最多 32 字，手机号按大陆 11 位校验，省市区各 32 字，详情 128 字且需含文字，标签 16 字，经纬度须成对且在范围内。地址簿上限 50 条，按用户加锁，首条自动默认，删除默认时补选。新增和编辑各 12 组错误输入均返回 400，原记录未变。正常导入、[单次保存](sessions057/saved.png)、带撇号姓名、128 字边界、清坐标和切换默认通过。
- 对业务模块下 32 个控制器和 23 个 DTO 做入口盘点，结合公用过滤器以及资料、购物袋、结算、团购、售后、员工、商品、优惠券、店铺等业务约束进行修正。实测另外 8 组买家请求和 7 组商家请求被拒绝。普通 JSON 不再统一改写密码和标点，限制 512 KiB、嵌套深度 32、单个数组或对象 500 项，禁止重复键，限制查询分页。513 KiB 返回 413，未登录地址列表 401，未列入允许名单的来源 403。页面响应策略和地址禁止缓存响应头通过检查。
- 商家端 Chromium 1366 × 860 检查 [登录账号](sessions057/account.png)、[新建优惠券](sessions057/coupon.png) 和 [编辑商品](sessions057/editor.png)，长度上限分别为 32、64、128。前端 DOMPurify 与后端 Jsoup 对商品富文本做白名单处理，正常加粗保留。PNG 上传成功，文件类型与扩展名不匹配被拒绝。SQL 路径重点核对参数绑定，地址写入使用 MyBatis 映射，地址簿锁和补选排序为固定片段，新增会话查询使用参数绑定。方法参考 [OWASP 输入校验](https://cheatsheetseries.owasp.org/cheatsheets/Input_Validation_Cheat_Sheet.html)、[参数化查询](https://cheatsheetseries.owasp.org/cheatsheets/SQL_Injection_Prevention_Cheat_Sheet.html) 和 [DOMPurify](https://github.com/cure53/DOMPurify)。
- 代理转发只接受显式配置的可信来源，Nginx 限制大小与超时并重设转发头，热点限流增加地址等路径。员工访问、续签与消息推送共用设备会话。停用后访问和刷新均返回 401，打包员受限操作被拒绝。WebSocket 撤销后在下一次推送前复核并关闭连接，由处理器单测验证。刷新凭证由 Redis 原子消费。
- 后端 12 个测试类共 130 项通过，无跳过。用户端 49 项、商家端 41 项通过。后端打包、H5、微信小程序及商家端构建成功。隔离接口 35 项、含浏览器回归 40 项检查通过，两轮有重叠。验证了 [结算](flow57/checkout.png)、优惠 20 − 3 = 17、[模拟支付](flow57/payment.png)、库存降至 8、[退款](flow57/refunded.png)、重复审批、部分退款 6.66、取消及超时后 SQL 与 Redis 库存和优惠券恢复。
- 本机根目录 Docker Compose 运行 6 个健康服务，用户首页、商家登录页、健康接口、商品分页均返回 200。为登录页预置的尾号 0001 演示买家添加一条标明演示的收货地址，采用文三路总店地址与坐标。仅向本地现有库补录一次，未把演示数据写入生产种子。新表由 [增量脚本](../../../database/migrations/V20261230__staff_session.sql) 创建。商家端旧会话需重新登录。更新前的三个应用镜像保留 `before-input05` 标签。

## 复验入口

在仓库根目录使用已构建的三份 `:buyer-test` 镜像，镜像 ID 见部署抽查。Python 3.12 环境需有 Playwright 和 Chromium。每次使用新目录，避免覆盖历史记录。复验程序复用 [隔离交易脚本](../../../scripts/docker-e2e.py) 的建库、测试登录和退出清理逻辑，断言见 [check.py](check.py)。

```powershell
$run = 'sessions-' + (Get-Date -Format 'yyyyMMdd-HHmmss')
py -3.12 -X utf8 docs/evidence/input-05/run-isolated.py $run
Push-Location xianguoji-server
mvn.cmd -B '-Dtest=AuthServiceImplTest,StaffSocketTest,UserServiceImplTest,StaffServiceTest,CartServiceImplTest,RequestLimitsTest,ChatControllerTest,JwtUtilTest,GroupBuyServiceTest,DeliveryWindowsTest,StockRedisHelperTest,PromoServiceImplTest' test
Pop-Location
```

## 范围限制

未运行全部 Maven 测试、真机微信、真实支付和短信、外部网络压测、并发刷新压力测试或独立渗透测试。没有逐字段覆盖每个控制器。生产需按实际域名和代理链配置 `CORS_ALLOWED_ORIGINS` 及 `TRUSTED_PROXY_REGEX`，默认不信任转发地址，同一代理后的访问可能共用限流计数。未验证公网 TLS、边缘防护或多节点限流。实测范围不能证明不存在其他风险。
