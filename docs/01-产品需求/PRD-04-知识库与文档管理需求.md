# PRD-04：知识库与文档管理需求

| 属性 | 内容 |
|---|---|
| 文档编号 | PRD-04 |
| 版本 | V1.1-DRAFT |
| 所属项目 | Enterprise AI Agent / RAG Platform |
| 需求域 | Knowledge Base & Document Management |
| 状态 | 需求草案，待产品评审 |
| 主要责任域 | Java Platform（配置权威）、Python AI Engine（处理执行） |
| 建立日期 | 2026-12-14 |

---

## 1. 文档目的

定义企业 AI Agent / RAG 平台中知识库和文档管理能力的产品需求，覆盖：

- 知识库生命周期管理。
- 文档上传、导入、更新、删除。
- 文档解析、清洗、切片和元数据提取。
- Embedding 模型配置与向量索引构建。
- 文档处理任务和处理状态管理。
- 文档版本与 Generation（数据代次）管理。
- 知识检索与权限过滤。
- 文档访问控制和数据隔离。
- 文档处理失败、重试和恢复。
- 文档删除、索引清理和数据生命周期。
- 知识库测试工作台与运营管理。

本 PRD 定义业务行为、功能边界和验收标准，**不替代**数据库设计、API 契约及技术架构文档。

---

## 2. 产品定位与系统职责

### 2.1 Java Platform

Java 是知识库和文档配置的**管理权威**，负责：

- 知识库创建、修改、归档和删除。
- 租户隔离、用户身份、RBAC、ACL 管理。
- 文档元数据、文档版本和处理任务管理。
- 文件上传授权和存储引用管理。
- 解析配置、切片配置、Embedding 配置管理。
- 知识库发布和 Generation 版本管理。
- 文档处理任务创建、调度和状态汇总。
- 知识检索授权与访问范围校验。
- 审计、生命周期和删除流程管理。

### 2.2 Python AI Engine

Python 是文档处理和知识检索的**执行引擎**，负责：

- 文件内容读取和格式识别。
- PDF、DOCX、TXT、Markdown、HTML 等文件解析。
- OCR 等扩展解析能力。
- 文档清洗和结构化处理。
- 文档切片。
- 元数据提取和规范化。
- Embedding 生成。
- 向量索引写入和维护。
- 向量检索、关键词检索及混合检索。
- Rerank 重排序。
- 检索结果组装和相关性评分。
- 处理执行记录、步骤状态和原始用量事实。

**Python 不拥有知识库配置、租户身份、用户授权和发布状态的最终决定权。**

### 2.3 React Frontend

负责：知识库管理页面、文档管理页面、处理状态展示、切片预览、检索测试工作台、索引构建进度与错误展示、权限配置入口。

**React 只调用 Java 公共 API，不直接访问 Python 内部接口，不持有存储密钥、Provider Key 或内部 Delegation 凭据。**

---

## 3. 核心业务概念

| 概念 | 定义 |
|---|---|
| Knowledge Base | 知识库，管理一组文档、处理策略和检索配置 |
| Document | 文档逻辑资源，代表一个持续维护的知识内容对象 |
| Document Version | 文档内容的不可混淆版本，代表一次具体内容快照 |
| Processing Job | 文档处理任务，负责协调一次解析、切片和索引执行 |
| Processing Execution | Python 实际处理执行记录 |
| Chunk | 文档切片，是向量化和检索的基本内容单元 |
| Embedding | 将文本映射为向量的表示 |
| Generation | 一次知识库索引构建所形成的**完整数据代次**（原称 Index Version，2026-12-14 统一为 Generation） |
| Retrieval Profile | 检索策略配置，定义检索方式和参数 |
| Metadata | 文档或切片的结构化属性 |
| ACL | 文档及知识库访问控制规则 |

### 3.1 重要业务关系

1. 一个知识库可以包含多个文档。
2. 一个文档可以存在多个 Document Version。
3. 一个 Document Version 可以产生多个 Chunk。
4. 一个 Document Version 可以参与多个 Generation 的构建。
5. 一个知识库可以存在多个 Generation，但**同一时刻只能有一个 Active Generation**。
6. **文档内容版本与 Generation 是不同概念。**
7. **文档处理任务不等于 Python 执行记录。**
8. **文档删除不等于数据库记录标记删除**，必须覆盖文件、切片、向量和缓存等数据。
9. **【2026-12-14 明确】一个 Document 只属于一个 Knowledge Base（P0 约束）**。

### 3.2 文档归属约束（P0）

> 2026-12-14 裁定：当前数据模型 `ai_document.kb_id` 为单值，PRD 不得保留一个尚未落实的数据模型能力作为开放决策。

| # | 约束 |
|---|---|
| 1 | **一个 Document 只属于一个 Knowledge Base。** |
| 2 | Document Version 继承所属 Knowledge Base。 |
| 3 | Chunk 继承 Document 和 Knowledge Base 的归属。 |
| 4 | 同一份内容可以在不同 KB 中**分别创建独立文档**，但不是同一个 Document 同时属于多个 KB。 |
| 5 | **跨 KB 复用文档不纳入 P0。** |

