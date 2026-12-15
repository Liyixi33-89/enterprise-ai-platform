# DB-006《Agent、Tool 与 Workflow 数据库设计》

**文档编号**：DB-006  
**文档名称**：Agent、Tool 与 Workflow 数据库设计  
**版本**：V1.0-DRAFT  
**所属项目**：Enterprise AI Agent / RAG Platform  
**数据库**：PostgreSQL  
**归属数据库**：`platform_db`  
**关联数据库**：`ai_engine_db`  
**主要责任方**：Java Platform  
**关联文档**：PRD-06、PRD-07、PRD-08、ARCH-005、ARCH-006、ARCH-008、ARCH-013、DB-001、DB-002、DB-003、DB-004、DB-005、DB-009、DB-011  
**文档状态**：设计草案，DDL 尚未执行或验证

---

## 1. 设计目标

本文定义企业级 AI Agent / RAG 平台中 Agent、Tool、Workflow 的元数据与版本数据库设计。

主要解决：

1. Agent、Tool、Workflow 的定义和生命周期。
2. Agent、Tool、Workflow 的不可变版本管理。
3. Agent 与 Tool 的绑定关系。
4. Workflow 节点、边和执行配置的版本化管理。
5. Agent、Tool、Workflow 的发布和回滚。
6. 发布版本与运行 Manifest 的关联。
7. Tool 授权、风险等级和审批策略。
8. 多租户隔离与跨服务执行边界。

### 1.1 核心设计原则

| 原则 | 要求 |
|---|---|
| 配置归 Java | 定义、版本、绑定、发布由 Java 管理 |
| 执行归 Python | 实际执行记录由 Python 管理 |
| 发布版本不可变 | 已发布版本不能原地修改 |
| 运行配置冻结 | Run 必须引用明确的版本和 Manifest |
| 权限动态校验 | Manifest 不冻结授权 |
| Tool 最小权限 | 只能使用被授权的 Tool 和资源范围 |
| 高风险操作审批 | 审批必须通过 Java 权威审批服务 |
| 多租户隔离 | 所有企业业务表必须带 tenant_id |
| 跨库不建外键 | Java 与 Python 数据库独立 |
| 消息可靠传递 | 使用 Outbox / Inbox 和幂等处理 |

### 1.2 不在本文定义的内容

以下内容由其他文档负责：

- 用户、角色、权限、资源授权：DB-001、DB-002。
- Provider、Model、Key、Routing：DB-003。
- Prompt 模板与版本：DB-004。
- 知识库和文档元数据：DB-005。
- Python 执行记录、Step、Attempt、Checkpoint：DB-009。
- Outbox、Inbox、事件记录：DB-011。

本文不重复创建 Python 执行表，也不重复创建 Prompt、Model、Knowledge Base 的核心表。

---

## 2. 双数据库职责边界

### 2.1 Java Platform：配置与治理

Java `platform_db` 管理：

- Agent 定义。
- Agent Version。
- Agent Tool Binding。
- Tool 定义。
- Tool Version。
- Tool Policy。
- Workflow 定义。
- Workflow Version。
- Workflow Node。
- Workflow Edge。
- Workflow 发布。
- Agent、Tool、Workflow 的授权和发布状态。
- 发布版本指针。
- 配置版本依赖。
- Manifest 生成所需的配置元数据。

### 2.2 Python AI Engine：运行与执行

Python `ai_engine_db` 管理：

- Agent Run。
- Agent Execution。
- Tool Execution。
- Tool Attempt。
- Workflow Execution。
- Workflow Node Execution。
- Runtime Event。
- Checkpoint。
- Retry。
- 执行结果。
- 执行错误。
- 外部副作用状态。

Python 不得成为 Agent、Tool、Workflow 定义的第二个管理中心。

### 2.3 数据归属图

```text
                  React
                    |
                    v
              Java Platform
                    |
                platform_db
                    |
       +------------+-------------+
       |            |             |
       v            v             v
     Agent         Tool        Workflow
    Definition   Definition   Definition
    Version      Version      Version
    Binding      Policy       Node / Edge
       |            |             |
       +------------+-------------+
                    |
             Publish / Manifest
                    |
                    v
              Python AI Engine
                    |
                ai_engine_db
                    |
       +------------+-------------+
       |            |             |
       v            v             v
    Agent Run   Tool Attempt   Workflow Run
    Execution   Tool Result    Node Execution
    Checkpoint  Runtime Event  Checkpoint
```

---

## 3. 核心领域模型

### 3.1 Agent

Agent 是一个可配置的 AI 执行主体。

主要包含：

- Agent 基础信息。
- Agent 指令与 Prompt 引用。
- Model 引用。
- Tool 绑定。
- Knowledge Base 引用。
- Memory 配置。
- Runtime 策略。
- 安全策略。
- 发布版本。

Agent 定义不直接保存实际运行状态。

### 3.2 Tool

Tool 是 Agent 或 Workflow 可调用的受控能力。

示例：

- HTTP API Tool。
- Database Query Tool。
- MCP Tool。
- Internal Service Tool。
- Knowledge Search Tool。
- File Operation Tool。

Tool 定义不等于 Tool 授权。

必须区分：

1. Tool 是否存在。
2. Tool 是否发布。
3. Agent 是否绑定该 Tool。
4. 当前用户是否有权使用。
5. Tool 当前是否允许执行。
6. Tool 是否需要审批。
7. Tool 的资源和网络访问范围。

### 3.3 Workflow

Workflow 是由节点和边组成的有向执行流程。

主要包含：

- Workflow Definition。
- Workflow Version。
- Node。
- Edge。
- 节点执行策略。
- 输入输出映射。
- 条件分支。
- 错误处理策略。
- 重试策略。
- 发布状态。

Workflow 图结构必须在发布时经过静态校验。

### 3.4 版本模型

三类对象均采用相同的版本原则：

```text
Definition
   |
   +---- Version 1
   |
   +---- Version 2
   |
   +---- Version 3
             |
             v
       Published Version
             |
             v
       Execution Manifest
             |
             v
          Runtime
```

Definition 是可编辑的逻辑对象。

Version 是某一时刻的配置快照。

Published Version 是经过验证并允许被运行引用的版本。

Manifest 是一次 Run 的不可变配置清单。

---

## 4. 数据库表结构总览

本文设计以下核心表：

| 序号 | 表名 | 中文名称 | 职责 |
|---|---|---|---|
| 1 | `ai_agent_config` | Agent 定义表 | Agent 基础信息和发布指针 |
| 2 | `ai_agent_version` | Agent 版本表 | Agent 不可变配置快照 |
| 3 | `ai_tool_config` | Tool 定义表 | Tool 基础信息和发布指针 |
| 4 | `ai_tool_version` | Tool 版本表 | Tool 不可变配置快照 |
| 5 | `ai_agent_tool` | Agent Tool 绑定表 | Agent 对 Tool 的版本化绑定关系 |
| 6 | `ai_workflow_config` | Workflow 定义表 | Workflow 基础信息和发布指针 |
| 7 | `ai_workflow_version` | Workflow 版本表 | Workflow 不可变配置快照 |
| 8 | `ai_workflow_node` | Workflow 节点表 | Workflow 版本节点 |
| 9 | `ai_workflow_edge` | Workflow 边表 | Workflow 版本连接关系 |

共 9 张核心表。

### 4.1 为什么采用版本化绑定

