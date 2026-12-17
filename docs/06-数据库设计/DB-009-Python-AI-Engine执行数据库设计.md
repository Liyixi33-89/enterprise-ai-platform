# DB-009《Python AI Engine 执行数据库设计》

**版本：** V1.0-DRAFT  
**所属项目：** Enterprise AI Agent / RAG Platform  
**所属阶段：** 数据库设计  
**目标数据库：** PostgreSQL  
**数据库名称：** `ai_engine_db`  
**数据库归属：** Python AI Engine  
**技术基础：** Python 3.12+、FastAPI、SQLAlchemy 2、Alembic、PostgreSQL  
**文档状态：** 设计草案，DDL 尚未执行或验证

---

# 1. 文档目标

## 1.1 设计目标

DB-009 定义 Python AI Engine 的执行数据模型，负责持久化 AI 运行过程中的真实执行事实。

主要包括：

1. Execution 执行实例。
2. Step 执行步骤。
3. Attempt 执行尝试。
4. Checkpoint 执行检查点。
5. Agent Execution。
6. Tool Execution。
7. Workflow Execution。
8. Workflow Node Execution。
9. Conversation Context。
10. Engine Message。
11. Memory Record。
12. Usage Event。
13. Runtime Event。

本数据库是 Python AI Engine 的执行数据唯一真源。

Java Platform 可以读取经过授权的执行状态和结果投影，但不能直接访问本数据库。

## 1.2 数据库职责

`ai_engine_db` 负责：

- 保存 Python 实际执行记录。
- 保存执行步骤和尝试历史。
- 管理 Worker 执行租约。
- 使用 Fencing Token 防止旧 Worker 覆盖新 Worker 的状态。
- 保存 Agent、Tool、Workflow 执行事实。
- 持久化 LangGraph 等执行框架需要的检查点。
- 管理 Python 侧会话上下文和执行消息。
- 管理 Python 侧 Memory。
- 保存逐次调用的原始 Usage Facts。
- 保存运行时事件和事件游标。

## 1.3 不负责的内容

| 数据内容 | 唯一归属 |
|---|---|
| 租户、用户、组织、角色 | Java Platform / DB-001 |
| 用户身份认证 | Java Platform / DB-002 |
| 用户授权和 ACL | Java Platform / DB-002 |
| Provider、Key、Model 管理配置 | Java Platform / DB-003 |
| Prompt 模板和发布版本 | Java Platform / DB-004 |
| Knowledge Base、Document 元数据 | Java Platform / DB-005 |
| Agent、Tool、Workflow 定义与发布版本 | Java Platform / DB-006 |
| Conversation 业务元数据 | Java Platform / DB-007 |
| Run 业务记录 | Java Platform / DB-007 |
| Manifest 创建和业务所有权 | Java Platform / DB-007、ARCH-013 |
| 审批与唯一 Usage 账本 | Java Platform / DB-008 |
| RAG Chunk、Embedding、Generation | Python AI Engine / DB-010 |
| Outbox、Inbox 消息基础设施 | DB-011 |
| 对象存储和生命周期策略 | DB-012 |

**核心原则：Java 管理配置与治理，Python 管理执行事实。**

---

# 2. 数据库边界与部署要求

## 2.1 数据库划分

系统使用两个独立数据库：

| 数据库 | 所属服务 | 主要职责 |
|---|---|---|
| `platform_db` | Java Platform | 用户、租户、权限、配置、业务 Run、账本 |
| `ai_engine_db` | Python AI Engine | Execution、Step、Attempt、Checkpoint、Runtime Event |

两个数据库可以部署在同一个 PostgreSQL 实例中，但必须保持数据库和账号隔离。

## 2.2 数据库账号

建议建立独立账号：

| 账号 | 数据库 | 权限 |
|---|---|---|
| `platform_app` | platform_db | Java 平台业务权限 |
| `engine_app` | ai_engine_db | Python 执行权限 |
| `platform_migration` | platform_db | Java 数据库迁移权限 |
| `engine_migration` | ai_engine_db | Python 数据库迁移权限 |
| `engine_readonly` | ai_engine_db | 受控运维只读权限 |

> ⚠️ **命名差异（登记 `DEP-DB-021`，以 `ADR-203 §5.1` 为准）**：本表为早期拟名；
> 权威角色名为 `platform_owner_role` / `platform_app_role` / `platform_readonly_role` /
> `engine_owner_role` / `ai_engine_app_role` / `engine_readonly_role`（`ADR-203 §5.1`、`DB-013 §5.2`）。
> 对应关系：`platform_app` → `platform_app_role`；`platform_migration` → `platform_owner_role`；
> `engine_app` → `ai_engine_app_role`；`engine_migration` → `engine_owner_role`；
> `engine_readonly` → `engine_readonly_role`。落地以 `ADR-203` 为准（`database/platform_db/migrations/V016__create_roles_and_grants.sql`）。

Python 不得获得 `platform_db` 的数据库凭证。

Java 不得获得 Python 执行表的直接读写权限。

数据库管理员权限不能作为应用运行账号使用。

## 2.3 禁止跨数据库外键

例如：

```sql
-- 禁止
FOREIGN KEY (platform_run_id)
REFERENCES platform_db.ai_run(id);
```

`platform_run_id` 在 Python 数据库中属于弱引用。

Java Run 与 Python Execution 通过服务接口和消息事件关联。

## 2.4 租户隔离

所有租户业务表必须有：

```sql
tenant_id BIGINT NOT NULL
```

表内关联采用：

```sql
UNIQUE (tenant_id, id)
```

子表引用父表时采用：

```sql
FOREIGN KEY (tenant_id, parent_id)
REFERENCES parent_table (tenant_id, id)
```

不得只通过单独的 `id` 建立租户业务关系。

---

# 3. 核心执行模型

## 3.1 核心实体

| 实体 | 含义 | 所有权 |
|---|---|---|
| Execution | 一次实际执行 | Python |
| Step | 执行中的逻辑步骤 | Python |
| Attempt | 一次实际尝试 | Python |
| Checkpoint | 可恢复执行状态 | Python |
| Agent Execution | Agent 执行实例 | Python |
| Tool Execution | Tool 调用执行记录 | Python |
| Workflow Execution | Workflow 执行实例 | Python |
| Workflow Node Execution | Workflow 节点执行实例 | Python |
| Conversation Context | 执行上下文 | Python |
| Engine Message | 执行侧消息 | Python |
| Memory Record | 执行侧记忆 | Python |
| Usage Event | 原始调用计量事实 | Python |
| Engine Event | 运行时事件 | Python |

## 3.2 实体关系

```mermaid
erDiagram
    engine_execution ||--o{ engine_step : contains
    engine_step ||--o{ engine_attempt : attempts
    engine_execution ||--o{ engine_checkpoint : checkpoints
    engine_execution ||--o| agent_execution : agent
    engine_execution ||--o| workflow_execution : workflow
    engine_execution ||--o{ tool_execution : invokes
    workflow_execution ||--o{ workflow_node_execution : contains
    engine_execution ||--o{ engine_usage_event : reports
    engine_execution ||--o{ engine_event : emits
    engine_execution ||--o{ engine_message : produces
    conversation_context ||--o{ engine_message : contains
    conversation_context ||--o{ memory_record : stores
```

## 3.3 一次执行的层次

```text
Execution
│
├── Step 1
│   ├── Attempt 1: FAILED
│   └── Attempt 2: SUCCEEDED
│
├── Step 2
│   └── Attempt 1: SUCCEEDED
│
├── Step 3
│   ├── Tool Execution
│   └── Checkpoint
│
├── Usage Events
│
└── Runtime Events
```

说明：

- Execution 是执行容器。
- Step 表示逻辑执行阶段。
- Attempt 表示一次实际尝试。
- Checkpoint 保存可恢复状态。
- Usage Event 记录真实调用计量事实。
- Runtime Event 记录执行过程中的状态变化。

重试必须创建新的 Attempt，不得覆盖原有 Attempt。

---

# 4. 公共字段与命名规范

## 4.1 公共字段

所有租户业务表原则上包含：

| 字段 | 类型 | 约束 |
|---|---|---|
| id | BIGINT | PRIMARY KEY |
| tenant_id | BIGINT | NOT NULL |
| created_at | TIMESTAMPTZ | NOT NULL |
| updated_at | TIMESTAMPTZ | NOT NULL |
| row_version | BIGINT | NOT NULL DEFAULT 0 |

部分纯追加事件表不需要 `updated_at` 和 `row_version`，因为其记录创建后不允许修改。

## 4.2 ID 生成

使用项目统一 ID 分配方案。

本文件不重新定义主键生成算法。

外部业务标识和本地数据库主键必须区分：

| 字段 | 来源 | 说明 |
|---|---|---|
| id | Python | 本地数据库主键 |
| platform_run_id | Java | Java 业务 Run ID |
| execution_id | Python | 执行实例标识 |
| command_id | Java | 派发或控制命令标识 |
| event_id | Python | 事件唯一标识 |
| manifest_hash | Java | Manifest 内容 Hash |

## 4.3 时间规范

- PostgreSQL 时间字段使用 `TIMESTAMPTZ`。
- 数据库存储 UTC。
- Worker Lease 使用数据库时间计算。
- 不信任 Worker 客户端时间作为租约最终判断依据。
- Deadline 使用绝对时间，不在恢复时随意重置。

## 4.4 JSONB 规范

JSONB 必须具有明确 Schema。

禁止存储：

- Provider 明文 API Key。
- 长期有效 Delegation Token。
- 用户密码。
- 未脱敏的秘密凭证。
- 无约束的任意执行代码。
- 隐藏推理内容。
- 未经授权的完整外部响应。

---

# 5. engine_execution 执行实例表

## 5.1 表职责

`engine_execution` 是 Python AI Engine 的核心执行实例表。

每条记录表示一次实际执行。

它通过 `platform_run_id` 与 Java 的 Run 关联。

Python 可以保存 Java 传入的 Manifest 快照，但不拥有 Manifest 的业务发布权。

