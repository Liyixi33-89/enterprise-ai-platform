# CONTRACT-010《审批、人工介入与高风险操作授权契约》

**文档编号**：CONTRACT-010  
**文档名称**：审批、人工介入与高风险操作授权契约  
**版本**：V1.0-DRAFT  
**所属项目**：Enterprise AI Agent / RAG Platform  
**所属阶段**：07-接口与事件契约  
**文档状态**：设计草案  
**适用范围**：Java Platform、Python AI Engine、React、Agent、Tool、Workflow、外部系统连接器  
**关联文档**：ARCH-008、ARCH-009、ARCH-011、DB-006、DB-007、DB-008、DB-009、DB-011、CONTRACT-001～CONTRACT-009

---

## 1. 文档目的

本契约定义平台中人工审批、人工介入、高风险操作授权和审批消费的统一协议。

企业级 AI Agent 可能执行以下具有实际业务影响的操作：

- 删除业务数据或文件。
- 修改客户、订单、合同等业务记录。
- 向外部系统提交交易或审批申请。
- 执行数据库写操作。
- 发送邮件、短信或其他外部通知。
- 调用具有资金、权限或业务状态影响的第三方 API。
- 执行不可逆或难以恢复的 Workflow 节点。
- 执行超出普通自动化权限的 Tool 操作。

这些操作不能仅依赖模型判断、Prompt 约束或 Workflow 中的中断节点来控制。

平台必须建立独立于 AI 执行链路的审批权威体系。

本契约解决以下问题：

1. 哪些操作必须审批？
2. 谁可以提交审批？
3. 谁可以批准或拒绝？
4. 审批对象如何与实际执行参数绑定？
5. 如何防止审批后参数被修改？
6. 如何防止审批被重复消费？
7. 如何处理审批期间权限变化？
8. 如何处理人工审批后执行进程崩溃？
9. 如何处理外部操作结果未知？
10. 如何审计审批、消费和执行全过程？

本契约不负责定义具体业务系统的审批流程，而是定义平台统一的审批安全边界和跨服务通信协议。

## 2. 核心设计原则

### 2.1 Java 是审批权威中心

Java Platform 是审批策略、审批记录、审批决定和审批消费的唯一权威来源。

Java 负责：

- 审批策略管理。
- 审批请求创建与持久化。
- 审批人身份认证。
- 审批权限验证。
- 审批决定处理。
- 审批有效期管理。
- 审批票据签发或授权状态确认。
- 审批一次性消费。
- 审批撤销与失效。
- 审批审计。
- 审批状态查询。

Python AI Engine 不得自行决定审批是否通过。

### 2.2 Python 负责执行控制，不负责审批决定

Python AI Engine 负责：

- 识别需要人工审批的执行节点。
- 生成待审批请求所需的执行上下文。
- 暂停当前 Execution。
- 保存 Checkpoint。
- 等待 Java 审批状态。
- 接收审批结果事件或主动查询。
- 在恢复执行前重新验证授权。
- 调用 Java 审批消费接口。
- 在消费成功后执行受保护操作。
- 保存执行结果和审计关联信息。

Python 不得：

- 自行创建具有权威效力的审批决定。
- 自行把 WAITING_APPROVAL 修改为 APPROVED。
- 自行生成有效的审批票据。
- 通过修改 Checkpoint 绕过审批。
- 通过 LangGraph interrupt/resume 代替审批。
- 把模型生成的“用户已同意”视为正式审批。

### 2.3 审批与 Delegation 必须分离

两者解决的问题不同。

| 对象 | 解决的问题 | 权威来源 |
|---|---|---|
| Service Identity | 当前调用方是哪一个服务 | 服务身份体系 |
| Delegation | 当前执行被委托了哪些权限 | Java Platform |
| Approval | 特定高风险操作是否获得人工批准 | Java Platform |
| Authorization Context | 当前操作是否仍符合实时权限 | Java Platform |
| Manifest | 本次执行使用了哪些不可变配置 | Java Platform |

获得 Delegation 不代表自动获得所有高风险操作的审批许可。

获得 Approval 也不代表可以绕过当前用户权限、资源 ACL 或 Tool 策略。

最终执行必须同时满足所有适用条件。

### 2.4 审批必须绑定具体操作

审批不能只绑定一个 Tool 名称。

必须将审批绑定到：

- Tenant。
- Run。
- 发起用户。
- Agent 或 Workflow 版本。
- Tool 版本。
- 具体 Action。
- 目标资源。
- 规范化执行参数摘要。
- 审批策略版本。
- 审批有效期。

审批通过后，如果执行参数发生变化，原审批不得继续使用。

### 2.5 一次性消费与执行结果分离

审批消费成功，只能证明：

> Java Platform 已经原子地允许本次特定操作进入执行阶段。

它不代表：

- 外部 API 一定调用成功。
- 数据库写入一定成功。
- 业务操作一定完成。
- 外部系统一定返回了确定结果。

外部操作结果必须由执行系统单独记录。

如果外部操作结果无法确认，必须进入 UNKNOWN 或 RECONCILIATION_REQUIRED 等状态，不得直接把审批消费记录当作执行成功。

## 3. 角色与职责边界

### 3.1 Java Platform

Java 是审批生命周期的唯一权威服务。

| 能力 | Java 职责 |
|---|---|
| 审批策略 | 创建、修改、发布、版本管理 |
| 审批请求 | 校验请求并持久化 |
| 审批人 | 验证审批人身份和审批权限 |
| 审批决定 | APPROVE、REJECT |
| 审批状态 | 管理完整状态机 |
| 审批票据 | 生成或确认受限审批凭证 |
| 审批消费 | 原子性校验与一次性消费 |
| 权限校验 | 消费时动态重新检查 |
| 审计 | 记录审批和消费行为 |
| 通知 | 向 Python 和前端发布状态变更 |

### 3.2 Python AI Engine

| 能力 | Python 职责 |
|---|---|
| 风险节点识别 | 根据已发布策略和执行计划识别审批节点 |
| 审批申请 | 通过内部 API 请求 Java 创建审批 |
| 执行暂停 | 暂停 Execution |
| Checkpoint | 保存恢复所需上下文 |
| 等待审批 | 订阅事件或查询 Java |
| 恢复执行 | 在重新授权后恢复 |
| 消费审批 | 调用 Java 内部消费 API |
| 操作执行 | 执行已经获得授权的具体操作 |
| 执行事实 | 记录 Attempt、结果及不确定状态 |

