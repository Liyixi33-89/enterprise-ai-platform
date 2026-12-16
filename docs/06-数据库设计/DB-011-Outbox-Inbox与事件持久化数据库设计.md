# DB-011《Outbox、Inbox 与事件持久化数据库设计》

**版本：** V1.0-DRAFT  
**所属项目：** Enterprise AI Agent / RAG Platform  
**数据库归属：** Java Platform `platform_db` + Python AI Engine `ai_engine_db`  
**目标数据库：** PostgreSQL  
**消息传输：** MQ / 内部服务 API  
**文档阶段：** 数据库设计  
**状态：** 设计草案，尚未执行 DDL，尚未完成消息中间件集成验证

---

# 1. 文档目标

## 1.1 建设目标

本文档定义 Enterprise AI Agent / RAG Platform 双后端架构中的可靠消息持久化机制，覆盖：

1. Java Platform Outbox。
2. Java Platform Inbox。
3. Python AI Engine Outbox。
4. Python AI Engine Inbox。
5. 消息唯一标识与幂等处理。
6. 消息投递、确认、重试与死信处理。
7. 多 Relay 并发抢占。
8. 消费者并发与重复投递处理。
9. 消息顺序与聚合版本。
10. 业务事务与消息事务的一致性。
11. 事件 Schema 版本管理。
12. 消息追踪、审计与数据保留。
13. 双服务故障恢复与对账。

核心目标是解决：

- 数据库事务提交成功，但消息发送失败。
- 消息已经发送，但 Relay 未收到 Broker ACK。
- 消费者已经处理消息，但 Inbox 确认前进程崩溃。
- Broker 重复投递。
- 多个 Relay 同时抢占同一消息。
- 消费者处理速度跟不上消息生产速度。
- 消息 Schema 升级造成新旧服务兼容问题。
- 业务事件已经发生，但对端服务长时间没有收到通知。
- 删除、激活、取消等关键命令无法可靠完成。

## 1.2 核心设计原则

| 原则 | 设计要求 |
|---|---|
| 本地事务 | 业务数据与本服务 Outbox 在同一数据库事务提交 |
| 独立数据库 | Java 与 Python 各自维护消息表 |
| 至少一次投递 | MQ 投递允许重复 |
| 幂等消费 | Inbox 根据消息唯一 ID 防止重复业务处理 |
| 不承诺 exactly-once | 不宣称端到端 exactly-once |
| 可恢复 | 失败消息可以重新投递或人工处理 |
| 有序性 | 需要顺序的业务聚合必须有独立序列 |
| 可追踪 | 消息可追溯到业务操作、Run、Generation 和 Trace |
| 安全 | 消息不包含长期密钥和长期授权凭据 |
| 可演进 | 消息契约支持 Schema 版本演进 |

---

# 2. 双数据库架构与职责边界

## 2.1 数据库归属

平台采用独立数据库：

| 数据库 | 所属服务 | Outbox | Inbox |
|---|---|---|---|
| `platform_db` | Java Platform | `platform_outbox` | `platform_inbox` |
| `ai_engine_db` | Python AI Engine | `engine_outbox` | `engine_inbox` |

每个服务只操作自己的数据库。

禁止：

- Java 直接读取 Python Outbox。
- Python 直接读取 Java Inbox。
- 两个服务共享一张 Outbox 表。
- 使用跨数据库事务保证消息一致性。
- 通过数据库轮询对方数据库实现消息通信。

## 2.2 消息流

```mermaid
flowchart TD
    A[Java Platform Business Transaction] --> B[platform_db]
    B --> C[platform_outbox]
    C --> D[Java Outbox Relay]
    D --> E[Message Broker]
    E --> F[Python Inbox Consumer]
    F --> G[engine_inbox]
    G --> H[Python Business Processing]
    H --> I[ai_engine_db]
    I --> J[engine_outbox]
    J --> K[Python Outbox Relay]
    K --> E
    E --> L[Java Inbox Consumer]
    L --> M[platform_inbox]
    M --> N[Java Business Processing]
```

说明：

- 两个方向都采用 Outbox → MQ → Inbox。
- Broker 只负责消息传输，不是业务事实的唯一存储位置。
- 业务处理结果必须提交到接收方自己的数据库。
- 消息 ACK 必须遵循 Inbox 事务边界。
- 发送成功不等于业务处理成功。
- 消费成功不等于整个业务流程结束。

## 2.3 两种消息方向

### Java → Python

典型消息：

- `RunExecutionRequested`
- `RunCancellationRequested`
- `GenerationBuildRequested`
- `GenerationActivationConfirmed`
- `DocumentDeletionRequested`
- `KnowledgeBaseDeletionRequested`
- `ExecutionResumeRequested`
- `ExecutionAuthorizationRevoked`

Java 负责业务授权和命令发起。

Python 负责实际执行，并产生执行结果事实。

### Python → Java

典型消息：

- `ExecutionAccepted`
- `ExecutionStarted`
- `ExecutionProgressed`
- `ExecutionSucceeded`
- `ExecutionFailed`
- `ExecutionCanceled`
- `ExecutionUnknown`
- `UsageFactReported`
- `GenerationReady`
- `GenerationBuildFailed`
- `DocumentDeletionAcknowledged`
- `KnowledgeBaseDeletionAcknowledged`

Python 负责报告实际执行事实。

Java 负责消费事实、更新业务投影、Usage Ledger 和业务生命周期状态。

---

# 3. 消息模型

## 3.1 Command 与 Event

必须区分 Command 和 Event。

| 类型 | 含义 | 示例 |
|---|---|---|
| Command | 要求对端执行某个动作 | `GenerationBuildRequested` |
| Event | 表示某个事实已经发生 | `GenerationReady` |
| Result | 某个命令的处理结果 | `GenerationBuildFailed` |

Command 不表示目标动作已经成功。

例如：

`RunExecutionRequested` 只表示 Java 已经请求 Python 执行 Run。

不能将其解释为：

- Python 已经接受任务。
- Worker 已经开始执行。
- 模型已经调用。
- Run 已经成功。

这些事实必须由 Python 后续事件确认。

## 3.2 消息 Envelope

所有跨服务消息使用统一 Envelope。

建议结构：

```json
{
  "messageId": "uuid",
  "messageType": "GenerationBuildRequested",
  "messageKind": "COMMAND",
  "schemaVersion": "1.0",
  "producer": "java-platform",
  "consumer": "python-ai-engine",
  "tenantId": "10001",
  "aggregateType": "KNOWLEDGE_BASE",
  "aggregateId": "20001",
  "aggregateSequence": 12,
  "commandId": "uuid",
  "correlationId": "uuid",
  "causationId": "uuid",
  "runId": null,
  "generationId": "30001",
  "traceparent": "00-...",
  "occurredAt": "2026-12-15T10:00:00Z",
  "payload": {},
  "payloadHash": "<64-hex>"
}
```

字段说明：

