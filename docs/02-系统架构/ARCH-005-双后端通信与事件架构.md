# ARCH-005：双后端通信与事件架构设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-005** |
| 文档版本 | **V2.1-DRAFT** |
| 所属阶段 | **第二阶段：系统架构设计** |
| 架构基线 | V2.0-DUAL |
| 适用系统 | Java Platform、Python AI Engine |
| 消息中间件 | RocketMQ（目标技术基线，具体配置待决策冻结） |
| Java 数据库 | `platform_db`（PostgreSQL） |
| Python 数据库 | `ai_engine_db`（PostgreSQL） |
| 文档状态 | 待架构评审 |
| **优先解决依赖** | **`DEP-PRD-109`** |
| 前置文档 | ARCH-001、ARCH-002、ARCH-003 |
| 关联文档 | ARCH-004、PRD-01～PRD-17、ADR 系列 |
| 建立日期 | 2026-12-14 |
| 前身 | ARCH-005 V1.0-DRAFT（2026-12-14 首版，30.7KB / 13 章） |

> ### 本篇核心结论
>
> **业务事实由产生事实的一方拥有，Outbox 随业务事实归属，Inbox 随消费方归属，MQ 只负责传输。**
>
> 本篇不会把「至少一次投递」误写成端到端 exactly-once，也不会把 MQ 当作业务事实的唯一存储。

> ### V2.1 相对 V1.0 的增补
>
> V1.0 已完成 `DEP-PRD-109` 的五条核心裁定。V2.1 **保留全部裁定结论**，并增补 10 项：
> 归属矩阵 / 6 条跨后端业务流程 / 消息保留与清理 / 部署与运行架构 / 实施阶段 / 22 项验收标准 / 10 条核心原则编号化 / Outbox·Inbox 逻辑数据模型 / Topic 与 Consumer Group 设计 / 版本兼容策略细化。

---

## 1. 文档目标

### 1.1 设计目标（12 项）

1. 双后端通信方式及适用场景。
2. Outbox 的归属和职责边界。
3. Inbox 的归属和消费幂等机制。
4. Outbox Relay 的职责与运行方式。
5. Consumer 的职责与事务边界。
6. MQ Topic、消息类型和事件契约。
7. 消息投递、确认、重试和死信处理。
8. 事件顺序和并发消费。
9. 服务身份和 Delegation 安全机制。
10. 执行状态、取消、恢复和跨后端协调。
11. 事件可观测性和故障恢复。
12. 跨 ARCH 文档的一致性要求。

> **本文最重要的目标是消除 Java Platform 与 Python AI Engine 在 Outbox / Inbox 归属上的模糊表述。**

### 1.2 核心架构原则（10 条，编号化）

| 编号 | 原则 | 说明 |
|---|---|---|
| `COMM-001` | **业务事实归属原则** | **谁产生业务事实，谁拥有该事实** |
| `COMM-002` | **Outbox 本地归属原则** | **Outbox 随产生方业务事实归属** |
| `COMM-003` | **Inbox 消费方归属原则** | **Inbox 由实际消费消息的一方维护** |
| `COMM-004` | **本地事务原则** | **Outbox 与本地业务数据在同一数据库事务内提交** |
| `COMM-005` | **至少一次投递** | **允许重复投递，消费端必须幂等** |
| `COMM-006` | **禁止跨库写入** | **两个后端不得直接写入对方数据库** |
| `COMM-007` | **MQ 非事实源** | **MQ 只负责消息传输，不是业务事实唯一存储** |
| `COMM-008` | 事件契约版本化 | 消息结构必须具有明确版本 |
| `COMM-009` | 权限动态校验 | **消息到达不代表执行授权有效** |
| `COMM-010` | 可恢复优先 | 消息积压、重复和故障必须有恢复路径 |

### 1.3 非目标

不负责：RocketMQ 集群部署运维手册 / PostgreSQL 全量 DDL / Java·Python 内部模块实现细节 / Agent·Workflow 内部执行算法 / 业务 API 完整字段定义 / 所有事件最终 JSON Schema / **端到端 exactly-once 事务** / 分布式数据库事务或跨库 JOIN / 所有业务 Saga 的详细流程定义。

---

## 2. 双后端通信总体架构

### 2.1 系统组成

```text
React Frontend
      │ 仅 Java Public API
      ▼
┌───────────────────── Java Platform ─────────────────────┐
│  Java Public API  →  Java Domain Services                │
│                          │                               │
│                     platform_db                          │
│                     ├── 业务表                           │
│                     ├── Java Outbox                      │
│                     └── Java Inbox                       │
│                          │                               │
│  Java Outbox Relay ──────┘        Java MQ Consumer ──┐   │
└────────┬──────────────────────────────────┬──────────┼──┘
         │                                  ▲          │
         ▼                                  │          ▼
┌──────────────────── RocketMQ ────────────────────────────┐
│  Java→Python Topics │ Python→Java Topics │ DLQ           │
└────────┬──────────────────────────────────┬──────────────┘
         │                                  │
         ▼                                  │
┌──────────────────── Python AI Engine ─────┼──────────────┐
│  Python MQ Consumer → Python Inbox        │              │
│         │                                 │              │
│    Execution Runtime                      │              │
│         │                                 │              │
│    ai_engine_db                           │              │
│    ├── Execution/Step/Checkpoint          │              │
│    ├── Python Outbox                      │              │
│    └── Python Inbox                       │              │
│         │                                 │              │
│  Python Outbox Relay ─────────────────────┘              │
│                                                          │
│  Internal API（受服务身份保护）                            │
└──────────────────────────────────────────────────────────┘

Java Public API ◄──► Python Internal API（认证后同步调用）
```

**说明**：

1. Java 与 Python **各自拥有独立数据库**。
2. 可通过**内部 API** 进行必要的同步交互。
3. 跨后端异步消息通过 **RocketMQ** 传输。
4. **Outbox 和 Inbox 均属于本地后端。**
5. **Relay 只读取并发布本地 Outbox。**
6. **Consumer 只处理本地 Inbox 和本地业务事务。**
7. **任一后端都不得直接修改另一方数据库。**

### 2.2 通信方式

| 通信方式 | 主要用途 | 特点 |
|---|---|---|
| Java Public API | 浏览器与 Java 交互 | 对外业务入口 |
| Java Internal API | Java 与 Python 同步交互 | 需要即时响应的内部操作 |
| RocketMQ | Java 与 Python 异步通信 | 解耦、缓冲、可靠投递 |
| Outbox | 本地业务事实可靠发布 | **与本地事务一致** |
| Inbox | 消费幂等 | **与消费端本地事务一致** |

> **不能将所有通信统一改为 MQ，也不能把所有异步操作强行变成同步 HTTP 调用。**

### 2.3 同步 API 适用范围

**适合**：查询执行状态 / 获取执行详情 / 校验运行前置条件 / 获取即时校验结果 / 需立即返回的轻量内部操作。

**必须**：服务间认证 / 连接与响应超时 / 限制重试次数 / 传递 Trace 上下文 / 避免同步链路无限级联 / **不暴露 Python 内部 API 给浏览器**。

> **长时间运行的 Agent、Workflow、Document Processing 和 Evaluation 不应依赖一个长期阻塞的 HTTP 请求维持整个执行生命周期。**

### 2.4 异步 MQ 适用范围

Run 执行命令 / Document 处理命令 / Generation 构建命令 / Execution 状态事件 / Tool 执行结果事件 / Evaluation 任务 / Usage 原始事实 / 删除和清理任务 / 其他需可靠异步处理的业务事件。

> **MQ 的引入不能改变业务事实的唯一归属。**

---

## 3. Outbox / Inbox 归属设计 ⭐ **本篇核心裁定**

### 3.1 归属结论

> **采用「双后端独立 Outbox + 双后端独立 Inbox」架构。**

| 组件 | 所属方 | 所属数据库 | 主要职责 |
|---|---|---|---|
| **Java Outbox** | Java Platform | `platform_db` | 发布 **Java 产生的**业务事实 |
| **Java Inbox** | Java Platform | `platform_db` | 记录 Java 消费的消息 |
| **Python Outbox** | Python AI Engine | `ai_engine_db` | 发布 **Python 产生的**执行事实 |
| **Python Inbox** | Python AI Engine | `ai_engine_db` | 记录 Python 消费的消息 |

> **不建立全平台共享 Outbox，不建立跨数据库 Outbox，也不允许一方代替另一方维护 Outbox。**

### 3.2 三层归属的严格区分 ⭐

> V1.0 首次提出的关键概念，**V2.1 保留并强化**。

| 概念 | 定义 | 归属规则 |
|---|---|---|
| **业务事实归属** | 谁负责产生并维护这条业务事实 | **该事实的权威服务** |
| **Outbox 归属** | 谁负责把自己产生的事实可靠发出去 | **= 业务事实归属方** |
| **Inbox 归属** | 谁负责记录自己消费过的消息以保证幂等 | **= 消费方** |

**三者永远指向同一侧，不跨库。**

> **补充（V1.0 §2.1 已裁定，V2.1 保留）**：
> 在 Java 侧，**物理表由 `platform-outbox` / `platform-inbox` 基础设施组件唯一维护，不归任何业务模块**；
> 各业务模块**经 `OutboxPort` / `InboxPort` 写入，禁止直接操作表**。
> 理由：`Audit` / `Billing` / `Approval` 等也需发事件，若表归 Task，其他模块要么绕道（违反模块边界）、要么直写 Task 的表（违反表所有权）。
> Python 侧同理，由 `infrastructure/messaging` 维护。

### 3.3 Java Outbox

**负责发布 Java 自己产生的业务事实。典型事实**：Run 已创建 / Run 已取消 / Agent Version 已发布 / Workflow Version 已发布 / Document 删除请求已提交 / Generation 激活决策已完成 / 用户或租户授权状态变化 / 其他由 Java 领域服务产生、需 Python 感知的事件。

