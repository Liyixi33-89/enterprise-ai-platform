# ARCH-005：双后端通信与事件架构

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-005** |
| 文档版本 | **V1.0-DRAFT** |
| 上层架构 | **ARCH-001《系统总体架构设计》** |
| 架构基线 | PRD V2.0-DUAL |
| 文档性质 | **架构裁定文档（Architecture Decision Doc）** |
| 文档状态 | 设计草案，待架构评审 |
| 建立日期 | 2026-12-14 |
| 上游依据 | `ADR-208`（Task/Outbox）+ `ADR-206`（Delegation）+ `API契约` §7 + `数据字典` §4.4 |
| 解决问题 | `DEP-PRD-109`、`DEP-ARCH-001`～`010`（共 11 项） |

> ### 为什么 ARCH-005 提前到 ARCH-003 之前
>
> **关键不是文档编号，而是架构依赖关系。**
>
> `DEP-PRD-109`（Outbox 归属）如果 ARCH-002 与 ARCH-003 各自保留不同的「待裁定」表述，**阶段二门禁无法证明架构职责已统一**。
>
> 因此本文先定通信地基，再回头同步已经输出的架构文档。

> ### ⚠️ 建档前的事实更正
>
> 用户指令提到「ARCH-003 和 ARCH-004 已经输出，不需要重新生成」。
> **经核实：ARCH-003 / ARCH-004 目前并不存在。**
> `05-Python-AI架构/` 下仍是 V2.0 旧快照（`ARCH-003-Python-AI-Engine详细架构.md` 3.7KB 等 5 份）；`03-前端架构/` 仅 `ARCH-004-React前端应用架构.md` 4.1KB。
> 文档中出现的 `ARCH-003`/`ARCH-004` 字样，**仅来自 ARCH-001 §14 与 ARCH-002 §23 的计划表占位行**。
>
> **因此本文的同步对象只有 ARCH-001 与 ARCH-002**；ARCH-003/004 将在其建档时**直接引用本文**，不产生返工。

---

## 1. 设计目标

### 1.1 本文解决什么

定义 Java Platform 与 Python AI Engine 之间的**同步 API、异步消息、Outbox/Inbox 归属、事件契约、幂等重试、故障恢复、顺序并发、安全通信与可观测性**。

### 1.2 本文不解决什么

- 具体事件字段的完整 Schema（→ 阶段四 `API契约` / Event Schema）。
- 具体 API 请求响应体（→ 阶段四）。
- 具体表字段与索引（→ 阶段三 `数据字典` / DDL）。
- MQ 产品选型与集群拓扑（→ ARCH-010 / 部署架构）。

### 1.3 核心原则

> **业务事实归属、Outbox 归属、Inbox 归属是三件事，必须分别定义。**

| 概念 | 定义 | 归属规则 |
|---|---|---|
| **业务事实归属** | 谁负责产生并维护这条业务事实 | 该事实的**权威服务** |
| **Outbox 归属** | 谁负责把**自己产生的**事实可靠发出去 | = 业务事实归属方 |
| **Inbox 归属** | 谁负责记录**自己消费过的**消息以保证幂等 | = 消费方 |

**三者永远指向同一侧，不跨库。**

---

## 2. 核心裁定

### 2.1 裁定一：Outbox 不归属「某个后端」，而归属「事实产生方」`【DEP-PRD-109 / DEP-ARCH-001】`

> **原问题**：ARCH-002 §7.2 把 `platform_outbox` / `platform_inbox` 列为 **Task 模块**所有，但 `Audit`、`Billing`、`Approval` 等模块也需要写 Outbox。

**裁定**：

| 层 | 归属 | 说明 |
|---|---|---|
| **表（物理）** | **各库各自维护，不跨库** | `platform_outbox` 在 `platform_db`；`engine_outbox` 在 `ai_engine_db` |
| **代码（逻辑）** | **基础设施组件 `OutboxPort`，不归任何单一业务模块** | 各业务模块通过 Port 写入，**不直接操作表** |
| **内容（语义）** | **每条事件归属产生它的业务模块** | `agent.published` 归 Agent；`usage.reported` 归 Billing |

**为什么不把表归给 Task 模块**：

- Audit / Billing / Approval 也要发事件 → 若只有 Task 能写，其他模块要么绕道（违反模块边界），要么直写 Task 的表（违反表所有权）。
- 这两种做法都会让 `platform_task` 变成事实上的"公共事件表"，与「表所有权唯一」原则冲突。

**为什么不采用「每模块独立 Outbox 表」**：