> 未来若需多 KB 共享，须作为**独立需求评审**，涉及关联表、权限继承、删除语义、索引构建和租户隔离，**不能只修改 `kb_id` 字段**。

---

## 4. 用户角色与权限

| 角色 | 主要能力 |
|---|---|
| 平台管理员 | 平台级知识库管理和策略配置 |
| 租户管理员 | 管理本租户知识库、成员及授权 |
| 知识库管理员 | 管理指定知识库和文档 |
| 文档维护者 | 上传、更新和处理文档 |
| 知识库使用者 | 在授权范围内检索知识 |
| 审计人员 | 查看授权范围内的操作与审计记录 |

### 4.1 权限动作

> ⚠️ **2026-12-14 修订**：原 `KB_*` / `DOC_*` / `INDEX_*` / `RETRIEVAL_*` 前缀已废弃，统一到 [`AUTH-SPEC-001`](AUTH-SPEC-001-统一权限动作与授权模型规范.md) §14.4 的 `resource_type:operation` 命名。

| Action Code | 说明 | 风险 |
|---|---|---|
| `knowledge_base:view` | 查看知识库 | LOW |
| `knowledge_base:create` | 创建知识库 | LOW |
| `knowledge_base:update` | 修改知识库 | MEDIUM |
| `knowledge_base:disable` | 停用知识库 | HIGH |
| `knowledge_base:delete` | 删除知识库 | CRITICAL |
| `knowledge_base:manage_acl` | 管理知识库 ACL | HIGH |
| `document:view` | 查看文档元数据 | LOW |
| `document:view_content` | 查看完整文档内容 | MEDIUM |
| `document:upload` | 上传文档 | LOW |
| `document:update` | 创建文档新版本 | MEDIUM |
| `document:delete` | 删除文档 | HIGH |
| `document:download` | 下载原始文件 | MEDIUM |
| `document:reprocess` | 重新处理文档 | MEDIUM |
| `generation:view` | 查看 Generation | LOW |
| `generation:build` | 构建 Generation | MEDIUM |
| `generation:validate` | 验证 Generation | MEDIUM |
| `generation:publish` | 发布 Generation | HIGH |
| `generation:rollback` | 回滚 Generation | HIGH |
| `generation:delete` | 清理 Generation | HIGH |
| `retrieval:test` | 测试检索 | MEDIUM |
| `retrieval:execute` | 执行生产检索 | MEDIUM |
| `retrieval:view_trace` | 查看检索 Trace | MEDIUM |

**新旧映射（逐项核对，非机械替换）**：

| 原动作 | 现动作 | 说明 |
|---|---|---|
| `KB_VIEW` | `knowledge_base:view` | 一一对应 |
| `KB_CREATE` | `knowledge_base:create` | 一一对应 |
| `KB_UPDATE` | `knowledge_base:update` | 一一对应 |
| `KB_DELETE` | `knowledge_base:delete` | 一一对应 |
| `KB_PUBLISH` | **拆为** `knowledge_base:update` + `generation:publish` | 原语义混淆了「改知识库配置」与「发布索引代次」 |
| `KB_MANAGE_ACL` | `knowledge_base:manage_acl` | 一一对应 |
| `DOC_VIEW` | **拆为** `document:view` + `document:view_content` | 元数据/正文分离 |
| `DOC_UPLOAD` | `document:upload` | 一一对应 |
| `DOC_UPDATE` | `document:update` | 一一对应 |
| `DOC_DELETE` | `document:delete` | 一一对应 |
| `DOC_REPROCESS` | `document:reprocess` | 一一对应 |
| `DOC_DOWNLOAD` | `document:download` | 一一对应 |
| `INDEX_MANAGE` | **拆为** `generation:build` / `validate` / `publish` / `rollback` / `delete` | **原笼统动作被拆为 5 个具体动作** |
| `RETRIEVAL_TEST` | `retrieval:test` | 一一对应 |
| `RETRIEVAL_USE` | `retrieval:execute` | 一一对应 |

> **两处语义拆分必须注意**：
> 1. `INDEX_MANAGE` 拆为 5 个动作——原动作同时隐含构建、校验、发布、回滚、清理，风险等级差异极大（MEDIUM vs HIGH）。
> 2. `KB_PUBLISH` 被消解——「发布」在知识库域应指 `generation:publish`（发布代次），不是「发布知识库配置」。

权限必须**同时考虑**：租户范围、知识库范围、文档范围、用户或用户组、操作类型、资源状态。

**拥有 `knowledge_base:view` 不代表自动拥有其中所有文档的 `document:download` 权限。**

---

## 5. 知识库管理

### 5.1 创建知识库

| 字段 | 必填 | 说明 |
|---|---|---|
| 知识库名称 | 是 | 租户范围内可识别的名称 |
| 唯一标识 | 是 | 知识库业务标识 |
| 描述 | 否 | 用途说明 |
| 知识库类型 | 是 | 通用、业务知识、产品文档等 |
| 可见范围 | 是 | 私有、指定用户、指定用户组 |
| 默认解析配置 | 是 | 文档解析策略 |
| 默认切片配置 | 是 | 切片策略 |
| Embedding 模型版本 | 是 | 明确的模型版本引用 |
| 检索配置 | 是 | 默认检索策略 |
| 元数据 Schema | 否 | 自定义文档元数据结构 |

