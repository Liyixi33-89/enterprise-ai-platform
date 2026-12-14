# ADR-208：Platform Task、Outbox、Inbox、Python Execution 与可靠消息投递设计

| 项目 | 内容 |
|---|---|
| ADR 编号 | ADR-208 |
| 文档名称 | Platform Task、Outbox、Inbox、Python Execution 与可靠消息投递设计 |
| 所属项目 | 企业级 AI Agent / RAG Platform |
| 架构基线 | V2.0-DUAL |
| 文档治理版本 | V3.0 |
| 决策状态 | `CONFIRMED`（架构原则） |
| 文档状态 | `DRAFT` |
| 实现状态 | `NOT_VERIFIED` |
| 验收状态 | `NOT_ACCEPTED` |
| ADR 生命周期 | `OPEN` |

本 ADR 承接 ADR-206/207，确定 Java Platform 与 Python AI Engine 之间的任务派发、消息投递、执行回传和故障恢复边界。

> **必须保留的既有设计**：Python AI Engine 的 Outbox 采用成熟五态设计（`PENDING/PUBLISHING/PUBLISHED/FAILED/SKIPPED` + Relay 租约抢占 + 事件类型命名契约），本 ADR 不重新发明。Java Platform 如需 Outbox，应在自己的 `platform_db` 独立设计，不能跨数据库共用 Outbox 表。
>
> ⚠️ **设计与源码边界（2026-12-14 核查后校正）**：本 ADR 原表述为「原 DB-04 §10.5 已定义 `evt_outbox_event`，必须保留」。核查确认该 `DB-04` 指 **`distributed-job-platform` 项目的 `DJMP-DB-04`**（`03-数据库设计/04-触发记录与执行实例表.md`，46K，980 行，含 §10.5 `evt_outbox_event` 二十字段与五态状态机），**不属于本仓库**。两者技术前提不同：
>
> | 维度 | DJMP（源） | enterprise-ai-platform（目标） |
> |---|---|---|
> | 数据库 | MySQL | PostgreSQL（ADR-203） |
> | 类型 | `DATETIME(3)` / `JSON` | `timestamptz` / `jsonb` |
> | `aggregate_type` 取值 | `EXECUTION/JOB/MESSAGE/RECOVERY`（调度域） | `AGENT/RAG/WORKFLOW`（AI 执行域） |
> | 表名 | `evt_outbox_event` | `engine_outbox`（《数据字典》§3） |
>
> 因此：**沿用其设计模式，不搬其 DDL**。本仓库 Outbox 需在 `ai_engine_db` 以 PostgreSQL 重新建表，字段类型、`aggregate_type` 取值域、`topic_code` 映射均须按 AI 执行域重新设计。详见 §19.2。

### 1.1 关联决策

- ADR-201：Java Platform 与 Python AI Engine 权威职责边界
- ADR-203：PostgreSQL 双数据库、独立账号与 pgvector 数据隔离
- ADR-204：浏览器只访问 Java Platform API
- ADR-205：Manifest 配置快照与 Hash 绑定
- ADR-206：服务身份与 Delegation 授权
- ADR-207：Approval 审批状态机与一次性消费
- ADR-209：Provider Key 密钥托管与运行期访问控制
- ADR-210：RAG ACL 权限过滤
- ADR-211：Workflow DAG 执行设计
- ADR-212：Run API 与 SSE 设计

## 2. 背景与需要解决的问题

平台存在两套独立运行环境：

- Java Platform：负责用户请求、任务创建、任务调度、授权、状态管理。
- Python AI Engine：负责实际 AI Runtime 执行，包括模型调用、RAG、Agent、Tool 和 Workflow。

两者通过内部 API 或消息系统协作。

由于两个系统拥有独立数据库，无法通过一个数据库事务同时保证：

1. Java Task 创建成功。
2. 消息成功投递。
3. Python Execution 创建成功。
4. Python 执行结果可靠回传。
5. Java Run 与 Task 状态及时更新。

典型故障包括：

- Java 创建任务成功，但发布消息失败。
- 消息发布成功，但 Relay 未能记录发送成功。
- Broker 重复投递同一条消息。
- Python 收到重复命令，创建了多个 Execution。
- Python 执行成功，但回传事件失败。
- Java 已消费事件，但状态更新后进程崩溃。
- Worker 租约过期，旧 Worker 仍然继续写入。
- 外部 Tool 已执行成功，但 Python 没有收到结果。

因此，不能把可靠性建立在单次消息发送成功的假设上。

## 3. 核心架构决策