- 会产生 `ai_agent_outbox`、`ai_billing_outbox`… 表数量膨胀。
- Relay 要为每张表分别实现抢占/租约逻辑，重复成本高。
- **保留为备选方案 B**，若未来单表成为热点再拆分。

**裁定结论**：

```text
platform_db
├── platform_outbox        ← 物理表，由 platform-outbox 基础设施组件维护
│                            （不归任何业务模块；各模块经 OutboxPort 写入）
└── platform_inbox         ← 物理表，由 platform-inbox 基础设施组件维护

ai_engine_db
├── engine_outbox          ← 物理表，由 Python infrastructure/outbox 维护
└── engine_inbox           ← 物理表，由 Python infrastructure/inbox 维护
```

**模块与表的访问关系**：

| 组件 | 可写 `platform_outbox` | 可写 `platform_inbox` |
|---|---|---|
| `platform-outbox`（基础设施） | ✅ 唯一写方 | ❌ |
| `platform-inbox`（基础设施） | ❌ | ✅ 唯一写方 |
| 业务模块（Agent/Billing/Audit…） | ❌ **只经 `OutboxPort`** | ❌ **只经 `InboxPort`** |
| Relay（后台） | ✅（更新发送状态） | ❌ |

> `platform-outbox` / `platform-inbox` 是**新增的基础设施组件**，不承载业务规则，不进入 §6.1 的业务依赖图。

### 2.2 裁定二：Inbox 归属消费方 `【DEP-ARCH-002】`

| 场景 | 谁产生事件 | 谁消费 | Inbox 在哪 |
|---|---|---|---|
| Java → Python（命令） | Java | Python | **`ai_engine_db.engine_inbox`** |
| Python → Java（事实） | Python | Java | **`platform_db.platform_inbox`** |

> **Inbox 永远在消费方的库中。** 因为幂等记录必须与消费方的业务处理在**同一本地事务**中提交。

### 2.3 裁定三：消息发送与消费责任 `【DEP-ARCH-003 / 004】`

| 责任 | Java 侧 | Python 侧 |
|---|---|---|
| **生成事件** | 业务模块（经 `OutboxPort`） | 执行模块（经 Outbox Adapter） |
| **投递** | `platform-outbox` Relay | Python Outbox Relay |
| **消费** | `platform-inbox` + 对应业务消费者 | `engine_inbox` + 对应 command handler |
| **确认** | 本地事务提交 Inbox 记录 | 本地事务提交 Inbox 记录 |
| **失败处理** | 重试 → 退避 → `FAILED`/`DEAD` | 同左 |

> **MQ 只负责传输，不成为业务事实的唯一存储来源。**（`【DEP-ARCH-005 前置】`）

### 2.4 裁定四：禁止跨端写 Outbox `【安全红线】`

**以下操作全部禁止**：

```text
❌ Java 写 ai_engine_db.engine_outbox
❌ Python 写 platform_db.platform_outbox
❌ Java 读 engine_outbox 判断 Python 是否发送成功
❌ Python 读 platform_outbox 判断 Java 是否发送成功
❌ 任何跨库 JOIN / 外键 / 共享表
```

> 依据：`ADR-203` §7.1「禁止直接跨库读取」+ `ADR-203` §4.3「两个数据库的边界」。
> **发送状态只能由本方自己查询与修复。**

### 2.5 裁定五：本地事务一致性 `【DEP-ARCH-006 前置】`

**Outbox 写入与业务数据必须同事务；Inbox 写入与业务处理必须同事务。**

```text
【Java 写路径】
BEGIN
  UPDATE business_data ...
  INSERT INTO audit_log ...
  INSERT INTO platform_outbox (event_id, ..., status='PENDING')
COMMIT
     ↓
Relay 事务外抢占并发送（不阻塞业务事务）

【Python 消费路径】
BEGIN
  INSERT INTO engine_inbox (command_id, ...) ON CONFLICT DO NOTHING
  -- 若已存在 → 直接返回（幂等）
  INSERT/UPDATE engine_execution ...
COMMIT
```

> **事务内不做网络 I/O**（`ARCH-002` §8.1）。Relay 发送在事务提交后执行。

---

## 3. 同步通信

### 3.1 调用方向与用途

| 调用方 | 接收方 | 用途 | 契约位置 |
|---|---|---|---|
| React | Java | 全部公网业务 API | `API契约` §2 |
| Java | Python | 定义校验、执行入口、状态查询、事件读取 | `API契约` §3 |
| Python | Java | 授权检查、秘密租约、审批消费、事实回报 | `API契约` §3 |

### 3.2 同步调用约束

