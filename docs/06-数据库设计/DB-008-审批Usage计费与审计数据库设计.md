# DB-008《审批、Usage、计费与审计数据库设计》

**文档编号**：DB-008  
**文档名称**：审批、Usage、计费与审计数据库设计  
**版本**：V1.0-DRAFT  
**所属项目**：Enterprise AI Agent / RAG Platform  
**数据库**：PostgreSQL  
**归属数据库**：`platform_db`  
**关联数据库**：`ai_engine_db`  
**主要责任方**：Java Platform  
**关联文档**：PRD-08、PRD-09、PRD-10、PRD-11、PRD-12、PRD-13、PRD-16、ARCH-002、ARCH-003、ARCH-008、ARCH-009、ARCH-013、DB-001、DB-002、DB-003、DB-006、DB-007、DB-009、DB-011、DB-012  
**文档状态**：V1.0-DRAFT

---

## 1. 设计目标

DB-008 负责企业 AI 平台的审批、用量核算、计费和审计数据。

主要目标：

1. 建立 Java 权威审批数据模型。
2. 记录高风险 Tool 操作的审批申请和审批结果。
3. 建立唯一 Usage 账本。
4. 接收并核验 Python AI Engine 产生的原始 Usage 事实。
5. 支持模型调用、Embedding、Rerank、Tool 等用量记录。
6. 支持 Provider 成本核算。
7. 支持租户计费规则、价格版本和费用计算。
8. 防止重复 Usage 入账。
9. 支持延迟到达、修正和对账。
10. 建立不可随意篡改的业务审计记录。
11. 支持多租户隔离和审计访问控制。
12. 与 DB-009、DB-011 建立可靠的数据交互。

### 1.1 核心设计原则

| 原则 | 设计要求 |
|---|---|
| 审批归 Java | Java 是唯一审批权威 |
| Usage 原始事实归 Python | Python 记录真实执行产生的用量事实 |
| Usage 账本归 Java | Java 维护唯一业务用量账本 |
| 计费归 Java | Java 负责价格版本、费用计算和计费记录 |
| 审计归 Java | Java 负责业务治理和管理操作审计 |
| 不重复入账 | 同一来源事实只能成功入账一次 |
| 价格版本冻结 | 计费结果必须引用明确价格版本 |
| 历史可追溯 | 不覆盖历史账单和审批结果 |
| UNKNOWN 独立处理 | 未知结果不能直接认定为零成本 |
| 最小权限 | 审批、账单和审计数据分离授权 |

### 1.2 不负责的内容

| 内容 | 所属文档 |
|---|---|
| Tenant、User、Role | DB-001 |
| Session、Delegation、ACL | DB-002 |
| Provider、Model、Model Route | DB-003 |
| Prompt Version | DB-004 |
| Agent、Tool、Workflow 定义 | DB-006 |
| Conversation、Task、Run | DB-007 |
| Python Execution、Attempt、原始 Runtime Usage | DB-009 |
| Outbox、Inbox | DB-011 |
| 对象存储和保留策略 | DB-012 |

---

## 2. 审批、Usage、计费和审计的边界

### 2.1 审批

Java 管理：

- 审批策略。
- 审批申请。
- 审批人。
- 审批结果。
- 审批意见。
- 审批有效期。
- 一次性审批消费。
- 审批撤销。
- 审批审计。

Python 只能请求审批、等待审批和提交执行结果。

Python 不得自行认定审批通过。

### 2.2 Usage

Python 负责记录：

- Provider 调用。
- Model Invocation。
- Prompt Token。
- Completion Token。
- Embedding Token。
- Rerank 调用。
- Tool 调用事实。
- 外部服务返回的原始 Usage。
- Attempt 级执行用量。

Java 负责：

- 接收原始 Usage 事实。
- 校验来源和归属。
- 去重。
- 标准化。
- 入账。
- 计算费用。
- 对账。
- 生成租户用量报表。

### 2.3 计费

Java 管理：

- 价格目录。
- 价格版本。
- 租户计费方案。
- 计费规则。
- 价格冻结。
- 费用计算。
- 账单汇总。
- 调整记录。

### 2.4 审计

Java 记录：

- 身份和授权变化。
- 配置发布。
- 高风险审批。
- Tool 授权。
- Run 创建、取消和恢复。
- Usage 入账。
- 计费调整。
- 数据删除。
- 管理员操作。

Python 的内部执行事件仍由 DB-009 管理。Java 审计只保留治理所需的摘要和关联引用，不复制整个执行事件流。

---

## 3. 数据库表结构总览

本文设计 11 张核心表。

| 序号 | 表名 | 中文名称 | 主要职责 |
|---|---|---|---|
| 1 | `ai_approval_policy` | 审批策略表 | 审批规则和策略版本 |
| 2 | `ai_approval` | 审批申请表 | 业务审批申请 |
| 3 | `ai_approval_decision` | 审批决策表 | 审批人决策记录 |
| 4 | `ai_approval_consumption` | 审批消费表 | 一次性审批凭证消费 |
| 5 | `ai_usage_record` | Usage 账本 | 唯一业务用量记录 |
| 6 | `ai_price_version` | 价格版本表 | 不可变价格版本 |
| 7 | `ai_billing_plan` | 租户计费方案表 | 租户计费方案及版本 |
| 8 | `ai_usage_record` | 用量费用表 | Usage 对应费用 |
| 9 | `ai_billing_adjustment` | 计费调整表 | 费用补正和冲正 |
| 10 | `ai_audit_log` | 审计事件表 | 业务治理审计 |
| 11 | `ai_audit_log` | 审计访问日志表 | 敏感审计数据访问记录 |

说明：

- 审批表全部由 Java 管理。
- Usage 账本由 Java 管理。
- Python 原始 Usage 仍保存在 `ai_engine_db`。
- 价格和计费方案属于 Java 业务配置。
- 审计表不替代 DB-009 的运行事件表。
- 审计访问日志用于保护审计系统自身。

---

## 4. 公共字段规范

业务表遵循：

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID |
| `created_at` | TIMESTAMPTZ | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 更新时间 |
| `row_version` | BIGINT | 乐观锁版本 |

例外：

- 平台级策略可能采用 `tenant_id IS NULL`。
- 审计记录应避免常规 UPDATE 和 DELETE。
- 账本记录原则上只允许追加，不允许直接修改历史用量。
- 价格版本发布后不可变。
- 审批决策一经提交应保留历史记录。

如果采用平台级与租户级混合数据，必须在实际 DDL 中明确约束，不能让 NULL 唯一索引行为成为隐式业务规则。

---

# 第一部分：审批数据库设计

## 5. 审批业务模型

### 5.1 设计目标

企业 AI Agent 可能调用：

- 修改企业数据的 Tool。
- 删除文件或业务记录的 Tool。
- 对外发送邮件的 Tool。
- 发起付款或交易的 Tool。
- 调用外部系统执行不可逆操作的 Tool。
- 具有敏感数据访问能力的 Tool。

这些操作需要 Java 权威审批。

审批不等于 Tool 授权。

Tool 执行必须同时满足：

1. 当前用户拥有执行权限。
2. Agent Version 允许绑定该 Tool。
3. Tool Policy 允许执行。
4. 资源和网络范围符合限制。
5. Tenant Policy 允许。
6. 高风险操作已取得有效审批。
7. 执行时再次验证授权。

### 5.2 审批流程

```text
Python Tool Request
        |
        v
Java Authorization
        |
        v
Risk Policy Evaluation
        |
        +------ 不需要审批 ------> Issue Execution Authorization
        |
        v
Create Approval Request
        |
        v
Wait For Human Decision
        |
        +------ REJECTED ------> Deny
        |
        v
APPROVED
        |
        v
One-time Approval Consumption
        |
        v
Recheck Current Authorization
        |
        v
Issue Short-lived Delegation
        |
        v
Python Executes Tool
```

### 5.3 关键约束

- Python 的 LangGraph interrupt 不等于审批。
- Python 不得自己修改审批状态。
- 审批通过不等于永久授权。
- 审批必须绑定明确的 Run、Tool 和资源。
- 审批消费必须一次性。
- 审批有效期不得超过业务允许的时间范围。
- Tool 输入发生实质变化时，原审批不得直接复用。

---

## 6. 审批策略表：ai_approval_policy

### 6.1 表职责

保存平台级或租户级审批策略。

审批策略需要版本化。

已发布策略不能原地修改，应通过创建新版本实现策略变更。

### 6.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID，平台级策略按实际模型处理 |
| `policy_code` | VARCHAR(100) | 策略编码 |
| `policy_name` | VARCHAR(200) | 策略名称 |
| `policy_version` | INTEGER | 策略版本 |
| `risk_level` | VARCHAR(32) | 风险级别 |
| `approval_mode` | VARCHAR(32) | 审批模式 |
| `approval_config` | JSONB | 审批规则 |
| `status` | VARCHAR(32) | 状态 |
| `effective_at` | TIMESTAMPTZ | 生效时间 |
| `expired_at` | TIMESTAMPTZ | 失效时间 |
| `created_at` | TIMESTAMPTZ | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 更新时间 |
| `row_version` | BIGINT | 乐观锁 |

### 6.3 风险级别

| 级别 | 说明 |
|---|---|
| `LOW` | 低风险 |
| `MEDIUM` | 中风险 |
| `HIGH` | 高风险 |
| `CRITICAL` | 严重风险 |

风险级别不应仅由 Agent 自行声明。

Java 应结合 Tool Policy、资源敏感级别、操作类型和 Tenant Policy 计算最终风险。

### 6.4 审批模式

- `NONE`
- `SINGLE`
- `MULTI`
- `QUORUM`

`NONE` 代表不需要人工审批，不代表绕过授权。

---

## 7. 审批申请表：ai_approval

### 7.1 表职责

