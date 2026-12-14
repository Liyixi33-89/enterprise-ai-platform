# ADR-203：PostgreSQL 双数据库、独立账号与 pgvector 数据隔离设计

| 属性 | 内容 |
|---|---|
| 决策编号 | ADR-203 |
| 决策标题 | PostgreSQL 双数据库、独立账号与 pgvector 数据隔离设计 |
| 所属项目 | 企业级 AI Agent / RAG 平台 |
| 架构基线 | V2.0-DUAL |
| 治理版本 | V3.0 |
| 决策状态 | `CONFIRMED` |
| 文档状态 | `DRAFT` |
| 关联决策 | ADR-201、ADR-202 |
| 关联模块 | Java Platform、Python AI Engine、RAG、Knowledge Base、Execution、Usage |

> 状态说明：`CONFIRMED` 表示双数据库、独立账号及 pgvector 的总体方向已在原架构决策中确认。本文进一步明确实施约束，但不代表数据库已经创建、权限隔离已经通过测试、备份恢复已经演练或生产验收已经完成。

---

## 1. 背景与问题

企业级 AI Agent / RAG 平台采用 Java Platform + Python AI Engine 双后端架构。

两套后端具有不同的数据职责：

- Java Platform 负责平台治理、租户管理、用户权限、配置管理、审批、任务管理、计量账本和审计。
- Python AI Engine 负责 AI 执行、模型调用、文档处理、Embedding、向量检索、RAG、Agent、Tool、Workflow 和执行状态。

如果双方共享数据库、共享业务表或直接查询对方的数据，将产生以下问题：

1. 数据权威归属不清晰。
2. Java 与 Python 的数据库模型互相依赖。
3. Python 可能绕过 Java 权限体系读取平台用户和租户数据。
4. Java 可能直接读取 Python 内部执行状态，导致执行状态被错误解释。
5. 双方数据库迁移容易互相影响。
6. 后续独立部署、扩容、版本升级和故障恢复受到限制。
7. RAG 向量数据与平台治理数据混杂，权限边界难以维护。

因此，需要建立明确的数据库隔离架构。

## 2. 决策摘要

采用：**一个 PostgreSQL 实例、两个独立 Database、两套独立数据库身份、两套独立数据权威。**

```text
PostgreSQL Instance
├── platform_db                # Java 权威
│   ├── 租户、用户、权限、配置
│   ├── 任务、计量账本、审计
│   └── platform_app_role      # Java 专属数据库身份
└── ai_engine_db               # Python 权威
    ├── Execution、Checkpoint
    ├── 文档、Embedding、向量、RAG
    └── ai_engine_app_role     # Python 专属数据库身份
```

禁止跨库 JOIN / 外键 / 共享业务表 / 跨库 SELECT。

Java 与 Python 通过内部 API、消息事件、Outbox/Inbox 协作，而不是直接访问对方数据库。

### 2.1 正式决策

| 决策项 | 选择 |
|---|---|
| 数据库产品 | PostgreSQL |
| 部署方式 | 初始采用同一 PostgreSQL 实例 |
| 数据库数量 | 两个独立 Database |
| Java 数据库 | `platform_db` |
| Python 数据库 | `ai_engine_db` |
| Java 数据库身份 | `platform_app_role` |
| Python 数据库身份 | `ai_engine_app_role` |
| 向量扩展 | pgvector |
| pgvector 所属数据库 | `ai_engine_db` |
| 跨库访问 | 禁止 |
| 跨库外键 | 禁止 |
| 跨库 JOIN | 禁止 |
| 共享业务表 | 禁止 |
| 跨服务直接 SQL | 禁止 |

### 2.2 本次不做的决策

本 ADR 不直接确定：

- PostgreSQL 具体大版本及小版本。
- 生产实例规格和云厂商。
- 所有业务表的最终 DDL。
- 每张向量表的最终字段和索引参数。
- 生产连接池的最终数值。
- 高可用集群的最终拓扑。
- 备份保留天数和灾备 RPO/RTO 的最终数值。

这些需要在后续数据库实施设计、部署设计及专项评审中确定。

## 3. 候选方案比较

| 方案 | 说明 | 优点 | 缺点 | 结论 |
|---|---|---|---|---|
| A | Java 与 Python 共用一个 Database | 初期配置简单 | 权限边界模糊、数据模型耦合 | 不选 |
| B | 同实例、两个独立 Database | 隔离清晰、运维成本适中 | 实例级故障仍会影响双方 | **选择** |
| C | 两个独立 PostgreSQL 实例 | 故障域和资源隔离更强 | 部署、备份、监控成本增加 | 后续可演进 |
| D | Java 用 PostgreSQL，Python 用其他数据库 | 可按业务选型 | 增加数据技术栈和运维复杂度 | 暂不选择 |

### 3.1 选择方案 B 的原因