## 5.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| id | BIGINT | 是 | Python 执行主键 |
| tenant_id | BIGINT | 是 | 租户 ID |
| platform_run_id | BIGINT | 是 | Java Run ID，弱引用 |
| platform_task_id | BIGINT | 否 | Java Task ID，弱引用 |
| execution_type | VARCHAR(32) | 是 | 执行类型 |
| execution_status | VARCHAR(32) | 是 | 执行状态 |
| manifest_id | BIGINT | 是 | Java Manifest ID，弱引用 |
| manifest_hash | VARCHAR(64) | 是 | Manifest Hash |
| manifest_schema_version | VARCHAR(32) | 是 | Manifest Schema |
| manifest_json | JSONB | 是 | 已校验 Manifest 快照 |
| execution_config_hash | VARCHAR(64) | 是 | 执行配置 Hash |
| user_id | BIGINT | 否 | 发起用户 ID，弱引用 |
| deadline_at | TIMESTAMPTZ | 是 | 执行截止时间 |
| started_at | TIMESTAMPTZ | 否 | 开始时间 |
| finished_at | TIMESTAMPTZ | 否 | 结束时间 |
| lease_owner | VARCHAR(128) | 否 | 当前 Worker 标识 |
| lease_until | TIMESTAMPTZ | 否 | 租约过期时间 |
| fencing_token | BIGINT | 是 | Worker 围栏令牌 |
| heartbeat_at | TIMESTAMPTZ | 否 | 心跳时间 |
| cancel_requested_at | TIMESTAMPTZ | 否 | 取消请求时间 |
| current_checkpoint_id | BIGINT | 否 | 当前检查点 ID |
| last_event_sequence | BIGINT | 是 | 最新事件序号 |
| error_code | VARCHAR(96) | 否 | 错误编码 |
| error_summary | VARCHAR(512) | 否 | 脱敏错误摘要 |
| created_at | TIMESTAMPTZ | 是 | 创建时间 |
| updated_at | TIMESTAMPTZ | 是 | 更新时间 |
| row_version | BIGINT | 是 | 乐观锁版本 |

## 5.3 execution_type

| 值 | 说明 |
|---|---|
| CHAT | 普通模型对话 |
| AGENT | Agent 执行 |
| WORKFLOW | Workflow 执行 |
| RAG | RAG 执行 |
| EVALUATION | 评估执行 |
| DOCUMENT_PROCESSING | 文档处理执行 |

## 5.4 execution_status

| 状态 | 含义 |
|---|---|
| ACCEPTED | 已接受 |
| QUEUED | 等待 Worker |
| RUNNING | 执行中 |
| WAITING | 等待外部条件 |
| WAITING_APPROVAL | 等待审批 |
| CANCEL_REQUESTED | 收到取消请求 |
| SUCCEEDED | 成功 |
| FAILED | 明确失败 |
| CANCELLED | 已确认取消 |
| UNKNOWN | 结果未知 |
| TIMED_OUT | 已确认超时终止 |

注意：

`UNKNOWN` 不属于普通失败状态。

例如外部 Tool 请求已经发出，但请求结果未返回，Python 无法确定副作用是否已经发生，应进入 `UNKNOWN`。

不能把 UNKNOWN 转换成 FAILED 后直接重试。

`TIMED_OUT` 必须代表执行层已确认超时终止，而不是仅仅发现当前时间超过 `deadline_at`。

## 5.5 DDL

```sql
CREATE TABLE engine_execution (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    platform_run_id BIGINT NOT NULL,
    platform_task_id BIGINT,

    execution_type VARCHAR(32) NOT NULL,
    execution_status VARCHAR(32) NOT NULL DEFAULT 'ACCEPTED',

    manifest_id BIGINT NOT NULL,
    manifest_hash VARCHAR(64) NOT NULL,
    manifest_schema_version VARCHAR(32) NOT NULL,
    manifest_json JSONB NOT NULL,

    execution_config_hash VARCHAR(64) NOT NULL,

    user_id BIGINT,

    deadline_at TIMESTAMPTZ NOT NULL,

    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,

    lease_owner VARCHAR(128),
    lease_until TIMESTAMPTZ,

    fencing_token BIGINT NOT NULL DEFAULT 0,

    heartbeat_at TIMESTAMPTZ,

    cancel_requested_at TIMESTAMPTZ,

    current_checkpoint_id BIGINT,

    last_event_sequence BIGINT NOT NULL DEFAULT 0,

    error_code VARCHAR(96),
    error_summary VARCHAR(512),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_engine_execution_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_engine_execution_platform_run
        UNIQUE (tenant_id, platform_run_id),

    CONSTRAINT ck_engine_execution_type
        CHECK (
            execution_type IN (
                'CHAT',
                'AGENT',
                'WORKFLOW',
                'RAG',
                'EVALUATION',
                'DOCUMENT_PROCESSING'
            )
        ),

    CONSTRAINT ck_engine_execution_status
        CHECK (
            execution_status IN (
                'ACCEPTED',
                'QUEUED',
                'RUNNING',
                'WAITING',
                'WAITING_APPROVAL',
                'CANCEL_REQUESTED',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'UNKNOWN',
                'TIMED_OUT'
            )
        ),

    CONSTRAINT ck_engine_execution_fencing
        CHECK (fencing_token >= 0),

    CONSTRAINT ck_engine_execution_event_sequence
        CHECK (last_event_sequence >= 0),

    CONSTRAINT ck_engine_execution_manifest
        CHECK (jsonb_typeof(manifest_json) = 'object'),

    CONSTRAINT ck_engine_execution_manifest_hash
        CHECK (manifest_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_engine_execution_config_hash
        CHECK (execution_config_hash ~ '^[0-9a-f]{64}$')
);
```

## 5.6 索引

```sql
CREATE INDEX idx_engine_execution_status
ON engine_execution (
    tenant_id,
    execution_status,
    created_at
);

CREATE INDEX idx_engine_execution_deadline
ON engine_execution (
    execution_status,
    deadline_at
)
WHERE execution_status IN (
    'ACCEPTED',
    'QUEUED',
    'RUNNING',
    'WAITING',
    'WAITING_APPROVAL',
    'CANCEL_REQUESTED'
);

CREATE INDEX idx_engine_execution_lease
ON engine_execution (
    execution_status,
    lease_until
)
WHERE lease_owner IS NOT NULL;

CREATE INDEX idx_engine_execution_user
ON engine_execution (
    tenant_id,
    user_id,
    created_at DESC
)
WHERE user_id IS NOT NULL;
```

## 5.7 关键约束

1. 同一个租户的一个 Java Run 只能对应一个 Python Execution。
2. 重复收到同一个 Run 的派发命令，必须返回已有 Execution。
3. Manifest Hash 不匹配时拒绝执行。
4. Python 不允许查询 Java 数据库来补全 Manifest。
5. Manifest 不包含明文 Key 和长期凭证。
6. 当前 Worker 必须持有有效 Fencing Token。
7. 执行终态必须有明确的结果来源。
8. `UNKNOWN` 必须进入核对流程。

---

# 6. engine_step 执行步骤表

## 6.1 表职责

`engine_step` 保存一次 Execution 内的逻辑步骤。

例如 Agent 执行：

```text
AUTHORIZE
BUILD_CONTEXT
RETRIEVE
MODEL_INFERENCE
TOOL_DISPATCH
OUTPUT_VALIDATE
PERSIST_RESULT
```

Workflow 执行：

```text
START
NODE_A
NODE_B
CONDITION
PARALLEL_JOIN
END
```

Step 表示逻辑执行节点，不代表每次实际调用。

## 6.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | Step ID |
| tenant_id | BIGINT | 租户 ID |
| execution_id | BIGINT | Execution ID |
| step_sequence | BIGINT | 执行顺序 |
| step_key | VARCHAR(128) | 稳定步骤标识 |
| step_type | VARCHAR(32) | 步骤类型 |
| step_status | VARCHAR(24) | 步骤状态 |
| input_ref | JSONB | 输入摘要或安全引用 |
| output_ref | JSONB | 输出摘要或安全引用 |
| started_at | TIMESTAMPTZ | 开始时间 |
| finished_at | TIMESTAMPTZ | 完成时间 |
| error_code | VARCHAR(96) | 错误编码 |
| error_summary | VARCHAR(512) | 错误摘要 |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |
| row_version | BIGINT | 乐观锁版本 |

## 6.3 step_type

| 值 | 说明 |
|---|---|
| SYSTEM | 系统步骤 |
| MODEL | 模型调用步骤 |
| RETRIEVAL | 检索步骤 |
| TOOL | 工具调用步骤 |
| WORKFLOW_NODE | Workflow 节点 |
| MEMORY | 记忆处理步骤 |
| VALIDATION | 校验步骤 |
| OUTPUT | 输出处理步骤 |

## 6.4 step_status

| 状态 | 说明 |
|---|---|
| PENDING | 等待执行 |
| RUNNING | 执行中 |
| WAITING | 等待外部条件 |
| SUCCEEDED | 成功 |
| FAILED | 失败 |
| CANCELLED | 取消 |
| UNKNOWN | 结果未知 |
| SKIPPED | 跳过 |

## 6.5 DDL

```sql
CREATE TABLE engine_step (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    step_sequence BIGINT NOT NULL,
    step_key VARCHAR(128) NOT NULL,

    step_type VARCHAR(32) NOT NULL,
    step_status VARCHAR(24) NOT NULL DEFAULT 'PENDING',

    input_ref JSONB,
    output_ref JSONB,

    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,

    error_code VARCHAR(96),
    error_summary VARCHAR(512),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_engine_step_tenant_id
        UNIQUE (tenant_id, id),

    -- 支撑 engine_attempt / tool_execution / workflow_node_execution / engine_usage_event
    -- 的复合外键 (tenant_id, execution_id, step_id)
    CONSTRAINT uk_engine_step_execution_id
        UNIQUE (tenant_id, execution_id, id),

    CONSTRAINT uk_engine_step_execution_sequence
        UNIQUE (
            tenant_id,
            execution_id,
            step_sequence
        ),

    CONSTRAINT uk_engine_step_execution_key
        UNIQUE (
            tenant_id,
            execution_id,
            step_key
        ),

    CONSTRAINT fk_engine_step_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_step_type
        CHECK (
            step_type IN (
                'SYSTEM',
                'MODEL',
                'RETRIEVAL',
                'TOOL',
                'WORKFLOW_NODE',
                'MEMORY',
                'VALIDATION',
                'OUTPUT'
            )
        ),

    CONSTRAINT ck_engine_step_status
        CHECK (
            step_status IN (
                'PENDING',
                'RUNNING',
                'WAITING',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'UNKNOWN',
                'SKIPPED'
            )
        ),

    CONSTRAINT ck_engine_step_sequence
        CHECK (step_sequence > 0)
);
```

## 6.6 索引

```sql
CREATE INDEX idx_engine_step_execution
ON engine_step (
    tenant_id,
    execution_id,
    step_sequence
);

CREATE INDEX idx_engine_step_status
ON engine_step (
    tenant_id,
    step_status,
    created_at
);
```

---

# 7. engine_attempt 执行尝试表

## 7.1 表职责

`engine_attempt` 记录每个 Step 的实际执行尝试。

一次 Step 可以存在多条 Attempt。

例如：

| Step | Attempt | 状态 |
|---|---|---|
| MODEL_INFERENCE | 1 | FAILED |
| MODEL_INFERENCE | 2 | FAILED |
| MODEL_INFERENCE | 3 | SUCCEEDED |

禁止覆盖前一次 Attempt。

