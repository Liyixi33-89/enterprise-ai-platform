# ADR-207：Approval 审批状态机、一次性消费与并发安全设计

| 属性 | 内容 |
|---|---|
| ADR 编号 | ADR-207 |
| 项目 | 企业级 AI Agent / RAG 平台 |
| 架构基线 | V2.0-DUAL |
| 文档治理版本 | V3.0 |
| 决策主题 | 审批状态机、一次性消费、并发安全 |
| 决策状态 | `CONFIRMED` |
| 文档状态 | `DRAFT` |
| 实现状态 | `NOT_VERIFIED` |
| 验收状态 | `NOT_ACCEPTED` |
| ADR 生命周期 | `OPEN` |
| 关联 ADR | ADR-201、ADR-204、ADR-205、ADR-206、ADR-208、ADR-209、ADR-210、ADR-211、ADR-212 |

## 1. 背景与问题

企业级 AI Agent / RAG 平台中，部分操作具有明显的安全风险或业务影响，例如：

- Agent 调用外部系统执行写操作。
- Tool 修改第三方业务数据。
- Workflow 执行资金、订单或权限相关操作。
- Agent 访问高敏感知识库。
- 执行超出常规预算的模型调用。
- 管理员批准高风险任务继续执行。

这些操作不能仅依赖 Python Runtime 内部判断是否允许执行，必须由 Java Platform 统一管理审批状态和审批消费结果。

当前架构中还存在几个容易混淆的概念：

1. 用户批准某项操作，不代表 Python 已经成功执行。
2. LangGraph interrupt 只是 Runtime 的暂停机制，不代表业务审批已经通过。
3. 审批通过不代表可以无限次使用。
4. 同一个 Approval 可能被多个并发请求同时消费。
5. 网络超时可能导致 Java 已完成审批消费，但 Python 没收到结果。
6. 审批通过后，用户权限或资源状态可能发生变化。

因此需要建立一套由 Java Platform 负责的权威审批状态机，并确保审批结果只能按照明确的业务规则消费。

## 2. 决策目标

本 ADR 解决以下问题：

- Java 是 Approval 状态的唯一权威。
- Approval 具有明确、可审计的生命周期。
- 审批请求必须绑定明确的业务对象和操作范围。
- 审批通过与审批消费必须分离。
- 一次性审批必须通过原子操作保证只能消费一次。
- 并发请求不能重复消费同一审批。
- Python 不得自行修改审批状态。
- LangGraph interrupt 不得替代 Java Approval。
- 审批消费必须与 Delegation、Run、Task、Manifest 建立明确关联。
- 超时、撤销、重复请求、网络故障必须有确定处理规则。

## 3. 决策摘要

```text
Java Platform
  ├── 审批创建、审批决策、状态变更
  ├── 并发控制、一次性消费、审计
  └── 受控 Approval API / 授权上下文
            ↓
Python AI Engine
  ├── 请求审批、暂停执行、等待结果
  └── 核验授权、继续或终止 Execution
```

正式决策：

1. Java Platform 是 Approval 的唯一权威。
2. Approval 必须具备独立状态机。
3. 审批决策与审批消费必须分离。
4. 一次性 Approval 必须通过 Java 数据库原子 CAS 完成消费。
5. 审批消费必须绑定具体业务上下文。
6. Python 只能请求审批、查询受控结果或提交消费请求，不得自行批准。
7. LangGraph interrupt 不代表审批通过。
8. Approval 不得替代 Delegation、Manifest Hash 或运行期权限检查。
9. 审批状态变化必须具备完整审计记录。
10. 对于外部副作用已经发生但结果未知的操作，不得通过重新消费 Approval 来盲目重试。

## 4. 核心概念与边界

### 4.1 Approval

Approval 是 Java Platform 保存的权威审批记录，表示某个审批主体对指定业务操作作出的决策。

Approval 必须绑定：租户、发起用户、审批对象、目标资源、操作类型、操作参数或参数摘要、目标 Run 或业务任务、Manifest Hash（适用时）、审批策略版本、审批有效期。

### 4.2 Approval Request

Approval Request 表示 Python Runtime 或 Java 业务服务提出的一项审批申请。**它不是审批结果。**

### 4.3 Approval Decision

Approval Decision 表示审批人作出的决定，至少需要区分：批准、拒绝、撤销（适用于有权撤销的场景）。

