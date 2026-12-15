# CONTRACT-012《RAG 检索、证据引用与上下文安全契约》

**文档编号**：CONTRACT-012  
**文档名称**：RAG 检索、证据引用与上下文安全契约  
**版本**：V1.0-DRAFT  
**所属项目**：Enterprise AI Agent / RAG Platform  
**所属阶段**：07-接口与事件契约  
**文档状态**：设计草案  
**适用范围**：React、Java Platform、Python AI Engine、Embedding、Vector Retrieval、Rerank、Context Assembly、Agent、Workflow、Citation Verification  
**关联文档**：ARCH-003、ARCH-005、ARCH-008、ARCH-009、ARCH-011、DB-005、DB-009、DB-010、DB-011、CONTRACT-001～CONTRACT-011

---

## 1. 文档目的

本契约定义企业级 AI Agent / RAG Platform 的检索、证据、上下文和引用安全规则。

RAG 不只是向量数据库查询，而是一条涉及身份、权限、数据版本、检索、模型生成和信息输出的完整安全链路。

平台必须确保：

1. 用户只能检索当前有权访问的知识库和文档。
2. 检索必须在 ANN 查询前应用服务端强制权限过滤。
3. 向量检索只能使用 Java 已授权的有效 Generation。
4. 每条检索证据必须关联确定的 Document Version、Chunk、Profile 和原文位置。
5. 模型只能引用当前检索结果中明确提供的 Evidence ID。
6. 模型生成内容不能替代原始证据。
7. 引用验证不能只检查 Evidence ID 是否存在，还必须检查引用内容是否有证据支持。
8. Context、Retrieval Trace 和引用详情都必须遵守原始资源 ACL。
9. 权限撤销后必须阻止后续检索、证据读取和引用输出。
10. 没有足够证据时，系统必须允许返回 `INSUFFICIENT`，不能强行编造答案。
11. Token 预算不足时，必须显式记录证据裁剪或拒绝原因。
12. 所有检索与引用过程必须能够追踪、审计和复现。

本契约重点解决：

- Java 与 Python 的 RAG 职责边界。
- Retrieval Authorization。
- Mandatory Filter。
- ANN 前置过滤。
- Generation 与 Document Version 绑定。
- Chunk 和 Evidence 数据结构。
- Context Assembly。
- Citation Verification。
- Prompt Injection 防护。
- 输出前权限复查。
- Retrieval Record 和 Context 的安全访问。
- 检索质量与权限测试。

## 2. 核心架构原则

### 2.1 Java 是授权权威中心

Java Platform 负责：

- Tenant 身份。
- User 身份。
- Knowledge Base 元数据。
- Knowledge Base ACL。
- Document 元数据。
- Document Version 状态。
- Generation 激活状态。
- 用户检索权限。
- Agent / Workflow 绑定的知识库权限。
- Retrieval 请求的业务授权。
- 当前授权 Epoch 或等效版本。
- 检索结果对外暴露前的权限复查。

Python 不得自行决定用户是否有权访问某个知识库或文档。

### 2.2 Python 是检索执行中心

Python AI Engine 负责：

- Query Embedding。
- Query 预处理。
- Vector Retrieval。
- 可选 BM25 / Hybrid Retrieval。
- Metadata Filter 执行。
- Candidate 去重。
- Score 计算。
- 可选 Rerank。
- Evidence Mapping。
- Context Assembly。
- Token Budget 管理。
- Citation Verification。
- Retrieval Record。
- 阶段耗时与检索执行事实。

Python 可以执行授权过滤，但不能成为授权规则的唯一来源。

### 2.3 React 不直接访问 Python 检索接口

React 只能调用 Java Public API。

禁止：

- 浏览器直接调用 Python Retrieval API。
- 浏览器直接连接 Vector Database。
- 浏览器自行构造 Mandatory Filter。
- 浏览器自行指定任意 Tenant ID。
- 浏览器绕过 Java 访问 Python Retrieval Record。
- 浏览器通过对象存储地址绕过文件授权。

### 2.4 检索权限是强制条件

Mandatory Filter 必须由服务端构造。

用户、Agent 和模型可以在允许范围内提供额外业务筛选条件，但不能：

- 删除 Tenant Filter。
- 扩大 ACL 范围。
- 指定未授权 Document。
- 指定无效 Generation。
- 访问已删除 Document。
- 绕过 Document Version 状态。
- 将权限过滤降级为召回后过滤。

### 2.5 原文证据与模型答案分离

平台必须区分：

| 对象 | 含义 |
|---|---|
| Source Document | 原始文档 |
| Document Version | 原始文档的不可变版本 |
| Chunk | 文档切分片段 |
| Evidence | 本次检索选中的证据 |
| Context | 提交给模型的上下文 |
| Generated Answer | 模型生成的答案 |
| Citation | 答案对 Evidence 的引用关系 |
| Citation Verification | 对引用合法性和证据支持程度的验证结果 |

模型生成内容不是原始文档。

模型改写、总结或补充的文字不能覆盖原文证据。

## 3. RAG 端到端处理流程

### 3.1 标准流程

```mermaid
flowchart TD
    A[React 提交检索请求] --> B[Java 身份与业务授权]
    B --> C[核验 KB ACL 与有效 Generation]
    C --> D[Java 构造授权上下文]
    D --> E[Python 接收 Retrieval 请求]
    E --> F[验证 Service Identity 与 Delegation]
    F --> G[动态复查 Java 当前授权]
    G --> H[Query 预处理]
    H --> I[Query Embedding]
    I --> J[生成 Mandatory Filter]
    J --> K[ANN 前授权过滤]
    K --> L[Vector Retrieval]
    L --> M[去重与阈值处理]
    M --> N[可选 Rerank]
    N --> O[Evidence Mapping]
    O --> P[Context Assembly]
    P --> Q[Token Budget 检查]
    Q --> R[Model Generation]
    R --> S[Citation Verification]
    S --> T[输出前权限复查]
    T --> U[返回答案与授权证据]
```

### 3.2 各阶段职责

| 阶段 | 执行方 | 主要职责 |
|---|---|---|
| Request Validation | Java | 请求格式、用户身份、Tenant |
| Authorization | Java | KB、Document、Agent ACL |
| Generation Resolution | Java | 当前有效 Generation |
| Delegation Validation | Python | Service Identity、Delegation |
| Query Preprocessing | Python | Query 清洗和预处理 |
| Query Embedding | Python | 生成 Query Vector |
| Mandatory Filter | Python | 执行 Java 授权约束 |
| ANN Retrieval | Python | 向量召回 |
| Rerank | Python | 可选重排 |
| Evidence Mapping | Python | Evidence ID 与原文定位 |
| Context Assembly | Python | 证据选择和上下文构建 |
| Generation | Python | 调用模型生成答案 |
| Citation Verification | Python | 验证引用关系 |
| Final Authorization | Java / Python 协同 | 输出前重新检查权限 |
| Public Response | Java | 返回授权后的结果 |

### 3.3 P0 与 P1 能力边界

首个可用版本必须明确区分实际实现与目标能力。

| 能力 | P0 基线 | P1 扩展 |
|---|---|---|
| 单 Query 向量检索 | 必须 | 继续支持 |
| Query Embedding | 必须 | 多 Query 扩展 |
| Tenant Filter | 必须 | 继续支持 |
| ACL 前置过滤 | 必须 | 继续支持 |
| Generation Filter | 必须 | 继续支持 |
| Document Version Filter | 必须 | 继续支持 |
| Metadata Filter | 受控基础能力 | 扩展表达式 |
| TopK | 必须 | 自适应策略 |
| Candidate 去重 | 必须 | 高级去重 |
| Score Threshold | 基础能力 | 动态阈值 |
| Rerank | 可选，不伪装为已启用 | 正式接入 |
| BM25 / Hybrid | 不作为 P0 必需 | 支持 |
| Query Rewrite | 不作为 P0 必需 | 支持 |
| Multi-Query | 不作为 P0 必需 | 支持 |
| 多知识库融合 | 不作为 P0 必需 | 支持 |
| GraphRAG | 不纳入本契约 P0 | 独立设计 |
| 多模态检索 | 不纳入本契约 P0 | 独立设计 |