1. 当前平台需要优先建立清晰的数据权威边界。
2. 同一 PostgreSQL 实例能够降低早期部署和运维复杂度。
3. 两个独立 Database 可以分别控制 Schema、权限、迁移和数据备份。
4. Python 可以在自己的数据库中安装和使用 pgvector。
5. 后续出现资源竞争、故障隔离或合规要求时，可以迁移至独立实例。

必须明确：

**两个 Database 并不等于两个独立故障域。**

同一个 PostgreSQL 实例出现磁盘故障、实例宕机、连接耗尽或实例级配置错误时，两个 Database 都可能受到影响。

因此，当前方案提供的是逻辑数据库隔离，而不是完整的物理基础设施隔离。

## 4. 数据权威归属

### 4.1 platform_db：Java Platform 权威数据库

`platform_db` 保存平台治理和业务管理数据。

| 数据域 | 主要数据 | 权威归属 |
|---|---|---|
| Tenant | 租户、租户状态、租户配置 | Java |
| Identity | 用户、登录身份、用户状态 | Java |
| RBAC | 角色、权限、角色关联 | Java |
| ACL 管理 | 知识库授权策略、资源授权配置 | Java |
| Provider | Provider 配置、凭据引用、连接配置 | Java |
| Model | 模型配置、模型版本 | Java |
| Prompt | Prompt 模板、Prompt 版本 | Java |
| Knowledge Base | 知识库元数据、知识库配置 | Java |
| Agent | Agent 定义、版本、发布记录 | Java |
| Tool | Tool 定义、权限配置、版本 | Java |
| Workflow | Workflow 定义、版本、发布记录 | Java |
| Conversation | 平台会话元数据及管理配置 | Java |
| Platform Task | 平台任务、任务状态投影 | Java |
| Approval | 审批申请、审批结论、消费状态 | Java |
| Usage Ledger | 唯一计量账本 | Java |
| Audit | 平台审计记录 | Java |
| Lifecycle | 资源删除申请、删除状态、清理 ACK | Java |

注意：Java 保存知识库元数据和 ACL 策略，不代表 Java 保存 Python 内部的向量索引和检索执行数据。

### 4.2 ai_engine_db：Python AI Engine 权威数据库

`ai_engine_db` 保存 AI 执行事实及 AI 数据。

| 数据域 | 主要数据 | 权威归属 |
|---|---|---|
| Execution | Python Execution | Python |
| Execution Step | 节点执行状态和结果 | Python |
| Checkpoint | 执行检查点 | Python |
| Execution Event | 执行事件 | Python |
| Execution Inbox | 执行命令消费去重 | Python |
| Execution Outbox | 执行事实事件待投递记录 | Python |
| Document | 文档处理记录 | Python |
| Document Chunk | 文档切片 | Python |
| Embedding | 向量化结果 | Python |
| Vector Index | 向量索引 | Python |
| Retrieval | 检索执行记录 | Python |
| RAG Context | RAG 上下文及关联数据 | Python |
| Agent Runtime | Agent 运行状态 | Python |
| Tool Runtime | Tool 调用事实 | Python |
| Workflow Runtime | Workflow 运行实例 | Python |
| Memory | AI 运行期记忆数据 | Python |
| Evaluation Runtime | 评测执行事实 | Python |
| Usage Event | Usage 原始执行事实 | Python |

### 4.3 两个数据库的边界

必须遵守：

- Java 是平台用户、租户和权限的权威来源。
- Python 不建立另一套独立用户管理体系来替代 Java。
- Python Execution 是执行事实，Java Platform Task 是平台任务对象。
- Java Usage Ledger 是唯一正式计量账本。
- Python Usage Event 是原始执行事实，不能替代 Java Usage Ledger。
- Java 保存知识库授权策略，Python 执行 RAG 时必须落实 ACL 过滤。
- Python 保存向量数据，不意味着 Python 可以自行决定用户是否有权访问知识库。

## 5. 数据库账号与权限隔离

### 5.1 账号设计

禁止 Java 与 Python 共用数据库账号。建议至少建立以下角色：

| 角色 | 所属数据库 | 用途 |
|---|---|---|
| `platform_owner_role` | platform_db | Java 数据库对象管理和迁移 |
| `platform_app_role` | platform_db | Java 应用运行 |
| `platform_readonly_role` | platform_db | 受控只读运维或分析 |
| `engine_owner_role` | ai_engine_db | Python 数据库对象管理和迁移 |
| `ai_engine_app_role` | ai_engine_db | Python API/Worker 运行 |
| `engine_readonly_role` | ai_engine_db | 受控只读运维或分析 |

上述为逻辑角色规划。生产环境应进一步区分迁移身份、应用身份和只读身份，禁止应用运行账号拥有对象创建、扩展安装或数据库所有权权限。

### 5.2 账号权限原则

- 应用账号不得是 PostgreSQL 超级用户。
- 应用账号不得拥有对方 Database 的 CONNECT 权限。
- 应用账号不得拥有对方 Database 的 Schema、Table、Sequence 权限。
- 迁移账号不得作为长期运行账号使用。
- 只读账号不能被应用程序用于绕过服务 API 获取对方数据。
- 密码和连接凭据不得硬编码到代码仓库。
- 数据库凭据应由秘密管理系统提供。
- 定期轮换账号凭据，并保留轮换审计记录。