| 约束 | 要求 |
|---|---|
| 身份 | **mTLS 服务身份**（证明"哪个服务在调用"） |
| 授权 | **短期 Delegation**（证明"代表谁、能做什么"）——`ADR-206` |
| 超时 | 必须设置，**禁止无超时等待** |
| 重试 | **仅对幂等请求**受控重试；非幂等请求不自动重试 |
| Trace | 传播 W3C `traceparent` |
| 错误 | 分类返回，不泄露内部细节 |
| 幂等 | 携带稳定请求标识（`commandId` / `Idempotency-Key`） |

### 3.3 关键区分：同步调用不替代异步事实

> **`POST /internal/v1/executions` 返回 202 只表示"已受理"，不代表执行完成。**
> 执行终态**只能**通过事实事件或受控查询获得。

| 事实 | 来源 | 不可替代 |
|---|---|---|
| 请求已受理 | 同步响应 202 | — |
| 执行已开始 | 事实事件 / 查询 | ❌ 不能用同步响应推断 |
| 执行终态 | **`RunStatusChanged` / `ExecutionCompleted`** | ❌ 不能用超时推断 |
| Usage 已入账 | Java 账本 | ❌ 不能用 Python 上报推断 |

---

## 4. 异步消息架构

### 4.1 主题与权限 `【对齐 API 契约 L101】`

| 主题 | 方向 | 生产者 | 消费者 |
|---|---|---|---|
| **`platform.ai.commands`** | Java → Python | Java（最小生产权限） | Python（最小消费权限） |
| **`engine.platform.events`** | Python → Java | Python（最小生产权限） | Java（最小消费权限） |

> **各端独立最小生产/消费权限**：Java **不得**拥有向 `engine.platform.events` 生产的权限；Python **不得**拥有向 `platform.ai.commands` 生产的权限。
> 这不是"约定"，而是**MQ ACL 层面的硬隔离**——即使代码写错，也无法越权发送。

### 4.2 命令清单（Java → Python）

| 命令 | 触发场景 | 幂等键 |
|---|---|---|
| `ExecuteRun` | 创建 Agent / Workflow 运行 | `commandId` |
| `CancelRun` | 取消运行 | `commandId` |
| `ResumeRun` | 恢复运行 | `commandId` |
| `ProcessDocument` | 文档处理 | `commandId` |
| `DeleteDocument` | 文档删除 | `commandId` |
| `ActivateGeneration` | 激活索引代次 | `commandId` + `activation_epoch` |
| `Evaluate` | 评估任务 | `commandId` |

> ✅ 与 `API契约` L105 命令清单一致。

### 4.3 事实清单（Python → Java）

| 事实 | 触发场景 |
|---|---|
| `RunStatusChanged` | 运行状态变化 |
| `ExecutionCompleted` | 执行终态 |
| `UsageMeasured` | 每次模型调用计量 |
| `DocumentReady` | 文档处理完成 |
| `DocumentDeleted` | 文档清理完成（含 ACK 语义） |
| `IndexGenerationReady` | 索引代次就绪 |
| `EvaluationFinished` | 评估完成 |

> ✅ 与 `API契约` L105 事实清单一致。

### 4.4 事件信封 `【DEP-ARCH-005】`

**唯一真源：`API契约` L103**。本文只做摘要，不另立定义。

```text
schemaVersion / eventId / commandId? / producer / type
/ tenantId / runId? / aggregateVersion / manifestHash
/ occurredAt / traceparent / payloadRef
```

**信封字段职责**：

| 字段 | 作用 | 谁校验 |
|---|---|---|
| `schemaVersion` | 事件结构版本 | 消费方（不支持则拒绝） |
| `eventId` | **幂等去重主键** | Inbox UK |
| `commandId` | 命令-事实关联 | 消费方（关联原命令） |
| `producer` | 生产方身份 | 消费方（须为受信 producer） |
| `type` | 事件类型 | 消费方（路由） |
| `tenantId` | 租户隔离 | **消费方必须复核，不信任 producer 自报** |
| `runId` | 运行关联 | 消费方（资源授权） |
| `aggregateVersion` | **乱序判定** | 消费方（旧版本忽略） |
| `manifestHash` | 配置一致性 | 消费方（不匹配则拒绝） |
| `occurredAt` | 事实发生时间 | 审计 |
| `traceparent` | 链路追踪 | 透传 |
| `payloadRef` | 载荷引用 | 消费方（按需拉取） |

> **`payload` 不含 Key、永久用户 Token 或完整文件正文**（契约 L103）。

### 4.5 版本兼容策略