**写入者**：Java 领域服务或其事务内事件发布组件。**Relay** 负责将已提交事件发布到 MQ。

> **Java 不得将 Python 产生的 Execution、Step、Attempt 事实写入 Java Outbox**，除非 Java 自己确实产生了对应的业务事实（例如经过验证后形成的 Java 侧投影或治理决策）。

### 3.4 Python Outbox

**负责发布 Python 自己产生的执行事实。典型事实**：Execution 进入运行状态 / Step 执行状态变化 / Attempt 执行完成 / Document 解析结果已产生 / Generation 构建完成 / Agent 执行完成 / Tool 执行结果已产生 / Evaluation 结果已产生 / **Provider Usage 原始事实** / 其他由 Python Runtime 产生的执行事实。

> **Python 不得将 Java 产生的租户、用户、权限、计费、审批等业务事实写入 Python Outbox。**

### 3.5 Java Inbox

**负责记录 Java 消费的 Python 消息。典型**：Execution 状态事件 / Step·Attempt 结果事件 / Document 处理结果 / Generation 构建结果 / Evaluation 结果 / **Usage 原始事实** / Python 执行故障事件。

Java 消费完成后，可更新 Java 自己拥有的**状态投影、治理状态或 Usage 账本**。

**必须区分**：

| 对象 | 归属 |
|---|---|
| Python Execution 原始事实 | **Python** |
| Java 对外提供的执行状态投影 | **Java** |
| Java Usage 账本 | **Java** |
| Python Usage 原始事实 | **Python** |

> **Java Inbox 不是 Python 执行事实的替代存储。**

### 3.6 Python Inbox

**负责记录 Python 消费的 Java 消息。典型**：Run 创建命令 / Run 取消命令 / Document 处理命令 / Generation 构建命令 / 配置版本发布或失效通知 / 权限或授权上下文变化通知 / 删除清理命令 / 其他需 Python 执行的 Java 业务命令。

> **Python Inbox 不得成为 Java 业务事实的第二份权威存储。**

### 3.7 禁止的归属方式（7 条红线）

| 禁止行为 | 原因 |
|---|---|
| ❌ **Java 直接写 Python Outbox** | 违反数据库所有权边界 |
| ❌ **Python 直接写 Java Outbox** | 违反数据库所有权边界 |
| ❌ **两个后端共用一个 Outbox 表** | 破坏本地事务边界 |
| ❌ **一个 Relay 同时更新两个数据库** | 形成跨库事务依赖 |
| ❌ **MQ 消息作为唯一业务事实** | MQ 保留和重放能力不能替代业务数据库 |
| ❌ **Java Inbox 直接修改 Python 执行表** | 跨库写入 |
| ❌ **Python Inbox 直接修改 Java 业务表** | 跨库写入 |

### 3.8 归属矩阵 ⭐ **V2.1 新增**

| 业务事实或动作 | 事实产生方 | Outbox | 消费方 | Inbox |
|---|---|---|---|---|
| Run 创建 | Java | Java Outbox | Python | Python Inbox |
| Run 取消授权 | Java | Java Outbox | Python | Python Inbox |
| Execution 开始 | Python | Python Outbox | Java | Java Inbox |
| Step 执行结果 | Python | Python Outbox | Java | Java Inbox |
| Attempt 执行结果 | Python | Python Outbox | Java | Java Inbox |
| Document 处理命令 | Java | Java Outbox | Python | Python Inbox |
| Document 解析结果 | Python | Python Outbox | Java | Java Inbox |
| Generation 构建命令 | Java | Java Outbox | Python | Python Inbox |
| Generation 构建结果 | Python | Python Outbox | Java | Java Inbox |
| Generation 激活决策 | Java | Java Outbox | Python | Python Inbox |
| Tool 执行结果 | Python | Python Outbox | Java | Java Inbox |
| Tool 高风险审批决策 | Java | Java Outbox | Python | Python Inbox |
| Evaluation 执行结果 | Python | Python Outbox | Java | Java Inbox |
| Usage 原始事实 | Python | Python Outbox | Java | Java Inbox |
| Usage 账本入账结果 | Java | Java Outbox（如需通知） | Python 或其他消费者 | 对应 Inbox |

> ⚠️ 表中事件是**归属示例**，不代表所有事件的完整业务流程已冻结。具体事件是否需要异步通知，**必须结合对应 PRD 和 API 契约确认**。

> ✅ 与 `API契约` L105 一致性核对：命令 `ExecuteRun`/`CancelRun`/`ResumeRun`/`ProcessDocument`/`DeleteDocument`/`ActivateGeneration`/`Evaluate` 全部为 **Java → Python**；事实 `RunStatusChanged`/`UsageMeasured`/`DocumentReady`/`DocumentDeleted`/`EvaluationFinished` 全部为 **Python → Java**。**方向与矩阵完全一致。**

---

## 4. Outbox 事务架构

### 4.1 核心目标

Outbox 解决两个故障窗口：

```text
业务数据库事务成功 但 MQ 消息发送失败
MQ 消息发送成功   但 业务数据库事务回滚
```

> **Outbox 将业务数据变更和待发布消息写入同一个本地数据库事务。**

### 4.2 本地事务边界

**Java**：

```text
BEGIN
  1. Java 领域业务校验
  2. 更新 platform_db 业务数据
  3. 写入 platform_db Outbox 事件
COMMIT
```

**Python**：

```text
BEGIN
  1. Python Runtime 更新执行数据
  2. 写入 ai_engine_db Outbox 事件
COMMIT
```

**要求**：

- **业务数据与 Outbox 必须同库。**
- **必须使用同一个本地数据库事务。**
- **Outbox 记录不能先于业务事务独立提交。**
- **Outbox 写入失败时，业务事务必须回滚。**
- **业务事务回滚时，Outbox 记录不得保留。**

### 4.3 Java 示例

```java
@Transactional
public Run createRun(CreateRunCommand command) {
    Run run = runRepository.save(Run.create(command));
    outboxRepository.save(
        OutboxEvent.create("RUN_CREATED", run.getId(), buildRunCreatedPayload(run))
    );
    return run;
}
```

> 该代码用于说明**事务边界**，不代表当前项目已实现该接口或数据库结构。

### 4.4 Python 示例

```python
async def complete_attempt(session, attempt_id: str, result: dict) -> None:
    attempt = await attempt_repository.get(session, attempt_id)
    attempt.mark_completed(result)
    await outbox_repository.add(
        session,
        event_type="ATTEMPT_COMPLETED",
        aggregate_id=attempt.id,
        payload=build_attempt_completed_event(attempt),
    )
    await session.commit()
```

> 实际实现应保证 Attempt 更新和 Outbox 插入**使用同一个 SQLAlchemy Session 事务**。

### 4.5 Outbox 状态模型

| 状态 | 含义 |
|---|---|
| `PENDING` | 等待 Relay 发布 |
| `CLAIMED` | 已被 Relay 领取 |
| `PUBLISHED` | MQ 已确认接受 |
| `RETRY` | 发布失败，等待重试 |
| `DEAD` | 超过策略限制，进入人工处理 |

```text
[*] → PENDING
PENDING → CLAIMED
RETRY   → CLAIMED
CLAIMED → PUBLISHED
CLAIMED → RETRY
CLAIMED → PENDING      （Lease 过期）
RETRY   → DEAD
```

> ⚠️ **状态模型属于推荐设计，具体字段和状态名称应在 DB 文档中统一。**

> ⚠️ **与 `ADR-208` §6.2.1 的差异**：ADR-208 用 5 态 `PENDING`/`PUBLISHING`/`PUBLISHED`/`FAILED`/`SKIPPED`；本文用 `PENDING`/`CLAIMED`/`PUBLISHED`/`RETRY`/`DEAD`。**两套状态名并存需在阶段三统一**（见 §26.1）。

### 4.6 Outbox 数据模型（逻辑）

| 字段 | 含义 |
|---|---|
| `event_id` | 全局唯一事件 ID |
| `event_type` | 事件类型 |
| `event_version` | 事件契约版本 |
| `aggregate_type` | 聚合类型 |
| `aggregate_id` | 聚合 ID |
| `aggregate_version` | 聚合版本或业务序号 |
| `tenant_id` | 租户 ID（适用时） |
| `payload` | 事件负载 |
| `trace_id` | Trace ID |
| `occurred_at` | 事件产生时间 |
| `created_at` | 记录创建时间 |
| `status` | 发布状态 |
| `retry_count` | 重试次数 |
| `next_retry_at` | 下次重试时间 |
| `lease_owner` | 当前领取者 |
| `lease_until` | Lease 到期时间 |
| `fencing_token` | **防陈旧写入**（`数据字典` §4.4 已定版） |
| `published_at` | 发布成功时间 |
| `last_error_code` | 最近错误码 |
| `last_error_message` | 最近错误摘要 |

> ⚠️ **该表是逻辑模型，不是最终 DDL。**
> **禁止把 Provider Key、长期 Token、密码、完整凭据或不必要的敏感正文放入 Outbox payload。**

> ✅ `数据字典` §4.4 已定版 5 字段：`lease_owner`/`lease_until`/`fencing_token`/`retry_count`/`last_error`（`DEC-TECH-001` §四）。

### 4.7 Outbox 表归属与命名

```text
platform_db
  └── Java Outbox

ai_engine_db
  └── Python Outbox
```

> ⚠️ **物理表名由对应 DB 设计文档统一确定。**
> **`数据字典` 现有实际表名为 `platform_outbox` 与 `engine_outbox`**（非本文示例的 `platform_outbox_event` / `ai_engine_outbox_event`）。
> **应优先遵循既有定义**，并通过数据库文档修订统一，**而不是在 ARCH-005 中另造一套物理命名**。

---

## 5. Outbox Relay 架构

### 5.1 职责