### 5.3 PostgreSQL 权限设计示例

以下是权限设计示意，实际执行前应根据 PostgreSQL 版本、Schema 和迁移工具验证。

```sql
-- 创建两个 Database
CREATE DATABASE platform_db;
CREATE DATABASE ai_engine_db;

-- Java 数据库角色
CREATE ROLE platform_owner_role NOLOGIN;
CREATE ROLE platform_app_role LOGIN;

-- Python 数据库角色
CREATE ROLE engine_owner_role NOLOGIN;
CREATE ROLE ai_engine_app_role LOGIN;

-- Java 应用账号只允许连接 platform_db
GRANT CONNECT ON DATABASE platform_db TO platform_app_role;
REVOKE CONNECT ON DATABASE ai_engine_db FROM platform_app_role;

-- Python 应用账号只允许连接 ai_engine_db
GRANT CONNECT ON DATABASE ai_engine_db TO ai_engine_app_role;
REVOKE CONNECT ON DATABASE platform_db FROM ai_engine_app_role;
```

说明：

1. `CREATE DATABASE` 和角色创建需要由受控的数据库管理员执行。
2. `REVOKE CONNECT` 不能替代对现存连接的清理。
3. 还需要检查 `PUBLIC` 的默认权限、Schema 权限、对象权限和默认权限。
4. 不应将 `platform_owner_role` 或 `engine_owner_role` 授予应用运行账号。
5. 应使用实际数据库账号进行负向测试，而不是仅检查 SQL 授权脚本。

### 5.4 Schema 权限示例

Java：

```sql
CREATE SCHEMA platform AUTHORIZATION platform_owner_role;

GRANT USAGE ON SCHEMA platform TO platform_app_role;

GRANT SELECT, INSERT, UPDATE, DELETE
ON ALL TABLES IN SCHEMA platform
TO platform_app_role;

GRANT USAGE, SELECT
ON ALL SEQUENCES IN SCHEMA platform
TO platform_app_role;
```

Python：

```sql
CREATE SCHEMA engine AUTHORIZATION engine_owner_role;

GRANT USAGE ON SCHEMA engine TO ai_engine_app_role;

GRANT SELECT, INSERT, UPDATE, DELETE
ON ALL TABLES IN SCHEMA engine
TO ai_engine_app_role;

GRANT USAGE, SELECT
ON ALL SEQUENCES IN SCHEMA engine
TO ai_engine_app_role;
```

未来新增表和 Sequence 时，应使用 `ALTER DEFAULT PRIVILEGES` 为应用账号配置默认权限。

此外，需要按业务表进一步收敛权限。不能因为使用统一应用账号，就默认所有模块都具有所有表的完整 CRUD 权限。

## 6. pgvector 部署与管理

### 6.1 部署位置

正式决策：pgvector 安装和使用位置为 `ai_engine_db`；不在 `platform_db` 中安装和维护 Python AI Engine 的向量业务表。

```text
PostgreSQL Instance
├── platform_db
│   ├── platform schema
│   ├── tenant
│   ├── user
│   ├── role
│   ├── agent_definition
│   ├── workflow_definition
│   ├── platform_task
│   ├── usage_ledger
│   └── audit_log
└── ai_engine_db
    ├── engine schema
    ├── execution
    ├── execution_step
    ├── execution_checkpoint
    ├── execution_event
    ├── document
    ├── document_chunk
    ├── embedding
    ├── vector_index
    └── retrieval_record
```

### 6.2 pgvector 扩展

扩展必须在 `ai_engine_db` 中由数据库管理员或受控迁移身份安装。

```sql
-- 必须连接 ai_engine_db 后执行
CREATE EXTENSION IF NOT EXISTS vector;
```

应用运行账号不应拥有安装扩展的权限。

扩展版本应纳入数据库环境基线，部署前验证：

- PostgreSQL 版本兼容性。
- pgvector 版本兼容性。
- 数据库镜像或服务器扩展安装状态。
- 备份恢复后的扩展可用性。
- 测试环境和生产环境扩展版本一致性。

### 6.3 向量数据模型建议

建议将文档元数据、文档切片和向量数据分层管理。

| 表 | 建议职责 |
|---|---|
| `engine.document` | 文档元数据、处理状态、版本 |
| `engine.document_chunk` | 文档切片、位置、内容摘要 |
| `engine.embedding` | Embedding 模型版本、维度、向量结果 |
| `engine.retrieval_record` | 检索执行记录 |
| `engine.document_acl_snapshot` | 必要的授权过滤信息快照或同步投影 |

这里的 `document_acl_snapshot` 仅为候选实现设计，不能替代 Java 权威 ACL，也不能作为永久授权凭据。

### 6.4 Embedding 版本隔离

向量数据必须能够区分：