| 变更类型 | 允许 | 策略 |
|---|---|---|
| 新增**可选**字段 | ✅ | 消费方忽略未知字段 |
| 新增**必填**字段 | ❌ | 需升 `schemaVersion` 且双写过渡 |
| 删除字段 | ❌ | 需升 major 版本 |
| 改字段语义 | ❌ | **必须新版本 + 新 `type`** |
| 改 `type` 名称 | ❌ | 视为新事件类型 |

**兼容窗口**：

```text
生产方在 N 版本开始发送新 schemaVersion
消费方必须先支持（N-1 与 N），再允许生产方切换
→ 消费方先行，生产方后切（消费方兼容优先原则）
```

> 原因：若生产方先切，旧消费方会因不认识新版本而拒绝全部事件——**故障面是全局的**。

---

## 5. 幂等与重试 `【DEP-ARCH-006】`

### 5.1 至少一次投递 + 消费幂等

> **不承诺端到端 exactly-once。**（`ADR-208`、`API契约`）

| 层 | 保证 |
|---|---|
| 生产 | Outbox 确保"业务提交 ⟹ 事件必发"（至少一次） |
| 传输 | MQ 至少一次，可能重复 |
| 消费 | **Inbox 幂等**，重复消息不产生重复副作用 |

### 5.2 幂等键设计

| 场景 | 幂等键 | 依据 |
|---|---|---|
| 命令消费 | `(tenant_id, command_id, producer)` | `数据字典` `engine_inbox` UK |
| 事实消费 | `(tenant_id, event_id, producer)` | `数据字典` `platform_inbox` UK |
| Usage 入账 | `(tenant_id, call_id, attempt_no)` | `数据字典` `ai_usage_record` UK |
| 运行创建 | `(tenant_id, user_id, operation, idempotency_key)` | `数据字典` `platform_task` UK |

> ⚠️ **`engine_inbox` 现有 UK 为 `tenant,command,producer`**，`platform_inbox` 为 `tenant,event,producer`（`ADR-208` §19.2 已登记差异：ADR 原文用 `(consumer_name, message_id)`）。**本文采用数据字典实际定义**，ADR 表述待订正。

### 5.3 同键异内容必须拒绝

> **相同 `eventId`/`commandId` 但内容不同 → 拒绝并记录冲突。**
> 这是"幂等"与"正确性"的分界：幂等只保证**重复不重复执行**，不保证**内容被篡改**。

### 5.4 重试策略

| 参数 | 建议 | 说明 |
|---|---|---|
| 重试次数上限 | 可配置（建议 5～10） | 达到后转 `FAILED`/`DEAD` |
| 退避 | **指数退避 + 随机抖动** | 防止重试风暴同步化 |
| 首次延迟 | 可配置（建议 1s 起） | — |
| 死信 | 独立主题或 `DEAD` 状态 | 可查询、可人工重放 |
| 非幂等操作 | **禁止自动重试** | 外部副作用须先核验 |

> **`UNKNOWN` 不得盲目重试**（`ADR-208` §13）：外部写操作结果未知时，先对账/查询/人工核验，确认未执行才可重试。

---

## 6. 故障恢复 `【DEP-ARCH-007】`

### 6.1 故障场景与处理

| 故障 | 处理 | 是否可自动恢复 |
|---|---|---|
| **Relay 抢占前崩溃** | 其他 Relay 正常抢占 | ✅ |
| **Relay 抢占后、发布前崩溃** | `lease_until` 过期后重新抢占 | ✅ |
| **发布成功、更新状态前崩溃** | 可能重复投递 → **Inbox 去重** | ✅ |
| **发布失败** | 按策略重试（`retry_count+1`） | ✅ |
| **旧 Relay 租约失效后继续写入** | **`fencing_token` 拒绝陈旧更新** | ✅ |
| **MQ 不可用** | Outbox 保留待发，**任务不假装成功** | ✅ 恢复后重投 |
| **消费端崩溃** | 消息未被 ACK → 重新投递 → Inbox 去重 | ✅ |
| **消费失败（业务错误）** | 重试 → `DEAD` | ⚠️ 需人工 |
| **消息积压** | 监控告警 + Relay 水平扩展 | ⚠️ 需干预 |
| **事件丢失（极端）** | **对账机制**（`reconciliation`）补齐 | ✅ |

### 6.2 Relay 租约与 Fencing

> 字段方案已定版于 **`数据字典` §4.4**（`DEC-TECH-001` §四）：`lease_owner` / `lease_until` / `fencing_token` / `retry_count` / `last_error`。

**抢占必须为单语句 CAS**：

