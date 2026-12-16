# DB-010《RAG、Chunk、Embedding 与 Generation 数据库设计》

**版本：** V1.0-DRAFT  
**所属项目：** Enterprise AI Agent / RAG Platform  
**数据库归属：** Python AI Engine  
**目标数据库：** `ai_engine_db`  
**数据库类型：** PostgreSQL（配合 pgvector 扩展）  
**文档阶段：** 数据库设计  
**状态：** 设计草案，尚未执行 DDL，尚未通过实际数据库验证

---

# 1. 文档目标

## 1.1 建设目标

本文档定义企业级 AI Agent / RAG 平台中，Python AI Engine 的 RAG 数据持久化结构，覆盖：

1. 知识库索引 Generation 管理。
2. Document Version 索引快照管理。
3. 文档解析与 Chunk 切分结果管理。
4. Chunk 与 Embedding 的关联。
5. Embedding 模型及向量空间隔离。
6. 向量索引与检索配置。
7. Generation 构建、验证、发布准备与废弃。
8. 增量索引、全量重建与失败恢复。
9. 检索过程中的 Generation 固定与 ACL 过滤。
10. 文档删除、Generation 清理和数据生命周期管理。

本设计重点解决以下问题：

- 文档更新后，旧 Chunk 和新 Chunk 如何隔离？
- Embedding 模型升级后，如何避免不同向量空间混用？
- 新 Generation 构建失败，如何保证旧 Generation 继续可用？
- 多个 Agent 同时检索时，如何固定使用同一个 Generation？
- 文档删除或 ACL 变更后，如何避免继续返回已失效内容？
- 索引重建期间，如何避免部分数据对外可见？

## 1.2 核心设计原则

| 原则 | 设计要求 |
|---|---|
| 数据归属清晰 | RAG 索引数据由 Python AI Engine 管理 |
| 业务元数据归属 | Java Platform 管理知识库、文档及其版本 |
| Generation 不可变 | 已构建完成的 Generation 不允许原地修改 |
| 原子切换 | 新 Generation 验证通过后才能被 Java 激活 |
| 向量空间隔离 | 不同 Embedding 模型和维度不得混用 |
| 租户隔离 | 所有 RAG 数据必须具备租户隔离 |
| ACL 动态校验 | 检索结果必须经过当前授权校验 |
| 可恢复 | 索引构建失败能够重试或重新构建 |
| 可追踪 | 每个 Chunk 都能追溯到原始 Document Version |
| 可清理 | 删除流程支持幂等清理和完成确认 |

---

# 2. 数据库归属与系统边界

## 2.1 双数据库架构

平台采用两个独立 PostgreSQL 数据库。

| 数据库 | 所属服务 | 主要职责 |
|---|---|---|
| `platform_db` | Java Platform | 知识库、文档、文档版本、ACL、生命周期、活动 Generation 指针 |
| `ai_engine_db` | Python AI Engine | Generation、解析结果、Chunk、Embedding、向量索引、索引构建记录 |

两个数据库之间：

- 不允许跨数据库 JOIN。
- 不允许跨数据库外键。
- 不允许 Python 直接访问 `platform_db`。
- 不允许 Java 直接访问 `ai_engine_db`。
- 使用内部 API 和 MQ 交换业务标识及状态。
- Java 是知识库业务配置和授权的权威来源。
- Python 是索引构建和检索执行事实的权威来源。

## 2.2 Java Platform 数据归属

Java Platform 负责以下业务数据：

| 业务对象 | Java 管理内容 |
|---|---|
| Knowledge Base | 知识库名称、描述、状态、租户归属 |
| Document | 文档业务元数据、文件引用、所属知识库 |
| Document Version | 文档版本号、内容摘要、文件引用 |
| Document ACL | 文档访问控制策略 |
| Knowledge Base ACL | 知识库访问控制策略 |
| Active Generation | 当前生效 Generation ID |
| Index Policy | 索引策略及业务配置 |
| Deletion Lifecycle | 文档和知识库删除状态 |

Java 中的 `active_generation_id` 是 Python Generation 的弱引用，不建立跨数据库外键。

## 2.3 Python AI Engine 数据归属

Python 负责：

| 数据对象 | Python 管理内容 |
|---|---|
| RAG Generation | 索引代次及构建状态 |
| Generation Document | Generation 所包含的文档版本快照 |
| Parsing Result | 文档解析结果 |
| Chunk | 文档切分后的文本片段 |
| Embedding | Chunk 对应的向量数据 |
| Index Profile | Embedding 与向量索引配置 |
| Index Build | 索引构建执行记录 |
| Retrieval Runtime | 检索时使用的 Generation 和检索配置 |

Python 不负责知识库名称、文档业务状态、文档 ACL 的最终授权决策。

---

# 3. 核心领域概念

## 3.1 Knowledge Base

知识库是 Java Platform 管理的业务对象。

Python 仅保存 `platform_kb_id` 弱引用，用于标识索引所属知识库。

## 3.2 Document Version

文档版本由 Java Platform 管理。

例如：

| Document ID | Document Version ID | 内容 |
|---|---|---|
| 1001 | 100101 | 产品手册 V1 |
| 1001 | 100102 | 产品手册 V2 |
| 1001 | 100103 | 产品手册 V3 |

Python 必须根据明确的 Document Version ID 构建索引，不能仅根据 Document ID 读取不确定的最新版本。

## 3.3 Chunk

Chunk 是文档解析和切分后的文本片段。

一个 Document Version 可以产生多个 Chunk。

每个 Chunk 至少需要保留：

- 原始 Document ID。
- Document Version ID。
- Chunk 序号。
- Chunk 文本或内容引用。
- 文本内容 Hash。
- 字符或 Token 范围。
- 解析器版本。
- Chunker 配置版本。
- 元数据。

Chunk 是索引构建的基础数据单元。

## 3.4 Embedding

Embedding 是 Chunk 文本经过指定模型转换后产生的向量。

必须明确：

- Embedding Model ID。
- Embedding Model Version。
- Embedding Dimension。
- 向量内容。
- 向量归一化方式。
- Embedding 输入内容 Hash。
- Embedding 生成时间。

不同模型、不同维度、不同向量空间的结果不能直接混合检索。

## 3.5 Generation

Generation 是一次完整的知识库索引构建结果。

例如：

| Generation | 说明 |
|---|---|
| generation-001 | 首次全量索引 |
| generation-002 | 更新部分文档 |
| generation-003 | Embedding 模型升级后的全量重建 |

Generation 是检索时的版本隔离边界。

同一个知识库可以存在多个 Generation：

- BUILDING：正在构建。
- VALIDATING：正在验证。
- READY：构建完成，等待 Java 激活。
- ACTIVE：当前生效。
- RETIRED：已经不再生效。
- FAILED：构建失败。
- DELETING：正在清理。
- DELETED：清理完成。

Python 的 `READY` 仅表示索引已构建并通过自身验证，不意味着它已经对业务用户生效。

Java Platform 才是活动 Generation 指针的业务权威来源。

---

# 4. 数据关系模型

## 4.1 核心关系

```mermaid
erDiagram
    RAG_INDEX_PROFILE ||--o{ RAG_GENERATION : defines
    RAG_GENERATION ||--o{ RAG_GENERATION_DOCUMENT : contains
    RAG_GENERATION_DOCUMENT ||--o{ RAG_CHUNK : produces
    RAG_CHUNK ||--o{ RAG_EMBEDDING : has
    RAG_INDEX_PROFILE ||--o{ RAG_EMBEDDING : generates
    RAG_GENERATION ||--o{ RAG_INDEX_BUILD : builds
    RAG_GENERATION ||--o{ RAG_GENERATION_DOCUMENT : snapshots

    RAG_INDEX_PROFILE {
        bigint id PK
        bigint tenant_id
        varchar profile_code
        varchar embedding_model_code
        int embedding_dimension
        varchar distance_metric
    }

    RAG_GENERATION {
        bigint id PK
        bigint tenant_id
        bigint platform_kb_id
        bigint index_profile_id FK
        varchar generation_code
        varchar status
        varchar manifest_hash
    }

    RAG_GENERATION_DOCUMENT {
        bigint id PK
        bigint tenant_id
        bigint generation_id FK
        bigint platform_document_id
        bigint platform_document_version_id
        varchar content_hash
    }

    RAG_CHUNK {
        bigint id PK
        bigint tenant_id
        bigint generation_document_id FK
        int chunk_index
        text content
        varchar content_hash
    }

    RAG_EMBEDDING {
        bigint id PK
        bigint tenant_id
        bigint chunk_id FK
        bigint index_profile_id FK
        vector embedding
    }

    RAG_INDEX_BUILD {
        bigint id PK
        bigint tenant_id
        bigint generation_id FK
        varchar status
        jsonb build_statistics
    }
```