| 字段 | 说明 |
|---|---|
| messageId | 消息唯一标识 |
| messageType | 消息类型 |
| messageKind | COMMAND / EVENT |
| schemaVersion | 消息 Schema 版本 |
| producer | 生产服务 |
| consumer | 目标服务 |
| tenantId | 租户 |
| aggregateType | 聚合根类型 |
| aggregateId | 聚合根 ID |
| aggregateSequence | 聚合事件序号 |
| commandId | 命令唯一标识 |
| correlationId | 跨服务关联 ID |
| causationId | 直接因果消息 ID |
| runId | 可选的 Run ID |
| generationId | 可选的 Generation ID |
| traceparent | W3C Trace Context |
| occurredAt | 事件发生时间 |
| payload | 业务负载 |
| payloadHash | 负载完整性摘要 |

注意：

1. `messageId` 必须全局唯一，推荐 UUID。
2. `commandId` 用于标识业务命令及其重试。
3. `correlationId` 用于关联整个业务链路。
4. `causationId` 用于追踪直接因果关系。
5. `aggregateSequence` 用于聚合内顺序控制。
6. `payloadHash` 不替代数字签名或传输安全。
7. 时间戳不作为消息顺序的唯一依据。
8. 敏感信息不得直接放入 Envelope。

## 3.3 消息 ID 与幂等 ID

必须区分：

| 标识 | 用途 |
|---|---|
| messageId | 一条消息的唯一身份 |
| commandId | 一项业务命令的身份 |
| idempotencyKey | 业务操作幂等键 |
| aggregateSequence | 同一聚合内的顺序 |
| correlationId | 业务链路关联 |
| causationId | 直接因果关系 |

重试投递同一消息时：

- 保持原始 `messageId`。
- 保持原始 `commandId`。
- 不重新生成业务幂等键。
- 增加投递尝试次数。

重新发起一项新的业务操作时，应生成新的命令身份。

---

# 4. 数据表清单

本设计包含以下四张核心表：

| 顺序 | 表名 | 数据库 | 职责 |
|---|---|---|---|
| 1 | `platform_outbox` | platform_db | Java 待发送事件 |
| 2 | `platform_inbox` | platform_db | Java 已接收消息 |
| 3 | `engine_outbox` | ai_engine_db | Python 待发送事件 |
| 4 | `engine_inbox` | ai_engine_db | Python 已接收消息 |

说明：

- 不在本文件重复设计 DB-009 的 `engine_event`。
- 不在本文件重复设计 DB-007 的 Run 和 Task。
- 不在本文件重复设计 DB-008 的 Usage Ledger。
- Outbox 保存待投递消息。
- Inbox 保存接收与消费处理记录。
- 业务领域事件可以有独立的业务表，但可靠投递必须通过 Outbox。

---

# 5. Java Platform Outbox

## 5.1 platform_outbox

### 5.1.1 表职责

保存 Java Platform 已经提交的业务事务所产生的待发送消息。

例如：

Java 创建 Run 时，需要在同一个事务内完成：

1. 创建平台 Run 记录。
2. 创建执行 Manifest。
3. 创建 Outbox 命令。
4. 提交数据库事务。

如果事务回滚，Run 和 Outbox 同时回滚。

如果事务提交成功，即使 MQ 暂时不可用，Relay 仍可稍后投递。

### 5.1.2 字段设计

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| message_id | UUID | NOT NULL | 全局消息 ID |
| tenant_id | BIGINT | NOT NULL | 租户 |
| message_type | VARCHAR(150) | NOT NULL | 消息类型 |
| message_kind | VARCHAR(20) | NOT NULL | COMMAND / EVENT |
| schema_version | VARCHAR(30) | NOT NULL | Schema 版本 |
| producer | VARCHAR(100) | NOT NULL | 生产服务 |
| consumer | VARCHAR(100) | NOT NULL | 目标服务 |
| aggregate_type | VARCHAR(100) | NOT NULL | 聚合类型 |
| aggregate_id | VARCHAR(150) | NOT NULL | 聚合 ID |
| aggregate_sequence | BIGINT | NULL | 聚合序号 |
| command_id | UUID | NULL | 命令 ID |
| correlation_id | UUID | NOT NULL | 关联 ID |
| causation_id | UUID | NULL | 因果消息 ID |
| payload_json | JSONB | NOT NULL | 消息负载 |
| payload_hash | VARCHAR(64) | NOT NULL | 负载 Hash |
| topic_code | VARCHAR(150) | NOT NULL | Topic 编码 |
| partition_key | VARCHAR(200) | NULL | 分区键 |
| priority | SMALLINT | NOT NULL DEFAULT 5 | 优先级 |
| status | VARCHAR(30) | NOT NULL | 投递状态 |
| attempt_count | INTEGER | NOT NULL DEFAULT 0 | 投递次数 |
| max_attempts | INTEGER | NOT NULL DEFAULT 20 | 最大尝试次数 |
| next_retry_at | TIMESTAMPTZ | NULL | 下次重试时间 |
| lease_owner | VARCHAR(150) | NULL | Relay 标识 |
| lease_until | TIMESTAMPTZ | NULL | 租约截止时间 |
| fencing_token | BIGINT | NOT NULL DEFAULT 0 | 抢占令牌 |
| last_error_code | VARCHAR(100) | NULL | 最近错误代码 |
| last_error_message | VARCHAR(2000) | NULL | 脱敏错误 |
| occurred_at | TIMESTAMPTZ | NOT NULL | 业务发生时间 |
| published_at | TIMESTAMPTZ | NULL | Broker 确认时间 |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |
| updated_at | TIMESTAMPTZ | NOT NULL | 更新时间 |
| row_version | BIGINT | NOT NULL DEFAULT 0 | 乐观锁 |

### 5.1.3 状态设计

| 状态 | 含义 |
|---|---|
| PENDING | 等待投递 |
| CLAIMED | 已被 Relay 抢占 |
| PUBLISHING | 正在发布 |
| PUBLISHED | Broker 已确认接收 |
| RETRY_WAIT | 等待重试 |
| DEAD | 超过自动重试上限 |
| CANCELED | 在发送前被业务取消 |

重要说明：

`PUBLISHED` 只表示 Broker 已确认接收消息，不表示消费者已经处理成功。

### 5.1.4 设计约束

- `message_id` 全局唯一。
- 每个 Outbox 消息只允许属于一个生产服务。
- Relay 不得修改消息业务负载。
- 已发布消息的业务内容不可变。
- `attempt_count` 必须在每次实际发布尝试后增加。
- `DEAD` 消息必须支持人工重放。
- 人工重放必须保留原始消息身份或通过明确的重放协议保留原始业务幂等身份。

---

# 6. Python AI Engine Outbox

## 6.1 engine_outbox

### 6.1.1 表职责

保存 Python AI Engine 已经提交的执行事实和领域事件。

例如：

- Execution Started。
- Execution Succeeded。
- Execution Failed。
- Usage Fact Reported。
- Generation Ready。
- Document Deletion Acknowledged。

Python 在一个本地事务中完成：

1. 写入执行状态或索引状态。
2. 写入事件事实。
3. 写入 Outbox 消息。

事务提交后 Relay 才能投递。

### 6.1.2 字段设计