### 3.1 三种业务实体必须分离

| 实体 | 权威系统 | 核心职责 |
|---|---|---|
| Run | Java Platform | 用户可见的一次运行请求及其生命周期 |
| Platform Task | Java Platform | 平台侧任务调度、派发与任务级状态 |
| Execution | Python AI Engine | AI Runtime 的实际执行实例 |

三者不是同一个概念，也不能直接用一个 `status` 字段统一表达。

**Run ≠ Platform Task ≠ Execution。**

### 3.2 权威职责

**Java Platform 负责：**

- Run 创建及用户可见状态。
- Platform Task 创建与调度。
- 命令生成与派发。
- Task 级重试策略。
- Outbox 事件持久化。
- Python 执行结果消费。
- Run、Task 状态投影。
- 用户取消请求及授权检查。

**Python AI Engine 负责：**

- Execution 创建与实际执行。
- Step、Checkpoint、Runtime 状态。
- 模型调用及 Tool 执行事实。
- Execution 级运行错误。
- 执行过程事件产生。
- Python Outbox 事件持久化。
- Worker 租约及执行恢复。

任何一方都不得直接访问另一方的业务数据库。

### 3.3 数据库隔离

| 数据库 | 归属 | 允许操作 |
|---|---|---|
| `platform_db` | Java Platform | Java 自身业务数据 |
| `ai_engine_db` | Python AI Engine | Python 自身业务数据 |

禁止：

- 跨数据库 JOIN。
- 跨数据库外键。
- 两个服务共同维护一张业务表。
- Java 直接查询 Python Execution 表。
- Python 直接更新 Java Task 表。
- 通过共享数据库事务伪造跨服务原子性。

## 4. 三种实体之间的关系

```text
Run（Java Platform · 用户级运行资源）
  └── 创建与调度
        ↓
Platform Task（Java Platform · 派发与任务级状态）
  └── Command · Broker · Inbox
        ↓
Execution（Python AI Engine · 实际执行实例）
```

以下关系暂不冻结：

| 关系 | 当前建议 | 状态 |
|---|---|---|
| Run → Task | 一个 Run 可以关联一个或多个 Task | 待确认 |
| Task → Execution | 一个 Task 可以有多个执行尝试，但必须经过明确重试策略 | 待确认 |
| Execution → Task | 一个 Execution 必须绑定唯一 Task | 建议确认 |
| Execution → Run | 通过关联关系绑定 Run 上下文 | 建议确认 |

不能仅因为消息重复投递，就创建新的 Execution。**消息重复投递和业务执行重试是两种不同操作。**

## 5. Task 状态机

以下是建议状态词汇，最终必须与现有 DB 文档及 API 契约进行字段级核对。

### 5.1 Platform Task 状态

| 状态 | 含义 |
|---|---|
| `CREATED` | Task 已创建 |
| `READY` | 等待派发 |
| `DISPATCHING` | 正在派发 |
| `DISPATCHED` | 已完成消息派发 |
| `RUNNING` | Python 已开始执行 |
| `WAITING_APPROVAL` | 等待审批 |
| `RETRY_WAIT` | 等待业务重试 |
| `SUCCEEDED` | Task 执行成功 |
| `FAILED` | Task 执行失败 |
| `CANCEL_REQUESTED` | 已请求取消 |
| `CANCELLED` | 已确认取消 |
| `UNKNOWN` | 结果无法确定 |
| `DEAD_LETTER` | 超出自动恢复策略，进入死信处理 |

`DISPATCHED` 仅表示派发流程达到相应确认点，不代表 Python 一定已经开始执行。

### 5.2 Python Execution 状态

| 状态 | 含义 |
|---|---|
| `CREATED` | Execution 已创建 |
| `QUEUED` | 等待 Worker |
| `RUNNING` | 正在执行 |
| `WAITING_APPROVAL` | 等待审批 |
| `SUCCEEDED` | 执行成功 |
| `FAILED` | 执行失败 |
| `CANCEL_REQUESTED` | 收到取消请求 |
| `CANCELLED` | 执行已取消 |
| `UNKNOWN` | 执行结果无法确定 |

### 5.3 必须区分三种状态

1. Task 业务状态。
2. Execution 运行状态。
3. 消息投递状态。

消息发送成功不代表 Execution 成功；Execution 成功也不代表 Java 已经消费结果事件。

### 5.4 UNKNOWN 的语义

`UNKNOWN` 不能直接等同于 `FAILED`，更不能等同于零执行、零费用。例如：