**负责**：扫描本地待发布 Outbox / 并发领取记录 / 建立领取 Lease / 发布到 MQ / 等待 Broker 确认 / 更新发布状态 / 失败重试 / 记录发布错误 / 处理 Lease 过期 / 暴露积压和失败指标。

**不负责**：执行业务逻辑 / 修改另一后端数据库 / 代替 Consumer 执行消息 / 决定业务权限 / **将发布成功解释成业务执行成功**。

### 5.2 多 Relay 并发

**允许多个 Relay 实例并行运行。必须避免多个 Relay 同时处理同一条记录。**

推荐使用数据库原子领取：行锁 / `FOR UPDATE SKIP LOCKED` / Lease / 原子状态更新。

领取时设置 `lease_owner` + `lease_until`。**领取过程必须具有并发安全性。**

### 5.3 Lease 与 Fencing ⭐

**Lease 解决 Relay 异常退出后的记录回收。但仅有 Lease 不足以阻止过期 Relay 更新记录。**

```text
Relay A 获得 token = 12 → 长时间阻塞 → Lease 到期
Relay B 重新领取        → token = 13
Relay A 恢复            → 尝试提交 token = 12
                          → 数据库拒绝旧 token 的状态更新 ✅
```

**抢占必须为单语句 CAS**（来源：`数据字典` §4.4）：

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
-- 影响行数 = 0 → 已被新 Relay 接管，本次提交作废
```

> **Fencing 的作用不是「防止重复」，而是「防止旧持有者覆盖新状态」。**
> **重复投递由 Inbox 兜底，陈旧写入由 fencing 兜底，两者解决不同问题。**

### 5.4 发布确认：五种状态必须区分

```text
1. 本地 Outbox 已创建
2. Relay 已领取
3. Broker 已确认消息
4. Consumer 已处理消息
5. 业务处理已成功
```

> **Broker 确认不等于 Consumer 成功，更不等于业务执行成功。**

### 5.5 发布结果未知

**故障窗口**：

```text
Relay 向 Broker 发送成功 → Broker 已接受 → Relay 在更新状态前崩溃
```

此时 Outbox 可能仍处于 `CLAIMED` 或 `RETRY`，Lease 到期后可能**重新发送同一事件**。

**因此**：

- **允许重复发布。**
- **必须使用稳定的 `event_id`。**
- **Consumer 必须实现幂等。**
- **不能依赖 Relay 保证绝不重复。**

### 5.6 Relay 扩缩容

**不与 API Server 生命周期强绑定** / 不承担业务请求线程 / 限制单次批量领取数量 / 控制发布并发 / 避免数据库扫描与 MQ 发布互相拖垮 / 提供积压监控和限流策略。

---

## 6. Inbox 与消费幂等

### 6.1 Inbox 目标

> **Outbox + MQ 只能提供可靠的至少一次投递基础。MQ 消息可能重复到达。Inbox 负责识别重复事件，避免重复执行业务处理。**

### 6.2 Inbox 归属

```text
Java 消费 Python 消息   → Java Inbox   → platform_db
Python 消费 Java 消息   → Python Inbox → ai_engine_db
```

> **Inbox 必须与消费方自己的业务数据位于同一个数据库。**

### 6.3 Inbox 逻辑字段

`event_id` / `event_type` / `event_version` / `consumer_name` / `status` / `received_at` / `processed_at` / `retry_count` / `last_error_code` / `last_error_message` / `trace_id`

**建议唯一约束**：

```sql
UNIQUE (consumer_name, event_id)
```

> 这样同一消息可被不同逻辑 Consumer 独立处理，但**同一个 Consumer 不会重复完成相同事件的业务效果**。

> ⚠️ **与 `数据字典` 现有 UK 的差异**：实际为 `platform_inbox` UK `tenant,event,producer`；`engine_inbox` UK `tenant,command,producer`。**两者不等价**，需在阶段三统一（见 §26.2）。

### 6.4 消费事务边界 ⭐

```text
BEGIN
  1. 检查 Inbox 是否已经处理
  2. 记录当前 event_id
  3. 执行本地业务逻辑
  4. 更新本地业务数据
  5. 将 Inbox 标记为 PROCESSED
COMMIT
  6. 向 MQ 确认消费成功
```

> **Inbox 写入和业务数据变更必须在同一数据库事务内。**
> **不能出现 Inbox 已标记成功，但业务数据尚未提交的情况。**

### 6.5 重复消息处理（伪代码）

```python
async def consume_event(session, event):
    async with session.begin():
        existing = await inbox_repository.find(
            session, consumer_name="execution-event-consumer", event_id=event.event_id
        )
        if existing and existing.is_processed:
            return
        if existing is None:
            await inbox_repository.create(
                session, event_id=event.event_id, consumer_name="execution-event-consumer"
            )
        await execution_projection.apply(session, event)
        await inbox_repository.mark_processed(
            session, event.event_id, consumer_name="execution-event-consumer"
        )
```

> 该示例表达**消费事务原则**，不代表当前项目已实现。

### 6.6 MQ ACK 时机 ⭐

```text
❌ 错误顺序：收到消息 → 先 ACK → 执行数据库事务
   （若事务失败，消息可能已无法重新投递）

✅ 正确顺序：收到消息 → 执行本地事务 → 提交成功 → ACK
```

> **若本地事务提交成功但 ACK 失败**，消息可能重新投递，此时**由 Inbox 幂等处理**。

### 6.7 Inbox 三重区分 ⭐

> 来自 `ARCH-003` §16.4，本篇正式确立为通用原则：

```text
消息已经被接收  ≠  执行已经被创建
执行已经被创建  ≠  执行已经成功
执行已经成功    ≠  外部副作用已经产生
```

> **Inbox 已存在不意味着任务已经成功，也不意味着宕机后不需要恢复 Execution。**
> ✅ `ADR-208` §7.3 原话：「**去重不等于业务校验**」。

---

## 7. 消息模型与事件契约

### 7.1 必须区分 Command 与 Event

| 类型 | 语义 | 示例 |
|---|---|---|
| **Command** | 要求接收方执行动作 | `RUN_CREATE_REQUESTED` |
| **Event** | 表示某个事实已经发生 | `EXECUTION_STARTED` |
| **Result** | 对命令或处理请求的结果 | `RUN_CREATE_REJECTED` |
| **Notification** | 面向订阅方的状态通知 | `GENERATION_BUILD_COMPLETED` |

> **Command 不代表接收方已经执行成功。**
> **Event 表示产生方已经确认对应事实发生。**
> **Result 需要明确对应原始 Command。**

### 7.2 命名规范

```text
命令：    <AGGREGATE>_<ACTION>_REQUESTED
事实：    <AGGREGATE>_<STATE>_CHANGED
完成事件：<AGGREGATE>_<ACTION>_COMPLETED
失败事件：<AGGREGATE>_<ACTION>_FAILED
```

> **命名必须统一，不能在 Java 和 Python 中分别创造同义但不同名的事件。**

### 7.3 消息 Envelope ⭐ **真源为 `API契约` L103**

```json
{
  "eventId": "evt_01...",
  "eventType": "EXECUTION_COMPLETED",
  "eventVersion": 1,
  "producer": "python-ai-engine",
  "occurredAt": "2026-12-14T08:00:00Z",
  "publishedAt": "2026-12-14T08:00:01Z",
  "tenantId": "tenant_01",
  "aggregateType": "execution",
  "aggregateId": "run_01",
  "aggregateVersion": 12,
  "correlationId": "corr_01",
  "causationId": "evt_00",
  "traceId": "trace_01",
  "payload": {}
}
```

> **`API契约` L103 的既有定义**：
> `schemaVersion` / `eventId` / `commandId?` / `producer` / `type` / `tenantId` / `runId?` / `aggregateVersion` / `manifestHash` / `occurredAt` / `traceparent` / `payloadRef`
>
> **两者字段名不同**（本文 `eventVersion`/`eventType`/`aggregateType` vs 契约 `schemaVersion`/`type`/`runId`/`manifestHash`/`payloadRef`）。**以契约为准**，本文示例仅表达概念（见 §26.3）。

### 7.4 字段定义

| 字段 | 必须性 | 说明 |
|---|---|---|
| `eventId` | **必须** | 全局唯一消息标识 |
| `eventType` | **必须** | 消息类型 |
| `eventVersion` | **必须** | 事件契约版本 |
| `producer` | **必须** | 生产方标识 |
| `occurredAt` | **必须** | 业务事实发生时间 |
| `publishedAt` | 可选 | 消息发布到 Broker 的时间 |
| `tenantId` | 视业务而定 | 租户隔离上下文 |
| `aggregateType` | **必须** | 聚合类型 |
| `aggregateId` | **必须** | 聚合 ID |
| `aggregateVersion` | 建议 | 聚合内业务序号 |
| `correlationId` | 建议 | 跨服务流程关联 ID |
| `causationId` | 建议 | 直接原因事件或命令 ID |
| `traceId` | 建议 | 分布式 Trace |
| `payload` | **必须** | 业务负载 |

> **时间字段应使用明确的时区语义。所有标识字段应具有稳定格式。**

### 7.5 事件契约管理

事件契约应具备：事件名称 / 生产方 / 消费方 / 版本 / 字段定义 / 必填规则 / 兼容策略 / 示例 / 敏感字段标记 / 错误处理要求 / 重放规则。

> **事件契约应纳入版本控制。**
> **禁止仅通过口头约定或聊天记录维护消息字段。**

### 7.6 版本兼容 ⭐

**允许**：增加可选字段 / 增加不破坏旧消费者的元数据 / 在新版本中扩展可选能力。

**谨慎处理**：删除字段 / 修改字段类型 / 改变字段含义 / 将可选改为必填 / 修改枚举语义 / 修改时间和数值单位。

> **破坏性变更应创建新的事件版本，并制定生产方和消费方迁移计划。**

**兼容窗口（V1.0 已确立，保留）**：

```text
生产方在 N 版本开始发送新 schemaVersion
消费方必须先支持（N-1 与 N），再允许生产方切换
→ 消费方先行，生产方后切
```

> **原因**：若生产方先切，旧消费方会因不认识新版本而**拒绝全部事件**——**故障面是全局的**。

### 7.7 消息负载限制

**不建议直接放入**：大型文档正文 / 完整向量数据 / 大型二进制文件 / Provider Key / 长期访问 Token / 密码 / 大型 Trace 内容。

> 大型内容应使用**受控存储或受控 API 传递引用**。
> **引用本身也必须经过租户、权限、有效期和资源范围校验。**

---

## 8. Topic 与消息路由

### 8.1 Topic 归属 `【对齐 API 契约 L101】`

| Topic 类别 | 生产方 | 消费方 | 主要内容 |
|---|---|---|---|
| **`platform.ai.commands`** | Java | Python | 执行命令、处理命令 |
| Java Governance Event Topic | Java | Python | 发布、授权、删除等治理通知 |
| **`engine.platform.events`** | Python | Java | Execution / Step / Attempt / Usage / Delete ACK |
| Python Document Event Topic | Python | Java | Document 和 Generation 处理结果 |
| Python Evaluation Event Topic | Python | Java | Evaluation 结果 |

> ✅ `API契约` L101 已明确两个核心 topic：**命令 topic `platform.ai.commands`**；**事实 topic `engine.platform.events`**，**「各端独立最小生产/消费权限」**。
> **其余 Topic 数量、名称、Tag 和 Consumer Group 需根据消息规模和隔离要求进一步冻结。**

### 8.2 Topic 设计原则

**不能**：

- ❌ 一个 Topic 包含所有消息且没有类型约束。
- ❌ 每个业务事件都创建一个无必要的独立 Topic。
- ❌ **将租户 ID 直接作为无限增长的 Topic 名称。**
- ❌ 将消息版本完全依赖 Topic 名称表达。

**应综合**：生产方 / 消费方 / 消息类型 / 吞吐量 / 保留时间 / 消费顺序要求 / 重试策略 / 权限与安全隔离。

### 8.3 Consumer Group

```text
java-execution-projection-consumer
java-usage-fact-consumer
java-document-result-consumer