### 4.4 Approval Consumption

Approval Consumption 表示某次业务执行正式取得审批授权消费资格，必须与审批通过分开保存。

```text
Approval 已批准
       ↓
等待实际执行
       ↓
Java 原子消费
       ↓
执行方取得消费授权
```

审批通过不代表已经执行，也不代表外部操作已经成功。

### 4.5 LangGraph interrupt

LangGraph interrupt 是 Python Runtime 的执行暂停与恢复机制。它只负责：暂停当前 Graph、保存或关联 Checkpoint、等待外部信号、恢复 Graph 执行。

它不负责：创建权威审批记录、判断用户是否具有审批权限、判断审批是否有效、消费 Approval、保证一次性审批。

## 5. 审批状态机

### 5.1 状态定义

Approval 状态必须由 Java Platform 管理，不能由 Python Runtime 自行修改。

| 状态 | 含义 | 是否允许消费 |
|---|---|---|
| `PENDING` | 等待审批 | 否 |
| `APPROVED` | 审批已通过，等待消费 | 是，需再次校验 |
| `REJECTED` | 审批已拒绝 | 否 |
| `EXPIRED` | 审批已过期 | 否 |
| `REVOKED` | 审批已撤销 | 否 |
| `CONSUMED` | 一次性审批已消费 | 否 |
| `CANCELLED` | 审批申请已取消 | 否 |

说明：

- `APPROVED` 不是最终执行成功状态。
- `CONSUMED` 表示审批授权已被一次业务尝试取得，不代表外部操作成功。
- `REJECTED`、`EXPIRED`、`REVOKED`、`CANCELLED`、`CONSUMED` 均为终态。
- 如果业务需要重新审批，应创建新的 Approval，不得复活旧记录。

### 5.2 状态转换

```text
PENDING ──批准──> APPROVED ──原子消费──> CONSUMED
   │                 │
   │拒绝             │撤销
   v                 v
REJECTED           REVOKED

PENDING/APPROVED ──超时──> EXPIRED
PENDING ──取消──> CANCELLED
```

### 5.3 合法状态转换

| 当前状态 | 目标状态 | 触发条件 |
|---|---|---|
| `PENDING` | `APPROVED` | 有权审批人批准 |
| `PENDING` | `REJECTED` | 有权审批人拒绝 |
| `PENDING` | `EXPIRED` | 超过审批截止时间 |
| `PENDING` | `CANCELLED` | 发起方或有权主体取消 |
| `APPROVED` | `CONSUMED` | Java 原子消费成功 |
| `APPROVED` | `REVOKED` | 有权主体撤销 |
| `APPROVED` | `EXPIRED` | 超过授权有效期 |

其他状态转换一律拒绝。

### 5.4 状态转换约束

- 审批人不能重复批准已经批准的记录。
- 被拒绝的 Approval 不能直接改为批准。
- 已消费的 Approval 不能再次消费。
- 已过期的 Approval 不能通过延长时间恢复。
- 已撤销的 Approval 不能恢复。
- 状态变化必须写入审计记录。
- 状态变更必须使用数据库事务和并发控制。

## 6. 审批对象与授权范围绑定

### 6.1 绑定原则

审批必须针对明确的业务操作，而不是模糊地批准某个 Agent。

不推荐：

```text
批准 Agent-001 执行
```

推荐：

```text
批准 Run-001 在指定 Manifest 版本下，
使用 Tool-001 执行指定操作，
操作参数摘要为指定 Hash。
```

### 6.2 必须绑定的业务信息

| 字段 | 说明 |
|---|---|
| `approval_id` | 审批 ID |
| `tenant_id` | 租户 ID |
| `requester_id` | 发起人 |
| `approver_id` | 审批人 |
| `resource_type` | 资源类型 |
| `resource_id` | 资源 ID |
| `action` | 具体操作 |
| `run_id` | 关联 Run |
| `platform_task_id` | 关联 Java Task |
| `manifest_hash` | 配置快照 Hash |
| `payload_hash` | 操作参数摘要 |
| `policy_version` | 审批策略版本 |
| `expires_at` | 审批有效期 |
| `consumption_mode` | 消费模式 |

其中 `payload_hash` 用于绑定审批时看到的操作内容，避免审批后替换参数。

### 6.3 参数绑定

