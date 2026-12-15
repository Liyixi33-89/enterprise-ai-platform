# ARCH-012：文件与对象存储架构设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-012** |
| 文档版本 | **V1.0-DRAFT** |
| 所属阶段 | **第二阶段：系统架构设计** |
| 架构基线 | V2.0-DUAL |
| 文档状态 | 待架构评审 |
| 上游文档 | ARCH-001、ARCH-002、ARCH-003、ARCH-005、ARCH-007、ARCH-009、ARCH-010、ARCH-011 |
| **真源依赖** | **`总体架构`（上层约束）、`Java-Python职责边界`（双后端唯一真源）、`PRD-04`（知识库/文档管理需求）、`RAG与文档处理设计`（处理 Pipeline 基线）、`数据字典`（`ai_document`/`ai_document_version`/`document_chunk`/`embedding_record`/`ai_evaluation_dataset`）、`部署架构`（MinIO 隔离与备份）、`ARCH-007` §6（文件存储安全约束）、`ADR-203`（双库隔离）、`ADR-208`（Outbox/Inbox）、`SPEC-STATE-001`（状态机拼写）** |
| 关联产品需求 | 知识库管理、文档管理、文档处理、RAG 检索、评估数据集、数据生命周期与删除（PRD-04、PRD-05、PRD-11、PRD-17） |
| 建立日期 | 2026-12-15 |

> ### ⚠️ 编号说明（本轮已回退）
>
> 前一轮曾将 **ARCH-012 用于「身份认证、授权模型与 Delegation」**。经用户裁定 **以 `ARCH-006` 为准**，该文件已删除，ARCH-012 归还给 `总体架构` §14 原规划的**文件与对象存储**。
>
> | 编号 | 当前生效 | 说明 |
> |---|---|---|
> | ARCH-011 | API 契约、内部服务通信与接口治理 | 不变 |
> | **ARCH-012** | **文件与对象存储**（本文） | **回退复位** |
> | ARCH-013 | 配置版本与运行 Manifest 架构 | 待编写 |
>
> **身份授权主题的唯一纵向真源仍为 `ARCH-006` + `AUTH-SPEC-001` + `ADR-206`**，不再另立文档。已登记 `DEP-ARCH-041`、`DEP-ARCH-042`。

> ### 本文定位（必读）
>
> **本文不是文件上传流程、文档处理 Pipeline 或对象存储安全的第二次定义。**
>
> | 已有真源 | 覆盖内容 |
> |---|---|
> | **`ARCH-007` §6** | **文件存储安全约束**（下载短期授权、上传 10 条校验、临时文件、存储型 XSS） |
> | **`Java-Python职责边界`** | **KB/Document 归属、版本指针、删除先撤权与 ACK** |
> | **`PRD-04`** | **上传格式、OCR 优先级、文档状态、Generation 九态、删除 10 步** |
> | **`RAG与文档处理设计`** | **处理 Pipeline、20MiB 初值、扫描 fail-closed、解析器隔离** |
> | **`数据字典`** | **`ai_document_version` 字段、`document_chunk`/`embedding_record`、`sample_object_ref`** |
> | **`部署架构`** | **MinIO 独立 namespace 与最小账号、备份范围** |
> | **`ADR-203`** | **双库隔离（Java 不读 `ai_engine_db`、Python 不写 `platform_db`）** |
>
> **本文职责**：把上述约束**收敛成一套完整的对象存储架构**，并补足此前无归属的内容——**Bucket/Prefix 组织、Object Key 命名空间、上传会话状态机、DocumentVersion 与对象绑定、处理产物归属、预签名 URL 治理、孤儿对象清理、对象与数据库最终一致性对账**。
>
> **凡与上述真源冲突，以真源为准。**

> ### V1.0 修正了 4 处问题
>
> 用户稿存在**虚构文档引用**、**P0 格式清单与 `PRD-04` 冲突**、**自造 `DELETE_FAILED` 状态**、**OCR 优先级既有冲突未登记**。详见 §27。

---

# 1. 文档目标

本文档定义 Enterprise AI Agent / RAG Platform 的文件管理与对象存储架构。

平台涉及多种文件和对象：

- 用户上传的原始文档。
- DocumentVersion 对应的原始文件。
- 文档扫描与解析产物。
- 文档清洗和切分产物。
- Chunk 与索引构建相关中间文件。
- Evaluation Dataset 样本文件。
- Agent、Workflow 执行过程中产生的文件。
- 对话附件与其他业务对象。
- 数据导出与临时处理文件。

这些对象具有不同的所有权、权限、生命周期和存储要求，不能使用一个没有区分的公共文件目录管理。

本文档重点解决：

1. Java 与 Python 分别管理哪些对象？
2. MinIO 如何支持多租户对象隔离？
3. 对象 Bucket、Prefix 和 Object Key 如何设计？
4. 用户上传文件如何完成授权、校验和入库？
5. DocumentVersion 如何绑定原始文件？
6. Python 如何安全读取原始文件并写入处理产物？
7. 预签名 URL 如何控制权限和有效期？
8. 文件扫描、解析和解压如何防止恶意文件？
9. 原始文件、处理产物、向量和 Checkpoint 如何区分？
10. 文件删除如何与 Java 授权、Python 清理和 ACK 协调？
11. 如何处理上传失败、孤儿对象、部分处理和存储故障？
12. 如何备份、恢复和验证对象数据？

# 2. 架构基线与设计原则

## 2.1 原始项目架构依据

本设计以项目现有架构文件为依据（**路径已核对为仓库真实存在**）：

| 原始文件 | 已有约束 | 本文落实内容 |
|---|---|---|
| **`02-系统架构/总体架构.md`** | Java 管理中心、Python 执行中心；MinIO 租户对象空间；服务使用独立最小权限 | 对象归属、访问边界、存储隔离 |
| **`02-系统架构/Java-Python职责边界.md`** | Java 管理 KB/Document 元数据、ACL、对象归属、生命周期和版本指针 | 文件授权、DocumentVersion、删除控制 |
| **`01-产品需求/PRD-04-知识库与文档管理需求.md`** | 上传格式与 OCR 优先级、文档/Generation 状态、删除 10 步、Active Generation 指针 | 上传契约、状态机引用、删除范围 |
| **`05-Python-AI架构/RAG与文档处理设计.md`** | Java 授权上传，Python 扫描、解析、切分、Embedding、索引 | 上传与处理 Pipeline |
| **`06-数据库设计/数据字典.md`** | `ai_document_version.object_key/sha256/file_size/mime`；Engine 侧保存处理产物引用 | 对象与数据库实体关系 |
| **`11-部署运维/部署架构.md`** | MinIO 独立 Namespace 与最小账号；备份与恢复 | 部署、权限、灾备 |
| **`02-系统架构/ARCH-007` §6** | 文件下载短期授权、上传 10 条校验、临时文件隔离、存储型 XSS | 安全约束来源（本文不重述） |

> ⚠️ 用户稿引用的 `02-系统架构/系统架构设计.md` **在仓库中不存在**，已更正为 `02-系统架构/总体架构.md`。详见 §27.1。

以上文件是本设计的项目依据。本文不会把尚未确定的 Bucket 策略、加密方式、对象锁或具体部署拓扑伪装成已经冻结的技术决策。

## 2.2 核心架构原则

**原则一：Java 管理对象归属，Python 管理处理执行。**

Java 负责原始文件的业务归属、授权、元数据和生命周期；Python 负责文档处理、索引构建和处理产物。

**原则二：对象存储共享基础设施，不共享无限制权限。**

Java 和 Python 可以访问同一 MinIO 集群，但必须使用独立身份、独立凭证和最小权限策略（真源：`部署架构` 「Redis / MinIO / RocketMQ 独立 namespace 与最小账号」）。

**原则三：对象 Key 不等于访问权限。**

知道 `object_key` 不意味着可以读取对象。任何读取都必须经过可信授权流程（真源：`ARCH-007` §6.2「文件存储路径不能作为唯一安全边界」）。

**原则四：DocumentVersion 与 IndexGeneration 分离。**

DocumentVersion 表示原始文档内容版本；IndexGeneration 表示特定 Embedding Profile、切片策略和索引内容的构建版本。不能使用一个版本号同时表达两种不同生命周期。

**原则五：先撤权，再清理。**