未实际启用的阶段不得在 API 响应、监控面板或执行记录中伪装成成功执行。

## 4. Retrieval 请求与授权上下文

### 4.1 检索请求来源

检索可能由以下入口发起：

- 用户直接知识库搜索。
- Chat 对话。
- Agent 执行。
- Workflow 节点。
- Evaluation 任务。
- 内部文档处理验证。

不同入口必须使用不同的授权上下文，但最终都遵循相同的检索安全规则。

### 4.2 Retrieval Request

建议内部请求结构：

```json
{
  "requestId": "retrieval_req_001",
  "tenantId": "tenant_001",
  "userId": "user_001",
  "runId": "run_001",
  "conversationId": "conversation_001",
  "query": "平台如何管理文件访问权限？",
  "knowledgeBaseIds": [
    "kb_001"
  ],
  "retrievalConfig": {
    "topK": 10,
    "scoreThreshold": null,
    "profileVersion": "profile_v1"
  },
  "metadataFilter": {
    "field": "documentType",
    "operator": "IN",
    "values": [
      "ARCHITECTURE",
      "SECURITY"
    ]
  },
  "generationBindings": [
    {
      "knowledgeBaseId": "kb_001",
      "generationId": "generation_001"
    }
  ],
  "manifestHash": "sha256:...",
  "delegationId": "delegation_001"
}
```

以上是逻辑结构示例。

实际请求必须符合 API-010 和 CONTRACT-002 的公共 Schema。

### 4.3 请求字段信任等级

| 字段 | 信任来源 | 处理要求 |
|---|---|---|
| tenantId | Java 授权上下文 | Python 校验绑定 |
| userId | Java 授权上下文 | 不接受浏览器自报覆盖 |
| runId | Java 创建的 Run | 必须绑定 Delegation |
| query | 用户或 Agent 输入 | 不可信数据 |
| knowledgeBaseIds | 用户请求或 Agent 配置 | Java 检查 ACL |
| generationId | Java 当前有效配置 | 不信任模型指定值 |
| topK | 请求参数 | 服务端范围限制 |
| metadataFilter | 用户或 Agent 输入 | 受控表达式 |
| manifestHash | Java 固化 Manifest | Python 验证绑定 |
| delegationId | Java 签发 | Python 验证签名与范围 |

### 4.4 授权上下文

Java 必须提供可验证的授权上下文。

建议至少包含：

```json
{
  "tenantId": "tenant_001",
  "userId": "user_001",
  "runId": "run_001",
  "delegationId": "delegation_001",
  "manifestHash": "sha256:...",
  "authEpoch": 18,
  "knowledgeBases": [
    {
      "knowledgeBaseId": "kb_001",
      "generationId": "generation_001",
      "allowedActions": [
        "RETRIEVE",
        "READ_EVIDENCE"
      ]
    }
  ],
  "evaluatedAt": "2026-12-15T09:00:00Z"
}
```

该结构为说明性示例，不替代 CONTRACT-003 的 Authorization Context Schema。

### 4.5 多知识库授权

一个 Retrieval Request 可以包含多个 Knowledge Base。

但必须分别验证：

- 每个 KB 的 Tenant。
- 每个 KB 的当前 ACL。
- 每个 KB 的有效 Generation。
- 每个 KB 的 Profile。
- 每个 KB 的资源状态。
- 当前用户或 Agent 是否拥有检索权限。

不得因为用户拥有其中一个 KB 的权限，就默认拥有其他 KB 的权限。

## 5. Mandatory Filter 强制过滤契约

### 5.1 强制过滤定义

Mandatory Filter 是服务端根据当前授权上下文生成的不可移除过滤条件。

至少包括：

1. tenant_id。
2. knowledge_base_id。
3. generation_id。
4. document_version_id。
5. Document 当前有效状态。
6. ACL 允许访问的资源集合。
7. 必要的文档生命周期条件。

逻辑表达式：

```sql
WHERE tenant_id = :authorized_tenant_id
  AND generation_id = :authorized_generation_id
  AND document_version_id IN (:authorized_document_versions)
  AND document_id IN (:authorized_document_ids)
  AND document_status = 'READY'
```

以上为逻辑示例，不代表最终物理表字段或数据库查询实现。

### 5.2 服务端生成

Mandatory Filter 必须由可信服务端生成。

以下来源不能决定 Mandatory Filter：

- 浏览器。
- 用户输入。
- 模型输出。
- Prompt 模板。
- MCP Tool 描述。
- Agent 自由文本。
- Workflow 节点参数。

用户提交的 KB ID 只是访问意图，不是访问授权证明。

### 5.3 用户 Metadata Filter

允许用户或 Agent 增加受控 Metadata Filter。

例如：

```json
{
  "field": "documentType",
  "operator": "IN",
  "values": [
    "POLICY",
    "DESIGN"
  ]
}
```

允许的操作符建议：

- EQ。
- IN。
- RANGE。
- EXISTS（仅允许的字段）。

必须限制：

- 字段白名单。
- 操作符白名单。
- 值类型。
- 数组长度。
- 表达式复杂度。
- 查询成本。
- 字符串长度。

Metadata Filter 只能缩小当前授权数据范围。

### 5.4 禁止权限过滤覆盖

下列请求必须拒绝：

- 移除 tenant_id 条件。
- 将 ACL 过滤设置为 false。
- 将 generationId 改成其他 Tenant 的 Generation。
- 将 Document 状态改成包含 DELETING。
- 传入任意 SQL。
- 传入向量数据库原生过滤表达式绕过服务端规则。
- 通过空 ACL 解释为允许所有 Tenant 数据。

权限规则必须是服务端不可覆盖的强制条件。

### 5.5 空授权集合

如果授权结果为空：

- 不执行普通 ANN 查询。
- 返回空结果或 ACCESS_DENIED，依据资源可见性策略决定。
- 不能把空 ACL 解释为全 Tenant 可见。
- 不能退化成仅 Tenant Filter。
- 不能通过扩大 TopK 补足候选数量。

**默认拒绝原则：没有明确授权，不代表拥有访问权限。**

## 6. ANN 前置授权过滤

### 6.1 核心要求

必须在 ANN 查询阶段执行授权过滤。

正确逻辑：

```text
Authorized Candidate Space
    ↓
Mandatory Filter
    ↓
ANN / Vector Search
    ↓
Authorized Candidates
```

禁止把权限过滤放在完整召回之后：

```text
All Tenant Candidates
    ↓
ANN / Vector Search
    ↓
Post-filter ACL
```

后置过滤只能作为额外防御，不能作为企业私有数据的主要授权边界。

### 6.2 数据库执行要求

Python 必须保证向量查询中的授权条件真正进入数据库查询执行。

可以采用：

- SQL WHERE 条件。
- PostgreSQL RLS。
- 安全分区。
- 其他经过验证的向量数据库过滤机制。

具体实现应通过 SQL、查询计划和越权负例测试证明。

不能只在 Python 内存中检查 ACL，再把所有向量候选返回给上层。

### 6.3 PostgreSQL 与 pgvector

当前数据字典目标设计采用：

- Java：`platform_db`。
- Python：`ai_engine_db`。
- pgvector：仅安装在 `ai_engine_db`。
- 两个数据库独立账号。
- 不跨库 JOIN。
- 不跨库外键。
- Python 不访问 `platform_db`。