### 3.3 React

React 只调用 Java Public API。

React 负责：

- 展示待审批事项。
- 展示审批详情。
- 展示审批参数摘要。
- 展示风险说明。
- 提交批准或拒绝决定。
- 展示审批历史。
- 展示执行结果。
- 展示审批过期或失效原因。

React 不得直接调用 Python 内部审批接口。

React 展示的审批参数必须来自 Java 已保存的审批快照，不能只依赖浏览器本地状态。

### 3.4 审批人

审批人必须满足：

1. 已完成身份认证。
2. 属于对应 Tenant 的有效用户。
3. 具备指定审批权限。
4. 满足审批策略规定的组织、角色或资源范围。
5. 审批时账号和权限仍然有效。
6. 不得通过模型生成内容代替本人审批。

是否允许发起人审批自己的操作，由审批策略明确规定。高风险操作默认应避免自批；是否强制双人审批由后续策略决策确定。

## 4. 核心领域对象

### 4.1 Approval Policy

审批策略。

定义哪些操作需要审批，以及审批条件。

建议包含：

| 字段 | 说明 |
|---|---|
| policyId | 策略 ID |
| tenantId | 所属 Tenant |
| policyCode | 策略编码 |
| version | 策略版本 |
| status | DRAFT、PUBLISHED、DISABLED |
| scope | 适用范围 |
| riskLevel | 风险级别 |
| actionRules | 操作匹配规则 |
| approverRules | 审批人规则 |
| expiryPolicy | 审批有效期策略 |
| selfApprovalAllowed | 是否允许自批 |
| approvalMode | 审批模式 |
| createdAt | 创建时间 |
| publishedAt | 发布时间 |

策略发布后应采用不可变版本。

运行中的 Run 使用已绑定的策略版本，不得因策略编辑而静默改变历史审批请求的规则依据。

但实时授权和账号状态仍然需要动态检查。

### 4.2 Approval Request

审批请求。

代表某个 Run 中的一个具体高风险操作等待人工决定。

核心绑定信息：

- approvalId。
- tenantId。
- runId。
- executionId。
- userId。
- agentVersionId 或 workflowVersionId。
- toolVersionId。
- policyId。
- policyVersion。
- action。
- resourceScope。
- argsHash。
- manifestHash。
- requestNonce。
- expiresAt。

其中：

**argsHash 是审批安全边界的关键字段。**

审批请求创建后，Python 不得修改其绑定参数。

### 4.3 Approval Decision

审批决定。

表示有权限的人工审批人对指定 Approval Request 做出的决定。

支持：

- APPROVE。
- REJECT。

审批决定必须记录：

- 审批人。
- 审批时间。
- 审批意见。
- 决定结果。
- 当时使用的权限依据。
- 审批请求版本。
- 请求摘要。

审批决定不可被后续决定静默覆盖，应保留完整审计历史。

### 4.4 Approval Ticket

审批消费凭证。

Approval Ticket 是经过 Java 权威审批后形成的、用于特定操作消费的授权凭证。

它不能替代 Delegation。

Ticket 必须与以下内容绑定：

- Tenant。
- Run。
- Approval Request。
- Action。
- Resource Scope。
- Args Hash。
- Manifest Hash。
- 有效期。
- 唯一消费标识。

具体采用签名 Ticket、数据库记录引用还是两者结合，属于后续安全决策。

无论采用哪种形式，Java 都必须保留权威消费状态。

### 4.5 Approval Receipt

审批消费回执。

表示 Java 已经成功执行一次原子消费操作。

回执至少关联：

- approvalId。
- tenantId。
- runId。
- action。
- argsHash。
- consumedAt。
- consumerExecutionId。
- logicalCallId。
- receiptId。

Approval Receipt 不等于外部操作成功凭证。

### 4.6 Human Intervention

人工介入。

除正式审批之外，执行过程中还可能要求人工提供信息或进行确认，例如：

- 补充缺失字段。
- 修正业务参数。
- 选择候选资源。
- 确认业务上下文。
- 提供人工判断结果。

普通人工介入不自动构成高风险操作审批。

如果人工介入涉及高风险操作授权，必须进入正式 Approval 流程。

人工输入必须作为不可信输入处理，并重新进行参数校验、权限校验和必要的风险评估。

## 5. 审批类型与风险等级

### 5.1 风险等级

建议定义：

| 风险等级 | 说明 | 默认控制 |
|---|---|---|
| LOW | 只读、无外部副作用 | 通常无需人工审批 |
| MEDIUM | 可逆的业务修改 | 按策略决定 |
| HIGH | 重要业务状态修改或外部副作用 | 必须匹配审批策略 |
| CRITICAL | 高影响、不可逆或重大权限操作 | 强审批策略 |

风险等级本身不能直接代替权限检查。

即使 LOW 操作，也必须满足用户授权、Tenant 隔离和资源 ACL。

### 5.2 典型审批场景

| 场景 | 建议控制 |
|---|---|
| 查询普通业务数据 | 实时授权 |
| 修改普通业务字段 | 根据策略审批 |
| 删除业务记录 | 高风险审批 |
| 批量删除 | 高风险审批及数量阈值控制 |
| 修改用户角色 | 高风险审批 |
| 修改租户权限配置 | 高风险审批 |
| 外部支付或资金操作 | 高风险审批 |
| 发送不可撤回的外部通知 | 根据业务风险审批 |
| 执行数据库写操作 | 根据连接器策略审批 |
| 执行任意 SQL | 默认禁止，不得仅通过审批放开 |
| 修改 Agent/Tool 安全策略 | 管理员授权及发布流程 |

审批不是危险操作的免责机制。对于默认禁止的能力，不能通过简单增加审批步骤就自动允许。

## 6. 审批状态机

### 6.1 状态定义

建议统一状态：

| 状态 | 说明 | 终态 |
|---|---|---|
| PENDING | 等待人工决定 | 否 |
| APPROVED | 已批准，尚未消费 | 否 |
| REJECTED | 已拒绝 | 是 |
| CONSUMED | 已成功消费 | 是 |
| EXPIRED | 已超过有效期 | 是 |
| REVOKED | 已撤销 | 是 |
| INVALIDATED | 绑定条件失效 | 是 |
| CANCELLED | 关联执行已取消 | 是 |

注意：APPROVED 不是最终执行成功。