## 7.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | Attempt ID |
| tenant_id | BIGINT | 租户 ID |
| execution_id | BIGINT | Execution ID |
| step_id | BIGINT | Step ID |
| attempt_no | INTEGER | 尝试次数 |
| attempt_status | VARCHAR(24) | 尝试状态 |
| worker_id | VARCHAR(128) | Worker 标识 |
| fencing_token | BIGINT | Fencing Token |
| request_hash | VARCHAR(64) | 请求 Hash |
| response_ref | JSONB | 响应引用 |
| error_code | VARCHAR(96) | 错误编码 |
| error_summary | VARCHAR(512) | 错误摘要 |
| started_at | TIMESTAMPTZ | 开始时间 |
| finished_at | TIMESTAMPTZ | 结束时间 |
| duration_ms | BIGINT | 执行耗时 |
| created_at | TIMESTAMPTZ | 创建时间 |

## 7.3 attempt_status

| 状态 | 说明 |
|---|---|
| RUNNING | 执行中 |
| SUCCEEDED | 成功 |
| FAILED | 明确失败 |
| CANCELLED | 已取消 |
| UNKNOWN | 结果未知 |
| TIMED_OUT | 已确认超时 |

## 7.4 DDL

```sql
CREATE TABLE engine_attempt (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,
    step_id BIGINT NOT NULL,

    attempt_no INTEGER NOT NULL,

    attempt_status VARCHAR(24) NOT NULL DEFAULT 'RUNNING',

    worker_id VARCHAR(128) NOT NULL,
    fencing_token BIGINT NOT NULL,

    request_hash VARCHAR(64),

    response_ref JSONB,

    error_code VARCHAR(96),
    error_summary VARCHAR(512),

    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at TIMESTAMPTZ,

    duration_ms BIGINT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_engine_attempt_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_engine_attempt_step_no
        UNIQUE (
            tenant_id,
            step_id,
            attempt_no
        ),

    CONSTRAINT fk_engine_attempt_step
        FOREIGN KEY (
            tenant_id,
            execution_id,
            step_id
        )
        REFERENCES engine_step (
            tenant_id,
            execution_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_attempt_no
        CHECK (attempt_no > 0),

    CONSTRAINT ck_engine_attempt_status
        CHECK (
            attempt_status IN (
                'RUNNING',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'UNKNOWN',
                'TIMED_OUT'
            )
        ),

    CONSTRAINT ck_engine_attempt_fencing
        CHECK (fencing_token >= 0),

    CONSTRAINT ck_engine_attempt_duration
        CHECK (
            duration_ms IS NULL
            OR duration_ms >= 0
        ),

    CONSTRAINT ck_engine_attempt_request_hash
        CHECK (request_hash ~ '^[0-9a-f]{64}$')
);
```

## 7.5 索引

```sql
CREATE INDEX idx_engine_attempt_execution
ON engine_attempt (
    tenant_id,
    execution_id,
    created_at
);

CREATE INDEX idx_engine_attempt_step
ON engine_attempt (
    tenant_id,
    step_id,
    attempt_no
);

CREATE INDEX idx_engine_attempt_status
ON engine_attempt (
    attempt_status,
    created_at
);
```

## 7.6 Attempt 重试规则

允许重试的情况：

- 已确认请求未发送。
- 明确的可重试 Provider 错误。
- 只读操作失败，且满足安全重试条件。
- 已确认无副作用的失败。

禁止盲目重试：

- 外部写操作请求超时。
- Tool 已经执行但响应丢失。
- Worker 宕机时外部请求结果未知。
- 无外部业务幂等键的写操作。

对于结果未知的外部操作，必须先进行结果查询或人工核对。

---

# 8. Worker Lease 与 Fencing 机制

## 8.1 设计目标

防止旧 Worker 在租约过期后继续提交状态。

例如：

1. Worker A 获取 Execution。
2. Worker A 执行过程中卡死。
3. Lease 到期。
4. Worker B 获取同一个 Execution。
5. Worker A 恢复。
6. Worker A 尝试提交旧执行结果。

如果没有 Fencing，Worker A 可能覆盖 Worker B 的新状态。

## 8.2 获取租约

建议在短事务内完成：

1. 查询可领取的 Execution。
2. 使用行锁或条件更新抢占。
3. 更新 `lease_owner`。
4. 更新 `lease_until`。
5. `fencing_token` 增加。
6. 提交事务。

示例：

```sql
UPDATE engine_execution
SET
    lease_owner = :worker_id,
    lease_until = NOW() + INTERVAL '30 seconds',
    fencing_token = fencing_token + 1,
    heartbeat_at = NOW(),
    execution_status = 'RUNNING',
    started_at = COALESCE(started_at, NOW()),
    updated_at = NOW(),
    row_version = row_version + 1
WHERE
    tenant_id = :tenant_id
    AND id = :execution_id
    AND execution_status IN ('ACCEPTED', 'QUEUED')
RETURNING fencing_token;
```

生产实现还必须处理：

- 租约到期重新领取。
- `WAITING` 状态恢复。
- 取消状态。
- Deadline 到达。
- 并发 Worker 抢占。
- 已有活跃租约。

## 8.3 续租

```sql
UPDATE engine_execution
SET
    lease_until = NOW() + INTERVAL '30 seconds',
    heartbeat_at = NOW(),
    updated_at = NOW(),
    row_version = row_version + 1
WHERE
    tenant_id = :tenant_id
    AND id = :execution_id
    AND lease_owner = :worker_id
    AND fencing_token = :fencing_token
    AND lease_until > NOW()
    AND execution_status IN (
        'RUNNING',
        'WAITING',
        'WAITING_APPROVAL',
        'CANCEL_REQUESTED'
    );
```

影响行数为 0，表示当前 Worker 已经失去有效租约，必须停止提交新的执行状态。

## 8.4 Fencing 校验

所有执行状态写入都必须校验：

- Execution ID。
- Tenant ID。
- Worker ID。
- Fencing Token。
- 有效租约。
- 合法执行状态。

不能只校验 Worker ID。

旧 Worker 的 Token 即使曾经有效，在新 Worker 获取更高 Token 后也必须失效。

## 8.5 外部副作用边界

数据库 Fencing 不能自动阻止已经发往外部系统的请求。

外部写操作还必须有：

- 稳定的 `logical_call_id`。
- 业务幂等键。
- 参数 Hash。
- 外部结果查询机制。
- 明确的 UNKNOWN 状态。

---

# 9. engine_checkpoint 执行检查点表

## 9.1 表职责

保存 Python 执行过程中可恢复的状态快照。

主要用于：

- Agent 中断与恢复。
- Workflow 等待后继续执行。
- Worker 故障恢复。
- 长时间运行任务。
- LangGraph Checkpointer 持久化。

Checkpoint 是执行状态，不是业务配置快照。

## 9.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | Checkpoint ID |
| tenant_id | BIGINT | 租户 ID |
| execution_id | BIGINT | Execution ID |
| checkpoint_sequence | BIGINT | 检查点序号 |
| graph_version | VARCHAR(64) | 执行图版本 |
| runtime_version | VARCHAR(64) | Runtime 版本 |
| state_schema_version | VARCHAR(32) | State Schema |
| state_json | JSONB | 执行状态 |
| state_hash | VARCHAR(64) | 状态 Hash |
| next_action | VARCHAR(128) | 下一动作 |
| parent_checkpoint_id | BIGINT | 父检查点 |
| fencing_token | BIGINT | 创建时 Fencing Token |
| created_at | TIMESTAMPTZ | 创建时间 |

## 9.3 DDL

```sql
CREATE TABLE engine_checkpoint (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    checkpoint_sequence BIGINT NOT NULL,

    graph_version VARCHAR(64) NOT NULL,
    runtime_version VARCHAR(64) NOT NULL,
    state_schema_version VARCHAR(32) NOT NULL,

    state_json JSONB NOT NULL,
    state_hash VARCHAR(64) NOT NULL,

    next_action VARCHAR(128),

    parent_checkpoint_id BIGINT,

    fencing_token BIGINT NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_engine_checkpoint_tenant_id
        UNIQUE (tenant_id, id),

    -- 支撑以 (tenant_id, execution_id, checkpoint_id) 引用本表
    CONSTRAINT uk_engine_checkpoint_execution_id
        UNIQUE (tenant_id, execution_id, id),

    CONSTRAINT uk_engine_checkpoint_sequence
        UNIQUE (
            tenant_id,
            execution_id,
            checkpoint_sequence
        ),

    CONSTRAINT fk_engine_checkpoint_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_engine_checkpoint_parent
        FOREIGN KEY (
            tenant_id,
            execution_id,
            parent_checkpoint_id
        )
        REFERENCES engine_checkpoint (
            tenant_id,
            execution_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_checkpoint_sequence
        CHECK (checkpoint_sequence > 0),

    CONSTRAINT ck_engine_checkpoint_fencing
        CHECK (fencing_token >= 0),

    CONSTRAINT ck_engine_checkpoint_state
        CHECK (jsonb_typeof(state_json) = 'object'),

    CONSTRAINT ck_engine_checkpoint_hash
        CHECK (state_hash ~ '^[0-9a-f]{64}$')
);
```

## 9.4 索引

```sql
CREATE INDEX idx_engine_checkpoint_latest
ON engine_checkpoint (
    tenant_id,
    execution_id,
    checkpoint_sequence DESC
);
```

## 9.5 Checkpoint 安全约束

Checkpoint 不得包含：

- Provider API Key。
- 长期 Delegation Token。
- 用户认证凭证。
- 可重放的审批 Token。
- 不受控的外部连接凭证。

允许保存：

- 已提交消息引用。
- 当前执行节点。
- 下一动作。
- 预算使用情况。
- 版本 Hash。
- Tool 逻辑调用 ID。
- 已完成副作用的结果引用。
- 待核验副作用的 UNKNOWN 标识。

Checkpoint 中的历史授权不能替代恢复时的实时授权。

## 9.6 Checkpoint 与 Execution 当前指针

`engine_execution.current_checkpoint_id` 是弱引用。

为了避免创建表时循环外键，当前版本不建立该字段的数据库外键。

更新当前检查点必须：

1. 校验 Execution 的当前 Fencing Token。
2. 校验新 Checkpoint 属于同一个 Execution。
3. 校验 Checkpoint 序号大于当前序号。
4. 使用条件更新提交。
5. 在一致的事务边界中保存检查点和相关事件。

---

# 10. agent_execution Agent 执行表

## 10.1 表职责

记录一次 Agent 执行的专属状态。

Agent 的定义、发布版本、Tool 绑定和权限策略归 Java DB-006。

Python 只记录本次执行事实。