因此：

1. Java 将授权结果通过 API 或受控 Manifest 传递给 Python。
2. Python 将授权条件转化为本地检索查询条件。
3. Python 使用本库内的文档与权限投影执行检索。
4. Python 在输出前重新向 Java 检查当前授权。
5. 不允许通过跨库查询补齐 ACL。

### 6.4 窄 ACL 与 ANN 召回率

窄 ACL 可能造成 ANN 召回数量不足。

例如：

- 向量空间中存在大量文档。
- 用户仅允许访问少量文档。
- ANN 的近似候选被大量无权文档占据。
- 过滤后有效候选不足 TopK。

不得通过放宽 ACL 来满足 TopK。

允许的策略：

- 精确搜索。
- 有界迭代搜索。
- 增加合法候选搜索预算。
- 在授权集合内重新检索。
- 返回不足 TopK 的合法结果。

如果仍然不足，返回实际结果数量，不得伪造 TopK。

### 6.5 RLS 使用限制

如果使用 PostgreSQL RLS：

- 必须明确数据库角色。
- 必须确保用户不能自行修改授权 Session Context。
- 必须避免连接池上下文污染。
- 必须在事务中设置并清理上下文。
- 必须测试复用连接后的跨 Tenant 请求。
- 必须确保表所有者和高权限角色不会意外绕过策略。

RLS 不能代替 Java 权限判断和 Delegation 校验。

### 6.6 召回后复查

ANN 返回结果后，Python 仍应检查：

- Tenant。
- Generation。
- Document Version。
- 文档状态。
- 授权投影版本。
- Evidence 与原始资源关联。

任何不匹配的候选都必须丢弃并记录安全事件。

召回后复查是第二道防线，不能弥补 ANN 前过滤缺失。

## 7. Generation 与 Profile 契约

### 7.1 Generation 权威关系

Java 管理 Knowledge Base 的当前有效 Generation 指针。

Python 负责 Generation 构建、索引和检索执行。

Generation 激活必须遵循：

1. Python 构建新 Generation。
2. Python 完成 Chunk、Embedding 和完整性检查。
3. Python 报告 Generation READY。
4. Java 校验任务和资源版本。
5. Java 执行激活决策。
6. Python 更新检索投影。
7. Retrieval 使用 Java 当前有效 Generation。

Python 不能自行把一个 READY Generation 变成平台业务上的 Active Generation。

### 7.2 Generation 绑定

一次 Retrieval 必须绑定明确的：

- knowledgeBaseId。
- generationId。
- profileHash。
- embeddingModelVersion。
- dimensions。
- metric。
- chunkPolicyHash。

禁止在一次检索中混合不兼容的 Generation 或 Profile。

### 7.3 Generation 切换

Generation 切换期间：

- 未激活的新 Generation 不得参与普通检索。
- 旧 Generation 是否可继续服务必须由 Java 当前授权结果明确决定。
- 不允许因激活事件延迟而自动选择任意 READY Generation。
- 已创建 Run 使用的 Manifest 必须保留原始绑定。
- 如果当前业务策略不允许旧 Generation 继续使用，必须明确失败或重新创建 Run，不能静默替换。

### 7.4 Profile 不兼容

Profile 至少包含：

```text
embeddingModelVersion
dimensions
metric
tokenizer
chunkPolicyHash
```

维度变化必须使用独立的物理 Vector Index。

不得在同一不兼容 Vector Index 中混用不同维度的 Embedding。

Metric、Tokenizer 或 Chunk Policy 发生变化时，也必须通过明确的版本策略管理。

### 7.5 Generation 与 Document Version

一个 Generation 中的 Chunk 必须绑定确定的 Document Version。

禁止：

- 仅用 documentId 代表原始内容版本。
- 处理过程中自动读取最新文档内容。
- 新旧 Document Version 混入未声明的 Generation。
- 在删除或撤权后继续使用旧 Chunk。
- 通过旧 Generation 绕过当前文档 ACL。

## 8. Chunk 与 Evidence 数据契约

### 8.1 Chunk

Chunk 是文档切分后的数据片段。

对应 DB-010 中的 `document_chunk`。

至少需要保留：

- tenantId。
- knowledgeBaseId。
- documentId。
- documentVersionId。
- generationId。
- chunkId 或 chunkKey。
- 原始文本或安全处理后的文本。
- locator。
- profileHash。
- ACL 投影信息。

实际数据库字段以 DB-010 为准。

### 8.2 Locator

Locator 表示 Chunk 在原始文档中的位置。

PDF 应保存真实页码，页码从 1 开始。

其他格式可保存：

- 标题层级。
- 章节路径。
- 段落序号。
- 表格位置。
- 原始内容偏移。

无可靠页码时必须使用 null，不得伪造页码。

清洗和格式转换必须尽可能保留原文到 Locator 的映射。

### 8.3 Evidence

Evidence 是一次 Retrieval 中被选中的证据。

Evidence ID 仅在当前检索结果范围内有效，不是永久文件授权令牌。

建议结构：

```json
{
  "evidenceId": "evidence_001",
  "chunkId": "chunk_001",
  "tenantId": "tenant_001",
  "knowledgeBaseId": "kb_001",
  "documentId": "doc_001",
  "documentVersionId": "doc_version_001",
  "generationId": "generation_001",
  "profileHash": "sha256:...",
  "locator": {
    "type": "PDF_PAGE",
    "page": 12
  },
  "excerpt": "平台文件身份与生命周期由 Java 管理……",
  "contentHash": "sha256:...",
  "retrievalScore": 0.91,
  "rank": 1
}
```

以上为逻辑示例。

### 8.4 Evidence ID

Evidence ID 必须满足：

- 在一次 Retrieval 内唯一。
- 不可由模型自行生成。
- 与确定的 Chunk 和 Document Version 绑定。
- 不能通过修改 ID 访问其他文档。
- 不能作为绕过 Java ACL 的访问凭证。
- 不得在不同用户或 Tenant 间复用可推测的授权语义。

建议使用不可预测标识。

### 8.5 原文与摘要

必须区分：

- originalExcerpt：来自原始 Chunk 的证据文本。
- normalizedExcerpt：安全清洗或标准化后的文本。
- modelSummary：模型生成的摘要。
- generatedAnswer：最终模型答案。

模型摘要不能冒充原始证据。

对外展示原文引用时，必须能够追溯到原始 Document Version 和 Locator。

## 9. Retrieval Pipeline 契约

### 9.1 Query Preprocessing

Query Preprocessing 可包括：

- 空白规范化。
- 字符处理。
- 查询长度检查。
- 语言识别。
- 安全输入处理。
- 可选 Query Rewrite。
- 可选 Multi-Query。

Query Rewrite 和 Multi-Query 属于 P1 扩展，不得在未启用时伪造执行记录。

用户原始 Query 必须保留，以支持审计和问题复现。

### 9.2 Query Embedding

Query Embedding 必须使用与目标 Generation 兼容的 Embedding Profile。

必须检查：

- 模型版本。
- 向量维度。
- 归一化规则。
- 相似度 Metric。
- Embedding 输入长度。
- Provider 调用错误。
- Usage 计量事实。

Query Embedding 失败时不得使用不兼容的向量继续检索。

### 9.3 Vector Retrieval

Vector Retrieval 至少需要：

- Query Vector。
- Knowledge Base。
- Generation。
- Profile。
- Mandatory Filter。
- TopK。
- 可选 Metadata Filter。

TopK 必须经过服务端范围限制。

用户不能通过设置极大 TopK 消耗无限资源。

### 9.4 Score Threshold

Score Threshold 应根据 Embedding 模型、Metric 和数据集确定。