Agent 与 Tool 的关系本身会变化：

- 某个 Agent 可能新增 Tool。
- 某个 Tool 可能更换版本。
- 某个 Tool 可能调整权限范围。
- 某个 Agent 可能移除 Tool。

如果直接修改一张当前绑定表，历史 Agent Version 就可能失去原始配置依据。

因此绑定关系必须与 Agent Version 关联。

### 4.2 为什么 Workflow 节点和边独立存储

Workflow 通常需要：

- 节点级别查询。
- 节点级别版本校验。
- 边的完整性检查。
- 节点执行配置检查。
- 图结构校验。
- 按节点生成执行 Manifest。

因此不建议将整个 Workflow 仅作为一段不可查询的 JSON。

节点和边作为独立关系表，节点配置仍可使用 JSONB 表达。

---

## 5. 公共字段规范

所有 9 张表使用：

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `tenant_id` | BIGINT | 租户 ID |
| `created_at` | TIMESTAMPTZ | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 更新时间 |
| `row_version` | BIGINT | 乐观锁版本 |

要求：

1. 企业表必须包含 `tenant_id`。
2. 每张表必须具有 `UNIQUE (tenant_id, id)`。
3. 同库外键采用租户复合外键。
4. 不允许跨租户关联。
5. 已发布版本不可变。
6. JSONB 只保存配置数据，不保存密钥。
7. 运行时不允许使用 `latest` 解析版本。
8. ID 由平台统一生成，具体 ID 分配策略以项目 ID 架构决策为准。

---

## 6. Agent 定义表：ai_agent_config

### 6.1 表职责

保存 Agent 的逻辑定义。

包括：

- Agent 编码。
- Agent 名称。
- 描述。
- Agent 类型。
- 当前发布版本。
- 生命周期状态。

不保存实际运行记录。

### 6.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 |
| `code` | VARCHAR(100) | 是 | Agent 编码 |
| `name` | VARCHAR(200) | 是 | Agent 名称 |
| `description` | VARCHAR(1000) | 否 | 描述 |
| `agent_type` | VARCHAR(50) | 是 | Agent 类型 |
| `published_version_id` | BIGINT | 否 | 当前发布版本 |
| `status` | VARCHAR(32) | 是 | 状态 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 是 | 更新时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

### 6.3 Agent 类型

建议初始支持：

| 类型 | 说明 |
|---|---|
| `GENERAL` | 通用 Agent |
| `RAG` | RAG Agent |
| `WORKFLOW` | Workflow 驱动 Agent |
| `ASSISTANT` | 对话型 Agent |
| `SPECIALIZED` | 领域专用 Agent |

类型仅用于业务分类和运行能力选择，不代表权限。

### 6.4 状态

- `DRAFT`
- `PUBLISHED`
- `DISABLED`
- `DELETING`
- `DELETED`

禁用 Agent 后，不允许创建新的 Run。

历史 Run 的状态由 DB-009 管理。

---

## 7. Agent 版本表：ai_agent_version

### 7.1 表职责

保存 Agent 不可变配置快照。

每次修改 Agent 配置，创建新的 Version。

### 7.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 |
| `agent_id` | BIGINT | 是 | Agent ID |
| `version` | INTEGER | 是 | 版本号 |
| `version_label` | VARCHAR(100) | 否 | 版本标签 |
| `definition_json` | JSONB | 是 | Agent 配置 |
| `definition_hash` | CHAR(64) | 是 | 配置 Hash |
| `schema_version` | VARCHAR(50) | 是 | 配置 Schema 版本 |
| `dependency_hash` | CHAR(64) | 是 | 依赖配置 Hash |
| `status` | VARCHAR(32) | 是 | 版本状态 |
| `published_at` | TIMESTAMPTZ | 否 | 发布时间 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 是 | 更新时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

### 7.3 definition_json 结构

建议包含：

```json
{
  "schemaVersion": "1.0",
  "agentType": "RAG",
  "description": "企业知识助手",
  "modelRef": {
    "modelVersionId": "30001"
  },
  "promptRef": {
    "promptVersionId": "40001",
    "definitionHash": "..."
  },
  "memoryConfig": {
    "enabled": true,
    "strategy": "WINDOW"
  },
  "ragConfig": {
    "enabled": true,
    "knowledgeBaseIds": ["50001"]
  },
  "runtimePolicy": {
    "maxSteps": 20,
    "timeoutSeconds": 120
  }
}
```

这是结构示例，不代表所有字段已经冻结。

配置必须通过 JSON Schema 或等效结构校验。

禁止：

- 将 Provider API Key 写入 JSON。
- 使用任意 Python 表达式。
- 使用 `eval` 或 `exec`。
- 允许 Agent 配置任意导入模块。
- 将动态 SQL 或任意 Shell 命令作为自由执行配置。

### 7.4 版本状态

- `DRAFT`
- `VALIDATING`
- `VALIDATED`
- `PUBLISHED`
- `REVOKED`
- `FAILED`

已发布版本不得修改配置内容。

如需修改，创建新版本。

### 7.5 Prompt、Model、KB 引用规则

Agent Version 必须引用明确版本：

- Model Version ID。
- Prompt Version ID。
- Knowledge Base ID。
- 需要固定版本的其他依赖。

对可动态变化的授权资源，Manifest 不得把历史授权状态当作永久授权。

知识库激活 Generation 的实际选择规则应在创建 Run 时解析并冻结为 Manifest 中的明确资源版本引用。

---

## 8. Tool 定义表：ai_tool_config

### 8.1 表职责

保存 Tool 的逻辑定义。

Tool 表示一种可被 Agent 或 Workflow 调用的能力。

### 8.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 |
| `code` | VARCHAR(100) | 是 | Tool 编码 |
| `name` | VARCHAR(200) | 是 | Tool 名称 |
| `description` | VARCHAR(1000) | 否 | 描述 |
| `tool_type` | VARCHAR(50) | 是 | Tool 类型 |
| `ownership_type` | VARCHAR(32) | 是 | 平台或租户自定义 |
| `published_version_id` | BIGINT | 否 | 当前发布版本 |
| `status` | VARCHAR(32) | 是 | 状态 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 是 | 更新时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

### 8.3 Tool 类型

| 类型 | 说明 |
|---|---|
| `HTTP_API` | HTTP API |
| `MCP` | MCP Tool |
| `INTERNAL_SERVICE` | 平台内部服务 |
| `DATABASE_QUERY` | 数据查询 |
| `KNOWLEDGE_SEARCH` | 知识库搜索 |
| `FILE_OPERATION` | 文件操作 |

Tool 类型不等于执行权限。

例如，定义了一个 HTTP Tool，不代表它可以访问任意 URL。

### 8.4 ownership_type

- `PLATFORM`
- `TENANT`

平台内置 Tool 不能被租户修改平台定义。

租户自定义 Tool 必须受租户隔离和安全策略控制。

---

## 9. Tool 版本表：ai_tool_version

### 9.1 表职责

保存 Tool 的不可变执行定义。