保存一次具体的审批申请。

审批申请必须绑定明确的执行上下文。

### 7.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID |
| `approval_code` | VARCHAR(100) | 审批编码 |
| `run_id` | BIGINT | 关联 Run |
| `task_id` | BIGINT | 关联 Task |
| `requester_user_id` | BIGINT | 申请用户 |
| `tool_id` | BIGINT | Tool 定义 ID |
| `tool_version_id` | BIGINT | Tool 版本 ID |
| `policy_id` | BIGINT | 审批策略 ID |
| `policy_version` | INTEGER | 审批策略版本 |
| `resource_scope` | JSONB | 资源范围 |
| `action_code` | VARCHAR(100) | 操作类型 |
| `input_hash` | CHAR(64) | Tool 输入摘要 Hash |
| `request_summary` | JSONB | 审批展示摘要 |
| `status` | VARCHAR(32) | 审批状态 |
| `expires_at` | TIMESTAMPTZ | 审批过期时间 |
| `approved_at` | TIMESTAMPTZ | 审批通过时间 |
| `rejected_at` | TIMESTAMPTZ | 审批拒绝时间 |
| `cancelled_at` | TIMESTAMPTZ | 撤销时间 |
| `created_at` | TIMESTAMPTZ | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 更新时间 |
| `row_version` | BIGINT | 乐观锁 |

### 7.3 审批状态

| 状态 | 说明 |
|---|---|
| `PENDING` | 等待审批 |
| `APPROVED` | 审批通过 |
| `REJECTED` | 审批拒绝 |
| `EXPIRED` | 已过期 |
| `CANCELLED` | 已撤销 |
| `CONSUMED` | 已消费 |

### 7.4 输入 Hash

`input_hash` 用于确保审批对象与实际执行对象一致。

建议覆盖：

- Tool ID。
- Tool Version ID。
- Action Code。
- 规范化输入。
- 资源范围。
- 关键执行参数。

Hash 必须使用确定性规范化规则。

不能只对未经规范化的 JSON 字符串计算 Hash，否则键顺序或格式变化可能导致不必要的差异。

审批详情中的敏感参数应脱敏或只显示摘要。

---

## 8. 审批决策表：ai_approval_decision

### 8.1 表职责

保存每一位审批人的独立决策。

一条审批申请可以有多条决策记录。

### 8.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID |
| `approval_request_id` | BIGINT | 审批申请 |
| `approver_user_id` | BIGINT | 审批人 |
| `decision` | VARCHAR(32) | 决策 |
| `comment` | VARCHAR(2000) | 审批意见 |
| `decided_at` | TIMESTAMPTZ | 决策时间 |
| `created_at` | TIMESTAMPTZ | 创建时间 |

### 8.3 决策类型

- `APPROVE`
- `REJECT`
- `ABSTAIN`

### 8.4 审批约束

- 申请人不得在不允许自审的策略下审批自己的申请。
- 审批人必须在决策时拥有审批权限。
- 同一审批人对同一申请只能产生一条有效决策。
- 已完成的决策不得被原地覆盖。
- 修改决策必须通过新的纠正或撤销业务流程。
- MULTI / QUORUM 需要明确法定人数和通过条件。

---

## 9. 审批消费表：ai_approval_consumption

### 9.1 表职责

实现一次性审批凭证消费。

审批通过并不意味着可以无限次调用 Tool。

审批必须与具体执行绑定。

### 9.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID |
| `approval_request_id` | BIGINT | 审批申请 |
| `run_id` | BIGINT | Run ID |
| `tool_version_id` | BIGINT | Tool Version |
| `input_hash` | CHAR(64) | 执行输入 Hash |
| `consumption_id` | VARCHAR(100) | 唯一消费 ID |
| `consumed_at` | TIMESTAMPTZ | 消费时间 |
| `created_at` | TIMESTAMPTZ | 创建时间 |

### 9.3 一次性消费

使用唯一约束：

`UNIQUE (tenant_id, approval_request_id)`

确保一个审批申请只能成功消费一次。

### 9.4 消费事务

Java 在同一个本地事务中：

1. 锁定审批申请。
2. 检查状态为 APPROVED。
3. 检查未过期。
4. 检查 Tool Version。
5. 检查输入 Hash。
6. 检查当前用户授权。
7. 插入消费记录。
8. 将审批状态改为 CONSUMED。
9. 生成短时效执行授权或 Delegation。
10. 提交事务。

如果事务失败，不得出现审批已消费但消费记录不存在的状态。

---

# 第二部分：Usage 数据库设计

## 10. Usage 领域模型

### 10.1 数据来源

Python AI Engine 负责产生原始 Usage 事实。

例如：

```text
Execution
   |
   +---- Attempt 1
   |        |
   |        +---- Provider Invocation
   |                 |
   |                 +---- Prompt Tokens
   |                 +---- Completion Tokens
   |
   +---- Attempt 2
            |
            +---- Provider Invocation
                     |
                     +---- Prompt Tokens
                     +---- Completion Tokens
```

Java 不能仅凭 Run 成功或失败状态推算实际 Token 数量。

### 10.2 Usage 类型

建议支持：

| 类型 | 说明 |
|---|---|
| `LLM_INPUT_TOKEN` | 输入 Token |
| `LLM_OUTPUT_TOKEN` | 输出 Token |
| `LLM_CACHED_INPUT_TOKEN` | 缓存输入 Token |
| `EMBEDDING_TOKEN` | Embedding Token |
| `RERANK_REQUEST` | Rerank 请求 |
| `IMAGE_GENERATION` | 图像生成 |
| `AUDIO_INPUT` | 音频输入 |
| `AUDIO_OUTPUT` | 音频输出 |
| `TOOL_CALL` | Tool 调用 |
| `EXTERNAL_API_CALL` | 外部 API 调用 |

不同 Usage 类型具有不同计量单位。

不能将 Token、请求次数和图像数量混为同一个计量单位。

### 10.3 Usage 事实身份

一个原始 Usage 事实必须有稳定来源标识。

建议：

- `source_system`
- `source_event_id`
- `source_usage_id`

唯一性应根据实际来源契约确定。

不能简单使用 Run ID 作为唯一键，因为一个 Run 可以产生多个 Attempt 和多个 Provider Invocation。

---

## 11. Usage 账本：ai_usage_record

### 11.1 表职责

保存 Java 接收、校验和入账的唯一业务 Usage 记录。

原始事实来自 Python，但 Java 账本是企业平台统计和计费的权威来源。

### 11.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID |
| `usage_code` | VARCHAR(100) | 账本编码 |
| `source_system` | VARCHAR(50) | 来源系统 |
| `source_event_id` | VARCHAR(100) | 来源事件 ID |
| `source_usage_id` | VARCHAR(100) | 来源 Usage ID |
| `run_id` | BIGINT | Run ID |
| `task_id` | BIGINT | Task ID |
| `provider_id` | BIGINT | Provider 引用 |
| `model_id` | BIGINT | Model 引用 |
| `model_version_id` | BIGINT | Model Version 引用 |
| `attempt_ref` | VARCHAR(100) | Python Attempt 引用 |
| `call_id` | VARCHAR(128) | 逻辑调用标识（V017；与 `attempt_no` 构成账本业务幂等键） |
| `attempt_no` | INTEGER | 调用尝试序号（V017；≥1，与 `call_id` 同时为空或同时非空） |
| `usage_type` | VARCHAR(50) | Usage 类型 |
| `quantity` | NUMERIC(24,8) | 数量 |
| `unit` | VARCHAR(32) | 单位 |
| `usage_status` | VARCHAR(32) | 状态 |
| `occurred_at` | TIMESTAMPTZ | 实际发生时间 |
| `received_at` | TIMESTAMPTZ | Java 接收时间 |
| `raw_usage_hash` | CHAR(64) | 原始事实 Hash |
| `metadata_json` | JSONB | 非敏感补充信息 |
| `created_at` | TIMESTAMPTZ | 入账时间 |

### 11.3 Usage 状态

| 状态 | 说明 |
|---|---|
| `RECEIVED` | 已接收 |
| `VALIDATED` | 已校验 |
| `POSTED` | 已正式入账 |
| `REJECTED` | 校验拒绝 |
| `CORRECTION_REQUIRED` | 需要核对 |

### 11.4 入账流程

```text
Python Raw Usage
       |
       v
Python Outbox
       |
       v
Java Inbox
       |
       v
Source Validation
       |
       v
Usage Normalization
       |
       v
Idempotency Check
       |
       v
ai_usage_record
       |
       v
Cost Calculation
```

### 11.5 唯一性

建议：

`UNIQUE (tenant_id, source_system, source_usage_id)`（事件级去重）

`UNIQUE (tenant_id, call_id, attempt_no)`（V017 新增；业务幂等键，CONTRACT-009 §6.3/§12.2）。

两种去重必须同时存在；`call_id + attempt_no` 用于识别同一调用 Attempt 是否已入账。

必须保证同一原始事实重复发送时只产生一条账本记录。

⚠️ V017 起 `quantity` 允许 NULL：`usage_status = CORRECTION_REQUIRED`（Python 上报 UNKNOWN）时不得填 0 冒充已知用量，原始 token 维度保留在 `metadata_json`（缺省维度为 null）。

### 11.6 数量精度

使用 `NUMERIC(24,8)`，避免浮点数计算造成费用误差。

对于 Token 数量：

- 必须是非负整数。
- 不允许 NaN。
- 不允许负值。

对于其他计量类型，应根据单位和供应商契约定义合法精度。

---

## 12. UNKNOWN 与迟到 Usage

### 12.1 UNKNOWN 不等于零

如果 Provider 调用出现网络中断：

- Python 不确定 Provider 是否已经完成请求。
- Provider 可能已经产生费用。
- 响应可能没有成功返回。
- Usage 可能尚未收到。