## 4.2 关系约束

1. 一个 Knowledge Base 可以拥有多个 Generation。
2. 一个 Generation 只能属于一个 Knowledge Base。
3. 一个 Generation 可以包含多个 Document Version。
4. 一个 Generation Document 可以产生多个 Chunk。
5. 一个 Chunk 可以对应一个或多个 Embedding Profile 的向量结果，但同一 Generation 中必须明确指定使用的 Profile。
6. 一个 Embedding 只能关联一个 Chunk 和一个 Index Profile。
7. 一个 Generation 必须绑定明确的 Index Profile。
8. Generation 的文档集合、Chunk 集合和 Embedding 集合在完成后不可原地修改。

---

# 5. 数据库公共规范

## 5.1 公共字段

Python RAG 业务表统一采用：

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| tenant_id | BIGINT | NOT NULL | 租户 ID |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |
| updated_at | TIMESTAMPTZ | NOT NULL | 更新时间 |
| row_version | BIGINT | NOT NULL DEFAULT 0 | 乐观锁版本 |

建议：

- `id` 使用 PostgreSQL Identity。
- 所有时间统一使用 `TIMESTAMPTZ`。
- 租户内部关系采用 `(tenant_id, id)` 复合约束。
- 外部 Java ID 只作为弱引用。
- 不将 Java 的主键当作 Python 数据库的外键。

## 5.2 命名规范

| 对象 | 命名 |
|---|---|
| Generation | `rag_generation` |
| Generation Document | `rag_generation_document` |
| Chunk | `document_chunk` |
| Embedding | `embedding_record` |
| Index Profile | `rag_index_profile` |
| Index Build | `rag_index_build` |

字段使用 snake_case。

状态字段使用明确的英文枚举值，不使用难以维护的数字状态码。

---

# 6. 表结构设计

本设计包含六张核心业务表：

1. `rag_index_profile`
2. `rag_generation`
3. `rag_generation_document`
4. `document_chunk`
5. `embedding_record`
6. `rag_index_build`

不在本文件重复设计 Python 执行实例、消息事件、Outbox、Inbox 和对象存储表。

## 6.1 rag_index_profile

### 6.1.1 表职责

定义 RAG 索引所使用的 Embedding 模型和向量空间配置。

该表用于确保：

- Embedding 模型可追踪。
- 模型版本可追踪。
- 向量维度固定。
- 距离计算方式明确。
- 不同模型的向量空间相互隔离。

模型供应商、模型密钥、模型管理配置归 Java DB-003 管理。

本表仅保存运行时需要的模型配置弱引用和不可变快照信息。

### 6.1.2 字段设计

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| tenant_id | BIGINT | NOT NULL | 租户 |
| profile_code | VARCHAR(100) | NOT NULL | Profile 编码 |
| profile_name | VARCHAR(200) | NOT NULL | Profile 名称 |
| embedding_model_id | BIGINT | NOT NULL | Java 模型 ID 弱引用 |
| embedding_model_version_id | BIGINT | NOT NULL | Java 模型版本弱引用 |
| model_code | VARCHAR(150) | NOT NULL | 模型编码快照 |
| model_version | VARCHAR(100) | NOT NULL | 模型版本快照 |
| embedding_dimension | INTEGER | NOT NULL | 向量维度 |
| distance_metric | VARCHAR(30) | NOT NULL | 距离度量 |
| normalization | VARCHAR(30) | NOT NULL | 向量归一化方式 |
| input_type | VARCHAR(30) | NOT NULL | 文档或查询输入类型策略 |
| config_hash | VARCHAR(64) | NOT NULL | 配置 Hash |
| status | VARCHAR(20) | NOT NULL | 状态 |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |
| updated_at | TIMESTAMPTZ | NOT NULL | 更新时间 |
| row_version | BIGINT | NOT NULL | 乐观锁 |

### 6.1.3 约束

- 同一租户下 `profile_code` 唯一。
- `embedding_dimension` 必须大于零。
- `distance_metric` 只允许 `COSINE`、`L2`、`INNER_PRODUCT`。
- `normalization` 只允许 `NONE`、`L2`。
- Profile 被 Generation 使用后，不允许直接修改模型、维度和距离度量。
- 配置变化必须创建新的 Profile 版本或新的 Profile 记录。

### 6.1.4 设计说明

不能因为模型名称相同就认为向量空间相同。

例如：

- 同一模型的不同版本。
- 同一模型的不同维度输出。
- 不同模型但都输出 1536 维。
- 不同归一化方式。

以上情况均不能仅凭维度相同就认定可以混合检索。

---

## 6.2 rag_generation

### 6.2.1 表职责

保存一次知识库索引构建的完整代次信息。

Generation 是 RAG 索引的版本隔离边界。

### 6.2.2 字段设计

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| tenant_id | BIGINT | NOT NULL | 租户 |
| platform_kb_id | BIGINT | NOT NULL | Java Knowledge Base ID 弱引用 |
| generation_code | VARCHAR(100) | NOT NULL | Generation 编码 |
| generation_type | VARCHAR(30) | NOT NULL | FULL / INCREMENTAL |
| parent_generation_id | BIGINT | NULL | 父 Generation |
| index_profile_id | BIGINT | NOT NULL | Profile |
| parser_version | VARCHAR(100) | NOT NULL | 解析器版本 |
| chunker_version | VARCHAR(100) | NOT NULL | 切分器版本 |
| pipeline_version | VARCHAR(100) | NOT NULL | 索引流水线版本 |
| manifest_json | JSONB | NOT NULL | 构建清单 |
| manifest_hash | VARCHAR(64) | NOT NULL | 清单 Hash |
| document_count | INTEGER | NOT NULL DEFAULT 0 | 文档数 |
| chunk_count | BIGINT | NOT NULL DEFAULT 0 | Chunk 数 |
| embedding_count | BIGINT | NOT NULL DEFAULT 0 | 向量数 |
| status | VARCHAR(30) | NOT NULL | 状态 |
| build_started_at | TIMESTAMPTZ | NULL | 构建开始时间 |
| build_completed_at | TIMESTAMPTZ | NULL | 构建完成时间 |
| validated_at | TIMESTAMPTZ | NULL | 验证时间 |
| failure_code | VARCHAR(100) | NULL | 失败代码 |
| failure_message | VARCHAR(2000) | NULL | 脱敏失败信息 |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |
| updated_at | TIMESTAMPTZ | NOT NULL | 更新时间 |
| row_version | BIGINT | NOT NULL | 乐观锁 |

### 6.2.3 Generation Manifest

`manifest_json` 必须记录此次索引构建的不可变输入。

建议结构：

```json
{
  "schemaVersion": "1.0",
  "platformKnowledgeBaseId": "10001",
  "generationType": "FULL",
  "indexProfile": {
    "profileId": "20001",
    "configHash": "<64-hex>"
  },
  "pipeline": {
    "parserVersion": "parser-1.2.0",
    "chunkerVersion": "chunker-2.1.0",
    "pipelineVersion": "rag-pipeline-1.0.0"
  },
  "documents": [
    {
      "documentId": "30001",
      "documentVersionId": "3000102",
      "contentHash": "<64-hex>"
    }
  ]
}
```

说明：

- 以上为结构示例。
- Manifest 不保存密钥、Delegation Token 或长期授权凭据。
- Document Version ID 是 Java 弱引用。
- Generation 必须明确文档版本集合。
- 不允许在执行中将 Manifest 中的文档版本自动替换为最新版本。
- Manifest Hash 使用规范化 JSON 计算。

### 6.2.4 Generation 状态

| 状态 | 含义 |
|---|---|
| BUILDING | 构建中 |
| VALIDATING | 验证中 |
| READY | 构建完成，可申请激活 |
| ACTIVE | 已确认生效 |
| RETIRED | 已退出活动状态 |
| FAILED | 构建失败 |
| DELETING | 清理中 |
| DELETED | 清理完成 |