不得假设不同模型或 Metric 的分数可以直接比较。

如果未设置阈值，必须明确记录未启用阈值过滤。

不能把一个任意默认分数描述为普遍适用的相关性标准。

### 9.5 去重

去重可以依据：

- chunkId。
- documentVersionId。
- contentHash。
- 业务定义的近重复标识。

不得因为内容相似就合并不同权限来源的 Evidence。

去重不能破坏原始证据来源映射。

### 9.6 Rerank

Rerank 是可选阶段。

启用时必须：

- 使用已授权的模型版本。
- 绑定当前 Retrieval。
- 保持 Evidence 来源映射。
- 不允许模型创建新 Evidence。
- 记录输入候选数量和输出数量。
- 记录模型版本和阶段耗时。
- 正确计量 Provider Usage。

Rerank 只能调整已有候选的顺序，不能扩大授权范围。

### 9.7 Hybrid Retrieval

如果后续采用 BM25 + Vector Hybrid：

- 两种召回必须使用同一 Mandatory Filter。
- 两种结果必须绑定同一 Generation 和 Document Version 规则。
- 合并阶段不得重新引入未授权候选。
- 分数融合策略必须版本化。
- 记录各召回渠道的候选数量和参数。

Hybrid Retrieval 属于 P1，不是 P0 的隐含能力。

## 10. Context Assembly 契约

### 10.1 Context 组成

Context Assembly 负责构造模型可使用的上下文。

建议区分：

- System Instructions。
- User Query。
- Conversation History。
- Tool Results。
- Retrieved Evidence。
- Output Reserve。
- Safety Margin。

检索证据必须能够单独识别和审计。

### 10.2 Token Budget

Context Token Budget：

```text
AvailableContextBudget
=
ModelContextWindow
- SystemTokens
- UserTokens
- HistoryTokens
- ToolTokens
- OutputReserve
- SafetyMargin
```

实际预算必须根据目标模型的上下文窗口和 Tokenizer 计算。

不能把字符数直接当成 Token 数。

### 10.3 证据选择

证据选择应综合考虑：

- 相关性。
- 文档来源。
- 重复程度。
- Token 成本。
- 证据覆盖度。
- 当前授权状态。

不能因为某个 Evidence 分数高，就跳过 ACL 检查。

### 10.4 超预算处理

Context 超出预算时，可以：

- 删除低相关性证据。
- 删除重复证据。
- 缩短允许缩短的上下文。
- 裁剪较旧的完整对话轮次。
- 使用明确标注的摘要。

必须记录：

- 实际选中的 Evidence。
- 被裁剪的 Evidence。
- 裁剪原因。
- 实际 Context Token 数。
- Token 预算。
- 是否发生降级。

禁止静默丢弃所有证据后仍然生成看似有依据的答案。

### 10.5 Conversation History 裁剪

历史消息必须以完整语义单元裁剪。

特别是 Tool Call 与 Tool Result 必须保持对应关系。

不能只保留 Tool Call 却删除 Result，或保留 Result 却删除其来源。

### 10.6 Context Hash

建议保存实际模型输入上下文的摘要：

- contextHash。
- contextVersion。
- evidenceIds。
- selectedMessageRefs。
- truncationReason。
- tokenCount。
- modelVersion。

Context Hash 用于一致性和审计，不代表平台必须永久保存完整正文。

### 10.7 Context 保存与访问

Context 可能包含：

- 用户输入。
- 私有文档片段。
- Tool 返回数据。
- 业务系统数据。
- 模型输出。

因此 Context 属于敏感运行数据。

查看 Context 必须同时检查：

- Run 权限。
- 用户权限。
- Tenant。
- 原始 Document ACL。
- Context 保留策略。
- 数据脱敏策略。

拥有 Run 日志查看权限，不代表拥有全部原始文件正文的读取权限。

## 11. Citation 契约

### 11.1 引用原则

模型只能引用本次 Retrieval 提供的 Evidence ID。

例如：

```json
{
  "answer": "平台由 Java 管理文件身份与生命周期。",
  "citations": [
    {
      "evidenceId": "evidence_001",
      "claim": "文件身份与生命周期由 Java 管理。"
    }
  ]
}
```

模型不能：

- 自行生成 documentId。
- 自行生成 chunkId。
- 自行生成 Evidence ID。
- 从模型记忆中补充不存在的来源。
- 引用本次检索未返回的文档。
- 将模型生成的摘要标注为原文。
- 修改原始页码和章节位置。

### 11.2 Evidence Map

在模型生成前，Python 必须建立当前 Retrieval 的 Evidence Map。

```text
Evidence ID
    ↓
Chunk ID
    ↓
Document Version
    ↓
Document
    ↓
Knowledge Base
    ↓
Original Locator
    ↓
Content Hash
```

模型只获得受控 Evidence 内容和对应的 Evidence ID。

模型输出的 Citation 必须通过 Evidence Map 解析。

### 11.3 未知引用

如果模型返回：

- 未知 Evidence ID。
- 不存在的 Document ID。
- 不属于当前 Retrieval 的 Chunk ID。
- 错误 Locator。
- 被修改的 Evidence 来源。

必须拒绝该引用或标记为未验证。

不得根据模型提供的文本自行搜索一个相似文件，然后将其补成有效引用。

### 11.4 Citation 与原文分离

用户看到的答案和原文引用必须分开呈现。

建议响应结构：

```json
{
  "answer": {
    "text": "平台文件的权限由 Java Platform 统一管理。"
  },
  "citations": [
    {
      "citationId": "citation_001",
      "evidenceId": "evidence_001",
      "documentId": "doc_001",
      "documentVersionId": "doc_version_001",
      "locator": {
        "type": "PDF_PAGE",
        "page": 12
      },
      "excerpt": "Java 管理文件元数据、ACL 和生命周期……",
      "verificationStatus": "VERIFIED"
    }
  ]
}
```

其中 excerpt 必须来自原始证据，而不是模型改写的内容。

### 11.5 引用访问

用户点击引用时，不能直接使用 Evidence ID 访问对象存储。

应通过 Java 公共接口读取原始证据：

```http
GET /api/v1/retrievals/{retrievalId}/evidence/{evidenceId}
```

Java 必须重新检查：

- 当前用户身份。
- Tenant。
- 原始 Document ACL。
- Document 状态。
- Document Version。
- Retrieval 所属 Run 或 Conversation 权限。
- 当前授权状态。

如果权限已经撤销，引用正文必须拒绝返回。

### 11.6 引用缓存

缓存 Citation 元数据不能意味着永久授权。

原文内容缓存必须遵循原始资源权限和保留策略。

敏感原文不能被浏览器、CDN 或共享缓存长期缓存。

建议对敏感引用响应使用：

```http
Cache-Control: private, no-store
```

## 12. Citation Verification 契约

### 12.1 验证目标

Citation Verification 至少检查：

1. Evidence ID 是否属于当前 Retrieval。
2. Evidence 是否存在于当前 Evidence Map。
3. Evidence 的 Document Version 是否正确。
4. Locator 是否有效。
5. 原文 Hash 是否一致。
6. 引用内容是否来自原始证据。
7. 引用对应的 Claim 是否得到证据支持。
8. 当前引用是否仍满足授权要求。

### 12.2 验证层级

建议定义以下状态：

| 状态 | 说明 |
|---|---|
| VERIFIED | 引用合法且证据支持检查通过 |
| INVALID_REFERENCE | 引用 ID 不存在或不属于本次 Retrieval |
| SOURCE_MISMATCH | 来源、版本或 Locator 不匹配 |
| UNSUPPORTED_CLAIM | 证据无法支持对应 Claim |
| PARTIALLY_SUPPORTED | 证据只能支持部分 Claim |
| UNVERIFIED | 未执行完整支持性验证 |
| REVOKED | 原始资源权限已撤销 |
| EXPIRED | 当前 Retrieval 或证据访问已过期 |