Python Outbox 与 Java Outbox 采用相同的核心消息模型，但归属 `ai_engine_db`。

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| message_id | UUID | NOT NULL | 全局消息 ID |
| tenant_id | BIGINT | NOT NULL | 租户 |
| message_type | VARCHAR(150) | NOT NULL | 消息类型 |
| message_kind | VARCHAR(20) | NOT NULL | COMMAND / EVENT |
| schema_version | VARCHAR(30) | NOT NULL | Schema 版本 |
| producer | VARCHAR(100) | NOT NULL | 生产服务 |
| consumer | VARCHAR(100) | NOT NULL | 目标服务 |
| aggregate_type | VARCHAR(100) | NOT NULL | 聚合类型 |
| aggregate_id | VARCHAR(150) | NOT NULL | 聚合 ID |
| aggregate_sequence | BIGINT | NULL | 聚合序号 |
| command_id | UUID | NULL | 命令 ID |
| correlation_id | UUID | NOT NULL | 关联 ID |
| causation_id | UUID | NULL | 因果消息 ID |
| payload_json | JSONB | NOT NULL | 消息负载 |
| payload_hash | VARCHAR(64) | NOT NULL | 负载 Hash |
| topic_code | VARCHAR(150) | NOT NULL | Topic 编码 |
| partition_key | VARCHAR(200) | NULL | 分区键 |
| priority | SMALLINT | NOT NULL DEFAULT 5 | 优先级 |
| status | VARCHAR(30) | NOT NULL | 投递状态 |
| attempt_count | INTEGER | NOT NULL DEFAULT 0 | 投递次数 |
| max_attempts | INTEGER | NOT NULL DEFAULT 20 | 最大尝试次数 |
| next_retry_at | TIMESTAMPTZ | NULL | 下次重试时间 |
| lease_owner | VARCHAR(150) | NULL | Relay 标识 |
| lease_until | TIMESTAMPTZ | NULL | 租约截止时间 |
| fencing_token | BIGINT | NOT NULL DEFAULT 0 | 抢占令牌 |
| last_error_code | VARCHAR(100) | NULL | 最近错误代码 |
| last_error_message | VARCHAR(2000) | NULL | 脱敏错误 |
| occurred_at | TIMESTAMPTZ | NOT NULL | 业务发生时间 |
| published_at | TIMESTAMPTZ | NULL | Broker 确认时间 |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |
| updated_at | TIMESTAMPTZ | NOT NULL | 更新时间 |
| row_version | BIGINT | NOT NULL DEFAULT 0 | 乐观锁 |

### 6.1.3 特别约束

Python Outbox 必须确保：

- Execution 状态与对应 Outbox 事件同事务提交。
- Generation READY 状态与 `GenerationReady` 消息同事务提交。
- 删除 ACK 与 Python 清理完成事实同事务提交。
- Usage Fact 与对应通知同事务提交。
- Outbox 不保存完整模型密钥。
- Outbox 不保存长期 Delegation Token。
- 不将未经授权的原始上下文内容放入事件负载。

---

# 7. Java Platform Inbox

## 7.1 platform_inbox

### 7.1.1 表职责

保存 Java Platform 收到的 Python 消息，并记录消费处理状态。

Inbox 的核心作用是防止重复投递造成重复业务处理。

例如：

Python 重复发送 `ExecutionSucceeded`，Java 必须确保：

- 同一消息不会重复产生业务副作用。
- Run 投影不会被重复结算。
- Usage Fact 不会重复入账。
- 同一 Generation 的状态不会因重复事件发生错误跳转。

### 7.1.2 字段设计

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| message_id | UUID | NOT NULL | 消息唯一 ID |
| tenant_id | BIGINT | NOT NULL | 租户 |
| message_type | VARCHAR(150) | NOT NULL | 消息类型 |
| message_kind | VARCHAR(20) | NOT NULL | 消息类型 |
| schema_version | VARCHAR(30) | NOT NULL | Schema 版本 |
| producer | VARCHAR(100) | NOT NULL | 生产者 |
| aggregate_type | VARCHAR(100) | NULL | 聚合类型 |
| aggregate_id | VARCHAR(150) | NULL | 聚合 ID |
| aggregate_sequence | BIGINT | NULL | 聚合序号 |
| command_id | UUID | NULL | 命令 ID |
| correlation_id | UUID | NULL | 关联 ID |
| causation_id | UUID | NULL | 因果 ID |
| payload_json | JSONB | NOT NULL | 消息负载 |
| payload_hash | VARCHAR(64) | NOT NULL | 负载 Hash |
| status | VARCHAR(30) | NOT NULL | 消费状态 |
| received_at | TIMESTAMPTZ | NOT NULL | 接收时间 |
| processing_started_at | TIMESTAMPTZ | NULL | 处理开始 |
| processed_at | TIMESTAMPTZ | NULL | 处理完成 |
| retry_count | INTEGER | NOT NULL DEFAULT 0 | 消费重试次数 |
| next_retry_at | TIMESTAMPTZ | NULL | 下次重试 |
| error_code | VARCHAR(100) | NULL | 错误代码 |
| error_message | VARCHAR(2000) | NULL | 脱敏错误 |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |
| updated_at | TIMESTAMPTZ | NOT NULL | 更新时间 |

### 7.1.3 消费状态

| 状态 | 含义 |
|---|---|
| RECEIVED | 已持久化接收 |
| PROCESSING | 正在处理 |
| PROCESSED | 业务处理成功 |
| RETRY_WAIT | 等待重试 |
| DEAD | 无法自动处理 |
| IGNORED | 按明确规则忽略 |

### 7.1.4 唯一约束

```text
UNIQUE(message_id)
```

如果消息生产方没有正确提供全局唯一消息 ID，则拒绝进入正常业务处理流程。

不能只使用 `message_type + aggregate_id` 判断重复，因为同一个聚合可以合法地产生多条同类型事件。

---

# 8. Python AI Engine Inbox

## 8.1 engine_inbox

### 8.1.1 表职责

保存 Python AI Engine 从 Java Platform 接收到的命令和事件。

典型消息：

- RunExecutionRequested。
- RunCancellationRequested。
- GenerationBuildRequested。
- GenerationActivationConfirmed。
- DocumentDeletionRequested。
- ExecutionResumeRequested。

### 8.1.2 字段设计

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| message_id | UUID | NOT NULL | 消息 ID |
| tenant_id | BIGINT | NOT NULL | 租户 |
| message_type | VARCHAR(150) | NOT NULL | 消息类型 |
| message_kind | VARCHAR(20) | NOT NULL | 消息类型 |
| schema_version | VARCHAR(30) | NOT NULL | Schema 版本 |
| producer | VARCHAR(100) | NOT NULL | 生产者 |
| aggregate_type | VARCHAR(100) | NULL | 聚合类型 |
| aggregate_id | VARCHAR(150) | NULL | 聚合 ID |
| aggregate_sequence | BIGINT | NULL | 聚合序号 |
| command_id | UUID | NULL | 命令 ID |
| correlation_id | UUID | NULL | 关联 ID |
| causation_id | UUID | NULL | 因果 ID |
| payload_json | JSONB | NOT NULL | 消息负载 |
| payload_hash | VARCHAR(64) | NOT NULL | Payload Hash |
| status | VARCHAR(30) | NOT NULL | 消费状态 |
| received_at | TIMESTAMPTZ | NOT NULL | 接收时间 |
| processing_started_at | TIMESTAMPTZ | NULL | 开始时间 |
| processed_at | TIMESTAMPTZ | NULL | 完成时间 |
| retry_count | INTEGER | NOT NULL DEFAULT 0 | 重试次数 |
| next_retry_at | TIMESTAMPTZ | NULL | 下次重试 |
| error_code | VARCHAR(100) | NULL | 错误代码 |
| error_message | VARCHAR(2000) | NULL | 脱敏错误 |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |
| updated_at | TIMESTAMPTZ | NOT NULL | 更新时间 |