文档删除时，Java 必须首先阻止资源继续被授权访问；Python 再异步清理对象、Chunk、Embedding 和相关产物（真源：`Java-Python职责边界`「Java 文档 DELETING 立即阻止授权/检索可见集合」）。

**原则六：对象存储与关系数据库之间没有天然分布式事务。**

必须通过状态机、幂等命令、校验和、Outbox/Inbox、对账和孤儿对象清理保证最终一致性（真源：`ADR-208`）。

**原则七：安全扫描失败必须 Fail Closed。**

扫描服务不可用、扫描结果未知或文件格式校验失败时，不得将文件标记为可处理或可检索（真源：`RAG与文档处理设计`「扫描服务不可用 fail-closed」）。

# 3. 总体架构

## 3.1 逻辑架构

```
                    React 用户工作区
                          |
                上传申请 / 查询状态
                          |
                          v
                   Java Platform
                    |          |
              授权与对象操作   platform_db
                    |          |
                    v          |
              MinIO 对象存储   |
                    ^          |
        读取授权原文件 |  写入处理产物
                    |          |
                    +----------+
                          |
                   Python AI Engine
                          |          |
                    ai_engine_db    |
                          |          |
                     MQ Outbox / Inbox
                          |
         处理结果 / 删除 ACK 回 Java
```

## 3.2 访问边界

| 主体 | 原始文件 | 处理产物 | 业务元数据 | 向量索引 |
|---|---|---|---|---|
| React | 受控上传/下载 | 受授权下载 | Java API | 不直接访问 |
| Java Platform | 管理归属、授权和生命周期 | 管理业务引用与访问授权 | `platform_db` | 不直接访问 |
| Python AI Engine | 受限读取 | 创建、读取、清理 | 通过 Java API 获取授权上下文 | `ai_engine_db` |
| MinIO | 实际保存对象 | 实际保存对象 | 不作为业务真源 | 不负责向量检索 |

Java 与 Python 均不得通过对象存储中的文件内容推导用户授权。对象存储只负责保存和提供受控对象访问能力。

## 3.3 存储数据分类

| 对象类别 | 示例 | 主要管理方 |
|---|---|---|
| 原始业务文件 | PDF、DOCX、DOC、TXT、Markdown、HTML、CSV | Java |
| 文档处理产物 | 清洗文本、解析结果、切片中间文件 | Python |
| 索引构建产物 | 索引清单、构建校验文件 | Python |
| 评估样本 | Evaluation Dataset 文件 | Java 管理元数据，Python 执行读取 |
| 执行产物 | Tool 输出文件、Workflow 文件 | 按业务对象归属确定 |
| 临时文件 | 上传暂存、解析临时文件 | 创建方负责清理 |
| 备份对象 | 原始文件和必要处理数据备份 | 运维存储策略 |

> 格式清单真源为 `PRD-04` §6.1（`PDF / DOCX / DOC / TXT / Markdown / HTML / CSV`），扩展格式见 §10.3。

Chunk、Embedding 和 Execution Checkpoint 的主要持久化位置由各自的数据模型决定，不因为它们与文档处理有关就一律存入 MinIO。

# 4. 对象存储总体设计

## 4.1 MinIO 定位

MinIO 是平台对象存储基础设施。它**不负责**：用户身份管理、租户业务授权、DocumentVersion 版本管理、Knowledge Base ACL、文档处理状态机、IndexGeneration 激活决策、Run 执行状态、业务删除审批。

这些业务职责分别由 Java 和 Python 按既定边界承担。

## 4.2 Bucket 与 Prefix 隔离

对象存储必须实现至少以下逻辑隔离：

1. 环境隔离。
2. 服务身份隔离。
3. 对象类别隔离。
4. 租户隔离。
5. 原始文件与处理产物隔离。
6. 临时数据与正式数据隔离。

候选组织方式：

**方案 A：按数据类别划分 Bucket，租户使用 Prefix。**

```
platform-raw/
  tenant/{tenantId}/...

engine-artifacts/
  tenant/{tenantId}/...

evaluation-datasets/
  tenant/{tenantId}/...

temporary-objects/
  tenant/{tenantId}/...
```

**方案 B：按租户和数据类别组合划分 Bucket。**

```
tenant-{tenantId}-raw/
tenant-{tenantId}-artifacts/
tenant-{tenantId}-evaluation/
```

方案 A 更便于集中管理 Bucket 和生命周期规则；方案 B 更容易按租户实施独立 Bucket 策略，但会增加 Bucket 数量及管理复杂度。

**当前建议：优先评估按数据类别划分 Bucket、租户使用 Prefix 的方式。**

但最终方案必须结合 MinIO 版本、Bucket Policy、租户数量、配额管理和部署规模，通过 `STORAGE-DEC-001` 冻结。

不得在技术决策冻结前将其中一种方案写成已确定事实。

## 4.3 环境隔离

开发、测试、预发布和生产环境必须具有独立的对象访问边界。至少保证：

- 不同环境使用独立 Bucket 或独立存储 Namespace。
- 不同环境使用独立服务凭证。
- 测试凭证不能读取生产对象。
- 开发环境不能通过配置误连生产对象存储。
- 备份访问凭证与业务访问凭证分离。

生产环境不得使用默认匿名访问策略。

> 真源：`ARCH-010` §6.2 环境隔离矩阵；`部署架构`。

## 4.4 对象命名空间

对象 Key 由服务端生成。建议逻辑格式：

```
{environment}/{object-domain}/tenant/{tenant-id}/{object-id}/{version-or-generation}/{artifact-type}/{object-name}
```

例如：

```
prod/raw/tenant/10001/document/90001/version/3/source.pdf

prod/engine/tenant/10001/document/90001/version/3/parse/content.json

prod/engine/tenant/10001/kb/70001/generation/12/manifest.json
```

以上仅用于说明命名空间，不构成固定 Bucket 名、数据库 ID 格式或物理路径要求。

## 4.5 Object Key 安全约束

Object Key 必须：

- 由服务端生成。
- 具有足够的不可预测性。
- 不包含用户原始文件名作为唯一标识。
- 不允许客户端自行指定任意目标 Key。
- 不允许客户端通过 `../` 等路径操作改变存储位置。
- 不包含 API Key、密码或其他秘密。
- 不作为公开下载地址。
- 不允许通过简单拼接形成跨租户访问路径。

用户原始文件名作为业务元数据单独保存。

> 真源：`ARCH-007` §6.2「禁止通过猜测对象存储路径或文件名访问其他租户数据」。

# 5. 原始文件与处理产物的归属

## 5.1 原始文件

原始文件由 Java Platform 管理其业务归属。Java 负责：上传授权、Tenant 归属、Knowledge Base 归属、Document 归属、DocumentVersion 创建、原始对象 Key 记录、SHA-256 校验值记录、文件大小和 MIME 元数据、下载授权、删除与保留策略。

Java 不负责执行实际的文档解析、切分或 Embedding。

## 5.2 处理产物

Python AI Engine 负责生成和管理执行侧处理产物，例如：文档扫描结果、解析结果、清洗文本、中间处理清单、处理阶段校验文件、Generation 构建产物、其他需要对象存储的执行产物。

处理产物必须绑定：

- `tenant_id`
- `platform_document_id`
- `platform_document_version_id`
- `generation_id`（适用时）
- `execution_id`（适用时）
- `artifact_type`
- `content_hash`
- `created_at`

其中跨服务业务 ID 在 Python 数据库中属于受协议约束的**弱引用**，不建立跨库外键（真源：`数据字典`「Java ID 弱引用」）。

## 5.3 原始文件不可被处理流程覆盖

Python 不得直接覆盖 Java 管理的原始文件。处理、清洗、OCR 和格式转换都必须产生独立处理产物。

原始文件作为证据来源保留其内容摘要和版本绑定关系。

## 5.4 处理产物可重建性

| 类型 | 是否可重建 | 主要恢复依据 |
|---|---|---|
| 原始文件 | 不可简单重建 | 原始对象备份 |
| 解析结果 | 通常可重建 | 原始文件与解析器版本 |
| 清洗结果 | 通常可重建 | 原始文件与处理配置 |
| Chunk | 可重建 | DocumentVersion、切片策略 |
| Embedding | 可重建 | Chunk、模型版本、Profile |
| IndexGeneration | 可重建 | 固定输入版本与构建配置 |
| Checkpoint | 视业务而定 | 执行状态和持久化策略 |
| 临时文件 | 通常可删除 | 无长期恢复要求 |