- Python 请求外部 Tool。
- 外部系统执行了写操作。
- Python 在收到响应前崩溃。
- 无法确认外部操作是否成功。

此时必须进入结果核查或对账流程，禁止盲目重新执行写操作。

## 6. Outbox 架构

### 6.1 既有 Python Outbox 设计模式必须保留

> 命名澄清：下文的 `evt_outbox_event` 是 **`distributed-job-platform` 项目（DJMP-DB-04 §10.5）** 的表名，不是本仓库的表名。本仓库对应表在《数据字典》中登记为 `engine_outbox`。

DJMP-DB-04 §10.5 定义了一套成熟的 Outbox 设计，其**模式**包括：

- 20 个字段（含 `claimed_by`、`lease_until`、`retry_count`、`next_retry_at`、`last_error_code`）。
- 五状态状态机（`PENDING` / `PUBLISHING` / `PUBLISHED` / `FAILED` / `SKIPPED`）。
- 多 Relay 条件抢占机制。
- 租约过期回收。
- 事件类型命名契约（`<聚合类型>_<动作>`，跨域唯一）。
- `topic_code` 落点约束。

**保留的是这套模式，不是它的 DDL。** 移植到本仓库时必须重新裁定：

| 项 | DJMP 原值 | 本仓库需重新设计 |
|---|---|---|
| 数据库 | MySQL | PostgreSQL（`jsonb` 替 `JSON`，`timestamptz` 替 `DATETIME(3)`） |
| `aggregate_type` | `EXECUTION/JOB/MESSAGE/RECOVERY` | AI 执行域取值，如 `AGENT/RAG/WORKFLOW/DOCUMENT` |
| `event_type` | `EXECUTION_*` / `MESSAGE_*` 等调度语义 | AI 执行语义，须与 ADR-208 §15 消息清单对齐 |
| `topic_code` | 对应 DJMP `msg_topic` | 本仓库无该表，需另行定义主题注册 |

本 ADR 的工作是建立**本仓库**的跨服务可靠投递规范，并检查其与既有成熟模式的一致性，而不是推翻或照搬。

### 6.2 Java Platform Outbox

Java Platform 如采用事务消息模式，需要在 `platform_db` 中独立设计 Outbox。建议逻辑名称：`platform_outbox_event`。

> 这是建议名称，不代表数据库表已经建立或 DDL 已经冻结。当前《数据字典》中实际登记为 `platform_outbox`，命名待统一。

Java 在一个本地数据库事务中完成：

1. 创建或更新 Run。
2. 创建或更新 Platform Task。
3. 插入 Outbox 事件。
4. 提交事务。

这样可以保证：业务状态变化与待发送消息同时持久化。

### 6.3 Outbox 投递流程

1. **业务事务提交** — Task 状态与 Outbox 记录在同一数据库事务中提交。
2. **Relay 抢占事件** — 多个 Relay 通过租约机制竞争待发送事件。
3. **发布消息** — Relay 将事件发送到 Broker。
4. **记录发送结果** — 成功后更新 Outbox 状态；失败时按重试策略处理。
5. **消费者去重** — 接收端通过 Inbox 识别重复消息。

### 6.4 Relay 租约与并发控制

Relay 应具备：原子抢占、租约过期回收、租约持有者标识、Fencing Token 或等效防陈旧写入机制、发送失败重试、指数退避与随机抖动、最大重试次数、死信处理、可观测的积压指标。

必须处理以下场景：

| 故障场景 | 处理方式 |
|---|---|
| 抢占前崩溃 | 其他 Relay 正常抢占 |
| 抢占后、发布前崩溃 | 租约过期后重新抢占 |
| 发布成功、更新状态前崩溃 | 可能重复投递，由 Inbox 去重 |
| 发布失败 | 按策略重试 |
| 旧 Relay 租约失效后继续写入 | 使用 Fencing Token 拒绝陈旧更新 |

## 7. Inbox 消费设计

### 7.1 Inbox 的职责

Inbox 负责识别和处理重复消息。建议唯一约束：`(consumer_name, message_id)`。

其中 `consumer_name` 为消费者身份，`message_id` 为消息唯一标识。同一个消费者重复收到同一个消息时，不能重复执行对应的业务状态变更。

> 当前《数据字典》中 `engine_inbox` 使用 `UK tenant,command,producer`，`platform_inbox` 使用 `UK tenant,event,producer`。与本文 `(consumer_name, message_id)` 表述**语义等价但字段命名不同**，需在 DDL 评审时统一（见 `BLOCK-ADR208-004/005`）。

### 7.2 Inbox 事务边界