### 8.1.3 消费要求

Python 接收到命令后：

1. 验证消息来源和服务身份。
2. 验证消息 Schema。
3. 验证消息 Hash。
4. 校验租户、Command ID 和业务对象关系。
5. 持久化 Inbox。
6. 在本地事务中创建或推进业务执行。
7. 创建需要发送的 Outbox 事件。
8. 提交事务。
9. ACK Broker。

对于需要长时间执行的任务：

Inbox 消费者不应占用 Broker 消费线程直到任务结束。

应将命令持久化并创建 DB-009 Execution，再由 Worker 执行。

---

# 9. Outbox Relay 设计

## 9.1 Relay 职责

Relay 负责：

- 扫描待发送消息。
- 抢占消息。
- 发布消息到 Broker。
- 等待 Broker ACK。
- 更新投递状态。
- 处理发布失败。
- 执行退避重试。
- 处理过期 Lease。
- 将超过最大尝试次数的消息标记为 DEAD。

Relay 不负责业务执行，也不能擅自修改业务状态。

## 9.2 多 Relay 并发抢占

多个 Relay 可以同时运行。

推荐使用：

```sql
SELECT id
FROM platform_outbox
WHERE status IN ('PENDING', 'RETRY_WAIT')
  AND (next_retry_at IS NULL OR next_retry_at <= NOW())
  AND (lease_until IS NULL OR lease_until < NOW())
ORDER BY priority DESC, created_at ASC
FOR UPDATE SKIP LOCKED
LIMIT 100;
```

抢占后：

- 设置 `lease_owner`。
- 设置 `lease_until`。
- 增加 `fencing_token`。
- 状态变更为 CLAIMED。

注意：

`FOR UPDATE SKIP LOCKED` 只在当前数据库事务中保护抢占过程。

不能在持有数据库行锁的事务里等待网络发布完成。

推荐拆分为：

1. 短事务抢占消息并提交。
2. 事务外调用 Broker。
3. 收到 ACK 后使用租约所有权和 Fencing Token 更新状态。

## 9.3 发布成功

Broker 返回 ACK 后：

```text
status = PUBLISHED
published_at = current_timestamp
lease_owner = NULL
lease_until = NULL
```

更新必须附带当前 Relay 的 `lease_owner` 和 `fencing_token` 条件。

如果更新影响行数为 0，表示该 Relay 已失去当前所有权，不能覆盖新 Relay 的状态。

## 9.4 发布失败

发布失败时：

- 记录错误代码。
- 增加投递尝试次数。
- 计算下次重试时间。
- 清除当前 Lease。
- 设置 RETRY_WAIT 或 DEAD。

建议使用指数退避加随机抖动：

```text
delay = min(
    base_delay * 2 ^ attempt_count,
    max_delay
) + random_jitter
```

例如：

| 尝试次数 | 基础延迟示例 |
|---|---|
| 1 | 1 秒 |
| 2 | 2 秒 |
| 3 | 4 秒 |
| 4 | 8 秒 |
| 5 | 16 秒 |
| 后续 | 逐步增加，上限由配置决定 |

实际参数应通过生产消息量和 Broker 特性确定。

## 9.5 Broker ACK 丢失

这是 Outbox 最重要的边界场景之一。

流程：

1. Relay 发布消息。
2. Broker 已经接收消息。
3. Broker ACK 在网络中丢失。
4. Relay 无法确认是否发送成功。
5. Lease 到期。
6. 新 Relay 重新发送同一消息。

结果：消息可能重复。

这是正常的至少一次投递行为。

消费者必须依靠 Inbox 幂等处理，而不是假设消息只会发送一次。

---

# 10. Inbox 消费设计

## 10.1 正确消费顺序

推荐流程：

```mermaid
sequenceDiagram
    participant MQ as Message Broker
    participant C as Consumer
    participant DB as Local Database
    participant B as Business Service

    MQ->>C: Deliver Message
    C->>C: Validate Envelope
    C->>DB: Insert Inbox Message
    DB-->>C: Insert Result
    C->>B: Process Business Logic
    B->>DB: Write Business Changes
    B->>DB: Write Outbox if needed
    DB-->>C: Commit Transaction
    C->>MQ: ACK
```

Inbox 记录、业务变更和后续 Outbox 必须在同一个本地事务中提交。

不能先 ACK 再执行数据库业务操作。

## 10.2 重复消息处理

当收到消息时：

```sql
INSERT INTO engine_inbox (
    message_id,
    tenant_id,
    message_type,
    message_kind,
    schema_version,
    producer,
    payload_json,
    payload_hash,
    status,
    received_at
)
VALUES (
    :message_id,
    :tenant_id,
    :message_type,
    :message_kind,
    :schema_version,
    :producer,
    :payload_json,
    :payload_hash,
    'RECEIVED',
    NOW()
)
ON CONFLICT (message_id) DO NOTHING;
```

如果插入失败是因为消息已经存在：

- 已 PROCESSED：直接 ACK。
- 正在 PROCESSING：根据消费协调策略处理，不能重复执行。
- RETRY_WAIT：由本地重试调度器负责。
- DEAD：进入人工处理或明确重放流程。
- 已忽略：根据忽略策略 ACK。

不能简单地认为所有唯一冲突都代表成功。

## 10.3 长事务和外部调用

不要在 Inbox 数据库事务中执行：

- 长时间模型调用。
- 外部 HTTP 请求。
- MCP Tool 调用。
- 长时间文档解析。
- 大批量 Embedding 调用。

正确方式：

1. Inbox 接收命令。
2. 本地事务创建执行实例或业务任务。
3. 提交事务并 ACK。
4. Worker 在事务外执行。
5. Worker 将执行事实和 Outbox 事件在本地短事务中提交。

对于外部副作用，必须遵守 DB-009 的幂等键和 UNKNOWN 状态规则。

---

# 11. 消息顺序与聚合序列

## 11.1 为什么需要序列

同一个 Run 可能产生：

```text
ExecutionStarted
ExecutionProgressed
ExecutionSucceeded
```

如果消息乱序到达：

```text
ExecutionSucceeded
ExecutionStarted
```

Java 不能因为后到达的旧事件而把已经成功的 Run 改回 RUNNING。

因此需要聚合序列。

## 11.2 aggregate_sequence

生产者在本地事务中为聚合分配单调递增序号。

示例：

| aggregate_id | aggregate_sequence | message_type |
|---|---:|---|
| run-1001 | 1 | ExecutionAccepted |
| run-1001 | 2 | ExecutionStarted |
| run-1001 | 3 | ExecutionProgressed |
| run-1001 | 4 | ExecutionSucceeded |