- `tenant_id`
- `knowledge_base_id`
- `document_id`
- `document_version`
- `chunk_id`
- `embedding_model_id`
- `embedding_model_version`
- `embedding_dimension`
- `embedding_status`
- `created_at`

同一个知识库可能在不同时间使用不同 Embedding 模型，因此不能假设所有向量都具有相同维度。

建议按模型版本和维度设计向量存储边界，避免不同维度的向量混入同一索引或同一查询路径。

### 6.5 向量索引选择

pgvector 支持多种向量索引方案，最终选择需要结合数据规模、召回率、延迟和过滤条件进行压测。

| 索引 | 特点 | 适用考虑 |
|---|---|---|
| 无索引精确搜索 | 精确计算距离 | 数据量小、基准测试 |
| HNSW | 近似近邻搜索，性能和召回率可调 | 低延迟检索场景 |
| IVFFlat | 基于聚类的近似搜索 | 数据规模较大、可接受训练和参数调优 |

当前不在 ADR-203 中直接冻结 HNSW 或 IVFFlat。正式索引方案应在数据库专项设计中通过测试确定，至少包含：

- 数据规模。
- 向量维度。
- 写入吞吐。
- 查询延迟。
- Recall@K。
- 索引构建时间。
- 索引占用空间。
- 更新和删除成本。
- 多租户过滤下的实际性能。

### 6.6 RAG ACL 强制要求

这是数据库设计中最重要的安全约束之一。

**RAG 必须在 ANN 向量检索前实施租户和权限过滤，并在结果输出前再次复查。**

错误方式：

```text
全局向量检索
    ↓
取得 Top K
    ↓
应用层过滤无权访问的数据
    ↓
返回剩余结果
```

这种方式可能导致：

- 未授权数据进入候选结果。
- Top K 被无权数据占据，造成召回不足。
- 检索日志和调试数据暴露无权内容。
- 通过时延或结果差异推测其他租户的数据存在情况。

正确原则：

```text
取得当前有效授权上下文
    ↓
确定 tenant_id / knowledge_base_id / ACL 范围
    ↓
构建受约束的向量检索条件
    ↓
执行 ANN 检索
    ↓
再次校验候选 Chunk 的权限
    ↓
组装 RAG Context
    ↓
传递给模型
```

必须满足：

1. 租户隔离条件不能由用户输入任意覆盖。
2. ACL 过滤必须进入检索查询条件。
3. 检索结果输出前再次检查权限。
4. 缓存命中不能绕过 ACL 校验。
5. 权限撤销后，不能仅依赖长期缓存的授权快照。
6. 未授权内容不能进入模型上下文。
7. 权限过滤失败时应拒绝返回，而不是默认放行。

### 6.7 ANN 与过滤条件的性能风险

即使 SQL 中包含租户和知识库过滤条件，也不代表 ANN 执行计划一定能够满足所有过滤场景下的召回率和性能目标。

因此必须针对以下情况进行验证：

- 单租户数据量极不均衡。
- 单个知识库占据大量向量。
- ACL 过滤条件复杂。
- 一个用户访问多个知识库。
- 向量数据大量更新或删除。
- 权限发生频繁变化。

可考虑的优化方式包括：

- 合理设计组合索引。
- 按租户或知识库进行分区评估。
- 使用预过滤条件。
- 控制 ANN 搜索参数。
- 通过受限候选集进行二次精确排序。
- 对高隔离要求的数据采用独立索引或物理分区。

最终方案需要基于真实数据进行压测，不能仅凭索引存在就认定 ACL 检索安全和性能达标。

## 7. Java 与 Python 的跨数据库通信

### 7.1 禁止直接跨库读取

以下操作全部禁止：

```text
Java -> ai_engine_db 直接 SELECT
Java -> Python Execution 表直接读取
Java -> Python Checkpoint 表直接读取

Python -> platform_db 直接 SELECT
Python -> Java User 表直接读取
Python -> Java Usage Ledger 直接读取
```

即使两个 Database 位于同一个 PostgreSQL 实例，也不能通过应用连接、数据库链接或运维脚本绕过边界。

### 7.2 正确通信方式

| 业务场景 | 正确方式 |
|---|---|
| Java 获取 Python Execution 状态 | Python 内部 API |
| Python 获取用户授权 | Java 授权 API |
| Python 获取 Provider Key | Java 秘密租约 API |
| Java 获取执行结果 | Python Outbox 事件 |
| Python 上报 Usage 原始事实 | Outbox → MQ → Java 消费者 |
| Java 任务状态更新 | Java 消费事件后更新自身 Task 投影 |
| 删除知识库 | Java 发起删除命令，Python 清理后发送 ACK |

### 7.3 跨服务关联 ID

两个数据库允许保存关联标识，但不建立跨库外键。

`platform_db.platform_task`：

```text
platform_task_id
run_id
tenant_id
status
created_at
updated_at
```

`ai_engine_db.execution`：