```text
BEGIN;

1. 插入 Inbox 消费记录
2. 检查 message_id 是否已消费
3. 校验消息版本和业务上下文
4. 执行本地业务状态变更
5. 必要时写入本地 Outbox
6. 更新 Inbox 处理结果

COMMIT;
```

如果 Inbox 插入与业务状态变更能够处于同一个本地事务，就可以避免：

- Inbox 显示已消费，但业务状态没有更新。
- 业务状态已更新，但 Inbox 没有记录。

如果后续操作涉及外部系统，必须再通过本地 Outbox 或其他可恢复机制处理，不能假设外部操作也包含在该事务中。

### 7.3 去重不等于业务校验

即使消息没有重复，也必须校验：Tenant 是否匹配、Run 是否存在、Task 是否存在、Manifest Hash 是否一致、Delegation 是否有效、命令是否仍然有效、当前状态是否允许执行。

Inbox 不能代替授权和业务校验。

## 8. 消息契约设计

### 8.1 Command 与 Event 的区别

| 类型 | 语义 | 示例 |
|---|---|---|
| Command | 要求接收方执行动作 | `ExecutionStartCommand` |
| Event | 表示某个事实已经发生 | `ExecutionSucceededEvent` |

Command 不代表目标动作已经发生；Event 必须表示已经发生的事实，不能提前发布成功事件。

### 8.2 标准消息信封

```json
{
  "message_id": "msg_xxx",
  "event_id": "evt_xxx",
  "message_type": "COMMAND",
  "event_type": "ExecutionStartCommand",
  "schema_version": "1.0",
  "producer": "java-platform",
  "tenant_id": "tenant_xxx",
  "aggregate_type": "PLATFORM_TASK",
  "aggregate_id": "task_xxx",
  "aggregate_version": 1,
  "occurred_at": "2026-12-14T09:00:00Z",
  "correlation_id": "run_xxx",
  "causation_id": "evt_previous",
  "trace_id": "trace_xxx",
  "payload": {}
}
```

- `message_id`：消息实例唯一标识。
- `event_id`：业务事件唯一标识；命令也可以有独立的业务命令 ID。
- `schema_version`：契约版本。
- `aggregate_version`：业务聚合版本。
- `correlation_id`：关联同一业务流程。
- `causation_id`：标记触发当前消息的上游消息。
- `trace_id`：分布式链路追踪。

最终 Envelope 必须统一 Command 与 Event 的字段语义，避免强制把命令伪装成事件。

> 现有《API契约》§7 已定义 Envelope：`schemaVersion/eventId/commandId?/producer/type/tenantId/runId?/aggregateVersion/manifestHash/occurredAt/traceparent/payloadRef`。本 ADR 增加了 `message_id`、`correlation_id`、`causation_id`、`trace_id` 等字段，**两者需在契约冻结时合并为一套**，不得并存两套 Envelope。

### 8.3 消息内容安全要求

禁止在消息中直接携带：Provider API Key、用户密码、原始访问令牌、不必要的个人敏感信息、不受控的大型文档正文、未脱敏的敏感模型输入输出。

消息只传递必要的资源标识、授权上下文引用、版本信息和执行参数。

## 9. Java 到 Python 的任务派发流程

```text
① Java Platform      创建 Run、Task，生成派发命令
② Java Outbox        与 Task 业务状态在同一事务中提交
③ Relay / Broker     至少一次投递，允许重复消息
④ Python Inbox       去重、校验 Tenant、Manifest、Delegation
⑤ Python Execution   创建 Execution，执行 Agent / RAG / Workflow
⑥ Python Outbox      写入 Execution 状态变化事件
⑦ Java Inbox         消费事件并更新 Task、Run 状态投影
```

以上是逻辑流程，不意味着所有状态都必须通过 Broker 同步。内部 API 可以用于必要的同步授权或查询，但不能绕过数据库权威边界。

## 10. 重复投递与业务重试

这是本 ADR 最重要的可靠性边界之一。

### 10.1 消息重复投递

```text
message_id = msg_001

第一次投递：
Python Inbox 接收
Execution 创建成功
Inbox 提交成功

第二次投递：
Python Inbox 发现 msg_001 已处理
返回原处理结果
不创建新的 Execution
```

重复投递不应产生新的业务执行。

### 10.2 Execution 业务重试

业务重试必须独立于消息重投。建议每次新执行尝试具备独立的：`execution_id`、`attempt_no`、`command_id`、`retry_reason`、`parent_execution_id`（如适用）。