假设审批内容为：

```json
{
  "toolId": "tool-payment-001",
  "action": "payment:refund",
  "orderId": "order-001",
  "amount": 100.00,
  "currency": "USD"
}
```

审批通过后，Python 不得把退款金额改为其他数值，也不得把目标订单替换为其他订单。Java 应对规范化后的操作参数计算摘要，并在消费时核对。

**只要影响业务副作用的参数发生变化，就必须重新审批。**

对于敏感参数，不应为了计算 Hash 而将明文复制到不必要的日志或审批展示系统中。

## 7. 审批类型与消费模式

| 消费模式 | 含义 | 适用场景 |
|---|---|---|
| `ONE_TIME` | 只允许消费一次 | 退款、外部写操作、敏感 Tool |
| `BOUNDED` | 在明确次数或额度内消费 | 有次数/金额上限的操作 |
| `RUN_SCOPED` | 仅在指定 Run 生命周期内有效 | Run 级别的特定授权 |

默认安全策略：

- 涉及外部写操作、高风险 Tool、不可逆副作用的审批，默认使用 `ONE_TIME`。
- `BOUNDED` 必须明确最大次数、额度和并发规则。
- `RUN_SCOPED` 不能被解释为 Run 内所有操作都自动获得批准，仍需限定具体操作和资源范围。

`BOUNDED` 和 `RUN_SCOPED` 的具体使用场景需要由业务审批策略进一步确定，不能默认开放。

## 8. Java 权威审批架构

### 8.1 权威职责

Java Platform 负责：

1. 创建 Approval。
2. 记录审批申请。
3. 验证审批人身份。
4. 检查审批人权限。
5. 执行审批决策。
6. 管理审批状态。
7. 校验审批有效期。
8. 执行一次性消费。
9. 记录消费结果。
10. 处理撤销与超时。
11. 生成审批审计事件。

Python AI Engine 负责：

1. 识别需要审批的执行节点。
2. 向 Java 请求创建审批。
3. 暂停当前 Execution。
4. 等待 Java 返回审批结果。
5. 提交受控消费请求。
6. 根据消费结果决定是否继续执行。
7. 将执行结果反馈给 Java。

Python 不能直接更新 Java Approval 表，也不能在本地数据库中伪造 `APPROVED` 状态。

### 8.2 数据权威边界

| 数据 | 权威归属 |
|---|---|
| Approval 主记录 | `platform_db` |
| 审批决策 | `platform_db` |
| 审批消费记录 | `platform_db` |
| 审批审计记录 | Java Platform |
| LangGraph Checkpoint | `ai_engine_db` |
| Python Execution 状态 | `ai_engine_db` |
| Run / Platform Task 状态 | Java Platform |

继续遵守 ADR-203：不跨库 JOIN、不跨库外键、不共享表、不开放对方数据库 SELECT，使用受控 API 或消息协议交换信息。

## 9. 一次性消费与 CAS 并发控制

这是 ADR-207 最重要的技术设计。

### 9.1 为什么需要 CAS

假设一个 Approval 已经批准：

```text
approval_id = approval-001
status = APPROVED
```

由于消息重复投递或并发执行，两个 Python Worker 几乎同时发起消费：

```text
Worker A ──────┐
               ├── 请求消费 approval-001
Worker B ──────┘
```

如果采用普通的先查询、再更新：

```text
SELECT status
    ↓
if status == APPROVED
    ↓
UPDATE status = CONSUMED
```

两个 Worker 都可能先读取到 `APPROVED`，随后都认为自己可以执行。因此不能依赖应用层的先查后改。

### 9.2 原子消费

Java 必须在数据库事务中使用条件更新或等效原子 CAS。逻辑 SQL 示意：

```sql
UPDATE approval
SET
    status = 'CONSUMED',
    consumed_at = CURRENT_TIMESTAMP,
    consumed_by_run_id = :runId,
    version = version + 1
WHERE approval_id = :approvalId
  AND tenant_id = :tenantId
  AND status = 'APPROVED'
  AND expires_at > CURRENT_TIMESTAMP
  AND resource_id = :resourceId
  AND manifest_hash = :manifestHash
  AND payload_hash = :payloadHash;
```

随后检查受影响行数：

| 影响行数 | 结果 |
|---|---|
| 1 | CAS 成功，当前请求取得消费资格 |
| 0 | CAS 失败，不允许执行 |