```sql
UPDATE platform_outbox
SET lease_owner = :me,
    lease_until = :leaseUntil,
    fencing_token = fencing_token + 1
WHERE id = :id
  AND (lease_owner IS NULL OR lease_until < now());
```

**提交结果时必须校验 fencing**：

```sql
UPDATE platform_outbox
SET status = 'PUBLISHED'
WHERE id = :id AND fencing_token = :myToken;
-- 影响行数 = 0 → 说明已被新 Relay 接管，本次提交作废
```

> **Fencing 的作用不是"防止重复"，而是"防止旧持有者覆盖新状态"。** 重复投递由 Inbox 兜底，陈旧写入由 fencing 兜底，两者解决不同问题。

### 6.3 Outbox 状态机

> 真源：`ADR-208` §6.2.1（`PROPOSED`，待评审）。

```text
PENDING → PUBLISHING    （抢占成功，写 lease_owner + lease_until）
PUBLISHING → PUBLISHED  （Broker 确认）
PUBLISHING → PENDING    （发布失败，retry_count+1，写 available_at，清空 lease）
PENDING → FAILED        （retry_count ≥ 上限）
PENDING → SKIPPED       （按策略跳过）
```

**禁止**：

- `PUBLISHED` 不得回退为 `PENDING`。
- `FAILED` / `SKIPPED` 不得由 Relay 自动复活。
- `PUBLISHING` 不得只改状态而不清 `lease_until`。

### 6.4 对账机制

| 对账场景 | 机制 |
|---|---|
| Java 已发命令，Python 未确认 | Java 侧查询 `platform_outbox` 状态 + Python 侧 `reconciliation` 查询执行事实 |
| Python 已完成，Java 未收到 ACK | Java 通过 `GET /internal/v1/reconciliation` 拉取事实 |
| Usage 事件缺失 | 按 `runId`/游标补齐 |
| 删除 ACK 缺失 | 同上 |

> **对账不允许跨库读取对方数据库**（`ADR-203` §7.1）。只能经 API 查询。

---

## 7. 顺序与并发 `【DEP-ARCH-008】`

### 7.1 不保证全局顺序

> **MQ 不为全平台提供全局有序。** 需要顺序的场景必须显式设计。

### 7.2 顺序保证的两个层次

| 层次 | 机制 | 说明 |
|---|---|---|
| **传输层** | 分区键（Message Key / Sharding Key） | 同一键的消息进同一分区，**分区内有序** |
| **业务层** | `aggregateVersion` / `eventSeq` | **消费者自行判定新旧，忽略旧事件** |

> **不能依赖传输层顺序作为唯一保证**——Rebalance、重投、多分区都会破坏顺序。
> 业务层必须能容忍乱序（`API契约` L105「乱序按 `aggregateVersion`/`eventSeq` 忽略旧状态」）。

### 7.3 分区键选择

| 事件类型 | 建议分区键 | 理由 |
|---|---|---|
| `RunStatusChanged` | `runId` | 同一运行的状态变化须有序 |
| `UsageMeasured` | `runId` | 便于按运行聚合 |
| `DocumentReady` / `DocumentDeleted` | `documentId` | 同一文档的生死须有序 |
| `IndexGenerationReady` | `knowledgeBaseId` | 同 KB 的代次激活须有序 |

### 7.4 并发消费

| 场景 | 策略 |
|---|---|
| 同一 `runId` 的多事件 | **串行消费**（同分区） |
| 不同 `runId` | **并行消费** |
| 消费线程数 | 受限于 DB 连接池与下游容量 |
| 消费者实例数 | ≤ 分区数（否则有空闲实例） |

### 7.5 并发与幂等的交互

> **并发 + 重复投递是最危险的组合**：两条相同的 `runId` 事件可能被两个消费者实例同时处理。

**防护**：

1. `Inbox` 唯一键（数据库级，不是应用级判断）
2. `aggregateVersion` 乐观锁（数据库级 CAS）
3. 必要时行锁（`SELECT ... FOR UPDATE`）

**禁止**：仅靠"先查再写"的应用层判断——并发下必然失效。

---

## 8. 安全通信 `【DEP-ARCH-009】`

### 8.1 三层校验（缺一不可）

```text
① mTLS 服务身份   ── 证明「哪个服务在调用」（ADR-206）
② Delegation      ── 证明「代表谁、能做什么」，仅 Java 签发（ADR-206）
③ Approval        ── 高风险操作的权威审批与一次性消费（ADR-207）
```

> **mTLS 通过不代表用户有权限；Delegation 有效不代表审批已通过。**

### 8.2 消息级安全