**创建时必须校验**：

1. 当前用户拥有创建权限。
2. 知识库唯一标识不冲突。
3. Embedding 模型版本存在且可用。
4. 当前租户有权使用该模型版本。
5. 解析、切片和检索配置符合系统支持范围。

### 5.2 知识库状态

| 状态 | 说明 |
|---|---|
| `DRAFT` | 草稿 |
| `ACTIVE` | 正常可用 |
| `DISABLED` | 已停用 |
| `DELETING` | 删除处理中 |
| `DELETED` | 已完成删除 |

**状态规则**：

- DRAFT **不允许生产检索**。
- ACTIVE 可以进行授权范围内的文档处理和检索。
- DISABLED 禁止新建处理任务和生产检索。
- DELETING **必须立即撤销新访问权限**。
- DELETED **不允许恢复为 ACTIVE**。

### 5.3 知识库更新

支持修改：名称和描述、访问控制规则、文档处理默认配置、默认检索策略、运营管理属性。

**会影响检索结果的配置修改，应创建新的 Generation，不得静默覆盖当前 Active Generation。**

---

## 6. 文档管理

### 6.1 文档上传

**首期支持格式**：PDF / DOCX / DOC / TXT / Markdown / HTML / CSV

**扩展支持**：XLSX / PPTX / 图片 OCR（P1）/ 扫描版 PDF OCR（**P1**）

> ⚠️ **2026-12-14 OCR 优先级统一**：OCR 明确列为 **P1**，P0 仅支持**可提取文本的 PDF**。

| 能力 | 优先级 | 说明 |
|---|---|---|
| 普通文本 PDF | **P0** | 能直接提取文本 |
| 扫描版 PDF **上传** | P0 | 允许上传和保存原文件 |
| 扫描版 PDF **OCR 解析** | **P1** | OCR 未启用时，明确提示「不支持解析该文档」 |
| 图片 OCR | P1 | 扩展解析能力 |
| 表格结构 OCR | P2 | 后续增强 |

**上传要求**：

1. 校验用户上传权限。
2. 校验文件格式。
3. 校验文件大小。
4. 校验文件名和文件内容安全性。
5. 生成独立文档标识。
6. 记录文件大小、类型、Hash 和存储引用。
7. 生成 Document Version。
8. 创建处理任务。
9. 返回上传结果和处理状态。

**不得仅根据文件扩展名判断真实文件类型。**
文件存储必须使用受控对象存储或文件存储服务，**不能将文件内容直接写入普通业务日志**。

### 6.2 文档唯一性与重复检测

通过以下方式识别重复：文件 Hash、文档业务标识、文档来源标识、租户和知识库范围。

**重复处理策略**：拒绝重复上传 / 复用已有文档 / 创建新版本 / 允许内容相同但业务对象不同的独立文档。

具体行为必须由上传请求明确指定或由知识库策略决定。

**跨租户不得通过重复检测接口泄露其他租户是否存在某份文档。**

### 6.3 文档更新

更新文档时**必须创建新的 Document Version**。旧版本必须保留必要的审计和版本关系。

**新版本处理成功之前，不能默认删除当前生产版本的检索能力。**

知识库管理员可以选择：新版本构建完成后自动切换 / 手动确认后切换 / 仅保存新版本不立即发布。

### 6.4 文档删除

删除文档需要覆盖：

1. 文档访问权限撤销。
2. 文档业务状态进入删除流程。
3. 停止未完成的后续处理。
4. 删除或隔离原始文件。
5. 删除对应 Chunk。
6. 清理向量索引数据。
7. 清理相关缓存。
8. 记录清理执行结果。
9. 确认所有必要清理任务完成。
10. Java 更新最终删除状态。

**删除请求接受不等于删除完成。**
在 DELETING 状态下**必须立即禁止新的文档访问和检索结果返回**。

> 对于已被复制到外部系统的数据，平台应依据数据处理协议和生命周期策略明确其处理责任，**不能宣称平台能够自动删除所有外部副本**。

---

## 7. 文档解析与内容处理

### 7.1 解析流程

Python 处理流程：

1. 获取授权的文档存储引用。
2. 读取原始文件。
3. 识别实际文件类型。
4. 解析文档结构。
5. 提取正文内容。
6. 提取标题、章节、表格等结构信息。
7. 识别页码或原始位置。
8. 清洗无效内容。
9. 生成规范化文档结构。
10. 交付切片阶段。

### 7.2 解析能力

**首期至少**：PDF 文本解析、DOCX 正文和标题解析、TXT 文本解析、Markdown 标题与正文解析、HTML 正文提取、CSV 表格内容解析。

**扩展能力**：OCR、表格结构识别、图片描述、多模态文档解析、页眉页脚识别和过滤。

**解析结果应尽量保留原始结构信息，不能只保留无法追溯来源的纯文本。**