同一聚合的序号必须通过本地事务中的聚合版本或序列分配器保证。

不能用 `created_at` 或消息到达时间替代序号。

## 11.3 顺序处理策略

根据业务重要性选择：

**严格顺序：**

- 同一聚合固定 Broker Partition Key。
- 消费者维护聚合已处理序号。
- 发现缺失序号时暂缓后续事件。
- 通过重试或对账补齐缺失事件。

**状态幂等：**

- 业务状态转移通过 CAS 或状态机验证。
- 已经终结的状态不能被旧事件覆盖。
- 不影响终态事实的进度事件允许合并或丢弃。

建议：

- Run 终态事件采用状态机与序号双重保护。
- Generation 激活和删除确认采用严格业务校验。
- 普通进度事件允许合并，避免无意义地积压。

## 11.4 聚合序列与消息序列的边界

`aggregate_sequence` 不等于全局消息序号。

不同聚合可以同时产生相同的序号。

不能把它当作跨租户或跨服务的全局顺序。

---

# 12. 消息类型与业务契约

## 12.1 Java → Python 命令

| 消息类型 | 业务对象 | 主要处理 |
|---|---|---|
| RunExecutionRequested | Run | 创建执行实例 |
| RunCancellationRequested | Run | 请求取消执行 |
| ExecutionResumeRequested | Run | 请求恢复执行 |
| GenerationBuildRequested | Generation | 创建索引构建任务 |
| GenerationActivationConfirmed | Generation | 同步激活事实 |
| DocumentDeletionRequested | Document | 清理索引数据 |
| KnowledgeBaseDeletionRequested | Knowledge Base | 清理知识库数据 |
| AuthorizationRevoked | Authorization | 撤销相关执行权限 |

关键要求：

- 命令必须包含业务对象 ID。
- Run 命令必须引用不可变 Manifest。
- Generation 命令必须引用 Manifest Hash。
- 删除命令必须具备稳定的删除操作 ID。
- 恢复命令必须关联原始 Execution。
- 授权撤销不能仅依靠 MQ 消息，还需要执行前实时授权校验。

## 12.2 Python → Java 事件

| 消息类型 | 业务对象 | 主要处理 |
|---|---|---|
| ExecutionAccepted | Run | 更新接收状态 |
| ExecutionStarted | Run | 更新运行投影 |
| ExecutionProgressed | Run | 更新进度 |
| ExecutionSucceeded | Run | 更新终态投影 |
| ExecutionFailed | Run | 更新失败投影 |
| ExecutionCanceled | Run | 确认取消 |
| ExecutionUnknown | Run | 进入对账状态 |
| UsageFactReported | Usage | 记录原始 Usage 事实 |
| GenerationReady | Generation | 发起激活校验 |
| GenerationBuildFailed | Generation | 记录构建失败 |
| DocumentDeletionAcknowledged | Document | 推进删除生命周期 |
| KnowledgeBaseDeletionAcknowledged | Knowledge Base | 推进删除生命周期 |

注意：

- Python 发送 `ExecutionSucceeded` 不等于 Java 可以重复结算。
- Usage 事件必须有独立业务幂等键。
- `ExecutionUnknown` 不表示执行失败或 Usage 为零。
- GenerationReady 不代表自动激活。
- 删除 ACK 必须对应明确的删除操作 ID。

---

# 13. PostgreSQL DDL

以下 DDL 为建议结构。Java 和 Python 各自执行对应数据库的迁移。

## 13.1 Java platform_outbox

```sql
CREATE TABLE platform_outbox (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,

    message_id UUID NOT NULL,
    tenant_id BIGINT NOT NULL,

    message_type VARCHAR(150) NOT NULL,
    message_kind VARCHAR(20) NOT NULL,
    schema_version VARCHAR(30) NOT NULL,

    producer VARCHAR(100) NOT NULL,
    consumer VARCHAR(100) NOT NULL,

    aggregate_type VARCHAR(100) NOT NULL,
    aggregate_id VARCHAR(150) NOT NULL,
    aggregate_sequence BIGINT,

    command_id UUID,
    correlation_id UUID NOT NULL,
    causation_id UUID,

    payload_json JSONB NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,

    topic_code VARCHAR(150) NOT NULL,
    partition_key VARCHAR(200),

    priority SMALLINT NOT NULL DEFAULT 5,

    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',

    attempt_count INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 20,

    next_retry_at TIMESTAMPTZ,

    lease_owner VARCHAR(150),
    lease_until TIMESTAMPTZ,
    fencing_token BIGINT NOT NULL DEFAULT 0,

    last_error_code VARCHAR(100),
    last_error_message VARCHAR(2000),

    occurred_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_platform_outbox_message
        UNIQUE (message_id),

    CONSTRAINT ck_platform_outbox_kind
        CHECK (message_kind IN ('COMMAND', 'EVENT')),

    CONSTRAINT ck_platform_outbox_status
        CHECK (
            status IN (
                'PENDING',
                'CLAIMED',
                'PUBLISHING',
                'PUBLISHED',
                'RETRY_WAIT',
                'DEAD',
                'CANCELED'
            )
        ),

    CONSTRAINT ck_platform_outbox_attempt
        CHECK (
            attempt_count >= 0
            AND max_attempts > 0
        ),

    CONSTRAINT ck_platform_outbox_priority
        CHECK (priority BETWEEN 0 AND 9),

    CONSTRAINT ck_platform_outbox_sequence
        CHECK (
            aggregate_sequence IS NULL
            OR aggregate_sequence > 0
        ),

    CONSTRAINT ck_platform_outbox_payload_hex
        CHECK (payload_hash ~ '^[0-9a-f]{64}$')
);
```

## 13.2 Java platform_inbox

```sql
CREATE TABLE platform_inbox (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,

    message_id UUID NOT NULL,
    tenant_id BIGINT NOT NULL,

    message_type VARCHAR(150) NOT NULL,
    message_kind VARCHAR(20) NOT NULL,
    schema_version VARCHAR(30) NOT NULL,

    producer VARCHAR(100) NOT NULL,

    aggregate_type VARCHAR(100),
    aggregate_id VARCHAR(150),
    aggregate_sequence BIGINT,

    command_id UUID,
    correlation_id UUID,
    causation_id UUID,

    payload_json JSONB NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,

    status VARCHAR(30) NOT NULL DEFAULT 'RECEIVED',

    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    processing_started_at TIMESTAMPTZ,
    processed_at TIMESTAMPTZ,

    retry_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ,

    error_code VARCHAR(100),
    error_message VARCHAR(2000),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_platform_inbox
        UNIQUE (message_id),

    CONSTRAINT ck_platform_inbox_kind
        CHECK (message_kind IN ('COMMAND', 'EVENT')),

    CONSTRAINT ck_platform_inbox_status
        CHECK (
            status IN (
                'RECEIVED',
                'PROCESSING',
                'PROCESSED',
                'RETRY_WAIT',
                'DEAD',
                'IGNORED'
            )
        ),

    CONSTRAINT ck_platform_inbox_retry
        CHECK (retry_count >= 0),

    CONSTRAINT ck_platform_inbox_payload_hex
        CHECK (payload_hash ~ '^[0-9a-f]{64}$')
);
```