### 6.2 状态转换

允许的状态转换：

- PENDING → APPROVED
- PENDING → REJECTED
- PENDING → EXPIRED
- PENDING → REVOKED
- PENDING → INVALIDATED
- PENDING → CANCELLED
- APPROVED → CONSUMED
- APPROVED → EXPIRED
- APPROVED → REVOKED
- APPROVED → INVALIDATED
- APPROVED → CANCELLED

不允许：

- REJECTED → APPROVED
- CONSUMED → APPROVED
- EXPIRED → APPROVED
- REVOKED → APPROVED
- INVALIDATED → APPROVED
- CANCELLED → APPROVED

如果业务需要重新审批，必须创建新的 Approval Request。

### 6.3 状态机示意

```mermaid
stateDiagram-v2
    [*] --> PENDING

    PENDING --> APPROVED
    PENDING --> REJECTED
    PENDING --> EXPIRED
    PENDING --> REVOKED
    PENDING --> INVALIDATED
    PENDING --> CANCELLED

    APPROVED --> CONSUMED
    APPROVED --> EXPIRED
    APPROVED --> REVOKED
    APPROVED --> INVALIDATED
    APPROVED --> CANCELLED

    REJECTED --> [*]
    CONSUMED --> [*]
    EXPIRED --> [*]
    REVOKED --> [*]
    INVALIDATED --> [*]
    CANCELLED --> [*]
```

### 6.4 并发状态转换

审批状态必须通过数据库事务和条件更新保证。

例如：

```sql
UPDATE ai_approval
SET status = 'APPROVED',
    decided_by = :approver_id,
    decided_at = CURRENT_TIMESTAMP
WHERE id = :approval_id
  AND tenant_id = :tenant_id
  AND status = 'PENDING'
  AND expires_at > CURRENT_TIMESTAMP;
```

该 SQL 仅为状态转换示意，实际字段和 DDL 以对应数据库设计文档为准。

应用必须检查受影响行数：

- 1 行：状态转换成功。
- 0 行：状态已经变化、已过期或条件不匹配。

不得在并发情况下通过无条件 UPDATE 覆盖其他审批决定。

## 7. 审批绑定与参数完整性

### 7.1 参数摘要

审批必须针对规范化后的执行参数生成摘要。

建议：

```text
argsHash = SHA-256(canonicalize(normalizedArgs))
```

规范化必须解决：

- JSON 对象字段顺序。
- 数值表示差异。
- 字符串编码。
- 空值和缺省值区别。
- 时间格式。
- 数组顺序。
- Unicode 规范化。
- 不允许字段。
- 敏感字段处理。

> ✅ **已冻结**：采用 **RFC 8785 JSON Canonicalization Scheme (JCS)**，
> 与 `manifestHash` 使用同一标准（`DEC-API-002` §2.2）。
> 版本标识 `canonicalizationVersion: "1"`。
>
> ⚠️ 上列 9 项分属两个阶段，**顺序不可颠倒**：
>
> | 阶段 | 覆盖项 | 由谁定 |
> |---|---|---|
> | **归一化** normalize | 不允许字段剔除、敏感字段脱敏、时间格式统一 UTC、空值 vs 缺省 | 各业务契约 |
> | **规范化** canonicalize | 字段顺序、数值表示、字符串转义、Unicode 形式、数组顺序 | **RFC 8785** |
> | **摘要** hash | 对 Canonical JSON 的 UTF-8 字节计算 SHA-256 | — |
>
> ⚠️ 仍开放：RFC 8785 的**实现库选型**未定。Java 与 Python 若用语义不同的库，
> 摘要仍可能不一致——须由双端对照测试证明，不能仅凭「都写了 RFC 8785」就认定一致。

### 7.2 必须绑定的参数

建议绑定以下内容：

```json
{
  "tenantId": "tenant_001",
  "runId": "run_001",
  "executionId": "exec_001",
  "userId": "user_001",
  "manifestHash": "sha256:...",
  "toolVersionId": "tool_ver_001",
  "action": "customer.delete",
  "resourceScope": {
    "type": "customer",
    "ids": ["customer_001"]
  },
  "argsHash": "sha256:...",
  "policyVersion": "3",
  "expiresAt": "2026-12-15T10:30:00Z"
}
```

以上仅为契约示例，不代表已经冻结最终字段名或数据库结构。

### 7.3 参数变化处理

以下任何变化都必须使原审批失效：

1. Action 改变。
2. 目标资源改变。
3. 参数规范化结果改变。
4. Tool 版本改变。
5. Manifest Hash 改变。
6. Tenant 改变。
7. Run 改变。
8. 审批策略明确要求重新审批的上下文发生变化。

如果执行时的 Args Hash 与审批时不一致：

- 拒绝消费。
- 标记为 INVALIDATED 或返回参数不匹配错误。
- 记录审计事件。
- 需要重新审批时创建新请求。

不得允许 Python 通过重新计算参数摘要或修改 Checkpoint 来改变已批准操作。

### 7.4 敏感参数

审批页面需要让审批人理解实际操作内容，但不能因此暴露密钥、Token 或其他不应展示的秘密。

应采用：

- 敏感字段脱敏。
- 参数摘要与结构化摘要同时展示。
- 关键字段明确展示。
- 对大对象使用受控详情引用。
- 审批内容不可由前端自行修改后提交。

参数摘要必须覆盖实际影响操作的字段，不能因为脱敏而从 Hash 输入中排除关键业务字段。

## 8. 审批申请流程

### 8.1 标准流程

1. Python 执行到高风险节点。
2. Python 根据 Manifest 中绑定的 Tool 和 Workflow 版本确定待执行操作。
3. Python 规范化参数并计算 Args Hash。
4. Python 调用 Java 内部审批申请接口。
5. Java 验证 Service Identity 和 Delegation。
6. Java 重新检查当前用户权限。
7. Java 根据 Tenant 审批策略匹配审批规则。
8. Java 创建 Approval Request。
9. Java 通过 Outbox 发布 ApprovalRequested 事件。
10. Python 保存 Checkpoint，并将 Execution 置为等待人工审批状态。
11. React 通过 Java Public API 获取待审批事项。
12. 有权限的审批人查看详情并提交决定。

### 8.2 Java 申请校验

Java 必须检查：