重要边界：

Python 负责构建并报告 `READY`。

Java 验证当前知识库状态、权限和切换条件后，更新自己的 `active_generation_id`，再通过 API/MQ 通知 Python 该 Generation 已激活。

不能仅凭 Python 的 `READY` 状态就允许检索使用。

`ACTIVE` 是 Python 对 Java 激活事实的同步记录，不取代 Java 的业务权威指针。

### 6.2.5 唯一性

建议：

- `UNIQUE(tenant_id, generation_code)`。
- 同一租户同一知识库的 Generation 编码不可重复。
- 一个 Generation 的 `manifest_hash` 创建后不可修改。
- 已完成 Generation 不允许重新写入 Chunk 或 Embedding。

---

## 6.3 rag_generation_document

### 6.3.1 表职责

记录某个 Generation 所包含的 Document Version 快照。

它解决以下问题：

- 一个知识库包含哪些文档版本？
- 某个 Chunk 属于哪个文档版本？
- 某次索引构建使用了哪些文档？
- 文档更新后如何保留旧 Generation 的索引快照？

### 6.3.2 字段设计

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| tenant_id | BIGINT | NOT NULL | 租户 |
| generation_id | BIGINT | NOT NULL | Generation |
| platform_document_id | BIGINT | NOT NULL | Java Document ID 弱引用 |
| platform_document_version_id | BIGINT | NOT NULL | Java Document Version ID 弱引用 |
| source_object_ref | VARCHAR(1000) | NOT NULL | 原始文件对象引用 |
| source_content_hash | VARCHAR(64) | NOT NULL | 原文 Hash |
| parser_version | VARCHAR(100) | NOT NULL | 解析器版本 |
| parsing_status | VARCHAR(30) | NOT NULL | 解析状态 |
| parsed_content_ref | VARCHAR(1000) | NULL | 解析文本对象引用 |
| parsed_content_hash | VARCHAR(64) | NULL | 解析文本 Hash |
| chunk_count | INTEGER | NOT NULL DEFAULT 0 | Chunk 数量 |
| status | VARCHAR(30) | NOT NULL | 文档索引状态 |
| error_code | VARCHAR(100) | NULL | 错误代码 |
| error_message | VARCHAR(2000) | NULL | 脱敏错误信息 |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |
| updated_at | TIMESTAMPTZ | NOT NULL | 更新时间 |

### 6.3.3 唯一约束

```text
UNIQUE (
    tenant_id,
    generation_id,
    platform_document_id,
    platform_document_version_id
)
```

同一个 Generation 内，同一 Document Version 不允许重复加入。

### 6.3.4 文档索引状态

| 状态 | 含义 |
|---|---|
| PENDING | 等待处理 |
| PARSING | 解析中 |
| PARSED | 解析完成 |
| CHUNKING | 切分中 |
| CHUNKED | 切分完成 |
| EMBEDDING | 向量生成中 |
| INDEXED | 索引完成 |
| FAILED | 处理失败 |
| SKIPPED | 根据策略跳过 |
| DELETING | 清理中 |
| DELETED | 清理完成 |

Generation 只有在文档集合满足构建策略后才能进入验证阶段。

如果允许部分文档失败，必须将部分成功策略写入 Generation Manifest，并明确失败文档数量和失败原因。

默认建议：全量构建采用严格模式，任一必要文档失败则不能进入 READY。

---

## 6.4 document_chunk

### 6.4.1 表职责

保存解析后切分得到的文本 Chunk。

Chunk 是检索召回、上下文拼装、来源引用和结果溯源的基础实体。

### 6.4.2 字段设计

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| tenant_id | BIGINT | NOT NULL | 租户 |
| generation_document_id | BIGINT | NOT NULL | Generation Document |
| chunk_index | INTEGER | NOT NULL | 文档内 Chunk 序号 |
| chunk_uid | VARCHAR(100) | NOT NULL | Chunk 稳定标识 |
| content | TEXT | NULL | Chunk 文本 |
| content_ref | VARCHAR(1000) | NULL | 外部文本对象引用 |
| content_hash | VARCHAR(64) | NOT NULL | 内容 Hash |
| token_count | INTEGER | NOT NULL | Token 数 |
| char_start | BIGINT | NULL | 原文字符起始位置 |
| char_end | BIGINT | NULL | 原文字符结束位置 |
| page_number | INTEGER | NULL | 页码 |
| section_path | VARCHAR(1000) | NULL | 章节路径 |
| metadata_json | JSONB | NOT NULL DEFAULT '{}' | 扩展元数据 |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |

### 6.4.3 内容存储策略

支持两种方式：

**方式 A：数据库存储文本**

- `content` 保存 Chunk 正文。
- 适用于文本规模可控、需要直接检索的场景。
- 需要评估 TOAST、备份和存储膨胀。

**方式 B：对象存储保存文本**

- `content_ref` 保存对象引用。
- 数据库只保存 Hash、位置和元数据。
- 适用于超大规模文档和较长 Chunk 内容。

建议：

采用混合策略：

- 普通 Chunk 文本直接存储在 PostgreSQL。
- 超长文本、解析中间文件和大型结构化内容存储到对象存储。
- 对象存储生命周期归 DB-012 设计。
- 不在本表存储原始文件二进制。

`content` 与 `content_ref` 至少一个必须存在。

### 6.4.4 Chunk 唯一约束

```text
UNIQUE (
    tenant_id,
    generation_document_id,
    chunk_index
)

UNIQUE (
    tenant_id,
    generation_document_id,
    chunk_uid
)
```

### 6.4.5 Chunk 切分要求

Chunker 应记录：

- Chunker 版本。
- Tokenizer 版本。
- Chunk Size。
- Chunk Overlap。
- 句子边界策略。
- 标题继承策略。
- 表格处理策略。
- 代码块处理策略。

切分配置改变后，应生成新的 Generation，不能直接修改已经发布的 Chunk。

---

## 6.5 embedding_record

### 6.5.1 表职责

保存 Chunk 对应的 Embedding 向量。

Embedding 必须绑定：

- Chunk。
- Index Profile。
- Embedding Model Version。
- Embedding 输入内容 Hash。
- 向量维度。

### 6.5.2 字段设计

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| tenant_id | BIGINT | NOT NULL | 租户 |
| chunk_id | BIGINT | NOT NULL | Chunk |
| index_profile_id | BIGINT | NOT NULL | Index Profile |
| embedding_input_hash | VARCHAR(64) | NOT NULL | 输入内容 Hash |
| embedding_dimension | INTEGER | NOT NULL | 向量维度 |
| embedding | VECTOR | NOT NULL | pgvector 向量 |
| embedding_status | VARCHAR(20) | NOT NULL | 向量状态 |
| model_version_snapshot | VARCHAR(100) | NOT NULL | 模型版本快照 |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |

### 6.5.3 唯一约束

```text
UNIQUE (
    tenant_id,
    chunk_id,
    index_profile_id
)
```

同一个 Chunk 在同一个 Profile 下只能存在一个有效 Embedding。

如果模型调用重试：

- 不得重复创建相同业务结果。
- 通过 Chunk、Profile 和输入 Hash 判断是否可以复用已有结果。
- 如果模型配置或输入内容发生变化，应使用新 Profile 或新 Generation。

### 6.5.4 向量空间隔离

必须严格遵循：

```text
Embedding Model
    +
Model Version
    +
Embedding Dimension
    +
Normalization
    +
Distance Metric
    =
Embedding Space Profile
```

不同 Embedding Space 不允许直接混合查询。

即使两个模型都输出 1536 维向量，也不代表其向量空间兼容。

### 6.5.5 pgvector 索引策略

采用 Profile 隔离的向量检索策略。

可选方案：

1. 按维度和 Profile 建立独立物理表或分区。
2. 按 Profile 建立独立 ANN 索引。
3. 对规模较小的 Profile 使用精确距离计算。
4. 对规模较大的 Profile 使用 HNSW 或 IVFFlat。

HNSW 与 IVFFlat 的选择应通过实际数据量、召回率、延迟和内存占用测试决定。

不能因为使用 pgvector 就默认所有向量都放入一个全局索引。

特别注意：

- pgvector 的向量类型和 ANN 索引对维度、操作符类有具体限制。
- 每个物理向量索引必须与对应 Profile 的维度和距离度量匹配。
- Profile 维度变化不能通过修改一列配置来完成，必须执行数据重建和索引迁移。
- 对不同 Profile 的 ANN 查询必须在进入向量搜索前完成 Profile 约束。