可重建不代表可以不考虑恢复时间、计算成本或原始文件备份（真源：`部署架构`「向量可重建不代表原文/记忆可不备份」）。

# 6. DocumentVersion 与对象绑定

## 6.1 实体关系

```
KNOWLEDGE_BASE 1 --- n DOCUMENT          (ai_knowledge_base / ai_document)
DOCUMENT       1 --- n DOCUMENT_VERSION  (ai_document_version)
DOCUMENT_VERSION 1 --- 1 RAW_OBJECT      (object_key 引用，非外键)
DOCUMENT_VERSION 1 --- n PROCESSING_TASK (document_processing_task)
DOCUMENT_VERSION n --- n INDEX_GENERATION (经 generation_id 参与构建)
INDEX_GENERATION 1 --- n DOCUMENT_CHUNK  (document_chunk)
DOCUMENT_CHUNK   1 --- n EMBEDDING_RECORD(embedding_record)
```

说明：

- Document 属于 Knowledge Base（`ai_document.kb_id` 单值 → 文档只属于一个 KB）。
- DocumentVersion 表示不可变的原始文件内容版本。
- Raw Object 保存对应的原始文件字节（`object_key`，不建外键）。
- Processing Task 负责处理某个明确版本。
- IndexGeneration 表示索引构建版本。
- Chunk 和 Embedding 属于 Python 执行与索引域。

> 实体与字段真源：`数据字典` §2、`ER图`。本文不重复 DDL。

## 6.2 DocumentVersion 关键字段

与现有数据字典保持一致（`数据字典` §2 原文）：

| 字段 | 含义 | 约束 |
|---|---|---|
| `document_id` | 所属 Document | ref `ai_document` |
| `version` | 文档版本号 | UK(tenant, document, version)，同一 Document 内递增 |
| `object_key` | 原始文件对象 Key | 不公开 |
| `sha256` | 原始文件摘要 | 完成上传后验证 |
| `file_size` | 文件字节数 | 必须非负且满足限制 |
| `mime` | 校验后的 MIME | 不能仅信任客户端声明 |
| `status` | 版本处理状态 | 按状态机转换 |

> ⚠️ **字段真源以 `数据字典` 为准**。用户稿中 `id`/`tenant_id` 等字段及 `original_filename`/`detected_mime`/`storage_provider`/`object_etag`/`uploaded_at`/`verified_at`/`scan_status`/`retention_until`/`row_version` 等扩展字段，**须经 DB 详细设计评审后进入正式 DDL**——本文不声称其已存在。`tenant_id` 属全表通用列（`数据字典` 租户列约定），非本文新增。

## 6.3 不可变性

DocumentVersion 一旦进入可处理状态，其原始内容必须不可被静默替换。

若用户上传了新的文件内容：

1. 创建新的 DocumentVersion。
2. 创建新的原始对象。
3. 计算新的 SHA-256。
4. 完成安全扫描和内容验证。
5. 创建新的处理任务。
6. 新版本完成处理后再按业务规则更新有效版本指针（`ai_document.active_version_id`）。

不得通过覆盖原有 Object Key 来制造一个看似相同版本的不同文件。

> 真源：`PRD-04` §6.3「更新文档时必须创建新的 Document Version」+「新版本处理成功之前，不能默认删除当前生产版本的检索能力」。

## 6.4 DocumentVersion 与 Generation

```
Document
  |
  +-- DocumentVersion 1
  |      |
  |      +-- Generation 1
  |      +-- Generation 2
  |
  +-- DocumentVersion 2
         |
         +-- Generation 3
```

具体 Generation 是否覆盖多个 DocumentVersion，取决于 KB 级索引构建策略。

必须保证：

- DocumentVersion 不能代替 Generation。
- Generation 必须绑定固定 Embedding Profile（`embedding_record.profile_hash` = 构建配置指纹，与 `retrieval_record.profile` = 查询参数**不同**，见 `数据字典` §「易混字段」）。
- Generation 不能混用不同向量维度。
- **只有 READY 且经过 Java 激活的 Generation 才能参与检索**。
- 文档删除或 ACL 撤销不能因为旧 Generation 仍然存在而恢复访问权限。

> Generation 九态真源：`PRD-04` §9.4 + `SPEC-STATE-001` §4.1 第 11 项。

# 7. 文件上传架构

## 7.1 上传总体流程

```
React                    Java Platform           platform_db / MinIO / MQ
  |                            |                          |
  |-- 1. 请求上传授权 -------->|                          |
  |                            |-- 2. 校验用户/租户/KB权限 ->|
  |                            |-- 3. 创建上传会话 -------->|
  |                            |-- 4. 生成受限上传授权 ---->|
  |<-- 5. 返回上传参数 --------|                          |
  |-- 6. 直传对象 ------------|-----------------------> MinIO
  |-- 7. 确认上传完成 -------->|                          |
  |                            |-- 8. 校验对象存在/大小/摘要 |
  |                            |-- 9. 创建DV + 写 Outbox -->|
  |                            |-- 10. 事务提交 ---------->|
  |                            |-- 11. 投递处理命令 ------>| MQ
                                                          |
                                          Python 消费后向 Java 请求受限读取授权
                                                          |
                                          Python 读取对象 → 扫描 → 解析 → 切分 → Embedding
```

## 7.2 上传申请

React 请求 Java 创建上传会话。Java 必须验证：

- 用户身份。
- Tenant 成员关系。
- Knowledge Base 是否存在。
- Knowledge Base 是否属于当前 Tenant。
- 用户是否具有上传权限（`document:upload`，`PRD-04` §4）。
- Tenant 是否允许继续上传。
- 文件数量和容量配额。
- 单文件大小上限。
- 文件类型策略。
- 上传会话有效期。

客户端不能直接创建 DocumentVersion 或自行决定 Object Key。

> 真源：`PRD-04` §6.1 上传要求 9 条 + `ARCH-007` §6.4 上传 10 条校验。

## 7.3 上传会话

上传会话用于解决对象存储上传与数据库事务无法原子提交的问题。建议逻辑字段：

- `upload_session_id`
- `tenant_id`
- `user_id`
- `knowledge_base_id`
- `object_key`
- `expected_size`
- `expected_sha256`（可选，必须视为待验证输入）
- `declared_filename`
- `declared_mime`
- `status`
- `expires_at`
- `created_at`

上传会话属于 Java 管理数据。

## 7.4 上传状态机

```
CREATED → AUTHORIZED → UPLOADING → UPLOADED → VERIFYING
                                                  |
                                    +-------------+-------------+
                                    |                           |
                                REJECTED                    VERIFIED
                                                                  |
                                                            COMMITTED → PROCESSING
```

异常状态：`EXPIRED`、`ABORTED`、`FAILED`。

| 状态 | 含义 |
|---|---|
| `CREATED` | 已创建上传会话 |
| `AUTHORIZED` | 已完成上传授权 |
| `UPLOADING` | 正在上传 |
| `UPLOADED` | 对象存储报告上传完成 |
| `VERIFYING` | Java 正在校验对象 |
| `VERIFIED` | 对象校验通过 |
| `COMMITTED` | DocumentVersion 已提交 |
| `PROCESSING` | 已进入 Python 处理流程 |
| `REJECTED` | 文件校验或安全检查拒绝 |
| `EXPIRED` | 上传会话过期 |
| `ABORTED` | 上传被取消 |
| `FAILED` | 上传或确认流程失败 |

> ⚠️ **本状态机为本文首定义**（上传会话是 ARCH-012 引入的实体，此前无真源），尚未登记 `SPEC-STATE-001` §4.1 总表。**已登记待办**，见 §27.3。状态转换必须经过服务端校验，客户端不能自行修改。

## 7.5 上传完成校验

Java 不得仅根据客户端的「上传成功」消息创建可处理 DocumentVersion。至少验证：

1. 对象存在。
2. 对象位于本次上传会话绑定的 Key。
3. 实际文件大小满足限制。
4. SHA-256 与实际内容一致。
5. 文件类型检测结果符合策略。
6. 上传会话尚未过期。
7. Tenant 和 KB 状态仍允许上传。
8. 对象没有被替换或绑定到其他上传会话。