## 10.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | Agent Execution ID |
| tenant_id | BIGINT | 租户 ID |
| execution_id | BIGINT | Execution ID |
| agent_id | BIGINT | Java Agent ID，弱引用 |
| agent_version_id | BIGINT | Java Agent Version ID，弱引用 |
| agent_version_hash | VARCHAR(64) | 版本 Hash |
| iteration_count | INTEGER | 当前迭代次数 |
| tool_call_count | INTEGER | Tool 调用次数 |
| max_iterations | INTEGER | 最大迭代次数 |
| max_tool_calls | INTEGER | 最大 Tool 调用次数 |
| token_budget | BIGINT | Token 预算 |
| tokens_consumed | BIGINT | 已消耗 Token |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |

## 10.3 DDL

```sql
CREATE TABLE agent_execution (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    agent_id BIGINT NOT NULL,
    agent_version_id BIGINT NOT NULL,
    agent_version_hash VARCHAR(64) NOT NULL,

    iteration_count INTEGER NOT NULL DEFAULT 0,
    tool_call_count INTEGER NOT NULL DEFAULT 0,

    max_iterations INTEGER NOT NULL,
    max_tool_calls INTEGER NOT NULL,

    token_budget BIGINT NOT NULL,
    tokens_consumed BIGINT NOT NULL DEFAULT 0,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_agent_execution_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_agent_execution_execution
        UNIQUE (tenant_id, execution_id),

    CONSTRAINT fk_agent_execution_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_agent_execution_iteration
        CHECK (
            iteration_count >= 0
            AND max_iterations > 0
            AND iteration_count <= max_iterations
        ),

    CONSTRAINT ck_agent_execution_tool_count
        CHECK (
            tool_call_count >= 0
            AND max_tool_calls > 0
            AND tool_call_count <= max_tool_calls
        ),

    CONSTRAINT ck_agent_execution_token_budget
        CHECK (
            token_budget > 0
            AND tokens_consumed >= 0
        ),

    CONSTRAINT ck_agent_execution_version_hash
        CHECK (agent_version_hash ~ '^[0-9a-f]{64}$')
);
```

## 10.4 约束

1. 一个 Execution 最多对应一个 Agent Execution。
2. Agent Version ID 是 Java 侧弱引用。
3. Agent Version Hash 必须与 Manifest 中的值一致。
4. 执行过程中不能自动替换为最新 Agent Version。
5. 迭代次数和 Token 预算必须受 Manifest 限制。
6. 当前授权撤销后，不能继续执行受保护操作。

---

# 11. tool_execution Tool 执行表

## 11.1 表职责

保存每次 Tool 调用的执行事实。

包括：

- Tool Version。
- 逻辑调用 ID。
- 参数 Hash。
- 业务幂等键。
- 外部请求 ID。
- 调用状态。
- 结果引用。
- 副作用核验状态。

Tool 的注册、风险等级、Schema、网络策略和版本管理归 Java DB-006。

## 11.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | Tool Execution ID |
| tenant_id | BIGINT | 租户 ID |
| execution_id | BIGINT | Execution ID |
| step_id | BIGINT | 关联 Step |
| tool_id | BIGINT | Java Tool ID，弱引用 |
| tool_version_id | BIGINT | Java Tool Version ID |
| logical_call_id | VARCHAR(128) | 逻辑调用 ID |
| business_idempotency_key | VARCHAR(256) | 业务幂等键 |
| args_hash | VARCHAR(64) | 参数 Hash |
| tool_status | VARCHAR(24) | Tool 状态 |
| effect_type | VARCHAR(24) | 副作用类型 |
| external_request_id | VARCHAR(256) | 外部请求标识 |
| result_ref | JSONB | 结果引用 |
| verification_status | VARCHAR(24) | 副作用核验状态 |
| error_code | VARCHAR(96) | 错误编码 |
| error_summary | VARCHAR(512) | 错误摘要 |
| started_at | TIMESTAMPTZ | 开始时间 |
| finished_at | TIMESTAMPTZ | 结束时间 |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |
| row_version | BIGINT | 乐观锁版本 |

## 11.3 tool_status

| 状态 | 说明 |
|---|---|
| CREATED | 已创建 |
| RUNNING | 执行中 |
| WAITING_APPROVAL | 等待审批 |
| SUCCEEDED | 成功 |
| FAILED | 明确失败 |
| UNKNOWN | 外部结果未知 |
| CANCELLED | 已取消 |

## 11.4 effect_type

| 值 | 说明 |
|---|---|
| READ | 只读 |
| WRITE | 外部写入 |
| APPROVAL_REQUIRED | 需要审批 |

注意：effect_type 是副作用分类，不是授权本身。

## 11.5 verification_status

| 状态 | 说明 |
|---|---|
| NOT_REQUIRED | 无需额外核验 |
| PENDING | 等待核验 |
| CONFIRMED_SUCCESS | 已确认成功 |
| CONFIRMED_NOT_EXECUTED | 已确认未执行 |
| UNKNOWN | 仍无法确认 |

## 11.6 DDL

```sql
CREATE TABLE tool_execution (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,
    step_id BIGINT,

    tool_id BIGINT NOT NULL,
    tool_version_id BIGINT NOT NULL,

    logical_call_id VARCHAR(128) NOT NULL,

    business_idempotency_key VARCHAR(256),

    args_hash VARCHAR(64) NOT NULL,

    tool_status VARCHAR(24) NOT NULL DEFAULT 'CREATED',

    effect_type VARCHAR(24) NOT NULL,

    external_request_id VARCHAR(256),

    result_ref JSONB,

    verification_status VARCHAR(24) NOT NULL DEFAULT 'NOT_REQUIRED',

    error_code VARCHAR(96),
    error_summary VARCHAR(512),

    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_tool_execution_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_tool_execution_logical_call
        UNIQUE (
            tenant_id,
            execution_id,
            logical_call_id
        ),

    CONSTRAINT fk_tool_execution_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_tool_execution_step
        FOREIGN KEY (
            tenant_id,
            execution_id,
            step_id
        )
        REFERENCES engine_step (
            tenant_id,
            execution_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT ck_tool_execution_status
        CHECK (
            tool_status IN (
                'CREATED',
                'RUNNING',
                'WAITING_APPROVAL',
                'SUCCESS',
                'FAILED',
                'UNKNOWN',
                'CANCELED'
            )
        ),

    CONSTRAINT ck_tool_execution_effect
        CHECK (
            effect_type IN (
                'READ',
                'WRITE',
                'APPROVAL_REQUIRED'
            )
        ),

    CONSTRAINT ck_tool_execution_verification
        CHECK (
            verification_status IN (
                'NOT_REQUIRED',
                'PENDING',
                'CONFIRMED_SUCCESS',
                'CONFIRMED_NOT_EXECUTED',
                'UNKNOWN'
            )
        ),

    CONSTRAINT ck_tool_execution_args_hash
        CHECK (args_hash ~ '^[0-9a-f]{64}$')
);
```

## 11.7 索引

```sql
CREATE INDEX idx_tool_execution_execution
ON tool_execution (
    tenant_id,
    execution_id,
    created_at
);

CREATE INDEX idx_tool_execution_unknown
ON tool_execution (
    tenant_id,
    verification_status,
    updated_at
)
WHERE verification_status IN (
    'PENDING',
    'UNKNOWN'
);

CREATE INDEX idx_tool_execution_external_request
ON tool_execution (
    external_request_id
)
WHERE external_request_id IS NOT NULL;
```

## 11.8 外部副作用执行协议

必须采用以下流程：

```mermaid
sequenceDiagram
    participant W as Worker
    participant DB as ai_engine_db
    participant T as External Tool
    participant J as Java Approval API

    W->>J: 请求当前授权/审批消费
    J-->>W: 授权结果
    W->>DB: 创建 Tool Intent
    DB-->>W: Intent 已持久化
    W->>T: 执行外部请求
    T-->>W: 外部结果
    W->>DB: 保存结果与状态
```

如果外部请求超时：

1. 不直接创建新的逻辑调用。
2. 将 Tool Execution 标记为 `UNKNOWN`。
3. `verification_status` 进入 `PENDING` 或 `UNKNOWN`。
4. 优先通过外部请求 ID 查询结果。
5. 必要时交由业务人员核对。
6. 只有确认未执行，才允许按原业务语义重新发起。

审批必须由 Java 权威审批 API 执行一次性 CAS 消费。

LangGraph interrupt/resume 不能代替审批。

---

# 12. workflow_execution Workflow 执行表

## 12.1 表职责

保存一次 Workflow 的实际执行信息。

Workflow 定义、节点配置、连线、版本和发布归 Java DB-006。

Python 根据 Manifest 中明确的 Workflow Version 执行。

## 12.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | Workflow Execution ID |
| tenant_id | BIGINT | 租户 ID |
| execution_id | BIGINT | Execution ID |
| workflow_id | BIGINT | Java Workflow ID |
| workflow_version_id | BIGINT | Java Workflow Version ID |
| definition_hash | VARCHAR(64) | 定义 Hash |
| current_node_id | VARCHAR(128) | 当前节点 |
| completed_node_count | INTEGER | 已完成节点数 |
| failed_node_count | INTEGER | 失败节点数 |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |

## 12.3 DDL

```sql
CREATE TABLE workflow_execution (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    workflow_id BIGINT NOT NULL,
    workflow_version_id BIGINT NOT NULL,

    definition_hash VARCHAR(64) NOT NULL,

    current_node_id VARCHAR(128),

    completed_node_count INTEGER NOT NULL DEFAULT 0,
    failed_node_count INTEGER NOT NULL DEFAULT 0,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_workflow_execution_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_workflow_execution_execution
        UNIQUE (tenant_id, execution_id),

    CONSTRAINT fk_workflow_execution_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_workflow_execution_hash
        CHECK (definition_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_workflow_execution_counts
        CHECK (
            completed_node_count >= 0
            AND failed_node_count >= 0
        )
);
```

## 12.4 关键约束

- 一个 Execution 最多对应一个 Workflow Execution。
- Workflow Version 使用显式版本 ID。
- Workflow 定义 Hash 必须与 Manifest 匹配。
- 执行期间不得自动加载最新 Workflow 定义。
- 节点执行状态由 Workflow Node Execution 和 Step 共同记录。

---

# 13. workflow_node_execution Workflow 节点执行表

## 13.1 表职责

保存 Workflow 中每个节点的实际执行记录。

同一个节点可能因分支、循环或重试产生多次执行记录。

因此不能仅用 `workflow_execution_id + node_id` 作为唯一约束。

## 13.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | 节点执行 ID |
| tenant_id | BIGINT | 租户 ID |
| workflow_execution_id | BIGINT | Workflow Execution ID |
| execution_id | BIGINT | Execution ID |
| step_id | BIGINT | 关联 Step |
| node_id | VARCHAR(128) | Workflow 节点 ID |
| node_sequence | BIGINT | 节点执行序号 |
| branch_id | VARCHAR(128) | 分支标识 |
| node_status | VARCHAR(24) | 节点状态 |
| input_ref | JSONB | 输入引用 |
| output_ref | JSONB | 输出引用 |
| started_at | TIMESTAMPTZ | 开始时间 |
| finished_at | TIMESTAMPTZ | 结束时间 |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |

## 13.3 DDL

```sql
CREATE TABLE workflow_node_execution (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    workflow_execution_id BIGINT NOT NULL,
    execution_id BIGINT NOT NULL,
    step_id BIGINT NOT NULL,

    node_id VARCHAR(128) NOT NULL,

    node_sequence BIGINT NOT NULL,

    branch_id VARCHAR(128),

    node_status VARCHAR(24) NOT NULL DEFAULT 'PENDING',

    input_ref JSONB,
    output_ref JSONB,

    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_workflow_node_execution_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_workflow_node_execution_sequence
        UNIQUE (
            tenant_id,
            workflow_execution_id,
            node_sequence
        ),

    CONSTRAINT fk_workflow_node_execution_workflow
        FOREIGN KEY (
            tenant_id,
            workflow_execution_id
        )
        REFERENCES workflow_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_workflow_node_execution_step
        FOREIGN KEY (
            tenant_id,
            execution_id,
            step_id
        )
        REFERENCES engine_step (
            tenant_id,
            execution_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT ck_workflow_node_execution_status
        CHECK (
            node_status IN (
                'PENDING',
                'RUNNING',
                'WAITING',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'SKIPPED',
                'UNKNOWN'
            )
        ),

    CONSTRAINT ck_workflow_node_execution_sequence
        CHECK (node_sequence > 0)
);
```

## 13.4 索引

```sql
CREATE INDEX idx_workflow_node_execution_node
ON workflow_node_execution (
    tenant_id,
    workflow_execution_id,
    node_id,
    node_sequence
);

CREATE INDEX idx_workflow_node_execution_status
ON workflow_node_execution (
    tenant_id,
    node_status,
    created_at
);
```

---

# 14. conversation_context 会话上下文表

## 14.1 表职责

Python 负责执行上下文、历史消息处理、摘要和 Memory 策略。

但 Java 拥有 Conversation 业务元数据、用户可读范围、删除策略和授权。

因此，Python 的 `conversation_context` 是执行侧上下文记录，不是新的 Conversation 业务管理中心。

## 14.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | Context ID |
| tenant_id | BIGINT | 租户 ID |
| platform_conversation_id | BIGINT | Java Conversation ID，弱引用 |
| user_id | BIGINT | 用户 ID，弱引用 |
| last_message_sequence | BIGINT | 已提交消息序号 |
| summary_ref | JSONB | 摘要引用 |
| context_version | BIGINT | 上下文版本 |
| auth_epoch_snapshot | BIGINT | 最近授权版本快照，仅供失效判断 |
| context_status | VARCHAR(24) | 上下文状态 |
| deleted_at | TIMESTAMPTZ | 清理时间 |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |
| row_version | BIGINT | 乐观锁版本 |

## 14.3 DDL

```sql
CREATE TABLE conversation_context (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    platform_conversation_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,

    last_message_sequence BIGINT NOT NULL DEFAULT 0,

    summary_ref JSONB,

    context_version BIGINT NOT NULL DEFAULT 0,

    auth_epoch_snapshot BIGINT,

    context_status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',

    deleted_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_conversation_context_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_conversation_context_conversation
        UNIQUE (
            tenant_id,
            platform_conversation_id
        ),

    CONSTRAINT ck_conversation_context_status
        CHECK (
            context_status IN (
                'ACTIVE',
                'DELETING',
                'DELETED'
            )
        ),

    CONSTRAINT ck_conversation_context_sequence
        CHECK (last_message_sequence >= 0)
);
```

## 14.4 关键规则

1. `platform_conversation_id` 是 Java 弱引用。
2. Python 不允许创建新的平台 Conversation。
3. Python 不允许自行扩大用户的对话访问范围。
4. `auth_epoch_snapshot` 不能作为当前授权证明。
5. 每次恢复或访问受保护上下文，都需要重新确认授权。
6. Java 删除对话时先撤销访问，再通过命令要求 Python 清理。
7. 清理失败必须可重试。

---

# 15. engine_message 执行消息表

## 15.1 表职责

保存 Python 执行侧使用的消息记录。

主要用于：

- Agent Context。
- Prompt 输入组装。
- Tool Call 与 Tool Result 配对。
- 执行恢复。
- 上下文窗口裁剪。
- LangGraph 消息状态持久化。

与 Java DB-007 的用户可见 Message 不同。

**Java Message 是业务展示记录，Python Engine Message 是执行上下文记录。**

两者不能通过双向写入制造双重真源。

## 15.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | 消息 ID |
| tenant_id | BIGINT | 租户 ID |
| context_id | BIGINT | Context ID |
| execution_id | BIGINT | Execution ID |
| message_sequence | BIGINT | 消息顺序 |
| message_role | VARCHAR(24) | 消息角色 |
| message_type | VARCHAR(32) | 消息类型 |
| tool_call_id | VARCHAR(128) | Tool Call ID |
| content | JSONB | 执行消息内容 |
| content_hash | VARCHAR(64) | 内容 Hash |
| source_message_id | BIGINT | Java Message 弱引用 |
| created_at | TIMESTAMPTZ | 创建时间 |

## 15.3 message_role

| 值 | 说明 |
|---|---|
| SYSTEM | 系统消息 |
| USER | 用户消息 |
| ASSISTANT | Assistant 消息 |
| TOOL | Tool 结果消息 |

## 15.4 DDL

```sql
CREATE TABLE engine_message (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    context_id BIGINT NOT NULL,
    execution_id BIGINT NOT NULL,

    message_sequence BIGINT NOT NULL,

    message_role VARCHAR(24) NOT NULL,
    message_type VARCHAR(32) NOT NULL DEFAULT 'TEXT',

    tool_call_id VARCHAR(128),

    content JSONB NOT NULL,

    content_hash VARCHAR(64) NOT NULL,

    source_message_id BIGINT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_engine_message_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_engine_message_sequence
        UNIQUE (
            tenant_id,
            context_id,
            message_sequence
        ),

    CONSTRAINT fk_engine_message_context
        FOREIGN KEY (tenant_id, context_id)
        REFERENCES conversation_context (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_engine_message_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_message_role
        CHECK (
            message_role IN (
                'SYSTEM',
                'USER',
                'ASSISTANT',
                'TOOL'
            )
        ),

    CONSTRAINT ck_engine_message_type
        CHECK (
            message_type IN (
                'TEXT',
                'TOOL_CALL',
                'TOOL_RESULT',
                'MULTIMODAL',
                'STRUCTURED'
            )
        ),

    CONSTRAINT ck_engine_message_content
        CHECK (jsonb_typeof(content) IN ('object', 'array')),

    CONSTRAINT ck_engine_message_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$')
);
```

## 15.5 索引

```sql
CREATE INDEX idx_engine_message_context
ON engine_message (
    tenant_id,
    context_id,
    message_sequence
);

CREATE INDEX idx_engine_message_execution
ON engine_message (
    tenant_id,
    execution_id,
    created_at
);

CREATE INDEX idx_engine_message_tool_call
ON engine_message (
    tenant_id,
    tool_call_id
)
WHERE tool_call_id IS NOT NULL;
```

## 15.6 Tool Call 与 Tool Result 配对

必须保证：

- Tool Call 有稳定 `tool_call_id`。
- Tool Result 引用对应的 Tool Call。
- 历史裁剪不能拆开必须配对的 Tool Call 和 Tool Result。
- 不得把 Tool 结果错误地转换为普通 Assistant 文本。
- Tool 参数和结果必须经过敏感信息脱敏。
- 不能将模型生成的任意文本直接当成可执行 Tool 请求。

## 15.7 内容保存策略

默认保存执行所需的最小消息数据。

以下内容不应无条件持久化：

- 隐藏推理内容。
- Provider Secret。
- 长期访问 Token。
- 不受限制的完整外部响应。
- 不需要保留的超大模型中间输出。

---

# 16. memory_record 记忆记录表

## 16.1 表职责

Python 管理执行侧 Memory，包括：

- 当前上下文。
- 会话摘要。
- 显式长期记忆。
- 经策略允许的语义记忆。

Java 负责 Memory 的用户访问权限、数据保留策略、删除授权和审计。

Memory 不能成为跨用户共享的隐式信息池。

## 16.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | Memory ID |
| tenant_id | BIGINT | 租户 ID |
| context_id | BIGINT | Context ID，可空 |
| user_id | BIGINT | 用户 ID，弱引用 |
| memory_type | VARCHAR(32) | 记忆类型 |
| content | JSONB | 记忆内容 |
| content_hash | VARCHAR(64) | 内容 Hash |
| acl_epoch_snapshot | BIGINT | 授权版本快照 |
| expires_at | TIMESTAMPTZ | 过期时间 |
| memory_status | VARCHAR(24) | 状态 |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |

## 16.3 memory_type

| 值 | 说明 |
|---|---|
| CONTEXT | 当前上下文 |
| SUMMARY | 会话摘要 |
| EXPLICIT | 显式记忆 |
| SEMANTIC | 语义记忆 |

## 16.4 DDL

```sql
CREATE TABLE memory_record (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    context_id BIGINT,

    user_id BIGINT NOT NULL,

    memory_type VARCHAR(32) NOT NULL,

    content JSONB NOT NULL,

    content_hash VARCHAR(64) NOT NULL,

    acl_epoch_snapshot BIGINT,

    expires_at TIMESTAMPTZ,

    memory_status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_memory_record_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT fk_memory_record_context
        FOREIGN KEY (tenant_id, context_id)
        REFERENCES conversation_context (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_memory_record_type
        CHECK (
            memory_type IN (
                'CONTEXT',
                'SUMMARY',
                'EXPLICIT',
                'SEMANTIC'
            )
        ),

    CONSTRAINT ck_memory_record_status
        CHECK (
            memory_status IN (
                'ACTIVE',
                'EXPIRED',
                'DELETING',
                'DELETED'
            )
        ),

    CONSTRAINT ck_memory_record_content
        CHECK (jsonb_typeof(content) = 'object'),

    CONSTRAINT ck_memory_record_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$')
);
```

## 16.5 索引

```sql
CREATE INDEX idx_memory_record_user
ON memory_record (
    tenant_id,
    user_id,
    memory_type,
    created_at DESC
);

CREATE INDEX idx_memory_record_expiry
ON memory_record (
    expires_at
)
WHERE expires_at IS NOT NULL;

CREATE INDEX idx_memory_record_context
ON memory_record (
    tenant_id,
    context_id
)
WHERE context_id IS NOT NULL;
```

## 16.6 Memory 安全要求