---

## 6.6 rag_index_build

### 6.6.1 表职责

记录 Generation 的索引构建过程。

它用于区分：

- Generation 的业务状态。
- 实际构建任务的运行状态。
- 构建过程中的阶段统计。
- 重试和失败信息。

具体执行实例、Worker Lease、Step、Attempt 和 Checkpoint 归 DB-009 管理。

本表只记录索引构建领域的业务结果。

### 6.6.2 字段设计

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| id | BIGINT | PK | 主键 |
| tenant_id | BIGINT | NOT NULL | 租户 |
| generation_id | BIGINT | NOT NULL | Generation |
| platform_job_id | BIGINT | NULL | Java 任务 ID 弱引用 |
| engine_execution_id | BIGINT | NULL | DB-009 执行 ID 弱引用 |
| build_status | VARCHAR(30) | NOT NULL | 构建状态 |
| total_documents | INTEGER | NOT NULL DEFAULT 0 | 总文档数 |
| processed_documents | INTEGER | NOT NULL DEFAULT 0 | 已处理文档数 |
| failed_documents | INTEGER | NOT NULL DEFAULT 0 | 失败文档数 |
| total_chunks | BIGINT | NOT NULL DEFAULT 0 | Chunk 总数 |
| generated_embeddings | BIGINT | NOT NULL DEFAULT 0 | 已生成向量数 |
| indexed_embeddings | BIGINT | NOT NULL DEFAULT 0 | 已写入索引数 |
| build_statistics | JSONB | NOT NULL DEFAULT '{}' | 统计数据 |
| started_at | TIMESTAMPTZ | NULL | 开始时间 |
| completed_at | TIMESTAMPTZ | NULL | 完成时间 |
| error_code | VARCHAR(100) | NULL | 错误代码 |
| error_message | VARCHAR(2000) | NULL | 脱敏错误信息 |
| created_at | TIMESTAMPTZ | NOT NULL | 创建时间 |
| updated_at | TIMESTAMPTZ | NOT NULL | 更新时间 |

### 6.6.3 设计说明

- 一次 Generation 可以有多个构建执行记录，例如失败后的重新执行。
- 一个构建记录只对应一个 Generation。
- 执行事实以 DB-009 的 Execution 为准。
- 构建统计用于索引领域监控，不代替 Execution 的状态机。
- 不在本表重复保存完整 Worker Lease 和 Checkpoint。

---

# 7. Generation 构建流程

## 7.1 全量构建

```mermaid
flowchart TD
    A[Java 创建索引构建请求] --> B[Python 接收请求]
    B --> C[创建 Generation]
    C --> D[冻结 Generation Manifest]
    D --> E[读取指定 Document Version]
    E --> F[文档解析]
    F --> G[Chunk 切分]
    G --> H[Embedding 生成]
    H --> I[写入向量数据]
    I --> J[建立或更新 ANN 索引]
    J --> K[构建完整性验证]
    K --> L{验证通过?}
    L -->|否| M[Generation FAILED]
    L -->|是| N[Generation READY]
    N --> O[通知 Java]
    O --> P[Java 校验并切换 Active Generation]
    P --> Q[通知 Python 激活结果]
```

## 7.2 构建阶段说明

| 阶段 | 主要动作 | 完成条件 |
|---|---|---|
| 创建 | 创建 Generation | Manifest 已冻结 |
| 获取文档 | 获取指定版本文档 | 所有必要文档可访问 |
| 解析 | PDF、Word、HTML 等解析 | 解析结果完整 |
| 切分 | 生成 Chunk | Chunk 数量和内容校验通过 |
| 向量生成 | Embedding 调用 | 所有必要向量生成完成 |
| 索引写入 | 写入 pgvector | 向量持久化完成 |
| 验证 | 检查索引完整性 | 通过一致性验证 |
| READY | 构建结束 | 可以通知 Java |

## 7.3 构建幂等性

构建任务必须支持重复投递。

幂等键建议：

```text
tenant_id
+
platform_kb_id
+
generation_id
+
platform_document_version_id
+
pipeline_version
```

每个处理阶段都需要判断目标数据是否已经成功生成。

例如：

- 文档解析完成后重复收到请求，不应重复创建解析结果。
- Chunk 已生成且 Hash 相同，可以复用。
- Embedding 已生成且输入 Hash、Profile 均一致，可以复用。
- 已完成的 Generation 不允许被重试任务重新写入。

如果数据不一致，应明确失败并触发修复或新 Generation 构建，而不是静默覆盖。

---

# 8. 全量索引与增量索引

## 8.1 全量索引

全量索引表示：

- 从 Java 获取当前应纳入索引的完整 Document Version 集合。
- 创建新的 Generation。
- 重新执行解析、切分和 Embedding。
- 验证新 Generation。
- 等待 Java 切换。

全量索引不修改旧 Generation。

## 8.2 增量索引

增量索引需要明确父 Generation。

例如：

```text
Generation-001
    ├── Document-A V1
    ├── Document-B V1
    └── Document-C V1

Generation-002
    ├── Document-A V1
    ├── Document-B V2
    └── Document-C V1
```

Generation-002 表示新的完整索引快照。

它可以复用父 Generation 中满足复用条件的解析结果、Chunk 或 Embedding，但必须满足：

1. 原始 Document Version 相同。
2. 内容 Hash 相同。
3. Parser Version 相同。
4. Chunker Version 相同。
5. Embedding Profile 相同。
6. Embedding 输入 Hash 相同。
7. 租户和数据隔离边界一致。
8. 复用的数据没有进入删除或失效状态。

复用的是不可变数据结果，不是把新旧 Generation 的逻辑状态混在一起。

## 8.3 Generation 原子切换

禁止在旧 Generation 尚未完成时直接将其替换。

正确流程：

1. 创建新 Generation。
2. 完成文档处理。
3. 完成 Embedding。
4. 完成 ANN 索引。
5. 执行完整性验证。
6. Python 标记 READY。
7. 通知 Java。
8. Java 检查知识库状态和授权。
9. Java 使用事务或 CAS 更新 `active_generation_id`。
10. Java 通知 Python 激活结果。
11. 旧 Generation 进入 RETIRED。

Java 的活动指针更新是业务切换的权威动作。

如果通知丢失，双方应通过幂等查询和状态对账恢复，不允许 Python 自行猜测哪个 Generation 应当生效。

---

# 9. RAG 检索数据一致性

## 9.1 检索输入

一次检索必须明确：

- Tenant ID。
- User ID。
- Knowledge Base ID。
- Active Generation ID。
- Index Profile ID。
- Query Embedding。
- 当前授权上下文。
- 检索过滤条件。

不能只使用 Knowledge Base ID 查询所有历史 Generation 的 Chunk。

## 9.2 检索流程

```mermaid
flowchart TD
    A[接收检索请求] --> B[验证服务身份和 Delegation]
    B --> C[校验租户和用户授权]
    C --> D[获取当前 Active Generation]
    D --> E[确认 Generation READY/ACTIVE]
    E --> F[生成 Query Embedding]
    F --> G[限定 Index Profile]
    G --> H[执行 ACL 与文档状态过滤]
    H --> I[执行向量 ANN 检索]
    I --> J[重排 Rerank]
    J --> K[再次校验授权与文档状态]
    K --> L[返回检索结果]
```

## 9.3 ACL 过滤

必须在向量召回之前施加租户和授权过滤条件。

核心过滤条件包括：

```text
tenant_id = current_tenant_id
AND generation_id = active_generation_id
AND index_profile_id = expected_profile_id
AND document_is_authorized = true
AND document_is_active = true
```

其中 `document_is_authorized` 和 `document_is_active` 代表经过 Java 权威授权与文档生命周期校验后得到的有效条件，不是 Python 可以自行推断的静态字段。

不能仅在 ANN 返回结果后进行简单过滤，然后把过滤后的少量结果当成完整召回结果。

需要使用支持过滤的 ANN 查询策略，或者在候选召回不足时执行受控补充召回。

## 9.4 二次授权检查

在最终结果返回前：

- 重新确认用户授权。
- 重新确认知识库访问权限。
- 重新确认文档未被删除或撤销访问。
- 重新确认 Generation 仍然允许被当前请求使用。