以上 SQL 是逻辑示意。最终表名、字段、隔离级别、索引和事务实现必须由数据库设计文档确认。

### 9.3 消费记录必须独立保存

建议建立独立的 Approval Consumption 记录。

| 字段 | 说明 |
|---|---|
| `consumption_id` | 消费记录 ID |
| `approval_id` | Approval ID |
| `idempotency_key` | 幂等键 |
| `tenant_id` | 租户 ID |
| `run_id` | Run ID |
| `platform_task_id` | Platform Task ID |
| `execution_id` | Python Execution ID |
| `manifest_hash` | Manifest Hash |
| `payload_hash` | 操作参数摘要 |
| `consumed_at` | 消费时间 |
| `consumer_service` | 消费服务身份 |
| `result_status` | 消费结果状态 |

必须建立唯一约束，至少防止同一 Approval 被重复成功消费。

### 9.4 并发竞争结果

| 请求 | 结果 |
|---|---|
| Worker A 首先 CAS 成功 | 取得消费资格 |
| Worker B 随后 CAS | 失败 |
| Worker B 使用相同幂等键重试 | 返回原消费结果 |
| Worker B 使用不同幂等键再次消费 | 拒绝 |

必须区分：

- **重复请求**：同一个业务请求的网络重试 → 通过幂等机制返回原结果。
- **重复消费**：另一个请求试图再次取得一次性授权 → 必须拒绝。

## 10. 审批消费的事务边界

### 10.1 Java 事务内完成的操作

一次消费成功必须在同一个 Java 数据库事务内完成：

1. 核对 Approval 状态。
2. 核对租户和资源。
3. 核对 Manifest Hash。
4. 核对操作参数摘要。
5. 核对有效期。
6. 核对消费模式及剩余额度。
7. 执行原子 CAS。
8. 写入 Consumption 记录。
9. 写入必要的审计或 Outbox 事件。

如果其中任何一个必要步骤失败，事务必须回滚。

### 10.2 不能放入同一个事务的操作

以下操作不属于 Java 数据库事务：

- Python Execution 恢复。
- LangGraph Checkpoint 更新。
- 第三方 API 调用。
- 外部 Tool 写操作。
- Provider 请求。
- 消息代理远程投递。

不能声称这些操作与 Approval 消费天然具备跨系统原子性。

### 10.3 消费成功但响应丢失

```text
Java CAS 成功
    ↓
Java 提交事务
    ↓
网络断开
    ↓
Python 未收到响应
```

Python 不能直接再创建一个新的消费请求。正确处理：

1. 使用原始 `idempotency_key` 重试。
2. Java 查询原消费记录。
3. 如果消费记录存在且绑定信息一致，返回原消费结果。
4. 如果绑定信息不一致，拒绝请求。
5. 如果无法确认消费状态，不得假定消费失败。

### 10.4 外部操作结果未知

审批消费成功后，Python 可能在执行外部 Tool 时遇到网络超时。此时：

- Approval 已经消费。
- 外部操作是否成功未知。
- 不能再次消费 Approval。
- 不能盲目重新执行外部写操作。

必须进入外部副作用结果核验流程，并与 ADR-208 的任务恢复机制保持一致。

## 11. LangGraph interrupt 与 Java Approval 协同

### 11.1 正确职责

```text
Python Agent Runtime
        ↓
识别高风险操作
        ↓
请求 Java 创建 Approval
        ↓
保存 Execution / Checkpoint
        ↓
LangGraph interrupt
        ↓
Java 审批人作出决策
        ↓
Java 更新 Approval
        ↓
Python 查询或接收审批状态变化
        ↓
提交一次性消费请求
        ↓
Java CAS 消费成功
        ↓
Python 恢复 Graph
```

### 11.2 恢复前检查

Python 恢复 Graph 之前，必须核验：

- Approval 状态为 `APPROVED`。
- Approval 未过期。
- Approval 未撤销。
- Approval 与当前 Run 匹配。
- Manifest Hash 一致。
- 操作参数摘要一致。
- 消费请求已成功取得消费资格。
- Delegation 仍然有效。
- 必要的运行期权限仍然满足。

### 11.3 Checkpoint 不等于审批记录