### 9.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 |
| `tool_id` | BIGINT | 是 | Tool ID |
| `version` | INTEGER | 是 | 版本号 |
| `version_label` | VARCHAR(100) | 否 | 版本标签 |
| `input_schema` | JSONB | 是 | 输入参数 Schema |
| `output_schema` | JSONB | 是 | 输出 Schema |
| `execution_config` | JSONB | 是 | 执行配置 |
| `security_policy` | JSONB | 是 | 安全策略 |
| `risk_level` | VARCHAR(32) | 是 | 风险等级 |
| `definition_hash` | CHAR(64) | 是 | 配置 Hash |
| `schema_version` | VARCHAR(50) | 是 | Schema 版本 |
| `status` | VARCHAR(32) | 是 | 版本状态 |
| `published_at` | TIMESTAMPTZ | 否 | 发布时间 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 是 | 更新时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

### 9.3 input_schema

使用 JSON Schema 描述输入参数。

示例：

```json
{
  "type": "object",
  "required": ["query"],
  "properties": {
    "query": {
      "type": "string",
      "maxLength": 2000
    },
    "limit": {
      "type": "integer",
      "minimum": 1,
      "maximum": 20
    }
  },
  "additionalProperties": false
}
```

运行时必须校验实际输入。

不能因为 LLM 输出了合法 JSON，就认为该参数具有执行权限。

### 9.4 output_schema

用于校验 Tool 的输出结构。

输出校验不能代替安全检查。

### 9.5 execution_config

只允许描述受控执行配置。

例如：

```json
{
  "executorType": "HTTP",
  "timeoutSeconds": 10,
  "retryPolicy": {
    "maxAttempts": 2
  },
  "endpointRef": "service-customer-api"
}
```

不得在该字段保存：

- API Key。
- Secret。
- 数据库密码。
- 长期 Token。
- 不受限制的外部 URL。
- 任意 Shell 命令。

### 9.6 security_policy

示例：

```json
{
  "networkPolicy": {
    "mode": "ALLOWLIST",
    "policyRef": "network-policy-001"
  },
  "resourceScope": {
    "mode": "EXPLICIT"
  },
  "dataClassification": "INTERNAL",
  "approvalRequired": false
}
```

安全策略必须由 Python Runtime 强制执行，并且不能被 Agent 自身的普通配置覆盖。

### 9.7 风险等级

| 等级 | 说明 |
|---|---|
| `LOW` | 只读、低风险操作 |
| `MEDIUM` | 有受控业务影响 |
| `HIGH` | 可能产生重要业务副作用 |
| `CRITICAL` | 高影响或不可逆操作 |

风险等级由平台策略管理，不能仅由 LLM 或 Agent 自行声明。

---

## 10. Agent Tool 绑定表：ai_agent_tool

### 10.1 表职责

保存某个 Agent Version 对 Tool Version 的绑定关系。

绑定关系必须指向明确的 Agent Version 和 Tool Version。

不能仅保存 Tool ID 并在运行时自动选择最新版本。

### 10.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 |
| `agent_id` | BIGINT | 是 | Agent 定义 ID |
| `agent_version_id` | BIGINT | 是 | Agent 版本 ID |
| `tool_id` | BIGINT | 是 | Tool 定义 ID |
| `tool_version_id` | BIGINT | 是 | Tool 版本 ID |
| `binding_code` | VARCHAR(100) | 是 | Agent 内部绑定名称 |
| `binding_config` | JSONB | 否 | 绑定级配置 |
| `enabled` | BOOLEAN | 是 | 是否启用 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 是 | 更新时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

### 10.3 绑定约束

1. Agent Version 必须属于 Agent。
2. Tool Version 必须属于 Tool。
3. Agent 与 Tool 必须处于同一租户或合法平台共享范围。
4. 一个 Agent Version 内 `binding_code` 不得重复。
5. 一个 Agent Version 可以绑定多个 Tool Version。
6. 已发布 Agent Version 的绑定不可修改。
7. 修改绑定必须生成新的 Agent Version。

### 10.4 平台 Tool 与租户 Tool

平台 Tool 可能属于平台级租户或系统保留租户。

不能简单通过两个 `tenant_id` 相等来判断合法绑定。

推荐平台 Tool 使用明确的 `ownership_type=PLATFORM`，并由 Java 绑定校验服务判断：

- 平台 Tool 是否允许当前租户使用。
- 当前租户是否具备产品套餐或授权。
- 当前 Agent 是否允许绑定。
- Tool 是否处于可用状态。

数据库外键仍应保持同一数据库内部引用完整性。

如果平台共享 Tool 的数据归属无法通过现有租户模型表达，必须在实施前确定平台级所有者标识及跨租户引用策略，不得通过放宽所有外键来规避。

---

## 11. Workflow 定义表：ai_workflow_config

### 11.1 表职责

保存 Workflow 的逻辑定义。

包括：

- 编码。
- 名称。
- 描述。
- Workflow 类型。
- 当前发布版本。
- 状态。

### 11.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 |
| `code` | VARCHAR(100) | 是 | Workflow 编码 |
| `name` | VARCHAR(200) | 是 | 名称 |
| `description` | VARCHAR(1000) | 否 | 描述 |
| `workflow_type` | VARCHAR(50) | 是 | Workflow 类型 |
| `published_version_id` | BIGINT | 否 | 当前发布版本 |
| `status` | VARCHAR(32) | 是 | 状态 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 是 | 更新时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

### 11.3 Workflow 类型

- `SEQUENTIAL`
- `CONDITIONAL`
- `PARALLEL`
- `HYBRID`

类型用于业务分类和执行策略选择，不代表允许任意执行代码。

---

## 12. Workflow 版本表：ai_workflow_version

### 12.1 表职责

保存 Workflow 不可变配置快照。

### 12.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 |
| `workflow_id` | BIGINT | 是 | Workflow ID |
| `version` | INTEGER | 是 | 版本号 |
| `version_label` | VARCHAR(100) | 否 | 版本标签 |
| `definition_json` | JSONB | 是 | 全局 Workflow 配置 |
| `definition_hash` | CHAR(64) | 是 | 配置 Hash |
| `schema_version` | VARCHAR(50) | 是 | Schema 版本 |
| `dependency_hash` | CHAR(64) | 是 | 依赖 Hash |
| `status` | VARCHAR(32) | 是 | 状态 |
| `published_at` | TIMESTAMPTZ | 否 | 发布时间 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 是 | 更新时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

### 12.3 definition_json

保存 Workflow 级配置，例如：

```json
{
  "schemaVersion": "1.0",
  "executionMode": "DAG",
  "timeoutSeconds": 300,
  "maxParallelism": 4,
  "failureStrategy": "STOP",
  "retryPolicy": {
    "maxAttempts": 2
  }
}
```

节点和边的具体数据不重复放在该 JSON 中，分别由节点表和边表保存。

---

## 13. Workflow 节点表：ai_workflow_node

### 13.1 表职责

保存某个 Workflow Version 中的节点。

节点属于 Workflow Version，而不是 Workflow Definition。

### 13.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 |
| `workflow_id` | BIGINT | 是 | Workflow ID |
| `workflow_version_id` | BIGINT | 是 | Workflow Version ID |
| `node_code` | VARCHAR(100) | 是 | 节点编码 |
| `node_type` | VARCHAR(50) | 是 | 节点类型 |
| `name` | VARCHAR(200) | 是 | 节点名称 |
| `position_json` | JSONB | 否 | 画布位置 |
| `config_json` | JSONB | 是 | 节点配置 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 是 | 更新时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

### 13.3 节点类型