### 7.3 解析失败

需要区分：文件格式不支持、文件损坏、文件加密、文件内容为空、OCR 失败、解析器异常、超出处理限制、存储访问失败。

**错误记录至少包含**：错误分类、错误代码、可供用户理解的错误说明、执行阶段、是否允许重试、关联文档版本、处理执行标识。

**不能把所有解析失败统一显示为「处理失败」。**

---

## 8. 文档切片管理

### 8.1 切片策略

固定长度切片、按段落切片、按标题层级切片、递归字符切片、语义切片（P1）。

### 8.2 切片参数

| 参数 | 说明 |
|---|---|
| Chunk Size | 单个切片目标长度 |
| Chunk Overlap | 相邻切片重叠长度 |
| Splitter Type | 切片策略 |
| Separator | 分隔符配置 |
| Minimum Chunk Size | 最小切片长度 |
| Maximum Chunk Size | 最大切片长度 |
| Preserve Structure | 是否保留原文结构 |
| Metadata Strategy | 元数据继承策略 |

**切片参数必须经过范围校验。**

### 8.3 切片内容要求

每个 Chunk 至少具备：Chunk ID、Document ID、Document Version ID、Knowledge Base ID、Tenant ID、Chunk Index、正文内容、内容 Hash、元数据、**原文定位信息**。

**原文定位信息根据格式尽可能包含**：页码、章节、标题路径、段落位置、字符范围。

### 8.4 切片预览

可预览：切片总数、每个切片内容、切片长度、重叠区域、来源文档、原文位置、元数据、切片配置。

**预览结果不能自动写入 Active Generation。**---

## 9. Embedding 与向量索引

### 9.1 Embedding 配置

知识库必须绑定**明确的 Embedding Model Version**。

配置包括：模型版本、向量维度、最大输入长度、归一化策略、批量处理大小、超时配置、失败重试策略。

> **模型版本变更必须经过兼容性校验。向量维度变化时不得直接向原索引写入不兼容向量。**

### 9.2 向量生成

**Python 负责**：获取待向量化 Chunk → 调用授权的 Embedding 模型版本 → 获取向量 → 校验向量维度和有效性 → 写入目标索引 → 记录处理事实和结果。

**Java 负责**：Embedding 模型版本授权、知识库配置、处理任务管理、Generation 状态、处理结果汇总。

### 9.3 Generation（数据代次）

> **术语说明**：原「Index Version」已统一为 **Generation**（2026-12-14）。Generation 不是简单的索引文件版本号，而是具有明确构建配置、文档范围、Embedding 版本、构建状态和发布关系的一代知识数据。

必须记录：Generation ID、Knowledge Base ID、Document Version 范围、Chunking Config Hash、Embedding Model Version、Embedding Config Hash、向量维度、构建状态、创建时间、完成时间、构建统计。

### 9.4 Generation 状态

| 状态 | 说明 |
|---|---|
| `PENDING` | 等待构建 |
| `BUILDING` | 构建中 |
| `VALIDATING` | 构建后校验 |
| `READY` | 构建成功，可供发布 |
| `ACTIVE` | 当前 Active Generation |
| `FAILED` | 构建失败 |
| `RETIRED` | 已退出生产 |
| `DELETING` | 清理中 |
| `DELETED` | 清理完成 |

### 9.5 Generation 切换

**必须满足**：

1. 新 Generation 构建成功。
2. 向量维度符合要求。
3. 文档覆盖范围符合预期。
4. 数据完整性检查通过。
5. **权限过滤能力可用。**
6. 检索冒烟测试通过。
7. 用户具备 `generation:publish` 权限。

切换应采用明确的 **Active Generation 指针**（对应数据字典 `active_generation_id`）或等效机制。

**不能因为新 Generation 构建开始就提前将生产流量切换过去。** 旧 Generation 保留期限由生命周期策略决定。

---

## 10. 知识检索

### 10.1 检索方式

- **首期**：向量检索。
- **P1**：关键词检索、混合检索、Rerank 重排序、多知识库联合检索。

### 10.2 检索参数

查询文本、Knowledge Base ID、Top K、相似度阈值、元数据过滤条件、检索策略、指定 Generation（仅测试或授权场景）、Rerank 配置。

**参数必须经过范围和权限校验。**

### 10.3 检索结果

至少包含：Chunk ID、文档 ID、文档版本 ID、文档标题、Chunk 内容、相似度分数、原文定位信息、元数据、知识库标识。

**不得向调用方返回其无权访问的文档内容。**

### 10.4 检索权限过滤

**检索权限必须在候选结果能够被用户读取之前生效。**

要求：

1. Java 验证调用者身份和知识库使用授权。
2. Java 为 Python 签发受约束 Delegation。
3. Python 验证 Delegation 的 subject、tenant、actions、scope、audience 和 expiry。
4. **检索过程必须应用有效 ACL 约束。**
5. **不得先向无权用户暴露候选 Chunk，再由前端过滤。**
6. 返回前必须重新校验文档和知识库是否仍可访问。
7. **缓存命中也不能绕过权限校验。**