是否允许新建 Execution，需要由 Java Platform 的重试策略明确决定。不能因为 Broker 再次发送同一个 Command，就自动创建一个新 Execution。

### 10.3 Approval 与重试的关系

结合 ADR-207：

- Approval 被消费后，不允许随意重置。
- 原 Execution 的消息重投不能重复消费 Approval。
- 新建执行尝试不能默认复用已经消费的一次性 Approval。
- 如果无法证明先前执行没有产生外部副作用，必须先核查。
- 需要新的授权时，应创建新的 Approval。

**不能通过重新派发消息绕过审批。**

## 11. Python 到 Java 的执行结果回传

Python AI Engine 在自己的数据库事务中：

1. 更新 Execution 状态。
2. 写入执行事实。
3. 写入 Outbox 事件。
4. 提交事务。

随后 Relay 发布 Execution 事件。

Java 收到后：

1. 通过 Inbox 去重。
2. 校验事件来源、Tenant、Task 和 Execution 关联。
3. 校验聚合版本。
4. 更新 Task 状态。
5. 更新 Run 状态投影。
6. 必要时写入后续 Outbox。

必须注意：**Python 的 Execution 是实际执行事实的权威来源，Java 的 Task 和 Run 是平台侧状态及用户可见投影。** 不能让 Java 的状态投影覆盖 Python 的执行事实。

## 12. 取消、超时与并发竞争

### 12.1 取消是 Command，不是事实

Java 发出取消命令，仅表示用户或系统提出了取消请求。Python 收到后，需要检查执行状态并尝试取消。最终结果可能是：`CANCELLED`、`SUCCEEDED`、`FAILED`、`UNKNOWN`。

例如用户取消时，外部 Tool 已经执行完成，Python 才收到取消请求。此时不能简单地把成功事实改写为取消成功。

### 12.2 完成与取消并发

```text
Execution RUNNING
    ├── 收到取消请求
    └── 外部操作已经成功

最终必须根据可验证的执行事实决定状态，
不能由最后到达的消息简单覆盖。
```

### 12.3 超时

必须区分：消息投递超时、Task 调度超时、Worker 心跳超时、Execution 执行超时、外部 Provider 请求超时、用户等待超时。不同超时具有不同的恢复策略。

### 12.4 Worker 租约与 Fencing Token

```text
Worker A 获得租约 Token = 100
Worker A 长时间停顿
租约过期
Worker B 获得租约 Token = 101

Worker A 恢复
尝试使用 Token = 100 写入

系统拒绝旧 Token 的写入
```

不能只依靠心跳来保证 Worker 唯一性。

## 13. 故障恢复策略

| 故障 | 恢复策略 | 是否允许直接重试 |
|---|---|---|
| Java 发布消息失败 | Relay 重试 | 允许 |
| Broker 暂时不可用 | Outbox 保留，恢复后重投 | 允许 |
| 消息重复投递 | Inbox 去重 | 不创建新 Execution |
| Python 收到命令后崩溃 | Inbox 与 Execution 事务恢复 | 视持久化状态 |
| Python 执行中 Worker 崩溃 | 检查租约、Checkpoint 与副作用 | 不一定 |
| Python 执行成功但事件未发布 | Python Outbox 重投 | 允许 |
| Java 收到重复执行事件 | Inbox 去重 | 不重复更新 |
| 外部写操作结果未知 | 对账、查询或人工核查 | **禁止盲目重试** |
| 旧 Worker 恢复写入 | Fencing Token 拒绝 | 禁止 |
| 取消与完成同时发生 | 根据权威执行事实裁决 | 不直接覆盖 |

### 13.1 服务不可用

**Java Platform 不可用：**

- Python 不得自行生成新的平台授权。
- 已获得的 Delegation 必须按照其有效期与权限约束使用。
- 超过授权有效期时，不得继续执行需要授权的操作。
- 结果事件可以暂存在 Python Outbox。

**Python AI Engine 不可用：**

- Java 保留 Task 和 Outbox。
- 不得把消息发布成功当作 Python 执行成功。
- Python 恢复后继续消费未完成命令。
- Java 根据 Execution 事件更新状态。

## 14. 数据模型职责建议

以下是逻辑模型建议，不是已冻结 DDL。

