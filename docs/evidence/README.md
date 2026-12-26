# 鲜果记本机验证报告

基线为 `677bea06e6814ba7f65ca9fdd4a799c6fe6cb60d`。本次结果对应当前工作区，测量日期按机器时钟记录。运行镜像、版本、健康检查及实际 HTTP 请求见 [部署记录](review/deployment.txt)。审核库只做读取核对，交易、异常注入、导出和性能测试均在临时 Docker 项目中完成。测试数据是独立构造的样本，不代表真实商家收入。

**结论**　客户列表每页 100 人时，P50 和 P95 均超过 100 倍。其余九项未达到 100 倍。测试覆盖本地单并发读取、模拟交易、报表文件和部分页面，不能据此承诺全站加速、线上容量或商业上线就绪。

## 接口性能

本机 Docker Desktop，MySQL 9.1、Redis 7、2,000 个用户、40,000 笔订单。两组同日、相同生成规则。每个接口串行预热 3 次后取 20 次，通过回环 HTTP 接口计时，包含响应解析。每组计时 200 次，失败 0 次。P50 为中位数，P95 为排序第 19 个样本。倍数用基线耗时除以当前耗时。未测并发吞吐和公网延迟。商品排行、评价、库存和拼团接口另做了正确性验证，未包含在这十项计时中。

| 接口 | P50 毫秒 | P50 倍数 | P95 毫秒 | P95 倍数 | 结果 |
|---|---:|---:|---:|---:|---|
| trend365 | 2154.558 → 31.778 | 67.80× | 2371.799 → 39.927 | 59.40× | 一致 |
| trend7 | 49.773 → 18.889 | 2.64× | 59.377 → 32.104 | 1.85× | 一致 |
| customers100 | 5403.444 → 39.245 | 137.68× | 5882.436 → 46.525 | 126.44× | 一致 |
| customers20 | 1025.288 → 37.268 | 27.51× | 1127.806 → 42.943 | 26.26× | 一致 |
| dashboard | 42.736 → 27.846 | 1.53× | 53.788 → 35.873 | 1.50× | 一致 |
| status | 52.764 → 47.516 | 1.11× | 88.892 → 70.141 | 1.27× | 一致 |
| kpi | 53.175 → 28.916 | 1.84× | 65.288 → 38.613 | 1.69× | 新口径复算 |
| revenue | 181.432 → 73.632 | 2.46× | 202.037 → 108.080 | 1.87× | 一致 |
| segments | 184.863 → 55.445 | 3.33× | 229.055 → 72.710 | 3.15× | 新口径复算 |
| heatmap | 117.623 → 23.922 | 4.92× | 129.486 → 48.671 | 2.66× | 新口径复算 |

[基线样本](before.json) · [最终样本](acceptance/backend.json) · [上轮复测](verified/backend.json) · [压测脚本](../../scripts/perf/merchant.py)

客户列表改成先分页、再聚合该页用户的订单，趋势图按日期分组并补齐无订单日期。七个口径不变的响应与基线逐项一致。另三项由 Python 根据 40,000 笔样本独立复算。近七天含今天共七个自然日，热力图取近三十个自然日，客户按有实付订单的买家去重，近三十天未购买的买家单列。样本中的 480 个活跃买家和 1,040 个未活跃买家合计 1,520 人。人均累计实付为 487.37 元。更早的 trial、after、deployed、final 和 verified 文件为阶段记录。

## 页面与传输量

Chromium 新浏览器上下文。首页入口为商家 /login 和 H5 商品详情 id=20。统计同源 /assets/ 下的 JS 和 CSS 的 transferSize，含浏览器估计的协议开销。首次加载后跳转空页再回访。两次测量的回访 JS/CSS 都为 0 字节，不能将其归因于本轮优化。

| 页面 | 视口 | 首次 JS/CSS 字节 | 减少 | 对照 |
|---|---|---:|---:|---|
| 商家登录 | 1440×900 | 1,478,901 → 81,609 | 94.48% | [前](merchant-before.png) · [后](review/merchant-review.png) |
| H5 商品详情 | 393×852 | 431,041 → 149,927 | 65.22% | [前](user-before.png) · [后](review/user-review.png) |

[原始基线](assets-before.json) · [本轮网络记录](review/assets-review.json) · [采集脚本](../../scripts/perf/assets.py)

商家按路由加载所需组件，两个站点启用静态资源压缩和哈希文件缓存。商家字体改为本地提供，本轮商家登录额外传输字体 238,976 字节。基线未单独记录字体。图片、字体、API、渲染时间均未计入上表。新增图标后可用 [字体裁剪脚本](../../scripts/subset-icons.py) 重新生成本地字体，依赖 Python fonttools 和 Brotli。第三方授权见 merchant-front/public/licenses。

## 实际交易与统计

[交易与浏览器测试脚本](../../scripts/docker-e2e.py) · [测试输出摘录](review/tests.txt) · [Excel 故障和复验](review/export-fix.txt)

