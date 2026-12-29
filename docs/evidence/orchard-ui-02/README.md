# 鲜果记移动端 · 首屏领券与个人中心

本轮基于 54bd332 加已有未提交的用户端改动。根目录 Docker Compose 用户端镜像从 c17521966f68 更新到 55f574089920，保留 xianguoji-user:before-ui-02。仅重建 user 服务，未迁移审核库。交易使用独立的临时 Compose 实例、测试库、模拟短信和模拟支付。原始运行日志仅保存在本机。

## 设计与实测

参考 [Apple 布局指南](https://developer.apple.com/design/human-interface-guidelines/layout) 的对齐和视觉层次，以及 [Google 触控目标建议](https://developer.android.com/guide/topics/ui/accessibility/apps) 的扩大可点击区域做法。首页沿用原有果园素材，缩短主图，保留门店、搜索、消息、四个快捷入口、商品和拼团。白底卡片统一左右留白，深绿表示导航与购买，橙色突出领券和券包。商品卡固定图片比例、单行名称和价格栏，完整名称可在详情中查看。个人中心合并会员卡与资产区，保留订单、服务和退出入口。

Chromium 在本机访问 [首页](http://127.0.0.1:5173/#/pages/index/index) 和 [我的](http://127.0.0.1:5173/#/pages/profile/profile)。下表为同一视口、访客状态、滚动前的 DOM 边界，四舍五入到 CSS 像素。优惠券位置为顶部纵坐标。卡宽依次为会员卡、订单卡。

| 视口 | 首张券改前 → 改后 | 卡宽改前 → 改后 | 领券横滑位移 | 首页纵向滚到底 |
|---|---|---|---|---|
| 320 × 640 | 1475 → 332 | 265 / 293 → 294 / 294 | 453 | 927 |
| 360 × 800 | 1659 → 374 | 299 / 329 → 331 / 331 | 509 | 962 |
| 393 × 852 | 1811 → 408 | 326 / 359 → 362 / 362 | 556 | 1072 |
| 430 × 932 | 1982 → 446 | 357 / 393 → 396 / 396 | 608 | 1172 |

- [首页改前](baseline/index-393.png) · [原页面底部](baseline/index-bottom.png) · [首屏领券](final-layout/index-393.png) · [新版底部](final-layout/index-bottom.png)。393 宽时 11 张商品卡均为 175 × 205，两张首屏券各 176 × 76。滑动可查看其余券。
- [个人中心改前](baseline/profile-393.png) · [新版访客](final-layout/profile-393.png) · [隔离账号登录后](flow12/profile-member.png)。登录截图遮盖测试昵称，五块面板等宽。访客四个主区的左边界、宽度分别一致。
- [分类初检](review-category/category-393.png) · [分类调整后](final-category/category-393.png)。此处初检发生在共用商品卡样式调整后，展示分类页面自身的二次调整。320、393 宽下均返回三件商品，实测卡片等高、页面无横向溢出。
- [全部优惠券](final-coupons/available-393.png) · [已领取](flow12/coupon-owned.png)。审核环境可见 5 张券，隔离环境预置 1 张 8.5 折测试券。访客点击券面查看领券中心，点击领取进入登录页。点击会员卡的我的优惠券直达已领取。
- [改前数据](baseline/sizes.json) · [最终数据](final-layout/sizes.json) · [横向滚动](final-coupons/coupon.json) · [访客操作记录](entry/actions.json)。关闭 Chromium 浮动滚动条选项后检查可滚动容器，改后 scrollbar-width 与 WebKit 滚动条 display 均为 none。实际使用滚轮滚动，四种视口的首页与个人中心没有 pageerror。无溢出的页面不要求产生位移。

## 回归与范围

[测试摘要](checks.txt)记录用户端 Vitest 6 个文件 49 项全部通过，H5 和微信小程序编译完成，隔离脚本输出 40 个 PASS 检查点并正常退出。[服务检查](compose.txt)记录 6 个服务均 healthy，首页、券列表和两张果园素材 HTTP 200。构建有 Sass 旧 API 提示，静态素材在运行时加载。

浏览器实际点击首页领取、底栏我的、我的优惠券和去使用，核对券数为 1。隔离脚本再用这张券核对 20 元减 3 元、支付 17 元，订单状态 0 → 1 → 2 → 8，退款 17 元，SQL 与 Redis 库存 10 → 8 → 10，优惠券核销后恢复可用，重复退款审核未重复补偿。另有独立的浏览器结算场景。详见[隔离脚本](../../../scripts/docker-e2e.py)。

覆盖范围是 H5 Chromium 和小程序编译，未做真机、微信运行时、全端无障碍审计或生产支付验证。其他页面主要复用底栏、商品卡或隐藏滚动条，不代表所有页面已重新设计。本轮未改服务端或重跑全量 Maven，[上轮报告](../orchard-live-01/README.md)的既有失败未在此轮处理。

## 复验

在根目录 PowerShell 使用本机已启动的审核容器与已构建的 buyer-test 镜像。每次使用新的输出目录。脚本依赖本机 Python 3.12 与 Playwright Chromium。

```powershell
$run = Get-Date -Format yyyyMMdd-HHmmss
$dir = 'docs/evidence/orchard-ui-02'
py -3.12 -X utf8 "$dir/check-layout.py" "layout-$run"
py -3.12 -X utf8 "$dir/check-coupons.py" "coupons-$run"
py -3.12 -X utf8 "$dir/check-category.py" "category-$run"
py -3.12 -X utf8 "$dir/check-entry.py" "entry-$run"
$env:TEST_IMAGE = 'xianguoji-server:buyer-test'
$env:TEST_BROWSER = '1'
$env:TEST_EVIDENCE = '1'
$env:EVIDENCE_RUN = "orchard-ui-02/flow-$run"
py -3.12 -X utf8 scripts/docker-e2e.py
```

布局和访客脚本按本轮已有多张在售优惠券及商品的目录验证。展示数据、活动有效期发生改变时，需先核对当前数据条件。构建命令在 user-front 执行 npm.cmd test、npm.cmd run build:h5、npm.cmd run build:mp-weixin。Docker 使用同源 API 配置和 dist/docker 目录。