> **RAG ACL 必须支持 ANN 检索前置过滤或具有等效安全保证的检索实现。**
> **不能把仅在检索结果返回后过滤当作完整的权限隔离方案。**

### 10.5 检索缓存

缓存 Key 必须包含足以区分以下维度的信息：租户、知识库、Generation、检索配置、用户或授权范围、查询内容或其安全 Hash。

**权限变化、文档撤权、知识库停用和删除必须使相关缓存失效或在读取时重新校验。**

---

## 11. 文档元数据

### 11.1 系统元数据

文件名、文件类型、文件大小、文件 Hash、文档来源、上传用户、上传时间、更新时间、文档版本、处理状态、页数（适用时）、解析器版本。

### 11.2 自定义元数据

知识库管理员可以定义：字段名称、字段类型、是否必填、默认值、字段描述、是否支持过滤、是否支持检索展示。

**字段类型至少支持**：`STRING` / `NUMBER` / `BOOLEAN` / `DATE` / `DATETIME` / `ENUM`

- 元数据 Schema 变更必须考虑已有文档和 Chunk 的兼容性。
- **禁止通过任意元数据字段覆盖系统级租户和权限属性。**

---

## 12. 文档处理任务与可靠性

### 12.1 任务类型

`DOCUMENT_PARSE` / `DOCUMENT_CHUNK` / `DOCUMENT_EMBEDDING` / `DOCUMENT_INDEX` / `DOCUMENT_REPROCESS` / `DOCUMENT_DELETE` / `INDEX_BUILD` / `INDEX_VALIDATE`

### 12.2 处理状态

Java 维护业务任务状态，Python 维护实际执行事实。需要区分：

`PENDING` / `QUEUED` / `RUNNING` / `SUCCEEDED` / `FAILED` / `CANCEL_REQUESTED` / `CANCELLED` / `UNKNOWN`

### 12.3 幂等要求

同一个文档版本的同一处理阶段，重复投递不能产生重复业务结果。

幂等范围必须包含：Tenant、Document Version、Processing Job、Processing Stage、Processing Config Hash。

**重复消息不能导致重复创建有效 Chunk 或重复发布索引。**

### 12.4 重试与恢复

支持：自动重试、手动重试、从失败阶段重新处理、失败原因查询、超时检测、执行状态对账。

> 对于无法确认结果的写入或外部副作用，**不得盲目重复执行**。
> **UNKNOWN 必须先通过查询、对账或幂等机制确认真实结果，再决定是否重试。**

### 12.5 进度展示

至少展示：总文档数、待处理数量、处理中数量、成功数量、失败数量、当前阶段、最近错误、任务开始和完成时间。

**不能仅通过任务创建时间推测任务已成功执行。**

---

## 13. 安全与数据隔离

### 13.1 租户隔离

所有知识库、文档、Chunk 和索引数据必须具有租户隔离边界。

**必须防止**：跨租户文档读取、跨租户向量检索、跨租户缓存命中、跨租户文档 ID 猜测、跨租户文件存储引用访问、通过重复检测泄露其他租户数据。

### 13.2 文件安全

必须考虑：恶意文件、文件伪装、压缩炸弹、超大文件、恶意 HTML、外部链接引用、**文档中嵌入的提示词注入内容**。

**解析服务不得默认执行文档内脚本、宏或外部命令。**

### 13.3 Prompt Injection

**文档正文、表格、图片 OCR 结果、网页内容均属于不可信输入。**

要求：

1. 文档内容不能改变系统权限。
2. 文档内容不能自行授权工具调用。
3. 文档内容不能覆盖系统级 Prompt。
4. 检索结果必须作为不可信上下文传入模型。
5. Agent 必须独立执行工具权限校验。
6. 文档中的指令不能直接触发外部副作用。

**知识库管理员不能通过文档内容获得超出自身权限的操作能力。**

### 13.4 敏感信息

需要支持：日志脱敏、敏感字段访问控制、文件下载授权、处理结果留存策略、审计记录。

**不得在普通日志中记录完整敏感文档内容。**

---

## 14. 数据生命周期

必须支持：文档保留期限、过期文档清理、旧版本保留、旧索引回收、失败任务清理、删除请求追踪、删除完成确认。

**清理范围包括**：原始文件、解析结果、Chunk、Embedding、向量索引、检索缓存、临时文件、处理产物。

**必须区分逻辑删除、访问撤权和物理清理完成。**

对于备份和外部存储，应明确保留周期及最终清理策略。

---

## 15. 前端功能需求

### 15.1 知识库列表

展示：名称、类型、文档数量、Active Generation、状态、创建人、创建时间、更新时间。支持搜索、筛选、分页和状态管理。

### 15.2 知识库详情

包含：基本信息、文档列表、处理任务、Generation、检索配置、Embedding 配置、成员权限、操作审计。

### 15.3 文档管理

支持：上传、批量上传、更新版本、删除、下载（有权限时）、重新处理、查看处理详情、查看版本历史、查看切片预览。

### 15.4 索引管理

支持：创建索引构建任务、查看构建进度、查看构建错误、查看 Generation、执行构建校验、发布 Generation、回滚到允许使用的历史 Generation、清理旧 Generation。