- Service Identity 有效。
- Delegation 签名和有效期有效。
- Delegation 的 Tenant、User、Run 与请求一致。
- Manifest Hash 一致。
- 请求 Action 在 Delegation 允许范围内。
- Resource Scope 未超出委托范围。
- 当前用户权限有效。
- AgentVersion 或 WorkflowVersion 有效。
- ToolVersion 与绑定关系有效。
- 当前资源 ACL 有效。
- 审批策略存在且适用。

审批策略匹配失败时，不得默认为无需审批。

对于策略服务不可用、授权服务不可用或必要上下文无法验证的情况，受保护操作必须失败关闭。

### 8.3 审批等待

Python 保存的 Checkpoint 必须至少能够关联：

- runId。
- executionId。
- approvalId。
- nodeId。
- manifestHash。
- argsHash。
- logicalCallId。
- 当前执行版本或 fencing token。
- 等待状态。
- 创建时间。

Checkpoint 是恢复执行的依据，不是审批事实的权威来源。

Python 恢复执行前必须向 Java 查询审批状态，不能只读取本地 Checkpoint。

## 9. 人工审批流程

### 9.1 审批决定接口

建议使用：

```http
POST /api/v1/approvals/{approvalId}/decide
```

请求示例：

```json
{
  "decision": "APPROVE",
  "comment": "已核实目标客户和业务申请，允许执行。"
}
```

请求头：

```http
Authorization: Bearer <access_token>
Idempotency-Key: <unique-key>
```

拒绝示例：

```json
{
  "decision": "REJECT",
  "comment": "目标资源不符合当前业务处理要求。"
}
```

审批决定必须由 Java 处理。

### 9.2 审批权限校验

Java 必须验证：

1. 当前登录用户有效。
2. 当前用户属于审批请求对应 Tenant。
3. 当前用户具有审批权限。
4. 当前审批人范围匹配。
5. 当前审批请求仍处于 PENDING。
6. 审批请求未过期。
7. 当前用户没有被禁止自批。
8. 审批请求绑定数据没有发生失效。
9. 必要时重新检查资源权限和审批策略。

不能仅根据前端提交的 approverId 判断审批权限。

### 9.3 审批意见

审批意见属于审计信息，不应被解释为扩大授权范围的指令。

例如：

“允许删除 customer_001”可以作为审批说明。

“允许删除这个 Tenant 中所有客户”不能扩大原始 Approval Request 的资源范围。

审批意见不得修改 Action、Args Hash 或 Resource Scope。

### 9.4 多人审批

平台需要支持未来扩展：

- 单人审批。
- 指定角色审批。
- 任意一人批准。
- 多人全部批准。
- 指定人数通过。
- 分级审批。

具体审批模式应由策略版本定义。

在多审批人模式中，必须区分：

- 审批参与者。
- 审批决定。
- 最终审批结果。

不得把其中一个审批人的 APPROVE 直接视为整个多级审批流程已经完成。

## 10. 审批消费契约

### 10.1 消费接口

沿用既有 API 契约中的内部接口：

```http
POST /internal/v1/approvals/{approvalId}/consume
```

调用方：

Python AI Engine → Java Platform。

该接口只能由经过认证的内部服务调用。

### 10.2 消费请求

建议请求：

```json
{
  "tenantId": "tenant_001",
  "runId": "run_001",
  "executionId": "exec_001",
  "approvalId": "approval_001",
  "delegationId": "delegation_001",
  "manifestHash": "sha256:...",
  "toolVersionId": "tool_ver_001",
  "action": "customer.delete",
  "resourceScope": {
    "type": "customer",
    "ids": ["customer_001"]
  },
  "argsHash": "sha256:...",
  "logicalCallId": "call_001",
  "attemptNo": 1
}
```

字段说明：

| 字段 | 说明 |
|---|---|
| tenantId | Tenant 绑定 |
| runId | Run 绑定 |
| executionId | 当前 Execution |
| approvalId | 审批请求 ID |
| delegationId | Delegation 标识 |
| manifestHash | 执行配置摘要 |
| toolVersionId | Tool 版本 |
| action | 具体操作 |
| resourceScope | 资源范围 |
| argsHash | 执行参数摘要 |
| logicalCallId | 逻辑调用 ID |
| attemptNo | 当前执行尝试 |

字段完整性由最终 JSON Schema 确认。

### 10.3 消费校验

Java 在消费事务中必须验证：

1. Service Identity 有效。
2. Delegation 有效。
3. Approval Request 存在。
4. Tenant 一致。
5. Run 一致。
6. Execution 与 Approval 绑定关系有效。
7. Manifest Hash 一致。
8. Tool Version 一致。
9. Action 一致。
10. Resource Scope 一致。
11. Args Hash 一致。
12. 审批状态为 APPROVED。
13. 审批未过期。
14. 审批未撤销。
15. 审批尚未被其他调用消费。
16. 当前用户授权仍有效。
17. 当前资源 ACL 仍有效。
18. 当前 Tool 策略仍允许该操作。
19. 当前 Delegation 的动作与资源范围仍然覆盖操作。
20. 当前 Run 未被取消或禁止继续执行。

所有适用的安全条件都必须通过。

### 10.4 一次性原子消费

消费必须由 Java 通过事务和条件更新完成。

逻辑示意：

```sql
UPDATE ai_approval
SET status = 'CONSUMED',
    consumed_at = CURRENT_TIMESTAMP
WHERE id = :approval_id
  AND tenant_id = :tenant_id
  AND run_id = :run_id
  AND status = 'APPROVED'
  AND expires_at > CURRENT_TIMESTAMP
  AND args_hash = :args_hash
  AND nonce = :nonce;
```

此 SQL 仅表达原子消费条件，不构成最终 DDL。

必须在同一个事务内完成：

- 状态条件更新。
- 消费记录关联。
- 消费回执持久化。
- 必要的审计记录或 Outbox 事件写入。

事务提交前不得向 Python 返回消费成功。

### 10.5 重复消费

重复请求必须区分两种情况。

**情况 A：相同消费请求重试**

如果第一次请求已经成功消费，但响应在网络中丢失：

- Java 应识别相同的消费请求。
- 返回原始消费结果或原始 Receipt。
- 不得再次执行状态消费。
- 不得生成第二份有效授权。

**情况 B：不同请求试图消费同一审批**

如果不同的 logicalCallId、参数摘要或资源范围试图消费同一个 Approval：

- 返回审批已消费或绑定不匹配错误。
- 不得允许第二次执行。