1. 每条 Memory 必须绑定 Tenant 和 User。
2. 不允许默认跨用户共享语义记忆。
3. 访问前校验当前用户和资源权限。
4. 授权版本快照不能替代当前授权查询。
5. 删除时先撤销读取能力，再执行物理清理。
6. 过期记忆不能继续进入 Prompt。
7. 记忆写入必须经过内容治理和大小限制。
8. Memory 不得存储密码、API Key 或长期凭证。

说明：本表只保存 Memory 元数据与结构化内容。需要向量检索的 Memory Index 应与 DB-010 的向量存储策略统一设计，不能直接在本表中假设已完成向量索引。

---

# 17. engine_usage_event 原始 Usage 事件表

## 17.1 表职责

Python 记录每一次实际模型调用或其他可计量调用的原始 Usage Facts。

Java DB-008 才是唯一业务 Usage Ledger。

Python 不计算最终账单，不创建第二套账本。

## 17.2 计量原则

一次逻辑调用可能有多个 Attempt。

每个实际 Provider 请求都必须能够独立识别。

例如：

| Call | Attempt | 结果 |
|---|---|---|
| call-01 | 1 | FAILED |
| call-01 | 2 | SUCCEEDED |

实际计量应根据 Provider 返回的真实事实和来源类型记录。

不能因为某个 Attempt 失败就默认 Usage 为零。

## 17.3 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | Usage Event ID |
| tenant_id | BIGINT | 租户 ID |
| execution_id | BIGINT | Execution ID |
| step_id | BIGINT | Step ID，可空 |
| attempt_id | BIGINT | Attempt ID，可空 |
| call_id | VARCHAR(128) | 逻辑调用 ID |
| attempt_no | INTEGER | 调用尝试次数 |
| provider_request_id | VARCHAR(256) | Provider 请求 ID |
| model_version_id | BIGINT | Java Model Version 弱引用 |
| usage_source | VARCHAR(32) | 计量来源 |
| input_tokens | BIGINT | 输入 Token |
| output_tokens | BIGINT | 输出 Token |
| cached_input_tokens | BIGINT | 缓存输入 Token |
| total_tokens | BIGINT | 总 Token |
| provider_usage_json | JSONB | 原始计量摘要 |
| occurred_at | TIMESTAMPTZ | 调用时间 |
| reported_at | TIMESTAMPTZ | 上报时间 |

## 17.4 usage_source

| 值 | 说明 |
|---|---|
| PROVIDER_REPORTED | Provider 实际返回 |
| ESTIMATED | 本地估算 |
| UNKNOWN | 无法确定 |

## 17.5 DDL

```sql
CREATE TABLE engine_usage_event (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    step_id BIGINT,
    attempt_id BIGINT,

    call_id VARCHAR(128) NOT NULL,
    attempt_no INTEGER NOT NULL,

    provider_request_id VARCHAR(256),

    model_version_id BIGINT NOT NULL,

    usage_source VARCHAR(32) NOT NULL,

    input_tokens BIGINT,
    output_tokens BIGINT,
    cached_input_tokens BIGINT,
    total_tokens BIGINT,

    provider_usage_json JSONB,

    occurred_at TIMESTAMPTZ NOT NULL,
    reported_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_engine_usage_event_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_engine_usage_call_attempt
        UNIQUE (
            tenant_id,
            call_id,
            attempt_no
        ),

    CONSTRAINT fk_engine_usage_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_engine_usage_step
        FOREIGN KEY (
            tenant_id,
            execution_id,
            step_id
        )
        REFERENCES engine_step (
            tenant_id,
            execution_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT fk_engine_usage_attempt
        FOREIGN KEY (tenant_id, attempt_id)
        REFERENCES engine_attempt (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_usage_attempt_no
        CHECK (attempt_no > 0),

    CONSTRAINT ck_engine_usage_source
        CHECK (
            usage_source IN (
                'PROVIDER_REPORTED',
                'ESTIMATED',
                'UNKNOWN'
            )
        ),

    CONSTRAINT ck_engine_usage_tokens
        CHECK (
            (input_tokens IS NULL OR input_tokens >= 0)
            AND (output_tokens IS NULL OR output_tokens >= 0)
            AND (cached_input_tokens IS NULL OR cached_input_tokens >= 0)
            AND (total_tokens IS NULL OR total_tokens >= 0)
        ),

    CONSTRAINT ck_engine_usage_json
        CHECK (
            provider_usage_json IS NULL
            OR jsonb_typeof(provider_usage_json) = 'object'
        )
);
```

## 17.6 索引

```sql
CREATE INDEX idx_engine_usage_execution
ON engine_usage_event (
    tenant_id,
    execution_id,
    occurred_at
);

CREATE INDEX idx_engine_usage_model
ON engine_usage_event (
    tenant_id,
    model_version_id,
    occurred_at
);

CREATE INDEX idx_engine_usage_provider_request
ON engine_usage_event (
    provider_request_id
)
WHERE provider_request_id IS NOT NULL;
```

## 17.7 UNKNOWN Usage 处理

如果 Provider 调用已经发生，但 Usage 返回丢失：

- `usage_source = UNKNOWN`。
- Token 字段允许为 NULL。
- 不允许把 UNKNOWN 自动写成 0。
- 需要支持后续补报和对账。
- Java DB-008 通过稳定业务标识完成唯一入账。

本表的唯一键是执行侧幂等约束，不替代 Java 账本的业务唯一性。

---

# 18. engine_event 运行时事件表

## 18.1 表职责

保存 Python AI Engine 产生的运行时事件。

包括：

- Execution 已接受。
- Worker 已领取。
- Step 开始。
- Step 完成。
- Tool 等待审批。
- Execution 等待。
- Execution 失败。
- Execution 成功。
- Execution 取消。
- Checkpoint 创建。
- Usage 已产生。

事件是 Python 执行事实的持久化记录。

Java 通过 DB-011 定义的消息机制消费事件，构建业务投影。

## 18.2 字段设计

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | Event ID |
| tenant_id | BIGINT | 租户 ID |
| execution_id | BIGINT | Execution ID |
| event_sequence | BIGINT | Execution 内事件序号 |
| event_type | VARCHAR(64) | 事件类型 |
| event_schema_version | VARCHAR(32) | 事件 Schema |
| event_payload | JSONB | 脱敏事件载荷 |
| occurred_at | TIMESTAMPTZ | 发生时间 |
| created_at | TIMESTAMPTZ | 持久化时间 |

## 18.3 event_type

建议首批支持：

| 事件 | 说明 |
|---|---|
| EXECUTION_ACCEPTED | 执行已接受 |
| EXECUTION_STARTED | 执行开始 |
| EXECUTION_WAITING | 执行等待 |
| EXECUTION_RESUMED | 执行恢复 |
| EXECUTION_CANCEL_REQUESTED | 收到取消请求 |
| EXECUTION_SUCCEEDED | 执行成功 |
| EXECUTION_FAILED | 执行失败 |
| EXECUTION_CANCELLED | 执行取消 |
| EXECUTION_UNKNOWN | 结果未知 |
| STEP_STARTED | 步骤开始 |
| STEP_SUCCEEDED | 步骤成功 |
| STEP_FAILED | 步骤失败 |
| TOOL_STARTED | Tool 开始 |
| TOOL_WAITING_APPROVAL | Tool 等待审批 |
| TOOL_SUCCEEDED | Tool 成功 |
| TOOL_UNKNOWN | Tool 结果未知 |
| CHECKPOINT_CREATED | 检查点创建 |
| USAGE_RECORDED | Usage 已记录 |

## 18.4 DDL

```sql
CREATE TABLE engine_event (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    event_sequence BIGINT NOT NULL,

    event_type VARCHAR(64) NOT NULL,
    event_schema_version VARCHAR(32) NOT NULL,

    event_payload JSONB NOT NULL,

    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_engine_event_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_engine_event_sequence
        UNIQUE (
            tenant_id,
            execution_id,
            event_sequence
        ),

    CONSTRAINT fk_engine_event_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_event_sequence
        CHECK (event_sequence > 0),

    CONSTRAINT ck_engine_event_payload
        CHECK (jsonb_typeof(event_payload) = 'object')
);
```

## 18.5 索引

```sql
CREATE INDEX idx_engine_event_execution
ON engine_event (
    tenant_id,
    execution_id,
    event_sequence
);

CREATE INDEX idx_engine_event_type
ON engine_event (
    tenant_id,
    event_type,
    created_at
);
```

## 18.6 事件序号生成

事件序号必须在数据库事务内可靠分配。

建议：

1. 锁定对应 Execution 行。
2. 读取当前 `last_event_sequence`。
3. 分配下一个序号。
4. 插入 `engine_event`。
5. 更新 Execution 的事件游标。
6. 在同一事务提交。

伪代码：

```sql
BEGIN;

SELECT last_event_sequence
FROM engine_execution
WHERE tenant_id = :tenant_id
  AND id = :execution_id
FOR UPDATE;

-- 应用层分配 next_sequence

INSERT INTO engine_event (
    id,
    tenant_id,
    execution_id,
    event_sequence,
    event_type,
    event_schema_version,
    event_payload,
    occurred_at
)
VALUES (
    :id,
    :tenant_id,
    :execution_id,
    :next_sequence,
    :event_type,
    :schema_version,
    :payload,
    NOW()
);

UPDATE engine_execution
SET
    last_event_sequence = :next_sequence,
    updated_at = NOW()
WHERE tenant_id = :tenant_id
  AND id = :execution_id;

COMMIT;
```

生产实现应把事件插入和业务状态变更放在同一事务中。

事件提交成功后才能向客户端或 Java 推送。

---

# 19. 事务与一致性要求

## 19.1 不使用跨服务事务

Java 与 Python 不进行跨数据库事务。

不使用分布式事务伪装成强一致。

采用：

- Java Outbox。
- Python Inbox。
- Python 执行本地事务。
- Python 事件持久化。
- Java 事件消费。
- 幂等处理。
- 状态对账。

## 19.2 Python 执行提交边界

一次执行状态提交应尽可能保证以下内容在同一个 Python 本地事务中：

- Step 状态。
- Attempt 结果。
- Checkpoint。
- Execution 状态投影。
- Runtime Event。
- 待发送事件记录。

其中 Outbox 表由 DB-011 定义，不能在 DB-009 中重复建立另一套消息投递机制。

## 19.3 模型调用事务边界

不能在执行 Provider 请求时长期持有数据库事务。

推荐：

```text
事务 A：创建 Attempt / 记录执行意图
提交

外部操作：调用 Provider

事务 B：保存 Attempt 结果 / Usage Event / Runtime Event
提交
```

外部调用超时后，根据实际结果进入 FAILED 或 UNKNOWN。

## 19.4 Execution 与 Attempt 的一致性