## 13.3 Python engine_outbox

```sql
CREATE TABLE engine_outbox (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,

    message_id UUID NOT NULL,
    tenant_id BIGINT NOT NULL,

    message_type VARCHAR(150) NOT NULL,
    message_kind VARCHAR(20) NOT NULL,
    schema_version VARCHAR(30) NOT NULL,

    producer VARCHAR(100) NOT NULL,
    consumer VARCHAR(100) NOT NULL,

    aggregate_type VARCHAR(100) NOT NULL,
    aggregate_id VARCHAR(150) NOT NULL,
    aggregate_sequence BIGINT,

    command_id UUID,
    correlation_id UUID NOT NULL,
    causation_id UUID,

    payload_json JSONB NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,

    topic_code VARCHAR(150) NOT NULL,
    partition_key VARCHAR(200),

    priority SMALLINT NOT NULL DEFAULT 5,

    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',

    attempt_count INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 20,

    next_retry_at TIMESTAMPTZ,

    lease_owner VARCHAR(150),
    lease_until TIMESTAMPTZ,
    fencing_token BIGINT NOT NULL DEFAULT 0,

    last_error_code VARCHAR(100),
    last_error_message VARCHAR(2000),

    occurred_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_engine_outbox_message
        UNIQUE (message_id),

    CONSTRAINT ck_engine_outbox_kind
        CHECK (message_kind IN ('COMMAND', 'EVENT')),

    CONSTRAINT ck_engine_outbox_status
        CHECK (
            status IN (
                'PENDING',
                'CLAIMED',
                'PUBLISHING',
                'PUBLISHED',
                'RETRY_WAIT',
                'DEAD',
                'CANCELED'
            )
        ),

    CONSTRAINT ck_engine_outbox_attempt
        CHECK (
            attempt_count >= 0
            AND max_attempts > 0
        ),

    CONSTRAINT ck_engine_outbox_priority
        CHECK (priority BETWEEN 0 AND 9),

    CONSTRAINT ck_engine_outbox_sequence
        CHECK (
            aggregate_sequence IS NULL
            OR aggregate_sequence > 0
        ),

    CONSTRAINT ck_engine_outbox_payload_hash
        CHECK (payload_hash ~ '^[0-9a-f]{64}$')
);
```

## 13.4 Python engine_inbox

```sql
CREATE TABLE engine_inbox (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,

    message_id UUID NOT NULL,
    tenant_id BIGINT NOT NULL,

    message_type VARCHAR(150) NOT NULL,
    message_kind VARCHAR(20) NOT NULL,
    schema_version VARCHAR(30) NOT NULL,

    producer VARCHAR(100) NOT NULL,

    aggregate_type VARCHAR(100),
    aggregate_id VARCHAR(150),
    aggregate_sequence BIGINT,

    command_id UUID,
    correlation_id UUID,
    causation_id UUID,

    payload_json JSONB NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,

    status VARCHAR(30) NOT NULL DEFAULT 'RECEIVED',

    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    processing_started_at TIMESTAMPTZ,
    processed_at TIMESTAMPTZ,

    retry_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ,

    error_code VARCHAR(100),
    error_message VARCHAR(2000),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_engine_inbox
        UNIQUE (message_id),

    CONSTRAINT ck_engine_inbox_kind
        CHECK (message_kind IN ('COMMAND', 'EVENT')),

    CONSTRAINT ck_engine_inbox_status
        CHECK (
            status IN (
                'RECEIVED',
                'PROCESSING',
                'PROCESSED',
                'RETRY_WAIT',
                'DEAD',
                'IGNORED'
            )
        ),

    CONSTRAINT ck_engine_inbox_retry
        CHECK (retry_count >= 0),

    CONSTRAINT ck_engine_inbox_payload_hash
        CHECK (payload_hash ~ '^[0-9a-f]{64}$')
);
```

## 13.5 基础索引

```sql
CREATE INDEX idx_platform_outbox_pending
ON platform_outbox (
    priority DESC,
    created_at ASC
)
WHERE status IN ('PENDING', 'RETRY_WAIT');

CREATE INDEX idx_platform_outbox_lease
ON platform_outbox (
    lease_until
)
WHERE status IN ('CLAIMED', 'PUBLISHING');

CREATE INDEX idx_platform_outbox_aggregate
ON platform_outbox (
    aggregate_type,
    aggregate_id,
    aggregate_sequence
);

CREATE INDEX idx_platform_inbox_retry
ON platform_inbox (
    next_retry_at
)
WHERE status = 'RETRY_WAIT';

CREATE INDEX idx_platform_inbox_aggregate
ON platform_inbox (
    aggregate_type,
    aggregate_id,
    aggregate_sequence
);

CREATE INDEX idx_engine_outbox_pending
ON engine_outbox (
    priority DESC,
    created_at ASC
)
WHERE status IN ('PENDING', 'RETRY_WAIT');

CREATE INDEX idx_engine_outbox_lease
ON engine_outbox (
    lease_until
)
WHERE status IN ('CLAIMED', 'PUBLISHING');

CREATE INDEX idx_engine_outbox_aggregate
ON engine_outbox (
    aggregate_type,
    aggregate_id,
    aggregate_sequence
);

CREATE INDEX idx_engine_inbox_retry
ON engine_inbox (
    next_retry_at
)
WHERE status = 'RETRY_WAIT';

CREATE INDEX idx_engine_inbox_aggregate
ON engine_inbox (
    aggregate_type,
    aggregate_id,
    aggregate_sequence
);
```

## 13.6 租户隔离说明

四张消息表都必须保存 `tenant_id`。

但不能把消息的 `tenant_id` 当成可信身份。

消费者必须：

1. 验证生产服务身份。
2. 验证消息签发来源。
3. 校验租户与业务对象绑定关系。
4. 校验消息是否属于允许的服务间通信范围。
5. 根据需要校验 Delegation 或重新向 Java 查询当前授权。

消息中携带租户 ID 不能代替授权。

---

# 14. 消息 Schema 与兼容策略

## 14.1 Schema 版本

每个消息类型都有独立 Schema 版本。

例如：

```text
RunExecutionRequested: 1.0
ExecutionSucceeded: 1.0
GenerationReady: 1.0
UsageFactReported: 1.0
```

不能只依赖整个消息平台的一个全局版本号。

## 14.2 兼容性要求

推荐采用向后兼容演进：

- 新增可选字段：通常允许。
- 删除字段：必须经过兼容迁移。
- 修改字段类型：不允许直接原地变更。
- 修改字段含义：应创建新的消息类型或版本。
- 新增枚举值：消费者必须明确处理未知枚举。
- 修改必填字段：需要版本升级和双版本兼容期。

## 14.3 未知消息处理

消费者遇到未知消息：

1. 保存消息。
2. 标记为待处理或 DEAD。
3. 记录 Schema 不支持的原因。
4. 告警。
5. 不允许静默丢弃。
6. 根据部署兼容策略决定是否 ACK。

生产环境建议让不支持的消息进入持久化隔离队列，避免单条未知消息阻塞整个 Partition。

---

# 15. 死信与人工重放