此时不能将 Usage 记为 0。

### 12.2 UNKNOWN 处理

建议单独保留执行结果状态和 Usage 核算状态。

例如：

| 执行状态 | Usage 状态 |
|---|---|
| `SUCCEEDED` | `RECEIVED` 或 `POSTED` |
| `FAILED` | `RECEIVED`、`POSTED` 或待核对 |
| `UNKNOWN` | `CORRECTION_REQUIRED` 或待核对 |
| 未收到事实 | 不代表 Usage 为零 |

### 12.3 迟到 Usage

如果 Run 已经结束，但 Provider Usage 事实随后才到达：

1. 校验来源。
2. 校验 Run 归属。
3. 校验 Attempt 引用。
4. 检查是否已入账。
5. 创建账本记录。
6. 重新计算关联费用。
7. 保留原始执行结束时间。
8. 记录迟到事实的接收时间。

不能因为 Run 已经失败或取消，就拒绝所有合法的迟到 Usage。

---

# 第三部分：价格和计费数据库设计

## 13. 价格版本表：ai_price_version

### 13.1 表职责

保存不可变价格版本。

价格版本用于确定某个 Usage 应采用的价格规则。

### 13.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID，平台价格按实际规则处理 |
| `price_code` | VARCHAR(100) | 价格编码 |
| `provider_id` | BIGINT | Provider |
| `model_id` | BIGINT | Model |
| `model_version_id` | BIGINT | Model Version |
| `usage_type` | VARCHAR(50) | Usage 类型 |
| `unit` | VARCHAR(32) | 单位 |
| `currency` | CHAR(3) | 币种 |
| `unit_price` | NUMERIC(24,10) | 单价 |
| `pricing_mode` | VARCHAR(32) | 计价方式 |
| `version` | INTEGER | 版本号 |
| `effective_at` | TIMESTAMPTZ | 生效时间 |
| `expired_at` | TIMESTAMPTZ | 失效时间 |
| `status` | VARCHAR(32) | 状态 |
| `created_at` | TIMESTAMPTZ | 创建时间 |

### 13.3 价格发布

价格版本发布后不可原地修改。

价格调整必须创建新版本。

已发生的 Usage 必须能够追溯其最终采用的价格版本。

### 13.4 价格模式

建议：

- `PER_UNIT`
- `TIERED`
- `FIXED_REQUEST`

如果后续支持阶梯计价、最低消费、套餐包、缓存折扣和多币种汇率，需要在价格规则模型中明确表达，不能简单依赖一个 `unit_price` 字段。

V1.0 首期重点支持 `PER_UNIT`。

---

## 14. 租户计费方案表：ai_billing_plan

### 14.1 表职责

定义租户使用平台 AI 服务的计费方案。

平台价格和租户合同价格可以不同。

### 14.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID |
| `plan_code` | VARCHAR(100) | 方案编码 |
| `plan_name` | VARCHAR(200) | 方案名称 |
| `version` | INTEGER | 方案版本 |
| `currency` | CHAR(3) | 计费币种 |
| `pricing_config` | JSONB | 计费规则 |
| `status` | VARCHAR(32) | 状态 |
| `effective_at` | TIMESTAMPTZ | 生效时间 |
| `expired_at` | TIMESTAMPTZ | 失效时间 |
| `created_at` | TIMESTAMPTZ | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 更新时间 |
| `row_version` | BIGINT | 乐观锁 |

### 14.3 方案规则

需要支持：

- 按 Provider / Model 计价。
- 按 Usage Type 计价。
- 按租户合同价格计价。
- 按套餐折扣计价。
- 按生效时间计价。
- 按币种计价。

价格规则必须版本化。

---

## 15. 用量费用表：ai_billing_charge

### 15.1 表职责

记录 Usage 账本对应的费用计算结果。

一条 Usage 可能产生多种费用项目，因此不应强制设计为一条 Usage 只能对应一条 Charge。

### 15.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID |
| `usage_ledger_id` | BIGINT | Usage 账本 ID |
| `price_version_id` | BIGINT | 价格版本 |
| `billing_plan_id` | BIGINT | 计费方案 |
| `charge_code` | VARCHAR(100) | 费用编码 |
| `charge_type` | VARCHAR(50) | 费用类型 |
| `quantity` | NUMERIC(24,8) | 计费数量 |
| `unit_price` | NUMERIC(24,10) | 采用单价 |
| `currency` | CHAR(3) | 币种 |
| `amount` | NUMERIC(24,10) | 原始金额 |
| `discount_amount` | NUMERIC(24,10) | 折扣金额 |
| `final_amount` | NUMERIC(24,10) | 最终金额 |
| `calculation_snapshot` | JSONB | 计费快照 |
| `status` | VARCHAR(32) | 费用状态 |
| `calculated_at` | TIMESTAMPTZ | 计算时间 |
| `created_at` | TIMESTAMPTZ | 创建时间 |

### 15.3 费用计算

基础公式：

\[
Amount = Quantity \times UnitPrice
\]

最终金额：

\[
FinalAmount = Amount - DiscountAmount
\]

计算时必须：

- 使用 Decimal / NUMERIC。
- 明确货币小数位。
- 明确舍入方式。
- 明确折扣计算顺序。
- 保存计算快照。
- 保留价格版本引用。

### 15.4 计费快照

快照至少保存：

- Usage 类型。
- Usage 数量。
- 单位。
- 价格版本。
- 单价。
- 币种。
- 折扣规则。
- 舍入规则。
- 最终金额。

快照不应包含 Secret 或不必要的用户敏感内容。

---

## 16. 计费调整表：ai_billing_adjustment

### 16.1 表职责

保存账单修正、退款、补收和冲正记录。

不能直接修改历史费用记录来掩盖原始错误。

### 16.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID |
| `adjustment_code` | VARCHAR(100) | 调整编码 |
| `usage_charge_id` | BIGINT | 原费用记录 |
| `adjustment_type` | VARCHAR(32) | 调整类型 |
| `amount` | NUMERIC(24,10) | 调整金额 |
| `currency` | CHAR(3) | 币种 |
| `reason_code` | VARCHAR(100) | 调整原因 |
| `reason_description` | VARCHAR(1000) | 原因说明 |
| `approved_by` | BIGINT | 审批人 |
| `status` | VARCHAR(32) | 状态 |
| `effective_at` | TIMESTAMPTZ | 生效时间 |
| `created_at` | TIMESTAMPTZ | 创建时间 |

### 16.3 调整类型

- `CREDIT`
- `DEBIT`
- `REFUND`
- `REVERSAL`

### 16.4 调整约束

- 调整必须有明确原因。
- 高金额调整应触发审批。
- 原始费用不可删除。
- 调整必须可以追溯到原始费用。
- 同一调整请求必须幂等。
- 冲正和退款必须记录审批及审计关联。

---

# 第四部分：审计数据库设计

## 17. 审计模型

### 17.1 审计目标

审计记录用于回答：

- 谁执行了操作？
- 在哪个 Tenant 下？
- 操作了什么资源？
- 操作前后发生了什么变化？
- 操作发生在什么时间？
- 操作结果是什么？
- 是否经过审批？
- 关联哪个 Run 或 Task？
- 由哪个服务执行？

### 17.2 审计范围

首期审计：

1. 用户和权限变更。
2. Provider 和 Model 配置变更。
3. Prompt 发布。
4. Knowledge Base 和 Document 生命周期操作。
5. Agent、Tool、Workflow 发布。
6. 高风险审批。
7. Run 创建、取消和恢复。
8. Usage 入账。
9. 计费调整。
10. 数据删除。
11. 管理员操作。
12. 审计数据访问。

### 17.3 审计与 Runtime Event 区别

| 比较项 | Java Audit Event | Python Runtime Event |
|---|---|---|
| 主要用途 | 企业治理和追责 | 执行过程追踪 |
| 数据归属 | platform_db | ai_engine_db |
| 内容 | 业务操作摘要 | 执行步骤和运行事实 |
| 修改原则 | 追加为主 | 根据执行模型管理 |
| 查询对象 | 管理员、审计人员 | 运维和执行服务 |
| 主要关联 | User、Tenant、Run、Resource | Execution、Step、Attempt |

---

## 18. 审计事件表：ai_audit_log

### 18.1 表职责

保存平台业务审计事件。

建议采用追加写入模型。

### 18.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | Tenant ID |
| `audit_code` | VARCHAR(100) | 审计编码 |
| `event_type` | VARCHAR(100) | 事件类型 |
| `actor_type` | VARCHAR(32) | 操作者类型 |
| `actor_id` | BIGINT | 操作者 ID |
| `service_name` | VARCHAR(100) | 来源服务 |
| `resource_type` | VARCHAR(100) | 资源类型 |
| `resource_id` | VARCHAR(100) | 资源 ID |
| `action_code` | VARCHAR(100) | 操作类型 |
| `result` | VARCHAR(32) | 操作结果 |
| `request_id` | VARCHAR(100) | 请求 ID |
| `trace_id` | VARCHAR(100) | Trace ID |
| `run_id` | BIGINT | Run ID |
| `before_snapshot` | JSONB | 变更前摘要 |
| `after_snapshot` | JSONB | 变更后摘要 |
| `metadata_json` | JSONB | 补充信息 |
| `occurred_at` | TIMESTAMPTZ | 事件发生时间 |
| `created_at` | TIMESTAMPTZ | 入库时间 |

### 18.3 操作者类型

- `USER`
- `ADMIN`
- `SERVICE`
- `SYSTEM`
- `API_CLIENT`

### 18.4 操作结果

- `SUCCESS`
- `FAILED`
- `DENIED`
- `PENDING`

### 18.5 敏感字段

禁止将以下信息直接写入审计快照：