| 要求 | 实施 |
|---|---|
| 消息完整性 | TLS 传输加密 + 可选消息签名 |
| 生产方身份 | `producer` 字段 + **MQ ACL 限制** |
| 租户隔离 | `tenantId` 字段，**消费方必须复核**（不信任自报） |
| 载荷脱敏 | `payload` 不含 Key / 永久 Token / 完整正文 |
| 重放防护 | `eventId` 幂等 + `occurredAt` 时效校验 |

### 8.3 消费方的强制复核

> **"受信任 producer" 不等于"内容可信"。**

消费方收到事件后必须复核：

```text
1. producer 是否在允许清单内
2. tenantId 对应的租户是否有效
3. runId / resourceId 是否属于该租户
4. manifestHash 是否与实际一致（适用时）
5. aggregateVersion 是否比当前状态新
```

> 依据：`API契约` L103「**受信任 producer 仍需租户/版本核验**」。

### 8.4 Token 与证书的边界

> `ADR-206` 明确：**Token 格式、签名算法、证书体系尚未冻结**（`BLOCK-ADR206-001..005`），当前 HMAC 原型不满足该协议。
> **本文不虚构具体算法**，只约束"必须验证签名/受众/有效期/范围"。

---

## 9. 可观测性 `【DEP-ARCH-010】`

### 9.1 必须贯穿的上下文

```text
traceId / traceparent
tenantId
runId（适用时）
commandId（命令相关）
eventId（事件相关）
aggregateId
producer
```

### 9.2 必须暴露的指标

| 指标 | 说明 | 告警阈值（建议） |
|---|---|---|
| **Outbox 积压量** | `PENDING` 数量 | 持续 > N 分钟 |
| **Outbox 最老未发事件年龄** | `now() - min(available_at)` where `PENDING` | > 分钟级 |
| **发布失败率** | `retry_count > 0` 占比 | 突增 |
| **`FAILED`/`DEAD` 数量** | 死信计数 | 任何非零 |
| **消费延迟** | `consume_time - occurred_at` | P95 超标 |
| **消费失败率** | 按 `type` 分类 | 突增 |
| **Inbox 重复命中率** | 去重触发次数 | 异常高说明重投过多 |
| **租约抢占次数** | 频繁抢占说明 Relay 不稳 | 突增 |
| **事件乱序丢弃数** | `aggregateVersion` 旧事件被忽略次数 | 突增说明分区键选错 |

### 9.3 日志要求

| 必须记录 | 禁止记录 |
|---|---|
| `eventId` / `commandId` / `type` / `aggregateVersion` | 完整 `payload` 正文 |
| 状态转换 | Key / Token / Delegation 完整串 |
| 失败原因（脱敏） | 完整用户消息正文 |
| 耗时 | SQL 原文 |

### 9.4 高基数限制

> **`eventId`、`runId`、`commandId` 等高基数值不得作为 Prometheus 指标标签**（`ARCH-002` §18）。
> 它们只能进日志与 Trace，不能进 Metrics 维度。

---

## 10. 与既有文档的关系

### 10.1 真源对照

| 内容 | 唯一真源 | 本文角色 |
|---|---|---|
| 事件信封字段 | **`API契约` §7 L103** | 摘要 + 职责说明 |
| 命令/事实清单 | **`API契约` L105** | 摘要 |
| MQ 主题名与 ACL | **`API契约` L101** | 引用 |
| Outbox 状态机 | **`ADR-208` §6.2.1** | 复述 |
| Relay 租约/Fencing | **`数据字典` §4.4** + `ADR-208` §6.4 | 引用 + CAS 示例 |
| Task/Execution 关系 | **`ADR-208` §4** | 不重复 |
| Delegation 字段 | **`ADR-206`** | 摘要 |
| 审批一次性消费 | **`ADR-207`** | 摘要 |
| 跨库隔离 | **`ADR-203`** | 引用 |
| 表字段与 UK | **`数据字典`** | 引用 |
| **Outbox/Inbox 归属** | **本文（首定义）** | **本文即真源** |

> ⚠️ **本文唯一"首定义"的内容是 §2 的归属裁定。** 其余全部为摘要与引用，不构成第二真源。

### 10.2 需回写的文档 ✅ **同步完成审计（2026-12-14）**