| 类型 | 说明 |
|---|---|
| `START` | 起始节点 |
| `END` | 结束节点 |
| `LLM` | 模型调用节点 |
| `AGENT` | Agent 调用节点 |
| `TOOL` | Tool 调用节点 |
| `RAG` | 检索节点 |
| `CONDITION` | 条件分支 |
| `TRANSFORM` | 数据转换 |
| `PARALLEL` | 并行节点 |
| `APPROVAL` | 审批节点 |
| `SUB_WORKFLOW` | 子 Workflow |

节点配置必须使用受控 Schema。

不得将任意 Python 代码作为节点执行逻辑。

### 13.4 config_json 示例

```json
{
  "schemaVersion": "1.0",
  "toolRef": {
    "toolVersionId": "60001"
  },
  "inputMapping": {
    "query": "$.input.query"
  },
  "timeoutSeconds": 20
}
```

节点引用 Tool、Agent、Prompt 或 Model 时必须绑定明确版本。

### 13.5 唯一约束

同一个 Workflow Version 内：

`UNIQUE (tenant_id, workflow_version_id, node_code)`

---

## 14. Workflow 边表：ai_workflow_edge

### 14.1 表职责

保存 Workflow 节点之间的连接关系。

### 14.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 |
| `workflow_id` | BIGINT | 是 | Workflow ID |
| `workflow_version_id` | BIGINT | 是 | Workflow Version ID |
| `source_node_id` | BIGINT | 是 | 起点节点 |
| `target_node_id` | BIGINT | 是 | 终点节点 |
| `edge_code` | VARCHAR(100) | 是 | 边编码 |
| `condition_json` | JSONB | 否 | 条件表达式 |
| `priority` | INTEGER | 否 | 分支优先级 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 是 | 更新时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

### 14.3 边约束

- 起点和终点必须属于同一个 Workflow Version。
- 不允许节点连接到其他 Workflow Version。
- 不允许普通节点自环，除非 Workflow 引擎明确支持受控循环结构。
- 条件表达式必须使用受限表达式语法。
- 禁止任意代码执行。
- 边编码在同一个 Workflow Version 内唯一。

### 14.4 图结构校验

发布前至少检查：

1. 必须存在一个 START 节点。
2. 必须存在至少一个 END 节点。
3. START 不允许有入边。
4. END 不允许有出边。
5. 不允许孤立节点。
6. 不允许无效引用。
7. 所有节点必须可从 START 到达。
8. 必须存在可到达 END 的合法路径。
9. 条件分支必须满足分支配置要求。
10. 循环必须符合明确的迭代次数与预算限制。

如果首版采用严格 DAG，则发布时执行拓扑排序并拒绝环。

如未来支持循环，必须通过显式 Loop Node 或受限迭代结构实现，不能允许任意图环绕过运行预算。

---

## 15. PostgreSQL DDL

以下 SQL 为设计提案，假设 DB-001 的 `sys_tenant` 表已经存在。

迁移编号从 V026 起，仅为当前文档的编号建议，必须与实际迁移目录核对。

### 15.1 V026：Agent 定义表

```sql
CREATE TABLE ai_agent_config (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(100) NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),

    agent_type VARCHAR(50) NOT NULL,

    published_version_id BIGINT,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_agent_config_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_agent_config_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_agent_config_code
        UNIQUE (tenant_id, code),

    CONSTRAINT ck_ai_agent_config_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'DISABLED',
                'DELETING',
                'DELETED'
            )
        )
);
```

### 15.2 V027：Agent 版本表

```sql
CREATE TABLE ai_agent_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    agent_id BIGINT NOT NULL,

    version INTEGER NOT NULL,
    version_label VARCHAR(100),

    definition_json JSONB NOT NULL,
    definition_hash CHAR(64) NOT NULL,
    schema_version VARCHAR(50) NOT NULL,
    dependency_hash CHAR(64) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_agent_version_agent
        FOREIGN KEY (tenant_id, agent_id)
        REFERENCES ai_agent_config(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_agent_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_agent_version_number
        UNIQUE (tenant_id, agent_id, version),

    CONSTRAINT uk_ai_agent_version_owner
        UNIQUE (tenant_id, agent_id, id),

    CONSTRAINT ck_ai_agent_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_ai_agent_version_status
        CHECK (
            status IN (
                'DRAFT',
                'VALIDATING',
                'VALIDATED',
                'PUBLISHED',
                'REVOKED',
                'FAILED'
            )
        ),

    CONSTRAINT ck_ai_agent_version_json
        CHECK (jsonb_typeof(definition_json) = 'object'),

    CONSTRAINT ck_ai_agent_version_hash
        CHECK (
            definition_hash ~ '^[0-9a-f]{64}$'
            AND dependency_hash ~ '^[0-9a-f]{64}$'
        )
);
```

### 15.3 V028：Agent 发布版本外键

```sql
ALTER TABLE ai_agent_config
ADD CONSTRAINT fk_ai_agent_config_published_version
FOREIGN KEY (
    tenant_id,
    id,
    published_version_id
)
REFERENCES ai_agent_version (
    tenant_id,
    agent_id,
    id
)
ON DELETE RESTRICT;
```

### 15.4 V029：Tool 定义表

```sql
CREATE TABLE ai_tool_config (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(100) NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),

    tool_type VARCHAR(50) NOT NULL,
    ownership_type VARCHAR(32) NOT NULL,

    published_version_id BIGINT,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_tool_config_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_tool_config_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_tool_config_code
        UNIQUE (tenant_id, code),

    CONSTRAINT ck_ai_tool_config_ownership
        CHECK (
            ownership_type IN ('PLATFORM', 'TENANT')
        ),

    CONSTRAINT ck_ai_tool_config_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'DISABLED',
                'DELETING',
                'DELETED'
            )
        )
);
```

### 15.5 V030：Tool 版本表

```sql
CREATE TABLE ai_tool_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    tool_id BIGINT NOT NULL,

    version INTEGER NOT NULL,
    version_label VARCHAR(100),

    input_schema JSONB NOT NULL,
    output_schema JSONB NOT NULL,
    execution_config JSONB NOT NULL,
    security_policy JSONB NOT NULL,

    risk_level VARCHAR(32) NOT NULL,

    definition_hash CHAR(64) NOT NULL,
    schema_version VARCHAR(50) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_tool_version_tool
        FOREIGN KEY (tenant_id, tool_id)
        REFERENCES ai_tool_config(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_tool_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_tool_version_number
        UNIQUE (tenant_id, tool_id, version),

    CONSTRAINT uk_ai_tool_version_owner
        UNIQUE (tenant_id, tool_id, id),

    CONSTRAINT ck_ai_tool_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_ai_tool_version_risk
        CHECK (
            risk_level IN (
                'LOW',
                'MEDIUM',
                'HIGH',
                'CRITICAL'
            )
        ),

    CONSTRAINT ck_ai_tool_version_status
        CHECK (
            status IN (
                'DRAFT',
                'VALIDATING',
                'VALIDATED',
                'PUBLISHED',
                'REVOKED',
                'FAILED'
            )
        ),

    CONSTRAINT ck_ai_tool_version_schema
        CHECK (
            jsonb_typeof(input_schema) = 'object'
            AND jsonb_typeof(output_schema) = 'object'
            AND jsonb_typeof(execution_config) = 'object'
            AND jsonb_typeof(security_policy) = 'object'
        ),

    CONSTRAINT ck_ai_tool_version_hash
        CHECK (definition_hash ~ '^[0-9a-f]{64}$')
);
```

