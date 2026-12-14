# Workflow执行与可靠任务设计

Java管理Workflow定义/布局/版本/发布/任务权限，Python负责完整图验证与节点执行。目标是可恢复确定性流程，不是浏览器本地执行器。

## 1. 图协议与分期

definition：schemaVersion/inputSchema/outputSchema/nodes/edges；uiMetadata为受限坐标/viewport同版本保存，不含脚本/运行输出、不参与definitionHash。

首版START/END/LLM/RAG/TOOL/CONDITION，单token DAG；扩展阶段Agent/HTTP/Parallel/Loop/Approval/SubWorkflow分别登记协议与预算。审批为高风险操作开放的安全门，未完成时高风险工具继续禁用。

发布校验：单START、至少一END、ID/边唯一、无环/孤立、每路径到END；普通节点一条出边，condition有序cases/default每分支一边；变量literal/ref类型/JSON Schema/支配关系、能力、同tenant资源。Java管理校验→Python无副作用validate→hash绑定回执→JavaCAS发布，运行再次验证manifest与授权。

## 2. 节点与状态

Instance CREATED/RUNNING/WAITING/SUCCESS/FAILED/CANCELED/TIMEOUT；Node PENDING/RUNNING/SUCCESS/FAILED/SKIPPED/UNKNOWN/CANCELED/TIMEOUT，未选分支SKIPPED不算成功。

每节点保存nodeId/attempt/input/output/branch/step/event/开始结束/error/ToolExecutionId。checkpoint保存nextNode/已完成输出引用/已选branch/剩余预算；恢复不重新求值已提交条件，不使用最新WorkflowVersion。

## 3. 可靠创建与双向事件

```mermaid
sequenceDiagram
  participant UI as React
  participant J as Java Platform
  participant PDB as platform_db
  participant Q as RocketMQ
  participant W as Python Worker
  participant EDB as ai_engine_db
  UI->>J: POST run + Idempotency-Key
  J->>PDB: Task + manifest + Outbox 单事务
  J-->>UI: 202 runId
  J->>Q: ExecuteRun commandId
  Q->>W: 至少一次
  W->>EDB: inbox + execution CAS claim/lease
  W->>W: 授权 / 节点执行
  W->>EDB: checkpoint + step + event + Outbox
  W->>Q: RunStatus/Usage/Result
  Q->>J: 至少一次
  J->>PDB: inbox去重 + 投影/账本
```

命令payload为ID/hash/版本/正文对象引用，不含Key/用户永久token。Worker从本库execution与Javamanifest建立身份，消息自报tenant/role不独立授权。

## 4. 租约与调度

engine_execution用DB UTC lease_until/owner/heartbeat/fencing_token，claim单调递增token，提交WHERE tenant/run/owner/token/有效lease。旧Worker复活拒绝写状态，但不能阻止所有已发HTTP副作用。

Outbox PENDING/SENDING/SENT/DEAD，relay lease到期可抢占；inbox用于重复识别与审计，不因已登记command就禁止宕机后的execution恢复。超期RUNNING主动扫描，不能永久等待新MQ消息。

默认租约30s/心跳10s仅初值，执行deadline不同于lease。临时错误最多3次退避+抖动，剩余deadline约束；Schema/权限/风险拒绝不重试。低资源worker池背压/租户配额，Redis不是唯一任务状态。

## 5. 恢复、重跑、审批

已SUCCESS节点复用结果，未完成纯节点按预算新attempt；Tool使用原logicalCall/业务key，不确定结果UNKNOWN使实例WAITING。

审批节点的权威状态在 Java（ADR-207）：Python 提交审批申请 → 保存 checkpoint → 停止推进，Java 审批人决策后 Python **必须成功消费**才可恢复。`interrupt` 本身不是批准，Checkpoint 里的审批状态也不是证据。

审批相关不可逾越的边界：

- 审批已消费但外部写结果未知 → 进入核验，不再次消费、不盲目重发。
- 审批已消费但 Worker 崩溃 → Approval 不回滚为 `APPROVED`，凭消费记录与执行幂等键判定。
- 审批过期或撤销后，历史 Checkpoint 不能用于绕过检查恢复执行，须重新申请。

恢复原run沿checkpoint，整体重跑产生新run，含写Tool的业务key/再授权须明确，首版禁止盲重跑。Java取消/恢复/裁决都是经过授权的控制意图；Python负责执行事实并回报，乱序投影按eventSeq忽略旧状态。

## 6. SSE /删除 /对账

Python持久eventSeq→Java受权代理→前端去重。断线不取消，Last-Event-ID重放，超保留期410、授权撤销停止输出。重放/live交界用订阅先建立再补拉或DB cursor补拉；Redis通知丢失不丢事件。

文档/会话删除先Java撤访问→Python幂等清理→ACK，丢ACK可重报；运行/计量投影定期按cursor对账，FAILED/UNKNOWN/DEAD可审计处理。

## 7. 验收

真实六节点图两路径、无环/类型/支配负例、成功节点不重放、外部成功提交前宕机、旧token提交拒绝、重复command/乱序结果/取消/审批重放、原版本恢复/SSE续传。现有START/END演示与空executors不能当作完整Workflow已实现。
