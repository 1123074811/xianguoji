# 智能客服连续追问与反馈验收

## 对照场景

旧版服务端镜像 8dfe4708b87c。买家从订单详情点「咨询此订单」，输入「什么时候送到」，查看订单后返回，点「推荐水果」。旧版[商品答复](../recovery-before/buyer-product.png)下没有反馈入口。测试买家随后连续发四条消息，收到四次相同的转人工提示。[旧版实测记录](../recovery-before/checks.txt) · [旧版截图](../recovery-before/before-3.png)

| 输入 | 本轮实际行为 |
| --- | --- |
| 能帮我看看吗 | 给出退款、自提点和按预算选购三种问法 |
| 还是那个问题 | 询问是否需要人工，保留原对话，未排队 |
| 我想买点零食 | 隔离库此时只有无关商品，说明没有匹配项 |
| 谢谢，解决了 | 简短回应，未再次邀请人工，仍可继续提问 |

[连续追问截图](after-1.png) · [零食与致谢截图](after-3.png) · [逐项实测结果](checks.txt)

## 如何应用调研结果

- [Google Dialogflow 的对话修复建议](https://docs.cloud.google.com/dialogflow/es/docs/agents-design)强调给出可执行的下一步。首次没听懂时提供具体问法。连续未识别使用同一会话最近十分钟的相邻消息判断，正常答复、拒绝或过期都会重置。十分钟是本项目的选择。
- [Intercom Fin 的对话反馈](https://www.intercom.com/help/en/articles/11433030-conversational-fin-experience)区分认可、否定和继续求助。[转接指引](https://www.intercom.com/help/en/articles/12396892-manage-fin-ai-agent-s-escalation-guidance-and-rules)建议关注重复提问。本项目给最新的单笔订单、推荐商品、优惠券和知识库卡片增加「有帮助」「没解决」。点「没解决」看到申请邀请，顾客确认后才进入队列。不会把致谢统计为解决率。
- 反馈作为普通对话消息保存，新增 replyToId 供服务端核对最新答复。重试使用原消息编号去重，过时的反馈和人工申请返回冲突。历史消息无法继续点选。[反馈入口](buyer-product.png) · [反馈后的人工邀请](feedback-followup.png)
- 对零食、小吃、坚果和果干增加商品名与一、二级分类关键词检索。仅返回符合在售、库存、预算和分类可见性检查的规格。无结果时明确说明。没有训练新模型。

## 验证结果与限制

- 后端 Maven 门禁 211 项通过，H5 Vitest 46 项通过，两端构建完成。商家端沿用原镜像，在本轮浏览器流程复测。隔离 Docker 测试完成 61 条 PASS，含订单、库存、优惠券、17 元模拟支付和退款、重复审批，以及人工认领和断网重连。测试期间跳转页面有浏览器取消的请求，未计入断言。
- 首次隔离测试写入中文分类失败。只读测试 SELECT @@character_set_client, HEX(CONVERT('休闲零食' USING utf8mb4))，默认 latin1 得到 C3A4C2BCE28098C3A9E28094C2B2C3A9E280BAC2B6C3A9C2A3C5B8，指定 utf8mb4 后得到 E4BC91E997B2E99BB6E9A39F。已在脚本中固定测试连接字符集并核验中文分类原样读回。临时添加的燕麦饼干每盒 12 元，2 盒共 24 元。预算 23 元、父分类隐藏和库存为 0 时均未推荐。
- 规则和模型联合流程的[固定样本](model.json)为 26/26，[原留出样本](holdout-model.json)由[上轮](../handoff-final/holdout-model.json)的 17/18 变为 18/18。这轮已知出错样例被用于开发，只能作为回归测试。判定脚本新增识别无匹配库存的商品回复，另有独立的库存断言。无法据此推断真实解决率、独立模型准确率或线上性能。
- 审核环境使用根目录 Compose，保留 RULES 第 3 版。镜像、健康状态和实际请求见[部署记录](deployment.json)。真实短信、支付、生产流量和小程序真机均未测试。未增加独立反馈报表。

## 重放

Chromium 买家 393 × 852，商家 1440 × 900。新版先点「没解决」再拒绝人工，点「查订单」和「有帮助」，再依次发送上表四条消息。所有交易与写入测试使用隔离数据。可用[客服脚本](../../../scripts/chat_e2e.py)与[意图测试](../../../scripts/intent_e2e.py)核对操作步骤和断言，[事件记录](events.json)记录模式切换。使用本轮本地构建的 server、user、merchant 的 recovery 标签及 xianguoji-intent:local，准备好 Python Playwright 和 Chromium 后，在根目录运行[隔离入口](../../../scripts/docker-e2e.py)。

```powershell
$env:TEST_IMAGE='xianguoji-server:recovery'
$env:TEST_CHAT='1'
$env:TEST_BROWSER='1'
$env:TEST_INTENT='model'
$env:EVIDENCE_RUN='recovery-'+(Get-Date -Format yyyyMMdd-HHmmss)
py -3.12 -X utf8 -B scripts/docker-e2e.py
```