### 15.6 V031：Tool 发布版本外键

```sql
ALTER TABLE ai_tool_config
ADD CONSTRAINT fk_ai_tool_config_published_version
FOREIGN KEY (
    tenant_id,
    id,
    published_version_id
)
REFERENCES ai_tool_version (
    tenant_id,
    tool_id,
    id
)
ON DELETE RESTRICT;
```

### 15.7 V032：Agent Tool 绑定表

```sql
CREATE TABLE ai_agent_tool (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    agent_id BIGINT NOT NULL,
    agent_version_id BIGINT NOT NULL,

    tool_id BIGINT NOT NULL,
    tool_version_id BIGINT NOT NULL,

    binding_code VARCHAR(100) NOT NULL,
    binding_config JSONB,

    enabled BOOLEAN NOT NULL DEFAULT TRUE,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_agent_tool_agent_version
        FOREIGN KEY (
            tenant_id,
            agent_id,
            agent_version_id
        )
        REFERENCES ai_agent_version (
            tenant_id,
            agent_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT fk_agent_tool_tool_version
        FOREIGN KEY (
            tenant_id,
            tool_id,
            tool_version_id
        )
        REFERENCES ai_tool_version (
            tenant_id,
            tool_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT uk_agent_tool_binding_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_agent_tool_binding_code
        UNIQUE (
            tenant_id,
            agent_version_id,
            binding_code
        ),

    CONSTRAINT ck_agent_tool_binding_config
        CHECK (
            binding_config IS NULL
            OR jsonb_typeof(binding_config) = 'object'
        )
);

CREATE INDEX idx_agent_tool_binding_tool
    ON ai_agent_tool (
        tenant_id,
        tool_id,
        tool_version_id
    );
```

### 15.8 V033：Workflow 定义表

```sql
CREATE TABLE ai_workflow_config (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(100) NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),

    workflow_type VARCHAR(50) NOT NULL,

    published_version_id BIGINT,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_workflow_config_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_workflow_config_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_workflow_config_code
        UNIQUE (tenant_id, code),

    CONSTRAINT ck_ai_workflow_config_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'DISABLED',
                'DELETING',
                'DELETED'
            )
        )
);
```

### 15.9 V034：Workflow 版本表

```sql
CREATE TABLE ai_workflow_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    workflow_id BIGINT NOT NULL,

    version INTEGER NOT NULL,
    version_label VARCHAR(100),

    definition_json JSONB NOT NULL,
    definition_hash CHAR(64) NOT NULL,
    schema_version VARCHAR(50) NOT NULL,
    dependency_hash CHAR(64) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_workflow_version_workflow
        FOREIGN KEY (tenant_id, workflow_id)
        REFERENCES ai_workflow_config(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_workflow_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_workflow_version_number
        UNIQUE (tenant_id, workflow_id, version),

    CONSTRAINT uk_ai_workflow_version_owner
        UNIQUE (tenant_id, workflow_id, id),

    CONSTRAINT ck_ai_workflow_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_ai_workflow_version_status
        CHECK (
            status IN (
                'DRAFT',
                'VALIDATING',
                'VALIDATED',
                'PUBLISHED',
                'REVOKED',
                'FAILED'
            )
        ),

    CONSTRAINT ck_ai_workflow_version_json
        CHECK (jsonb_typeof(definition_json) = 'object'),

    CONSTRAINT ck_ai_workflow_version_hash
        CHECK (
            definition_hash ~ '^[0-9a-f]{64}$'
            AND dependency_hash ~ '^[0-9a-f]{64}$'
        )
);
```

### 15.10 V035：Workflow 发布版本外键

```sql
ALTER TABLE ai_workflow_config
ADD CONSTRAINT fk_ai_workflow_config_published_version
FOREIGN KEY (
    tenant_id,
    id,
    published_version_id
)
REFERENCES ai_workflow_version (
    tenant_id,
    workflow_id,
    id
)
ON DELETE RESTRICT;
```

### 15.11 V036：Workflow 节点表

```sql
CREATE TABLE ai_workflow_node (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    workflow_id BIGINT NOT NULL,
    workflow_version_id BIGINT NOT NULL,

    node_code VARCHAR(100) NOT NULL,
    node_type VARCHAR(50) NOT NULL,
    name VARCHAR(200) NOT NULL,

    position_json JSONB,
    config_json JSONB NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_workflow_node_version
        FOREIGN KEY (
            tenant_id,
            workflow_id,
            workflow_version_id
        )
        REFERENCES ai_workflow_version (
            tenant_id,
            workflow_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_workflow_node_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_workflow_node_code
        UNIQUE (
            tenant_id,
            workflow_version_id,
            node_code
        ),

    CONSTRAINT uk_ai_workflow_node_owner
        UNIQUE (
            tenant_id,
            workflow_version_id,
            id
        ),

    CONSTRAINT ck_ai_workflow_node_config
        CHECK (jsonb_typeof(config_json) = 'object'),

    CONSTRAINT ck_ai_workflow_node_position
        CHECK (
            position_json IS NULL
            OR jsonb_typeof(position_json) = 'object'
        )
);

CREATE INDEX idx_ai_workflow_node_version
    ON ai_workflow_node (
        tenant_id,
        workflow_version_id
    );
```

### 15.12 V037：Workflow 边表

```sql
CREATE TABLE ai_workflow_edge (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    workflow_id BIGINT NOT NULL,
    workflow_version_id BIGINT NOT NULL,

    source_node_id BIGINT NOT NULL,
    target_node_id BIGINT NOT NULL,

    edge_code VARCHAR(100) NOT NULL,
    condition_json JSONB,
    priority INTEGER,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_workflow_edge_source
        FOREIGN KEY (
            tenant_id,
            workflow_version_id,
            source_node_id
        )
        REFERENCES ai_workflow_node (
            tenant_id,
            workflow_version_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_workflow_edge_target
        FOREIGN KEY (
            tenant_id,
            workflow_version_id,
            target_node_id
        )
        REFERENCES ai_workflow_node (
            tenant_id,
            workflow_version_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_workflow_edge_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_workflow_edge_code
        UNIQUE (
            tenant_id,
            workflow_version_id,
            edge_code
        ),

    CONSTRAINT ck_ai_workflow_edge_not_self
        CHECK (source_node_id <> target_node_id),

    CONSTRAINT ck_ai_workflow_edge_condition
        CHECK (
            condition_json IS NULL
            OR jsonb_typeof(condition_json) = 'object'
        )
);

CREATE INDEX idx_ai_workflow_edge_source
    ON ai_workflow_edge (
        tenant_id,
        workflow_version_id,
        source_node_id
    );

CREATE INDEX idx_ai_workflow_edge_target
    ON ai_workflow_edge (
        tenant_id,
        workflow_version_id,
        target_node_id
    );
```

### 15.13 DDL 补充约束

上述 DDL 提供核心结构，但仍需在正式迁移前补充：

1. 各类状态变更的服务层校验。
2. 已发布版本禁止修改的数据库保护措施。
3. 平台共享 Tool 的所有权引用策略。
4. Workflow 节点类型与配置 Schema 的对应校验。
5. Workflow 图结构发布校验。
6. JSON Schema 校验器版本与兼容策略。
7. 对敏感字段的访问审计。

不能仅凭 CHECK 约束认定上述规则已经完整实现。