- Provider Secret。
- API Key。
- Access Token。
- Refresh Token。
- Delegation Token。
- 密码。
- 完整的敏感用户输入。
- 不受控的原始模型上下文。
- 隐藏推理过程。

对于需要审计的敏感对象，应记录对象 ID、变更类型和安全摘要。

### 18.6 追加写入

审计事件原则上不允许业务 UPDATE 和 DELETE。

如需修正错误审计数据，应追加纠正事件，而不是覆盖原记录。

数据库权限层应限制普通业务账号的 UPDATE 和 DELETE 权限。

如果需要更强防篡改能力，可在后续部署阶段评估：

- 独立审计数据库。
- WORM 存储。
- 外部不可变日志归档。
- 定期 Hash 链校验。
- 外部时间戳服务。

Hash 链本身不能替代访问控制和独立存储。

---

## 19. 审计访问日志表：ai_audit_access_record

### 19.1 表职责

记录谁访问了审计数据。

审计系统本身也必须被审计。

### 19.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | Tenant ID |
| `actor_user_id` | BIGINT | 访问用户 |
| `access_type` | VARCHAR(32) | 访问类型 |
| `query_scope` | JSONB | 查询范围摘要 |
| `result_count` | BIGINT | 返回记录数量 |
| `request_id` | VARCHAR(100) | 请求 ID |
| `result` | VARCHAR(32) | 访问结果 |
| `occurred_at` | TIMESTAMPTZ | 访问时间 |
| `created_at` | TIMESTAMPTZ | 入库时间 |

### 19.3 访问类型

- `QUERY`
- `EXPORT`
- `DETAIL`
- `DOWNLOAD`

### 19.4 防止递归审计

访问日志不能因为写入访问日志而再次触发同一套审计访问逻辑。

建议将审计访问记录写入独立受控服务，并确保失败时具有可靠的缓冲和补偿机制。

---

# 第五部分：PostgreSQL DDL

## 20. DDL 说明

以下 SQL 是目标数据模型提案。

迁移编号 V046～V056 为建议编号，必须与实际迁移目录核对。

平台级审批策略和价格目录的 Tenant 归属策略尚未最终确定。

为了避免不明确的 NULL 唯一性问题，本文 DDL 暂按租户级策略记录设计；平台级模板可在正式确定共享模型后独立设计。

## 21. V046：ai_approval_policy

```sql
CREATE TABLE ai_approval_policy (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    policy_code VARCHAR(100) NOT NULL,
    policy_name VARCHAR(200) NOT NULL,
    policy_version INTEGER NOT NULL,

    risk_level VARCHAR(32) NOT NULL,
    approval_mode VARCHAR(32) NOT NULL,
    approval_config JSONB NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    effective_at TIMESTAMPTZ,
    expired_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_approval_policy_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_approval_policy_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_approval_policy_version
        UNIQUE (
            tenant_id,
            policy_code,
            policy_version
        ),

    CONSTRAINT ck_ai_approval_policy_risk
        CHECK (
            risk_level IN (
                'LOW',
                'MEDIUM',
                'HIGH',
                'CRITICAL'
            )
        ),

    CONSTRAINT ck_ai_approval_policy_mode
        CHECK (
            approval_mode IN (
                'NONE',
                'SINGLE',
                'MULTI',
                'QUORUM'
            )
        ),

    CONSTRAINT ck_ai_approval_policy_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'DISABLED',
                'REVOKED'
            )
        ),

    CONSTRAINT ck_ai_approval_policy_config
        CHECK (
            jsonb_typeof(approval_config) = 'object'
        ),

    CONSTRAINT ck_ai_approval_policy_time
        CHECK (
            expired_at IS NULL
            OR effective_at IS NULL
            OR expired_at > effective_at
        )
);

CREATE INDEX idx_ai_approval_policy_status
    ON ai_approval_policy (
        tenant_id,
        policy_code,
        status
    );
```

## 22. V047：ai_approval

```sql
CREATE TABLE ai_approval (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    approval_code VARCHAR(100) NOT NULL,

    run_id BIGINT NOT NULL,
    task_id BIGINT,

    requester_user_id BIGINT NOT NULL,

    tool_id BIGINT NOT NULL,
    tool_version_id BIGINT NOT NULL,

    policy_id BIGINT NOT NULL,
    policy_version INTEGER NOT NULL,

    resource_scope JSONB NOT NULL,
    action_code VARCHAR(100) NOT NULL,
    input_hash CHAR(64) NOT NULL,
    request_summary JSONB NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',

    expires_at TIMESTAMPTZ NOT NULL,
    approved_at TIMESTAMPTZ,
    rejected_at TIMESTAMPTZ,
    cancelled_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_approval_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_approval_run
        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_approval_task
        FOREIGN KEY (tenant_id, task_id)
        REFERENCES platform_task(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_approval_policy
        FOREIGN KEY (tenant_id, policy_id)
        REFERENCES ai_approval_policy(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_approval_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_approval_code
        UNIQUE (tenant_id, approval_code),

    CONSTRAINT ck_ai_approval_status
        CHECK (
            status IN (
                'PENDING',
                'APPROVED',
                'REJECTED',
                'EXPIRED',
                'CANCELED',
                'CONSUMED'
            )
        ),

    CONSTRAINT ck_ai_approval_hash
        CHECK (
            input_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_ai_approval_scope
        CHECK (
            jsonb_typeof(resource_scope) = 'object'
        ),

    CONSTRAINT ck_ai_approval_summary
        CHECK (
            jsonb_typeof(request_summary) = 'object'
        )
);

CREATE INDEX idx_ai_approval_run
    ON ai_approval (
        tenant_id,
        run_id,
        created_at DESC
    );

CREATE INDEX idx_ai_approval_pending
    ON ai_approval (
        tenant_id,
        status,
        expires_at
    );

CREATE INDEX idx_ai_approval_requester
    ON ai_approval (
        tenant_id,
        requester_user_id,
        created_at DESC
    );
```

## 23. V048：ai_approval_decision

```sql
CREATE TABLE ai_approval_decision (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    approval_request_id BIGINT NOT NULL,
    approver_user_id BIGINT NOT NULL,

    decision VARCHAR(32) NOT NULL,
    comment VARCHAR(2000),

    decided_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_approval_decision_request
        FOREIGN KEY (tenant_id, approval_request_id)
        REFERENCES ai_approval(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_approval_decision_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_approval_decision_actor
        UNIQUE (
            tenant_id,
            approval_request_id,
            approver_user_id
        ),

    CONSTRAINT ck_ai_approval_decision_type
        CHECK (
            decision IN (
                'APPROVE',
                'REJECT',
                'ABSTAIN'
            )
        )
);

CREATE INDEX idx_ai_approval_decision_request
    ON ai_approval_decision (
        tenant_id,
        approval_request_id,
        decided_at
    );
```

## 24. V049：ai_approval_consumption

```sql
CREATE TABLE ai_approval_consumption (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    approval_request_id BIGINT NOT NULL,
    run_id BIGINT NOT NULL,
    tool_version_id BIGINT NOT NULL,

    input_hash CHAR(64) NOT NULL,
    consumption_id VARCHAR(100) NOT NULL,

    consumed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_approval_consumption_request
        FOREIGN KEY (tenant_id, approval_request_id)
        REFERENCES ai_approval(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_approval_consumption_run
        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_approval_consumption_request
        UNIQUE (tenant_id, approval_request_id),

    CONSTRAINT uk_ai_approval_consumption_code
        UNIQUE (tenant_id, consumption_id),

    CONSTRAINT ck_ai_approval_consumption_hash
        CHECK (
            input_hash ~ '^[0-9a-f]{64}$'
        )
);
```

## 25. V050：ai_usage_record

```sql
CREATE TABLE ai_usage_record (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    usage_code VARCHAR(100) NOT NULL,

    source_system VARCHAR(50) NOT NULL,
    source_event_id VARCHAR(100) NOT NULL,
    source_usage_id VARCHAR(100) NOT NULL,

    run_id BIGINT,
    task_id BIGINT,

    provider_id BIGINT,
    model_id BIGINT,
    model_version_id BIGINT,

    attempt_ref VARCHAR(100),
    call_id VARCHAR(128),
    attempt_no INTEGER,

    usage_type VARCHAR(50) NOT NULL,
    quantity NUMERIC(24,8),
    unit VARCHAR(32) NOT NULL,

    usage_status VARCHAR(32) NOT NULL DEFAULT 'RECEIVED',

    occurred_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    raw_usage_hash CHAR(64) NOT NULL,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_usage_record_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_usage_record_run
        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_usage_record_task
        FOREIGN KEY (tenant_id, task_id)
        REFERENCES platform_task(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_usage_record_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_usage_source
        UNIQUE (
            tenant_id,
            source_system,
            source_usage_id
        ),

    CONSTRAINT uk_ai_usage_call_attempt
        UNIQUE (
            tenant_id,
            call_id,
            attempt_no
        ),

    CONSTRAINT ck_ai_usage_call_pair
        CHECK (
            (call_id IS NULL AND attempt_no IS NULL)
            OR (
                call_id IS NOT NULL
                AND attempt_no IS NOT NULL
                AND attempt_no >= 1
            )
        ),

    CONSTRAINT uk_ai_usage_code
        UNIQUE (tenant_id, usage_code),

    CONSTRAINT ck_ai_usage_quantity
        CHECK (quantity IS NULL OR quantity >= 0),

    CONSTRAINT ck_ai_usage_status
        CHECK (
            usage_status IN (
                'RECEIVED',
                'VALIDATED',
                'POSTED',
                'REJECTED',
                'CORRECTION_REQUIRED'
            )
        ),

    CONSTRAINT ck_ai_usage_hash
        CHECK (
            raw_usage_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_ai_usage_metadata
        CHECK (
            jsonb_typeof(metadata_json) = 'object'
        )
);

CREATE INDEX idx_ai_usage_run
    ON ai_usage_record (
        tenant_id,
        run_id,
        occurred_at
    );

CREATE INDEX idx_ai_usage_task
    ON ai_usage_record (
        tenant_id,
        task_id,
        occurred_at
    );

CREATE INDEX idx_ai_usage_type
    ON ai_usage_record (
        tenant_id,
        usage_type,
        occurred_at DESC
    );

CREATE INDEX idx_ai_usage_status
    ON ai_usage_record (
        tenant_id,
        usage_status,
        received_at
    );
```