Checkpoint 可以保存：当前 Graph 节点、当前执行上下文、等待审批的业务引用、恢复所需的运行状态。

Checkpoint **不能**作为审批通过的唯一证据。即使 Python 数据库中的 Checkpoint 记录显示 `approval_status = APPROVED`，也不能据此认定审批有效，必须以 Java Approval 权威状态为准。

### 11.4 防止重复恢复

相同 Approval 事件重复到达时：

- 不重复创建 Execution。
- 不重复消费 Approval。
- 不重复恢复同一个 Graph 节点。
- 不重复触发外部副作用。

## 12. 审批人与审批策略

### 12.1 审批人授权

Java 必须检查审批人是否具备对应审批权限。不能因为用户具有普通管理权限，就默认拥有所有高风险审批权限。

审批人权限应至少区分：审批范围、资源范围、租户范围、操作类型、金额或风险等级、是否允许审批自己发起的请求。

### 12.2 自审批限制

对于高风险操作，建议默认禁止发起人审批自己的申请。是否允许自审批，应由审批策略明确配置，不允许 Python Runtime 自行决定。

### 12.3 多级审批

需要支持业务策略表达：单人审批、多人会签、多人或签、分级审批、按金额或风险等级审批。

本 ADR 只规定审批权威和消费机制，不在此处定义所有业务审批流程的具体规则。

### 12.4 审批策略版本冻结

创建 Approval 时必须记录使用的审批策略版本。审批过程中策略发生变化时，不允许悄悄替换当前审批依据。

是否允许管理员撤销旧审批并重新发起，应由明确的策略变更规则决定。

## 13. 撤销、过期与取消

### 13.1 审批撤销

`APPROVED` 但尚未消费的 Approval 可以根据权限和策略撤销。撤销必须：

- 校验撤销人权限。
- 记录撤销原因。
- 更新权威状态。
- 产生审计事件。
- 通知或允许 Python 及时感知状态变化。

已经 `CONSUMED` 的 Approval 不允许通过状态回滚撤销。

### 13.2 审批过期

过期后：

- 不允许消费。
- 不允许自动续期。
- 不允许使用历史 Checkpoint 恢复并绕过过期检查。
- 如需继续执行，必须按策略重新申请审批。

### 13.3 Run 取消

Run 被取消后，尚未消费的关联 Approval 应按业务策略取消或失效。

如果 Approval 已经消费，Run 取消不能证明外部副作用没有发生，必须继续执行必要的结果核验和补偿流程。

## 14. API 契约建议

以下是逻辑 API 设计，最终路径和请求 Schema 需要在 API 契约文档中统一冻结。

### 14.1 创建审批申请

```text
POST /internal/v1/approvals
```

```json
{
  "tenantId": "tenant-001",
  "requesterId": "user-001",
  "resourceType": "TOOL",
  "resourceId": "tool-payment-001",
  "action": "payment:refund",
  "runId": "run-001",
  "platformTaskId": "task-001",
  "manifestHash": "sha256:...",
  "payloadHash": "sha256:...",
  "policyVersion": 3
}
```

要求：

- 由可信内部服务发起。
- Java 重新核验用户、租户和资源关系。
- 不信任请求中的 `requesterId` 作为独立授权证据。
- 必须关联 ADR-206 定义的服务身份与委托上下文。
- 相同业务请求应支持幂等创建。

### 14.2 审批决策

```text
POST /api/v1/approvals/{approvalId}/decision
```

```json
{
  "decision": "APPROVE",
  "comment": "符合审批条件"
}
```

要求：

- 仅允许具有审批权限的用户调用。
- Java 验证审批人权限和审批策略。
- 不允许重复决策。
- 决策必须进行并发状态检查。
- 记录审批人、时间和决策依据。

### 14.3 消费审批

```text
POST /internal/v1/approvals/{approvalId}/consume
```

```json
{
  "idempotencyKey": "consume-run-001-action-001",
  "tenantId": "tenant-001",
  "runId": "run-001",
  "platformTaskId": "task-001",
  "executionId": "execution-001",
  "manifestHash": "sha256:...",
  "payloadHash": "sha256:...",
  "action": "payment:refund"
}
```

要求：

- 仅允许可信内部服务调用。
- 必须验证 mTLS 服务身份和 Delegation。
- 必须核对 Approval 绑定信息。
- 必须执行原子消费。
- 重复请求返回原消费结果。
- 不同业务请求不得重复消费一次性 Approval。