python-run-command-consumer
python-document-command-consumer
python-governance-event-consumer
```

> 名称仅为示例。
> **同一逻辑 Consumer 的多个实例应属于同一 Consumer Group**，以实现负载分担。
> **不同业务消费者需要独立处理同一事件时，应使用独立消费组**，而不是让一个消费者承担所有业务职责。

### 8.4 消息路由

至少支持：生产方 / 事件类型 / 业务领域 / 消费者组 / 租户上下文（必要时）。

> **Topic 和 Tag 只用于传输路由，不承担最终授权。**

### 8.5 MQ ACL 硬隔离 ⭐

> 来自 V1.0 §8，本篇保留：

| 端 | 生产权限 | 消费权限 |
|---|---|---|
| **Java** | ✅ 仅 `platform.ai.commands` | ✅ 仅 `engine.platform.events` |
| **Python** | ✅ 仅 `engine.platform.events` | ✅ 仅 `platform.ai.commands` |

> **Java 不得拥有向 `engine.platform.events` 生产的权限；Python 不得拥有向 `platform.ai.commands` 生产的权限。**
> **这不是「约定」，而是 MQ ACL 层面的硬隔离——即使代码写错，也无法越权发送。**

---

## 9. 消息顺序与并发控制

### 9.1 顺序原则 ⭐

> **本项目不承诺全局消息顺序。** 只对确实存在业务顺序要求的聚合建立**局部顺序约束**。

例如：同一个 Run 的状态事件 / 同一个 Document 的处理阶段事件 / 同一个 Generation 的构建事件 / 同一个 Usage 业务记录的修订事件。

### 9.2 分区键

**建议**：`aggregateType + ":" + aggregateId`

同一聚合的事件尽量路由到相同消息队列或有序消费分组。

> ⚠️ **具体 RocketMQ 有序消息能力和配置应通过 ADR 冻结。**

**具体选型（V1.0 已给，保留）**：

| 事件类型 | 建议分区键 |
|---|---|
| `RunStatusChanged` | `runId` |
| `UsageMeasured` | `runId` |
| `DocumentReady` / `DocumentDeleted` | `documentId` |
| `IndexGenerationReady` | `knowledgeBaseId` |

### 9.3 `aggregateVersion` 与两层保证

| 层次 | 机制 | 说明 |
|---|---|---|
| **传输层** | 分区键 | 同一键的消息进同一分区，**分区内有序** |
| **业务层** | `aggregateVersion` / `eventSeq` | **消费者自行判定新旧，忽略旧事件** |

> **不能依赖传输层顺序作为唯一保证**——Rebalance、重投、多分区都会破坏顺序。
> ✅ `API契约` L105「乱序按 `aggregateVersion`/`eventSeq` 忽略旧状态」。

### 9.4 乱序处理（5 步）

```text
1. 根据聚合版本识别事件顺序
2. 对重复旧事件执行幂等忽略
3. 对存在序号缺口的事件进入暂存或重试策略
4. 超过等待期限后执行状态查询或人工排查
5. 不允许旧事件覆盖更新状态
```

> 是否采用暂存表、重试队列或重新查询权威状态，**应由对应 Consumer 设计确定**。

### 9.5 并发消费

允许不同聚合并发消费。**同一聚合需要严格顺序时，必须防止多个消费者同时修改同一聚合状态。**

**数据库层应使用**：乐观锁 / 行级锁 / 条件更新 / 唯一约束 / 版本检查。

> **MQ 有序消费不能替代数据库并发控制。**
> **并发 + 重复投递是最危险的组合**：两条相同 `runId` 事件可能被两个实例同时处理。
> **禁止仅靠「先查再写」的应用层判断——并发下必然失效。**

---

## 10. 重试、失败和死信

### 10.1 错误分类

| 错误类别 | 示例 | 处理方式 |
|---|---|---|
| 瞬时错误 | 网络中断 | 有限重试 |
| Broker 错误 | Broker 暂时不可用 | Relay 重试 |
| 数据库错误 | 短暂连接失败 | 消费重试 |
| 业务校验失败 | 参数不合法 | 拒绝或业务失败事件 |
| 权限错误 | Delegation 无效 | 拒绝执行并记录 |
| 版本不兼容 | 消息结构无法识别 | 隔离并告警 |
| 资源暂不可用 | Provider 暂时不可用 | 按业务策略重试 |
| 不可恢复错误 | 永久配置错误 | 进入人工处理 |
| **外部副作用未知** | **请求超时但结果不确定** | **标记 `UNKNOWN`，禁止盲目重试** |

### 10.2 重试策略

```text
delay = min(initialDelay * 2 ^ retryCount, maxDelay) + jitter
```

**必须限制**：最大重试次数 / 最大重试时间 / 单个事件的并发处理数量 / 重试消息积压 / **重试风暴**。

> **指数退避 + 随机抖动** 是必须的——纯指数退避会让重试同步化，形成峰值。

### 10.3 Relay 重试（6 步）

```text
1. 记录错误 → 2. 更新重试次数 → 3. 计算下次重试时间
→ 4. 释放或等待 Lease 过期 → 5. 后续重新领取 → 6. 超过策略上限进入 DEAD
```

### 10.4 Consumer 重试（5 步）

```text
1. 本地业务事务失败 → 2. 不确认消息成功 → 3. 按 MQ/Consumer 策略重新投递
→ 4. 重复消息由 Inbox 保证幂等 → 5. 达到重试上限后进入死信处理流程
```

### 10.5 死信队列

**必须保留**：原始 `event_id` / `event_type` / `event_version` / 生产方 / Consumer Group / 失败次数 / 最后错误 / 首次失败时间 / 最后失败时间 / Trace ID。

**必须支持**：查询 / 分类 / 重新处理 / 人工忽略 / **处理结果审计**。

> **禁止未经排查直接批量重放所有死信。**

### 10.6 人工重放 ⭐

重放必须保留原始 `event_id` 和业务关联关系，或通过受控的重放封装记录**原事件与重放事件之间的关联**。

**必须防止**：重复扣费 / 重复创建 Run / 重复删除 / 重复执行 Tool 副作用 / 重复写入 Usage 账本。

> **对于已经进入 `UNKNOWN` 的外部副作用，不得通过人工重放绕过状态核验。**

---

## 11. 跨后端业务协调（6 条流程）

### 11.1 基本原则

> **Java 与 Python 之间不存在跨数据库原子事务。**

因此业务流程必须允许：异步完成 / 中间状态 / 重复消息 / 超时 / 补偿 / 人工介入 / 状态查询。

> **不能将两个数据库的更新假设为一个原子提交。**

### 11.2 Run 创建流程 ⭐

```text
React → Java：创建 Run
Java → platform_db：保存 Run + Outbox（同一事务）
platform_db → Java：本地事务提交
Java → React：返回 Run ID（此时 Python 可能尚未开始）
Java → RocketMQ：Relay 发布 Run Command
RocketMQ → Python：投递命令
Python → ai_engine_db：Inbox + 创建 Execution（同一事务）
Python → RocketMQ：ACK
Python → ai_engine_db：Execution 状态 + Outbox
Python → RocketMQ：Relay 发布 Execution Event
RocketMQ → Java：投递事件
Java → platform_db：Inbox + 状态投影（同一事务）
Java → React：查询或 SSE 获取状态
```

**关键约束**：

- **Java 创建 Run 后即可返回 Run ID。**
- **Python Execution 的创建是异步处理。**
- **Java 的 Run 状态投影不能假设 Python 已经开始执行。**
- **Python 执行事实以 Python 为准；Java 对外状态以 Java 投影为准。**
- **前端必须允许短暂的 `QUEUED` 或等待状态。**

### 11.3 Run 取消流程 ⭐

```text
用户请求取消 → Java 验证身份与取消权限 → Java 更新取消请求状态
→ Java 写入 Outbox → Relay 发布取消命令 → Python Inbox 消费
→ Python Runtime 检查执行状态 → Python 尝试安全取消
→ Python 发布取消结果 → Java Inbox 消费并更新状态投影
```

> **取消请求成功不代表 Python 已经完成取消。**

**需要区分**：`CANCEL_REQUESTED` / `CANCELING` / `CANCELED` / `CANCEL_REJECTED` / `UNKNOWN`

> ⚠️ **具体状态映射必须与 PRD、ARCH-002 和 ARCH-003 统一。**
> **已裁定**：`ADR-208` §5.1 Task 13 态含 `CANCEL_REQUESTED` + `CANCELED`；§5.2 Execution 9 态同样含二者。**本文的 `CANCELING` / `CANCEL_REJECTED` 未在裁定中出现，建议改用 `CANCEL_REQUESTED`**（见 §26.4）。

### 11.4 Document 处理流程

```text
Java 管理 Document 元数据 → Java 写入处理命令 Outbox → Python Inbox 消费
→ Python 执行解析、切片和 Embedding → Python 写入处理结果 Outbox
→ Java Inbox 消费 → Java 更新 Document 状态投影
→ 根据治理规则管理 Generation 激活
```

**重要**：

- Python 负责解析和索引执行；Java 负责元数据和生命周期治理。
- **Python 的处理完成不自动等于 Generation 激活。**
- **Generation 激活必须遵守 Java 的治理决策。**
- **前端不能自行将 Document 状态改为 `READY`。**

### 11.5 Generation 激活流程 ⭐

```text
Java 发出构建命令 → Python 构建 → Python 发布 GENERATION_BUILD_COMPLETED
→ Java 验证结果和治理条件 → Java 执行激活决策
→ Java 写入 GENERATION_ACTIVATED 事件 → Python 接收激活通知
```

> **Generation 的实际构建事实属于 Python。**
> **是否成为当前有效版本，由 Java 的治理和激活决策控制。**
> ✅ `数据字典` §4.1：「**可检索判定（两条件同时成立）**：`Java.active_generation_id == G` **AND** Python 投影状态(G) == `APPLIED`」。

### 11.6 Tool 审批流程 ⭐

```text
Python 请求高风险操作审批 → Java 接收审批请求 → Java 校验用户、资源和权限
→ 用户通过 React 完成真实审批 → Java 执行一次性 CAS 消费
→ Java 产生审批决策事实 → Python 获取或验证有效 Delegation
→ Python 根据授权执行 Tool
```

> **审批通过事件不应被视为可以无限期重放的授权凭据。**
> **一次性消费、资源绑定和过期控制必须由 Java 权威实现。**
> ✅ `ADR-207` + `数据字典` `ai_approval_consumption` 双 UK（一次性 + 幂等）。

### 11.7 Usage 流程 ⭐

```text
Python Model Attempt 完成 → Python 产生 Usage Fact → Python Outbox
→ RocketMQ → Java Inbox → Java 验证来源和幂等标识
→ Java 计价和入账 → Java Usage Ledger
```

**必须遵守**：

- 每个 Attempt 的 Usage Fact 具有**稳定唯一标识**。
- **Java 对 Usage Fact 幂等入账。**
- **`UNKNOWN` 不等于零。**
- **缺失 Usage Fact 不得自动解释为没有费用。**
- **重复 Usage Fact 不得重复入账。**
- 修正和补录必须有明确审计记录。

> ✅ `数据字典` L11「金额用 `NUMERIC(20,8)`+`currency`，usage 未知字段 `NULL`，**不以 0 代表未知**」；`ai_usage_record` UK `tenant,call,attempt`。

### 11.8 删除治理流程 ⭐

```text
用户请求删除 → Java 撤销访问权限 → Java 写入清理命令 Outbox
→ Python Inbox 消费 → Python 执行实际数据清理 → Python 发布清理 ACK
→ Java Inbox 消费 → Java 完成最终删除状态更新
```

> **在 Python 清理确认之前，不能把跨后端删除流程视为已经全部完成。**
> **若 Python 清理失败，应保持可识别的删除处理中或失败状态，并提供重试和审计能力。**
> ✅ `数据字典` §4：「Java 文档 **DELETING 立即撤授权**；Python 以幂等命令删…并 **ACK**，Java 才最终 `DELETED`；**删除漏项通过 manifest/Outbox 对账修复**」。

---

## 12. 安全通信架构

### 12.1 服务身份

Java 和 Python **必须具有独立服务身份**。通信必须验证：调用方身份 / 目标服务身份 / 请求来源 / **消息生产方** / 消息完整性 / 消息适用环境。

> 建议使用 TLS，并根据部署环境评估 mTLS。

### 12.2 服务间认证

> **不能因为消息来自内部 Broker 就认为消息天然可信。**

**Consumer 必须验证**：消息来源 / 事件类型是否允许 / 事件版本是否支持 / 租户上下文是否有效 / 业务资源是否匹配。

> ✅ `API契约` L103：「**受信任 producer 仍需租户/版本核验**」。

### 12.3 Delegation

> **Java 是唯一身份和授权权威。Python 通过服务身份和短期 Delegation 验证执行授权。**

**Delegation 应绑定**：`audience` / `user` / `tenant` / `run` / `manifest` / `actions` / `resources` / `iat` / `exp` / `jti`

> **Manifest 冻结非秘密配置版本和 Hash，但不冻结权限。**
> **权限变化后，Python 不能仅凭创建 Run 时的授权状态继续无限期执行。**

> ⚠️ `ADR-206` 明确：**Token 格式、签名算法、证书体系尚未冻结**（`BLOCK-ADR206-001..005`）。**本文不虚构具体算法。**

### 12.4 Delegation 与消息安全 ⭐

**不得将长期访问凭据或永久 Token 放入 MQ 消息。**

对于需要 Delegation 的异步命令：

- 消息应携带**必要的业务关联标识**。
- **不应把长期凭据持久化到 Outbox。**
- Delegation 应按**受控方式获取或验证**。
- 必须绑定目标服务、Run、租户和资源范围。
- 必须校验有效期。
- **必须防止重放。**
- **不得因为消息重放就重新获得授权。**

> 如果必须在消息中传递短期签名授权材料，**应先完成安全评审**，明确其持久化、日志、过期、撤销和重放防护策略。

### 12.5 消息完整性

根据部署安全要求评估：TLS 传输加密 / **Broker ACL** / 生产者身份验证 / 消费者身份验证 / 消息签名或完整性校验 / 敏感字段脱敏 / 消息保留策略。

### 12.6 租户隔离 ⭐

> **`tenant_id` 是业务隔离上下文，不是权限证明。**

**Consumer 必须验证**：

```text
1. tenant_id 与资源归属一致
2. 资源属于允许操作的租户
3. 当前服务身份允许处理该消息
4. 关联 Delegation 的租户与 Run 一致
```

> **禁止仅凭消息中的 `tenant_id` 就允许访问资源。**

---

## 13. 故障恢复设计

### 13.1 故障类型

| 故障 | 影响 | 恢复机制 |
|---|---|---|
| Java API 宕机 | 无法创建新业务请求 | 服务恢复后重试 |
| Python API 宕机 | 同步内部调用失败 | 有限重试和降级 |
| Java Relay 宕机 | Java 消息积压 | Relay 恢复后继续扫描 |
| Python Relay 宕机 | Python 事件积压 | Relay 恢复后继续扫描 |
| MQ 宕机 | 消息无法投递 | **Outbox 保留待发** |
| Consumer 宕机 | 消息积压 | 消费者恢复后继续消费 |
| 数据库宕机 | 本地事务失败 | 数据库恢复后重试 |
| **重复投递** | **可能重复处理** | **Inbox 幂等** |
| **消息乱序** | **状态可能错误覆盖** | **`aggregateVersion` 检查** |
| 长时间处理失败 | 消息无法正常消费 | 重试和 DLQ |
| **外部副作用结果未知** | **无法确定是否成功** | **`UNKNOWN` 和核验流程** |

### 13.2 MQ 不可用

```text
✅ 业务事实仍可在本地事务中提交 Outbox
✅ Relay 不得丢弃未发布记录
✅ Relay 应进行有限退避重试
✅ 监控 Outbox 积压
✅ MQ 恢复后继续投递
```

> 是否允许特定业务在 Outbox 积压达到阈值后**拒绝新请求**，需根据业务 SLA 和存储容量制定策略。

### 13.3 Consumer 不可用

```text
✅ 消息在 Broker 中等待
✅ Outbox 已发布状态不应被回滚
✅ Consumer 恢复后继续消费
✅ 通过 Inbox 防止重复处理
✅ 对积压超过阈值的情况发出告警
```

### 13.4 消费处理超时 ⭐

**如果 Consumer 执行耗时较长**：

- **不应在 MQ 消费线程中无限阻塞。**
- 应明确处理超时策略。
- **应避免消息可见性超时导致无控制重复执行。**
- **对长任务采用「创建本地 Execution/Job 后快速 ACK」的模式。**
- 后续执行由本地 Worker 管理。

> **MQ Consumer 不应承担完整的 Agent 或 Document 长任务生命周期。**
> ✅ 与 `ARCH-003` §5「Worker Claim + Lease」分工一致。

### 13.5 数据库恢复

**恢复后应检查**：Outbox 待发布数量 / `CLAIMED` 过期记录 / Inbox 未完成记录 / Consumer 重试状态 / DLQ 积压 / **业务状态与事件状态的一致性**。

> **必须有可重复执行的恢复脚本或运维操作规范。**

---

## 14. 一致性与状态投影

### 14.1 双后端数据所有权

| 数据类别 | 权威方 |
|---|---|
| Tenant / User / Organization | **Java** |
| RBAC / ACL / 授权 epoch | **Java** |
| Provider / Model 配置 | **Java** |
| Prompt 模板和版本 | **Java** |
| KB / Document 元数据 | **Java** |
| Agent / Tool / Workflow 定义和发布版本 | **Java** |
| Run 创建与取消授权 | **Java** |
| **Usage Ledger** | **Java** |
| **Execution** | **Python** |
| **Step / Attempt** | **Python** |
| **Checkpoint** | **Python** |
| **执行事件** | **Python** |
| **Provider Usage 原始事实** | **Python** |
| **Document 解析与切片结果** | **Python** |
| **Generation 构建事实** | **Python** |
| **Evaluation 执行结果** | **Python** |

> ✅ 与 `ARCH-001` §5.2「15 类数据唯一管理方表」完全一致。

### 14.2 状态投影

Java 可维护 Python 执行状态的投影，以便对外提供统一业务 API。**但是**：

- **投影不是 Python Execution 的替代品。**
- 投影必须可追溯到来源事件。
- 投影需要处理重复和乱序。
- 投影不应改变 Python 原始执行事实。
- **投影丢失时应有重建或核验路径。**

### 14.3 最终状态判定（6 步）

```text
1. 识别最后处理的事件 ID 和聚合版本
2. 检查消息积压
3. 检查 Inbox
4. 必要时通过受控内部 API 查询 Python 权威状态
5. 根据正式状态转换规则修复 Java 投影
6. 记录修复操作和审计信息
```

> **不能通过随意修改 Java 投影来掩盖 Python 执行事实。**

---

## 15. 消息保留与清理 ⭐ **V2.1 新增**

### 15.1 Outbox 保留

**需要明确**：保留期限 / 归档策略 / 清理批次 / 清理锁 / 数据库容量阈值 / 审计和排障要求。

> **未发布、重试中、死信状态的 Outbox 不得被普通清理任务直接删除。**

### 15.2 Inbox 保留 ⭐

**Inbox 记录承担幂等防重放职责。清理前必须评估**：

```text
1. MQ 最大重放窗口
2. DLQ 人工重放窗口
3. 业务幂等要求
4. 消费者恢复窗口
5. 业务数据唯一约束
6. 历史事件重复到达风险
```

> **不能仅按固定天数删除 Inbox 而忽略后续重放。**
> **如果需要缩短 Inbox 保留期限，应有额外的业务幂等保护。**

> ⚠️ **这是最容易被忽略的陷阱**：Inbox 清理过早 + 死信重放 = **重复执行业务**。

### 15.3 MQ 消息保留

> **MQ 保留策略不能替代数据库事实保留策略。**

**需要明确**：正常消息保留时间 / 重试消息保留时间 / DLQ 保留时间 / 消息大小限制 / 消息过期策略 / 消息归档要求。

> 具体数值应通过**容量评估和 ADR 冻结**。

---

## 16. 可观测性

### 16.1 核心指标

**Outbox**：`outbox_pending_count` / `outbox_claimed_count` / `outbox_retry_count` / `outbox_dead_count` / **`outbox_oldest_pending_age`** / `outbox_publish_latency` / `outbox_publish_failure_total`

**Inbox**：`inbox_received_total` / `inbox_processed_total` / **`inbox_duplicate_total`** / `inbox_failed_total` / `inbox_processing_latency` / `inbox_unprocessed_count`

**MQ**：`topic_message_backlog` / **`consumer_lag`** / `message_retry_total` / `dead_letter_count` / `broker_publish_latency`

> ⚠️ **`eventId`、`runId`、`commandId` 等高基数值不得作为 Prometheus 指标标签**（`ARCH-002` §18）。它们只能进日志与 Trace。

### 16.2 日志字段

**应包含**：`event_id` / `event_type` / `event_version` / `producer` / `consumer_group` / `aggregate_type` / `aggregate_id` / `tenant_id`（按脱敏策略）/ `correlation_id` / `causation_id` / `trace_id` / `retry_count` / `error_code`

**禁止记录**：Provider Key / 永久 Token / 密码 / **完整 Delegation 秘密** / 未脱敏敏感正文 / 不必要的个人数据。

### 16.3 Trace

```text
Java API Request → Java Transaction → Java Outbox → MQ Publish
→ Python Consumer → Python Execution → Python Outbox → MQ Publish
→ Java Consumer → Java Projection
```

> **Trace Context 应通过消息 Envelope 传播。**
> **事件重放时应保留原始业务关联 ID，并记录重放操作的独立 Trace 信息。**

### 16.4 告警（11 项）

Outbox 积压持续增长 / **最老待发送事件超阈值** / Relay 连续发布失败 / Inbox 失败率升高 / Consumer Lag 超阈值 / **DLQ 出现消息** / 事件版本不兼容 / **同一聚合持续发生版本缺口** / **Usage Fact 长时间未入账** / **删除 ACK 超时** / **Run 取消请求长期未完成**。

> **阈值应由实际业务 SLA 和容量测试确定，本文不虚构固定数值。**

---

## 17. 数据库与模块边界

### 17.1 Java 数据库边界

`platform_db` **只由 Java Platform 管理**。

**允许**：Java 业务表 / Java Outbox / Java Inbox / Java 状态投影 / Java Usage Ledger / Java 审计和治理数据。

**禁止**：❌ Python 直接连接 / ❌ Python 直接读写 Java Outbox / ❌ Python 直接写 Java Inbox / ❌ Python 直接修改 Java 业务表。

### 17.2 Python 数据库边界

`ai_engine_db` **只由 Python AI Engine 管理**。

**允许**：Execution / Step / Attempt / Checkpoint / 执行事件 / Python Outbox / Python Inbox / Document 处理事实 / Generation 构建事实 / Provider Usage 原始事实。

**禁止**：❌ Java 直接连接 / ❌ Java 直接写 Python Outbox / ❌ Java 直接写 Python Inbox / ❌ Java 直接修改 Python 执行表。

### 17.3 数据访问规则

```text
✅ Java Domain → Java Repository → platform_db
✅ Python Runtime → Python Repository → ai_engine_db