**如果存储服务返回的 ETag 不能保证等于完整文件 SHA-256，不得把 ETag 直接当作 SHA-256**（Multipart Upload 的 ETag 通常不是整体内容摘要）。

## 7.6 上传与数据库提交一致性

MinIO 上传成功与 Java 数据库事务提交不是一个原子事务。因此：

- 上传成功、数据库提交失败：产生待清理对象。
- 数据库提交成功、MQ 投递失败：通过 Outbox 重试投递。
- 对象校验失败：上传对象进入拒绝或清理流程。
- 用户取消上传：会话终止并清理未完成对象。

不得因为某一步失败就直接认为整个上传事务已经回滚。

# 8. 预签名 URL 与对象访问授权

## 8.1 基本原则

预签名 URL 是具有时效性的访问能力，不是普通对象 URL。任何预签名 URL 都必须绑定：明确对象、明确操作类型、明确有效期、明确允许的 HTTP 方法、必要的上传内容限制、必要的响应头约束。

不得生成不受限制的长期下载链接。

> 真源：`ARCH-007` §6.3「短期下载地址必须：具有明确有效期 / 绑定具体文件对象 / 不允许访问其他对象 / 不允许通过修改路径扩大权限 / 避免写入公开日志 / 到期后不可继续访问」。

## 8.2 上传预签名 URL

Java 完成授权后，才可以生成受限上传 URL。应限制：

- 单一 Object Key。
- 指定 HTTP Method。
- 有效期。
- 最大文件大小（存储端能力支持时）。
- 必要的 Content-Type。
- 必要的校验请求头。
- 不允许任意更改对象 Key。

如果底层存储接口无法完整强制某项约束，必须由 Java 上传确认流程再次验证，不能把客户端请求头当作最终可信事实。

## 8.3 下载预签名 URL

下载流程：

1. 用户请求下载。
2. Java 验证当前用户身份。
3. Java 检查 Tenant、Document、DocumentVersion ACL。
4. Java 检查文档状态和保留策略。
5. Java 为指定对象生成短期下载授权。
6. React 使用该授权访问对象。
7. 访问结果根据审计策略记录。

删除、撤权或资源状态变化后，已签发 URL 仍可能在其剩余有效期内可用。因此必须通过较短有效期控制暴露窗口，并对高敏感文件评估 Java 代理下载方案（`STORAGE-DEC-003`）。

## 8.4 不允许的访问方式

禁止：

- 永久公开 Bucket / Object。
- 将 MinIO 管理凭证交给浏览器。
- 将 Python 服务凭证交给浏览器。
- 允许用户任意拼接 Object Key。
- 在 URL 中暴露长期认证凭证。
- 将预签名 URL 写入长期审计日志。
- 通过 SSE 推送可长期使用的对象访问凭证。

## 8.5 预签名 URL 泄漏防护

- 日志中必须脱敏。
- Trace 中不得记录完整 URL。
- 前端错误上报不得上传完整 URL。
- URL 有效期应尽可能短。
- 不得将 URL 存入长期 Conversation Memory。
- 不得将 URL 作为可复用 Tool 参数持久化。

> 真源：`ARCH-009` §6.4 敏感数据清单。

# 9. Python 原始文件读取与产物写入

## 9.1 原始文件读取

Python 不得根据客户端提供的 `object_key` 直接读取任意对象。目标流程：

1. Python 接收 Java 发出的处理命令。
2. 验证命令来源、Tenant、DocumentVersion 和命令 ID。
3. 根据既定协议向 Java 请求该 DocumentVersion 的读取授权。
4. Java 检查文档状态、ACL、版本和租户。
5. Java 返回受限读取能力或短期访问授权。
6. Python 读取对象并验证 SHA-256。
7. Python 开始扫描和处理。

授权应绑定具体 DocumentVersion 和对象，不得授予整个租户 Bucket 的无边界读取能力。

## 9.2 处理产物写入

Python 生成处理产物时：

- 使用 Python 专用对象存储身份。
- 写入其被授权的 Engine 产物命名空间。
- Object Key 由 Python 服务端生成。
- 对象绑定 Tenant、DocumentVersion、Generation 或 Execution。
- 保存内容摘要和产物类型。
- 不得覆盖原始文件。
- 不得写入 Java 管理的原始对象命名空间。

## 9.3 处理产物引用

Python 将产物引用保存在 `ai_engine_db`。Java 需要访问相关产物时，通过受控内部 API 请求访问授权。

**Java 不直接读取 Python 数据库**（真源：`ADR-203`）。

## 9.4 对象访问授权与 Delegation

文件访问必须遵循 `ARCH-011` 与 `ARCH-006` 的约束：服务身份认证、Run 或处理任务绑定、Tenant 绑定、DocumentVersion 绑定、操作范围绑定、有效期限制、必要时重新检查当前 ACL。

**不能因为 Python 已获得某个 Run 的 Delegation，就默认其可以读取该租户所有文档。**

# 10. 文件安全扫描与内容验证

## 10.1 安全扫描阶段

```
Object Uploaded → Metadata Validation → MIME Detection → Malware Scanning
   → Archive / Structure Validation → Parser Isolation → Content Extraction
   → Processing Accepted
```

## 10.2 文件类型校验

不能只依赖文件扩展名、浏览器 MIME 或客户端声明的 Content-Type。需要结合：文件魔数、实际文件结构、扫描服务结果、对应解析器支持范围。

不支持的文件格式必须拒绝或进入明确的人工处理流程。

> 真源：`PRD-04` §6.1「不得仅根据文件扩展名判断真实文件类型」。

## 10.3 初始文件大小与处理限制

真源：`RAG与文档处理设计` §「处理基线」+ `PRD-04` §6.1。

| 限制项 | 初始值或策略 | 真源 |
|---|---|---|
| 单文件大小 | **20 MiB** | `RAG与文档处理设计` |
| 首期支持格式 | **PDF / DOCX / DOC / TXT / Markdown / HTML / CSV** | **`PRD-04` §6.1** |
| 扩展支持（P1） | XLSX / PPTX / 图片 OCR / 扫描版 PDF OCR | `PRD-04` §6.1 |
| 表格结构 OCR | P2 | `PRD-04` §6.1 |
| 无文本扫描 PDF | 返回 `OCR_REQUIRED` | `RAG与文档处理设计` / `ARCH-003` |
| 页数 | 必须限制 | 同左 |
| 解压比 | 必须限制 | 同左 |
| 解压条目数 | 必须限制 | 同左 |
| 处理 Deadline | 必须限制 | 同左 |
| 扫描服务不可用 | Fail Closed | 同左 |

> ⚠️ **格式清单修正**：用户稿写「P0 格式：PDF、DOCX、TXT、Markdown」，与 `PRD-04` §6.1 的**首期支持格式（含 DOC / HTML / CSV）**不一致。本文按 `PRD-04` 更正。另 OCR 优先级在 `PRD-04`（P1）与 `RAG与文档处理设计`（P2）之间存在既有冲突，见 §27.4。

20 MiB 是当前项目原始文档中的初始值，不代表所有文件类别、租户等级和未来产品版本都必须永久使用同一个限制。最终限制应通过 PRD 配额和安全验收统一确定。

## 10.4 恶意文件防护

必须防范：恶意软件、Zip Bomb、解压路径穿越、超大压缩包、超多文件条目、嵌套压缩文件、XML External Entity、宏和外部链接、解析器漏洞利用、畸形 PDF、文件名欺骗、MIME 伪造。

> 真源：`ARCH-007` §6.4 第 6-8 条；`ARCH-008`（Sandbox/SSRF）。

## 10.5 解析器隔离

Python 文档解析任务必须具有独立资源限制：CPU 限制、内存限制、临时磁盘限制、最大文件句柄、最大进程数、处理 Deadline、网络出口限制。

解析器不得直接访问任意外网，不得允许执行文件中的宏、脚本或外部实体。

> 真源：`RAG与文档处理设计`「解析器禁止外网/宏/外部实体、独立 CPU/内存/临时空间限额」。

## 10.6 安全失败状态

安全扫描或结构验证失败时：

- 不进入 Chunk 构建。
- 不生成可检索 Generation。
- 不允许 RAG 检索。
- 保存必要的脱敏失败原因。
- 根据保留策略隔离或删除原始对象。
- 记录审计事件。

**扫描结果未知不得视为扫描通过。**

# 11. 文档处理产物与索引存储