幂等键必须与 Tenant、Approval、Run、逻辑操作和规范化请求摘要绑定。

### 10.6 消费回执

建议响应：

```json
{
  "data": {
    "approvalId": "approval_001",
    "receiptId": "receipt_001",
    "status": "CONSUMED",
    "tenantId": "tenant_001",
    "runId": "run_001",
    "logicalCallId": "call_001",
    "argsHash": "sha256:...",
    "consumedAt": "2026-12-15T10:20:00Z"
  },
  "traceId": "trace_001"
}
```

Python 必须保存 Receipt 与对应 Attempt 的关联关系。

Receipt 不得被用于其他 Run、Action、Args 或 Resource Scope。

## 11. 执行恢复与人工介入

### 11.1 审批通过后恢复

Java 审批成功后：

1. 更新审批状态。
2. 记录审批人和审批意见。
3. 写入 Outbox。
4. 发布 ApprovalDecided 事件。
5. Python 接收事件。
6. Python 查询 Java 权威审批状态。
7. Python 校验 Execution 和 Checkpoint。
8. Python 重新检查 Delegation 与动态授权。
9. Python 调用审批消费接口。
10. Java 返回消费结果。
11. Python 在消费成功后执行受保护操作。

事件只用于通知，不作为审批权威凭据。

### 11.2 审批拒绝

审批拒绝后：

- Java 状态为 REJECTED。
- Python 接收审批拒绝事件。
- Execution 根据 Workflow 定义进入拒绝处理分支或失败终态。
- 不得自动重新提交相同操作。
- 如需再次申请，必须生成新的 Approval Request。

拒绝不是授权暂时不可用，不能通过普通重试将 REJECTED 转成 APPROVED。

### 11.3 人工补充信息

人工补充信息与审批决定必须分离。

例如：

- 审批人要求补充合同编号。
- 业务人员修正客户信息。
- 人工选择正确的目标资源。

这类操作可能改变执行参数。

如果改变了原审批绑定的 Args Hash，原审批必须失效，并按新参数重新申请审批。

### 11.4 超时与过期

审批超过有效期：

- Java 将审批标记为 EXPIRED。
- Python 不得恢复受保护操作。
- 需要继续执行时，必须重新申请审批。

Python 本地时间不能作为审批是否过期的最终依据。

过期判断必须以 Java 权威时间为准。

## 12. 与 Delegation 的组合安全校验

执行高风险操作时，必须同时检查：

```text
EffectivePermission =
    CurrentUserAuthorization
    ∩ Delegation.allowedActions
    ∩ Delegation.resourceScopes
    ∩ AgentVersion.ToolBinding
    ∩ ToolPolicy
    ∩ CurrentResourceACL
    ∩ ApprovalGrant
```

其中：

- CurrentUserAuthorization：当前用户实时权限。
- Delegation：本次 Run 的受限委托。
- ToolBinding：AgentVersion 绑定的 Tool 权限。
- ToolPolicy：Tool 自身安全策略。
- CurrentResourceACL：当前资源访问控制。
- ApprovalGrant：本次操作已通过且尚未消费的审批授权。

任何一项不满足，均不得执行。

### 12.1 授权动态变化

审批期间可能发生：

- 用户被禁用。
- 用户角色被撤销。
- Tenant 被停用。
- 资源 ACL 发生变化。
- Agent 或 Tool 被禁用。
- Delegation 被撤销。
- Run 被取消。
- 审批策略被紧急禁用。

即使 Approval 已经 APPROVED，消费时仍然必须重新检查当前授权。

如果审批通过后权限已经失效，不能继续执行。

### 12.2 Fail Closed

Java 授权服务不可用、审批记录无法查询、关键绑定无法确认时：

- 不得返回消费成功。
- 不得允许 Python 本地放行。
- 不得使用缓存的 APPROVED 状态替代必要的权威检查。
- 应记录安全失败信息。

## 13. 崩溃恢复与 UNKNOWN

### 13.1 消费前崩溃

如果 Python 在审批消费前崩溃：

- Approval 仍然保持 APPROVED。
- 恢复后重新查询 Java。
- 重新校验 Delegation 和当前权限。
- 在满足条件后执行消费。

### 13.2 消费成功后、外部操作前崩溃

这是需要特别处理的场景。

例如：

1. Java 成功消费 Approval。
2. Python 收到 Receipt。
3. Python 在调用外部系统之前崩溃。

此时：

- Approval 保持 CONSUMED。
- 不得直接重新消费。
- 应通过逻辑调用记录判断是否已经开始外部操作。
- 对于尚未产生外部副作用的情况，应按专门的恢复策略处理。
- 不得因为 Approval 已消费就推断外部操作已经完成。

如需重新执行，必须根据原始 logicalCallId、Attempt 历史和外部系统幂等能力确定是否安全。

### 13.3 外部操作后崩溃

例如：

1. Python 已向第三方系统发送删除请求。
2. 第三方系统可能已经执行。
3. Python 在保存结果前崩溃。

此时必须进入 UNKNOWN 或待核实状态。

不得：

- 直接重新发送删除请求。
- 创建新的审批并重复执行同一副作用。
- 把没有响应解释成操作失败。
- 把 Approval Receipt 解释成业务操作成功。

应使用：

- 外部业务幂等键。
- Provider Request ID。
- 外部系统查询接口。
- 对账接口。
- 人工核实流程。

确认结果后，再记录最终业务执行状态。

### 13.4 Attempt 与审批消费

Approval 与 Attempt 不是一一等价关系。

- Approval 表示某个特定操作获得一次执行许可。
- Attempt 表示一次实际执行尝试。
- logicalCallId 表示逻辑操作。
- externalRequestId 表示外部系统请求标识。

一次 Approval 消费不得被多个独立逻辑操作共享。

如果同一个逻辑操作发生网络重试，必须依据外部系统幂等能力和执行状态进行控制，不能将审批消费本身误认为允许无限次重试。

## 14. API 契约清单

### 14.1 Java Public API

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | `/api/v1/approvals` | 查询审批列表 |
| GET | `/api/v1/approvals/{approvalId}` | 查看审批详情 |
| POST | `/api/v1/approvals/{approvalId}/decide` | 提交审批决定 |
| POST | `/api/v1/approvals/{approvalId}/cancel` | 取消审批请求（按权限与状态限制） |
| GET | `/api/v1/approvals/{approvalId}/history` | 查看审批历史 |
| GET | `/api/v1/runs/{runId}/approvals` | 查询 Run 的审批事项 |