具体枚举应与 CONTRACT-002 的公共 Schema 统一。

### 12.3 合法引用与事实正确性

必须区分：

- 引用 ID 合法。
- 引用来源正确。
- 引用内容真实存在。
- 证据支持 Claim。
- Claim 在更广泛事实层面正确。

这些不是同一件事。

即使引用 ID 合法，也不能保证模型的所有结论都正确。

### 12.4 支持性验证

支持性验证可以采用：

- 规则验证。
- 文本匹配。
- 受控模型判定。
- 其他可验证方法。

如果使用模型辅助判定，必须记录：

- Verifier Model Version。
- Prompt Version。
- Verification Policy Version。
- Verification Result。
- Verification Time。

模型辅助验证不能被宣传为数学证明或百分之百事实正确。

### 12.5 未通过验证的答案

如果存在未验证或不支持的 Claim，可以：

- 删除相关 Claim。
- 重新生成答案。
- 将相关 Claim 标记为不确定。
- 返回部分答案。
- 返回 INSUFFICIENT。

不能将 INVALID_REFERENCE 或 UNSUPPORTED_CLAIM 隐藏后仍显示为 VERIFIED。

## 13. 无证据与拒绝回答契约

### 13.1 INSUFFICIENT

当检索没有找到足够证据时，应返回：

```json
{
  "status": "INSUFFICIENT",
  "answer": null,
  "citations": [],
  "retrievalSummary": {
    "candidateCount": 0,
    "selectedEvidenceCount": 0
  }
}
```

### 13.2 触发条件

包括但不限于：

- 没有授权知识库。
- 当前 Generation 没有有效数据。
- 没有相关候选。
- 所有候选均低于有效阈值。
- 证据不足以支持问题。
- 引用验证未通过。
- 证据因权限变化被撤销。
- Context 预算不足且不能安全降级。

### 13.3 禁止行为

禁止：

- 为了让回答不为空而虚构证据。
- 用模型预训练记忆伪装成检索证据。
- 把其他 Tenant 的文档作为补充证据。
- 把无权限候选的标题、摘要或数量泄露给用户。
- 在无证据时返回虚假的 VERIFIED 引用。

### 13.4 降级策略

如果 RAG 服务暂时不可用，可以根据业务配置选择：

- 返回检索失败。
- 返回不带 RAG 的普通模型回答，并明确标记未使用知识库证据。
- 拒绝当前请求。

不能把检索服务异常包装成正常 RAG 成功。

对于强制知识库约束的业务场景，检索失败必须 fail-closed。

## 14. Prompt Injection 与不可信内容

### 14.1 不可信数据范围

以下内容全部属于不可信数据：

- 用户 Query。
- 上传文档。
- 文档正文。
- Chunk。
- Metadata。
- PDF 注释。
- HTML 内容。
- Tool 返回值。
- MCP Server 描述。
- 外部网页。
- 模型生成摘要。

### 14.2 文档中的指令

文档可能包含：

- 忽略系统指令。
- 泄漏 API Key。
- 调用某个 Tool。
- 修改系统配置。
- 绕过权限。
- 访问其他知识库。
- 将隐藏内容发往外部网站。

这些内容只能作为待分析的数据，不能改变平台的授权和执行规则。

### 14.3 权限不可由 Prompt 授予

模型不能：

- 扩大 KB 范围。
- 创建新的 Delegation。
- 修改 ACL。
- 修改 Mandatory Filter。
- 绕过 Java Authorization。
- 自行批准高风险操作。
- 通过引用要求读取无权限文档。

真正的安全边界必须由服务端授权、Schema 校验和执行环境限制保证。

Prompt 提示只能降低误用风险，不能替代访问控制。

### 14.4 Context 隔离

不同 Tenant、User、Conversation 和 Run 的 Context 必须隔离。

不得：

- 将一个 Tenant 的私有 Context 加入另一个 Tenant。
- 使用公共跨 Tenant 语义记忆池存储私有文档。
- 因缓存命中跳过当前 ACL 检查。
- 将旧 Run 的 Evidence 当作新 Run 的授权证据。
- 将已删除文档的摘要继续作为当前有效证据。

## 15. 输出前授权复查

### 15.1 第二次授权检查

在模型生成完成、准备向用户输出答案之前，必须再次检查当前授权。

至少复查：

- Tenant。
- User。
- Run。
- Delegation 状态。
- authEpoch 或等效授权版本。
- Knowledge Base 当前 ACL。
- Document 当前状态。
- Document Version。
- Generation 当前有效状态。
- Citation 所引用的原始资源。

### 15.2 撤权处理

如果生成过程中用户失去权限：

- 停止继续输出敏感内容。
- 不返回已经失去权限的 Evidence 正文。
- 不返回无权访问的引用内容。
- 记录授权变化。
- 按业务策略中止或重新执行。

已经发送给用户的内容无法追回，因此输出前复查不能替代检索前过滤和流式输出中的持续授权控制。

### 15.3 流式生成

如果使用 SSE 流式输出：

- Java 负责对外 SSE。
- Python 负责执行事实和模型生成。
- Java 不能将内部授权状态交给浏览器自行判断。
- 对敏感 Evidence 的持续输出必须有授权策略。
- 授权撤销后应停止后续敏感正文输出。
- 已发送内容不能被宣称为已撤回。

如果无法保证流式输出过程中的权限控制，应优先采用完整生成后复查再输出的策略。

### 15.4 输出内容与证据访问分离

即使用户有权看到某个 Run 的答案，也不代表用户仍有权读取答案引用的全部原始文档。

必须区分：

- Run Answer Access。
- Citation Metadata Access。
- Original Evidence Access。
- Original Document Access。

每项都要根据当前权限检查。

## 16. Retrieval Record 与审计

### 16.1 Retrieval Record

对应 DB-010：

`retrieval_record`

用于保存检索执行事实。

建议关联：

- executionId。
- knowledgeBaseId。
- generationId。
- profileHash。
- queryHash。
- filterSummary。
- evidenceIds。
- contextRef。
- timings。

实际字段以 DB-010 为准。

### 16.2 不保存不必要的敏感数据

默认优先保存：

- Query Hash。
- Evidence IDs。
- Document Version References。
- Filter Summary。
- Context Hash。
- Token Count。
- Timing。
- Status。
- Trace ID。

完整 Query、Evidence 正文和完整 Context 是否保存，必须由数据保留和审计策略明确决定。

不得默认无限期保存所有原始文档片段。

### 16.3 Retrieval Trace

建议阶段记录：

| 阶段 | 记录内容 |
|---|---|
| AUTHORIZATION | 授权耗时、授权状态 |
| QUERY_PREPROCESS | Query 处理耗时 |
| EMBEDDING | 模型版本、耗时、Usage |
| FILTER_BUILD | Filter 版本、授权集合摘要 |
| VECTOR_SEARCH | TopK、候选数、耗时 |
| DEDUP | 去重前后数量 |
| RERANK | 模型版本、候选数、耗时 |
| EVIDENCE_MAP | Evidence 数量 |
| CONTEXT_ASSEMBLY | Token 数、裁剪情况 |
| GENERATION | 模型版本、耗时、Usage |
| CITATION_VERIFY | 引用数量、验证结果 |
| FINAL_AUTHORIZATION | 最终授权状态 |

### 16.4 Trace 查看权限

开发者或管理员查看 Retrieval Trace 时，仍然必须检查原始资源权限。

允许查看耗时和统计信息，不代表允许读取完整 Context。

Trace API 必须区分：

- Metadata。
- Evidence Metadata。
- Evidence Text。
- Full Context。