跨后端业务数据只能通过：
  - Java Public API
  - 经过认证的内部 API
  - RocketMQ 消息

❌ 禁止跨库 JOIN 和跨库 FK
```

> ✅ 设计真源：`ADR-203`（`CONFIRMED`）。

---

## 18. 测试架构

### 18.1 Outbox 测试（10 项）

1. 业务事务成功，Outbox 成功
2. **业务事务回滚，Outbox 不存在**
3. **Outbox 写入失败，业务事务回滚**
4. Relay 多实例并发领取
5. **Relay 发布成功但状态更新失败**
6. Lease 过期重新领取
7. **Fencing Token 拒绝旧 Relay**
8. MQ 不可用时保留待发布消息
9. 发布重试
10. 死信处理

### 18.2 Inbox 测试（10 项）

1. 首次消息正常消费
2. **重复消息幂等**
3. **Inbox 与业务更新原子提交**
4. 本地事务失败后可重试
5. **数据库提交成功但 ACK 失败**
6. 消费者重启
7. 多实例并发消费
8. 同一聚合乱序
9. 事件版本不兼容
10. 死信人工重放

### 18.3 跨后端集成测试（12 项）

Java 创建 Run，Python 创建 Execution / Python Execution 事件回传 Java / Java 取消 Run，Python 安全处理 / Document 处理完成回传 / Generation 构建与激活分离 / 高风险 Tool 审批 / **Usage Fact 幂等入账** / 删除治理和 ACK / Delegation 过期 / **权限撤销后拒绝执行** / MQ 故障恢复 / **Python Worker 崩溃后的恢复**

### 18.4 一致性测试（7 项）

- Java 与 Python **不存在跨库写入**。
- Outbox 与本地业务数据**处于同一事务**。
- Inbox 与本地业务更新**处于同一事务**。
- **MQ 重复投递不会重复产生业务副作用**。
- **状态投影不会被旧事件覆盖**。
- **`UNKNOWN` 不会被误判为 `FAILED` 或 `SUCCESS`**。
- **Usage Fact 不会重复入账**。

### 18.5 测试环境要求

> **建议使用真实 PostgreSQL 和真实或兼容的 RocketMQ 测试环境。**

**Mock 可以用于单元测试，但不能代替以下集成验证**：

- **Broker ACK**
- **消息重复投递**
- **Consumer 重试**
- **DLQ**
- 多实例并发
- **Broker 故障恢复**
- **数据库事务边界**

> **测试结果必须区分 `PASS`、`FAIL`、`BLOCKED`、`NOT_RUN`。**

---

## 19. 部署与运行架构 ⭐ **V2.1 新增**

### 19.1 进程划分

**Java**：

```text
java-platform/
├── public-api
├── internal-api
├── domain-services
├── outbox-relay
└── mq-consumers
```

**Python**：

```text
python-ai-engine/
├── internal-api
├── execution-runtime
├── workers
├── outbox-relay
└── mq-consumers
```

> 以上是**逻辑进程划分**，不要求每个模块都立即独立部署。

### 19.2 独立扩缩容

**应具备独立扩缩容能力**：Java API / **Java Outbox Relay** / Java MQ Consumer / Python API / Python Worker / **Python Outbox Relay** / Python MQ Consumer。

> 具体部署拆分可根据实际吞吐量和资源情况**逐步实施**。

### 19.3 配置管理

**必须集中管理**：Broker 地址 / Topic / Consumer Group / 发布超时 / 消费超时 / 重试策略 / 批量大小 / 并发度 / 消息保留策略 / 安全认证配置。

> **敏感认证信息应通过受控秘密管理机制注入，不得硬编码在前端或普通配置文件中。**
> ✅ 与 `ARCH-004` §19.2「**VITE 变量全部视为公开配置**」一致。

### 19.4 发布顺序（兼容性发布 6 步）

```text
1. 定义新事件契约
2. 先发布兼容的消费者
3. 验证消费者支持新版本
4. 发布生产方
5. 观察消息处理情况
6. 清理旧版本兼容逻辑
```

> **禁止先发布破坏性消息生产方，再要求旧消费者立即理解新结构。**
> ——理由同 §7.6：故障面是全局的。

---

## 20. 实施阶段（6 Phase）

> ⚠️ **本节 Phase 1～6 属 `PLAN-001` 的【第九阶段：正式开发与交付】。** 当前处于**第二阶段【系统架构设计】**，本节尚未进入执行。

| Phase | 工作内容 | 验收 |
|---|---|---|
| **1** | 通信基础设施（消息客户端、Broker 认证、基础 Topic、服务身份、Envelope、Trace 传播） | 双后端能安全收发测试消息 / 字段统一定义 / Trace 可跨 MQ |
| **2** | **双后端 Outbox / Inbox**（含 Relay、Consumer、幂等约束、Lease、Fencing） | **本地事务一致性通过** / 多 Relay 并发测试通过 / 重复消息不重复产生业务效果 / Broker 故障恢复后消息可继续处理 |
| **3** | Run 与 Execution 通信（创建命令、Execution 创建、事件回传、取消命令、状态投影） | **Run 与 Execution 边界明确** / 取消请求可异步恢复 / 投影正确处理重复和乱序 |
| **4** | Document / Generation 通信 | **处理与激活分离** / 失败可恢复 / Java 不直接改 Python 数据 / Python 不直接改 Java 元数据 |
| **5** | 治理、Usage 和删除（审批、Usage Fact、账本、授权变化、清理命令、ACK） | **高风险审批必经 Java** / **Usage 幂等入账** / **`UNKNOWN` 不误判为零** / **删除流程完整 ACK 和审计** |
| **6** | 可靠性与运维（DLQ、人工重放、积压监控、故障恢复、保留归档、容量测试） | 消息故障有恢复路径 / **重放不产生重复业务副作用** / 关键积压指标可观测 / 故障操作可审计 |

---

## 21. 架构验收标准（22 项）

| 编号 | 验收内容 | 通过条件 |
|---|---|---|
| `COMM-ACC-001` | Outbox 归属 | **Java 和 Python 各自拥有本地 Outbox** |
| `COMM-ACC-002` | Inbox 归属 | **Inbox 由消费方管理** |
| `COMM-ACC-003` | 本地事务 | **Outbox 与本地业务数据原子提交** |
| `COMM-ACC-004` | 消费事务 | **Inbox 与本地业务更新原子提交** |
| `COMM-ACC-005` | 数据隔离 | **不存在跨数据库写入** |
| `COMM-ACC-006` | Relay | 支持多实例领取和故障恢复 |
| `COMM-ACC-007` | **Fencing** | **旧 Relay 无法覆盖新领取状态** |
| `COMM-ACC-008` | 投递语义 | **至少一次投递，消费幂等** |
| `COMM-ACC-009` | 消息契约 | Envelope 和版本策略统一 |
| `COMM-ACC-010` | 顺序处理 | 聚合顺序和版本检查明确 |
| `COMM-ACC-011` | 重试 | 瞬时错误具备有限重试 |
| `COMM-ACC-012` | 死信 | DLQ 可查询、审计和受控重放 |
| `COMM-ACC-013` | 服务身份 | 双后端通信具备身份验证 |
| `COMM-ACC-014` | **Delegation** | **执行授权动态验证** |
| `COMM-ACC-015` | Run | 创建和取消具备完整异步流程 |
| `COMM-ACC-016` | Document | **处理和激活职责分离** |
| `COMM-ACC-017` | Tool | **高风险审批由 Java 权威完成** |
| `COMM-ACC-018` | Usage | **Java 是唯一 Usage 账本** |
| `COMM-ACC-019` | 删除 | **清理 ACK 和最终状态可追踪** |
| `COMM-ACC-020` | 可观测性 | Outbox、Inbox、MQ、Trace 可观测 |
| `COMM-ACC-021` | 故障恢复 | MQ、Relay、Consumer 故障可恢复 |
| `COMM-ACC-022` | **文档一致性** | **ARCH-001～ARCH-004 与本篇无冲突** |

---

## 22. 跨文档依赖与同步要求

### 22.1 同步矩阵（含执行状态）

| 文档 | 需同步内容 | 状态 |
|---|---|---|
| **ARCH-001** | 双后端通信总体模型 / 同步 API 与异步 MQ 职责 / 双后端独立 Outbox·Inbox / MQ 仅负责传输 / 禁止跨库写入 | ✅ **已同步**（§14 已标 ARCH-005 为 V1.0；V2.1 需再核） |
| **ARCH-002** | ① Java Outbox 属 Java Platform ② 位于 `platform_db` ③ Java Inbox 位于 `platform_db` ④ Relay 只发 Java 事实 ⑤ Consumer 消费 Python 事件 ⑥ Java 是 Run 创建·取消授权·状态投影权威 ⑦ Java 是 Usage 唯一账本 ⑧ Java 不修改 `ai_engine_db` | ✅ **已同步**（§7.2 表所有权 + §24.2） |
| **ARCH-003** | ① Python Outbox 属 Python ② 位于 `ai_engine_db` ③ Python Inbox 位于 `ai_engine_db` ④ Relay 只发 Python 执行事实 ⑤ Consumer 消费 Java 命令 ⑥ Python 是 Execution·Step·Attempt·Checkpoint 权威 ⑦ Python 产生 Usage 原始事实 ⑧ Python 不修改 `platform_db` | ✅ **已同步**（§15.2 / §16.5） |
| **ARCH-004** | 只调 Java Public API / 不直连 MQ / 不直连 Python 内部 API / 状态经 Java API 或 SSE / SSE 断开不取消 Run / 浏览器不能直建 Python Execution | ✅ **已同步**（§2.3 + 附录五条硬约束） |
| `DOC-002` | `DEP-PRD-109` / `DEP-ARCH-001..010` 状态 | ✅ **已标记** |
| ADR 系列 | 是否需要正式 ADR | ✅ **判定不新建**，关联 `ADR-208`（见 §22.3） |

### 22.2 `DEP-PRD-109` 关闭条件（逐项验证）⭐

> **用户明确要求：「ARCH-005 输出不等于 `DEP-PRD-109` 自动关闭。必须完成相关文档同步，并检查是否还有相互矛盾的表述，才能关闭该依赖。」**

| # | 关闭条件 | 状态 | 证据 |
|---|---|---|---|
| 1 | ARCH-005 评审通过 | ⏳ **待评审** | 本文 `DRAFT` |
| 2 | ARCH-002 完成 Java Outbox/Inbox 同步 | ✅ | §7.2 表所有权 + §24.2 已裁定 |
| 3 | ARCH-003 完成 Python Outbox/Inbox 同步 | ✅ | §15.2 + §16.5 指向本文 §3.1 |
| 4 | ARCH-001 完成总体架构同步 | ✅ | §14 已标 ARCH-005 V1.0；§6.3 Outbox/Inbox |
| 5 | 相关 DB 文档表归属无冲突 | ⚠️ **部分** | `数据字典` §4.4 租约已定版；**但 Outbox 状态名与 Inbox UK 有两套**（见 §26.1/§26.2） |
| 6 | 相关 ADR 决策和消息契约引用一致 | ⚠️ **部分** | `ADR-208` 已双向关联；**但 Envelope 字段名两套**（见 §26.3） |
| 7 | **不存在跨库写入或共享 Outbox 的残留描述** | ✅ | 已用正则扫描 4 份 ARCH 文档，3 处命中均为「原问题」历史陈述 |

**当前判定**：**条件 1/5/6 未完全满足，`DEP-PRD-109` 状态保持 `已裁定（原则）`，但关闭标记应为「原则已定、细节待统一」。**

> **诚实说明**：V1.0 阶段我将其标为 `CLOSED`。**按用户本轮更严格的验收标准，应回退为「原则已定，待 3 项细节统一后正式 CLOSED」。** 见 §26 的三项残留差异。

### 22.3 ADR 关联：不新建 ADR，关联 `ADR-208`

**判定**：

| 考量 | 说明 |
|---|---|
| 已有 `ADR-208` | 《PlatformTask 与 Outbox 可靠消息投递设计》已定义 Outbox 架构、状态机、Relay 租约、Inbox 去重 |
| 本文补充的是**归属**，不是机制 | `ADR-208` §6 定义「怎么发」，本文 §3 定义「谁拥有表」——**同层细化，不是新决策方向** |
| 避免 ADR 膨胀 | 若每个细化都建 ADR，ADR 会退化为第二套架构文档 |

> ✅ 已在 `ADR-208` §19.1「影响文档」中列入 ARCH 系列，并注明「**Outbox/Inbox 归属以 ARCH-005 §3 为准**」。

---

## 23. 待 ADR 冻结事项（12 项）

| 编号 | 决策事项 | 当前基线 | 状态 |
|---|---|---|---|
| `COMM-DEC-001` | 消息中间件 | RocketMQ | 待确认具体版本与配置 |
| `COMM-DEC-002` | Outbox 物理表结构 | 双数据库独立表 | 待 DB 文档冻结 |
| `COMM-DEC-003` | Inbox 物理表结构 | 双数据库独立表 | 待 DB 文档冻结 |
| `COMM-DEC-004` | Relay 领取机制 | Lease + Fencing | 待实现方案冻结 |
| `COMM-DEC-005` | 消息 Envelope | 统一 Envelope | **待 Schema 冻结**（见 §26.3） |
| `COMM-DEC-006` | Topic 划分 | 按领域和方向划分 | 待容量与隔离评估 |
| `COMM-DEC-007` | Consumer Group | 按逻辑消费者划分 | 待冻结 |
| `COMM-DEC-008` | 重试和 DLQ | 有限重试 + 人工处理 | 待参数冻结 |
| `COMM-DEC-009` | 消息顺序 | 聚合级顺序 | 待 RocketMQ 配置冻结 |
| `COMM-DEC-010` | Delegation 传递 | 不持久化长期凭据 | 待安全方案冻结 |
| `COMM-DEC-011` | Outbox/Inbox 保留 | 受控保留与归档 | 待生命周期策略冻结 |
| `COMM-DEC-012` | 事件 Schema 管理 | 版本化契约 | 待工程工具冻结 |

> **这些待决事项不影响双后端 Outbox/Inbox 归属原则，但会影响后续详细实现。**

---

## 24. 当前实现状态与目标架构差距

**本文定义目标通信架构，不代表当前代码已经实现。**

**在未完成代码和测试核验之前，不能声称以下能力已经具备**：

- Java Outbox 完整实现
- Python Outbox 完整实现
- 双后端 Inbox 完整实现
- **多 Relay 并发领取**
- **Lease 和 Fencing**
- 消息契约自动兼容检查
- 完整 DLQ 人工重放流程
- 全量跨后端事件链路
- **完整 Delegation 动态校验**
- **Usage Fact 端到端幂等入账**
- **删除 ACK 闭环**
- 故障注入和恢复测试

> **必须通过数据库结构、实际代码、配置和自动化测试证明实现状态。**
> 实施状态唯一真源：`02-系统架构/现状与迁移.md`。

> ⚠️ 补充：`现状与迁移.md` 记录「**MQ/Outbox/Inbox 可靠链路尚未真实集成**」，与本节一致。

---

## 25. 与既有文档的真源对照

| 内容 | 唯一真源 | 本文角色 |
|---|---|---|
| 事件信封字段 | **`API契约` L103** | 摘要（字段名差异见 §26.3） |
| 命令/事实清单 | **`API契约` L105** | 摘要（✅ 方向完全一致） |
| MQ 主题名与 ACL | **`API契约` L101** | 引用（✅ 完全一致） |
| Outbox 状态机 | **`ADR-208` §6.2.1** | **有差异**（见 §26.1） |
| Relay 租约/Fencing | **`数据字典` §4.4** + `ADR-208` §6.4 | 引用 + CAS 示例 |
| Task/Execution 关系 | **`ADR-208` §4** | 不重复 |
| Delegation 字段 | **`ADR-206`** | 摘要 |
| 审批一次性消费 | **`ADR-207`** | 摘要 |
| 跨库隔离 | **`ADR-203`** | 引用 |
| 表字段与 UK | **`数据字典`** | 引用（**UK 差异见 §26.2**） |
| **Outbox/Inbox 归属** | **本文 §3（首定义）** | **本文即真源** |

> ⚠️ **本文唯一「首定义」的内容是 §3 的归属裁定与 §3.8 归属矩阵。** 其余全部为摘要与引用，**不构成第二真源**。

---

## 26. 需在阶段三统一的三项残留差异 ⭐ **关键，必读**

> **这三项是 `DEP-PRD-109` 无法立即标 `CLOSED` 的直接原因。**
> 它们**不影响归属原则**，但会导致实现时不知道用哪一套名字。

### 26.1 Outbox 状态名：两套

| 来源 | 状态集 |
|---|---|
| **`ADR-208` §6.2.1** | `PENDING` / `PUBLISHING` / `PUBLISHED` / `FAILED` / `SKIPPED` |
| **本文 §4.5** | `PENDING` / `CLAIMED` / `PUBLISHED` / `RETRY` / `DEAD` |

**差异**：

- `PUBLISHING` vs `CLAIMED`：语义相同（已领取正在发布），**名称不同**
- `FAILED`(终态) vs `RETRY`(非终态) + `DEAD`(终态)：**语义切分不同**
- `SKIPPED`：本文无对应

**建议**：**以 `ADR-208` §6.2.1 为准**（它是 Outbox 状态机的指定真源），本文 §4.5 标注为「备选命名」。

> **登记 `DEP-ARCH-011`。**

### 26.2 Inbox 唯一键：两套

| 来源 | UK |
|---|---|
| **`数据字典`** `platform_inbox` | `tenant, event, producer` |
| **`数据字典`** `engine_inbox` | `tenant, command, producer` |
| **本文 §6.3** | `(consumer_name, event_id)` |
| **`ADR-208` §7.1** | `(consumer_name, message_id)` |

**差异**：

- 数据字典方案含 `tenant` 与 `producer`，**不含 `consumer_name`**
- 本文与 ADR-208 含 `consumer_name`，**不含 `tenant`/`producer`**

**语义影响**：

- 数据字典方案下，**同一 event 被两个不同逻辑 Consumer 消费时，第二个会被误判为重复**（因 UK 不含 `consumer_name`）——**这是真实缺陷**
- 本文方案下，**跨租户 event_id 碰撞**（若 event_id 不含租户前缀）无法被 UK 拦截

**建议**：**采用 `(tenant_id, consumer_name, event_id)`**，同时解决两个问题。

> **登记 `DEP-ARCH-012`。**

### 26.3 Envelope 字段名：两套

| 来源 | 字段 |
|---|---|
| **`API契约` L103** | `schemaVersion` / `eventId` / `commandId?` / `producer` / `type` / `tenantId` / `runId?` / `aggregateVersion` / `manifestHash` / `occurredAt` / **`traceparent`** / `payloadRef` |
| **本文 §7.3** | `eventId` / `eventType` / **`eventVersion`** / `producer` / `occurredAt` / `publishedAt` / `tenantId` / **`aggregateType`** / `aggregateId` / `aggregateVersion` / **`correlationId`** / **`causationId`** / **`traceId`** / `payload` |

**差异**：

- `schemaVersion` vs `eventVersion`（同名不同名）
- `type` vs `eventType`
- 契约无 `aggregateType`/`aggregateId`（只有 `runId`）
- 契约用 `payloadRef`（引用），本文用 `payload`（内联）
- 契约用 `traceparent`（W3C），本文用 `traceId`
- 本文独有 `correlationId`/`causationId`/`publishedAt`

**建议**：**以 `API契约` L103 为准**。本文 §7.3 的 JSON 仅作**概念示意**，须加显式标注。

> **登记 `DEP-ARCH-013`。**

### 26.4 取消状态：`CANCELING` / `CANCEL_REJECTED` 未在裁定中

本文 §11.3 列出 `CANCEL_REQUESTED` / **`CANCELING`** / `CANCELED` / **`CANCEL_REJECTED`** / `UNKNOWN`。

**但已裁定**（`ADR-208` §5.1/§5.2）只有 `CANCEL_REQUESTED` + `CANCELED`。

**建议**：**改为 `CANCEL_REQUESTED` + `CANCELED`**，`CANCELING` 语义由 `RUNNING` + `CANCEL_REQUESTED` 共同表达，`CANCEL_REJECTED` 归入 `FAILED` 或事件详情。

> **登记 `DEP-ARCH-014`。**

---

## 27. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0** | 2026-12-14 | 首版；**裁定 Outbox/Inbox 归属（§2）**；回应 `DEP-PRD-109` + `DEP-ARCH-001`～`010` 共 11 项；给出 Relay CAS + Fencing 示例、版本兼容策略、分区键选型、消费方复核五步、九项可观测指标 | 历史基线 |
| **V2.1** | **2026-12-14** | **保留 V1.0 全部裁定**，增补 10 项：§3.8 归属矩阵 / §11 六条跨后端流程 / §15 消息保留与清理 / §19 部署运行架构 / §20 实施阶段 / §21 22 项验收 / §1.2 原则编号化 `COMM-001~010` / §4.5-4.6 Outbox 数据模型 / §8 Topic 与 Consumer Group / §7.6 版本兼容细化；**新增 §26 三项残留差异**（Outbox 状态名 / Inbox UK / Envelope 字段名）+ §26.4 取消状态；**并将 `DEP-PRD-109` 从 `CLOSED` 回退为「原则已定、细节待统一」** | **DRAFT** |

---

## 28. 文档状态声明

**当前版本：V2.1-DRAFT**

**本篇已经明确**：双后端通信总体架构 / Java·Python 各自 Outbox 所有权 / Inbox 由消费方管理 / 数据库归属 / 本地事务边界 / Relay 和 Consumer 职责 / 至少一次投递与消费幂等 / 消息契约与版本策略 / 跨后端 Run·Document·Generation·Tool·Usage·删除六条流程 / 故障恢复·安全·可观测性·测试要求。

**本文不代表**：所有 ADR 已冻结 / 所有 Topic 已创建 / Outbox·Inbox DDL 已完成 / 双后端通信代码已完成 / **`DEP-PRD-109` 已正式关闭** / 架构验收已通过。

> **后续应根据本文同步相关架构文档、数据库设计、ADR 和需求追踪记录。**

---

**本篇核心结论**

> **业务事实由产生方拥有，Outbox 随产生方归属，Inbox 随消费方归属，MQ 只负责传输。**

---

## 附录：`DEP-PRD-109` 当前真实状态

| 项 | 状态 |
|---|---|
| **归属原则** | ✅ **已裁定并稳定**（Java 与 Python 各拥 Outbox；Inbox 归消费方；不跨库） |
| **文档同步** | ✅ ARCH-001/002/003/004 全部同步完成 |
| **矛盾表述扫描** | ✅ 零违规（3 处命中均为历史陈述） |
| **三项细节统一** | ❌ **未完成**（Outbox 状态名 / Inbox UK / Envelope 字段名） |
| **正式关闭** | ⏸ **不宜立即关闭**，应标「原则已定、细节待阶段三统一」 |

> **这比标 `CLOSED` 更准确。** 因为如果现在关闭，三项残留差异会在阶段三 DDL 时以「到底用哪套名字」的形式重新出现，届时更难追溯。**登记为 `DEP-ARCH-011/012/013/014` 四项，待阶段三统一后一并关闭。**