## 26. V051：ai_price_version

```sql
CREATE TABLE ai_price_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    price_code VARCHAR(100) NOT NULL,

    provider_id BIGINT NOT NULL,
    model_id BIGINT,
    model_version_id BIGINT,

    usage_type VARCHAR(50) NOT NULL,
    unit VARCHAR(32) NOT NULL,

    currency CHAR(3) NOT NULL,
    unit_price NUMERIC(24,10) NOT NULL,

    pricing_mode VARCHAR(32) NOT NULL,

    version INTEGER NOT NULL,

    effective_at TIMESTAMPTZ NOT NULL,
    expired_at TIMESTAMPTZ,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_price_version_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_price_version_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_price_version_code
        UNIQUE (
            tenant_id,
            price_code,
            version
        ),

    CONSTRAINT ck_ai_price_unit_price
        CHECK (unit_price >= 0),

    CONSTRAINT ck_ai_price_mode
        CHECK (
            pricing_mode IN (
                'PER_UNIT',
                'TIERED',
                'FIXED_REQUEST'
            )
        ),

    CONSTRAINT ck_ai_price_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'EXPIRED',
                'REVOKED'
            )
        ),

    CONSTRAINT ck_ai_price_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_price_time
        CHECK (
            expired_at IS NULL
            OR expired_at > effective_at
        )
);

CREATE INDEX idx_ai_price_lookup
    ON ai_price_version (
        tenant_id,
        provider_id,
        model_id,
        usage_type,
        effective_at DESC
    );
```

## 27. V052：ai_billing_plan

```sql
CREATE TABLE ai_billing_plan (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    plan_code VARCHAR(100) NOT NULL,
    plan_name VARCHAR(200) NOT NULL,

    version INTEGER NOT NULL,

    currency CHAR(3) NOT NULL,
    pricing_config JSONB NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    effective_at TIMESTAMPTZ NOT NULL,
    expired_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_billing_plan_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_billing_plan_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_billing_plan_version
        UNIQUE (
            tenant_id,
            plan_code,
            version
        ),

    CONSTRAINT ck_ai_billing_plan_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_billing_plan_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'DISABLED',
                'EXPIRED'
            )
        ),

    CONSTRAINT ck_ai_billing_plan_config
        CHECK (
            jsonb_typeof(pricing_config) = 'object'
        ),

    CONSTRAINT ck_ai_billing_plan_time
        CHECK (
            expired_at IS NULL
            OR expired_at > effective_at
        )
);

CREATE INDEX idx_ai_billing_plan_status
    ON ai_billing_plan (
        tenant_id,
        status,
        effective_at
    );
```

## 28. V053：ai_billing_charge

```sql
CREATE TABLE ai_billing_charge (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    usage_ledger_id BIGINT NOT NULL,
    price_version_id BIGINT NOT NULL,
    billing_plan_id BIGINT,

    charge_code VARCHAR(100) NOT NULL,
    charge_type VARCHAR(50) NOT NULL,

    quantity NUMERIC(24,8) NOT NULL,
    unit_price NUMERIC(24,10) NOT NULL,

    currency CHAR(3) NOT NULL,

    amount NUMERIC(24,10) NOT NULL,
    discount_amount NUMERIC(24,10) NOT NULL DEFAULT 0,
    final_amount NUMERIC(24,10) NOT NULL,

    calculation_snapshot JSONB NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'CALCULATED',

    calculated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_billing_charge_usage
        FOREIGN KEY (tenant_id, usage_ledger_id)
        REFERENCES ai_usage_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_billing_charge_price
        FOREIGN KEY (tenant_id, price_version_id)
        REFERENCES ai_price_version(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_billing_charge_plan
        FOREIGN KEY (tenant_id, billing_plan_id)
        REFERENCES ai_billing_plan(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_billing_charge_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_billing_charge_code
        UNIQUE (tenant_id, charge_code),

    CONSTRAINT ck_ai_billing_charge_amount
        CHECK (
            amount >= 0
            AND discount_amount >= 0
            AND final_amount >= 0
        ),

    CONSTRAINT ck_ai_billing_charge_final
        CHECK (
            final_amount = amount - discount_amount
        ),

    CONSTRAINT ck_ai_billing_charge_snapshot
        CHECK (
            jsonb_typeof(calculation_snapshot) = 'object'
        ),

    CONSTRAINT ck_ai_billing_charge_status
        CHECK (
            status IN (
                'CALCULATED',
                'POSTED',
                'VOIDED',
                'ADJUSTED'
            )
        )
);

CREATE INDEX idx_ai_billing_charge_usage
    ON ai_billing_charge (
        tenant_id,
        usage_ledger_id
    );

CREATE INDEX idx_ai_billing_charge_plan
    ON ai_billing_charge (
        tenant_id,
        billing_plan_id,
        calculated_at DESC
    );
```

## 29. V054：ai_billing_adjustment

```sql
CREATE TABLE ai_billing_adjustment (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    adjustment_code VARCHAR(100) NOT NULL,
    usage_charge_id BIGINT NOT NULL,

    adjustment_type VARCHAR(32) NOT NULL,

    amount NUMERIC(24,10) NOT NULL,
    currency CHAR(3) NOT NULL,

    reason_code VARCHAR(100) NOT NULL,
    reason_description VARCHAR(1000),

    approved_by BIGINT,

    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',

    effective_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_billing_adjustment_charge
        FOREIGN KEY (tenant_id, usage_charge_id)
        REFERENCES ai_billing_charge(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_billing_adjustment_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_billing_adjustment_code
        UNIQUE (tenant_id, adjustment_code),

    CONSTRAINT ck_ai_billing_adjustment_type
        CHECK (
            adjustment_type IN (
                'CREDIT',
                'DEBIT',
                'REFUND',
                'REVERSAL'
            )
        ),

    CONSTRAINT ck_ai_billing_adjustment_status
        CHECK (
            status IN (
                'PENDING',
                'APPROVED',
                'REJECTED',
                'POSTED',
                'CANCELED'
            )
        ),

    CONSTRAINT ck_ai_billing_adjustment_amount
        CHECK (amount >= 0)
);

CREATE INDEX idx_ai_billing_adjustment_charge
    ON ai_billing_adjustment (
        tenant_id,
        usage_charge_id,
        created_at DESC
    );
```

## 30. V055：ai_audit_log

```sql
CREATE TABLE ai_audit_log (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    audit_code VARCHAR(100) NOT NULL,
    event_type VARCHAR(100) NOT NULL,

    actor_type VARCHAR(32) NOT NULL,
    actor_id BIGINT,

    service_name VARCHAR(100),

    resource_type VARCHAR(100) NOT NULL,
    resource_id VARCHAR(100),

    action_code VARCHAR(100) NOT NULL,
    result VARCHAR(32) NOT NULL,

    request_id VARCHAR(100),
    trace_id VARCHAR(100),
    run_id BIGINT,

    before_snapshot JSONB,
    after_snapshot JSONB,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,

    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_audit_log_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_audit_log_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_audit_log_code
        UNIQUE (tenant_id, audit_code),

    CONSTRAINT ck_ai_audit_log_actor
        CHECK (
            actor_type IN (
                'USER',
                'ADMIN',
                'SERVICE',
                'SYSTEM',
                'API_CLIENT'
            )
        ),

    CONSTRAINT ck_ai_audit_log_result
        CHECK (
            result IN (
                'SUCCESS',
                'FAILED',
                'DENIED',
                'PENDING'
            )
        ),

    CONSTRAINT ck_ai_audit_log_metadata
        CHECK (
            jsonb_typeof(metadata_json) = 'object'
        )
);

CREATE INDEX idx_ai_audit_log_resource
    ON ai_audit_log (
        tenant_id,
        resource_type,
        resource_id,
        occurred_at DESC
    );

CREATE INDEX idx_ai_audit_log_actor
    ON ai_audit_log (
        tenant_id,
        actor_id,
        occurred_at DESC
    );

CREATE INDEX idx_ai_audit_log_run
    ON ai_audit_log (
        tenant_id,
        run_id,
        occurred_at DESC
    );

CREATE INDEX idx_ai_audit_log_type
    ON ai_audit_log (
        tenant_id,
        event_type,
        occurred_at DESC
    );
```

## 31. V056：ai_audit_access_record

```sql
CREATE TABLE ai_audit_access_record (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    actor_user_id BIGINT NOT NULL,

    access_type VARCHAR(32) NOT NULL,

    query_scope JSONB NOT NULL DEFAULT '{}'::jsonb,
    result_count BIGINT NOT NULL DEFAULT 0,

    request_id VARCHAR(100),

    result VARCHAR(32) NOT NULL,

    occurred_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_audit_access_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_ai_audit_access_type
        CHECK (
            access_type IN (
                'QUERY',
                'EXPORT',
                'DETAIL',
                'DOWNLOAD'
            )
        ),

    CONSTRAINT ck_ai_audit_access_result
        CHECK (
            result IN (
                'SUCCESS',
                'FAILED',
                'DENIED'
            )
        ),

    CONSTRAINT ck_ai_audit_access_count
        CHECK (result_count >= 0),

    CONSTRAINT ck_ai_audit_access_scope
        CHECK (
            jsonb_typeof(query_scope) = 'object'
        )
);

CREATE INDEX idx_ai_audit_access_actor
    ON ai_audit_access_record (
        tenant_id,
        actor_user_id,
        occurred_at DESC
    );
```