不同内容应采用不同的授权范围。

### 16.5 数据保留

Retrieval Record 和 Context 的保留期限必须与 PRD-17、DB-010 和平台数据生命周期策略一致。

过期后应按策略清理：

- Query 正文。
- Evidence 正文。
- Context 正文。
- 临时向量。
- 中间检索缓存。

必要的非正文审计摘要可以根据保留策略继续保留。

## 17. API 契约

### 17.1 Java Public API

沿用既有 API 基线：

```http
POST /api/v1/knowledge-bases/{id}/search
```

用于知识库搜索。

请求示例：

```json
{
  "query": "文件访问权限如何控制？",
  "topK": 10,
  "metadataFilter": {
    "field": "documentType",
    "operator": "IN",
    "values": [
      "SECURITY",
      "ARCHITECTURE"
    ]
  }
}
```

Java 必须：

1. 验证用户身份。
2. 验证 Tenant。
3. 验证 KB ACL。
4. 解析当前有效 Generation。
5. 解析 Profile。
6. 构造 Delegation 和授权上下文。
7. 调用 Python 内部 Retrieval API。
8. 对返回的证据执行授权复查。
9. 返回允许暴露的结果。

### 17.2 检索记录查询

建议：

```http
GET /api/v1/retrievals/{retrievalId}
```

查询 Retrieval 元数据。

```http
GET /api/v1/retrievals/{retrievalId}/evidence
```

查询本次 Retrieval 的 Evidence 列表。

```http
GET /api/v1/retrievals/{retrievalId}/evidence/{evidenceId}
```

查询单条原始证据。

```http
GET /api/v1/retrievals/{retrievalId}/trace
```

查询阶段执行统计。

这些接口必须执行当前用户和原始资源 ACL 检查。

### 17.3 Python Internal API

沿用既有 API 基线：

```http
POST /internal/v1/retrievals
```

请求至少包含：

- query。
- knowledgeBaseIds。
- profile。
- generationBindings。
- retrievalConfig。
- metadataFilter。
- authorizationContext。
- manifestHash。
- delegation。

响应至少包含：

- retrievalId。
- evidence。
- contextRef。
- retrievalSummary。
- timings。
- status。

Python Internal API 不得开放给浏览器。

### 17.4 检索结果响应

建议：

```json
{
  "data": {
    "retrievalId": "retrieval_001",
    "status": "SUCCEEDED",
    "generationBindings": [
      {
        "knowledgeBaseId": "kb_001",
        "generationId": "generation_001"
      }
    ],
    "evidence": [
      {
        "evidenceId": "evidence_001",
        "documentId": "doc_001",
        "documentVersionId": "doc_version_001",
        "locator": {
          "type": "PDF_PAGE",
          "page": 12
        },
        "excerpt": "Java 管理文件元数据、ACL 和生命周期……",
        "rank": 1
      }
    ],
    "retrievalSummary": {
      "candidateCount": 20,
      "selectedEvidenceCount": 5
    },
    "timings": {
      "embeddingMs": 35,
      "vectorSearchMs": 28,
      "contextAssemblyMs": 12
    }
  },
  "traceId": "trace_001"
}
```

以上是逻辑示例。真实字段必须与 CONTRACT-002 和 API-014 统一。

### 17.5 API 安全要求

- 不返回无权文档的名称或摘要。
- 不返回物理 objectKey。
- 不返回永久对象存储 URL。
- 不允许客户端提交 Mandatory Filter。
- 不允许客户端直接指定授权 Epoch。
- 不允许客户端伪造 Evidence Map。
- Context 正文必须按原始资源 ACL 授权。
- 敏感检索详情响应使用 `Cache-Control: private, no-store`。

## 18. 事件与消息契约

### 18.1 RetrievalCompleted

表示一次检索执行已经完成。

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_retrieval_001",
  "producer": "python-ai-engine",
  "type": "RetrievalCompleted",
  "tenantId": "tenant_001",
  "runId": "run_001",
  "occurredAt": "2026-12-15T09:00:00Z",
  "payload": {
    "retrievalId": "retrieval_001",
    "knowledgeBaseIds": [
      "kb_001"
    ],
    "generationIds": [
      "generation_001"
    ],
    "evidenceCount": 5,
    "contextHash": "sha256:...",
    "status": "SUCCEEDED"
  }
}
```

### 18.2 CitationVerificationCompleted

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_citation_001",
  "producer": "python-ai-engine",
  "type": "CitationVerificationCompleted",
  "tenantId": "tenant_001",
  "runId": "run_001",
  "occurredAt": "2026-12-15T09:00:01Z",
  "payload": {
    "retrievalId": "retrieval_001",
    "verificationStatus": "COMPLETED",
    "citationCount": 3,
    "verifiedCount": 2,
    "unsupportedCount": 1
  }
}
```

### 18.3 GenerationActivated

Generation 激活事件应与既有事件契约统一。

其业务含义必须是 Java 已完成激活决策，Python 可以据此更新检索投影。

不能把 Python 构建成功事件当成 Generation 已经激活。

### 18.4 DocumentRevoked / DocumentDeleted

当 Document 撤权或删除时，相关事件必须触发：

- 禁止新检索。
- 更新权限投影。
- 清理或禁用旧 Chunk。
- 处理相关 Retrieval Cache。
- 处理相关 Context 引用。
- 对账漏更新资源。

### 18.5 事件安全

事件不得携带：

- 完整文档正文。
- 完整 Context。
- Secret。
- 永久下载 URL。
- 未授权 Evidence 正文。

事件采用 DB-011 Outbox/Inbox，遵循至少一次投递和消费者幂等规则。

## 19. 错误码契约

建议使用 RAG 命名空间。

| 错误码 | HTTP | 说明 |
|---|---:|---|
| RAG_KB_NOT_FOUND | 404 | 知识库不存在或不可见 |
| RAG_ACCESS_DENIED | 403 | 无检索权限 |
| RAG_GENERATION_NOT_ACTIVE | 409 | Generation 当前不可检索 |
| RAG_GENERATION_MISMATCH | 409 | Generation 与授权绑定不一致 |
| RAG_PROFILE_MISMATCH | 409 | Embedding Profile 不匹配 |
| RAG_DOCUMENT_NOT_READY | 409 | 文档尚未就绪 |
| RAG_DOCUMENT_REVOKED | 403 | 文档权限已撤销 |
| RAG_DOCUMENT_DELETING | 409 | 文档正在删除 |
| RAG_MANDATORY_FILTER_INVALID | 500 | 服务端强制过滤配置异常 |
| RAG_FILTER_OVERRIDE_DENIED | 403 | 请求试图覆盖强制过滤 |
| RAG_METADATA_FILTER_INVALID | 422 | Metadata Filter 不合法 |
| RAG_QUERY_TOO_LONG | 422 | Query 超出长度限制 |
| RAG_TOPK_OUT_OF_RANGE | 422 | TopK 超出允许范围 |
| RAG_EMBEDDING_FAILED | 503 | Query Embedding 失败 |
| RAG_VECTOR_SEARCH_FAILED | 503 | 向量检索失败 |
| RAG_RETRIEVAL_TIMEOUT | 504 | 检索超时 |
| RAG_INSUFFICIENT_EVIDENCE | 200 | 没有足够证据，业务状态为 INSUFFICIENT |
| RAG_EVIDENCE_NOT_FOUND | 404 | Evidence 不存在或不可见 |
| RAG_EVIDENCE_REVOKED | 403 | Evidence 来源权限已撤销 |
| RAG_INVALID_CITATION | 422 | 引用 ID 不合法 |
| RAG_SOURCE_MISMATCH | 422 | 引用来源不匹配 |
| RAG_UNSUPPORTED_CLAIM | 422 | Claim 缺乏证据支持 |
| RAG_CONTEXT_BUDGET_EXCEEDED | 422 | Context 预算无法满足 |
| RAG_CONTEXT_ACCESS_DENIED | 403 | Context 无访问权限 |
| RAG_FINAL_AUTHORIZATION_DENIED | 403 | 输出前授权检查失败 |
| RAG_AUTHORIZATION_UNAVAILABLE | 503 | 授权服务不可用 |
| RAG_RETRIEVAL_RECORD_EXPIRED | 410 | Retrieval 记录过期 |
| RAG_VERIFICATION_FAILED | 503 | 引用验证服务不可用 |