## 15.1 DEAD 状态

消息达到最大自动重试次数后进入 DEAD。

进入 DEAD 不代表业务失败已经被确认。

它只代表自动投递或自动消费已经停止。

## 15.2 人工处理

人工处理必须记录：

- 原始 messageId。
- 原始 commandId。
- 操作人员身份。
- 操作时间。
- 操作原因。
- 原始错误。
- 重放目标。
- 重放次数。
- 重放结果。

不能直接修改原始 Payload 之后重新发送。

如果需要修正业务内容，应创建新的命令，并建立明确的因果关联。

## 15.3 重放策略

分两种情况：

**原消息重新投递：**

- 保留原始 messageId。
- 保留原始 commandId。
- 消费端通过 Inbox 判断是否已经处理。
- 适用于投递确认不明确或需要重新传输的情况。

**创建新的业务操作：**

- 创建新的 messageId。
- 根据业务要求创建新的 commandId。
- 使用新的业务幂等键或明确关联原始幂等键。
- 保留 causationId 和 correlationId。

---

# 16. 与 DB-009、DB-010 的事件边界

## 16.1 DB-009 Engine Event 与 Outbox

DB-009 中的 `engine_event` 负责 Python 运行时事件持久化，例如：

- Step Started。
- Step Completed。
- Tool Started。
- Tool Completed。
- Approval Waiting。
- Execution Progressed。

它主要服务于运行时事件查询和 SSE 回放。

`engine_outbox` 负责跨服务消息投递。

两者不能混为一张表。

典型事务：

1. 更新 Execution。
2. 插入 Engine Event。
3. 插入 Engine Outbox。
4. 提交事务。
5. Relay 发送消息。

对于每个事件是否需要发送跨服务通知，应由事件类型和业务契约决定，不能把所有高频内部事件都发送给 Java。

## 16.2 DB-010 Generation 与 Outbox

Generation 构建完成：

1. 更新 Generation 为 READY。
2. 插入 GenerationReady Outbox。
3. 提交 Python 本地事务。
4. Relay 发送消息。
5. Java Inbox 接收。
6. Java 校验并更新 Active Generation。
7. Java 写入 Activation Confirmed Outbox。
8. Python Inbox 接收激活确认。

Generation 删除：

1. Java 撤销业务访问。
2. Java 写入删除命令 Outbox。
3. Python Inbox 接收删除命令。
4. Python 执行清理。
5. Python 更新清理状态。
6. Python 写入删除 ACK Outbox。
7. Java Inbox 接收 ACK。
8. Java 完成业务删除状态推进。

---

# 17. 安全设计

## 17.1 消息认证

所有跨服务通信必须验证：

- 消息生产者身份。
- Broker 访问身份。
- 允许的 Topic。
- 消息来源。
- 租户边界。
- 必要的消息签名或完整性校验。

不能仅依赖消息里的 `producer` 字符串判断身份。

## 17.2 敏感字段

禁止将以下内容放入消息：

- Provider API Key。
- 长期 Delegation Token。
- 用户密码。
- 数据库连接凭据。
- 长期 Secret。
- 完整的敏感文档内容。
- 未脱敏的模型 Prompt 或上下文。
- 隐藏 Chain-of-Thought。

必要的 Secret 应通过短期 Secret Lease 或安全服务获取。

消息中只保存引用和执行所需的最小业务信息。

## 17.3 消息 Payload 限制

建议设置：

- 单条消息最大字节数。
- 最大 JSON 嵌套深度。
- 最大数组长度。
- 最大字符串长度。
- 最大重试次数。
- 最大处理时间。

大文件和大对象不应直接放入 MQ。

应使用 DB-012 的对象存储引用。

---

# 18. 可观测性与运维

## 18.1 核心指标

| 指标 | 含义 |
|---|---|
| outbox_pending_count | 待发送数量 |
| outbox_oldest_pending_age | 最老待发送消息年龄 |
| outbox_publish_failure_count | 发布失败次数 |
| outbox_dead_count | DEAD 消息数量 |
| outbox_lease_expired_count | 租约过期次数 |
| inbox_received_count | 接收消息数量 |
| inbox_processing_count | 正在处理数量 |
| inbox_retry_count | 消费重试次数 |
| inbox_dead_count | 消费死信数量 |
| message_duplicate_count | 重复消息数量 |
| message_processing_latency | 消费延迟 |
| message_publish_latency | 发布延迟 |
| aggregate_sequence_gap_count | 聚合序号缺口数量 |

## 18.2 告警

建议至少设置：

- Outbox 积压持续超过阈值。
- 最老消息年龄超过阈值。
- DEAD 数量大于零。
- Lease 过期持续增加。
- Inbox 长时间 PROCESSING。
- 消费重试率异常。
- 消息序号缺口持续存在。
- Broker 不可用。
- 消费者无法识别 Schema。
- Generation 激活通知未完成对账。

具体阈值由部署规模和 SLO 确定。

## 18.3 日志字段

统一记录：

```text
messageId
commandId
correlationId
causationId
tenantId
aggregateType
aggregateId
aggregateSequence
messageType
schemaVersion
producer
consumer
traceparent
attemptCount
```

日志中不得输出敏感 Payload 原文。

---

# 19. 数据保留与清理

## 19.1 Outbox 保留

已 PUBLISHED 的 Outbox 消息可以按照审计和故障排查要求归档。

不能在没有恢复策略的情况下立即删除。

建议区分：

- 在线保留期。
- 归档保留期。
- 删除保留期。

## 19.2 Inbox 保留

Inbox 记录承担幂等去重职责。

删除 Inbox 前必须考虑：

- Broker 最大重投时间。
- 消息可能被人工重放的时间窗口。
- 业务幂等键保留时间。
- 消息历史审计要求。

如果过早删除 Inbox，旧消息重新投递时可能再次触发业务副作用。

因此 Inbox 的保留时间必须覆盖最大重放窗口。

## 19.3 清理方式

大规模消息表建议按时间分区或分批归档。

但分区设计必须考虑：

- `message_id` 全局唯一性。
- PostgreSQL 分区表唯一约束限制。
- 幂等键跨分区去重。
- 分区删除的原子性。
- 归档数据查询需求。

不能未经验证就把当前全局唯一约束直接改成按月分区。

---

# 20. 事务边界与关键场景

## 20.1 Java 创建 Run

```text
BEGIN

INSERT platform_run
INSERT execution_manifest
INSERT platform_outbox

COMMIT
```

如果事务失败：

- Run 不存在。
- Manifest 不存在。
- Outbox 不存在。

如果事务成功：

- Relay 最终可以发送执行命令。
- 即使 Broker 暂时不可用，也不会丢失已提交命令。

## 20.2 Python 接收 Run 命令

```text
BEGIN

INSERT engine_inbox
INSERT engine_execution
INSERT engine_outbox (ExecutionAccepted)

COMMIT

ACK BROKER
```

这里的执行实例创建和 Inbox 记录在同一个本地事务中。

Worker 后续执行，不阻塞消息消费线程。

## 20.3 Python 完成 Execution

```text
BEGIN

UPDATE engine_execution
INSERT engine_event
INSERT engine_outbox (ExecutionSucceeded)

COMMIT
```