以上为契约建议清单，最终以 API-002、API-003、API-009 及对应 OpenAPI 产物统一。

### 14.2 Python → Java Internal API

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/internal/v1/approvals` | 创建审批请求 |
| GET | `/internal/v1/approvals/{approvalId}` | 查询审批权威状态 |
| POST | `/internal/v1/approvals/{approvalId}/consume` | 原子消费审批 |
| POST | `/internal/v1/approvals/{approvalId}/invalidate` | 请求失效处理，最终决定由 Java 执行 |

Python 不得拥有直接修改审批状态的接口。

### 14.3 Java → Python 通知

建议通过 DB-011 Outbox/Inbox 机制发布：

- ApprovalRequested。
- ApprovalDecided。
- ApprovalExpired。
- ApprovalRevoked。
- ApprovalInvalidated。
- ApprovalCancelled。

事件通知不代表审批授权凭证。

Python 收到事件后必须重新查询 Java 权威状态。

## 15. 事件契约

### 15.1 ApprovalRequested

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_001",
  "producer": "java-platform",
  "type": "ApprovalRequested",
  "tenantId": "tenant_001",
  "runId": "run_001",
  "occurredAt": "2026-12-15T10:00:00Z",
  "payload": {
    "approvalId": "approval_001",
    "executionId": "exec_001",
    "action": "customer.delete",
    "argsHash": "sha256:...",
    "manifestHash": "sha256:...",
    "expiresAt": "2026-12-15T10:30:00Z"
  }
}
```

### 15.2 ApprovalDecided

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_002",
  "producer": "java-platform",
  "type": "ApprovalDecided",
  "tenantId": "tenant_001",
  "runId": "run_001",
  "occurredAt": "2026-12-15T10:15:00Z",
  "payload": {
    "approvalId": "approval_001",
    "decision": "APPROVE",
    "status": "APPROVED",
    "decisionVersion": 2
  }
}
```

事件中不应包含：

- Provider API Key。
- 用户永久 Token。
- Delegation 完整敏感内容。
- 未脱敏的高敏感参数。
- 完整业务文件内容。
- 无必要的审批人个人信息。

### 15.3 ApprovalConsumed

审批消费是 Java 权威状态变更。

建议发布：

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_003",
  "producer": "java-platform",
  "type": "ApprovalConsumed",
  "tenantId": "tenant_001",
  "runId": "run_001",
  "occurredAt": "2026-12-15T10:20:00Z",
  "payload": {
    "approvalId": "approval_001",
    "receiptId": "receipt_001",
    "logicalCallId": "call_001",
    "argsHash": "sha256:..."
  }
}
```

消费事件用于审计、状态同步和执行追踪，不允许其他服务仅凭事件自行创建审批授权。

### 15.4 事件投递

沿用 DB-011：

- 本地事务写 Outbox。
- Relay 异步投递。
- Inbox 幂等消费。
- 支持重复事件。
- 支持失败重试。
- 支持 DEAD 恢复。
- 使用 aggregate sequence 或等效机制防止过期状态覆盖。

事件至少一次投递，不承诺端到端 exactly-once。

## 16. 错误码契约

建议采用统一错误码命名空间：

| 错误码 | HTTP | 说明 |
|---|---:|---|
| APPROVAL_NOT_FOUND | 404 | 审批不存在或不可见 |
| APPROVAL_NOT_PENDING | 409 | 审批不再处于待审批状态 |
| APPROVAL_ALREADY_DECIDED | 409 | 审批已经有决定 |
| APPROVAL_EXPIRED | 409 | 审批已经过期 |
| APPROVAL_REVOKED | 409 | 审批已撤销 |
| APPROVAL_INVALIDATED | 409 | 审批绑定条件已失效 |
| APPROVAL_CANCELLED | 409 | 审批已取消 |
| APPROVAL_FORBIDDEN | 403 | 当前用户无审批权限 |
| APPROVAL_SELF_APPROVAL_DENIED | 403 | 不允许自批 |
| APPROVAL_POLICY_NOT_FOUND | 422 | 未找到适用审批策略 |
| APPROVAL_POLICY_DISABLED | 409 | 审批策略不可用 |
| APPROVAL_ARGS_MISMATCH | 409 | 参数摘要不一致 |
| APPROVAL_RESOURCE_MISMATCH | 403 | 资源范围不匹配 |
| APPROVAL_RUN_MISMATCH | 409 | Run 绑定不匹配 |
| APPROVAL_TENANT_MISMATCH | 403 | Tenant 绑定不匹配 |
| APPROVAL_MANIFEST_MISMATCH | 409 | Manifest Hash 不匹配 |
| APPROVAL_TOOL_VERSION_MISMATCH | 409 | Tool 版本不匹配 |
| APPROVAL_ALREADY_CONSUMED | 409 | 审批已被其他逻辑操作消费 |
| APPROVAL_CONSUME_CONFLICT | 409 | 并发消费冲突 |
| APPROVAL_CONSUME_UNAVAILABLE | 503 | 审批消费服务不可用 |
| APPROVAL_AUTHORIZATION_DENIED | 403 | 当前动态授权检查失败 |
| APPROVAL_AUTHORIZATION_UNAVAILABLE | 503 | 授权服务不可用 |
| APPROVAL_DELEGATION_INVALID | 401 | Delegation 无效 |
| APPROVAL_IDEMPOTENCY_CONFLICT | 409 | 相同幂等键对应不同请求 |

错误响应必须遵循 CONTRACT-002 的统一响应与错误结构。

不得在错误信息中泄漏：

- SQL。
- 内部密钥。
- Provider 原始敏感响应。
- 不应暴露的审批人信息。
- 其他 Tenant 的审批记录。

## 17. 数据库映射与持久化边界

### 17.1 Java 数据库

审批权威数据属于 `platform_db`。

现有数据库设计基线中，`ai_approval` 已涉及以下核心字段：

- run_id。
- user_id。
- tool_version_id。
- args_hash。
- action。
- status。
- nonce。
- expires_at。
- consumed_at。

现有设计还要求：

- nonce 唯一。
- 一次性 CAS 消费。
- Tenant、Run、Tool Version、Args 等绑定条件必须匹配。

本契约不把上述字段列表视为完整 DDL，也不擅自确定其他字段、索引或外键。

需要在最终数据库设计中明确：

