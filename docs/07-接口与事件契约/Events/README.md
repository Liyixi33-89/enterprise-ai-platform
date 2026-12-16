# Events 契约索引

> **机器可读真源在** `contracts/events/`。本目录只放说明与索引。

## 三类事件**不可混用**

这是最容易出错的地方。三者可共享部分字段，但**不是同一个协议**。

| 类别 | 方向 | 幂等字段 | 顺序字段 | 目录 |
|---|---|---|---|---|
| **A. MQ Commands** | Java → Python，要求执行 | `commandId` | `aggregateVersion` | `contracts/events/commands/` |
| **B. MQ Events** | Python → Java，报告事实 | `eventId` | `aggregateVersion` | `contracts/events/messages/` |
| **C. SSE Events** | Python→Java→React，流式 | 无（至少一次投递） | `eventSeq` | `contracts/events/sse/` |

### 为什么三个字段不能互相替代

| 字段 | 作用域 | 用途 | 不能替代谁 |
|---|---|---|---|
| `messageId` / `eventId` | 全局唯一 | **幂等去重**（Inbox `UNIQUE(message_id)`） | 不能用于排序 |
| `aggregateVersion` | 聚合内单调 | 乱序时**忽略旧状态** | 不能用于幂等（同一事件可能重投） |
| `eventSeq` | Run 内单调 | SSE **续传游标**（`Last-Event-ID`） | 不能跨 Run 使用 |

> 把三者当同一个「版本号」会同时破坏幂等与顺序保证。

## MQ 命令（7 个）

| 消息名 | 文件 | 归属文档 |
|---|---|---|
| `ExecuteRun` | `commands/execute-run.schema.json` | API-012 |
| `CancelRun` | `commands/cancel-run.schema.json` | API-012 |
| `ResumeRun` | `commands/resume-run.schema.json` | API-012 |
| `ProcessDocument` | `commands/process-document.schema.json` | API-012 |
| `DeleteDocument` | `commands/delete-document.schema.json` | API-012 |
| `ActivateGeneration` | `commands/activate-generation.schema.json` | API-012 |
| `Evaluate` | `commands/evaluate.schema.json` | API-012 |

## MQ 事实事件（5 个）

| 消息名 | 文件 | 归属文档 |
|---|---|---|
| `RunStatusChanged` | `messages/run-status-changed.schema.json` | API-011 |
| `UsageMeasured` | `messages/usage-measured.schema.json` | API-011 |
| `DocumentReady` | `messages/document-ready.schema.json` | API-011 |
| `DocumentDeleted` | `messages/document-deleted.schema.json` | API-011 |
| `EvaluationFinished` | `messages/evaluation-finished.schema.json` | API-011 |

## SSE 事件（基础 8 + Workflow 专属 3）

| 事件 | 说明 |
|---|---|
| `message_start` / `text_delta` / `message_end` | 消息流开始、增量文本、结束 |
| `tool_call` / `tool_result` | 工具调用与返回 |
| `citation` | RAG 引用 |
| `usage` | 用量统计 |
| `error` | 流内错误 |
| `node_start` / `node_end` / `run_status` | Workflow 专属 |

> ⚠️ 口径待定（`API-000` §10 `OPEN-003`）：以 `contracts/events/sse/event-types.yaml` 为最终真源。

## Envelope

`contracts/events/envelope/event-envelope.schema.json`（已建）

字段：`schemaVersion` / `eventId` / `commandId?` / `producer` / `type` / `tenantId` / `runId?` / `aggregateType?` / `aggregateId?` / `aggregateVersion` / `manifestHash?` / `occurredAt` / `traceparent?` / `payloadRef?` / `payloadHash` / `payload?`

**约束**：`payload` 与 `payloadRef` 至少存在一个（大消息走引用）。

**载荷安全**：`payload` 不得含 Key、永久用户 token、完整文件正文。

## 验证

```bash
python scripts/contracts/validate_contracts.py
```