---

## 16. 发布与版本管理

### 16.1 发布流程

Agent、Tool、Workflow 使用统一发布原则：

```text
DRAFT
  |
  v
VALIDATING
  |
  v
VALIDATED
  |
  v
PUBLISHED
```

失败则进入 FAILED。

已发布版本需要撤销时，通过 REVOKED 状态或独立撤销事件表达，不修改历史配置内容。

### 16.2 发布校验

Agent 发布：

- Prompt Version 是否存在且已发布。
- Model Version 是否可用。
- Tool Binding 是否合法。
- Tool Version 是否可用。
- Knowledge Base 引用是否存在。
- Runtime Policy 是否满足预算约束。
- 依赖版本 Hash 是否匹配。

Tool 发布：

- Input Schema 是否合法。
- Output Schema 是否合法。
- 执行器类型是否受支持。
- Network Policy 是否存在。
- Resource Scope 是否受支持。
- Secret Reference 是否合法。
- 风险等级和审批策略是否符合平台要求。

Workflow 发布：

- START 和 END 是否存在。
- 节点与边引用是否完整。
- 所有节点配置是否合法。
- Tool、Agent、Prompt 引用是否绑定明确版本。
- 图结构是否符合执行引擎要求。
- 并行度和执行预算是否符合限制。
- 不存在未授权的高风险节点。

### 16.3 发布指针 CAS

发布指针更新必须采用乐观锁或等效原子更新机制。

不能使用简单的：

```sql
UPDATE ai_agent_config
SET published_version_id = :version_id
WHERE id = :agent_id;
```

推荐校验：

- 租户 ID。
- Agent ID。
- 当前 `row_version`。
- 目标 Version 属于该 Agent。
- 目标 Version 已验证。
- 目标 Version 未撤销。

发布指针和发布事件应在同一个 Java 数据库事务中提交。

---

## 17. 执行 Manifest 关联

### 17.1 Manifest 作用

Manifest 用于冻结一次运行所需的配置版本。

Agent Run 必须引用：

- Agent Version ID。
- Agent Definition Hash。
- Tool Version ID 集合。
- Workflow Version ID（如适用）。
- Prompt Version ID 集合。
- Model Version ID。
- Knowledge Base Generation 引用。
- Runtime Capability Version。
- 执行预算和 Deadline。

完整 Manifest 结构与生成流程由 ARCH-013 定义。

### 17.2 Manifest 不等于授权

必须严格区分：

| 内容 | 是否冻结到 Manifest |
|---|---|
| Agent Version | 是 |
| Tool Version | 是 |
| Workflow Version | 是 |
| Prompt Version | 是 |
| Model Version | 是 |
| Profile Version | 是 |
| Knowledge Base Generation | 是 |
| 当前用户权限 | 否 |
| 当前租户状态 | 否 |
| 当前 Tool 授权 | 否 |
| 当前资源授权 | 否 |
| 当前审批结果 | 否 |

即使 Manifest 中包含某个 Tool Version，也不意味着当前用户永久拥有调用该 Tool 的权限。

### 17.3 配置撤销

发布版本被撤销后：

- 不允许新的 Run 引用该版本。
- 已创建的 Run 保留原始 Manifest。
- 是否允许历史 Run 继续执行，必须根据撤销原因和风险策略动态判断。
- 高风险安全撤销可以立即阻止继续执行。
- 不允许因为配置回滚而篡改历史 Manifest。

### 17.4 依赖 Hash

建议使用规范化 JSON 计算 Hash。

Agent Version 的依赖 Hash 至少覆盖：

- Prompt Version ID 与 Hash。
- Model Version ID 与 Hash。
- Tool Version ID 与 Hash。
- Tool Binding 配置。
- Knowledge Base 相关版本引用。
- Runtime Policy。

Workflow Version 的依赖 Hash 至少覆盖：

- 节点集合。
- 边集合。
- 节点配置。
- 节点所引用的 Agent、Tool、Prompt、Model 版本。
- Workflow 执行策略。

Hash 必须使用稳定排序和确定性序列化，不能直接依赖 PostgreSQL JSONB 的文本显示顺序。

---

## 18. Tool 安全与审批约束

### 18.1 Tool 执行权限交集

一次 Tool 调用必须同时满足：

```text
当前用户权限
      ∩
Agent Version Binding
      ∩
Tool Version Security Policy
      ∩
当前资源与网络范围
      ∩
当前租户策略
      ∩
必要审批结果
```

任一条件不满足，执行必须被拒绝。

### 18.2 Delegation

Java 在创建或授权运行时生成受限 Delegation。

Delegation 必须绑定：

- Audience。
- User ID。
- Tenant ID。
- Run ID。
- Manifest Hash。
- 允许的 Action。
- 允许的 Resource。
- 签发时间。
- 过期时间。
- 唯一 JTI。

Python 不得把 Agent 或 Tool 配置本身当作授权凭证。

### 18.3 高风险 Tool 审批

对于 HIGH、CRITICAL 或策略要求审批的 Tool：

1. Python 暂停执行。
2. 向 Java 提交审批请求。
3. Java 使用权威审批服务创建审批记录。
4. 用户或授权审批人完成审批。
5. Java 生成一次性审批结果。
6. Python 在执行前向 Java 验证。
7. Java 使用 CAS 保证审批凭证只能消费一次。
8. Python 执行对应 Tool。

LangGraph Interrupt/Resume 只能负责运行时暂停和恢复，不构成审批本身。

### 18.4 外部副作用

对于可能产生外部副作用的 Tool：

- 必须定义幂等策略。
- 必须定义超时策略。
- 必须记录调用 Attempt。
- 必须区分失败和结果未知。
- 外部副作用结果未知时记录 `UNKNOWN`。
- 未确认外部副作用结果前不得盲目重试。

实际 Attempt 和副作用记录由 DB-009 负责。

---

## 19. API 与事件契约

### 19.1 Java → Python

| 命令 | 说明 |
|---|---|
| `AGENT_VALIDATE_REQUESTED` | 验证 Agent Version |
| `TOOL_VALIDATE_REQUESTED` | 验证 Tool Version |
| `WORKFLOW_VALIDATE_REQUESTED` | 验证 Workflow Version |
| `AGENT_RUN_REQUESTED` | 创建 Agent Run |
| `WORKFLOW_RUN_REQUESTED` | 创建 Workflow Run |
| `RUN_CANCEL_REQUESTED` | 取消执行 |
| `RUN_RESUME_REQUESTED` | 恢复执行 |

Run 创建和执行状态的详细契约由 DB-009 及 API 文档定义。

### 19.2 Python → Java

| 事件 | 说明 |
|---|---|
| `AGENT_VALIDATION_SUCCEEDED` | Agent 校验成功 |
| `AGENT_VALIDATION_FAILED` | Agent 校验失败 |
| `TOOL_VALIDATION_SUCCEEDED` | Tool 校验成功 |
| `TOOL_VALIDATION_FAILED` | Tool 校验失败 |
| `WORKFLOW_VALIDATION_SUCCEEDED` | Workflow 校验成功 |
| `WORKFLOW_VALIDATION_FAILED` | Workflow 校验失败 |
| `RUN_CREATED` | Run 创建成功 |
| `RUN_STATUS_CHANGED` | Run 状态变化 |
| `TOOL_APPROVAL_REQUIRED` | Tool 需要审批 |
| `RUN_COMPLETED` | Run 完成 |
| `RUN_FAILED` | Run 失败 |

