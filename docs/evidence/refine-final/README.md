# 商品数量、预算和规格追问验证

本次改进延续[回答反馈与连续追问](../recovery-final/README.md)，参照 [Dialogflow CX 的会话参数](https://docs.cloud.google.com/dialogflow/cx/docs/concept/parameter)在后续对话中复用已有条件，顾客可以只修改其中一项。实现使用鲜果记本地规则、会话表和实时商品查询，未接入外部模型或上传顾客消息。

## 浏览器对照

Chromium 买家视口 393 × 852，商家 1440 × 900。旧版服务端 fb238ae8c9cc。买家从订单详情进入「咨询此订单」，问「什么时候送到」，查看订单再返回，点推荐水果。隔离库商品每份 10 元，按表中顺序输入。

| 输入 | 修改前 | 修改后 |
| --- | --- | --- |
| 30元以内推荐两盒水果 | [两份 20 元](../refine-before/before-0.png) | [两份 20 元](refine-0.png) |
| 第一款改成三盒 | [仍报两份 20 元](../refine-before/before-1.png) | [三份 30 元](refine-1.png) |
| 预算改到25元 | [要求重新说明预算和份数](../refine-before/before-2.png) | [保留三份，说明超出 5 元，不推荐超预算规格](refine-2.png) |
| 那两盒呢 | [无法理解，提示转人工](../refine-before/before-3.png) | [沿用 25 元预算，重新返回两份 20 元](refine-3.png) |

[旧版对话记录](../refine-before/checks.txt) · [新版对话与验证记录](checks.txt)

## 检查范围

- 推荐上下文存入现有 recommendations 字段，兼容读取旧版规格列表。顾客在同一次选购中修改条件时保留原有品类、偏好及当前选择，换话题或十分钟后重新确认。旧格式没有品类和偏好信息。十分钟是本项目选择的有效期。
- 价格、库存、分类和商品上下架状态每次重查。预算不足时，小计与差额来自本次查询。预算不含运费与优惠。价格从 12 元调整到 14 元时，两份小计为 28 元。涨到 16 元后超出 30 元预算，不给购买卡片。另测指定第二款、切回第一款、库存不足、中文分类、初次无结果后放宽预算、无效数量及会话过期。
- [调整换行前](../refine-before/amount-wrap.png)手机气泡将 ¥5.00 拆开显示。调整后用浏览器测量金额文字的矩形，断言只占一行。回车后等待输入组件同步，验证旧文字清空，并在发送请求进行中输入新草稿，验证草稿保留。
- Maven 门禁 213 项、买家端 Vitest 46 项通过，后端打包和 H5 构建完成，商家端继续使用原镜像。隔离 Docker 输出 64 条 PASS，包含反馈、拒绝、队列、断网重连、17 元模拟支付退款、重复审批、券和库存校验。页面跳转有资源请求取消。未做性能、真实支付、真实短信、小程序真机或生产验证。
- [固定样本](model.json)与[原留出样本](holdout-model.json)用于回归，结果分别为 26/26、18/18。规则与语义分类共同参与，样本已用于开发，不代表线上准确率。仅支持已实现的常用表达，复杂组合条件仍需澄清。
- [本机服务与请求记录](deployment.json)包含审核环境的镜像、HTTP 状态、健康检查和灰度配置。

## 复跑

在仓库根目录使用已构建的 server、user、merchant 的 refine 标签、xianguoji-intent:local、Python Playwright 和 Chromium 运行[隔离测试](../../../scripts/docker-e2e.py)。[浏览器步骤及业务断言](../../../scripts/chat_e2e.py)可重放前述操作。[意图与灰度验证](../../../scripts/intent_e2e.py)使用临时环境。

```powershell
$env:TEST_IMAGE='xianguoji-server:refine'
$env:TEST_CHAT='1'
$env:TEST_BROWSER='1'
$env:TEST_INTENT='model'
$env:EVIDENCE_RUN='refine-'+(Get-Date -Format yyyyMMdd-HHmmss)
py -3.12 -X utf8 -B scripts/docker-e2e.py
```