- Execution 成功，必须满足其业务执行图已经达到成功条件。
- Execution 失败，不得删除历史成功步骤。
- Attempt 失败，不代表 Step 一定失败；仍可能存在后续重试。
- UNKNOWN 不能被自动归并为 FAILED。
- Step 状态必须反映该逻辑步骤的最终判定。

---

# 20. Execution 状态机

## 20.1 状态迁移

```mermaid
stateDiagram-v2
    [*] --> ACCEPTED
    ACCEPTED --> QUEUED
    QUEUED --> RUNNING
    RUNNING --> WAITING
    WAITING --> RUNNING
    RUNNING --> WAITING_APPROVAL
    WAITING_APPROVAL --> RUNNING
    RUNNING --> CANCEL_REQUESTED
    WAITING --> CANCEL_REQUESTED
    WAITING_APPROVAL --> CANCEL_REQUESTED
    CANCEL_REQUESTED --> CANCELLED
    RUNNING --> SUCCEEDED
    RUNNING --> FAILED
    RUNNING --> UNKNOWN
    UNKNOWN --> RUNNING
    UNKNOWN --> SUCCEEDED
    UNKNOWN --> FAILED
    UNKNOWN --> CANCELLED
    RUNNING --> TIMED_OUT
```

## 20.2 状态约束

1. Execution 创建后必须先持久化，再执行外部操作。
2. 运行状态只能通过合法迁移改变。
3. 已完成的 Execution 不允许无理由重新进入 RUNNING。
4. UNKNOWN 只有经过核验才能转换为明确结果。
5. CANCEL_REQUESTED 不代表已经取消。
6. Worker Lease 失效不代表 Execution 失败。
7. Deadline 到达不自动证明执行已经停止。
8. 恢复必须使用原 Manifest 和兼容的 Checkpoint。

---

# 21. 恢复与 Checkpoint 协议

## 21.1 恢复前置检查

Python 收到恢复命令后必须检查：

- `platform_run_id`。
- Execution ID。
- Manifest ID。
- Manifest Hash。
- Checkpoint ID。
- Checkpoint Hash。
- Runtime Version。
- State Schema Version。
- Deadline。
- 当前 Worker Lease。
- Fencing Token。
- 未完成的 Tool 副作用。
- 当前 Java 授权结果。

## 21.2 恢复流程

```mermaid
sequenceDiagram
    participant J as Java Platform
    participant M as MQ
    participant P as Python API
    participant DB as ai_engine_db
    participant W as Worker

    J->>M: Resume Command
    M->>P: Deliver Command
    P->>DB: Inbox 幂等检查
    P->>DB: 查询 Execution/Checkpoint
    P->>J: 当前授权复核
    J-->>P: 授权结果
    P->>DB: 创建恢复任务
    P-->>M: 接收确认
    W->>DB: 获取 Lease/Fencing
    W->>DB: 加载原 Checkpoint
    W->>W: 继续执行
    W->>DB: 持久化新状态
```

## 21.3 恢复禁止项

禁止：

- 自动替换为最新 Agent Version。
- 自动替换为最新 Prompt Version。
- 自动替换为最新 Workflow Version。
- 忽略已过期 Deadline。
- 使用旧审批结果批准新参数。
- 跳过当前权限检查。
- 对 UNKNOWN 外部副作用盲目重放。
- 允许旧 Worker 覆盖新 Worker 的状态。

---

# 22. 授权与安全边界

## 22.1 Delegation 校验

Python 必须校验 Java 签发的短期 Delegation。

至少包含：

- Issuer。
- Audience。
- Tenant。
- User。
- Run。
- Manifest Hash。
- Actions。
- Resources。
- Auth Epoch。
- Issued At。
- Expiration。
- JTI。

Delegation 过期必须拒绝。

不能通过宽松的时间差判断放行已过期凭证。

## 22.2 动态授权

以下操作必须重新确认当前授权：

- Tool 调用。
- RAG 检索。
- Memory 读取。
- Workflow 恢复。
- Checkpoint 恢复。
- 受保护数据输出。
- 高风险操作。
- 外部副作用执行。

Manifest 仅冻结配置，不冻结授权。

## 22.3 Tool 权限交集

有效 Tool 权限应为：

```text
当前用户授权
∩ Agent Version Tool 绑定
∩ Tool Version 风险策略
∩ Tenant Policy
∩ 资源范围
∩ 网络出口范围
∩ 审批结果（适用时）
```

模型不能自行扩大 Tool 权限。

## 22.4 数据脱敏

日志和 Runtime Event 默认保存：

- 执行 ID。
- Step ID。
- Attempt ID。
- 状态。
- 时间。
- 错误编码。
- 脱敏摘要。
- 参数 Hash。
- 结果引用。

不默认保存完整敏感正文。

---

# 23. 与 DB-010、DB-011 的职责边界

## 23.1 DB-010

DB-010 负责：

- Document Processing 详细处理数据。
- Document Chunk。
- Embedding Record。
- Generation。
- Retrieval Record。
- 向量索引。
- 文档处理与检索数据。

DB-009 的 `engine_execution` 可以通过 `execution_type = DOCUMENT_PROCESSING` 表示一次处理执行，但不因此把 Chunk、Embedding、Generation 表搬入 DB-009。

## 23.2 DB-011

DB-011 负责：

- Python Inbox。
- Python Outbox。
- Java Inbox。
- Java Outbox。
- 消息投递状态。
- 消费幂等。
- 重试。
- 事件传输与补偿。

DB-009 的 `engine_event` 是执行事实记录，不是完整消息投递机制。

`engine_event` 不替代 Outbox。

## 23.3 DB-012

DB-012 负责：

- 文件对象引用。
- 对象存储。
- 删除任务。
- 保留策略。
- 数据清理。
- 生命周期 ACK。

DB-009 的 `result_ref`、`input_ref` 和 `summary_ref` 只能引用受控对象，不能自行定义对象生命周期。

---

# 24. 数据保留与分区建议

## 24.1 主要数据量风险

高增长表：

1. `engine_event`
2. `engine_attempt`
3. `engine_usage_event`
4. `engine_message`
5. `engine_checkpoint`
6. `tool_execution`

## 24.2 分区策略

初期建议先进行容量监控，不立即对所有表进行分区。

当单表规模和查询负载达到明确阈值后，再评估按月或按租户范围分区。

尤其注意：

PostgreSQL 分区表的唯一约束通常要求包含分区键。因此不能直接把现有唯一约束照搬到分区表。

必须在分区方案中重新验证：

- 主键唯一性。
- 事件幂等键。
- Tenant 隔离。
- 外键可用性。
- 查询计划。
- 数据归档。
- 分区删除与保留策略。

## 24.3 初步保留建议

| 数据 | 初步策略 |
|---|---|
| Execution | 按租户保留策略 |
| Step | 与 Execution 生命周期关联 |
| Attempt | 保留可审计执行历史 |
| Checkpoint | 按恢复与保留策略清理 |
| Tool Execution | 保留副作用核验所需记录 |
| Engine Event | 可归档或按策略清理 |
| Engine Message | 受会话删除与保留策略控制 |
| Memory | 按用户授权和期限清理 |
| Usage Event | 保留对账所需事实 |

以上为建议，不构成已冻结的统一保留期限。具体期限由 DB-012 和平台数据治理策略确定。

---

# 25. Migration 迁移规划

## 25.1 迁移原则

Python 使用 Alembic 管理数据库迁移。

禁止在应用启动时使用 SQLAlchemy `create_all()` 作为生产迁移方案。

迁移必须遵循：

1. 先确认 PostgreSQL 版本和扩展能力。
2. 建立独立 `ai_engine_db`。
3. 创建独立数据库账号。
4. 建立基础执行表。
5. 创建复合唯一键和复合外键。
6. 建立索引。
7. 增加状态约束。
8. 验证租户隔离。
9. 验证 Fencing 并发控制。
10. 验证 Checkpoint 恢复。
11. 验证跨数据库访问拒绝。

## 25.2 迁移版本建议

以下仅是建议拆分，不指定正式 Alembic Revision ID。

| 顺序 | 迁移内容 |
|---|---|
| 1 | engine_execution |
| 2 | engine_step |
| 3 | engine_attempt |
| 4 | engine_checkpoint |
| 5 | agent_execution |
| 6 | tool_execution |
| 7 | workflow_execution |
| 8 | workflow_node_execution |
| 9 | conversation_context |
| 10 | engine_message |
| 11 | memory_record |
| 12 | engine_usage_event |
| 13 | engine_event |
| 14 | 复合约束与索引优化 |

由于 DB-008 已被本次工作流跳过，且前序迁移编号尚未通过真实仓库清单统一确认，本文不人为指定 V046、V047 等连续版本号。

正式 Revision ID 必须在检查现有 Alembic 迁移目录后确定。

## 25.3 迁移验收

必须验证：

- 所有表存在 `tenant_id`。
- 所有内部外键包含 Tenant。
- 所有唯一约束符合租户隔离要求。
- 不存在 `platform_db` 外键。
- `engine_app` 无权访问 `platform_db`。
- 旧 Worker 不能提交新 Worker 的状态。
- 同一个 Run 不产生重复 Execution。
- 重复命令不会产生重复 Tool 副作用。
- Checkpoint 可以恢复。
- UNKNOWN 可以核对。
- Usage 可以补报。
- Event 可以重放和对账。

---

# 26. 验收标准