### 19.3 Validation Receipt

Python 校验成功后返回 Validation Receipt。

至少绑定：

- Object Type。
- Object Version ID。
- Definition Hash。
- Dependency Hash。
- Schema Version。
- Engine Version。
- Capability Version。
- Issued At。
- Expires At。

Java 发布前必须核对 Receipt 与目标版本内容一致。

Receipt 不代表长期授权。

---

## 20. 版本不可变性与数据库保护

### 20.1 不可变原则

版本进入 `PUBLISHED` 后：

- 不允许修改定义内容。
- 不允许修改 Hash。
- 不允许修改 Schema Version。
- 不允许修改依赖关系。
- 不允许修改 Tool Binding。
- 不允许修改 Workflow Node。
- 不允许修改 Workflow Edge。

如需变更，必须创建新版本。

### 20.2 推荐数据库保护

正式实施时建议使用数据库触发器或受控存储过程保护已发布版本。

保护范围：

- `ai_agent_version`
- `ai_tool_version`
- `ai_workflow_version`
- 已发布 Agent Version 对应的 `ai_agent_tool`
- 已发布 Workflow Version 对应的 `ai_workflow_node`
- 已发布 Workflow Version 对应的 `ai_workflow_edge`

状态字段只允许经过受控状态转换更新。

触发器不能取代 Java 发布服务的业务校验。

### 20.3 历史版本保留

已发布版本不得因为当前指针切换而删除。

历史版本需要保留，以支持：

- 历史 Run 追溯。
- 审计。
- 故障分析。
- 配置回滚。
- 运行 Manifest 验证。

实际保留期限由平台数据生命周期策略确定。

---

## 21. 并发与异常处理

### 21.1 并发创建版本

同一个 Agent、Tool 或 Workflow 同时创建新版本时：

- 锁定对应 Definition 行。
- 获取当前最大版本号。
- 创建下一个版本。
- 使用唯一约束兜底。

### 21.2 发布指针冲突

如果两个管理员同时发布不同版本：

- 使用 `row_version` 或预期版本号 CAS。
- 失败的一方必须重新读取最新状态。
- 不允许静默覆盖。

### 21.3 Tool 被禁用

如果 Tool 在 Run 执行期间被禁用：

- 新 Run 不允许绑定该 Tool。
- 历史 Run 在调用 Tool 前必须重新检查当前状态和权限。
- 如果当前安全策略要求立即停止，正在运行的 Run 也必须停止对应 Tool 调用。
- 不得仅依据旧 Manifest 放行。

### 21.4 Workflow 节点引用版本失效

如果 Workflow 发布版本引用了已撤销 Tool Version：

- 新发布必须失败。
- 已创建 Run 根据撤销原因动态评估。
- 高风险安全撤销必须阻断后续执行。
- 不能静默切换到 Tool 的最新版本。

### 21.5 重复发布命令

发布命令应携带：

- `command_id`
- `version_id`
- `definition_hash`
- `dependency_hash`

重复命令必须幂等。

同一命令 ID 对应不同 Hash 时必须拒绝。

---

## 22. 索引与查询建议

建议建立以下查询索引：

| 表 | 索引 | 目的 |
|---|---|---|
| `ai_agent_config` | `(tenant_id, status, updated_at)` | Agent 列表 |
| `ai_agent_version` | `(tenant_id, agent_id, version DESC)` | Agent 版本查询 |
| `ai_tool_config` | `(tenant_id, status, tool_type)` | Tool 列表 |
| `ai_tool_version` | `(tenant_id, tool_id, version DESC)` | Tool 版本查询 |
| `ai_agent_tool` | `(tenant_id, agent_version_id)` | Agent Tool 查询 |
| `ai_workflow_config` | `(tenant_id, status, updated_at)` | Workflow 列表 |
| `ai_workflow_version` | `(tenant_id, workflow_id, version DESC)` | Workflow 版本查询 |
| `ai_workflow_node` | `(tenant_id, workflow_version_id)` | Workflow 节点查询 |
| `ai_workflow_edge` | `(tenant_id, workflow_version_id, source_node_id)` | 节点出边查询 |

对于 JSONB 字段，不应默认全部建立 GIN 索引。

只有在存在明确 JSONB 查询场景并通过 EXPLAIN 验证后，才增加相应索引。

---

## 23. Migration 迁移计划

| 迁移编号 | 内容 |
|---|---|
| V026 | Agent 定义表 |
| V027 | Agent 版本表 |
| V028 | Agent 发布版本外键 |
| V029 | Tool 定义表 |
| V030 | Tool 版本表 |
| V031 | Tool 发布版本外键 |
| V032 | Agent Tool 绑定表 |
| V033 | Workflow 定义表 |
| V034 | Workflow 版本表 |
| V035 | Workflow 发布版本外键 |
| V036 | Workflow 节点表 |
| V037 | Workflow 边表 |
| V038 | 补充查询索引、版本不可变性保护 |

以上迁移编号是建议值，不能视为项目真实迁移文件。

### 23.1 迁移前置条件

- DB-001 Tenant 表结构确认。
- DB-002 权限与授权边界确认。
- DB-003 Model Version 引用字段确认。
- DB-004 Prompt Version 引用字段确认。
- ARCH-013 Manifest 契约确认。
- DB-009 Run 与执行记录关联契约确认。
- DB-011 Outbox/Inbox 结构确认。

### 23.2 迁移验证

必须在目标 PostgreSQL 版本执行：

- 全量 DDL。
- 外键验证。
- 唯一约束验证。
- 并发版本创建测试。
- 发布指针 CAS 测试。
- 已发布版本修改保护测试。
- Workflow 图结构校验测试。
- 租户隔离测试。

本文件中的 SQL 尚未执行，不代表迁移成功。

---

## 24. 验收标准

### 24.1 Agent

| 编号 | 验收条件 |
|---|---|
| DB006-AC-001 | 同租户 Agent 编码唯一 |
| DB006-AC-002 | Agent Version 必须属于目标 Agent |
| DB006-AC-003 | Agent Version 发布后不可修改 |
| DB006-AC-004 | Agent 必须引用明确的 Prompt Version |
| DB006-AC-005 | Agent 必须引用明确的 Model Version |
| DB006-AC-006 | Agent 发布前必须校验所有依赖 |
| DB006-AC-007 | Manifest 不得使用 latest |
| DB006-AC-008 | 禁用 Agent 后不能创建新的 Run |

### 24.2 Tool

| 编号 | 验收条件 |
|---|---|
| DB006-AC-009 | 同租户 Tool 编码唯一 |
| DB006-AC-010 | Tool Version 不可变 |
| DB006-AC-011 | Input Schema 必须校验 |
| DB006-AC-012 | Output Schema 必须校验 |
| DB006-AC-013 | Secret 不得存储在执行配置中 |
| DB006-AC-014 | Tool 风险等级必须明确 |
| DB006-AC-015 | Tool 网络访问必须使用受控策略 |
| DB006-AC-016 | Tool 不能仅凭 Agent Binding 获得执行授权 |

### 24.3 Agent Tool Binding