| 逻辑实体 | 所属数据库 | 作用 | 本仓库现状 |
|---|---|---|---|
| `platform_run` | platform_db | Run 资源 | 未单列，见 `platform_task` |
| `platform_task` | platform_db | Task 资源 | 已在数据字典登记 |
| `platform_outbox_event` | platform_db | Java 派发事件 | 实际登记名 `platform_outbox` |
| `platform_inbox_message` | platform_db | 消费 Python 事件 | 实际登记名 `platform_inbox` |
| `platform_task_attempt` | platform_db | Task 尝试记录，待确认 | **未登记** |
| `evt_outbox_event`（DJMP 名）/ `engine_outbox`（本库名） | ai_engine_db | Python Outbox；沿用 DJMP-DB-04 §10.5 模式，PG 重新建表 | 本库登记名 `engine_outbox` |
| `engine_inbox_message` | ai_engine_db | 消费 Java 命令 | 实际登记名 `engine_inbox` |
| `engine_execution` | ai_engine_db | Execution | 已登记 |
| `engine_execution_step` | ai_engine_db | Execution Step | 实际登记名 `engine_step` |
| `engine_execution_checkpoint` | ai_engine_db | Checkpoint | 实际登记名 `engine_checkpoint` |

### 14.1 数据模型尚未冻结

尤其需要进一步审查：Task 与 Execution 的关联基数、Attempt 表是否必要、Inbox 的状态字段及唯一约束、Outbox 五状态与 Relay 租约字段、聚合版本字段、消息保留与归档策略、死信重放的数据模型。

不能直接把上述建议表名写入生产 DDL。

## 15. API 与消息契约

建议内部接口：

| 接口 | 用途 |
|---|---|
| `POST /internal/v1/tasks/dispatch` | 任务派发入口，是否保留待 API 评审 |
| `POST /internal/v1/executions` | Python Execution 创建入口，需与命令消费模式统一 |
| `GET /internal/v1/executions/{executionId}` | 查询 Execution |
| `POST /internal/v1/executions/{executionId}/cancel` | 请求取消 Execution |

建议消息类型：

| 方向 | 消息 |
|---|---|
| Java → Python | `ExecutionStartCommand` |
| Java → Python | `ExecutionCancelCommand` |
| Java → Python | `ExecutionResumeCommand` |
| Python → Java | `ExecutionCreatedEvent` |
| Python → Java | `ExecutionStartedEvent` |
| Python → Java | `ExecutionWaitingApprovalEvent` |
| Python → Java | `ExecutionSucceededEvent` |
| Python → Java | `ExecutionFailedEvent` |
| Python → Java | `ExecutionCancelledEvent` |
| Python → Java | `ExecutionUnknownEvent` |

消息名称为建议契约，最终必须与现有事件类型清单核对，避免重复命名或语义冲突。

> 现有《API契约》§7 登记的命令为 `ExecuteRun/CancelRun/ResumeRun/ProcessDocument/DeleteDocument/ActivateGeneration/Evaluate`，事件为 `RunStatusChanged/UsageMeasured/DocumentReady/DocumentDeleted/EvaluationFinished`。与本 ADR 的 `Execution*` 命名族**并存且更细**，需在契约冻结时合并，不得两套并用。

## 16. 可观测性要求

所有跨服务链路至少应关联以下标识：

| 字段 | 用途 |
|---|---|
| `tenant_id` | 租户隔离 |
| `run_id` | 运行请求关联 |
| `platform_task_id` | 平台任务关联 |
| `execution_id` | 实际执行关联 |
| `attempt_no` | 业务尝试次数 |
| `message_id` | 消息去重 |
| `event_id` | 事件追踪 |
| `trace_id` | 分布式链路追踪 |
| `correlation_id` | 业务流程关联 |
| `manifest_hash` | 配置版本核验 |
| `lease_token` | Worker / Relay 租约控制 |

建议监控指标：Outbox 待发送数量、Outbox 最老未发送事件年龄、Relay 抢占失败次数、消息投递重试次数、Inbox 重复消息数量、Inbox 消费失败数量、Execution 创建失败数量、Worker 租约过期次数、Execution UNKNOWN 数量、死信积压数量、Task 与 Execution 状态不一致数量。

告警不能只监控 Broker 是否存活，还要监控业务消息是否持续积压。

## 17. 安全约束

1. 内部消息不能代替服务身份认证。
2. 消息不能代替 Delegation 授权。
3. 接收方必须校验 Tenant。
4. 接收方必须校验 Manifest Hash。
5. 接收方必须校验命令有效性。
6. 过期命令不能直接执行。
7. 不可信消息不能触发任意 Tool。
8. 消息内容不能携带 Provider Key。
9. 重放消息不能绕过 Approval 消费规则。
10. 死信人工重放必须保留审计记录。

## 18. 验收标准

以下为验收测试清单，目前不代表测试已经执行。