## 11.1 文档处理 Pipeline

```
Java Upload Authorization → Raw Object Storage → DocumentVersion Commit
   → Outbox Processing Command → Python Object Read → Security Scan
   → Parsing → Cleaning → Chunking → Embedding → Generation Build
   → Generation Validation → Python READY Event → Java Activation Decision
   → Python Retrieval Projection
```

> 真源：`PRD-04` §9.5 Generation 切换 7 项前置 + `Java-Python职责边界` §5。

## 11.2 产物类型

| 产物 | 主要内容 | 建议存储位置 |
|---|---|---|
| Scan Report | 扫描状态与摘要 | Engine DB，必要时对象存储 |
| Parse Result | 解析结构和原文定位 | Engine DB 或 Engine 对象存储 |
| Cleaned Content | 清洗后的文本 | 按容量和恢复要求决定 |
| Chunk | 文本块及 Locator | `ai_engine_db`（`document_chunk`） |
| Embedding | 向量与 Profile | `ai_engine_db` + pgvector（`embedding_record`） |
| Generation Manifest | 构建版本、Hash、统计 | Engine DB，必要时对象存储 |
| Temporary Artifact | 临时处理文件 | 临时对象命名空间 |

不能因为对象存储可以存放 JSON，就把所有业务记录都改为 JSON 文件。结构化、高频查询和强约束的数据应优先放在数据库。

## 11.3 Chunk 与 Embedding

现有数据字典已经规定（`数据字典` §2）：

- `document_chunk` 保存 `platform_kb_id`、`platform_doc_version_id`、`generation_id`、`chunk_key`、`text`、`locator`、`acl_projection`。
- `embedding_record` 保存 `chunk_id`、`profile_hash`、`generation_id`、`dimensions`、`metric` 和向量。

因此：

- Chunk 不应默认转成一个独立 MinIO 文件。
- Embedding 不应默认导出为对象文件作为在线检索真源。
- MinIO 可以保存离线导出、备份或大型中间产物。
- 在线检索依然以 `ai_engine_db` 的数据模型和 pgvector 为准。

## 11.4 Generation Manifest

Generation Manifest 至少需要绑定：Tenant、Knowledge Base、Generation ID、DocumentVersion 集合、Embedding Profile Hash、Chunk Policy Hash、Chunk 数量、向量数量、内容摘要、构建版本、校验结果、创建时间。

Java 只有在 Python 报告 READY 且完成相应校验后，才决定激活 Generation（`PRD-04` §9.5）。

**对象存储中存在 Manifest 文件，不等于 Generation 已经 READY 或已被激活。**

# 12. Evaluation Dataset 与其他业务文件

## 12.1 Evaluation Dataset

Evaluation Dataset 由 Java 管理：Dataset 元数据、Tenant 归属、版本、ACL、样本访问策略、脱敏策略、数据集 Hash、生命周期。

Python 负责读取授权样本并执行 Evaluation。

现有数据字典中：`ai_evaluation_dataset.sample_object_ref` 用于引用样本对象，不意味着 Java 必须保存全部样本内容（`数据字典` §2「样本对象受限读取、脱敏与不可变版本」）。

## 12.2 Agent 与 Workflow 文件

Agent 或 Workflow 运行产生的文件必须绑定：Tenant、Run、Execution、Tool 或 Workflow 来源、文件类型、对象归属、生命周期策略。

禁止将所有执行文件无差别写入 Document 原始文件命名空间。

## 12.3 Conversation 附件

Conversation 附件必须遵循：

- 会话所有权由 Java 管理。
- 内容访问按会话 ACL 授权。
- 文件对象与消息或附件记录绑定。
- 删除会话时按照数据生命周期策略清理关联附件。
- 不允许仅凭 `conversation_id` 读取文件。

## 12.4 临时文件

临时文件必须设置：创建者、所属 Tenant、关联任务、创建时间、过期时间、清理状态。

临时文件不得无限期保留。

> 真源：`ARCH-007` §6.5 临时文件 6 条约束。

# 13. 对象存储权限模型

## 13.1 服务身份

至少区分：Java 原始文件管理身份、Python 原始文件受限读取身份、Python 处理产物写入身份、运维备份身份、灾备恢复身份。

这些身份不得共用 MinIO 管理员凭证。

## 13.2 最小权限矩阵

| 操作 | Java | Python | React |
|---|---|---|---|
| 创建原始文件上传授权 | 是 | 否 | 否 |
| 写入原始文件 | 通过受限授权 | 否 | 通过受限授权 |
| 读取原始文件 | 按业务授权 | 受限读取 | 通过受限下载 |
| 删除原始文件 | 生命周期控制 | 执行清理命令 | 否 |
| 写入处理产物 | 原则上否 | 是 | 否 |
| 读取处理产物 | 受控授权 | 是 | 通过受控下载 |
| 修改 Bucket Policy | 受控运维 | 否 | 否 |
| 管理 MinIO | 受控运维 | 否 | 否 |

## 13.3 Python 读取原始对象

Python 不应获得整个原始文件 Bucket 的无限制读取权限。可选实现：

- 由 Java 生成短期、单对象读取授权。
- 由 Java 提供受控文件代理。
- 由受控对象凭证代理提供短期读取能力。

具体实现方式由 `STORAGE-DEC-004` 确定。

## 13.4 凭证轮换

1. 创建新服务凭证。
2. 配置新凭证的最小策略。
3. 验证新凭证访问范围。
4. 更新服务运行配置。
5. 验证服务正常读写。
6. 撤销旧凭证。
7. 审计轮换结果。

不得将 MinIO Access Key 和 Secret Key 写入代码仓库、前端环境变量、Manifest 或普通日志。

> 真源：`ARCH-010` §16.2；`部署架构`「前端 VITE 变量全部公开，不能放 ProviderKey 或内部服务 token」。

# 14. 对象删除与生命周期管理

## 14.1 删除原则

文档删除采用：**Java 先撤权，Python 再清理，Java 最终确认删除。**

> 真源：`Java-Python职责边界`「Java 文档 DELETING 立即阻止授权/检索可见集合；Python 异步清向量/chunk/对象相关产物，按 commandId 幂等 ACK。Java 收 ACK 才最终 DELETED」+ `PRD-04` §6.4 删除 10 步。

## 14.2 删除流程

```
Java: 标记 Document DELETING
   → 撤销资源授权与检索可见性
   → 写入删除 Outbox
   → 本地事务提交
   → 投递删除命令 (MQ)
Python: 删除 DocumentVersion 相关数据
   → 删除 Chunk / Embedding / Context 引用
   → 清理处理产物和授权范围内对象
   → 提交删除 ACK 事件 (MQ)
Java: 核验清理完成 → 更新 DELETED
```

## 14.3 删除状态

> ⚠️ **状态集以真源为准**。`ai_document` 的状态取值**尚未在 `SPEC-STATE-001` §4.1 登记**，且用户稿的 `DELETE_FAILED` 为本文新造、真源中不存在。

真源现状（`PRD-04` §5.2 知识库状态 + `数据字典` `ai_document.status`+`deleted_at`）：

- 知识库状态：`DRAFT` / `ACTIVE` / `DISABLED` / `DELETING` / `DELETED`。
- 文档状态：`DELETING` 与 `DELETED` 已在 `PRD-04` 与 `Java-Python职责边界` 中使用；**完整取值集合待补登记**。
- 清理失败时：**保持 `DELETING`（不可访问），不得回退为 `ACTIVE`**，并以失败任务/重试次数表达，不新造终态。

本文**不自造 `DELETE_FAILED`**；已登记状态机缺口待办，见 §27.3。

## 14.4 删除命令

删除命令必须绑定：`command_id`、`tenant_id`、`document_id`、`document_version_id`、`object_reference`、`generation_id`（适用时）、`requested_at`、`deadline`、`schema_version`。

命令必须幂等。同一个 `command_id` 重复投递，不得导致错误删除其他对象。

> 真源：`ADR-208`（commandId 幂等）；`Java-Python职责边界`「稳定 commandId」。

## 14.5 删除范围

删除 DocumentVersion 时必须明确：原始文件是否保留、处理产物是否删除、Chunk 是否删除、Embedding 是否删除、Retrieval Record 是否保留脱敏审计信息、Generation 是否需要重建或更新、关联 Context 和 Evidence 是否需要失效。