```text
execution_id
run_id
tenant_id
manifest_hash
status
created_at
updated_at
```

其中：

- `run_id` 是跨服务业务关联标识。
- `platform_task_id` 属于 Java 平台任务体系。
- `execution_id` 属于 Python 执行体系。
- 关联关系通过协议和事件建立。
- 不依赖数据库外键维持跨服务一致性。

## 8. 事务与一致性设计

### 8.1 禁止跨数据库事务

不采用：

- 跨 Database 的分布式事务。
- 两端直接共享事务。
- Java 事务直接提交 Python 数据。
- Python 事务直接修改 Java 数据。

两个数据库各自保证本地事务一致性。

### 8.2 Outbox / Inbox 模式

Java 侧：

```text
platform_db transaction
    ├── INSERT platform_task
    └── INSERT platform_outbox_event
              ↓
         Outbox Relay
              ↓
             MQ
```

Python 侧：

```text
MQ command
    ↓
Python Worker
    ↓
ai_engine_db transaction
    ├── INSERT inbox_event
    ├── UPDATE execution
    ├── INSERT execution_event
    └── INSERT engine_outbox_event
              ↓
         Outbox Relay
              ↓
             MQ
              ↓
       Java Event Consumer
              ↓
         platform_db
```

### 8.3 一致性约束

- 消息至少一次投递。
- 消费者必须幂等。
- Inbox 必须具有稳定事件唯一标识。
- Outbox 事件必须具有稳定事件 ID。
- 事件顺序应通过事件序号或版本控制。
- Java Usage Ledger 必须防止重复计量。
- 消息发送成功不代表业务执行成功。
- 消息消费成功不代表外部副作用一定成功。
- 未知外部副作用必须进入 `UNKNOWN` 状态。

### 8.4 删除生命周期

删除知识库、文档或其他跨服务资源时：

```text
Java 接收删除请求
    ↓
Java 标记 DELETING
    ↓
立即撤销相关访问授权
    ↓
Java 发送删除命令
    ↓
Python 删除文档 / Chunk / Embedding / Vector
    ↓
Python 验证清理结果
    ↓
Python 返回清理 ACK
    ↓
Java 校验 ACK
    ↓
Java 最终标记 DELETED
```

重要原则：

- `DELETING` 即撤权。
- 删除请求受理不等于删除完成。
- Python 未完成清理不得返回成功 ACK。
- Java 未收到有效 ACK 不得将资源标记为最终 `DELETED`。
- 清理失败必须保留重试、人工处理和审计记录。

## 9. 数据库迁移管理

### 9.1 两套独立迁移目录

建议目标工程结构：

```text
enterprise-ai-platform/
│
├── backend-java/
│   ├── src/
│   └── db/
│       └── migrations/
│           ├── V001__init_platform.sql
│           ├── V002__tenant.sql
│           ├── V003__identity.sql
│           └── V004__usage_ledger.sql
│
├── backend-python/
│   ├── src/
│   └── migrations/
│       ├── V001__init_engine.sql
│       ├── V002__execution.sql
│       ├── V003__document.sql
│       ├── V004__embedding.sql
│       └── V005__vector_index.sql
│
└── docs/
    └── 06-数据库设计/
```

### 9.2 迁移约束

- Java 只能管理 `platform_db` 的业务 Schema。
- Python 只能管理 `ai_engine_db` 的业务 Schema。
- 两边使用独立迁移版本记录。
- 不允许一个迁移脚本同时修改两个 Database。
- 迁移执行账号与应用运行账号分离。
- 数据库迁移必须进入代码评审和 CI 检查。
- 不允许生产环境手工修改表结构而不形成迁移记录。
- 迁移必须考虑旧版本应用的兼容性。

> 迁移工具选型说明（2026-12-14 入库补充）：上表示例中的 `V001__*.sql` 仅表达「两套独立、带版本号」的要求，不代表已确定 Java 使用裸 SQL 迁移。Python 侧在《数据字典》中已按 Alembic 规划，Java 侧迁移工具（Flyway 或等价方案）待 BLOCK-ADR203-007 关闭时确定。两端的迁移工具可以与示例文件名不同，但「目录独立、版本独立、账号分离」的约束不变。

### 9.3 Expand / Contract

推荐采用：

1. Expand：新增字段、表、索引，保持旧代码可用。
2. Deploy：发布兼容版本。
3. Backfill：执行历史数据迁移。
4. Verify：检查数据完整性。
5. Contract：删除旧字段和旧结构。

不得在一个版本中直接删除旧字段并要求所有服务同时升级。

### 9.4 DDL 验收

每个迁移必须提供：

- 迁移脚本。
- 回滚或恢复策略。
- 表结构差异。
- 索引影响分析。
- 数据量预估。
- 执行时间预估。
- 锁影响分析。
- 应用兼容性验证。
- 迁移后的数据一致性检查。

对大型向量索引，应单独评估索引构建和维护的资源影响。

## 10. 备份、恢复与灾备

### 10.1 数据库备份边界

