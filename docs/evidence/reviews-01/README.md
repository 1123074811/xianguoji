# 商品详情用户评价复验

入口为根目录 Docker Compose 的[丹东99草莓详情](http://127.0.0.1:5173/#/pagesA/goods-detail/index?id=3)，游客进入后将用户评价滚入视口。使用演示商品与种子评价，不登录、不写库。Edge 159.0.4402.78 和 Chromium 145.0.7632.6 触屏模拟，视口高度 852，尺寸为 CSS 像素。未在真实手机或微信小程序真机调试。

原页面仅给缺省文字头像设置大小，图片头像采用默认尺寸，昵称被挤成两行，时间超出卡片。现在头像容器固定 72rpx，首字占位，图片加载完成后等比裁切。昵称截断，日期同排保留，正文、追评和回复换行。每条展示实际评分与可预览的晒单图。详见[评价组件](../../../user-front/src/components/product-reviews.vue)和[详情入口](../../../user-front/src/pagesA/goods-detail/index.vue)。

| 浏览器与宽度 | 原首图 | 新首图 | 首卡右侧溢出 | 数据 |
|---|---:|---:|---:|---|
|msedge-393 | 304.8 × 240.0 | 37.7 × 37.7 | 58 → 0 | [之前](before-msedge-393/result.json) · [之后](final-msedge-393/result.json) |
|chromium-320 | 307.4 × 240.0 | 30.7 × 30.7 | 106 → 0 | [之前](before-chromium-320/result.json) · [之后](final-chromium-320/result.json) |
|chromium-430 | 303.5 × 240.0 | 41.3 × 41.3 | 33 → 0 | [之前](before-chromium-430/result.json) · [之后](final-chromium-430/result.json) |

- 同场景对比 [Edge 原图](before-msedge-393/reviews.png) 与 [Edge 新版](final-msedge-393/reviews.png)，另见 [320 窄屏](final-chromium-320/reviews.png) 和 [430 宽屏](final-chromium-430/reviews.png)。
- 三组均从首屏 3 条[展开至 4 条](final-msedge-393/expanded.png)，收回 3 条，点开[晒单图大图](final-msedge-393/preview.png)。展开后所有卡片右侧溢出为 0。三组干净浏览器未记录页面异常、控制台 error、HTTP 4xx/5xx 或新增 iframe。after 与 probe 为中间调试记录，final 为最终验收。
- [本地响应模拟](fallback.py)仅替换测试页的响应。首个请求模拟业务错误，点击[重试](fallback01/retry.png)后显示列表。模拟损坏头像、超长昵称、连续英文、长回复、带身份字段的匿名记录，通过[显示检查](fallback01/fallback.png)。
- [构建与测试](tests.txt)涵盖用户端 npm.cmd test 的 52 项用例、npm.cmd run build:h5 和 npm.cmd run build:mp-weixin。原有 Sass 弃用提示仍在。[Docker 健康及 HTTP 请求](health.txt)记录了前后镜像。只重建并替换 user，未改接口或执行交易。

## Edge 报错来源

[本机已安装扩展的脚本比对](extension.json)只记录匹配的清单条目和位置。大学搜题酱插件 1.18.3 在所有网址注入 main.7ee886d8.js 和 SideBar.d70b0916.js。前者动态创建隐藏 iframe，加载回调在第 1 行 99689–99695 列调用 `v[w](e)`，覆盖本次截图中的 99693 列。旧版本 1.18.2 也与此前截图 99637 列对应。站点打包文件没有这两个脚本，干净 Edge 新旧版本都未触发同类错误。TypeError 对应扩展回调，两个 frame-ancestors 拦截也与其 iframe 行为吻合，原浏览器配置未做开关对照。未更改用户扩展配置，保留页面防嵌入策略。

在 Edge 打开 `edge://extensions/`，找到大学搜题酱插件，在详细信息里将站点访问改成单击时或仅允许指定站点，排除本地审核站点，重新加载原页面。也可用未授权此扩展的 InPrivate 窗口复核。浏览器跟踪防护提示未通过放宽安全设置处理。

## 重跑

从仓库根目录运行，需要已安装 Python Playwright、Edge 和 Chromium，商品 3 保留原 4 条种子评价。每轮用不同输出名，脚本拒绝覆盖。原版基线使用 before 参数，复验使用其他名称。脚本见 [check.py](check.py)。

```powershell
py -3.12 -X utf8 docs/evidence/reviews-01/check.py repeat01 msedge 393
py -3.12 -X utf8 docs/evidence/reviews-01/check.py repeat01 chromium 320
py -3.12 -X utf8 docs/evidence/reviews-01/check.py repeat01 chromium 430
py -3.12 -X utf8 docs/evidence/reviews-01/fallback.py fallback02
```