删除 Document 不一定等于删除整个 Knowledge Base。删除 Knowledge Base 时，必须对其全部 DocumentVersion 和 Generation 建立明确的清理范围。

## 14.6 物理删除与保留策略

业务删除与物理删除不是同一个时刻。需要考虑：数据保留期、合规要求、备份副本、对象版本、删除标记、备份过期时间、法律保留或冻结要求。

**即使对象因备份策略暂时存在，也必须确保业务授权已撤销。**

> 真源：`PRD-17` 数据生命周期；`ARCH-009` §16。

## 14.7 孤儿对象清理

需要定期发现：

- 上传成功但没有 DocumentVersion 的对象。
- 已取消上传的临时对象。
- 数据库已删除但对象仍存在的对象。
- 处理失败后遗留的中间文件。
- Generation 删除后残留的处理产物。
- 超过保留期限的临时文件。

清理任务必须先进行归属和引用核验，**不能只按对象创建时间盲目删除**。

# 15. 对象与数据库最终一致性

## 15.1 不使用跨系统分布式事务

MinIO 与 PostgreSQL 之间不依赖 XA 或跨服务数据库事务。每个服务只在自己的数据库事务中提交业务记录和 Outbox（`ADR-208`）。

## 15.2 关键一致性场景

| 场景 | 风险 | 处理机制 |
|---|---|---|
| 对象上传成功，DB 失败 | 孤儿对象 | 上传会话过期清理 |
| DB 创建成功，MQ 失败 | 文件未处理 | Outbox 重试 |
| Python 读取失败 | 处理阻塞 | 有界重试与错误状态 |
| 产物写入成功，DB 失败 | 孤儿产物 | 产物对账清理 |
| 部分 Chunk 写入 | 索引不完整 | Generation 不得 READY |
| 删除命令重复投递 | 重复删除 | Inbox 幂等 |
| 删除 ACK 丢失 | Java 状态滞后 | ACK 重投和对账 |
| MinIO 暂时不可用 | 上传或处理失败 | 暂停受影响阶段，不绕过安全检查 |
| 对象摘要不匹配 | 数据损坏或替换 | 拒绝处理并审计 |

## 15.3 对账机制

定期核验：DocumentVersion 与原始对象是否匹配、对象是否存在、对象大小是否匹配、SHA-256 是否匹配、Processing Task 是否存在、Generation 是否存在、处理产物引用是否完整、删除任务是否完成、ACK 是否已被 Java 消费。

对账结果必须区分：正常、缺失、摘要不一致、未知、待重试、待人工处理。

**未知不能直接视为正常。**

# 16. 加密与数据保护

## 16.1 传输加密

所有对象存储访问必须使用受保护的传输通道。生产环境禁止通过不受信任的明文网络传输原始文档和处理产物。

## 16.2 静态加密

需要评估：MinIO 服务端静态加密、底层磁盘加密、KMS 或其他密钥管理服务、Bucket 级加密策略、密钥轮换、备份加密。

具体加密方式由 `STORAGE-DEC-008` 确认。

## 16.3 敏感数据

对象内容可能包含：个人信息、企业机密、内部技术文档、业务数据、用户上传的凭证或密钥。

不得假设上传文件天然不含敏感信息。

> 真源：`ARCH-007` §7.1 数据分级（企业文档 = **L2 机密**，要求严格授权、加密、审计）。

## 16.4 日志与审计

日志**可以**记录：对象引用 ID、Tenant ID、DocumentVersion ID、操作类型、操作主体、摘要、结果状态、Trace ID。

日志**不得**记录：文件完整内容、Provider Secret、MinIO Secret Key、完整预签名 URL、用户上传文件中的敏感片段。

# 17. 存储容量与配额管理

## 17.1 配额维度

至少需要评估：Tenant 原始文件容量、Tenant 单文件数量、Tenant 处理产物容量、单文件大小、单次上传数量、临时对象容量、Evaluation Dataset 容量、Generation 构建期间额外空间。

## 17.2 容量统计

Java 负责租户业务配额和用量展示；MinIO 提供实际存储指标；Python 提供处理产物写入与清理统计。三者通过周期性对账形成统一存储用量视图。

**不得直接把 MinIO Bucket 总容量当作某个租户的精确业务用量**，除非底层统计方式能够可靠区分租户。

## 17.3 超配额处理

- 拒绝新的上传授权。
- 不影响已上传对象的读取与必要删除。
- 不允许绕过配额直接上传。
- 不得删除仍被引用的原始文件来腾空间。
- 对处理产物和临时文件按照既定保留策略清理。

# 18. 备份、恢复与灾难恢复

## 18.1 备份范围

至少需要备份：原始文件对象、必须保留的处理产物、关键对象元数据、`platform_db`、`ai_engine_db`、必要的配置与版本信息、对象存储加密密钥引用和恢复材料。

**向量可以重建，不代表原始文档可以不备份。**

> 真源：`部署架构`「备份两库、MinIO、Key 引用和 manifest；按版本恢复后核验 generation/授权/事件/usage 账本再开放。向量可重建不代表原文/记忆可不备份」。

## 18.2 备份一致性

备份必须记录：备份时间、MinIO 数据范围、PostgreSQL 数据库快照时间、对象版本或快照标识、配置版本、Manifest Hash、恢复所需密钥版本、备份校验结果。

不能只备份 MinIO，而不保留能够解释对象归属和版本的业务元数据。

## 18.3 恢复流程

1. 恢复对象存储基础设施。
2. 恢复 `platform_db`。
3. 恢复 `ai_engine_db`。
4. 核验对象引用和 SHA-256。
5. 核验 DocumentVersion。
6. 核验处理产物。
7. 核验 Generation 和 Profile。
8. 核验 ACL、Tenant 和删除状态。
9. 核验 Outbox、Inbox 与删除 ACK。
10. 必要时重建 Chunk、Embedding 和 Generation。
11. 完成安全与一致性检查后开放服务。

## 18.4 恢复失败处理

**对象存在但数据库元数据缺失**：不自动暴露对象，进入隔离和对账流程，通过备份或审计记录恢复归属。

**数据库引用存在但对象缺失**：不允许将 DocumentVersion 标记为正常可处理，标记数据损坏或待恢复，根据恢复策略重新上传或恢复对象。

## 18.5 RPO 与 RTO

具体 RPO、RTO 不能在缺少生产部署规模和可用性要求时直接设定。需要由后续运维决策明确：生产环境可接受的数据丢失窗口、对象存储恢复时间、两个数据库恢复时间、大规模 Generation 重建时间、灾备演练频率。

> 候选值参见 `ARCH-010` §11.2（对象存储 RPO ≤ 15 分钟 / RTO ≤ 4 小时，待评审）。

# 19. 可观测性与运维指标

## 19.1 上传指标

上传请求数量、上传成功率、上传失败率、上传确认耗时、SHA-256 校验失败数、上传会话过期数、孤儿对象数量、上传对象字节数。

## 19.2 处理指标

文件扫描成功率、文件扫描失败率、解析耗时、解析失败率、临时空间使用量、Chunk 生成数量、Embedding 生成数量、Generation 构建耗时、Generation 校验失败数量。

## 19.3 存储指标

Bucket 使用容量、Tenant 逻辑使用容量、对象数量、对象读取失败率、对象写入失败率、存储服务可用性、清理任务积压、孤儿对象增长趋势、备份成功率。

## 19.4 删除指标

`DELETING` 数量、（清理失败保持）`DELETING` 的任务数、删除 ACK 延迟、删除命令重试次数、对象清理失败数量、删除对账差异。

## 19.5 Trace 关联

对象操作应能关联：`trace_id`、`request_id`、`tenant_id`、`document_id`、`document_version_id`、`processing_task_id`、`generation_id`、`execution_id`、`command_id`。

**对象 Key、完整预签名 URL 和文件正文不得作为高基数指标标签或普通日志内容**（`ARCH-009` §7.5 高基数控制）。

# 20. 故障处理