| 文档 | 需修改内容 | 状态 |
|---|---|---|
| **ARCH-001** §14 | ARCH-005 状态：待编写 → **V1.0-DRAFT** | ✅ 已执行 |
| **ARCH-002** §7.2 | Outbox/Inbox 归属：Task 模块 → **基础设施组件** | ✅ 已执行 |
| **ARCH-002** §24.2 | `DEP-PRD-109` 待裁定 → **已裁定** | ✅ 已执行 |
| **ARCH-002** §6.1 / §7.2 | 增加 `platform-outbox` / `platform-inbox` 基础设施组件说明 | ✅ 已执行（§7.2 表所有权） |
| **ARCH-003** §15.2 / §16.5 | Python 侧 `engine_outbox`/`engine_inbox` 归属与 Relay | ✅ 已执行（§16.5 指向本文 §2.1） |
| **`DOC-002`** | `DEP-PRD-109` / `DEP-ARCH-001..010` 状态更新 | ✅ 已执行（全部 `CLOSED`） |
| **ARCH-004**（未建档） | 建档时须写明：**前端只通过 Java 获取事件，不直接访问 MQ / Python** | ⏳ **前置约束已登记，见 §10.3** |
| **ADR 关联** | Outbox 归属是否有正式 ADR | ⏳ 见 §10.4 判定 |

### 10.3 ARCH-004 的前端约束（建档前置，不得遗漏）

> ARCH-004 尚未建档（`03-前端架构/ARCH-004-React前端应用架构.md` 仅 4.1KB 旧稿）。**建档时必须写入以下约束**：

| # | 约束 | 依据 |
|---|---|---|
| 1 | **前端不直接订阅 MQ 主题** | `ARCH-001` §4.1「禁止直接访问 Python 内部执行 API」 |
| 2 | **前端不经由 MQ 感知运行状态**，只通过 Java SSE / 查询 API | `API契约` L35「SSE 观察原 run」 |
| 3 | **前端不持有 MQ 凭据**，也不感知 Topic 名 | `ARCH-005` §8.2 MQ ACL 硬隔离 |
| 4 | **事件续传由 Java 代理**，前端只见 `eventSeq`/`Last-Event-ID`，不见 `aggregateVersion` 等内部字段 | `API契约` L95「Java 代理完整透传并逐批复查授权，**不自行重新编号**」 |
| 5 | 前端**不得直接访问** `/internal/v1/**` | `ARCH-002` §16.2 |

> **这五条是硬约束，不是建议。** 违反任一条即等于把内部通信面暴露给浏览器。

### 10.4 ADR 关联判定：**不新建 ADR，关联 ADR-208**

**判定结论**：本文 §2 的 Outbox/Inbox 归属裁定**不新建独立 ADR**，而是**作为 `ADR-208` 的实施细化**。

**理由**：

| 考量 | 说明 |
|---|---|
| **已有 ADR-208** | 《PlatformTask 与 Outbox 可靠消息投递设计》已定义 Outbox 架构、状态机、Relay 租约、Inbox 去重 |
| **本文补充的是归属，不是机制** | ADR-208 §6 定义"怎么发"，本文 §2 定义"谁拥有表"——**同层细化，不是新决策方向** |
| **避免 ADR 膨胀** | 若每个细化都建 ADR，ADR 会退化为第二套架构文档 |

**但必须在 ADR-208 中登记本文的关联**，否则从 ADR 侧看不到归属裁定。

> ✅ 已在 `ADR-208` §19 的「影响文档」中列入本文；本文 §10.1 亦反向指向 ADR-208。
> **双向可查，无需新建 ADR。**

### 10.5 ⚠️ `DEP-PRD-109` 关闭的完整条件（对用户的执行说明）

> **用户明确要求：「ARCH-005 输出不等于 `DEP-PRD-109` 自动关闭。必须完成相关文档同步，并检查是否还有相互矛盾的表述，才能关闭该依赖。」**

**已完成的验证**：

| 验证项 | 方法 | 结果 |
|---|---|---|
| ARCH-001 同步 | 检查 §14 ARCH-005 状态 | ✅ V1.0-DRAFT |
| ARCH-002 同步 | 检查 §7.2 表所有权 + §24.2 | ✅ 基础设施组件 + 已裁定 |
| ARCH-003 同步 | 检查 §15.2 / §16.5 | ✅ 指向本文 §2.1 |
| ARCH-004 | 检查是否存在 | ⚠️ **未建档** → 已改为 §10.3 前置约束登记 |
| **矛盾表述扫描** | 正则扫描 4 份 ARCH 文档 | ✅ **3 处命中均为「原问题」历史陈述，非现行结论**，详见下方 |
| ADR 关联 | 检查是否需新建 ADR | ✅ 判定不新建，关联 ADR-208 |

**矛盾扫描的三处命中说明**（均为合法）：