| 编号 | 验收条件 |
|---|---|
| DB006-AC-017 | Binding 必须引用明确 Agent Version |
| DB006-AC-018 | Binding 必须引用明确 Tool Version |
| DB006-AC-019 | Binding Code 在 Agent Version 内唯一 |
| DB006-AC-020 | 已发布 Agent Version 的 Binding 不可修改 |
| DB006-AC-021 | 平台共享 Tool 必须执行显式租户授权校验 |

### 24.4 Workflow

| 编号 | 验收条件 |
|---|---|
| DB006-AC-022 | Workflow Version 不可变 |
| DB006-AC-023 | Node 必须属于明确 Workflow Version |
| DB006-AC-024 | Edge 两端节点必须属于同一 Workflow Version |
| DB006-AC-025 | 发布必须存在 START 和 END |
| DB006-AC-026 | 发布必须检查孤立节点 |
| DB006-AC-027 | 发布必须检查无效引用 |
| DB006-AC-028 | 发布必须执行图结构校验 |
| DB006-AC-029 | 条件表达式不能执行任意代码 |
| DB006-AC-030 | Workflow 节点必须绑定明确依赖版本 |

### 24.5 安全与运行

| 编号 | 验收条件 |
|---|---|
| DB006-AC-031 | Manifest 冻结配置版本而非授权状态 |
| DB006-AC-032 | Tool 执行前动态检查授权 |
| DB006-AC-033 | 高风险 Tool 使用 Java 权威审批 |
| DB006-AC-034 | 审批凭证只能消费一次 |
| DB006-AC-035 | 外部副作用未知时标记 UNKNOWN |
| DB006-AC-036 | 不得因配置回滚篡改历史 Manifest |
| DB006-AC-037 | 重复命令必须幂等 |
| DB006-AC-038 | 同一 command_id 不同 Hash 必须拒绝 |

### 24.6 数据库

| 编号 | 验收条件 |
|---|---|
| DB006-AC-039 | 所有业务表包含 tenant_id |
| DB006-AC-040 | 同库外键使用租户复合关联 |
| DB006-AC-041 | 不存在跨库外键 |
| DB006-AC-042 | 已发布配置受到不可变性保护 |
| DB006-AC-043 | DDL 在目标 PostgreSQL 版本验证 |
| DB006-AC-044 | 所有关键查询有合理索引 |
| DB006-AC-045 | 并发创建、发布和运行引用测试通过 |

---

## 25. 待明确事项

| 编号 | 待明确事项 | 影响范围 |
|---|---|---|
| DB006-OPEN-001 | 平台共享 Tool 的租户归属模型 | Tool / Binding |
| DB006-OPEN-002 | Tool Version 是否支持多个执行器 Adapter | Tool Runtime |
| DB006-OPEN-003 | Tool Secret Reference 的最终格式 | Secret Management |
| DB006-OPEN-004 | Workflow 是否允许受限循环 | Workflow Engine |
| DB006-OPEN-005 | Workflow 节点配置 Schema 的版本管理方式 | Workflow |
| DB006-OPEN-006 | Agent 是否支持多 Model Fallback | Model Routing |
| DB006-OPEN-007 | Agent 与 Workflow 是否允许递归调用 | Runtime Safety |
| DB006-OPEN-008 | 发布版本撤销后的在途 Run 策略 | Run Lifecycle |
| DB006-OPEN-009 | 平台内置 Tool 与租户自定义 Tool 的授权模型 | Multi-tenancy |
| DB006-OPEN-010 | 发布 Validation Receipt 的签名与过期策略 | ARCH-013 |

以上为待明确事项，不代表已有正式技术决策。

---

## 26. 与其他文档的依赖关系

| 文档 | 依赖内容 |
|---|---|
| DB-001 | Tenant、基础公共字段 |
| DB-002 | 用户授权、资源授权、Delegation |
| DB-003 | Model Version、Provider、Routing |
| DB-004 | Prompt Version、Prompt Hash |
| DB-005 | Knowledge Base、Generation 弱引用 |
| DB-009 | Agent Run、Workflow Run、Tool Attempt |
| DB-011 | Outbox、Inbox、消息幂等 |
| ARCH-005 | Agent Runtime |
| ARCH-006 | Workflow Runtime |
| ARCH-008 | Tool 安全执行 |
| ARCH-013 | Manifest 与配置版本冻结 |

---

## 27. 最终设计结论

DB-006 采用 9 张核心业务表：

1. `ai_agent_config`
2. `ai_agent_version`
3. `ai_tool_config`
4. `ai_tool_version`
5. `ai_agent_tool`
6. `ai_workflow_config`
7. `ai_workflow_version`
8. `ai_workflow_node`
9. `ai_workflow_edge`

核心设计：

- Definition 与 Version 分离。
- Agent、Tool、Workflow 发布版本不可变。
- Agent Tool Binding 绑定明确的双方版本。
- Workflow Node 和 Edge 归属于 Workflow Version。
- 发布前必须执行配置和依赖校验。
- 运行时通过 Manifest 冻结配置版本。
- 授权必须动态校验。
- 高风险 Tool 必须经过 Java 权威审批。
- Python 只负责实际执行，不成为配置管理中心。

**文档状态：V1.0-DRAFT。**

本文件包含目标数据模型、PostgreSQL DDL 提案、版本管理规则、发布流程和验收标准，但不代表 SQL 已执行、数据库已验证或功能已经实现。

---

## 28. 补遗：ai_agent_knowledge（Agent ↔ KB 绑定）

> **补建依据**：`数据字典` §2 已登记 `ai_agent_knowledge`（`agent_version_id`/`kb_id`，`UK tenant,agentversion,kb`），DB-006 初稿遗漏。`ARCH-013` §6.1 依赖图明确 Agent 依赖 KB。

### 28.1 表职责

记录 **Agent 版本**可访问的知识库集合。绑定粒度是**版本**而非 Agent，保证 `ADR-205` 决策 1「版本不可变」——修改 KB 绑定必须产生新 Agent 版本。

### 28.2 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 ID |
| `agent_version_id` | BIGINT | 是 | Agent 版本（非 config） |
| `kb_id` | BIGINT | 是 | 知识库 ID |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间 |
| `updated_at` | TIMESTAMPTZ | 是 | 更新时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

### 28.3 约束

```sql
CREATE TABLE ai_agent_knowledge (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL,
    agent_version_id  BIGINT       NOT NULL,
    kb_id             BIGINT       NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version       BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_agent_knowledge_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ai_agent_knowledge_binding UNIQUE (tenant_id, agent_version_id, kb_id),
    CONSTRAINT fk_ai_agent_knowledge_tenant FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant (id),
    CONSTRAINT fk_ai_agent_knowledge_agent_version FOREIGN KEY (tenant_id, agent_version_id)
        REFERENCES ai_agent_version (tenant_id, id),
    CONSTRAINT fk_ai_agent_knowledge_kb FOREIGN KEY (tenant_id, kb_id)
        REFERENCES ai_knowledge_base (tenant_id, id)
);

CREATE INDEX ix_ai_agent_knowledge_kb ON ai_agent_knowledge (tenant_id, kb_id);
```

### 28.4 关键约束

- **绑定在版本层**：不接受 `agent_id`（config 层）绑定，否则旧版本会随新绑定漂移。
- 跨租户不可见：`kb_id` 必须与 `agent_version` 同租户（复合外键已保证）。
- **运行期以 Manifest 为准**：`ARCH-013` 决策 4 冻结 KB 绑定，运行中新增绑定不生效。