---

# 第六部分：关键事务与业务流程

## 32. 审批决策事务

审批决策应在单个 Java 事务内完成：

1. 加锁审批申请。
2. 检查申请状态。
3. 检查审批有效期。
4. 检查审批人权限。
5. 检查是否允许自审。
6. 插入决策记录。
7. 根据审批模式计算最终结果。
8. 更新申请状态。
9. 写入审计事件。
10. 必要时写入 Outbox 通知。

审批人权限必须在决策时校验，不能只在审批申请创建时校验。

## 33. 审批消费事务

审批消费必须使用数据库原子性和唯一约束。

示意：

```sql
BEGIN;

SELECT *
FROM ai_approval
WHERE tenant_id = :tenant_id
  AND id = :approval_request_id
FOR UPDATE;

-- Java 服务执行状态、有效期、输入 Hash、
-- Tool Version 和当前授权校验。

INSERT INTO ai_approval_consumption (
    id,
    tenant_id,
    approval_request_id,
    run_id,
    tool_version_id,
    input_hash,
    consumption_id
)
VALUES (
    :id,
    :tenant_id,
    :approval_request_id,
    :run_id,
    :tool_version_id,
    :input_hash,
    :consumption_id
);

UPDATE ai_approval
SET status = 'CONSUMED',
    updated_at = NOW(),
    row_version = row_version + 1
WHERE tenant_id = :tenant_id
  AND id = :approval_request_id
  AND status = 'APPROVED';

COMMIT;
```

实际实现必须检查 UPDATE 影响行数，并将唯一冲突处理为幂等结果或审批消费冲突。

不得在数据库事务外先签发长期授权，再尝试补写消费记录。

## 34. Usage 入账事务

Java 接收 Python Usage 后：

1. 通过 Inbox 校验消息幂等。
2. 校验来源服务身份。
3. 校验事件归属 Tenant。
4. 校验 Run 和 Attempt 引用。
5. 规范化 Usage。
6. 检查来源事实唯一性。
7. 插入 Usage 账本。
8. 标记 Usage 为 VALIDATED。
9. 根据价格版本计算费用。
10. 插入费用记录。
11. 更新入账状态。
12. 提交事务。

重复 Usage 消息不得重复产生费用。

如果原始 Usage 缺失、冲突或数据异常，应进入待核对流程，而不是猜测数量。

## 35. 费用计算事务

计算费用时必须冻结：

- 价格版本。
- 租户计费方案版本。
- 计量数量。
- 计量单位。
- 币种。
- 折扣规则。
- 舍入规则。

计算完成后应保留完整快照。

价格变更不得回写历史费用。

如果需要补算，必须创建新的计算或调整记录，并保留历史结果。

## 36. 审计写入

重要业务操作与审计记录应尽可能处于同一 Java 本地事务。

例如：

```text
Provider Configuration Update
          |
          +---- Update Configuration
          |
          +---- Insert Audit Event
          |
          +---- Insert Outbox Event (if required)
          |
          v
       COMMIT
```

不能在配置已经成功修改后，仅依赖一个可能失败的异步日志请求记录审计。

对于跨服务操作，使用 Outbox / Inbox 和关联 ID 实现可追踪性。

---

# 第七部分：索引、性能与保留策略

## 37. 索引设计原则

| 数据 | 优先查询维度 |
|---|---|
| 审批申请 | Tenant、Status、Run、Requester |
| 审批决策 | Tenant、Approval Request |
| 审批消费 | Tenant、Approval Request |
| Usage | Tenant、Run、Usage Type、时间 |
| 价格 | Tenant、Provider、Model、Usage Type、生效时间 |
| 费用 | Tenant、Usage、Billing Plan、时间 |
| 审计 | Tenant、Resource、Actor、Event Type、时间 |
| 审计访问 | Tenant、Actor、时间 |

Usage 和 Audit 属于高增长表。

需要基于实际数据规模评估时间分区、归档和冷热分层。

不能只因为数据增长快，就直接采用复杂分区方案而不验证唯一约束和跨分区幂等语义。

## 38. 保留策略

| 数据 | 保留原则 |
|---|---|
| 审批申请 | 按企业审批和审计要求保留 |
| 审批决策 | 不得随意删除 |
| 审批消费 | 与审批历史一致 |
| Usage 账本 | 满足计费、对账和合规要求 |
| 价格版本 | 必须保留历史引用 |
| 费用记录 | 满足账务和合同要求 |
| 调整记录 | 与原始费用关联保留 |
| 审计事件 | 按审计策略保留 |
| 审计访问日志 | 按安全策略保留 |

具体期限由 DB-012 的数据生命周期策略统一管理。

---

# 第八部分：安全设计

## 39. 多租户隔离

所有租户业务数据必须带 `tenant_id`。

复合外键必须包含 Tenant ID。

任何账单、审批和审计查询都必须先执行 Tenant 权限校验。

平台级数据和租户级数据必须通过明确的数据归属模型区分。

## 40. 权限模型

建议至少区分：

- 审批申请人。
- 审批人。
- 审批管理员。
- 财务管理员。
- 计费管理员。
- Usage 查看者。
- 审计员。
- 安全管理员。

审批权限不自动包含账单查看权限。

账单查看权限不自动包含审计数据导出权限。

## 41. 数据脱敏

审批摘要、Usage Metadata 和 Audit Snapshot 必须执行脱敏。

禁止：

- 保存 API Key 明文。
- 保存 Delegation Token 明文。
- 保存密码。
- 将完整敏感输入作为审计字段。
- 将完整 Provider 原始响应无条件复制到 Java。
- 将内部推理内容写入审计快照。

## 42. 审计不可篡改

建议组合使用：

1. 数据库角色权限限制。
2. 应用层追加写入。
3. 独立审计服务。
4. 外部归档。
5. 定期完整性校验。
6. 审计访问日志。

不能仅靠一个 `immutable=true` 字段声称数据不可篡改。

---

# 第九部分：验收标准

## 43. 审批验收

| 编号 | 验收条件 |
|---|---|
| DB008-AC-001 | Java 是唯一审批权威 |
| DB008-AC-002 | 审批必须绑定明确 Run |
| DB008-AC-003 | 审批必须绑定 Tool Version |
| DB008-AC-004 | 审批必须绑定规范化输入 Hash |
| DB008-AC-005 | 审批必须绑定资源范围 |
| DB008-AC-006 | 审批人必须在决策时重新校验权限 |
| DB008-AC-007 | 审批支持过期和撤销 |
| DB008-AC-008 | 审批消费必须一次性 |
| DB008-AC-009 | 重复消费不能重复授权 |
| DB008-AC-010 | 输入变化必须重新审批 |
| DB008-AC-011 | LangGraph interrupt 不得代替 Java 审批 |
| DB008-AC-012 | 审批决策必须保留审计记录 |

## 44. Usage 验收

| 编号 | 验收条件 |
|---|---|
| DB008-AC-013 | Python 负责原始 Usage 事实 |
| DB008-AC-014 | Java 负责唯一 Usage 账本 |
| DB008-AC-015 | 同一来源事实不能重复入账 |
| DB008-AC-016 | Usage 必须关联来源事件或稳定来源 ID |
| DB008-AC-017 | Usage 必须区分单位 |
| DB008-AC-018 | Token 计量必须是非负整数 |
| DB008-AC-019 | UNKNOWN 不得自动记为零 |
| DB008-AC-020 | 允许合法迟到 Usage |
| DB008-AC-021 | 重复消息不能重复产生费用 |
| DB008-AC-022 | 异常 Usage 必须进入核对流程 |

## 45. 计费验收

| 编号 | 验收条件 |
|---|---|
| DB008-AC-023 | 价格版本发布后不可变 |
| DB008-AC-024 | 计费必须引用明确价格版本 |
| DB008-AC-025 | 计费必须引用明确租户方案版本 |
| DB008-AC-026 | 金额计算使用 NUMERIC / Decimal |
| DB008-AC-027 | 费用记录保存计算快照 |
| DB008-AC-028 | 价格变化不回写历史账单 |
| DB008-AC-029 | 费用修正通过调整记录完成 |
| DB008-AC-030 | 退款和冲正必须可追溯 |

## 46. 审计验收

| 编号 | 验收条件 |
|---|---|
| DB008-AC-031 | 关键管理操作必须产生审计事件 |
| DB008-AC-032 | 审计记录包含 Actor、Resource、Action 和 Result |
| DB008-AC-033 | 审计快照不得包含 Secret |
| DB008-AC-034 | 审计事件以追加写入为主 |
| DB008-AC-035 | 审计数据访问必须记录 |
| DB008-AC-036 | 审计查询必须执行 Tenant 和角色权限检查 |
| DB008-AC-037 | 审计归档和保留由统一生命周期策略管理 |

## 47. 一致性验收

| 编号 | 验收条件 |
|---|---|
| DB008-AC-038 | Usage 接收通过 Inbox 幂等 |
| DB008-AC-039 | Usage 入账与费用计算具有可恢复性 |
| DB008-AC-040 | Java 和 Python 不进行跨数据库事务 |
| DB008-AC-041 | 审批消费和授权签发具有原子性约束 |
| DB008-AC-042 | 历史审批决策不能被覆盖 |
| DB008-AC-043 | 历史价格和计费方案版本可以追溯 |
| DB008-AC-044 | UNKNOWN 外部副作用不能盲目重试 |
| DB008-AC-045 | 账本重复数据必须可检测和可核对 |

---

# 第十部分：待明确事项

## 48. Open Items