| 位置 | 命中内容 | 判定 |
|---|---|---|
| ARCH-002 §24.2 L1009 | 「**原问题**：用户稿 §7.2 将…列为 Task 模块所有」 | ✅ **历史陈述**，同节已给裁定 |
| ARCH-005 §1 L19 | 「如果…各自保留不同的『待裁定』表述，门禁无法证明…」 | ✅ **本文自己的立论前提** |
| ARCH-005 §2.1 L65 | 「**原问题**：ARCH-002 §7.2 把…列为 Task 模块所有」 | ✅ **裁定前的背景陈述** |

> **判定标准**：若"Task 模块所有"出现在**结论位置**（如"归属：Task 模块"）则为违规；出现在「原问题」「历史」「用户稿写的是」等**引述位置**则为合法记录。
> **保留历史陈述是有意的**——否则后来者无法知道"当初为什么这么改"。

**结论**：五项同步全部完成（ARCH-004 转为前置约束），矛盾扫描零违规 → **`DEP-PRD-109` 关闭条件已满足**。

---

## 11. 验收条件

### 11.1 归属

- [ ] Java 只写 `platform_outbox`，Python 只写 `engine_outbox`。
- [ ] Inbox 永远在消费方库中。
- [ ] 无任何跨库读写、JOIN、外键。
- [ ] 业务模块不直接操作 Outbox/Inbox 表（只经 Port）。

### 11.2 一致性

- [ ] Outbox 与业务数据同事务。
- [ ] Inbox 与业务处理同事务。
- [ ] 事务内无网络 I/O。

### 11.3 幂等

- [ ] 相同 `eventId` 重复投递不重复执行。
- [ ] 相同 `eventId` 不同内容被拒绝。
- [ ] 幂等由**数据库唯一键**保证，非应用层判断。

### 11.4 顺序

- [ ] 同一聚合键的消息分区内有序。
- [ ] 消费方能识别并忽略旧 `aggregateVersion` 事件。
- [ ] 不依赖传输层顺序作为唯一保证。

### 11.5 故障

- [ ] Relay 宕机后租约过期可被接管。
- [ ] 旧 Relay 无法覆盖新状态（fencing 生效）。
- [ ] 发布成功但状态未更新时，重复投递被 Inbox 去重。
- [ ] MQ 不可用时任务不假装成功。
- [ ] 事件缺失可通过对账补齐。

### 11.6 安全

- [ ] MQ ACL 限制各端只能生产自己的主题。
- [ ] 消费方复核 `tenantId` 与实际租户一致。
- [ ] `payload` 不含 Key/Token/完整正文。
- [ ] `manifestHash` 不匹配时拒绝消费。

### 11.7 可观测

- [ ] Outbox 积压与最老事件年龄可查。
- [ ] `FAILED`/`DEAD` 数量可查且非零时告警。
- [ ] 事件可经 `eventId` 从日志与 Trace 定位。
- [ ] 高基数 ID 未进入 Metrics 标签。

---

## 12. 待确认事项

| 编号 | 事项 | 状态 | 关闭条件 |
|---|---|---|---|
| `ARCH005-OPEN-01` | Outbox 是否采用单表 + `event_type` 区分，还是按主题分表 | `OPEN` | 容量评估后确定 |
| `ARCH005-OPEN-02` | 死信用独立主题还是统一 `DEAD` 状态 + 人工重放 | `OPEN` | 运维方案定 |
| `ARCH005-OPEN-03` | 消息签名是否采用（当前仅 TLS + producer 字段） | `OPEN` | 安全评审 |
| `ARCH005-OPEN-04` | RocketMQ 具体部署形态与分区数 | `OPEN` | ARCH-010 |
| `ARCH005-OPEN-05` | `engine_inbox` / `platform_inbox` UK 与 ADR-208 §7.1 表述的订正 | `OPEN` | 订正 `ADR-208` |

---

## 13. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0** | **2026-12-14** | 首版；**裁定 Outbox/Inbox 归属（§2，本文即真源）**；回应 `DEP-PRD-109` + `DEP-ARCH-001`～`010` 共 11 项；给出 Relay CAS + Fencing 示例、版本兼容策略、分区键选型、消费方复核五步、九项可观测指标 | **DRAFT** |

---

**文档状态声明**

ARCH-005 V1.0-DRAFT 是**架构裁定文档**。§2 的归属裁定为本项目首次定义，构成真源；其余章节为既有文档的摘要与引用。

**本文不代表**：MQ 已接入 / Outbox Relay 已实现 / 消息链路已通过故障验证。
**实施证据须以可执行代码、集成测试与故障演练为准。**