Java 后续通过 Inbox 更新平台 Run 投影。

## 20.4 Java 接收 Usage Fact

```text
BEGIN

INSERT platform_inbox
INSERT platform_usage_ledger
UPDATE platform_run_projection

COMMIT

ACK BROKER
```

其中 Usage Ledger 的唯一性和财务计算规则归 DB-008。

必须通过业务幂等键避免重复入账。

## 20.5 UNKNOWN 场景

如果外部副作用发生后响应丢失：

- Python 将执行结果记录为 UNKNOWN。
- 不应将 UNKNOWN 直接映射成 FAILED。
- 不应将 UNKNOWN 当成零 Usage。
- 不应无条件重试外部操作。
- 必须先执行外部状态查询或人工对账。
- 最终事实通过 Outbox 可靠报告给 Java。

---

# 21. Alembic 与数据库迁移

## 21.1 Java Platform

Java 使用项目既定数据库迁移机制管理 `platform_db`。

本文件不预设具体 Java 迁移编号。

迁移内容：

1. 创建 `platform_outbox`。
2. 创建 `platform_inbox`。
3. 创建基础唯一约束。
4. 创建 Relay 扫描索引。
5. 创建 Inbox 重试索引。
6. 根据租户隔离方案创建 RLS 策略。
7. 配置归档和清理策略。

## 21.2 Python AI Engine

Python 使用 Alembic 管理 `ai_engine_db`。

迁移内容：

1. 创建 `engine_outbox`。
2. 创建 `engine_inbox`。
3. 创建基础唯一约束。
4. 创建 Relay 扫描索引。
5. 创建 Inbox 重试索引。
6. 配置租户隔离策略。
7. 配置归档和清理任务。

禁止使用 SQLAlchemy `create_all()` 作为生产正式迁移方案。

## 21.3 双数据库迁移顺序

推荐：

1. 先创建接收方 Inbox。
2. 部署支持新消息 Schema 的消费者。
3. 验证消费者兼容性。
4. 创建发送方 Outbox。
5. 部署 Relay。
6. 开启生产消息。
7. 观察消息积压和消费指标。

不能先发送新 Schema 消息，再部署无法识别该消息的消费者。

---

# 22. 验收标准

| 编号 | 验收项 | 验收要求 |
|---|---|---|
| DB011-001 | 数据库隔离 | Java 与 Python 各自拥有消息表 |
| DB011-002 | Outbox | 业务数据与 Outbox 同事务提交 |
| DB011-003 | Inbox | 消息接收记录与业务处理同事务提交 |
| DB011-004 | 消息唯一性 | messageId 全局唯一 |
| DB011-005 | 幂等消费 | 重复消息不会重复产生业务副作用 |
| DB011-006 | 至少一次投递 | Broker ACK 不明确时允许重复投递 |
| DB011-007 | 不承诺 exactly-once | 不将本地幂等描述为端到端 exactly-once |
| DB011-008 | Relay 并发 | 支持多个 Relay 使用 SKIP LOCKED 抢占 |
| DB011-009 | Fencing | 过期 Relay 不能覆盖新 Relay 的状态 |
| DB011-010 | 重试 | 支持指数退避和最大尝试次数 |
| DB011-011 | 死信 | 支持 DEAD 状态和人工处理 |
| DB011-012 | 重放 | 重放保留原始因果关系和幂等语义 |
| DB011-013 | 顺序 | 支持聚合序列和乱序保护 |
| DB011-014 | Schema | 支持消息 Schema 版本管理 |
| DB011-015 | 未知消息 | 不支持的消息可隔离并告警 |
| DB011-016 | 安全 | 不保存长期密钥和授权凭据 |
| DB011-017 | Trace | 支持跨服务链路追踪 |
| DB011-018 | 运行事件边界 | DB-009 Engine Event 不与 Outbox 混用 |
| DB011-019 | RAG 边界 | DB-010 Generation 消息通过 Outbox 传递 |
| DB011-020 | Usage 边界 | Java DB-008 是唯一财务 Usage Ledger |
| DB011-021 | 文件边界 | 大文件通过 DB-012 对象引用传递 |
| DB011-022 | 消息恢复 | Broker 中断后能够恢复投递 |
| DB011-023 | 消费恢复 | 消费者崩溃后可安全重新处理 |
| DB011-024 | 清理 | Inbox 保留期覆盖消息最大重放窗口 |
| DB011-025 | 数据库迁移 | 使用正式迁移工具执行 |

---

# 23. 待明确的设计决策

以下为后续实施前需要明确的事项，不代表已经冻结。

| 编号 | 决策事项 | 待明确内容 |
|---|---|---|
| DB011-DEC-001 | MQ 产品 | Kafka、RabbitMQ 或其他消息中间件 |
| DB011-DEC-002 | Topic 规划 | 按服务、领域或消息类型划分 |
| DB011-DEC-003 | Partition Key | 聚合 ID、Run ID 或其他键 |
| DB011-DEC-004 | 消息大小限制 | 单条消息最大字节数 |
| DB011-DEC-005 | Relay 批次 | 每次抢占数量与并发数 |
| DB011-DEC-006 | Lease 时长 | Relay Lease 和续租策略 |
| DB011-DEC-007 | 重试策略 | 最大次数、退避上限、抖动 |
| DB011-DEC-008 | 死信处理 | 自动隔离与人工重放流程 |
| DB011-DEC-009 | Schema 管理 | Schema Registry 或代码仓库契约 |
| DB011-DEC-010 | Inbox 保留 | 在线保留与归档期限 |
| DB011-DEC-011 | 消息顺序 | 哪些聚合必须严格有序 |
| DB011-DEC-012 | 分区策略 | Outbox / Inbox 的时间或租户分区 |
| DB011-DEC-013 | Payload 加密 | 是否需要字段级加密 |
| DB011-DEC-014 | 消息签名 | 服务间消息完整性验证方案 |

---

# 24. 最终设计结论

DB-011 建立双后端消息可靠性机制：

1. Java 和 Python 各自维护独立 Outbox。
2. Java 和 Python 各自维护独立 Inbox。
3. 业务数据与 Outbox 在本地事务内提交。
4. Inbox、业务变更和后续 Outbox 在本地事务内提交。
5. Relay 使用短事务抢占，事务外发布消息。
6. 多 Relay 使用 `FOR UPDATE SKIP LOCKED`。
7. Fencing Token 防止过期 Relay 覆盖新状态。
8. 消息投递采用至少一次语义。
9. Inbox 使用 messageId 唯一约束实现幂等接收。
10. 聚合序列用于处理乱序和重复事件。
11. DEAD 消息支持人工处理和受控重放。
12. 消息 Schema 支持独立版本演进。
13. DB-009 的运行事件和 DB-011 的跨服务消息保持职责分离。
14. DB-010 的 Generation 激活、删除和构建结果通过消息可靠传递。
15. Java DB-008 仍是唯一 Usage 财务账本。

**文档状态：V1.0-DRAFT。**

本设计是目标数据库结构和消息通信规范，不代表消息中间件已经选型、数据库迁移已经执行、Relay 已经实现或端到端可靠性测试已经通过。