| 编号 | 验收项 | 预期结果 |
|---|---|---|
| DB009-AC-001 | 创建 Execution | 成功保存 Python 执行记录 |
| DB009-AC-002 | 同一 Run 重复派发 | 返回原 Execution |
| DB009-AC-003 | 不同 Tenant 使用相同外部 ID | 不产生跨租户数据访问 |
| DB009-AC-004 | Manifest Hash 不匹配 | 拒绝执行 |
| DB009-AC-005 | Manifest 含明文 Secret | 拒绝或清除 |
| DB009-AC-006 | 创建 Step | 绑定正确 Execution |
| DB009-AC-007 | Step 重试 | 创建新 Attempt |
| DB009-AC-008 | 历史 Attempt | 不被覆盖 |
| DB009-AC-009 | Attempt 失败后重试成功 | Step 状态正确 |
| DB009-AC-010 | 获取 Worker Lease | 生成新 Fencing Token |
| DB009-AC-011 | Lease 续租 | 只允许当前 Worker |
| DB009-AC-012 | 旧 Worker 提交 | 被拒绝 |
| DB009-AC-013 | 两个 Worker 并发抢占 | 只能有一个有效持有者 |
| DB009-AC-014 | Worker 宕机 | Lease 到期后可重新领取 |
| DB009-AC-015 | Deadline 到达 | 不伪造已停止状态 |
| DB009-AC-016 | Checkpoint 创建 | 保存状态 Hash |
| DB009-AC-017 | Checkpoint 恢复 | 版本和 Hash 匹配 |
| DB009-AC-018 | Checkpoint 含 Secret | 拒绝持久化 |
| DB009-AC-019 | Agent Execution | 关联正确 Agent Version |
| DB009-AC-020 | Agent 迭代预算 | 超限停止 |
| DB009-AC-021 | Tool 参数 Hash | 与实际调用参数一致 |
| DB009-AC-022 | Tool 外部写超时 | 进入 UNKNOWN |
| DB009-AC-023 | Tool UNKNOWN | 禁止盲目重试 |
| DB009-AC-024 | Tool 结果查询 | 可核验外部副作用 |
| DB009-AC-025 | Workflow Execution | 绑定原始 Workflow Version |
| DB009-AC-026 | Workflow 节点重试 | 保留历史执行记录 |
| DB009-AC-027 | Context 读取 | 重新检查当前授权 |
| DB009-AC-028 | Engine Message | 序号唯一 |
| DB009-AC-029 | Tool Call / Result | 正确配对 |
| DB009-AC-030 | Memory 隔离 | 用户间不可越权读取 |
| DB009-AC-031 | Memory 删除 | 撤权后立即拒读 |
| DB009-AC-032 | Usage Event | 按 Call 和 Attempt 去重 |
| DB009-AC-033 | UNKNOWN Usage | 不自动记为零 |
| DB009-AC-034 | Runtime Event | Execution 内序号唯一 |
| DB009-AC-035 | Event 重放 | 不重复改变状态 |
| DB009-AC-036 | Event 持久化 | 先提交再推送 |
| DB009-AC-037 | Python 访问 platform_db | 数据库权限拒绝 |
| DB009-AC-038 | Java 访问 engine 表 | 数据库权限拒绝 |
| DB009-AC-039 | 跨数据库外键 | 不允许出现 |
| DB009-AC-040 | Python 迁移 | 由 Alembic 管理 |
| DB009-AC-041 | 应用启动 | 不依赖 create_all |
| DB009-AC-042 | Execution 恢复 | 重新校验 Delegation |
| DB009-AC-043 | 审批等待 | 不将 LangGraph interrupt 当批准 |
| DB009-AC-044 | 取消请求 | 必须等待 Python 确认 |
| DB009-AC-045 | 运行数据删除 | 遵循 DB-012 生命周期策略 |

---

# 27. 待明确设计事项

| 编号 | 待明确事项 | 影响范围 |
|---|---|---|
| DB009-OPEN-001 | Execution 是否需要支持父子 Execution | Agent / Workflow |
| DB009-OPEN-002 | LangGraph Checkpointer 的最终适配方式 | Checkpoint |
| DB009-OPEN-003 | Checkpoint 大对象是否转移到对象存储 | Checkpoint / DB-012 |
| DB009-OPEN-004 | Runtime State Schema 的兼容策略 | 恢复 |
| DB009-OPEN-005 | Worker Lease 的最终时长和续租周期 | 执行调度 |
| DB009-OPEN-006 | Fencing Token 的跨 Worker 分配与校验实现 | 并发安全 |
| DB009-OPEN-007 | Tool 外部结果核验协议 | Tool |
| DB009-OPEN-008 | UNKNOWN 的自动核验与人工处理边界 | Tool |
| DB009-OPEN-009 | Event 长期保留与分区策略 | Event |
| DB009-OPEN-010 | Usage UNKNOWN 后续补报协议 | DB-008 |
| DB009-OPEN-011 | Engine Message 与 Java Message 的最终同步协议 | DB-007 |
| DB009-OPEN-012 | Memory 是否采用独立向量表 | DB-010 |
| DB009-OPEN-013 | Runtime Trace 与 Event 的关联方式 | ARCH-009 |
| DB009-OPEN-014 | 并行 Workflow 节点的序号与分支协议 | Workflow |
| DB009-OPEN-015 | Execution 终态核验与 Java 状态投影协议 | DB-007、DB-011 |

---

# 28. 与其他文档的依赖关系

| 文档 | 依赖内容 |
|---|---|
| ARCH-001 | 总体系统架构 |
| ARCH-002 | Java Platform 架构 |
| ARCH-003 | Python AI Engine 架构 |
| ARCH-008 | Agent、Tool、Workflow 安全执行 |
| ARCH-009 | 可观测性、Trace 与审计 |
| ARCH-010 | 部署、环境隔离与容灾 |
| ARCH-011 | API 契约与内部服务通信 |
| ARCH-013 | 配置版本与运行 Manifest |
| DB-001 | Tenant、User 基础身份 |
| DB-002 | 授权、Delegation、ACL |
| DB-003 | Model Version 和 Secret Lease |
| DB-004 | Prompt Version |
| DB-005 | Knowledge Base、Document Version |
| DB-006 | Agent、Tool、Workflow Version |
| DB-007 | Java Conversation、Run、Task |
| DB-008 | 审批和唯一 Usage Ledger |
| DB-010 | RAG、Chunk、Embedding、Generation |
| DB-011 | Outbox、Inbox、事件传递 |
| DB-012 | 文件对象和数据生命周期 |

---

# 29. 设计结论

DB-009 建立 Python AI Engine 的执行数据库基础。

关键结论：

1. `engine_execution` 是 Python 真实执行实例的唯一真源。
2. `engine_step` 表示逻辑执行步骤。
3. `engine_attempt` 表示一次实际尝试。
4. `engine_checkpoint` 支持执行恢复。
5. `agent_execution`、`tool_execution` 和 `workflow_execution` 保存具体执行事实。
6. `conversation_context`、`engine_message` 和 `memory_record` 管理 Python 执行侧上下文。
7. `engine_usage_event` 只保存原始 Usage Facts，不是第二账本。
8. `engine_event` 保存执行事件，不替代 DB-011 的 Outbox/Inbox。
9. Worker Lease 与 Fencing 防止旧 Worker 覆盖新状态。
10. UNKNOWN 必须独立核验，不得盲目重试。
11. Manifest 冻结执行配置，但不冻结授权。
12. Python 不访问 Java 数据库，不建立跨库外键。

**文档状态：V1.0-DRAFT。**

本文包含 13 张核心表的 PostgreSQL DDL 设计提案。所有 SQL 尚未在目标 PostgreSQL 实例中执行、验证或形成 Alembic 正式迁移。表字段与索引仍需以实际迁移实施时的依赖文档和数据库能力为准。

**下一份按原始 12 份数据库设计清单进入：DB-010《RAG、Chunk、Embedding 与 Generation 数据库设计》。**

---

## 26. 补遗：agent_execution_step 与 evaluation_result

> **补建依据**：`数据字典` §3 已登记两表，DB-009 初稿遗漏。

### 26.1 agent_execution_step

**职责**：Agent 执行过程中的单步记录（迭代 → 模型调用 / 工具调用）。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 ID |
| `agent_execution_id` | BIGINT | 是 | 所属 Agent 执行 |
| `step_id` | VARCHAR(64) | 是 | 逻辑步骤标识（`ARCH-009` §4.1） |
| `model_call_id` | VARCHAR(100) | 否 | 模型调用标识 |
| `tool_execution_id` | BIGINT | 否 | Tool 执行引用 |
| `created_at` / `updated_at` | TIMESTAMPTZ | 是 | 审计时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

```sql
CREATE TABLE agent_execution_step (
    id                 BIGSERIAL    PRIMARY KEY,
    tenant_id          BIGINT       NOT NULL,
    agent_execution_id BIGINT       NOT NULL,
    step_id            VARCHAR(64)  NOT NULL,
    model_call_id      VARCHAR(100),
    tool_execution_id  BIGINT,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version        BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_agent_execution_step_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_agent_execution_step_step UNIQUE (tenant_id, agent_execution_id, step_id),
    CONSTRAINT fk_agent_execution_step_exec FOREIGN KEY (tenant_id, agent_execution_id)
        REFERENCES agent_execution (tenant_id, id),
    CONSTRAINT fk_agent_execution_step_tool FOREIGN KEY (tenant_id, tool_execution_id)
        REFERENCES tool_execution (tenant_id, id)
);

CREATE INDEX ix_agent_execution_step_tool ON agent_execution_step (tenant_id, tool_execution_id);
```

**约束**：
- `step_id` 在**同一 Agent 执行内唯一**，跨执行可复用（`ARCH-009` §4.2「`step_id` 标识逻辑执行步骤」）。
- `tool_execution_id` 可空（纯推理步骤无工具调用）。
- **不外键到 `engine_step`**：`engine_step` 是执行引擎通用步骤，`agent_execution_step` 是 Agent 语义步骤，两者通过 `ARCH-003` §5.3 的 Handler 分离保持独立。

### 26.2 evaluation_result

**职责**：评估结果的事实表（Python 为真源，Java `ai_evaluation_job.status_projection` 为投影）。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 ID |
| `execution_id` | BIGINT | 是 | 关联执行 |
| `platform_job_id` | BIGINT | 是 | Java 侧 `ai_evaluation_job` 弱引用 |
| `case_id` | VARCHAR(100) | 是 | 评估用例标识 |
| `metric` | VARCHAR(64) | 是 | 指标名（`Recall@K`/MRR/NDCG/Faithfulness 等） |
| `metric_version` | VARCHAR(32) | 是 | 指标定义版本 |
| `value` | NUMERIC(20,8) | 否 | 指标值；**NULL 表示未测量，不是 0** |
| `output_ref` | VARCHAR(500) | 否 | 输出引用 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |

```sql
CREATE TABLE evaluation_result (
    id              BIGSERIAL     PRIMARY KEY,
    tenant_id       BIGINT        NOT NULL,
    execution_id    BIGINT        NOT NULL,
    platform_job_id BIGINT        NOT NULL,
    case_id         VARCHAR(100)  NOT NULL,
    metric          VARCHAR(64)   NOT NULL,
    metric_version  VARCHAR(32)   NOT NULL,
    value           NUMERIC(20,8),
    output_ref      VARCHAR(500),
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_evaluation_result_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_evaluation_result_case_metric
        UNIQUE (tenant_id, platform_job_id, case_id, metric, metric_version),
    CONSTRAINT fk_evaluation_result_exec FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
);

CREATE INDEX ix_evaluation_result_job ON evaluation_result (tenant_id, platform_job_id);
CREATE INDEX ix_evaluation_result_metric ON evaluation_result (tenant_id, metric, metric_version);
```

**约束**：
- **`value` 为 NULL 表示未测量**，不得用 0 代替（`ARCH-003` §14.2「不同版本结果不能混在一起无条件比较」的前提）。
- `metric_version` 必须记录 —— `ARCH-003` §14.2「评估结果必须关联 … Evaluation Config Hash」。
- `platform_job_id` 是 **Java ID 弱引用**，不建跨库外键（`ADR-203`）。