如果授权服务不可用，受保护的检索操作必须 fail-closed。

## 9.5 Generation 固定

一次 RAG Run 应固定使用一个 Generation。

不能在一次检索流程中：

- 第一次查询使用 Generation-001。
- 第二次查询自动使用 Generation-002。
- 最终上下文混合两个不同代次的数据。

如果需要切换 Generation，应创建新的检索执行上下文。

DB-009 中的 Execution Manifest 可以记录本次运行使用的 Generation ID 和 Profile ID。

---

# 10. 文档更新和删除

## 10.1 文档更新

当 Java 收到文档更新：

1. 创建新的 Document Version。
2. 更新文档业务状态。
3. 触发新的索引构建请求。
4. Python 创建新 Generation。
5. Python 生成新的 Chunk 和 Embedding。
6. Python 验证新 Generation。
7. Java 切换 Active Generation。

旧 Document Version 的索引数据不能直接覆盖。

## 10.2 文档删除

删除必须先撤销访问，再执行物理清理。

推荐流程：

```mermaid
sequenceDiagram
    participant J as Java Platform
    participant P as Python AI Engine
    participant DB as ai_engine_db
    participant O as Object Storage

    J->>J: 标记 Document DELETING
    J->>J: 立即撤销文档访问
    J->>P: 发送删除命令
    P->>DB: 标记关联索引数据 DELETING
    P->>DB: 删除 Chunk 和 Embedding
    P->>O: 清理解析文件
    P->>DB: 清理完成
    P->>J: 发送删除 ACK
    J->>J: 标记 Document DELETED
```

注意：

- 删除命令必须幂等。
- Java 先撤销访问权限。
- Python 清理所有相关 Generation 中的索引数据。
- 不能只清理当前 Active Generation。
- 不能因为旧 Generation 已经 RETIRED 就忽略其中的文档内容。
- 对象存储清理由 DB-012 的生命周期协议配合完成。
- Python 清理失败时，Java 不得将删除状态提前标记为完成。

## 10.3 Generation 删除

Generation 清理前需要确认：

- 不是 Java 当前 Active Generation。
- 没有被仍在运行的 Execution 固定引用。
- 不存在必须保留的审计或恢复要求。
- 没有尚未完成的构建任务。
- 对应对象引用满足删除策略。

删除完成后，保留必要的清理审计事实，不得因物理删除索引数据而丢失删除结果的可追踪性。

---

# 11. PostgreSQL DDL 设计

以下 DDL 是建议结构，不代表已经在实际数据库执行。

需要先安装并验证 pgvector 扩展。

## 11.1 扩展

```sql
CREATE EXTENSION IF NOT EXISTS vector;
```

扩展安装权限应由数据库管理员负责。

生产环境需要确认 PostgreSQL 版本、pgvector 版本、部署方式和索引能力。

## 11.2 rag_index_profile

```sql
CREATE TABLE rag_index_profile (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    profile_code VARCHAR(100) NOT NULL,
    profile_name VARCHAR(200) NOT NULL,

    embedding_model_id BIGINT NOT NULL,
    embedding_model_version_id BIGINT NOT NULL,

    model_code VARCHAR(150) NOT NULL,
    model_version VARCHAR(100) NOT NULL,

    embedding_dimension INTEGER NOT NULL,
    distance_metric VARCHAR(30) NOT NULL,
    normalization VARCHAR(30) NOT NULL,
    input_type VARCHAR(30) NOT NULL,

    config_hash VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_rag_profile_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_rag_profile_code
        UNIQUE (tenant_id, profile_code),

    CONSTRAINT ck_rag_profile_dimension
        CHECK (embedding_dimension > 0),

    CONSTRAINT ck_rag_profile_metric
        CHECK (
            distance_metric IN (
                'COSINE',
                'L2',
                'INNER_PRODUCT'
            )
        ),

    CONSTRAINT ck_rag_profile_normalization
        CHECK (
            normalization IN (
                'NONE',
                'L2'
            )
        ),

    CONSTRAINT ck_rag_profile_status
        CHECK (
            status IN (
                'ACTIVE',
                'INACTIVE',
                'RETIRED'
            )
        ),

    CONSTRAINT ck_rag_index_profile_config_hash
        CHECK (config_hash ~ '^[0-9a-f]{64}$')
);
```

## 11.3 rag_generation

```sql
CREATE TABLE rag_generation (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    platform_kb_id BIGINT NOT NULL,
    generation_code VARCHAR(100) NOT NULL,

    generation_type VARCHAR(30) NOT NULL,
    parent_generation_id BIGINT,

    index_profile_id BIGINT NOT NULL,

    parser_version VARCHAR(100) NOT NULL,
    chunker_version VARCHAR(100) NOT NULL,
    pipeline_version VARCHAR(100) NOT NULL,

    manifest_json JSONB NOT NULL,
    manifest_hash VARCHAR(64) NOT NULL,

    document_count INTEGER NOT NULL DEFAULT 0,
    chunk_count BIGINT NOT NULL DEFAULT 0,
    embedding_count BIGINT NOT NULL DEFAULT 0,

    status VARCHAR(30) NOT NULL DEFAULT 'BUILDING',

    build_started_at TIMESTAMPTZ,
    build_completed_at TIMESTAMPTZ,
    validated_at TIMESTAMPTZ,

    failure_code VARCHAR(100),
    failure_message VARCHAR(2000),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_rag_generation_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_rag_generation_code
        UNIQUE (
            tenant_id,
            platform_kb_id,
            generation_code
        ),

    CONSTRAINT fk_rag_generation_profile
        FOREIGN KEY (tenant_id, index_profile_id)
        REFERENCES rag_index_profile (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_rag_generation_parent
        FOREIGN KEY (tenant_id, parent_generation_id)
        REFERENCES rag_generation (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_rag_generation_type
        CHECK (
            generation_type IN (
                'FULL',
                'INCREMENTAL'
            )
        ),

    CONSTRAINT ck_rag_generation_status
        CHECK (
            status IN (
                'BUILDING',
                'VALIDATING',
                'READY',
                'ACTIVE',
                'RETIRED',
                'FAILED',
                'DELETING',
                'DELETED'
            )
        ),

    CONSTRAINT ck_rag_generation_counts
        CHECK (
            document_count >= 0
            AND chunk_count >= 0
            AND embedding_count >= 0
        ),

    CONSTRAINT ck_rag_generation_manifest_hash
        CHECK (manifest_hash ~ '^[0-9a-f]{64}$')
);
```

## 11.4 rag_generation_document

```sql
CREATE TABLE rag_generation_document (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    generation_id BIGINT NOT NULL,

    platform_document_id BIGINT NOT NULL,
    platform_document_version_id BIGINT NOT NULL,

    source_object_ref VARCHAR(1000) NOT NULL,
    source_content_hash VARCHAR(64) NOT NULL,

    parser_version VARCHAR(100) NOT NULL,

    parsing_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',

    parsed_content_ref VARCHAR(1000),
    parsed_content_hash VARCHAR(64),

    chunk_count INTEGER NOT NULL DEFAULT 0,

    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',

    error_code VARCHAR(100),
    error_message VARCHAR(2000),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_rag_generation_document_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT fk_rag_generation_document_generation
        FOREIGN KEY (tenant_id, generation_id)
        REFERENCES rag_generation (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_rag_generation_document_version
        UNIQUE (
            tenant_id,
            generation_id,
            platform_document_id,
            platform_document_version_id
        ),

    CONSTRAINT ck_rag_generation_document_parsing
        CHECK (
            parsing_status IN (
                'PENDING',
                'PARSING',
                'PARSED',
                'FAILED'
            )
        ),

    CONSTRAINT ck_rag_generation_document_status
        CHECK (
            status IN (
                'PENDING',
                'PARSING',
                'PARSED',
                'CHUNKING',
                'CHUNKED',
                'EMBEDDING',
                'INDEXED',
                'FAILED',
                'SKIPPED',
                'DELETING',
                'DELETED'
            )
        ),

    CONSTRAINT ck_rag_generation_document_count
        CHECK (chunk_count >= 0),

    CONSTRAINT ck_rag_generation_doc_source_hash
        CHECK (source_content_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_rag_generation_doc_parsed_hash
        CHECK (parsed_content_hash ~ '^[0-9a-f]{64}$')
);
```

