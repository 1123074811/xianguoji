# AI 客服人工申请流程验收

在本机根目录 Docker Compose 上更新服务端、买家 H5 和商家工作台。审核环境沿用店铺已有的第 3 版 RULES 配置。测试交易、账号、消息、断网和模式切换全部使用临时隔离环境。

## 问题与取舍

旧镜像服务端 c930559ceb49。买家打开订单咨询发送「人工客服几点上班」，会话立即进入 QUEUED。店员接单后，买家调用旧的 resume 操作又回到 AI_ACTIVE，打断接待。见[旧状态记录](../handoff-before/checks.txt)、[旧转人工入口](../handoff-before/buyer-product.png)和[旧返回助手入口](../handoff-before/buyer-human.png)。

| 参考做法 | 鲜果记的调整 |
| --- | --- |
| [Intercom Fin](https://www.intercom.com/help/en/articles/12396892-manage-fin-ai-agent-s-escalation-guidance-and-rules) 区分明确请求和需要引导的情况 | 「帮我转人工」直接提交申请。「找店员」发送咨询，助手再询问。问上班时间、投诉、问题未解决和单独发图都保留用户选择。没有排班信息时明确说明。 |
| [Zendesk](https://support.zendesk.com/hc/en-us/articles/8015292388378-Messaging-triggers-conditions-and-actions-reference) 分开处理入队和坐席接单 | 取消买家端模式切换，旧会话变更接口也拒绝买家操作。提交后显示等待，允许留言。店员接单后才显示人工接待，店员结束后下一次咨询可回到助手。 |
| [Microsoft Copilot Studio](https://learn.microsoft.com/en-us/microsoft-copilot-studio/guidance/deflection-alternate-escalation-paths) 交接历史和上下文 | 申请及回执留在当前对话中，店员看到申请原因、关联订单和聊天记录，可接续处理。 |

本项目将「好」等短回复的有效期设为 10 分钟，只接受紧接助手明确邀请的回复。过期、普通兜底和明确拒绝都不入队。用户可以随时用明确文字申请。申请不触发退款。店主主动设置纯人工模式时新咨询仍直接排队。

## 浏览器复验

Playwright Chromium，买家 393 × 852，商家 1440 × 900。截图均来自测试数据。

1. 从订单详情点「咨询此订单」，问「什么时候送到」，查看订单后返回，再点推荐水果。[订单](buyer-order.png) · [智能客服](buyer-product.png)
2. 点「找店员」后选择「暂时不用」，输入「怎么联系人工客服？」。核对只有最新邀请提供操作，确认前保持 AI_ACTIVE。[申请与拒绝](buyer-offer.png)
3. 点「申请人工客服」，无店员在线时显示留言提示。刷新后继续补充自提时间，店员查看申请并接单。[等待接待](buyer-waiting.png) · [商家队列](merchant-queue.png)
4. 买家断网，店员回复，重连后消息仅出现一次。双方发送图片，店员结束服务。再查订单并发图，助手说明无法判断图片并询问意愿。[买家接待](buyer-human.png) · [商家接待](merchant-service.png) · [图片申请](buyer-image-offer.png)
5. 接口复测相同的上班时间问题，确认保持 AI_ACTIVE。检查重复申请、过期版本、两人抢单、转交、买家尝试切回、模型延迟回复和配置回退。详见[检查记录](checks.txt)、[执行事件](events.json)、[客服脚本](../../../scripts/chat_e2e.py)和[模型脚本](../../../scripts/intent_e2e.py)。

## 结果与复跑

- 后端 Maven 门禁 210 项、买家 Vitest 46 项、商家 Vitest 37 项通过。后端打包及两端生产构建成功。[测试与构建摘要](checks.txt)
- 隔离 Docker 流程输出 57 条 PASS，包含客服以外的回归。订单 20 元减券 3 元，模拟支付和退款均为 17 元。检查咨询前后订单、金额、库存、优惠券和退款数，以及重复审批的结果。
- 本地模型在[固定样本](model.json)命中 26/26，在[留出样本](holdout-model.json)命中 17/18。「我想买点零食」被判为 UNKNOWN。样本有限，不能推算线上准确率。未验证生产流量、小程序真机、真实短信及支付，未做性能提升声明。
- 首次部署检查错误要求配置历史为空，自动回滚后按最新生效版本复核。重新部署后 6 个容器健康，两个入口、公开店铺接口和健康检查返回 200，匿名访问两个受保护接口返回 401。详见[镜像、配置和 HTTP 结果](deployment.json)。

在仓库根目录，使用本轮已构建的 xianguoji-server、xianguoji-user、xianguoji-merchant 的 handoff 标签和 xianguoji-intent:local，安装项目测试依赖和 Chromium 后执行[隔离测试](../../../scripts/docker-e2e.py)。每轮使用新目录。

```powershell
$env:TEST_IMAGE='xianguoji-server:handoff'
$env:TEST_CHAT='1'
$env:TEST_BROWSER='1'
$env:TEST_INTENT='model'
$env:EVIDENCE_RUN='handoff-'+(Get-Date -Format yyyyMMdd-HHmmss)
py -3.12 -X utf8 -B scripts/docker-e2e.py
```