虽然两个 Database 位于同一实例，但必须分别建立备份策略。

| 备份对象 | 责任方 | 备份内容 |
|---|---|---|
| platform_db | Java Platform 运维 | 平台配置、租户、权限、Task、Usage Ledger、审计 |
| ai_engine_db | Python AI Engine 运维 | Execution、Checkpoint、文档、Embedding、向量数据 |
| PostgreSQL 实例配置 | DBA/平台运维 | 参数配置、角色、权限、扩展信息 |
| 对象存储 | 对应数据责任方 | 原始文档、附件、文件等 |

### 10.2 备份策略

建议使用：

- PostgreSQL 物理备份。
- WAL 归档。
- PITR 时间点恢复。
- 定期逻辑备份。
- 备份加密。
- 异地或独立故障域存储。
- 定期恢复演练。

不能只备份向量表而忽略对应的文档元数据、模型版本和处理状态，也不能只备份数据库而忽略对象存储中的原始文档和文件。

### 10.3 恢复一致性

恢复 `ai_engine_db` 时，应考虑：

- Execution 与 Checkpoint 的一致性。
- Document 与 Chunk 的关联。
- Embedding 与模型版本的对应。
- 向量索引是否需要重建。
- Outbox 与 Inbox 的消息处理进度。
- MQ 中尚未消费的命令。
- 外部写操作的执行结果是否存在不确定性。

恢复 `platform_db` 时，应考虑：

- Platform Task 与 Outbox 的一致性。
- Approval 消费状态。
- Usage Ledger 唯一性。
- 删除生命周期状态。
- Python 已执行但 Java 尚未消费的事件。

### 10.4 RPO / RTO

目前不冻结具体数值。建议后续通过业务影响分析确定：

| 指标 | 含义 | 后续要求 |
|---|---|---|
| RPO | 可接受的数据丢失窗口 | 分别评估平台数据库和执行数据库 |
| RTO | 可接受的恢复时间 | 区分平台管理服务与 AI 执行服务 |
| Backup Retention | 备份保留时间 | 满足合规和成本要求 |
| PITR Window | 可恢复时间窗口 | 与 WAL 归档策略对应 |

必须分别评估两个 Database 的恢复目标，不得默认两者具有相同的业务优先级。

## 11. 连接池与资源隔离

同实例双 Database 不意味着双方可以无限共享数据库连接资源。

### 11.1 连接池规划

| 应用 | 连接池 |
|---|---|
| Java Platform API | Java HikariCP |
| Java Event Consumer | 独立或受控连接池 |
| Python AI API | Python DB Pool |
| Python AI Worker | Python Worker DB Pool |
| 数据迁移工具 | 独立迁移连接 |

### 11.2 资源隔离要求

- Java API 不应被 Python Worker 大量连接占满。
- Python Worker 应限制最大并发数据库连接数。
- 多 Worker 扩容必须考虑连接总数。
- 数据库连接数必须有明确预算。
- 长事务必须监控。
- 向量检索和批量 Embedding 不能无限占用数据库资源。
- 大批量文档处理应采用批次提交。
- 不允许在长时间模型调用期间持有数据库事务。

### 11.3 连接数预算

建议通过以下方式估算：

```text
C_total = C_JavaAPI + C_JavaConsumer + C_PythonAPI + C_PythonWorker + C_Migration + C_Admin
```

且必须满足：

```text
C_total ≤ PostgreSQL max_connections（需预留 DBA、监控、排障与连接池管理空间）
```

Worker 扩容时，不能只看 CPU 和队列积压，还要考虑数据库连接预算。

## 12. 安全与审计

### 12.1 数据库安全

- 禁止超级用户用于业务连接。
- 禁止共用数据库账号。
- 禁止跨库访问。
- 禁止业务应用使用 owner 账号。
- 密码和凭据不得写入 Git。
- 连接必须使用安全传输。
- 生产凭据需要轮换。
- 数据库权限变更必须记录审计。
- 生产环境禁止开放不必要的外部连接。

### 12.2 数据访问审计

重点审计：

- 角色创建和权限修改。
- Schema 和表结构变更。
- 高权限账号操作。
- 数据导出。
- 敏感数据读取。
- 删除和批量清理。
- 备份恢复操作。
- pgvector 扩展和索引变更。

### 12.3 RAG 数据安全

- 不允许向量查询绕过租户过滤。
- 不允许跨租户检索。
- 不允许缓存命中绕过授权。
- 不允许未授权 Chunk 进入模型上下文。
- 不允许通过调试接口返回其他租户的文档内容。
- 删除资源后必须处理向量索引和缓存残留。
- ACL 变化必须有及时传播和执行期复查机制。

## 13. 故障场景与处理