| 编号 | 待明确事项 | 影响范围 |
|---|---|---|
| DB008-OPEN-001 | 平台级审批策略与租户级策略继承模型 | 审批策略 |
| DB008-OPEN-002 | 多级审批和 QUORUM 的最终规则 | 审批决策 |
| DB008-OPEN-003 | 是否允许申请人自审及例外范围 | 审批 |
| DB008-OPEN-004 | 审批输入 Hash 的规范化 Schema | 审批消费 |
| DB008-OPEN-005 | 审批撤销与执行中 Tool 的竞态处理 | 审批 |
| DB008-OPEN-006 | Python 原始 Usage 的稳定唯一 ID 契约 | Usage |
| DB008-OPEN-007 | Provider 缺失 Usage 时的核对流程 | Usage |
| DB008-OPEN-008 | 平台成本和租户售价是否使用独立价格目录 | 计费 |
| DB008-OPEN-009 | 汇率和多币种换算规则 | 计费 |
| DB008-OPEN-010 | 套餐、阶梯和最低消费的正式模型 | 计费 |
| DB008-OPEN-011 | Usage 账本是否需要月度分区 | 性能 |
| DB008-OPEN-012 | Audit 是否需要独立数据库或 WORM 归档 | 审计 |
| DB008-OPEN-013 | 审计快照允许保留的字段和最大尺寸 | 审计 |
| DB008-OPEN-014 | 审计数据导出审批及水印策略 | 审计 |
| DB008-OPEN-015 | 账单周期、结算和对账任务模型 | 计费 |
| DB008-OPEN-016 | 费用重算与历史补正的完整操作协议 | 计费 |

以上事项属于待明确设计项，不能当作已冻结决策。

---

# 第十一部分：文档依赖关系

## 49. 上游依赖

| 文档 | 依赖内容 |
|---|---|
| DB-001 | Tenant、User、RBAC |
| DB-002 | Delegation、ACL、授权版本 |
| DB-003 | Provider、Model、Model Version |
| DB-006 | Tool Version 和 Tool Policy |
| DB-007 | Task、Run、Conversation |
| DB-009 | Attempt、原始 Usage、执行事实 |
| DB-011 | Outbox、Inbox、幂等 |
| DB-012 | 审计和账单数据保留 |

## 50. 下游依赖

| 模块 | 依赖内容 |
|---|---|
| Java Approval Service | 审批策略和审批记录 |
| Java Usage Service | Usage 账本 |
| Java Billing Service | 价格、计费方案、费用记录 |
| Java Audit Service | 审计事件 |
| Python AI Engine | Usage 事实提交、审批等待与结果接收 |
| React Console | 审批工作台、用量页面、账单页面、审计页面 |

---

## 51. 最终设计结论

DB-008 设计 11 张核心表：

1. `ai_approval_policy`
2. `ai_approval`
3. `ai_approval_decision`
4. `ai_approval_consumption`
5. `ai_usage_record`
6. `ai_price_version`
7. `ai_billing_plan`
8. `ai_usage_record`
9. `ai_billing_adjustment`
10. `ai_audit_log`
11. `ai_audit_log`

最终责任边界：

- Java 是唯一审批权威。
- Python 产生原始 Usage 事实。
- Java 维护唯一业务 Usage 账本。
- Java 维护价格和计费规则。
- Java 生成费用计算记录。
- Java 维护业务审计记录。
- Python 不直接写入 Java 审批、账单或审计表。
- 审批消费必须一次性。
- Usage 必须来源可追溯且幂等。
- UNKNOWN 不能被当作零用量。
- 历史价格、账单和审批记录不得随意覆盖。
- 审计数据需要独立的访问保护和保留策略。

**文档状态：V1.0-DRAFT。**

本文的表结构、PostgreSQL DDL、事务流程和验收条件均属于设计提案，不代表已经执行数据库迁移或完成业务实现。

---

## 52. 补遗：评估数据集与评估任务

> **补建依据**：`数据字典` §2 已登记 `ai_evaluation_dataset`（`UK tenant,code,version`）与 `ai_evaluation_job`（ref `platform_task`/`ai_evaluation_dataset`），DB-008 初稿遗漏。`PRD-11` 为需求真源。

### 52.1 ai_evaluation_dataset

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 ID |
| `code` | VARCHAR(100) | 是 | 数据集编码 |
| `version` | INT | 是 | 不可变版本号 |
| `sample_object_ref` | VARCHAR(500) | 否 | 样本对象受限引用（**非永久 URL**） |
| `source_policy` | JSONB | 否 | 来源与采样策略 |
| `acl_policy` | JSONB | 否 | 样本访问策略 |
| `hash` | CHAR(64) | 是 | 数据集内容摘要 |
| `status` | VARCHAR(32) | 是 | 状态 |
| `created_at` / `updated_at` | TIMESTAMPTZ | 是 | 审计时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

```sql
CREATE TABLE ai_evaluation_dataset (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL,
    code              VARCHAR(100) NOT NULL,
    version           INT          NOT NULL,
    sample_object_ref VARCHAR(500),
    source_policy     JSONB,
    acl_policy        JSONB,
    hash              CHAR(64)     NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version       BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_evaluation_dataset_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ai_evaluation_dataset_code_ver UNIQUE (tenant_id, code, version),
    CONSTRAINT fk_ai_evaluation_dataset_tenant FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant (id),
    CONSTRAINT ck_ai_evaluation_dataset_status
        CHECK (status IN ('DRAFT','ACTIVE','ARCHIVED','DELETING','DELETED')),

    CONSTRAINT ck_ai_evaluation_dataset_hash_hex
        CHECK (hash ~ '^[0-9a-f]{64}$')
);
```

**约束**：`version` 不可变 —— 修改样本必须创建新版本（复用 `ADR-205` 决策 1 原则）。`sample_object_ref` 是**受限引用**，不得存永久 URL 或公网可访问地址（`ARCH-012` §8）。

### 52.2 ai_evaluation_job

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 ID |
| `task_id` | BIGINT | 是 | 关联 `platform_task` |
| `dataset_id` | BIGINT | 是 | 数据集 ID |
| `dataset_version` | INT | 是 | 数据集版本（冗余锁版本） |
| `config_json` | JSONB | 是 | 评估配置（含 `Evaluation Config Hash` 语义，`ARCH-003` §14.2） |
| `status_projection` | VARCHAR(32) | 是 | 评估状态投影（真源在 Python `evaluation_result`） |
| `created_at` / `updated_at` | TIMESTAMPTZ | 是 | 审计时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

```sql
CREATE TABLE ai_evaluation_job (
    id               BIGSERIAL    PRIMARY KEY,
    tenant_id        BIGINT       NOT NULL,
    task_id          BIGINT       NOT NULL,
    dataset_id       BIGINT       NOT NULL,
    dataset_version  INT          NOT NULL,
    config_json      JSONB        NOT NULL,
    status_projection VARCHAR(32) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version      BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_evaluation_job_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_ai_evaluation_job_tenant FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant (id),
    CONSTRAINT fk_ai_evaluation_job_task FOREIGN KEY (tenant_id, task_id)
        REFERENCES platform_task (tenant_id, id),
    CONSTRAINT fk_ai_evaluation_job_dataset FOREIGN KEY (tenant_id, dataset_id)
        REFERENCES ai_evaluation_dataset (tenant_id, id)
);

CREATE INDEX ix_ai_evaluation_job_task ON ai_evaluation_job (tenant_id, task_id);
CREATE INDEX ix_ai_evaluation_job_status ON ai_evaluation_job (tenant_id, status_projection);
```

**约束**：`status_projection` 是**投影**（`ARCH-005` §11.2），真源是 Python 的 `evaluation_result`。不得在 Java 侧直接改判终态。

---

## 53. 补遗：预算 / 账单导入与核对 / 账本更正（V019，2026-12-21）

> **补建依据**：`PRD-16` FR-16-008/009（预算预留与结算）、FR-16-012（供应商账单导入与核对）、
> FR-16-013（费用修正与审计）；`AUDIT-GAP-001` 缺表清单。

| 表 | 职责 | 关键约束 |
|---|---|---|
| `ai_budget_account` | 预算账户（范围/周期/币种/额度） | UK tenant,account_code；额度与已用金额 ≥ 0；scope=TENANT 之外 scope_id 必填 |
| `ai_budget_reservation` | Run 预算预留 | UK tenant,reservation_key（重复创建不重复预留）；状态 RESERVED→SETTLED/RELEASED/EXPIRED/FAILED |
| `ai_budget_settlement` | 预算结算（实际费用 vs 预留差异） | UK tenant,reservation_id（一次结算）；差异可为负（实际可高于预留） |
| `ai_usage_correction` | 账本更正（append-only） | 显式关联原账本与更正后账本行；不改写历史账本；原因必填 |
| `ai_bill_import` | 供应商账单导入批次 | UK tenant,source_hash（同批次不重复导入）；保留原始引用 |
| `ai_bill_record` | 供应商账单原始记录 | UK tenant,provider_id,provider_record_id（重复导入识别） |
| `ai_bill_reconciliation` | 平台 vs 供应商核对结果 | MATCHED/PLATFORM_ONLY/PROVIDER_ONLY/AMOUNT_MISMATCH/USAGE_MISMATCH/DUPLICATE；不覆盖账本 |

### 53.1 ai_budget_account