| 编号 | 验收场景 | 预期结果 |
|---|---|---|
| AT-208-001 | Java 事务提交后 Relay 崩溃 | 事件可恢复发送 |
| AT-208-002 | 消息发布成功但 Outbox 未更新 | 允许重复投递，Inbox 去重 |
| AT-208-003 | 同一消息投递两次 | 不创建重复 Execution |
| AT-208-004 | Python Inbox 与 Execution 创建事务失败 | 不产生半完成消费 |
| AT-208-005 | Python 执行成功但事件发布失败 | Outbox 恢复发布 |
| AT-208-006 | Java 重复消费执行成功事件 | 不重复产生业务效果 |
| AT-208-007 | Worker 租约过期后旧 Worker 写入 | Fencing Token 拒绝 |
| AT-208-008 | 取消与执行成功并发 | 最终状态符合权威事实 |
| AT-208-009 | 外部 Tool 结果未知 | 进入 UNKNOWN，不盲目重试 |
| AT-208-010 | 跨租户消息 | 拒绝处理并记录审计 |
| AT-208-011 | Manifest Hash 不匹配 | 拒绝执行 |
| AT-208-012 | Approval 已消费后重新执行 | 不允许复用一次性审批 |
| AT-208-013 | Broker 长时间不可用 | Outbox 保留，恢复后可继续投递 |
| AT-208-014 | 死信重放 | 保留原消息身份与重放审计 |
| AT-208-015 | 聚合版本冲突 | 拒绝陈旧状态覆盖 |

## 19. 文档追踪与待处理问题

当前没有实际代码、DDL、测试报告和验收证据支持关闭以下问题，因此全部保持 `OPEN`。

| 问题编号 | 待处理事项 | 关闭条件 |
|---|---|---|
| BLOCK-ADR208-001 | Run、Task、Execution 基数 | 业务模型及关联约束确认 |
| BLOCK-ADR208-002 | Java Outbox 是否已有实现 | 核对 DB 文档与代码 |
| BLOCK-ADR208-003 | Python Outbox 在 PG 落地一致性 | 按 DJMP §10.5 模式完成 `engine_outbox` DDL 并验证五态/租约/事件契约 |
| BLOCK-ADR208-004 | Python Inbox 结构 | 完成 DDL 与唯一约束评审 |
| BLOCK-ADR208-005 | Java Inbox 结构 | 完成 DDL 与唯一约束评审 |
| BLOCK-ADR208-006 | Task 状态机 | 对照现有 PRD、DB、API |
| BLOCK-ADR208-007 | Execution 状态机 | 对照现有 Runtime 设计 |
| BLOCK-ADR208-008 | Command/Event 契约 | 完成字段级契约评审 |
| BLOCK-ADR208-009 | Relay 租约及 Fencing | 完成并发测试 |
| BLOCK-ADR208-010 | Worker 租约及 Fencing | 完成故障恢复测试 |
| BLOCK-ADR208-011 | 重试与 Approval 联动 | 完成 ADR-207 交叉评审 |
| BLOCK-ADR208-012 | UNKNOWN 对账机制 | 完成外部副作用核查流程 |
| BLOCK-ADR208-013 | 死信及人工重放 | 完成权限、审计及恢复流程 |
| BLOCK-ADR208-014 | 消息保留与归档 | 完成数据生命周期设计 |
| BLOCK-ADR208-015 | 完整 DDL 与代码验证 | 完成数据库及代码审查 |

### 19.1 影响文档

需要同步核对：ADR-201（权威职责边界）、ADR-203（数据库隔离）、ADR-205（Manifest Hash）、ADR-206（Delegation）、ADR-207（Approval）、ADR-209（Provider Key）、ADR-211（Workflow）、ADR-212（Run API / SSE）、DB-01 至 DB-09（数据库设计）、对应 PRD/API 契约/事件契约/部署文档。

特别是 DJMP-DB-04 §10.5（外部项目 `distributed-job-platform`），应作为**设计模式参考**，不是本仓库既有表基线，也不能在文档重构中当作本仓库文件引用。

### 19.2 建档时核实的实际差异（2026-12-14）

建档时逐项核对本仓库，发现以下与本文所述的差异，**均登记在案、未擅自修改**：