## 11.5 document_chunk

```sql
CREATE TABLE document_chunk (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    generation_document_id BIGINT NOT NULL,

    chunk_index INTEGER NOT NULL,
    chunk_uid VARCHAR(100) NOT NULL,

    content TEXT,
    content_ref VARCHAR(1000),

    content_hash VARCHAR(64) NOT NULL,

    token_count INTEGER NOT NULL,

    char_start BIGINT,
    char_end BIGINT,

    page_number INTEGER,
    section_path VARCHAR(1000),

    metadata_json JSONB NOT NULL DEFAULT '{}'::JSONB,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_document_chunk_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT fk_document_chunk_generation_document
        FOREIGN KEY (tenant_id, generation_document_id)
        REFERENCES rag_generation_document (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_document_chunk_index
        UNIQUE (
            tenant_id,
            generation_document_id,
            chunk_index
        ),

    CONSTRAINT uk_document_chunk_uid
        UNIQUE (
            tenant_id,
            generation_document_id,
            chunk_uid
        ),

    CONSTRAINT ck_document_chunk_index
        CHECK (chunk_index >= 0),

    CONSTRAINT ck_document_chunk_token_count
        CHECK (token_count >= 0),

    CONSTRAINT ck_document_chunk_content
        CHECK (
            content IS NOT NULL
            OR content_ref IS NOT NULL
        ),

    CONSTRAINT ck_document_chunk_range
        CHECK (
            char_start IS NULL
            OR char_end IS NULL
            OR char_end >= char_start
        ),

    CONSTRAINT ck_document_chunk_content_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$')
);
```

## 11.6 embedding_record

```sql
CREATE TABLE embedding_record (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    chunk_id BIGINT NOT NULL,
    index_profile_id BIGINT NOT NULL,

    embedding_input_hash VARCHAR(64) NOT NULL,
    embedding_dimension INTEGER NOT NULL,

    embedding VECTOR NOT NULL,

    embedding_status VARCHAR(20) NOT NULL DEFAULT 'READY',

    model_version_snapshot VARCHAR(100) NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_embedding_record_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT fk_embedding_record_chunk
        FOREIGN KEY (tenant_id, chunk_id)
        REFERENCES document_chunk (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_embedding_record_profile
        FOREIGN KEY (tenant_id, index_profile_id)
        REFERENCES rag_index_profile (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_embedding_record_chunk_profile
        UNIQUE (
            tenant_id,
            chunk_id,
            index_profile_id
        ),

    CONSTRAINT ck_embedding_record_dimension
        CHECK (embedding_dimension > 0),

    CONSTRAINT ck_embedding_record_status
        CHECK (
            embedding_status IN (
                'PENDING',
                'READY',
                'FAILED'
            )
        ),

    CONSTRAINT ck_embedding_record_input_hash
        CHECK (embedding_input_hash ~ '^[0-9a-f]{64}$')
);
```

**重要实现约束：**

`VECTOR` 字段的实际维度必须与 `rag_index_profile.embedding_dimension` 一致。

普通 CHECK 约束不能直接保证跨表维度一致性，需要在应用层写入前校验，并通过数据库触发器或受控写入函数加强约束。

本设计不将所有 Profile 的 ANN 索引强行建立为一个全局索引。生产部署应根据维度和 Profile 分布选择物理表、分区或独立索引。

## 11.7 rag_index_build

```sql
CREATE TABLE rag_index_build (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    generation_id BIGINT NOT NULL,

    platform_job_id BIGINT,
    engine_execution_id BIGINT,

    build_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',

    total_documents INTEGER NOT NULL DEFAULT 0,
    processed_documents INTEGER NOT NULL DEFAULT 0,
    failed_documents INTEGER NOT NULL DEFAULT 0,

    total_chunks BIGINT NOT NULL DEFAULT 0,
    generated_embeddings BIGINT NOT NULL DEFAULT 0,
    indexed_embeddings BIGINT NOT NULL DEFAULT 0,

    build_statistics JSONB NOT NULL DEFAULT '{}'::JSONB,

    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,

    error_code VARCHAR(100),
    error_message VARCHAR(2000),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_rag_index_build_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT fk_rag_index_build_generation
        FOREIGN KEY (tenant_id, generation_id)
        REFERENCES rag_generation (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_rag_index_build_status
        CHECK (
            build_status IN (
                'PENDING',
                'RUNNING',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'UNKNOWN'
            )
        ),

    CONSTRAINT ck_rag_index_build_counts
        CHECK (
            total_documents >= 0
            AND processed_documents >= 0
            AND failed_documents >= 0
            AND total_chunks >= 0
            AND generated_embeddings >= 0
            AND indexed_embeddings >= 0
        )
);
```

## 11.8 基础索引

```sql
CREATE INDEX idx_rag_generation_kb_status
    ON rag_generation (
        tenant_id,
        platform_kb_id,
        status
    );

CREATE INDEX idx_rag_generation_profile
    ON rag_generation (
        tenant_id,
        index_profile_id
    );

CREATE INDEX idx_rag_generation_document_generation
    ON rag_generation_document (
        tenant_id,
        generation_id
    );

CREATE INDEX idx_rag_generation_document_platform
    ON rag_generation_document (
        tenant_id,
        platform_document_id,
        platform_document_version_id
    );

CREATE INDEX idx_document_chunk_generation_document
    ON document_chunk (
        tenant_id,
        generation_document_id,
        chunk_index
    );

CREATE INDEX idx_embedding_record_profile
    ON embedding_record (
        tenant_id,
        index_profile_id,
        chunk_id
    );

CREATE INDEX idx_rag_index_build_generation
    ON rag_index_build (
        tenant_id,
        generation_id,
        created_at DESC
    );
```

这些是关系型基础索引，不代表已经完成 ANN 索引设计。

## 11.9 ANN 索引示例

以下是特定 Profile 的 HNSW 索引示意。

假设目标 Profile 的向量维度为 1536，且使用余弦距离。

生产实施时应确保目标列维度、数据范围和操作符类匹配。

```sql
CREATE INDEX idx_embedding_record_hnsw_cosine_1536
ON embedding_record
USING hnsw (
    (embedding::vector(1536)) vector_cosine_ops
)
WHERE embedding_dimension = 1536;
```

注意：

1. 该示例仅适用于对应向量维度和操作符类。
2. 还必须在查询时限定正确的 Profile。
3. 不能只按维度过滤，因为相同维度不代表相同向量空间。
4. 多 Profile 的生产部署需要验证索引选择性和查询计划。
5. 如果部分索引无法满足目标查询计划，应改为 Profile 专属物理表或分区。
6. HNSW 参数应通过压测决定，不在本文件中冻结。

---

# 12. 租户隔离与安全

## 12.1 租户隔离

所有 RAG 业务数据都必须包含 `tenant_id`。

内部关系统一采用复合外键：

```text
(tenant_id, parent_id)
    ->
(tenant_id, id)
```

禁止仅凭一个 BIGINT ID 关联其他租户的数据。

## 12.2 RLS

可以为 RAG 数据表增加 PostgreSQL Row Level Security。

示例：

```sql
ALTER TABLE rag_generation ENABLE ROW LEVEL SECURITY;

CREATE POLICY rag_generation_tenant_policy
ON rag_generation
USING (
    tenant_id = current_setting('app.tenant_id', true)::BIGINT
)
WITH CHECK (
    tenant_id = current_setting('app.tenant_id', true)::BIGINT
);
```

生产使用前必须：

- 确认应用连接角色不是表所有者。
- 必要时启用 FORCE ROW LEVEL SECURITY。
- 在每个事务内可靠设置租户上下文。
- 连接池归还连接前清理上下文。
- 验证异常、回滚和连接复用时不会串租户。
- 通过跨租户越权测试。

RLS 是纵深防御，不替代 Java 的用户授权和 Python 的服务身份验证。

## 12.3 敏感数据

禁止在以下数据中存储：

- Provider API Key。
- 长期 Delegation Token。
- 用户密码。
- 长期授权凭据。
- 未脱敏的敏感个人信息。
- 隐藏 Chain-of-Thought。
- 与 RAG 业务无关的机密数据。

---

# 13. 性能与扩展设计

## 13.1 数据规模

RAG 的主要数据增长来自：

- Chunk。
- Embedding。
- Generation。
- 文档解析中间结果。

其中 Embedding 通常是主要存储和索引成本来源。