| 故障 | 系统行为 | 恢复方式 |
|---|---|---|
| MinIO 不可用 | 暂停上传、读取或写入 | 存储恢复后重试 |
| 上传中断 | 保留未完成会话 | 继续上传或过期清理 |
| 对象摘要不匹配 | 拒绝确认 | 重新上传或调查 |
| 病毒扫描服务不可用 | 不允许处理 | 扫描服务恢复后重新扫描 |
| Python 解析失败 | 文档处理失败 | 按错误类型决定重试 |
| Python 写入产物失败 | 不报告 Generation READY | 重试或重新构建 |
| Java 授权服务不可用 | 停止需要授权的读取 | 授权服务恢复后重新校验 |
| 对象删除失败 | **保持 DELETING（不可访问），记录失败并重试** | 幂等重试 |
| 删除 ACK 丢失 | Java 状态暂不最终完成 | 重投或对账 |
| 数据库恢复后对象缺失 | 阻止正常访问 | 对象恢复或重新上传 |
| 对象存在但无业务引用 | 不自动开放访问 | 隔离并核验后清理 |

# 21. Java、Python、React 与 MinIO 职责边界

## 21.1 Java Platform

**负责**：上传授权、上传会话管理、Tenant 和 KB 权限检查、Document 元数据、DocumentVersion、原始对象归属、原始文件 Object Key 管理、文件下载授权、文件生命周期、删除命令、删除最终状态、配额管理、审计记录。

**不负责**：文档解析、Chunk 构建、Embedding、RAG 检索、Generation 实际构建。

## 21.2 Python AI Engine

**负责**：原始文件受限读取、文件扫描与内容验证、文档解析、文档清洗、Chunk 构建、Embedding、Generation 构建与校验、处理产物对象管理、删除处理产物、删除 ACK、处理与索引对账。

**不负责**：创建平台用户、修改 Document ACL、发布 DocumentVersion、决定业务删除权限、激活未经 Java 批准的 Generation、访问 `platform_db`。

## 21.3 React

**负责**：上传界面、上传进度、文档列表、版本展示、下载入口、删除操作交互、处理状态展示。

**不负责**：决定 Object Key、生成服务凭证、修改对象存储权限、绕过 Java 访问 Python、自行修改 DocumentVersion 状态。

## 21.4 MinIO

**负责**：对象持久化、对象读取与写入、对象删除、Bucket/Policy、生命周期基础能力、对象版本能力（启用时）、存储可用性与底层数据保护。

**MinIO 不负责业务授权决策。**

# 22. 验收标准

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| STORAGE-001 | 对象存储隔离 | 不同环境和服务身份具有独立访问边界 |
| STORAGE-002 | Tenant 隔离 | 不能跨租户读取或写入对象 |
| STORAGE-003 | Key 生成 | Object Key 由服务端生成 |
| STORAGE-004 | 原始文件归属 | 原始文件元数据由 Java 管理 |
| STORAGE-005 | 处理产物归属 | Python 处理产物与 Engine 任务绑定 |
| STORAGE-006 | 上传授权 | 上传前验证用户、Tenant、KB 权限 |
| STORAGE-007 | 上传校验 | 验证对象存在、大小、摘要和类型 |
| STORAGE-008 | 上传会话 | 上传会话具备有效期和状态机 |
| STORAGE-009 | 上传一致性 | 对象成功但数据库失败时能够清理孤儿对象 |
| STORAGE-010 | 预签名上传 | 上传授权限定对象、方法和有效期 |
| STORAGE-011 | 预签名下载 | 下载前执行当前业务授权检查 |
| STORAGE-012 | URL 安全 | 不在日志和 Trace 中泄漏完整预签名 URL |
| STORAGE-013 | DocumentVersion | 不可变绑定原始对象 |
| STORAGE-014 | Generation 分离 | DocumentVersion 与 IndexGeneration 不混淆 |
| STORAGE-015 | 原始对象保护 | Python 不得覆盖 Java 管理的原始文件 |
| STORAGE-016 | 文件扫描 | 扫描服务失败时不允许进入处理 |
| STORAGE-017 | MIME 验证 | 不只依赖客户端声明的 MIME |
| STORAGE-018 | 文件大小限制 | 执行配置的单文件大小限制（20 MiB 初值） |
| STORAGE-019 | 解压限制 | 限制解压比、条目数和资源消耗 |
| STORAGE-020 | 解析隔离 | 解析器具有 CPU、内存、临时空间和 Deadline 限制 |
| STORAGE-021 | 处理产物 | 产物绑定 Tenant、DocumentVersion 和处理任务 |
| STORAGE-022 | Chunk 与向量 | 在线 Chunk 和 Embedding 使用 Engine 数据模型 |
| STORAGE-023 | Generation 激活 | 只有 READY 且经 Java 激活的 Generation 可检索 |
| STORAGE-024 | 原始文件读取 | Python 只能读取被授权的对象 |
| STORAGE-025 | 删除先撤权 | DELETING 后不再允许正常检索和访问 |
| STORAGE-026 | 删除幂等 | 重复删除命令不会破坏其他对象 |
| STORAGE-027 | 删除 ACK | Java 收到有效清理 ACK 后才最终确认删除 |
| STORAGE-028 | 孤儿对象 | 能识别并安全清理无业务引用对象 |
| STORAGE-029 | 凭证安全 | MinIO 长期凭证不进入代码仓库和前端 |
| STORAGE-030 | 存储对账 | 能发现对象缺失、摘要不一致和残留对象 |
| STORAGE-031 | 备份恢复 | 能恢复原始文件及对应业务元数据 |
| STORAGE-032 | 灾备核验 | 恢复后核验 DocumentVersion、Generation 和 ACL |
| STORAGE-033 | 配额管理 | 能统计租户业务存储用量 |
| STORAGE-034 | 审计追踪 | 文件上传、读取、删除和异常操作可追踪 |
| STORAGE-035 | 数据库隔离 | Python 不访问 `platform_db` |
| STORAGE-036 | 失败处理 | 未知、失败和待恢复状态不被错误标记为成功 |

# 23. 待确认架构决策

| 决策编号 | 决策主题 | 需要确认的内容 |
|---|---|---|
| STORAGE-DEC-001 | Bucket 组织 | 按数据类别、租户或组合方式划分 |
| STORAGE-DEC-002 | Tenant Prefix | Tenant ID 在 Object Key 中的表达与隔离策略 |
| STORAGE-DEC-003 | 原始文件访问 | Java 代理读取与短期预签名授权的选择 |
| STORAGE-DEC-004 | Python 原始文件读取 | 短期单对象 URL、凭证代理或其他受控机制 |
| STORAGE-DEC-005 | 处理产物存储 | 哪些产物进入 MinIO，哪些进入 Engine DB |
| STORAGE-DEC-006 | 对象版本控制 | 是否启用 MinIO Versioning |
| STORAGE-DEC-007 | 对象锁 | 是否需要 Object Lock / WORM |
| STORAGE-DEC-008 | 静态加密 | MinIO SSE、底层磁盘加密与 KMS 组合方式 |
| STORAGE-DEC-009 | 上传协议 | 普通 PUT、Multipart Upload 及断点续传策略 |
| STORAGE-DEC-010 | 文件校验 | SHA-256 计算位置及完整性校验协议 |
| STORAGE-DEC-011 | 扫描服务 | 恶意软件扫描组件和隔离区方案 |
| STORAGE-DEC-012 | 文件限制 | 文件类型、大小、页数、解压比和处理 Deadline |
| STORAGE-DEC-013 | 删除策略 | 业务删除、物理删除、备份保留和对象版本清理 |
| STORAGE-DEC-014 | 孤儿对象清理 | 扫描周期、等待窗口和删除确认策略 |
| STORAGE-DEC-015 | 配额 | Tenant 容量、文件数量和处理产物配额 |
| STORAGE-DEC-016 | 备份恢复 | MinIO 备份方式、RPO、RTO 和演练频率 |

# 24. 下游文档依赖与同步要求

| 下游文档 | 必须同步的内容 |
|---|---|
| ARCH-002 Java Platform | 上传会话、DocumentVersion、对象授权、删除生命周期 |
| ARCH-003 Python AI Engine | 原始文件受限读取、处理产物写入、扫描与解析 |
| ARCH-005 双后端通信 | 文档处理命令、删除命令、ACK 和对账 |
| ARCH-007 数据安全与多租户隔离 | Tenant 对象隔离、ACL、对象访问授权（本文承接其 §6 安全约束） |
| ARCH-009 可观测性与审计 | 文件操作 Trace、扫描审计、删除和对账指标 |
| ARCH-010 部署与运维 | MinIO 部署、Namespace、凭证、备份和恢复 |
| ARCH-011 API 契约 | 上传、确认、下载、删除和处理状态接口 |
| ARCH-013 配置版本与运行 Manifest | DocumentVersion、Generation、处理配置和 Manifest 绑定 |
| `数据字典` / `ER图` | `ai_document_version` 字段、上传会话表（新增）、对象引用约束 |