### 14.4 查询审批状态

```text
GET /internal/v1/approvals/{approvalId}
```

查询必须经过租户、资源和调用方权限检查。Python 不应通过直接查询 `platform_db` 获取审批状态。

## 15. 数据库设计要求

本 ADR 不直接冻结完整 DDL，但要求数据库设计至少覆盖以下逻辑实体。

### 15.1 Approval 主表

建议逻辑表名：`approval`

| 字段 | 说明 |
|---|---|
| `id` | 主键 |
| `approval_no` | 业务审批编号 |
| `tenant_id` | 租户 |
| `requester_id` | 发起人 |
| `resource_type` | 资源类型 |
| `resource_id` | 资源 ID |
| `action` | 操作类型 |
| `run_id` | Run ID |
| `platform_task_id` | Platform Task ID |
| `manifest_hash` | Manifest Hash |
| `payload_hash` | 操作参数摘要 |
| `policy_version` | 审批策略版本 |
| `status` | 审批状态 |
| `consumption_mode` | 消费模式 |
| `expires_at` | 过期时间 |
| `consumed_at` | 消费时间 |
| `version` | 乐观锁版本 |
| `created_at` | 创建时间 |
| `updated_at` | 更新时间 |

### 15.2 Approval Decision 表

建议逻辑表名：`approval_decision`

记录：Approval ID、审批人 ID、审批决策、审批意见、审批策略版本、决策时间、请求来源、审计关联 ID。

审批决策记录应保留历史，不允许通过覆盖旧记录的方式丢失决策轨迹。

### 15.3 Approval Consumption 表

建议逻辑表名：`approval_consumption`

记录：Approval ID、幂等键、消费主体、消费时间、Run / Task / Execution 关联、Manifest Hash、Payload Hash、消费结果。

### 15.4 唯一约束

至少需要评审以下约束：

| 约束 | 目的 |
|---|---|
| Approval ID 唯一 | 防止审批记录重复 |
| 幂等键唯一 | 防止同一消费请求重复处理 |
| 一次性 Approval 消费唯一 | 防止重复消费 |
| 决策记录关联完整 | 防止无审批记录的状态变更 |
| 租户与资源关联一致 | 防止跨租户操作 |

具体唯一索引、部分索引、并发隔离级别以及软删除策略，必须在 DB 设计中进一步确认。

## 16. 与 ADR-206 Delegation 的协作

Approval 和 Delegation 是两种不同的安全机制。

| 项目 | Approval | Delegation |
|---|---|---|
| 权威 | Java Approval 模块 | Java 授权模块 |
| 核心作用 | 对特定操作进行审批 | 委托服务代表用户执行 |
| 生命周期 | 依审批和消费状态 | 短期有效 |
| 是否一次性 | 取决于消费模式 | 受有效期和操作范围约束 |
| 是否能代表审批人 | 否 | 否 |
| 是否证明操作已执行 | 否 | 否 |

完整执行条件：

```text
mTLS 服务身份可信
       AND
Delegation 有效
       AND
Approval 状态允许
       AND
Approval 绑定内容匹配
       AND
Approval 消费成功
       AND
Manifest Hash 一致
       AND
运行期权限允许
```

必须特别强调：

**Approval 已批准，不代表 Delegation 自动有效；Delegation 有效，也不代表 Approval 已通过。**

## 17. 异常场景与故障处理

| 异常场景 | 处理方式 |
|---|---|
| 审批人无权审批 | 拒绝决策 |
| Approval 已拒绝 | 不允许消费 |
| Approval 已过期 | 不允许消费 |
| Approval 已撤销 | 不允许消费 |
| Approval 已消费 | 拒绝新的消费请求 |
| 两个 Worker 并发消费 | 仅一个 CAS 成功 |
| 相同幂等键重复请求 | 返回原消费结果 |
| 不同幂等键重复消费 | 拒绝 |
| 消费事务提交后响应丢失 | 使用原幂等键查询或重试 |
| Manifest Hash 不一致 | 拒绝消费 |
| Payload Hash 不一致 | 拒绝消费 |
| Run 与 Approval 不匹配 | 拒绝消费 |
| Delegation 过期 | 重新授权，不得绕过 |
| Java 审批服务不可用 | 暂停需要审批的操作 |
| LangGraph Checkpoint 丢失 | 通过 Java 权威记录恢复审批判断 |
| 外部写操作结果未知 | 进入结果核验，不盲目重试 |
| Run 取消但 Approval 已消费 | 保留消费事实，处理执行结果和补偿 |