### 15.5 检索测试工作台

支持：输入查询文本、选择知识库、选择检索策略、配置 Top K、配置相似度阈值、配置元数据过滤、展示检索结果、展示相似度、展示来源文档、查看原文定位、展示检索耗时。

**测试结果不得绕过生产授权。**

---

## 16. 非功能要求

### 16.1 性能

需要支持：大文件异步处理、批量文档导入、分批 Embedding、大规模 Chunk 索引、检索请求并发处理。

> 具体性能指标由**容量规划和压测评审**确定，**不在本草案中虚构固定吞吐量**。

### 16.2 可观测性

记录：文档处理耗时、各处理阶段耗时、解析成功率、切片数量、Embedding 成功率、索引构建耗时、检索耗时、检索失败率、权限拒绝次数、删除清理积压量。

### 16.3 可扩展性

应允许后续扩展：新文档格式、新解析器、新 OCR 服务、新 Embedding 模型、新向量检索后端、混合检索、多模态检索、知识图谱能力。

---

## 17. 需求优先级

### P0：首期必须实现

知识库创建/修改/停用、租户隔离、知识库和文档权限、PDF/DOCX/TXT/Markdown/HTML 基础解析、文档版本管理、固定长度和递归切片、Embedding 模型版本绑定、Generation 构建、Generation 发布和 Active Generation 切换、向量检索、**检索 ACL 前置过滤**、文档删除和清理流程、任务状态/失败处理/幂等、检索测试工作台、基础审计和可观测性。

### P1：增强能力

OCR、CSV/XLSX/PPTX 解析、关键词检索、混合检索、Rerank、语义切片、多知识库联合检索、高级元数据过滤、自动 Generation 切换策略、更细粒度的文档授权。

### P2：后续扩展

多模态向量检索、图像和表格语义理解、知识图谱、智能文档分类、自动知识更新、文档质量评估、检索效果自动评测。

---

## 18. 验收标准

| 编号 | 验收项 |
|---|---|
| AC-01 | 用户可创建知识库，系统完成权限和配置校验，成功后可在列表查询 |
| AC-02 | 授权用户上传支持格式的文件，系统生成文档和版本记录，并创建处理任务 |
| AC-03 | Python 能完成支持格式的解析，**解析结果保留必要的来源定位信息** |
| AC-04 | 系统能按配置生成 Chunk，支持预览、统计和原文定位 |
| AC-05 | 系统能使用已授权的明确模型版本生成向量，并校验向量维度 |
| AC-06 | 系统能构建新索引，并在构建和验证成功后发布 |
| AC-07 | 授权用户能通过知识库执行向量检索，并获得来源文档和相似度信息 |
| AC-08 | **无权用户不能通过检索、缓存或文档下载访问未授权内容** |
| AC-09 | 更新文档时生成新版本，**旧版本不会被无条件覆盖** |
| AC-10 | 解析/切片/Embedding/索引失败时能定位具体阶段、错误原因和重试状态 |
| AC-11 | 重复处理消息不会产生重复有效 Chunk 或重复发布索引 |
| AC-12 | 文档进入 DELETING 后立即禁止访问；清理全部必要数据后才进入 DELETED |
| AC-13 | 不同租户不能通过任何业务接口、检索接口或缓存访问彼此数据 |
| AC-14 | 文档中的恶意指令不能提升用户权限或直接触发未经授权的工具调用 |
| AC-15 | 新 Generation 构建失败时，**现有 Active Generation 保持可用，不发生未经授权的自动切换** |

---

## 19. 需求明细