- 在隔离环境登录、领券、加购、试算和提交订单。2 件 × 10 元，优惠 3 元，模拟实付 17 元。未支付、已支付和已退款三个节点的商品销量分别为 0、2、0，商品、品类和用券订单实收分别为 0、17、0 元。退款审批重复调用后只有一条退款记录，数据库和 Redis 库存都回到 10，优惠券恢复可用。状态日志为 0 → 1 → 2 → 7 → 8。
- 商家工作台和商品详情不再叠加下单时的 Redis 增量。商品按已支付且未退款订单明细计算。整单实收包含配送费，商品和品类扣除配送费，按明细小计比例分摊优惠，累计取整再作差。隔离样本实付 21 元，运费 1 元，三行分别为 6.67、6.66、6.67 元。分摊是会计口径，并非支付渠道记录的逐商品结算价。类目使用当前商品关联。缺少订单明细的旧单无法分摊，历史成本无法还原，未展示推算利润。
- 拼团样本把旧计数器故意填为 999，实际按记录返回 2 人次、1 个成团，已成团实付 21 元。配送完成率按近七天下单、已支付未退款的配送单计算，无分母显示横线。该指标不表示准时率。
- 公开评价 5 分和 2 分，隐藏一条 1 分，实测均分 3.5。仅已完成且已付款的本人订单可评价，重复及不匹配的订单项分别返回业务码 4001、4040。匿名作者、差评、带图、待回复筛选已核对。图片上传改用共用接口，未人工验证真机选图。
- 修复 XLSX 导出 HTTP 500。读取下载文件并验证 ZIP 完整性、工作表、订单号和优惠金额表头。CSV 核对库存销量及优惠金额。界面列出已实现的五类报表和 CSV/XLSX，移除无后端实现的图表、详细模式、PDF 占位及虚构保留期。历史下载按导出条件重新生成。
- 本地 Compose 明确开启模拟通道，默认关闭演示开关时，测试确认模拟短信、登录、重置密码被拒绝。模拟退款只接受模拟支付订单。未接入真实短信、支付、退款或资金对账。告警发往隔离接收器，验证 503 后重试成功、业务错误三次后隔离、待处理数归零。

### 浏览器证据

买家为 Chromium 390×844，商家为 1280×720，部分为整页或局部截图。自动化用隔离账号会话，访客打开商品并刷新，核对支付结果，买家申请售后，商家切换营销页、客服、经营分析周期、工作台 30 日趋势、商品列表、报表和配送设置，审批退款，再次从附带 status=success 的链接进入支付结果页，仍显示已退款。自动切换页面时记录了 18 个 ERR_ABORTED，包含尚未结束的字体、地图及后台请求。未看到未捕获的页面异常。已验证本地图标渲染，不据此推断外部地图可用。

[商品详情](browser/detail.png) · [模拟支付](browser/payment.png) · [退款后](browser/refunded.png) · [营销](browser/campaign.png) · [经营分析](browser/analysis.png) · [工作台](browser/dashboard.png) · [商品管理](browser/goods.png) · [配送设置](browser/shipping.png) · [报表](browser/reports.png)

## 代码和回归边界

[生产源码行数](review/lines.json) 统计 Java、Vue、TS、CSS、SCSS，含新增文件，不含测试、文档、资源及构建配置。删除 1,026 行，新增 744 行，净减 282 行。主要来自取消重复的 Redis 销量归档及监听器、合并三份评价请求、共用上传逻辑和 SQL 汇总。新增测试和留证工具独立计算。删除行数不代表性能提升。

后端编译 62 个测试源文件，按 [CI 选定的测试集](../../.github/workflows/quality-gate.yml) 运行 158 项，失败、错误、跳过均为 0。商家 37 项、用户端 46 项通过，商家类型检查和两端生产构建通过。未运行全部历史 Spring 集成测试、微信小程序真机测试、真实支付短信、长时间高并发或全站逐页审核。历史库中的录入值和演示数据未清洗，也未证明所有页面都不存在其他硬编码。性能结论只限于表内样本。

## 复跑

项目根目录使用 PowerShell，先启动 Docker Desktop 并准备本地 .env、两端锁定依赖、Maven、Python 3.12、Playwright Chromium 和脚本声明的 Docker 镜像。无代码变更时启动不需要 -Rebuild。基线响应含日期，跨日运行需用同一天的旧镜像重新采样。基线镜像需由基线版本构建，禁止给新版镜像打旧版标签。

```powershell
pwsh -NoProfile -File scripts/start-docker.ps1 -Rebuild
$tests = ((Get-Content .github/workflows/quality-gate.yml | Select-String 'mvn -B -Dtest=').Line -split '-Dtest=')[1].Split(' ')[0]
mvn.cmd -f xianguoji-server/pom.xml -B "-Dtest=$tests" test
npm.cmd --prefix merchant-front run test
npm.cmd --prefix user-front run test
$run = Get-Date -Format 'yyyyMMdd-HHmmss'
$env:EVIDENCE_RUN = $run
$env:TEST_BROWSER = '0'
py -3.12 -B -X utf8 scripts/docker-e2e.py
$env:TEST_BROWSER = '1'
$env:TEST_EVIDENCE = '1'
py -3.12 -B -X utf8 scripts/docker-e2e.py
py -3.12 -B -X utf8 scripts/perf/assets.py $run
$env:TEST_IMAGE = 'xianguoji-server:before-677bea0'
py -3.12 -B -X utf8 scripts/perf/merchant.py "docs/evidence/$run/before.json" --legacy-677bea0
$env:TEST_IMAGE = 'xianguoji-server:local'
py -3.12 -B -X utf8 scripts/perf/merchant.py "docs/evidence/$run/backend.json" --reference "docs/evidence/$run/before.json"
git diff --check
```