## 13.2 分区策略

初期不建议在没有真实数据分布的情况下提前进行复杂分区。

达到以下情况时评估：

- Chunk 数据达到千万级。
- Embedding 数据持续增长。
- 单租户数据规模明显偏大。
- ANN 索引维护时间明显增加。
- 删除和归档操作影响线上检索。

可选策略：

- 按租户 Hash 分区。
- 按 Profile 物理隔离。
- 按 Generation 生命周期分区。
- 冷热数据分层。

必须注意：PostgreSQL 分区表的唯一约束和索引约束有额外限制，不能在确定分区键之前直接照搬当前唯一约束。

## 13.3 检索优化

优化方向：

1. 限定 Tenant。
2. 限定 Generation。
3. 限定 Index Profile。
4. 施加 ACL 和文档状态过滤。
5. 控制 ANN 候选数量。
6. 使用 Rerank。
7. 控制上下文拼装 Token Budget。
8. 缓存可安全复用的 Query Embedding。
9. 避免跨 Generation 混合检索。

不能为了性能绕过租户和 ACL 过滤。

---

# 14. 数据生命周期与清理策略

| 数据 | 生命周期建议 |
|---|---|
| ACTIVE Generation | 保留 |
| READY 但未激活 Generation | 按构建结果保留策略管理 |
| RETIRED Generation | 根据回滚和审计要求保留 |
| FAILED Generation | 保留必要错误信息，清理无效中间数据 |
| DELETED Generation | 清理索引数据，保留必要清理记录 |
| Chunk | 随所属 Generation 生命周期管理 |
| Embedding | 随所属 Chunk / Generation 生命周期管理 |
| 解析中间文件 | 按 DB-012 生命周期策略清理 |
| 原始文件 | 由 Java 文档生命周期和 DB-012 管理 |

## 14.1 清理顺序

建议：

1. 确认 Java 已撤销业务访问。
2. 确认目标 Generation 不再是活动 Generation。
3. 检查运行中 Execution 的引用。
4. 标记 Generation 为 DELETING。
5. 清理 Embedding。
6. 清理 Chunk。
7. 清理 Generation Document。
8. 清理关联对象存储引用。
9. 标记 Generation 为 DELETED。
10. 返回清理 ACK。

删除过程必须支持重复执行。

---

# 15. 与其他数据库设计文档的边界

| 文档 | 职责 | 本文档关系 |
|---|---|---|
| DB-003 | 模型供应商与模型配置 | 引用模型 ID、模型版本，不保存密钥 |
| DB-005 | 知识库与文档元数据 | 引用 KB、Document、Document Version |
| DB-006 | Agent、Tool、Workflow | Agent 通过绑定引用知识库 |
| DB-007 | 对话、任务与运行管理 | Run 使用明确的 Generation |
| DB-008 | 审批、Usage、计费与审计 | 不负责 RAG 向量索引 |
| DB-009 | Python AI Engine 执行 | Execution、Step、Attempt、Checkpoint 归其管理 |
| DB-010 | RAG、Chunk、Embedding、Generation | 本文档 |
| DB-011 | Outbox、Inbox 与事件持久化 | 管理跨服务可靠消息 |
| DB-012 | 文件、对象存储与数据生命周期 | 管理原始文件和解析文件对象 |

## 15.1 DB-009 与 DB-010

DB-009 负责：

- Execution。
- Step。
- Attempt。
- Checkpoint。
- Agent Execution。
- Tool Execution。
- Workflow Execution。
- Engine Event。
- Usage Fact。

DB-010 负责：

- Generation。
- Generation Document。
- Chunk。
- Embedding。
- Index Profile。
- Index Build。

DB-009 可以引用 DB-010 的 Generation ID，但不建立跨领域的冗余执行表。

## 15.2 DB-011 与 DB-010

DB-010 不重复设计 Outbox、Inbox。

Generation 构建通知、激活通知、删除命令和删除 ACK，统一遵循 DB-011 的消息可靠性规范。

消息至少需要具备：

- messageId。
- commandId 或 eventId。
- tenantId。
- knowledgeBaseId。
- generationId。
- manifestHash。
- eventType。
- occurredAt。
- schemaVersion。

消息必须幂等处理。

不承诺端到端 exactly-once。

---

# 16. 数据一致性与恢复

## 16.1 Generation 与数据完整性

进入 READY 前至少验证：

```text
Generation Document 集合完整
AND
必要文档均已处理完成
AND
Chunk 数据持久化完成
AND
Embedding 数据持久化完成
AND
Embedding Profile 一致
AND
向量维度正确
AND
ANN 索引可用
AND
Manifest Hash 一致
```

## 16.2 失败恢复

| 故障 | 恢复策略 |
|---|---|
| 文档解析失败 | 根据策略重试或标记失败 |
| Chunk 切分失败 | 重试对应文档处理 |
| Embedding 调用失败 | 对未完成 Chunk 重试 |
| 向量写入失败 | 幂等检查后补写 |
| ANN 索引构建失败 | 修复索引或重新构建 |
| Generation 验证失败 | 标记 FAILED，不允许激活 |
| Java 激活通知失败 | 通过可靠消息和状态对账恢复 |
| Python 激活通知丢失 | 从 Java 权威状态对账 |
| 文档删除命令重复 | 幂等清理 |
| 对象存储删除失败 | 保留待清理状态并重试 |

## 16.3 不能盲目重试

以下场景必须先确认实际状态：

- Java 已经激活新 Generation，但 Python 未收到通知。
- Python 已经完成删除，但 ACK 丢失。
- Generation 构建任务超时，但向量写入结果未知。
- Embedding Provider 已完成请求，但响应丢失。

不允许仅根据超时就认定操作没有发生。

---

# 17. Alembic 迁移规划

Python 数据库使用 Alembic 管理迁移。

禁止生产环境依靠 SQLAlchemy `create_all()` 作为正式数据库迁移机制。

建议迁移顺序：

| 顺序 | 迁移内容 |
|---|---|
| 1 | 安装并验证 pgvector |
| 2 | 创建 rag_index_profile |
| 3 | 创建 rag_generation |
| 4 | 创建 rag_generation_document |
| 5 | 创建 document_chunk |
| 6 | 创建 embedding_record |
| 7 | 创建 rag_index_build |
| 8 | 创建普通关系索引 |
| 9 | 创建 Profile 专属 ANN 索引 |
| 10 | 创建并验证租户隔离策略 |

迁移编号使用 Python `ai_engine_db` 自己的 Alembic revision。

不能直接假定 Java Platform 的迁移版本号可以复用。

实际 revision ID 必须在检查现有 Alembic 历史后确定。

---

# 18. 验收标准

| 编号 | 验收项 | 验收要求 |
|---|---|---|
| DB010-001 | 数据库归属 | RAG 数据仅写入 ai_engine_db |
| DB010-002 | 外部引用 | Java ID 不建立跨库外键 |
| DB010-003 | Generation | 支持全量和增量 Generation |
| DB010-004 | Manifest | Generation 创建后 Manifest 不可变 |
| DB010-005 | Document Version | Generation 明确绑定文档版本 |
| DB010-006 | Chunk | 每个 Chunk 可追溯原始文档版本 |
| DB010-007 | Chunk 唯一性 | 同一文档版本内 Chunk 序号唯一 |
| DB010-008 | Embedding | 每个 Embedding 绑定 Profile |
| DB010-009 | 向量维度 | 写入维度必须与 Profile 一致 |
| DB010-010 | 向量隔离 | 不同向量空间不得混合检索 |
| DB010-011 | ANN | 支持按 Profile 选择索引策略 |
| DB010-012 | 构建状态 | 支持 BUILDING 到 READY |
| DB010-013 | 构建失败 | FAILED Generation 不得激活 |
| DB010-014 | 原子切换 | 只有 Java 可以更新业务 Active Generation |
| DB010-015 | 旧代次 | 新 Generation 不覆盖旧 Generation |
| DB010-016 | 增量索引 | 支持满足条件的数据复用 |
| DB010-017 | 检索隔离 | 检索必须限定 Tenant 和 Generation |
| DB010-018 | ACL | 检索前后均需进行有效授权校验 |
| DB010-019 | 文档删除 | 删除前先撤销访问权限 |
| DB010-020 | Generation 清理 | 不得清理仍被活动运行引用的数据 |
| DB010-021 | 幂等性 | 构建和删除支持重复投递 |
| DB010-022 | 运行边界 | Execution 和 Checkpoint 归 DB-009 |
| DB010-023 | 消息边界 | Outbox 和 Inbox 归 DB-011 |
| DB010-024 | 文件边界 | 原始文件和对象存储归 DB-012 |
| DB010-025 | 租户隔离 | 内部关系具备租户约束 |
| DB010-026 | RLS | 具备跨租户访问隔离测试 |
| DB010-027 | Alembic | 正式迁移不使用 create_all |
| DB010-028 | 数据恢复 | 支持构建失败后的恢复 |
| DB010-029 | 检索一致性 | 单次 Run 固定 Generation |
| DB010-030 | 清理确认 | Java 只有收到有效清理 ACK 后才能完成删除 |