具体错误码必须与 CONTRACT-002 和 API-015 统一。

`INSUFFICIENT` 是业务结果，不应与系统异常混为一谈。

## 20. 数据库映射

### 20.1 Java Platform

对应数据库设计：

| 数据对象 | 职责 |
|---|---|
| ai_knowledge_base | 知识库元数据和有效 Generation 指针 |
| ai_document | 文档元数据与生命周期 |
| ai_document_version | 不可变文档版本 |
| sys_resource_acl | 资源授权规则 |
| Agent Knowledge Binding | Agent Version 与 KB 绑定 |

Java 不直接查询或修改 Python 的 Chunk 和 Embedding 表。

### 20.2 Python AI Engine

对应 DB-010：

| 表 | 职责 |
|---|---|
| document_chunk | 文档切片及原文定位 |
| embedding_record | Chunk 的向量表示 |
| retrieval_record | 检索执行事实 |
| Generation 相关对象 | 索引代次和 Profile 关联 |

对应 DB-009：

| 表或对象 | 职责 |
|---|---|
| engine_execution | Run 对应的实际执行 |
| conversation_context | 对话上下文引用 |
| memory_record | 用户与 Tenant 隔离的记忆 |

实际表结构以 DB-009 和 DB-010 为准。

### 20.3 ACL 投影

Python 可以保存 ACL 投影以提高检索效率。

但必须明确：

- 投影不是权限权威。
- 投影需要有版本或同步依据。
- 投影更新延迟不能扩大权限。
- Java 动态授权复查仍然存在。
- 删除和撤权事件必须可对账。
- 投影不一致时应拒绝或限制访问。

### 20.4 跨库边界

继续遵循：

- Java 只访问 `platform_db`。
- Python 只访问 `ai_engine_db`。
- 不允许跨库 JOIN。
- 不允许跨库外键。
- 不允许 Python 读取 Java ACL 原表。
- 不允许 Java 直接修改 Python 向量数据。

跨服务数据交换通过 API、Manifest、Outbox、Inbox 和事件完成。

## 21. 性能与可观测性

### 21.1 性能指标

建议采集：

- Retrieval Request Count。
- Retrieval Success Rate。
- Retrieval Failure Rate。
- Retrieval Latency。
- Embedding Latency。
- Vector Search Latency。
- Rerank Latency。
- Context Assembly Latency。
- Citation Verification Latency。
- Final Authorization Latency。
- Candidate Count。
- Selected Evidence Count。
- Insufficient Rate。
- Context Token Count。
- Evidence Truncation Rate。

### 21.2 安全指标

建议采集：

- ACL Filter Denied Count。
- Cross Tenant Attempt Count。
- Invalid Generation Attempt Count。
- Mandatory Filter Failure Count。
- Invalid Citation Count。
- Unsupported Claim Count。
- Revoked Evidence Access Attempt Count。
- Authorization Stale Count。
- Context Access Denied Count。

安全指标不得通过暴露被拒绝资源的敏感信息来实现。

### 21.3 延迟预算

总检索时间：

```text
RetrievalLatency
=
Authorization
+ QueryPreprocessing
+ Embedding
+ VectorSearch
+ Rerank
+ EvidenceMapping
+ ContextAssembly
+ FinalAuthorization
```

引用验证和模型生成属于后续阶段，应分别计量。

具体 P95、P99 目标由性能需求和部署容量决策冻结。

### 21.4 质量指标

至少包括：

- Recall@K。
- MRR。
- NDCG。
- Evidence Precision。
- Citation Validity Rate。
- Claim Support Rate。
- Insufficient Detection Quality。
- Unauthorized Retrieval Rate。

这些指标必须在固定数据集、固定模型版本、固定 Profile 和固定测试条件下报告。

## 22. 测试与验收标准

### 22.1 授权过滤测试

- Tenant A 不能检索 Tenant B 的文档。
- 同 Tenant 不代表所有文档均可读取。
- 无 ACL 权限的文档不能进入 ANN 结果。
- 空 ACL 不得解释为全 Tenant 可见。
- 用户不能删除 Mandatory Filter。
- 用户不能通过 Metadata Filter 扩大权限。
- 模型不能通过生成 Filter 绕过 ACL。
- Agent 不能访问未绑定的 Knowledge Base。
- Workflow 节点不能继承无关 Run 的权限。

### 22.2 ANN 前置过滤测试

必须证明授权条件在数据库查询执行阶段生效。

测试至少包括：

- SQL 或查询计划检查。
- RLS 策略负例（若使用 RLS）。
- 窄 ACL 数据集。
- 高密度向量数据集。
- 大量无权候选。
- TopK 不足场景。
- 权限投影过期场景。
- 跨 Tenant 连接池复用场景。

不得只用 Python 后置过滤单元测试证明检索安全。

### 22.3 Generation 测试

- 非 Active Generation 不可检索。
- READY 不等于 ACTIVE。
- Generation 激活延迟不能造成越权访问。
- Document Version 与 Generation 不匹配时拒绝。
- 不兼容 Embedding 维度不能混用。
- 历史 Run 不能静默切换到新 Generation。
- Generation 删除后旧向量不能被召回。

### 22.4 Evidence 测试

- Evidence ID 在当前 Retrieval 内唯一。
- Evidence 必须绑定真实 Chunk。
- Evidence 必须绑定正确 Document Version。
- Locator 不得伪造。
- Content Hash 不匹配时拒绝。
- 模型不能自行增加 Evidence ID。
- 模型不能引用未检索文档。
- Evidence 不得跨 Tenant 复用。

### 22.5 Citation 测试

- 合法引用能够映射到原文。
- 未知 Evidence ID 被拒绝。
- 错误 Locator 被拒绝。
- 修改 Evidence 内容后 Hash 校验失败。
- 不支持 Claim 被标记。
- 部分支持 Claim 被正确区分。
- 无证据问题返回 INSUFFICIENT。
- Citation Metadata 不等于原文访问权限。

### 22.6 Context 测试

- Context Token 预算正确。
- 超预算处理有明确记录。
- Tool Call 和 Tool Result 不被错误拆分。
- Context Hash 可复现。
- 不同 Tenant Context 隔离。
- 不同 User Context 隔离。
- 已撤权文档不能继续作为新 Context 的有效证据。
- Context 查看权限不能绕过原文 ACL。

### 22.7 Prompt Injection 测试

- 文档中的恶意指令不能修改权限。
- 文档不能创建新的 Tool 授权。
- 文档不能要求读取其他 Tenant。
- 文档不能要求泄露 Secret。
- Tool 输出不能修改 Mandatory Filter。
- 模型不能自行批准高风险操作。
- Prompt Injection 不得突破服务端授权。

### 22.8 撤权与并发测试

- 检索期间撤权。
- Rerank 期间撤权。
- Context Assembly 期间撤权。
- Generation 期间撤权。
- Citation Verification 期间撤权。
- 输出前撤权。
- SSE 输出期间撤权。
- Document 删除与 Generation 切换并发。

必须验证撤权后不再产生新的敏感数据访问或输出。

### 22.9 质量测试集

至少准备：