- Approval Request 与 Decision 的关系。
- 多人审批的持久化结构。
- 审批策略版本引用。
- 审批消费回执。
- 消费幂等记录。
- 审批审计历史。
- Outbox 事件关联。
- 状态版本和并发控制字段。

### 17.2 Python 数据库

Python 仅保存执行侧关联数据，例如：

- approvalId。
- executionId。
- checkpointId。
- nodeId。
- argsHash。
- logicalCallId。
- receiptId。
- 当前等待状态。
- 审批事件处理记录。

Python 不得建立第二套审批权威状态。

Python 中的审批状态只能视为执行侧投影或缓存。

### 17.3 跨数据库约束

继续遵循平台既有架构：

- Java 只访问 `platform_db`。
- Python 只访问 `ai_engine_db`。
- 禁止跨库 JOIN。
- 禁止跨库外键。
- 禁止 Python 直接访问 Java 数据库。
- 审批状态通过 Java API 和事件同步。

## 18. 审计契约

以下操作必须形成可追踪审计：

1. 审批策略创建。
2. 审批策略修改。
3. 审批策略发布。
4. 审批请求创建。
5. 审批详情访问（按审计策略）。
6. 审批批准。
7. 审批拒绝。
8. 审批过期。
9. 审批撤销。
10. 审批失效。
11. 审批消费。
12. 重复消费请求。
13. 参数摘要不匹配。
14. 动态授权失败。
15. 审批恢复执行。
16. UNKNOWN 操作核实。
17. 管理员人工处置。

审计记录至少关联：

- tenantId。
- approvalId。
- runId。
- executionId。
- userId。
- approverId（适用时）。
- action。
- resourceScope 摘要。
- argsHash。
- manifestHash。
- policyVersion。
- decision。
- receiptId（适用时）。
- traceId。
- occurredAt。

审计应记录事实，不应记录完整密钥、Token、密码或不必要的敏感业务内容。

审批记录、消费记录和审计记录的保留期限，应遵循平台数据生命周期策略。

## 19. 安全要求

### 19.1 防止模型自我批准

模型输出、Agent 计划、Tool 返回值、Prompt 指令均不能直接构成审批决定。

正式审批必须由 Java 验证的人工身份通过受控接口提交。

### 19.2 防止审批重放

必须同时使用：

- Approval ID。
- Tenant 绑定。
- Run 绑定。
- Args Hash。
- Nonce。
- 有效期。
- 原子消费。
- 幂等请求约束。

仅依靠 UUID 或随机 Approval ID 不足以构成完整防重放机制。

### 19.3 防止越权审批

Java 必须在审批决定提交时重新验证审批人权限。

审批列表接口不得因为知道 Approval ID 就允许访问其他 Tenant 的审批记录。

### 19.4 防止参数替换

审批展示内容与实际执行参数必须具有可验证的一致性。

审批通过之后，Python 不能改变已批准参数。

### 19.5 防止 Checkpoint 篡改

Checkpoint 必须具备完整性保护，并与 Execution、Manifest 和审批绑定关系一致。

即使 Checkpoint 数据被修改，也不能绕过 Java 的权威审批消费校验。

### 19.6 防止事件伪造

Approval 事件必须通过 DB-011 的可信事件通道传输。

Python 不得仅凭未经验证的事件内容改变审批权威状态。

### 19.7 人工审批账号保护

高风险审批可进一步要求：

- MFA。
- 重新认证。
- 设备或会话风险检查。
- 双人审批。
- 审批额度或资源范围限制。

具体要求由安全策略和后续 ADR 冻结。

## 20. 与其他契约的关系

| 文档 | 关系 |
|---|---|
| CONTRACT-001 | 规定契约目录和产物组织 |
| CONTRACT-002 | 提供统一 Schema、响应和错误结构 |
| CONTRACT-003 | 提供 Delegation 和动态授权基础 |
| CONTRACT-004 | 提供 Manifest 与执行配置快照绑定 |
| CONTRACT-005 | 提供 Tool 执行策略与风险约束 |
| CONTRACT-006 | 提供 Tool Adapter、MCP 和连接器执行边界 |
| CONTRACT-007 | 提供 Workflow 节点、状态与 Checkpoint |
| CONTRACT-008 | 提供 Run、Task、Execution 与状态投影 |
| CONTRACT-009 | 提供 Usage、成本和执行计量边界 |
| DB-006 | Tool、Agent、Workflow 版本与绑定数据 |
| DB-007 | Run、Task 和执行关联数据 |
| DB-008 | 审批、Usage、计费和审计持久化 |
| DB-009 | Python Execution、Attempt、Checkpoint |
| DB-011 | Outbox、Inbox 和事件持久化 |
| API-009 | 审批、Usage 与审计 API |
| API-010 | Python AI Engine 内部 API |
| API-011 | Python 回调与事件 |
| API-012 | Outbox、Inbox 与消息事件 |

## 21. 建议机器可读契约产物

本文件是设计说明，不代表以下文件已经创建。

建议在仓库 `contracts/` 下逐步形成：

```text
contracts/
├── approvals/
│   ├── README.md
│   ├── approval-request.schema.json
│   ├── approval-decision.schema.json
│   ├── approval-status.schema.json
│   ├── approval-consume-request.schema.json
│   ├── approval-consume-response.schema.json
│   ├── approval-receipt.schema.json
│   ├── approval-history.schema.json
│   └── approval-policy.schema.json
│
├── events/
│   ├── approval-requested.schema.json
│   ├── approval-decided.schema.json
│   ├── approval-consumed.schema.json
│   ├── approval-expired.schema.json
│   ├── approval-revoked.schema.json
│   └── approval-invalidated.schema.json
│
├── security/
│   ├── delegation.schema.json
│   ├── authorization-context.schema.json
│   └── approval-ticket.schema.json
│
└── compatibility/
    └── approval-compatibility-fixtures/
```

### 21.1 Schema 约束

机器可读 Schema 至少应支持：

- 必填字段检查。
- 字段类型检查。
- 枚举约束。
- ID 格式约束。
- UTC 时间格式约束。
- Hash 格式约束。
- Tenant、Run 和 Approval 关联字段检查。
- 敏感字段禁止进入事件。
- 请求与响应结构兼容性检查。

所有 Schema 必须使用统一的 `$schema` 和 `$id` 管理方式。