| 故障场景 | 影响 | 处理原则 |
|---|---|---|
| PostgreSQL 整体宕机 | Java 和 Python 均可能不可用 | 进入实例恢复流程 |
| platform_db 不可用 | 平台管理、授权、账本不可用 | Java 对受保护动作 fail-closed |
| ai_engine_db 不可用 | AI 执行和 RAG 不可用 | Worker 停止 claim 新任务 |
| Java 数据库账号泄露 | 平台数据风险 | 撤销凭据、审计、轮换 |
| Python 数据库账号泄露 | 执行和向量数据风险 | 撤销凭据、审计、轮换 |
| pgvector 扩展不可用 | 向量检索功能受影响 | RAG 检索降级或拒绝执行 |
| 向量索引损坏 | 检索异常或性能下降 | 检查索引并按恢复方案重建 |
| 数据库连接耗尽 | 双后端可能互相影响 | 限制连接池、隔离 Worker 并发 |
| WAL 归档失败 | PITR 能力受损 | 告警并阻止将备份状态标记为健康 |
| ACL 投影延迟 | 检索可能使用过期权限 | 执行期复查，必要时拒绝检索 |
| 数据删除失败 | 数据残留 | 保持 DELETING，重试并审计 |

特别强调：

**同一 PostgreSQL 实例发生故障时，不能假设两个 Database 可以独立恢复。**

如果未来业务要求平台管理与 AI 执行具有独立故障域，应重新评估独立 PostgreSQL 实例方案。

## 14. 影响分析

| 关联文档/决策 | 影响内容 | 同步要求 |
|---|---|---|
| ADR-201 | Java/Python 权威职责 | 保持数据库权威归属 |
| ADR-202 | 三进程部署架构 | Java API、Python API、Worker 使用对应数据库身份 |
| ADR-204 | Java 公网入口与 Python 内部 API | 数据库不能成为跨服务通信接口 |
| ADR-205 | Manifest/Hash | 冻结配置数据由 Java 管理，执行事实由 Python 管理 |
| ADR-206 | Delegation | 授权不能由数据库共享账号代替 |
| ADR-207 | Approval | 审批权威数据归 Java |
| ADR-208 | Task/Outbox/Execution | 两库分别维护自身事务和消息记录 |
| ADR-209 | Provider Key | Key 管理权归 Java，Python 通过受控接口获得租约 |
| ADR-210 | RAG ACL | 向量检索必须执行租户和 ACL 前置过滤 |
| ADR-212 | Run API/SSE | Java 代理 Python 持久事件，不直接查询执行表 |
| 数据库设计文档 | DB Schema、DDL、索引 | 分别维护 Java/Python 数据库设计 |
| 部署运维文档 | PostgreSQL 部署 | 两库备份、连接池、扩展和监控 |

## 15. 验收标准

本 ADR 的验收不能仅依赖文档或 SQL 脚本存在，必须进行真实数据库环境验证。

### 15.1 数据库隔离测试

- [ ] `platform_db` 创建成功。
- [ ] `ai_engine_db` 创建成功。
- [ ] Java 运行账号可以连接 `platform_db`。
- [ ] Java 运行账号无法连接 `ai_engine_db`。
- [ ] Python 运行账号可以连接 `ai_engine_db`。
- [ ] Python 运行账号无法连接 `platform_db`。
- [ ] Java 运行账号无法读取 Python Schema。
- [ ] Python 运行账号无法读取 Java Schema。
- [ ] 两套迁移账号相互独立。
- [ ] 应用运行账号不是超级用户。
- [ ] `PUBLIC` 默认权限经过检查。
- [ ] 默认权限和新增表权限经过验证。

### 15.2 pgvector 测试

- [ ] pgvector 在 `ai_engine_db` 安装成功。
- [ ] `platform_db` 不承担 Python 向量业务表。
- [ ] 向量维度约束正确。
- [ ] Embedding 模型版本可以区分。
- [ ] 向量索引创建成功。
- [ ] 向量写入、查询和删除测试通过。
- [ ] 索引重建流程可执行。
- [ ] 数据库恢复后扩展可正常使用。

### 15.3 RAG ACL 测试

- [ ] 同一租户内不同知识库隔离。
- [ ] 不同租户向量数据隔离。
- [ ] 无权用户无法检索授权外的 Chunk。
- [ ] ACL 变化后检索权限及时生效。
- [ ] 缓存不能绕过 ACL。
- [ ] ANN 检索前置过滤生效。
- [ ] 结果输出前权限复查生效。
- [ ] 未授权内容不会进入模型上下文。
- [ ] ACL 服务不可用时执行符合 fail-closed 规则。

### 15.4 事务与消息测试

- [ ] 两库不使用跨库事务。
- [ ] Outbox/Inbox 重复消费测试通过。
- [ ] 事件乱序测试通过。
- [ ] 任务状态投影一致性测试通过。
- [ ] Usage Ledger 重复计量测试通过。
- [ ] 删除 ACK 流程测试通过。
- [ ] 删除失败不会错误标记 `DELETED`。

### 15.5 备份恢复测试