| 编号 | 需求名称 | 优先级 |
|---|---|---|
| PRD04-001 | 知识库创建 | P0 |
| PRD04-002 | 知识库修改 | P0 |
| PRD04-003 | 知识库状态管理 | P0 |
| PRD04-004 | 知识库权限管理 | P0 |
| PRD04-005 | 知识库租户隔离 | P0 |
| PRD04-006 | 文档上传 | P0 |
| PRD04-007 | 文档格式校验 | P0 |
| PRD04-008 | 文档重复检测 | P0 |
| PRD04-009 | 文档版本管理 | P0 |
| PRD04-010 | 文档更新 | P0 |
| PRD04-011 | 文档删除 | P0 |
| PRD04-012 | 文档下载授权 | P0 |
| PRD04-013 | PDF 文档解析 | P0 |
| PRD04-014 | DOCX 文档解析 | P0 |
| PRD04-015 | TXT 文档解析 | P0 |
| PRD04-016 | Markdown 文档解析 | P0 |
| PRD04-017 | HTML 文档解析 | P0 |
| PRD04-018 | 文档结构提取 | P0 |
| PRD04-019 | 文档清洗 | P0 |
| PRD04-020 | 固定长度切片 | P0 |
| PRD04-021 | 递归字符切片 | P0 |
| PRD04-022 | 切片元数据管理 | P0 |
| PRD04-023 | 切片预览 | P0 |
| PRD04-024 | Embedding 模型版本绑定 | P0 |
| PRD04-025 | Embedding 向量生成 | P0 |
| PRD04-026 | 向量维度校验 | P0 |
| PRD04-027 | Generation 管理 | P0 |
| PRD04-028 | 索引构建 | P0 |
| PRD04-029 | 索引构建验证 | P0 |
| PRD04-030 | Generation 发布 | P0 |
| PRD04-031 | Generation 切换 | P0 |
| PRD04-032 | 向量检索 | P0 |
| PRD04-033 | Top K 配置 | P0 |
| PRD04-034 | 相似度阈值 | P0 |
| PRD04-035 | 元数据过滤 | P0 |
| PRD04-036 | 检索结果来源追踪 | P0 |
| PRD04-037 | ACL 前置过滤 | P0 |
| PRD04-038 | 检索结果权限复核 | P0 |
| PRD04-039 | 检索缓存权限隔离 | P0 |
| PRD04-040 | 文档处理任务管理 | P0 |
| PRD04-041 | 处理阶段状态管理 | P0 |
| PRD04-042 | 处理幂等 | P0 |
| PRD04-043 | 失败重试 | P0 |
| PRD04-044 | UNKNOWN 状态对账 | P0 |
| PRD04-045 | 文档删除清理 | P0 |
| PRD04-046 | 文档生命周期策略 | P0 |
| PRD04-047 | 文档处理审计 | P0 |
| PRD04-048 | 检索测试工作台 | P0 |
| PRD04-049 | OCR 文档解析 | P1 |
| PRD04-050 | CSV 文档解析 | P1 |
| PRD04-051 | XLSX 文档解析 | P1 |
| PRD04-052 | PPTX 文档解析 | P1 |
| PRD04-053 | 关键词检索 | P1 |
| PRD04-054 | 混合检索 | P1 |
| PRD04-055 | Rerank 重排序 | P1 |
| PRD04-056 | 语义切片 | P1 |
| PRD04-057 | 多知识库联合检索 | P1 |
| PRD04-058 | 高级元数据过滤 | P1 |
| PRD04-059 | 多模态检索 | P2 |
| PRD04-060 | 知识图谱扩展 | P2 |

**合计**：60 条需求（P0 48 / P1 10 / P2 2）。---

## 20. 待产品评审事项

以下事项**不能仅凭本 PRD 草案直接认定为最终产品决策**：

| # | 事项 | 当前取向 |
|---|---|---|
| 1 | 首期最大文件大小及单批上传数量 | 待定 |
| 2 | 文档版本默认保留期限 | 待定（见 PRD-01 数据生命周期） |
| 3 | ~~是否允许同一文档同时属于多个知识库~~ | ✅ **已裁定 P0 单 KB**（见 §3.2）；多 KB 共享需独立评审 |
| 4 | 文档更新后是否默认自动构建新索引 | 建议「手动确认后切换」（§6.3） |
| 5 | 旧索引默认保留数量和回滚窗口 | 待定 |
| 6 | 首期是否支持 OCR | ✅ **已裁定：OCR 为 P1**，P0 仅支持可提取文本的 PDF（见 §6.1） |
| 7 | 向量数据库具体选型及多租户隔离方式 | 已定 pgvector（ADR-203），隔离方式待细化 |
| 8 | 是否允许跨知识库联合检索 | 列 P1 |
| 9 | 用户自定义元数据字段数量及过滤限制 | 待定 |
| 10 | 文档下载权限是否与文档查看权限分离 | **已分离**（`DOC_VIEW` vs `DOC_DOWNLOAD`） |
| 11 | 文档删除在备份中的最终清理周期 | 待定 |
| 12 | 是否需要文档来源连接器（对象存储/企业网盘/网页抓取） | 未规划，建议 P2 |

> ~~**第 6 项是一处内部不一致**~~：**已解决**（2026-12-14）——OCR 统一为 P1，§6.1 / §7.2 / §17 三处已对齐，且补充了「OCR 未启用时明确提示不支持解析」的验收行为。

---

## 21. 当前状态声明

- 本文档为 PRD-04 V1.0-DRAFT。
- 本文档**定义需求，不代表功能已经实现**。
- P0/P1/P2 是当前建议优先级，仍需产品评审。
- 本文档**尚未完成与 TR 清单的正式映射**。
- 本文档**尚未完成**数据库、API、架构和测试文件的跨文件同步。
- **不得将草案中的待评审事项视为已经冻结的架构决策。**

---

## 22. 与既有技术文档的核对（2026-12-14 建档时）

### 22.1 与数据字典的一致性