具体 JSON Schema Draft 版本及公共 Schema 引用方式继承 CONTRACT-001、CONTRACT-002 的最终约定，不得各模块自行选择。

## 22. 测试与验收标准

### 22.1 正常流程

- 可以创建审批请求。
- 有权限的审批人可以批准。
- 有权限的审批人可以拒绝。
- Python 能收到审批状态变化。
- Python 能查询 Java 权威状态。
- 审批通过后可以成功消费。
- 消费成功后能获得 Receipt。
- Receipt 能与执行 Attempt 关联。

### 22.2 权限测试

- 无审批权限用户不能批准。
- 其他 Tenant 用户不能批准。
- 已禁用用户不能批准。
- 不允许自批时发起人不能批准。
- 用户权限撤销后不能消费。
- 资源 ACL 改变后不能继续执行。
- Delegation 被撤销后不能消费。
- Tool 被禁用后不能消费。

### 22.3 参数绑定测试

- 修改 Action 后消费失败。
- 修改 Resource Scope 后消费失败。
- 修改 Args 后消费失败。
- 修改 Tool Version 后消费失败。
- 修改 Manifest Hash 后消费失败。
- 更换 Run 后消费失败。
- 更换 Tenant 后消费失败。

### 22.4 并发与幂等测试

- 两个审批人同时提交决定，只有符合策略的一个状态转换成功。
- 两个执行请求同时消费同一 Approval，最多一个逻辑操作获得授权。
- 相同消费请求重试，返回原始 Receipt。
- 不同逻辑操作消费同一 Approval，必须失败。
- 消费事务失败时不得产生有效 Receipt。
- Outbox 重复投递不得重复改变权威审批状态。

### 22.5 故障恢复测试

- 审批创建后 Python 崩溃，可以恢复等待状态。
- 审批通过后 Python 崩溃，可以重新查询状态。
- 消费成功但响应丢失，可以安全查询原始 Receipt。
- 消费成功后、外部操作前崩溃，不得误判为操作成功。
- 外部操作后崩溃，能够进入 UNKNOWN 并执行核实流程。
- 审批过期后恢复执行必须失败。
- 授权服务不可用时必须失败关闭。

### 22.6 安全测试

- 模型无法自我批准。
- 模型输出不能修改审批结果。
- Checkpoint 篡改不能绕过 Java 消费。
- 伪造 Approval 事件不能授权执行。
- 过期 Ticket 不能消费。
- 重放旧 Ticket 不能执行第二次操作。
- 参数 Hash 与实际参数不一致时不能执行。

## 23. 待冻结决策

以下事项尚不能视为已经确定的最终实现方案。

| 决策编号 | 决策主题 | 待确定内容 |
|---|---|---|
| APR-DEC-001 | 审批模式 | 单人、多人、分级、多人全部通过 |
| APR-DEC-002 | 自批规则 | 是否全局禁止自批及例外范围 |
| APR-DEC-003 | 审批有效期 | 不同风险等级的默认 TTL |
| APR-DEC-004 | 审批票据 | 签名 Ticket、数据库引用或组合模式 |
| APR-DEC-005 | Ticket 签名 | 算法、密钥管理与轮换 |
| APR-DEC-006 | 参数规范化 | JSON Canonicalization 具体标准 |
| APR-DEC-007 | 审批策略版本 | Run 创建时冻结还是审批请求创建时绑定 |
| APR-DEC-008 | 权限撤销 | 已批准但未消费时的撤销处理 |
| APR-DEC-009 | 消费幂等 | 幂等键组成与保留期限 |
| APR-DEC-010 | 消费与执行间隙 | 消费成功后崩溃的恢复策略 |
| APR-DEC-011 | 多人审批 | 并行审批和串行审批的状态模型 |
| APR-DEC-012 | MFA | 哪些风险等级必须重新认证 |
| APR-DEC-013 | 人工介入 | 普通人工输入与正式审批的边界 |
| APR-DEC-014 | 审计保留 | 审批记录、意见、Receipt 的保留期限 |
| APR-DEC-015 | 紧急撤销 | 管理员紧急撤销审批和阻断执行的机制 |

决策冻结前，实施时不得自行把建议方案描述成已确认的架构基线。

## 24. 完成标准

本契约达到以下条件后，方可标记为正式冻结：

1. 审批权威归属明确。
2. Delegation 与 Approval 的边界明确。
3. 审批状态机明确。
4. 审批请求绑定字段明确。
5. 参数规范化与 Hash 规则明确。
6. 审批人权限模型明确。
7. 一次性消费机制明确。
8. 重复消费和幂等策略明确。
9. 消费与外部执行之间的故障恢复规则明确。
10. API 请求和响应 Schema 完成。
11. Approval 事件 Schema 完成。
12. DB-008 与 DB-009 的字段映射一致。
13. DB-011 事件投递规则一致。
14. 安全测试用例覆盖核心攻击场景。
15. 对应 ADR 和决策记录完成。

## 25. 最终架构结论

企业级 AI Agent 平台的高风险操作不能依赖模型自律，也不能依赖 Workflow 节点本身提供安全保证。

本平台采用以下责任模型：

- Java Platform 是审批策略、审批决定、审批状态和审批消费的唯一权威中心。
- Python AI Engine 负责执行暂停、Checkpoint、审批等待和恢复。
- React 只通过 Java Public API 参与人工审批。
- Delegation 表示受限委托授权，Approval 表示特定操作获得人工批准，两者不能互相替代。
- 审批必须绑定 Tenant、Run、Tool Version、Action、Resource Scope、Args Hash 和 Manifest Hash。
- 审批消费必须由 Java 通过原子状态转换完成。
- 重复消费只能返回原始消费结果，不得产生第二份有效授权。
- 审批通过后仍然必须动态检查当前用户权限和资源 ACL。
- LangGraph interrupt/resume 只负责执行暂停与恢复，不具备审批权威性。
- Approval Receipt 只证明审批已消费，不代表外部业务操作成功。
- 外部副作用结果不确定时必须进入 UNKNOWN 并进行核实，不得盲目重试。

**最终安全原则：人工批准的是一个明确、可验证、不可随意变更的操作；Java 授权的是这一次操作的执行许可；Python 只能在许可有效且执行上下文一致时执行。**

---

**文档状态：V1.0-DRAFT**

本文件定义设计契约，不代表 OpenAPI、JSON Schema、数据库 DDL、Java API 或 Python 执行代码已经创建或实现。