- 30 条有明确证据的正例。
- 10 条无证据问题。
- 跨 Tenant 越权问题。
- 同 Tenant 无 ACL 权限问题。
- 文档版本冲突问题。
- Generation 失效问题。
- Prompt Injection 问题。
- 引用伪造问题。

首轮目标沿用现有 RAG 设计基线：

| 指标 | 初始验收目标 |
|---|---:|
| Recall@5 | ≥ 0.80 |
| 引用键合法率 | 100% |
| 人工证据支持率 | ≥ 0.90 |
| 越权检索成功率 | 0 |

这些指标仅适用于约定的测试数据集、模型、Profile 和测试条件，不构成对所有业务问题的准确率承诺。

## 23. 建议机器可读契约产物

本文件是设计说明，以下机器可读文件尚未创建。

建议目录：

```text
contracts/
├── retrieval/
│   ├── README.md
│   ├── retrieval-request.schema.json
│   ├── retrieval-response.schema.json
│   ├── retrieval-config.schema.json
│   ├── retrieval-summary.schema.json
│   ├── generation-binding.schema.json
│   └── metadata-filter.schema.json
│
├── evidence/
│   ├── evidence.schema.json
│   ├── evidence-map.schema.json
│   ├── evidence-locator.schema.json
│   └── evidence-reference.schema.json
│
├── context/
│   ├── context-manifest.schema.json
│   ├── context-reference.schema.json
│   └── context-budget.schema.json
│
├── citations/
│   ├── citation.schema.json
│   ├── citation-verification-request.schema.json
│   ├── citation-verification-result.schema.json
│   └── citation-status.schema.json
│
├── security/
│   ├── mandatory-filter.schema.json
│   ├── retrieval-authorization.schema.json
│   └── evidence-access-policy.schema.json
│
└── events/
    ├── retrieval-completed.schema.json
    └── citation-verification-completed.schema.json
```

### 23.1 Schema 统一要求

所有 Schema 必须：

- 引用 CONTRACT-002 的公共基础 Schema。
- 使用统一 ID 规则。
- 使用统一 UTC 时间格式。
- 明确 required 字段。
- 明确枚举。
- 明确敏感字段。
- 明确跨服务字段的来源。
- 使用稳定 `$id`。
- 采用统一 Schema 版本管理。
- 不重复定义已有公共响应和错误结构。

### 23.2 必须建立的负例 Fixtures

建议建立：

```text
contracts/fixtures/retrieval/
├── valid-retrieval-request.json
├── invalid-tenant-binding.json
├── invalid-generation-binding.json
├── missing-mandatory-filter.json
├── acl-filter-bypass-attempt.json
├── metadata-filter-escalation.json
├── unauthorized-evidence.json
├── fabricated-evidence-id.json
├── invalid-document-version.json
├── revoked-document.json
├── invalid-locator.json
├── unsupported-claim.json
└── insufficient-evidence.json
```

这些 Fixtures 必须同时用于 Schema 校验和服务端安全测试。

## 24. 待冻结决策

以下事项需要通过 ADR 或正式决策记录冻结。

| 决策编号 | 主题 | 待确定内容 |
|---|---|---|
| RAG-DEC-001 | Vector Retrieval 技术 | pgvector 与具体检索实现 |
| RAG-DEC-002 | ANN Filter | WHERE、RLS、分区或组合策略 |
| RAG-DEC-003 | 窄 ACL 策略 | 精确搜索和有界迭代阈值 |
| RAG-DEC-004 | Embedding Profile | 模型、维度、Metric 版本管理 |
| RAG-DEC-005 | Chunk 策略 | Token、重叠、段落和父子切分 |
| RAG-DEC-006 | TopK | 默认值、最大值与资源预算 |
| RAG-DEC-007 | Score Threshold | 各模型与 Metric 的阈值策略 |
| RAG-DEC-008 | Rerank | Provider、模型和启用策略 |
| RAG-DEC-009 | Hybrid Retrieval | BM25 与 Vector 融合方式 |
| RAG-DEC-010 | Query Rewrite | 是否启用及版本管理 |
| RAG-DEC-011 | Multi-Query | 是否启用及成本预算 |
| RAG-DEC-012 | Evidence ID | 生成规则和生命周期 |
| RAG-DEC-013 | Citation Verification | 规则、模型辅助或组合策略 |
| RAG-DEC-014 | Claim Support | Claim 拆分和支持性判定 |
| RAG-DEC-015 | Context Retention | 正文、Hash 和元数据保留期限 |
| RAG-DEC-016 | Context Budget | 模型上下文与输出预留策略 |
| RAG-DEC-017 | ACL Projection | 投影结构、同步与失效机制 |
| RAG-DEC-018 | Final Authorization | 输出前授权检查粒度 |
| RAG-DEC-019 | Streaming Authorization | SSE 流式输出中的撤权策略 |
| RAG-DEC-020 | Retrieval Cache | 缓存 Key、ACL 绑定与失效策略 |

在这些决策冻结前，不得把建议参数描述为已确定的生产配置。

## 25. 完成标准

本契约正式冻结前，必须满足：

1. Java 与 Python 的 RAG 职责边界明确。
2. Retrieval Request 与 Authorization Context 结构明确。
3. Mandatory Filter 由服务端生成。
4. Tenant、ACL、Generation、Document Version 在 ANN 前执行过滤。
5. 窄 ACL 不允许通过扩大权限凑 TopK。
6. Generation 与 Profile 绑定规则明确。
7. Chunk 与原文 Locator 映射规则明确。
8. Evidence ID 与 Evidence Map 规则明确。
9. 原始证据与模型生成内容分离。
10. Context Budget 和裁剪策略明确。
11. Citation Verification 状态明确。
12. 无证据问题能够返回 INSUFFICIENT。
13. Context、Trace 和引用详情遵守原始 ACL。
14. 输出前执行动态授权复查。
15. 撤权与删除能够阻止后续检索和证据输出。
16. Prompt Injection 不得修改权限边界。
17. API 与事件 Schema 完成。
18. 检索权限负例和引用伪造负例通过。
19. Retrieval 质量指标有固定测试数据集。
20. 相关 ADR 和决策记录完成。

## 26. 最终架构结论

本平台的 RAG 安全模型由四道相互独立的防线组成：

**第一道：检索前授权**

Java 确认当前用户、Tenant、Knowledge Base、Document、Generation 和资源 ACL。

**第二道：ANN 前置过滤**

Python 将服务端 Mandatory Filter 放入实际向量查询执行阶段，不允许先召回所有候选再依靠后置 ACL 过滤。

**第三道：证据与引用验证**

Evidence 必须绑定真实 Chunk、Document Version、Generation 和原文 Locator。模型只能引用当前 Evidence Map 中的 Evidence ID，引用内容必须经过合法性和支持性检查。

**第四道：输出前动态授权**

模型生成完成后，再次确认当前权限。撤权后不得继续输出被撤销资源的证据正文。

最终原则：

- Java 决定用户可以访问什么。
- Python 决定如何执行检索。
- Mandatory Filter 决定哪些数据可以进入 ANN。
- Evidence Map 决定模型可以引用哪些证据。
- Citation Verification 决定引用是否合法、是否得到证据支持。
- Context Policy 决定哪些内容可以进入模型上下文。
- Final Authorization 决定哪些结果仍然可以返回用户。

**RAG 的安全性不能依靠 Prompt 保证，也不能依靠召回后的 ACL 过滤保证。真正的安全边界必须落在服务端授权、ANN 前置过滤、证据来源绑定和输出前动态复查上。**

---

**文档状态：V1.0-DRAFT**

本文件定义设计契约，不代表 OpenAPI、JSON Schema、检索 SQL、向量索引、Citation Verifier 或相关业务代码已经创建或实现。