### 17.1 特别处理：消费成功但 Execution 未恢复

```text
Java Approval CAS 成功
        ↓
Python 收到消费成功
        ↓
Worker 崩溃
        ↓
Graph 尚未恢复
```

此时 Approval 已经消费。不得简单将 Approval 改回 `APPROVED`。

应通过消费记录、Execution 状态和操作幂等键判断：

- 是否已经创建执行尝试。
- 是否已经触发外部副作用。
- 是否可以安全恢复原执行尝试。
- 是否必须进入人工核验或补偿流程。

如果能够证明外部副作用尚未发生，是否允许重新授权或释放消费资格，必须由专项恢复规则明确规定。默认不自动回滚消费状态。

## 18. 验收标准

以下为后续工程验收清单，当前均不能视为已通过。

### 18.1 审批状态机

- [ ] 所有合法状态转换均有测试。
- [ ] 非法状态转换被拒绝。
- [ ] 已拒绝 Approval 不能恢复。
- [ ] 已过期 Approval 不能消费。
- [ ] 已撤销 Approval 不能消费。
- [ ] 已消费 Approval 不能再次消费。
- [ ] 状态变化具有审计记录。

### 18.2 CAS 与并发

- [ ] 两个 Worker 同时消费同一 Approval，仅一个成功。
- [ ] 相同幂等键重复请求返回相同消费结果。
- [ ] 不同幂等键重复消费被拒绝。
- [ ] 消费记录与 Approval 状态在同一事务中提交。
- [ ] 事务失败时不产生部分消费记录。
- [ ] 高并发压力测试不存在重复成功消费。

### 18.3 业务绑定

- [ ] 租户不匹配时拒绝。
- [ ] 资源不匹配时拒绝。
- [ ] Run 不匹配时拒绝。
- [ ] Manifest Hash 不匹配时拒绝。
- [ ] Payload Hash 不匹配时拒绝。
- [ ] 操作类型不匹配时拒绝。
- [ ] 过期时间检查由权威服务完成。

### 18.4 LangGraph 集成

- [ ] interrupt 不会直接改变 Approval 状态。
- [ ] Checkpoint 不会成为审批通过的唯一证据。
- [ ] 重复审批事件不会重复恢复 Graph。
- [ ] Graph 恢复前完成消费和运行期授权核验。
- [ ] Worker 崩溃后可以通过权威记录恢复判断。
- [ ] 消费成功但响应丢失时不会重复消费。

### 18.5 外部副作用

- [ ] 外部操作结果未知时进入核验状态。
- [ ] 不因 Approval 已批准就盲目重试写操作。
- [ ] 不因 Run 取消就认定外部副作用未发生。
- [ ] 消费记录可以追溯对应的执行尝试。

## 19. 待解决问题与阻塞项

以下为建议临时问题编号，尚未证明已进入正式问题台账。

| 编号 | 问题 | 优先级 | 关闭条件 |
|---|---|---|---|
| BLOCK-ADR207-001 | Approval 完整状态机尚未进入统一状态字典 | P0 | 状态字典评审通过 |
| BLOCK-ADR207-002 | Approval 绑定字段尚未与 Run / Task / Execution 完整对齐 | P0 | 完成字段级追踪 |
| BLOCK-ADR207-003 | 一次性消费 CAS 事务设计尚未完成 DB 评审 | P0 | DDL、索引及并发测试通过 |
| BLOCK-ADR207-004 | 消费幂等键生成规则尚未冻结 | P0 | 完成幂等协议 |
| BLOCK-ADR207-005 | BOUNDED 和 RUN_SCOPED 消费规则尚未细化 | P1 | 完成业务策略规范 |
| BLOCK-ADR207-006 | 多人审批、会签、或签策略尚未形成完整模型 | P1 | 完成审批策略设计 |
| BLOCK-ADR207-007 | 审批撤销和权限变化传播机制尚未冻结 | P0 | 完成撤销协议 |
| BLOCK-ADR207-008 | Approval 与 Delegation 的字段级绑定待确认 | P0 | 与 ADR-206 契约一致 |
| BLOCK-ADR207-009 | LangGraph interrupt / Checkpoint 恢复协议待实现设计 | P0 | 完成 Runtime 集成规范 |
| BLOCK-ADR207-010 | 消费成功但 Worker 崩溃的恢复策略待细化 | P0 | 完成故障注入测试 |
| BLOCK-ADR207-011 | 外部副作用 UNKNOWN 结果核验流程待 ADR-208 对齐 | P0 | 完成恢复状态机 |
| BLOCK-ADR207-012 | Approval 审计和数据保留策略待确定 | P1 | 完成生命周期设计 |