## 24.1 必须统一的跨文档约束

1. Java 是原始文件业务归属和生命周期的唯一管理方。
2. Python 是文档处理与处理产物执行方。
3. MinIO 共享基础设施不意味着共享访问权限。
4. 原始文件 Object Key 由服务端生成。
5. DocumentVersion 与 IndexGeneration 必须分开。
6. 原始文件不能被 Python 处理流程覆盖。
7. 删除先撤权，后异步清理。
8. 删除 ACK 由 Python 真实清理结果产生。
9. 对象存储和数据库之间使用最终一致性机制。
10. MinIO 凭证不得泄漏到浏览器、Manifest、Checkpoint 或普通日志。
11. 未完成安全扫描的文档不得进入可检索集合。
12. 只有 Java 激活的 Generation 才能成为有效检索版本。

# 25. 实施边界与当前状态说明

本文档定义目标架构，**不代表当前项目已经具备全部能力**。

原始项目文件已经定义：

- MinIO 租户对象空间。
- Java 管理对象归属和生命周期。
- Python 负责文件扫描、解析、切分和索引。
- DocumentVersion 保存对象 Key、SHA-256、文件大小和 MIME。
- 删除先撤权，再由 Python 清理并 ACK。
- MinIO 需要独立 Namespace 与最小账号。
- 备份恢复必须同时考虑数据库、对象和 Manifest。

但以下能力仍需在后续实现和验收中验证：

- 正式 MinIO Bucket/Policy。
- Java 原始文件上传会话（含上传会话表）。
- 短期对象授权。
- Python 原始文件受限读取。
- 恶意文件扫描。
- 解析器隔离。
- 处理产物对象管理。
- 孤儿对象对账。
- 完整删除 ACK 流程。
- 生产级对象备份和恢复。

**不得用已有 MinIO 容器、简单文件上传接口或本地开发测试替代上述企业级验收。**

# 26. 最终架构结论

本平台采用 **Java 管理原始文件业务归属、Python 管理文档处理与索引执行、MinIO 提供受控对象持久化**的架构。

核心结论：

- Java 管理上传授权、Document、DocumentVersion、ACL、对象归属和生命周期。
- Python 管理扫描、解析、切分、Embedding、Generation 和处理产物。
- MinIO 通过独立服务身份、Bucket/Prefix 和最小权限策略实现对象隔离。
- React 不持有长期对象存储凭证。
- 原始文件和处理产物使用不同的逻辑命名空间。
- DocumentVersion 与 IndexGeneration 保持独立。
- 对象 Key 不代表访问权限。
- Python 只能读取明确授权的原始对象。
- 文件扫描和解析失败必须阻止进入可检索状态。
- 删除先撤权，再清理对象和索引，最后确认业务删除。
- 对象存储与数据库之间通过幂等和对账实现最终一致性。
- 原始文件、关键处理产物和必要元数据必须纳入备份恢复方案。

**最终原则：Java 管对象归属与授权，Python 管文件处理与索引，MinIO 管对象持久化；对象存在不等于对象可访问，处理完成不等于索引已激活，删除请求也不等于物理清理已经完成。**

本文档为 V1.0-DRAFT，所有待确认决策必须在对应决策记录冻结后，才能进入正式 DDL、接口和部署实现。

---

# 27. 与既有真源的冲突修正记录

## 27.1 虚构文档引用

| 项目 | 用户稿 | 真源 |
|---|---|---|
| 架构依据文档 | `02-系统架构/系统架构设计.md` | 该文件**在仓库中不存在**；上层约束真源为 **`02-系统架构/总体架构.md`** |

**后果**：以不存在的文件作为「原始项目架构依据」，会使本文的约束来源无法核验。✅ §2.1 已更正，并补入 `ARCH-007` §6（文件存储安全真源）与 `PRD-04`（文档管理需求真源）。

## 27.2 P0 格式清单

| 项目 | 用户稿 §10.3 | 真源 `PRD-04` §6.1（2026-12-14 裁定） |
|---|---|---|
| 首期支持格式 | PDF、DOCX、TXT、Markdown | **PDF / DOCX / DOC / TXT / Markdown / HTML / CSV** |

**后果**：漏 `DOC`、`HTML`、`CSV` 会使上传校验、解析器登记和测试用例缺项；`HTML` 缺失尤其影响 `ARCH-007` §6.4 存储型 XSS 约束的落地范围。✅ §10.3 已按 `PRD-04` 更正，并保留「最终以 `STORAGE-DEC-012` 冻结」的口径。

## 27.3 自造删除终态 + 状态机未登记

| 项目 | 用户稿 §14.3 | 真源现状 |
|---|---|---|
| 清理失败状态 | 新增 `DELETE_FAILED` 终态 | `PRD-04`/`数据字典`/`Java-Python职责边界` **均无此状态**；文档状态机**尚未登记** `SPEC-STATE-001` §4.1（该表 18 项中无 Document） |
| 上传会话状态机 | 12 态（本文引入） | 上传会话为 **ARCH-012 新增实体**，此前无任何真源，故其状态机在本文首定义 |

**处置**：

- **不新造 `DELETE_FAILED`**：清理失败时**保持 `DELETING`**（不可访问）+ 失败任务记录与重试，避免「删除失败」被误当可恢复态。✅ §14.3/§20 已改。
- **登记两项状态机缺口**（`DEP-ARCH-045`）：①`ai_document` 文档状态机需补入 `SPEC-STATE-001` §4.1；②上传会话状态机需在 `SPEC-STATE-001` 登记或明确其不属「运行状态机」范畴。

## 27.4 OCR 优先级既有冲突（已对齐）

| 来源 | 扫描版 PDF OCR | 表格/结构化 OCR | 多模态 |
|---|---|---|---|
| **`PRD-04` §6.1（2026-12-14 裁定，需求真源）** | **P1** | **P2** | — |
| `RAG与文档处理设计`（本轮修正前） | 「P2 OCR」 | P1（表格/网页/PPT） | P2 |

**处置（2026-12-15，`DEP-ARCH-046` CLOSED）**：按 `DOC-001` §「冲突处理规则」（两份文档不一致时以唯一真源为准，另一份必须改为引用），**以需求真源 `PRD-04` §6.1 为准**，`RAG与文档处理设计` L9 已改为显式引用 `PRD-04` 并删除自建的「P0 PDF/DOCX/TXT/Markdown」「P2 OCR/多模态」表述。同时补正其首期格式清单（原漏 `DOC`/`HTML`/`CSV`）。

✅ 本文 §10.3 与 `RAG与文档处理设计` L9 现已一致，均以 `PRD-04` §6.1 为准。

> 注：`OCR_REQUIRED` 返回行为本身在两处一致（`RAG与文档处理设计` + `ARCH-003` §「扫描 PDF 无文本时明确返回 `OCR_REQUIRED`」），未冲突。

---

# 28. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0-DRAFT** | 2026-12-15 | 建立文件与对象存储架构；对象归属与访问边界；Bucket/Prefix 候选方案；Object Key 命名空间与安全约束；DocumentVersion 与对象绑定；**上传会话 12 态状态机（首定义）**；预签名 URL 治理；Python 受限读取与产物写入；扫描与解析隔离；Chunk/Embedding/Manifest 存储归属；Evaluation/Agent/Conversation/临时文件；权限矩阵与凭证轮换；删除先撤权 + ACK；对象与 DB 最终一致性对账；加密与备份恢复；运维指标；36 项验收（STORAGE-001~036）；16 项待决（STORAGE-DEC-001~016）；**修正 4 处问题（虚构文档引用、P0 格式清单、自造 DELETE_FAILED、OCR 优先级冲突登记）**；**编号回退：ARCH-012 归还文件与对象存储**（`DEP-ARCH-041`/`042`） | **DRAFT** |

---

**文档状态：V1.0-DRAFT。本文档定义目标架构，不代表 MinIO、上传会话、对象授权或灾备能力已经实现。所有待确认决策必须在对应决策记录冻结后，才能进入正式 DDL、接口和部署实现。**