---

# 19. 待后续明确的设计决策

以下事项不在本文件中擅自认定为已经冻结的架构决策。

| 编号 | 决策事项 | 待明确内容 |
|---|---|---|
| DB010-DEC-001 | pgvector 版本 | PostgreSQL 与 pgvector 兼容版本 |
| DB010-DEC-002 | ANN 算法 | HNSW 或 IVFFlat |
| DB010-DEC-003 | Profile 隔离 | 物理表、分区或独立索引 |
| DB010-DEC-004 | Chunk 存储 | PostgreSQL 文本或对象存储混合 |
| DB010-DEC-005 | Chunk 策略 | Token Size、Overlap、语义切分 |
| DB010-DEC-006 | 增量复用 | Chunk 与 Embedding 复用条件 |
| DB010-DEC-007 | Generation 保留 | 旧 Generation 保留数量和时长 |
| DB010-DEC-008 | 部分失败 | 是否允许部分文档失败后 READY |
| DB010-DEC-009 | ACL 过滤 | ACL 快照过滤与实时授权校验的具体实现 |
| DB010-DEC-010 | 分区策略 | 大规模 Chunk 与 Embedding 的分区方式 |

以上为待决策事项，不应在后续文档中直接引用为已确认的架构事实。

---

# 20. 当前设计结论

本设计建立了 Python RAG 数据库的基本边界：

1. Java Platform 管理知识库和文档业务元数据。
2. Python AI Engine 管理 Generation、Chunk 和 Embedding。
3. Generation 是 RAG 索引的版本隔离边界。
4. 每个 Generation 固定 Document Version 集合。
5. 每个 Generation 固定 Index Profile。
6. 不同 Embedding 向量空间严格隔离。
7. 新 Generation 完成验证后，由 Java 执行业务激活。
8. 单次检索执行固定 Generation。
9. ACL 必须在检索前和结果返回前得到有效校验。
10. 文档删除遵循先撤销访问、后清理索引的顺序。
11. Outbox、Inbox 和跨服务消息由 DB-011 负责。
12. 文件对象和生命周期由 DB-012 负责。

**文档状态：V1.0-DRAFT。**

本文件是目标数据库设计，不代表 DDL 已执行、Alembic 已迁移、pgvector 索引已创建或 RAG 检索性能已通过验证。

---

## 17. 补遗：document_processing_task 与 retrieval_record

> **补建依据**：`数据字典` §3 已登记两表，DB-010 初稿遗漏。`DEC-RAG-001` 对 `retrieval_record` 有专门裁定。

### 17.1 document_processing_task

**职责**：单一 DocumentVersion 的处理任务（扫描→解析→清洗→切片→Embedding）。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键 |
| `tenant_id` | BIGINT | 是 | 租户 ID |
| `execution_id` | BIGINT | 是 | 关联 `engine_execution` |
| `platform_doc_version_id` | BIGINT | 是 | Java 版本弱引用 |
| `stage` | VARCHAR(32) | 是 | 当前阶段 |
| `status` | VARCHAR(32) | 是 | 任务状态 |
| `attempt` | INT | 是 | 尝试次数 |
| `error` | JSONB | 否 | 脱敏错误 |
| `manifest_json` | JSONB | 否 | 处理配置快照 |
| `created_at` / `updated_at` | TIMESTAMPTZ | 是 | 审计时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

```sql
CREATE TABLE document_processing_task (
    id                       BIGSERIAL    PRIMARY KEY,
    tenant_id                BIGINT       NOT NULL,
    execution_id             BIGINT       NOT NULL,
    platform_doc_version_id  BIGINT       NOT NULL,
    stage                    VARCHAR(32)  NOT NULL,
    status                   VARCHAR(32)  NOT NULL,
    attempt                  INT          NOT NULL DEFAULT 1,
    error                    JSONB,
    manifest_json            JSONB,
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version              BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_document_processing_task_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_document_processing_task_doc
        UNIQUE (tenant_id, platform_doc_version_id, attempt),
    CONSTRAINT fk_document_processing_task_exec FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id),
    CONSTRAINT ck_document_processing_task_stage
        CHECK (stage IN ('SCAN','PARSE','CLEAN','CHUNK','EMBED','BUILD','DONE')),
    CONSTRAINT ck_document_processing_task_attempt CHECK (attempt >= 1)
);

CREATE INDEX ix_document_processing_task_status
    ON document_processing_task (tenant_id, status, updated_at);
```

**约束**：
- `stage`/`attempt`/`error` 三字段是 `RAG与文档处理设计` L11「文档处理步骤保存 stage/attempt/error，不用 100% 上传进度代表 READY」的落点。
- `platform_doc_version_id` **弱引用**，不建跨库外键。
- 按 `commandId` 幂等（`ARCH-012` §14.4）。

### 17.2 retrieval_record

**职责**：一次检索的完整记录，含运行参数快照、证据引用与耗时。

> **`DEC-RAG-001` 裁定要点**：① P0 **不建** `retrieval_profile*` 表，参数快照存本表 `profile`；③ `execution_id` **可空**（独立检索合法）；⑤ 需维护 Generation 投影状态。

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键（`retrievalRunId`） |
| `tenant_id` | BIGINT | 是 | 租户 ID |
| `execution_id` | BIGINT | **否** | **可空**：独立检索为 NULL |
| `platform_kb_id` | BIGINT | 是 | KB 弱引用 |
| `generation` | VARCHAR(64) | 是 | 使用的 Generation |
| `profile` | JSONB | 是 | **Retrieval Profile 运行时参数快照**（TopK/阈值/策略） |
| `query_hash` | CHAR(64) | 是 | 查询摘要（不存原文全文） |
| `filter_summary` | JSONB | 否 | 应用的过滤条件摘要 |
| `evidence_ids` | JSONB | 否 | Evidence Map 引用 |
| `context_ref` | VARCHAR(500) | 否 | Context 受限引用 |
| `timings` | JSONB | 否 | 阶段耗时 |
| `created_at` / `updated_at` | TIMESTAMPTZ | 是 | 审计时间 |
| `row_version` | BIGINT | 是 | 乐观锁 |

```sql
CREATE TABLE retrieval_record (
    id             BIGSERIAL    PRIMARY KEY,
    tenant_id      BIGINT       NOT NULL,
    execution_id   BIGINT,
    platform_kb_id BIGINT       NOT NULL,
    generation     VARCHAR(64)  NOT NULL,
    profile        JSONB        NOT NULL,
    query_hash     CHAR(64)     NOT NULL,
    filter_summary JSONB,
    evidence_ids   JSONB,
    context_ref    VARCHAR(500),
    timings        JSONB,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version    BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_retrieval_record_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_retrieval_record_exec FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id),
    CONSTRAINT ck_retrieval_record_generation CHECK (length(generation) > 0),

    CONSTRAINT ck_retrieval_record_query_hash
        CHECK (query_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX ix_retrieval_record_kb ON retrieval_record (tenant_id, platform_kb_id, created_at DESC);
CREATE INDEX ix_retrieval_record_exec ON retrieval_record (tenant_id, execution_id);
```

**三个必须遵守的点**：
1. **`execution_id` 可空** —— 独立检索不创建 Platform Task（`DEC-RAG-001` ③）。
2. **`profile` 是查询参数快照，不是 Embedding Profile** —— 与 `embedding_record.profile_hash`、`ai_knowledge_base.profile_version` 三者不可互换（`数据字典` §4.2）。
3. **`query_hash` 而非原文** —— 避免把用户查询全文长期留存（`ARCH-009` §6.4）。