## 20. 对其他架构文档的影响

| 文档 / ADR | 需要同步的内容 |
|---|---|
| ADR-201 | Java 审批权威与 Python 执行边界 |
| ADR-202 | Approval 模块与 Runtime 模块边界 |
| ADR-203 | Approval 权威数据存储于 `platform_db` |
| ADR-204 | 审批 API 的公网入口与内部 API 边界 |
| ADR-205 | Approval 与 Manifest Hash 绑定 |
| ADR-206 | Delegation 与 Approval 协作关系 |
| ADR-208 | Task、Execution、消费恢复和外部副作用核验 |
| ADR-209 | Provider Key 操作的审批约束 |
| ADR-210 | RAG 敏感操作的审批与 ACL 边界 |
| ADR-211 | Workflow 高风险节点的审批与恢复 |
| ADR-212 | Run 状态、取消和审批等待状态的 API 表达 |

必须同步检查：

1. 系统架构设计中的 Approval 模块。
2. Java-Python 职责边界中的审批权威归属。
3. API 契约中的审批创建、决策、查询、消费接口。
4. 数据库文档中的 Approval、Decision、Consumption 表。
5. LangGraph Runtime 文档中的 interrupt 与恢复协议。
6. Workflow 文档中的审批节点。
7. Tool 文档中的高风险操作审批。
8. Run 生命周期中的等待审批、审批通过和消费状态。
9. 错误码字典中的审批错误。
10. 测试规范中的并发消费、重复请求和故障恢复。

## 21. 决策状态与生命周期

| 状态维度 | 当前状态 | 说明 |
|---|---|---|
| 架构决策 | `CONFIRMED` | Java 权威、CAS 一次性消费原则已确认 |
| ADR 文档 | `DRAFT` | 本次形成设计初稿 |
| 技术方案评审 | `PENDING` | 状态机、事务和恢复方案待评审 |
| 实现状态 | `NOT_VERIFIED` | 没有实现证据 |
| 测试状态 | `NOT_VERIFIED` | 没有测试报告 |
| 业务验收 | `NOT_ACCEPTED` | 没有验收证据 |
| 阻塞项 | `OPEN` | 等待正式登记与处理 |
| ADR 生命周期 | `OPEN` | 尚未关闭 |

### 决策历史

| 时间 | 变更 |
|---|---|
| V2.0-DUAL 阶段 | 确认 Approval 由 Java 权威管理，采用 CAS 一次性消费 |
| 2026-12-14 | 形成 ADR-207 初稿，补充状态机、业务绑定、消费幂等和 LangGraph 协同规则 |
| 2026-12-14 | 文档入库建档；整理渲染残留（粗体转标题），内容未增删 |

## 22. 最终决策结论

ADR-207 正式确立：

1. Java Platform 是 Approval 状态的唯一权威。
2. Approval 必须具备明确的状态机。
3. 审批决策与审批消费必须分离。
4. 一次性审批必须使用数据库原子 CAS。
5. 消费必须绑定租户、资源、操作、Run 和 Manifest 等业务上下文。
6. 幂等重试必须返回原消费结果，不得产生重复消费。
7. LangGraph interrupt 只负责暂停和恢复，不代表审批通过。
8. Checkpoint 不能替代 Java Approval 权威记录。
9. 消费成功不等于外部操作成功。
10. 外部副作用结果未知时必须核验，不得盲目重试。
11. Approval 与 Delegation 必须同时满足，不能相互替代。
12. 已消费的 Approval 不允许通过简单状态回滚恢复。

**本 ADR 完成的是架构设计初稿，不代表 Approval 状态机、数据库 CAS、LangGraph 集成或故障恢复已经实现和通过验收。**