| 项目 | 本文所述 | 本仓库实际 | 归入 |
|---|---|---|---|
| DB-04 归属 | 视为本仓库既有文档 | 实为 **DJMP-DB-04**（`distributed-job-platform`，MySQL 调度域） | BLOCK-ADR208-003 |
| Python Outbox 表名 | `evt_outbox_event` | `engine_outbox`（数据字典 §3） | BLOCK-ADR208-003 |
| Python Inbox 表名 | `engine_inbox_message`，唯一约束 `(consumer_name, message_id)` | `engine_inbox`，`UK tenant,command,producer` | BLOCK-ADR208-004 |
| Java Outbox 表名 | `platform_outbox_event` | `platform_outbox` | BLOCK-ADR208-002 |
| Java Inbox 表名 | `platform_inbox_message` | `platform_inbox`，`UK tenant,event,producer` | BLOCK-ADR208-005 |
| Task 尝试表 | `platform_task_attempt`（待确认） | **不存在** | BLOCK-ADR208-001 |
| 消息 Envelope | 本文 §8.2 字段集 | 《API契约》§7 另一套字段集 | BLOCK-ADR208-008 |
| 消息类型 | 本文 §15 共 10 种 | 《API契约》§7 共 12 种，粒度不同 | BLOCK-ADR208-008 |

处理原则：

1. **DB-04 不是本仓库文档**，属跨项目引用。§6.1 已改为「沿用 DJMP 的设计模式，在 PG 重新实现」，不是「保留既有表」。
2. 表名差异属命名未收敛，DDL 冻结时必须统一为一套，不允许长期并存。
3. `BLOCK-ADR208-003` 的关闭条件相应改为：**在 `ai_engine_db` 完成 PG 版 Outbox DDL，并按 DJMP §10.5 模式逐项验证五态转换、租约抢占、事件类型契约。**

### 19.3 未建档 ADR 对本 ADR 的影响

ADR-208 §1.1 关联的 204/205/209/210/211/212 全部尚未建档（核查见 [文档依赖完整性核查报告](../../00-项目治理/文档依赖完整性核查报告.md)）。其中：

- **ADR-205（Manifest）缺失** → 本 ADR §8.3、§17-4 的 `manifest_hash` 校验缺少上游定义，只能按《系统架构设计》§3 摘要执行。
- **ADR-212（Run API/SSE）缺失** → §12 取消语义与 §15 状态查询接口的上游契约未定。
- **ADR-211（Workflow）缺失** → §15 中 Workflow 类执行的 `ExecutionStartCommand` 载荷边界未定。

这些不阻塞本 ADR 的架构原则，但阻塞其字段级冻结。

## 20. 最终决策摘要

本 ADR 确立以下架构原则：

1. Run、Platform Task、Python Execution 三者分离。
2. Java Platform 管理 Task，Python AI Engine 管理 Execution。
3. 两个系统使用独立数据库。
4. Java 和 Python 各自维护本地事务及 Outbox / Inbox。
5. 可靠投递采用至少一次语义。
6. Inbox 通过稳定消息标识实现幂等消费。
7. **不宣称端到端 Exactly Once。**
8. 消息重投不等于业务重试。
9. 外部副作用结果未知时进入 `UNKNOWN`。
10. Worker 和 Relay 必须防止租约过期后的陈旧写入。
11. Approval、Delegation 和 Manifest 校验不能被消息机制绕过。
12. 既有 Python Outbox 设计模式（DJMP-DB-04 §10.5）必须保留其模式语义并进行跨库移植一致性核查。

**状态汇总：**

| 维度 | 状态 |
|---|---|
| 架构原则 | `CONFIRMED` |
| 文档内容 | `DRAFT` |
| 数据库设计 | `NOT_VERIFIED` |
| 代码实现 | `NOT_VERIFIED` |
| 测试验证 | `NOT_VERIFIED` |
| 业务验收 | `NOT_ACCEPTED` |
| ADR 生命周期 | `OPEN` |

### 决策历史

| 时间 | 变更 |
|---|---|
| V2.0-DUAL 阶段 | 确认 Java/Python 职责分离与至少一次投递原则 |
| 2026-12-14 | 形成 ADR-208 初稿，明确三实体分离、Outbox/Inbox、重投≠重试、UNKNOWN 与 Fencing |
| 2026-12-14 | 文档入库建档；整理渲染残留（状态图转代码块），内容未增删；新增 §19.2 记录本仓库实际差异 |
| 2026-12-14 | 依赖核查后校正：原「DB-04 §10.5 已定义 evt_outbox_event，必须保留」经核实为跨项目引用（属 distributed-job-platform / MySQL），改为「沿用 DJMP 设计模式、在 PG 重新实现」；同步修订 §6.1、§19.1、§19.2、BLOCK-ADR208-003 关闭条件与决策摘要第 12 条，新增 §19.3 |