- [ ] `platform_db` 备份恢复成功。
- [ ] `ai_engine_db` 备份恢复成功。
- [ ] PITR 测试通过。
- [ ] pgvector 扩展恢复成功。
- [ ] 向量索引恢复或重建成功。
- [ ] 对象存储数据一致性检查通过。
- [ ] Outbox/Inbox 恢复后的消息对账通过。
- [ ] 实际 RPO/RTO 记录完成。

## 16. 待解决阻塞项

以下为 ADR-203 的建议阻塞项，暂时使用临时编号，不能自动视为正式治理台账中的 BLOCK 记录。

| 编号 | 阻塞事项 | 风险 | 关闭条件 |
|---|---|---|---|
| BLOCK-ADR203-001 | PostgreSQL 具体版本尚未冻结 | 环境不一致、扩展兼容风险 | 版本评审和环境验证 |
| BLOCK-ADR203-002 | 两套数据库账号和权限尚未通过实际负向测试 | 可能存在跨库访问漏洞 | 四方向权限测试及审计证据 |
| BLOCK-ADR203-003 | pgvector 版本及索引策略尚未冻结 | 检索性能与部署兼容风险 | 版本评审、召回和性能测试 |
| BLOCK-ADR203-004 | RAG ANN 前置 ACL 过滤的实现尚未验证 | 多租户数据泄露 | 安全测试和检索执行计划验证 |
| BLOCK-ADR203-005 | 两库备份恢复和 PITR 尚未演练 | 故障恢复不可证明 | 恢复演练报告 |
| BLOCK-ADR203-006 | 数据库连接预算尚未完成 | Worker 扩容导致连接耗尽 | 容量估算和压力测试 |
| BLOCK-ADR203-007 | 两套迁移工具和 DDL 门禁尚未验证 | 数据结构漂移 | CI 检查和迁移测试 |
| BLOCK-ADR203-008 | 数据删除后的向量、缓存和对象存储清理尚未形成完整验收证据 | 数据残留 | 删除闭环测试和清理审计 |

### 16.1 当前阻塞处理原则

- `CONFIRMED` 不代表数据库已经创建。
- 权限 SQL 已编写不代表权限隔离已验证。
- pgvector 安装脚本存在不代表生产环境扩展可用。
- 向量检索 SQL 有租户条件不代表 ANN ACL 安全已经验证。
- 有备份文件不代表可以成功恢复。
- 文档中存在删除流程不代表数据已经真正删除。

所有 BLOCK 必须保留责任人、证据、评审结论和关闭日期。

## 17. 决策状态

| 项目 | 状态 | 说明 |
|---|---|---|
| PostgreSQL 双数据库方向 | `CONFIRMED` | 延续 V2.0-DUAL 架构决策 |
| 独立账号方向 | `CONFIRMED` | 明确 Java/Python 数据库身份隔离 |
| pgvector 部署位置 | `CONFIRMED` | `ai_engine_db` |
| 数据权威边界 | `CONFIRMED` | Java/Python 各自负责自身权威数据 |
| 本 ADR 文档 | `DRAFT` | 待专项评审 |
| 数据库工程实现 | `NOT_VERIFIED` | 尚无实际工程验收证据 |
| 权限隔离测试 | `NOT_VERIFIED` | 尚无真实负向测试证据 |
| pgvector 检索测试 | `NOT_VERIFIED` | 尚无实际性能和召回测试 |
| 备份恢复测试 | `NOT_VERIFIED` | 尚无恢复演练报告 |
| 生产验收 | `NOT_ACCEPTED` | 未取得生产验收签字 |
| 决策关闭 | `OPEN` | 待专项评审及实施验收 |

## 18. 决策历史

| 时间 | 变更 |
|---|---|
| V2.0-DUAL 阶段 | 确认 PostgreSQL 两个 Database、独立账号和 pgvector 方案 |
| V3.0 阶段 | 将数据库隔离、权威归属、权限、事务、备份、RAG ACL 等约束细化为 ADR-203 |
| 2026-12-11 | 形成 ADR-203 详细决策记录，保持 `CONFIRMED / DRAFT` |
| 2026-12-14 | 文档入库时补齐缺失分节标记与标题分隔（仅格式，内容未改） |

## 19. 最终决策结论

本项目采用 PostgreSQL 双数据库架构：

- `platform_db` 由 Java Platform 独立管理，保存平台治理和计量权威数据。
- `ai_engine_db` 由 Python AI Engine 独立管理，保存 AI 执行事实、文档、Embedding 和向量数据。
- 两个 Database 使用独立数据库账号。
- pgvector 只在 `ai_engine_db` 中部署和使用。
- 双方禁止跨库 JOIN、跨库外键、共享业务表和跨库直接 SQL。
- 跨服务数据协作统一通过内部 API、消息事件及 Outbox/Inbox 完成。
- RAG 必须在 ANN 检索前执行 ACL 过滤，并在结果输出前再次检查权限。
- 两个 Database 分别管理迁移、备份和恢复，但同实例部署仍存在共同故障域。

**核心原则：数据库隔离是系统权威边界的一部分，而不只是两个连接字符串。**