| PRD-04 概念 | 数据字典既有表 | 一致性 |
|---|---|---|
| Knowledge Base | `ai_knowledge_base`（`code/name/profile_version/active_generation_id/status`，UK tenant,code） | ✅ 对应；`active_generation_id` 即「生产索引指针」 |
| Document | `ai_document`（`kb_id/name/active_version_id/status/deleted_at`） | ✅ 对应；**`kb_id` 单值 → 文档只属于一个 KB** |
| Document Version | `ai_document_version`（`document_id/version/object_key/sha256/file_size/mime/status`） | ✅ 对应，已有 sha256 用于重复检测 |
| Processing Job | `document_processing_task`（`execution_id/platform_doc_version_id/stage/status/attempt/error/manifest_json`） | ✅ 对应，含 stage/attempt 支持分阶段重试 |
| Chunk | `document_chunk`（`platform_kb_id/platform_doc_version_id/generation_id/chunk_key/text/locator/acl_projection`） | ✅ 对应，`locator` 即原文定位，`acl_projection` 支撑 ACL 前置过滤 |
| Embedding | `embedding_record`（`chunk_id/profile_hash/generation_id/dimensions/metric/embedding`） | ✅ 对应，**维度已按 profile 分离** |
| Index Version | `generation`（体现为 `generation_id` / `active_generation_id`） | ✅ 概念一致，**本 PRD 称「Index Version」，数据字典称「generation」—— 术语需统一** |
| Retrieval | `retrieval_record` | ✅ 对应 |
| 租户隔离 | 全部表带 `tenant_id`，复合 FK `(tenant_id, 父ID)` | ✅ 与 §13.1 一致 |

### 22.2 与既有架构约定的冲突检查

| 既有约定 | 来源 | PRD-04 一致性 |
|---|---|---|
| 检索必须 tenant/ACL/有效 generation/document version **前置**过滤 | 数据字典 §4、ADR-203 §6.6、PRD §7 | ✅ §10.4 一致，且明确「事后过滤不算完整方案」 |
| 删除先撤权，Python 异步清理后 ACK | PRD §7、ADR-203 §8.4 | ✅ §6.4 一致（10 步流程） |
| 不同 profile 维度不混索引 | 数据字典 §3、ADR-203 §6.4 | ✅ §9.1 一致 |
| 新 generation 构建 READY 后 Java 控制面激活 | 职责边界 §5 | ✅ §9.5「Active Generation 指针」一致 |
| 引用只能来自本次 evidence map | PRD §7 | ✅ §10.3 一致（本 PRD 未展开引用，属 PRD-05） |
| Python 不拥有配置与发布决定权 | 职责边界 §1 | ✅ §2.2 一致 |

**结论**：PRD-04 与既有架构**无冲突**，且 `acl_projection` 字段已为 ACL 前置过滤提供了数据基础。

### 22.3 已完成的差异收敛（2026-12-14 修订后）

| # | 项 | 原差异 | 处理 |
|---|---|---|---|
| 1 | **术语「Index Version」vs「generation」** | 本文用 Index Version，数据字典等用 generation | ✅ **已统一为 Generation**（全文替换，含概念表/§9.3/§9.5/§10.5/§15/§17/§19/AC-15） |
| 2 | 文档归属 | `ai_document.kb_id` 单值，本文曾作开放决策 | ✅ **已裁定 P0 单 KB**（新增 §3.2 约束） |
| 3 | OCR 优先级 | 三处表述不一致 | ✅ **已统一为 P1**（§6.1 补优先级表） |
| 4 | **权限动作命名** | 15 个 `KB_*`/`DOC_*`/`INDEX_*`/`RETRIEVAL_*` | ✅ **已迁移到 `AUTH-SPEC-001`**（§4.1 附逐项映射，`INDEX_MANAGE` 拆为 5 个动作） |

> **术语对照**：`Index Version` = `Generation` = 数据字典的 `generation_id` / `active_generation_id`。
> 相关概念：Generation Build（构建过程）/ Generation Switch（代次切换）/ Generation Rollback（代次回滚）。

### 22.4 与 PRD-03 的接口

| PRD-03 提供 | PRD-04 使用 |
|---|---|
| Prompt Version 冻结 | 不在本域（RAG 回答生成属 PRD-05） |
| Token 预算机制 | 文档处理本身的 token 消耗（Embedding）另行计量 |
| Hash 机制 | 本域用 `Chunking Config Hash` / `Embedding Config Hash`，与 PRD-03 的 Prompt Hash 是**并列关系**，不冲突 |

### 22.5 本文件未覆盖、属其他域的内容

| 内容 | 归属 |
|---|---|
| RAG 检索策略、Context 组装、答案生成、引用核验 | **PRD-05（未建档）** |
| 向量数据库 DDL 与索引参数（HNSW/IVFFlat） | 数据库设计 / ADR-203 §6.5 |
| 混合检索与 Rerank 的算法设计 | P1 阶段专项 |
| 文件存储 Bucket 结构与访问凭证 | 部署架构 |

---

## 23. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| V1.0 | 2026-12-14 | 建立；60 条需求（P0 48 / P1 10 / P2 2）、15 条 AC、12 项待评审；新增 §22 与数据字典核对（9 项对应、3 项差异） |
| V1.1 | 2026-12-14 | 按用户裁定与 AUTH-SPEC-001 修订：①全文 Index Version → Generation（14 处替换）；②新增 §3.2 单 KB 约束（P0）；③OCR 统一 P1 并补优先级表；④15 个 KB_*/DOC_*/INDEX_*/RETRIEVAL_* 迁移到 resource:action 并附逐项映射（INDEX_MANAGE 拆为 5 个动作）；§20 待评审项 3、6 标记已裁定 |