```sql
CREATE TABLE ai_budget_account (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    account_code VARCHAR(100) NOT NULL,
    account_name VARCHAR(200) NOT NULL,

    scope_type VARCHAR(32) NOT NULL,
    scope_id BIGINT,

    currency CHAR(3) NOT NULL,
    period_type VARCHAR(32) NOT NULL DEFAULT 'MONTHLY',

    budget_limit NUMERIC(24,10) NOT NULL DEFAULT 0,
    reserved_amount NUMERIC(24,10) NOT NULL DEFAULT 0,
    settled_amount NUMERIC(24,10) NOT NULL DEFAULT 0,
    row_version BIGINT NOT NULL DEFAULT 0,

    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_budget_account_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_budget_account_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_budget_account_code
        UNIQUE (tenant_id, account_code),

    CONSTRAINT ck_ai_budget_scope_type
        CHECK (scope_type IN ('TENANT', 'USER', 'APPLICATION', 'DEPARTMENT')),

    CONSTRAINT ck_ai_budget_period_type
        CHECK (period_type IN ('DAILY', 'WEEKLY', 'MONTHLY', 'QUARTERLY', 'YEARLY', 'TOTAL')),

    CONSTRAINT ck_ai_budget_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_budget_status
        CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED')),

    CONSTRAINT ck_ai_budget_amounts
        CHECK (budget_limit >= 0 AND reserved_amount >= 0 AND settled_amount >= 0),

    CONSTRAINT ck_ai_budget_scope_id
        CHECK (scope_type = 'TENANT' OR scope_id IS NOT NULL)
);
```

### 53.2 ai_budget_reservation

```sql
CREATE TABLE ai_budget_reservation (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    budget_account_id BIGINT NOT NULL,
    run_id BIGINT NOT NULL,
    user_id BIGINT,

    reservation_key VARCHAR(150) NOT NULL,
    amount NUMERIC(24,10) NOT NULL,
    currency CHAR(3) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'RESERVED',

    reserved_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_budget_reservation_account
        FOREIGN KEY (tenant_id, budget_account_id)
        REFERENCES ai_budget_account(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_budget_reservation_run
        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_budget_reservation_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_budget_reservation_key
        UNIQUE (tenant_id, reservation_key),

    CONSTRAINT ck_ai_budget_reservation_status
        CHECK (status IN ('RESERVED', 'SETTLEMENT_PENDING', 'SETTLED', 'RELEASED', 'EXPIRED', 'FAILED')),

    CONSTRAINT ck_ai_budget_reservation_amount
        CHECK (amount >= 0),

    CONSTRAINT ck_ai_budget_reservation_currency
        CHECK (currency ~ '^[A-Z]{3}$')
);
```

### 53.3 ai_budget_settlement

```sql
CREATE TABLE ai_budget_settlement (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    reservation_id BIGINT NOT NULL,
    usage_ledger_id BIGINT,

    reserved_amount NUMERIC(24,10) NOT NULL,
    actual_amount NUMERIC(24,10) NOT NULL DEFAULT 0,
    difference_amount NUMERIC(24,10) NOT NULL DEFAULT 0,
    currency CHAR(3) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',

    settled_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_budget_settlement_reservation
        FOREIGN KEY (tenant_id, reservation_id)
        REFERENCES ai_budget_reservation(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_budget_settlement_usage
        FOREIGN KEY (tenant_id, usage_ledger_id)
        REFERENCES ai_usage_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_budget_settlement_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_budget_settlement_reservation
        UNIQUE (tenant_id, reservation_id),

    CONSTRAINT ck_ai_budget_settlement_status
        CHECK (status IN ('PENDING', 'SETTLED', 'FAILED', 'REVERSED')),

    CONSTRAINT ck_ai_budget_settlement_amounts
        CHECK (reserved_amount >= 0 AND actual_amount >= 0),

    CONSTRAINT ck_ai_budget_settlement_currency
        CHECK (currency ~ '^[A-Z]{3}$')
);
```

### 53.4 ai_usage_correction

```sql
CREATE TABLE ai_usage_correction (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    correction_code VARCHAR(100) NOT NULL,
    usage_ledger_id BIGINT NOT NULL,
    corrected_usage_ledger_id BIGINT,

    correction_type VARCHAR(32) NOT NULL,
    reason_code VARCHAR(100) NOT NULL,
    reason_description VARCHAR(1000),

    quantity_delta NUMERIC(24,8),
    amount_delta NUMERIC(24,10),
    currency CHAR(3) NOT NULL,

    before_status VARCHAR(32),
    after_status VARCHAR(32),

    corrected_by BIGINT,
    corrected_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_usage_correction_usage
        FOREIGN KEY (tenant_id, usage_ledger_id)
        REFERENCES ai_usage_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_usage_correction_corrected
        FOREIGN KEY (tenant_id, corrected_usage_ledger_id)
        REFERENCES ai_usage_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_usage_correction_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_usage_correction_code
        UNIQUE (tenant_id, correction_code),

    CONSTRAINT ck_ai_usage_correction_type
        CHECK (correction_type IN ('QUANTITY', 'AMOUNT', 'REFUND', 'DUPLICATE', 'LATE_USAGE', 'PRICE_FIX')),

    CONSTRAINT ck_ai_usage_correction_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_usage_correction_reason
        CHECK (length(trim(reason_code)) > 0)
);
```

### 53.5 ai_bill_import

```sql
CREATE TABLE ai_bill_import (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    import_code VARCHAR(100) NOT NULL,
    provider_id BIGINT NOT NULL,

    bill_period_start TIMESTAMPTZ NOT NULL,
    bill_period_end TIMESTAMPTZ NOT NULL,

    source_ref VARCHAR(500) NOT NULL,
    source_hash CHAR(64) NOT NULL,
    currency CHAR(3) NOT NULL,

    record_count INTEGER NOT NULL DEFAULT 0,
    matched_count INTEGER NOT NULL DEFAULT 0,
    diff_count INTEGER NOT NULL DEFAULT 0,

    status VARCHAR(32) NOT NULL DEFAULT 'IMPORTED',

    imported_by BIGINT,
    imported_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_bill_import_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_bill_import_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_bill_import_code
        UNIQUE (tenant_id, import_code),

    CONSTRAINT uk_ai_bill_import_source_hash
        UNIQUE (tenant_id, source_hash),

    CONSTRAINT ck_ai_bill_import_status
        CHECK (status IN ('IMPORTED', 'RECONCILING', 'COMPLETED', 'FAILED')),

    CONSTRAINT ck_ai_bill_import_period
        CHECK (bill_period_end > bill_period_start),

    CONSTRAINT ck_ai_bill_import_counts
        CHECK (record_count >= 0 AND matched_count >= 0 AND diff_count >= 0),

    CONSTRAINT ck_ai_bill_import_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_bill_import_source_hash_hex
        CHECK (source_hash ~ '^[0-9a-f]{64}$')
);
```

### 53.6 ai_bill_record

```sql
CREATE TABLE ai_bill_record (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    bill_import_id BIGINT NOT NULL,
    provider_id BIGINT NOT NULL,
    model_id BIGINT,

    provider_record_id VARCHAR(128) NOT NULL,

    usage_quantity NUMERIC(24,8),
    amount NUMERIC(24,10) NOT NULL,
    currency CHAR(3) NOT NULL,

    occurred_at TIMESTAMPTZ NOT NULL,
    raw_json JSONB NOT NULL DEFAULT '{}'::jsonb,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_bill_record_import
        FOREIGN KEY (tenant_id, bill_import_id)
        REFERENCES ai_bill_import(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_bill_record_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_bill_record_provider_record
        UNIQUE (tenant_id, provider_id, provider_record_id),

    CONSTRAINT ck_ai_bill_record_amount
        CHECK (amount >= 0),

    CONSTRAINT ck_ai_bill_record_quantity
        CHECK (usage_quantity IS NULL OR usage_quantity >= 0),

    CONSTRAINT ck_ai_bill_record_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_bill_record_raw
        CHECK (jsonb_typeof(raw_json) = 'object')
);
```

### 53.7 ai_bill_reconciliation

```sql
CREATE TABLE ai_bill_reconciliation (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    bill_import_id BIGINT NOT NULL,
    bill_record_id BIGINT,
    usage_ledger_id BIGINT,
    usage_charge_id BIGINT,

    provider_id BIGINT NOT NULL,
    model_id BIGINT,

    result_code VARCHAR(32) NOT NULL,
    platform_amount NUMERIC(24,10),
    provider_amount NUMERIC(24,10),
    amount_difference NUMERIC(24,10),
    platform_quantity NUMERIC(24,8),
    provider_quantity NUMERIC(24,8),
    currency CHAR(3) NOT NULL,

    resolution_status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    resolution_note VARCHAR(1000),
    resolved_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_bill_reconciliation_import
        FOREIGN KEY (tenant_id, bill_import_id)
        REFERENCES ai_bill_import(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_bill_reconciliation_record
        FOREIGN KEY (tenant_id, bill_record_id)
        REFERENCES ai_bill_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_bill_reconciliation_usage
        FOREIGN KEY (tenant_id, usage_ledger_id)
        REFERENCES ai_usage_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_bill_reconciliation_charge
        FOREIGN KEY (tenant_id, usage_charge_id)
        REFERENCES ai_billing_charge(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_bill_reconciliation_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_bill_reconciliation_record_usage
        UNIQUE (tenant_id, bill_import_id, bill_record_id, usage_ledger_id),

    CONSTRAINT ck_ai_bill_reconciliation_result
        CHECK (result_code IN ('MATCHED', 'PLATFORM_ONLY', 'PROVIDER_ONLY', 'AMOUNT_MISMATCH',
                               'USAGE_MISMATCH', 'PENDING', 'UNKNOWN', 'DUPLICATE')),

    CONSTRAINT ck_ai_bill_reconciliation_resolution
        CHECK (resolution_status IN ('OPEN', 'RESOLVED', 'IGNORED', 'ESCALATED')),

    CONSTRAINT ck_ai_bill_reconciliation_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_bill_reconciliation_amounts
        CHECK ((platform_amount IS NULL OR platform_amount >= 0)
               AND (provider_amount IS NULL OR provider_amount >= 0)
               AND (amount_difference IS NULL OR amount_difference >= 0))
);
```

