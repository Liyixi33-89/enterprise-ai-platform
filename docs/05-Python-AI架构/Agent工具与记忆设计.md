# Agent Runtime / Tool / Memory：Python执行

Agent动态决策，Workflow确定性流程，Tool执行具体能力，RAG检索证据，Memory管理上下文；五者不合并成一个万能Agent模块。

## 1. Agent发布与输入

Java保存Basic/RAG/Tool Agent版本：modelVersion、PromptVersion、ToolVersion/KB绑定、memory策略、maxIterations/toolCalls/tokens/concurrency/deadline。运行manifest冻结该版本与hash，不运行中更换新发布配置。

动态planning/multi-Agent是后续阶段，不在首版悄悄开放无限循环/自动外发。Python经Javadelegation获取当前资源能力，tool列表是授权交集，模型只能请求已授权工具。

## 2. LangGraph执行图

```text
authorize/budget → context(RAG+Memory) → infer(ModelGateway)
  ├─ final → verify citations / persist output → finish
  └─ toolCall → schema/auth/risk gate
       ├─ needs approval → interrupt(WAITING)
       └─ allowed → intent/logicalCallId → execute → persist result → infer
```

StateGraph持有iteration/pendingCall/已提交消息/预算/下一动作/版本hash，Postgrescheckpointer持久化。平台runId不等于用户可任意给的threadId；thread/run/tenant/version映射服务端建立。

Run状态CREATED/RUNNING/WAITING/SUCCESS/FAILED/CANCELED/TIMEOUT；Tool另CREATED/RUNNING/SUCCESS/FAILED/UNKNOWN/CANCELED。checkpoint提交与step/event/outbox在一致事务边界或可靠协调协议内，框架缓存不是唯一真源。

## 3. 工具输入与副作用

ModelGateway解析原生tool call，增量arguments累积为完整JSON，经ToolVersion inputSchema再执行；不把任意模型文本“看起来像JSON”当命令。

权限=当前用户/租户有效授权 ∩ AgentVersion绑定 ∩ Tool策略/资源/网络范围。READ/WRITE/APPROVAL_REQUIRED是效果标签，不是授权。Java负责注册/审核/版本/审批，Python执行Schema/策略/上游结果校验。

WRITE需稳定logicalCallId+业务幂等key、argsHash、外部结果查询；没有契约不得自动执行。先登记intent再发请求，超时不知是否成功→UNKNOWN→WAITING，不能把异常改FAILED后重放。

APPROVAL_REQUIRED 由 Java 保存七态权威状态机（`PENDING/APPROVED/REJECTED/EXPIRED/REVOKED/CONSUMED/CANCELLED`），一次性消费走 `platform_db` 原子 CAS，绑定 tenant/user/run/toolVersion/action/`manifestHash`/`payloadHash`/expiry 并校验审批人权限。详见 [ADR-207](../02-系统架构/ADR/ADR-207-Approval审批状态机与一次性消费设计.md)。

LangGraph resume 只可携带已验证的消费回执；非空 token、「模型同意」、Checkpoint 中的 `approval_status` 都不构成审批证据。消费后宕机复用原 logicalCall 结果，不重新扣款/外发；消费成功但外部结果未知时进入核验，不再次消费也不盲目重发。

READ 工具的调用同样需要有效 delegation 与实时授权，工具目录不等于授权清单。

HTTP/MCP/只读SQL适配器都受出口白名单、TLS、DNS/重定向/响应大小、超时、参数白名单约束；禁止任意SQL/Shell/代码沙箱。MCP发现工具需Java审核版本，不动态扩大本地权限。

## 4. 预算、恢复与取消

初值iteration≤8、toolCalls≤10、总duration≤120s、tokens≤20000，可由tenant更严配额限制；实际attempt计费不等于iteration。重试/WAITING/排队共享原deadline，不续租就重置时间。

每轮/工具前/输出前复查授权与deadline；异步IO可取消，同步危险代码需独立执行隔离，不靠AbortSignal或模型自觉停止。Worker租约/fencing拒绝旧提交，外部写仍需幂等。

纯推理未输出且无副作用可有界重试；成功Tool复用结果；UNKNOWN先核验。Java只发cancelRequested，Python确认终态；已发写操作可能UNKNOWN，不用CANCELED抹去副作用审计。

## 5. Memory与会话

Java拥有conversation/user/ACL/保留/删除；Python存message/context/summary/vector memory。SYSTEM/USER/ASSISTANT/TOOL真实类型与toolCallId配对，最近N条裁剪不能拆散call/result。

P0当前上下文/窗口；P1摘要+显式长期记忆，P2自动语义记忆。所有记忆按tenant+user/会话授权隔离，不用跨用户公共向量pool混上下文。删除命令即时拒读再物理清理并ACK，撤权后恢复不能取旧记忆。

## 6. 调试与验收

三栏Playground显示配置版本、模型/检索/Tool阶段、参数hash与脱敏结果、Token/估算费用/Trace，不要求隐藏思维链。状态、UNKNOWN与取消意图明确。

验收两授权Tool真实闭环、原生toolCall分片/Schema负例、审批篡改/过期/重放/参数修改拒绝、循环/预算/宕机恢复、撤权/SSE停止、私有会话隔离。当前手写for-loop/内存store只是原型，不是LangGraph或持久执行已交付。
