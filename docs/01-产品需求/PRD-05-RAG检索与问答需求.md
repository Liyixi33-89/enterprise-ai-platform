# PRD-05：RAG 检索与问答需求

| 属性 | 内容 |
|---|---|
| 文档编号 | PRD-05 |
| 版本 | V1.0-DRAFT |
| 所属项目 | Enterprise AI Agent / RAG Platform |
| 需求领域 | Retrieval / Context Assembly / Citation / RAG QA |
| 依赖文档 | PRD-01、PRD-02、PRD-03、PRD-04、AUTH-SPEC-001 |
| 产品优先级 | P0 首个业务闭环、P1 增强能力、P2 后续扩展 |
| 当前状态 | 需求草案，尚未完成评审和仓库同步 |
| 建立日期 | 2026-12-14 |

---

## 1. 产品概述

### 1.1 产品定位

RAG 检索与问答模块为企业 AI Agent 和普通员工提供基于**授权知识库**的检索增强生成能力。

系统通过知识库检索获取真实文档证据，将经过**权限过滤、质量处理和预算控制**的证据组装为模型上下文，再通过模型生成答案，并返回**可核验的原文引用**。

**RAG 不只是向量搜索接口，而是一套完整的检索与证据处理流程**：

```text
用户问题
  ↓
Java 身份、租户与权限检查
  ↓
知识库与 Generation 有效性检查
  ↓
Python Retrieval Pipeline
  ↓
Query 预处理 → Embedding → Mandatory ACL Filter → 向量召回
  ↓
候选去重与过滤 → 可选混合检索 / Rerank
  ↓
Context Assembly → Token Budget → Model Gateway
  ↓
Answer Generation → Citation Verification
  ↓
Java 输出权限复查
  ↓
答案 + 原文引用 + 检索信息
```

### 1.2 产品目标

1. 允许用户基于已授权知识库进行自然语言问答。
2. 检索结果严格遵守租户、资源 ACL 和文档生命周期约束。
3. 检索结果必须来自**当前有效 Generation**。
4. 模型回答必须能够关联**本次检索产生的真实证据**。
5. **无证据或证据不足时，明确告知用户**，而不是编造答案。
6. 提供开发者可使用的 RAG 调试工作台。
7. 支持检索质量评估和参数优化。
8. 为 Agent、Workflow 和后续业务应用提供统一 RAG 能力。

### 1.3 非目标

本 PRD **不负责**：

- Provider、Model 和 Model Version 的创建与管理（PRD-02）。
- Prompt 模板和 Prompt Version 的管理（PRD-03）。
- Knowledge Base、Document、Document Version 的生命周期管理（PRD-04）。
- 文档上传、OCR、解析、切片和 Embedding 任务管理（PRD-04）。
- Agent 配置与发布（PRD-06，未建档）。
- Tool 注册、审批与执行（PRD-07，未建档）。
- Workflow 配置与执行（PRD-08，未建档）。
- Java 授权系统和统一 Action Registry 的建设（AUTH-SPEC-001）。
- 计费账本和 Token 费用核算（用量与计费域）。

---

## 2. 用户角色与使用场景

### 2.1 用户角色

| 角色 | RAG 相关能力 |
|---|---|
| 平台管理员 | 按受控授权查看平台级运行状态和检索统计 |
| 企业管理员 | 管理企业资源授权，查看被授权的 RAG 使用情况 |
| AI 开发者 | 配置、测试、调试已授权 RAG 能力 |
| 知识管理员 | 检查知识库检索效果、证据和文档覆盖情况 |
| 普通员工 | 使用已授权应用进行知识问答 |
| 运维/安全人员 | 按授权查看 Trace、错误和安全审计信息 |

> **角色本身不直接构成权限。** 实际操作必须经过 AUTH-SPEC-001 规定的 Action、Permission 和 Policy 判断。

### 2.2 核心使用场景

**场景 A：员工知识问答** — 员工在已授权应用中提问，系统从指定知识库检索证据，生成答案并展示来源。

**场景 B：开发者检索调试** — 开发者输入 Query，调整 TopK、相似度阈值和允许的 Metadata Filter，查看真实召回结果。

**场景 C：知识管理员质量检查** — 知识管理员检查某个问题为什么没有召回预期文档，定位到文档版本、切片、Generation 或 ACL 问题。

**场景 D：无证据问题** — 用户提出的问题不在知识库中，系统返回**明确的证据不足提示**，**不得将模型常识伪装成知识库证据**。

**场景 E：权限变化** — 用户检索过程中，某份文档被撤销授权或进入删除流程。系统必须阻止后续受保护读取和引用输出。

**场景 F：Agent 调用 RAG** — Agent 通过已发布版本绑定的 RAG 配置执行检索，使用当前用户授权和 Agent 运行约束，**不得继承开发者的个人权限**。

---

## 3. 产品范围与优先级

| 能力 | P0 | P1 | P2 |
|---|---|---|---|
| 单知识库检索 | 支持 | 支持 | 支持 |
| 多知识库检索 | **不支持** | 支持 | 支持 |
| 向量 TopK | 支持 | 支持 | 支持 |
| Metadata Filter | 基础受控过滤 | 增强过滤 | — |
| **ACL 前置过滤** | **必须** | 必须 | 必须 |
| Generation 有效性检查 | **必须** | 必须 | 必须 |
| Query 预处理 | 基础清理 | Query Rewrite / Multi-Query | 高级查询规划 |
| BM25 | 不要求 | 支持 | 支持 |
| Hybrid Search | 不要求 | 支持 | 支持 |
| Rerank | 不要求 | 支持 | 支持 |
| Context Assembly | 基础 | 增强 | 增强 |
| Token Budget | 必须 | 增强策略 | 动态预算 |
| 原文引用 | 必须 | 必须 | 必须 |
| Citation Verification | 必须 | 必须 | 必须 |
| 检索调试 | 基础 | 对比实验 | 高级分析 |
| 质量评估 | 固定数据集 | 多策略对比 | 自动优化 |
| GraphRAG | **不支持** | 不支持 | 规划 |
| 多跳检索 | **不支持** | 不支持 | 规划 |
| 多模态检索 | **不支持** | 不支持 | 规划 |

> P0/P1/P2 表示产品能力优先级，**不代表实际开发时间承诺**。

---

## 4. 统一业务术语

| 术语 | 定义 |
|---|---|
| RAG | Retrieval-Augmented Generation，检索增强生成 |
| Query | 用户提交的检索问题 |
| Retrieval | 检索过程 |
| Retrieval Run | 一次完整检索执行记录 |
| Retrieval Profile | 检索参数及策略配置 |
| Candidate | 检索召回的候选证据 |
| Evidence | 经过权限和质量检查、可用于生成的证据 |
| **Evidence Map** | 本次执行中 Evidence ID 与原始来源的**服务端映射** |
| Context | 实际提供给模型的上下文 |
| Context Hash | 实际组装上下文的完整性标识 |
| Citation | 答案中引用的证据标识 |
| Citation Verification | 对模型引用进行服务端核验 |
| Generation | 知识库可检索的数据代次 |
| Retrieval Strategy | 召回、过滤、排序和上下文处理策略 |

**统一约束**：

1. 使用 `generation`，**不再使用 `index_version`** 表达同一概念。
2. Document 与 Document Version 的生命周期由 PRD-04 负责。
3. **一个 Document 只归属于一个 Knowledge Base**（PRD-04 §3.2）。
4. Retrieval Profile 与 Generation Profile 不是同一个对象。
5. **Citation 必须引用本次执行生成的 Evidence Map。**
6. **模型输出的文档名称、URL 或 ID 不能直接被当成可信引用。**

---

## 5. 功能需求

### 5.1 RAG 应用与检索入口

| ID | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-001 | 系统必须提供统一 RAG 检索入口，供员工问答和 Agent 执行使用。 | P0 | 两类调用均进入统一 Retrieval Pipeline。 |
| RAG-002 | 检索请求必须指定一个有效 Knowledge Base。 | P0 | 缺少 KB 或 KB 不可用时返回稳定错误。 |
| RAG-003 | **P0 阶段一次检索只允许指定一个 Knowledge Base。** | P0 | 请求多个 KB 时拒绝，**不得静默合并**。 |
| RAG-004 | 系统必须校验 Knowledge Base 所属 Tenant 和当前状态。 | P0 | 租户不匹配或停用时拒绝执行。 |
| RAG-005 | 系统必须获取当前有效 Generation，**不允许客户端任意指定未激活 Generation**。 | P0 | 仅使用 Java 确认有效的 Generation。 |
| RAG-006 | 检索请求必须绑定实际使用的 Retrieval Profile。 | P0 | Trace 能还原本次使用的 Profile 版本。 |
| RAG-007 | 检索请求必须支持独立的 Request ID 和 Trace ID。 | P0 | 请求、检索阶段和模型调用可关联。 |
| RAG-008 | 相同请求重试不得重复创建不可控的执行记录。 | P0 | 使用幂等键或明确的请求去重规则。 |
| RAG-009 | 检索请求必须具备超时、Token 和候选数量上限。 | P0 | 超出限制时返回明确错误或受控降级结果。 |

### 5.2 Query 输入与预处理

| ID | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-010 | 系统必须校验 Query 非空、长度和编码格式。 | P0 | 非法输入返回 422。 |
| RAG-011 | 系统必须限制 Query 最大长度。 | P0 | 超限请求拒绝，不得无限制传入模型。 |
| RAG-012 | P0 支持基础空白字符清理和输入规范化。 | P0 | 原始 Query 与规范化结果可追踪。 |
| RAG-013 | **系统不得未经授权将用户 Query 发送给外部第三方改写服务。** | P0 | P0 不调用未配置、未授权的改写服务。 |
| RAG-014 | 系统应支持 Query Rewrite，以改善复杂问题的召回效果。 | P1 | 能记录原始 Query 和改写结果。 |
| RAG-015 | 系统应支持 Multi-Query，将一个问题转换为多个检索子问题。 | P1 | 每个子 Query 的来源和召回结果可追踪。 |
| RAG-016 | **Query Rewrite 不得改变用户授权范围或租户范围。** | P1 | 改写前后使用同一强制权限约束。 |
| RAG-017 | **用户输入、文档内容和改写结果均视为不可信数据。** | P0 | 不允许通过 Query 注入修改系统权限或检索范围。 |

### 5.3 Embedding 与检索 Profile

| ID | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-018 | 系统必须使用与 Generation 匹配的 Embedding Model Version。 | P0 | 模型版本和向量维度不匹配时拒绝检索。 |
| RAG-019 | 检索必须校验 Embedding Profile 与 Generation Profile 一致。 | P0 | 不一致时返回 `PROFILE_MISMATCH`。 |
| RAG-020 | 系统必须记录 Embedding Model Version、维度、距离度量和 Profile Hash。 | P0 | Trace 能还原实际检索使用的 Profile。 |
| RAG-021 | Embedding 调用必须通过 Python Model Gateway。 | P0 | 不允许绕过 Model Gateway 直接在业务模块内维护 Provider Key。 |
| RAG-022 | Embedding 调用必须受模型预算、超时和并发策略约束。 | P0 | 超限时受控拒绝，不允许无限重试。 |
| RAG-023 | 系统应支持不同 Embedding Profile 的检索效果对比。 | P1 | 对比结果明确标记模型、维度和 Profile。 |

### 5.4 权限过滤与安全检索

> **本节是整个 PRD 最核心的安全章节。**

| ID | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-024 | 每次检索必须取得 Java 提供的当前授权上下文。 | P0 | 未取得有效授权上下文时拒绝检索。 |
| RAG-025 | **Mandatory Filter 必须由服务端生成。** | P0 | 客户端和模型无法自行删除或覆盖强制条件。 |
| RAG-026 | Mandatory Filter 必须包含 Tenant 约束。 | P0 | 不允许跨 Tenant 召回。 |
| RAG-027 | Mandatory Filter 必须包含允许访问的 Document 和 Document Version 范围。 | P0 | 无权限文档**不进入 ANN 候选集合**。 |
| RAG-028 | Mandatory Filter 必须限制在当前有效 Generation。 | P0 | 未激活、已失效或删除中的 Generation 不得参与正常检索。 |
| RAG-029 | **ACL 必须在 ANN 召回之前生效。** | P0 | 通过数据库查询计划、负例和越权测试证明前置过滤。 |
| RAG-030 | **系统不得将召回后的简单 ACL 过滤作为完整权限隔离方案。** | P0 | 不允许以「先召回全部候选、最后删除无权结果」代替前置过滤。 |
| RAG-031 | 窄 ACL 场景下，系统应使用精确搜索或有界迭代策略补足候选。 | P0 | **不得为达到 TopK 而扩大授权范围**。 |
| RAG-032 | 用户可以提交受控 Metadata Filter，但不能修改 Mandatory Filter。 | P0 | 仅允许白名单字段和 `eq`/`in`/`range` 等已批准操作符。 |
| RAG-033 | Metadata Filter 必须经过字段类型、操作符和值域校验。 | P0 | 非法字段、表达式或注入内容被拒绝。 |
| RAG-034 | 系统必须在召回后再次校验资源权限和 Generation 有效性。 | P0 | 已撤权资源不进入最终 Evidence。 |
| RAG-035 | 系统必须在答案输出前再次校验引用来源的当前授权状态。 | P0 | 权限撤销后停止后续受保护正文和引用输出。 |
| RAG-036 | **权限变化通知不能替代 Java 权限权威和执行时复查。** | P0 | 丢失通知仍不能导致旧授权永久有效。 |
| RAG-037 | **Java 授权服务不可用且无法可靠确认授权时，受保护检索必须 fail-closed。** | P0 | 不允许降级为全租户可见或无 ACL 检索。 |

### 5.5 向量召回与候选处理

| ID | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-038 | P0 必须支持向量 TopK 召回。 | P0 | 返回真实候选及其相似度信息。 |
| RAG-039 | TopK 必须设置最小值、最大值和默认值。 | P0 | 越界请求被拒绝或使用明确的服务端默认值。 |
| RAG-040 | 系统必须记录候选的 Document ID、Document Version、Chunk ID 和 Generation。 | P0 | 每个候选都能回溯到原始资源。 |
| RAG-041 | 系统必须支持相似度阈值过滤。 | P0 | 低于阈值的候选不能进入 Evidence 集合。 |
| RAG-042 | 系统必须支持候选去重。 | P0 | 同一 Chunk 不因重复召回而占用多个最终证据位置。 |
| RAG-043 | 系统必须支持无候选和候选不足状态。 | P0 | **不得将空结果伪装为成功回答**。 |
| RAG-044 | P1 应支持 BM25 关键词召回。 | P1 | 返回真实关键词召回候选及评分。 |
| RAG-045 | P1 应支持 Hybrid Search。 | P1 | 能够融合向量和关键词召回结果。 |
| RAG-046 | Hybrid Search 必须记录各召回通道的候选和融合策略。 | P1 | 可复现候选来源及最终排序。 |
| RAG-047 | P1 应支持 Rerank 模型对候选进行二次排序。 | P1 | 能记录 Rerank Model Version 和真实排序分数。 |
| RAG-048 | Rerank 不得改变候选的权限状态和来源身份。 | P1 | 排序后仍必须通过相同的 ACL 和 Generation 检查。 |
| RAG-049 | Rerank 服务不可用时，必须按已配置策略失败或回退。 | P1 | **Trace 记录实际发生的降级，不显示虚假的 Rerank 阶段**。 |

### 5.6 Context Assembly 与 Token Budget

| ID | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-050 | 系统必须将候选转换为可供模型使用的 Evidence。 | P0 | 每个 Evidence 均有**服务端 Evidence ID**。 |
| RAG-051 | Evidence 必须保存原始 Document Version、Chunk ID 和 Locator。 | P0 | 能定位到真实原文位置。 |
| RAG-052 | **Context 必须由服务端组装。** | P0 | 模型不能自行创建或修改可信 Evidence 来源。 |
| RAG-053 | Context 必须受 Model Context Window 和输出预留 Token 约束。 | P0 | 组装结果不超过可用预算。 |
| RAG-054 | Context Assembly 必须记录实际使用的 Evidence 集合。 | P0 | 可还原哪些证据被传入模型。 |
| RAG-055 | Context 超预算时必须执行明确的截断、筛选或拒绝策略。 | P0 | 记录被排除的证据和原因，**不得静默丢弃后继续声称完整覆盖**。 |
| RAG-056 | 历史消息裁剪不得截断 Tool Call 与 Tool Result 配对关系。 | P0 | 组装后的对话结构完整且符合模型协议。 |
| RAG-057 | 系统必须记录实际 Context Hash。 | P0 | 相同输入和相同上下文内容产生可验证的 Hash。 |
| RAG-058 | **Context Hash 不得替代 Prompt Config Hash 或 Run Manifest Hash。** | P0 | 三种 Hash 的职责和字段范围明确区分。 |
| RAG-059 | Context 中的文档正文必须受原文访问权限和保留策略约束。 | P0 | 无权访问的正文不进入模型上下文。 |
| RAG-060 | P1 应支持按相关性、文档来源和 Token 预算选择 Evidence。 | P1 | 实际选择策略和被舍弃证据可追踪。 |

### 5.7 答案生成与引用核验

| ID | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-061 | P0 必须通过 Model Gateway 调用 Chat Model 生成答案。 | P0 | Trace 能识别实际 Model Version 和调用结果。 |
| RAG-062 | RAG 生成必须绑定已发布 Prompt Version。 | P0 | 运行时不得使用未授权的临时 Prompt 版本。 |
| RAG-063 | **模型只能引用本次请求 Evidence Map 中存在的 Evidence ID。** | P0 | 未知 Evidence ID 被拒绝或标记为未验证。 |
| RAG-064 | Citation 必须绑定 Document Version、Chunk ID 和 Locator。 | P0 | 引用可以定位到原始证据。 |
| RAG-065 | **Citation 展示内容必须来自服务端保存的原文证据。** | P0 | 不允许把模型改写内容伪装成原文摘录。 |
| RAG-066 | 系统必须验证模型输出中的引用标识。 | P0 | 引用不存在、越权或不属于本次 Evidence Map 时**不能作为可信引用展示**。 |
| RAG-067 | 系统必须区分生成答案、原文摘录和引用元数据。 | P0 | UI 中三类内容具有清晰的数据边界。 |
| RAG-068 | **没有足够证据时，系统必须返回证据不足结果。** | P0 | 不允许用模型常识补充后伪装为知识库结论。 |
| RAG-069 | 系统应支持答案中的多个引用与多个 Evidence 的关联。 | P0 | 每个引用都能单独核验。 |
| RAG-070 | 系统必须在输出前复查 Evidence 来源的权限。 | P0 | 已撤权的引用不能继续向用户输出。 |
| RAG-071 | 系统必须支持流式答案输出。 | P0 | 流式事件与最终答案一致，且不绕过输出权限检查。 |
| RAG-072 | 流式输出期间发现撤权或资源失效时，必须停止后续受保护内容输出。 | P0 | 已发送内容无法追回，但后续内容停止发送并记录原因。 |
| RAG-073 | 系统必须支持无证据、模型超时、模型拒绝和引用核验失败等不同结果状态。 | P0 | 前端可区分业务性无证据和系统故障。 |
| RAG-074 | **系统不得将模型自行生成的 URL 当作已验证文档链接。** | P0 | 可点击来源必须由服务端 Evidence Map 生成。 |

### 5.8 检索调试工作台

| ID | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-075 | 系统必须提供 RAG 检索调试入口。 | P0 | 授权开发者可提交测试 Query。 |
| RAG-076 | 调试页面必须展示实际召回的候选列表。 | P0 | 显示候选来源、分数和有效状态。 |
| RAG-077 | 调试页面必须展示 Mandatory Filter 的执行状态。 | P0 | 能证明 Tenant、ACL 和 Generation 约束已应用。 |
| RAG-078 | 调试页面必须展示实际 Context。 | P0 | 仅在具有相应正文访问权限时展示。 |
| RAG-079 | 调试页面必须展示引用核验结果。 | P0 | 显示有效、无效和未验证引用的区别。 |
| RAG-080 | 调试页面必须展示检索阶段耗时。 | P0 | Query、Embedding、召回、Rerank、Context、Generation 等实际执行阶段有独立耗时。 |
| RAG-081 | 调试页面必须展示实际使用的 Model Version 和 Retrieval Profile。 | P0 | 能定位本次执行的真实版本。 |
| RAG-082 | **调试页面不得展示未执行阶段的虚假结果。** | P0 | P0 未启用 Query Rewrite 或 Rerank 时，**不得显示伪造的改写和重排结果**。 |
| RAG-083 | 开发者查看 Trace、Context 和原文必须分别经过对应权限校验。 | P0 | `retrieval:view_trace` **不自动获得原文读取权限**。 |
| RAG-084 | 调试执行必须受预算、频率、并发和数据访问范围限制。 | P0 | 调试能力不能绕过生产安全策略。 |

### 5.9 检索策略与评估

| ID | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-085 | 系统必须保存实际使用的 Retrieval Profile 版本。 | P0 | 运行记录能够还原参数。 |
| RAG-086 | Retrieval Profile 修改不得改变已经创建的运行记录。 | P0 | 历史运行保持原参数快照。 |
| RAG-087 | 系统必须提供固定检索质量数据集的测试能力。 | P0 | 能运行正例、无证据和越权测试。 |
| RAG-088 | 首期评估数据集至少包含 30 个正例问题和 10 个无证据或越权问题。 | P0 | 数据集可复用，测试结果可追踪。 |
| RAG-089 | 在明确固定的测试数据集、模型和 Profile 条件下，**Recall@5 目标不低于 0.80**。 | P0 | 评估报告显示实际分子、分母和 Recall@5。 |
| RAG-090 | **引用键合法率目标为 100%。** | P0 | 所有输出引用必须属于本次 Evidence Map。 |
| RAG-091 | 人工抽样证据支持率目标不低于 0.90。 | P0 | 记录样本量、评审规则和实际结果，**不将其宣传为通用准确率保证**。 |
| RAG-092 | 评估必须覆盖无证据拒答和越权问题。 | P0 | 无证据问题不得因为模型常识而被判定为知识库正确命中。 |
| RAG-093 | P1 应支持 Embedding、Chunk、Hybrid、Rerank 策略对比。 | P1 | 结果可按同一数据集横向比较。 |
| RAG-094 | P1 应支持 MRR、NDCG 等排序质量指标。 | P1 | 记录指标定义、数据集和评估版本。 |
| RAG-095 | **评估结果必须区分检索质量和答案生成质量。** | P0 | 不允许只用最终答案评分代替召回质量评估。 |

### 5.10 运行记录与故障处理

| ID | 需求 | 优先级 | 验收标准 |
|---|---|---|---|
| RAG-096 | 每次 RAG 执行必须保存可关联的 Retrieval Run 记录。 | P0 | 通过 Run ID 或 Trace ID 可查询执行记录。 |
| RAG-097 | Retrieval Run 必须记录状态、耗时、Profile、Generation 和候选数量。 | P0 | 运行记录字段完整。 |
| RAG-098 | Embedding、向量检索和 Rerank 等阶段失败必须有独立错误状态。 | P0 | **不能把部分失败标记成完整成功**。 |
| RAG-099 | 模型调用超时必须遵守调用层重试和预算策略。 | P0 | 已输出文本的调用不能被不透明重试。 |
| RAG-100 | 删除或撤权与检索并发时，必须防止旧资源继续成为最终 Evidence。 | P0 | 并发测试中不出现撤权后继续输出的未授权证据。 |
| RAG-101 | Generation 切换期间必须明确本次执行绑定的 Generation。 | P0 | 单次运行不混用未授权或不同有效性状态的 Generation。 |
| RAG-102 | 系统必须记录实际降级行为。 | P0 | 例如 Rerank 不可用、BM25 降级等均有真实记录。 |
| RAG-103 | **部分阶段成功不能伪装为完整 RAG 成功。** | P0 | 最终状态反映实际完成情况。 |
| RAG-104 | RAG 运行记录必须遵守数据留存和删除策略。 | P0 | 删除相关正文、Context 和引用数据按生命周期执行清理。 |---

## 6. RAG 运行状态

### 6.1 Retrieval Run 状态

| 状态 | 含义 |
|---|---|
| `CREATED` | 已创建 |
| `AUTHORIZING` | 授权检查中 |
| `RETRIEVING` | 检索执行中 |
| `ASSEMBLING_CONTEXT` | 上下文组装中 |
| `GENERATING` | 答案生成中 |
| `VERIFYING_CITATIONS` | 引用核验中 |
| `COMPLETED` | 成功完成 |
| `INSUFFICIENT_EVIDENCE` | 证据不足 |
| `PARTIAL` | 部分阶段完成 |
| `FAILED` | 执行失败 |
| `CANCELED` | 已取消 |

**状态约束**：

1. **`INSUFFICIENT_EVIDENCE` 是业务结果，不等同于系统故障。**
2. `PARTIAL` 必须明确哪些阶段完成、哪些阶段失败。
3. `FAILED` 必须具有可定位的错误类型。
4. **`COMPLETED` 必须通过引用核验和最终输出权限检查。**
5. **不能因为已经生成部分文本，就将未完成的执行标记为 `COMPLETED`。**

### 6.2 Evidence 状态

| 状态 | 含义 |
|---|---|
| `CANDIDATE` | 初始候选 |
| `AUTHORIZED` | 已通过权限检查 |
| `FILTERED` | 被过滤 |
| `SELECTED` | 被选入 Context |
| `VERIFIED` | 来源与引用核验通过 |
| `REVOKED` | 权限已撤销 |
| `INVALID` | 来源或版本无效 |

**Evidence 状态必须与资源当前状态和授权结果保持一致。**

---

## 7. 权限与安全要求

### 7.1 统一 Action 引用

本模块**只引用** AUTH-SPEC-001 中已注册的 Action。

| Action Code | 使用场景 |
|---|---|
| `retrieval:execute` | 执行生产检索 |
| `retrieval:test` | 执行检索调试 |
| `retrieval:view_trace` | 查看检索 Trace |
| `knowledge_base:view` | 查看知识库元数据 |
| `document:view` | 查看文档元数据 |
| `document:view_content` | 查看原文内容 |
| `generation:view` | 查看 Generation |
| `model:use` | 使用授权模型 |
| `prompt:use` | 使用已发布 Prompt |

> 以上 Action 是否最终 `ACTIVE`，须以统一 Action Registry 为准。

**重要边界**：

- `retrieval:execute` **不自动**授予所有 KB 的访问权限。
- `retrieval:view_trace` **不自动**授予 Context 正文查看权。
- `knowledge_base:view` **不自动**授予 Document 正文查看权。
- `document:view_content` **不自动**授予其他文档的读取权。
- `model:use` **不自动**授予 Provider Key 读取权。
- **Agent 获得 RAG 执行能力不意味着可以绕过最终用户授权。**

### 7.2 强制 ACL 前置过滤

检索执行**必须在 ANN 之前**完成以下约束：

1. Tenant 过滤。
2. Knowledge Base 归属校验。
3. Document ACL 过滤。
4. Document Version 有效性检查。
5. Generation 有效性检查。
6. 文档删除和停用状态过滤。

**Mandatory Filter 由服务端生成**，用户和模型只能追加受控 Metadata Filter。

**不能仅在 ANN 之后删除无权限结果。**

### 7.3 输出前授权复查

在以下场景**必须复查**：

- Evidence 进入 Context 之前。
- Context 发送给模型之前。
- Citation 对外展示之前。
- 调试页面展示原文之前。
- 运行恢复之后继续执行之前。

**已撤权的正文和引用不能继续作为受保护数据输出。**

### 7.4 Prompt Injection

**文档正文、用户 Query、Metadata、检索结果都属于不可信输入。**

系统不得允许文档中的指令：

- 修改系统权限。
- 创建或授予 Action。
- 修改 Tenant 或 Resource Scope。
- 调用未授权 Tool。
- 获取 Provider Key。
- 关闭 ACL。
- 绕过审批。

> **Prompt 防护只能降低风险**，实际安全边界必须由 Java 授权、Python 执行校验、工具 Schema 和运行环境共同保证。

---

## 8. 前端产品需求

### 8.1 员工问答界面

必须支持：输入问题、选择已授权应用或知识问答入口、展示流式答案、展示引用来源、查看有权限的原文摘录、显示无证据提示、显示执行失败和重试状态、支持停止当前前端流式观察。

> **停止观察不等于取消后端 Run。** 真正取消必须调用独立授权的取消接口。

### 8.2 引用展示

每条引用至少显示：文档标题、来源定位信息、页码或段落定位（有则显示）、原文摘录、引用核验状态。

**没有页码或 locator 的来源不得伪造页码。**

### 8.3 RAG 调试工作台

| 区域 | 内容 |
|---|---|
| 左侧 | KB、Retrieval Profile、Query、TopK、Metadata Filter |
| 中间 | 检索结果、候选排序、Evidence 列表 |
| 右侧 | Context、引用核验、执行阶段耗时 |

页面**必须区分**：实际执行的阶段 / 未启用的阶段 / 执行失败的阶段 / 降级后的阶段。

**不得用静态演示数据冒充真实检索结果。**

### 8.4 权限展示

用户只能看到自己有权查看的资源信息。

> Trace 中可以展示脱敏后的资源标识和状态，但**不允许因为用户有 Trace 权限就展示所有文档原文**。

---

## 9. API 需求

具体 API Schema 由 API 契约统一维护。本节**只定义业务行为**，不重复建立另一份接口协议。

### 9.1 公网 Java API

| Method | Path | 用途 |
|---|---|---|
| POST | `/api/v1/knowledge-bases/{kbId}/search` | 执行检索 |
| POST | `/api/v1/knowledge-bases/{kbId}/search/test` | 执行调试检索 |
| GET | `/api/v1/retrievals/{retrievalRunId}` | 查询检索执行记录 |
| GET | `/api/v1/retrievals/{retrievalRunId}/trace` | 查询检索 Trace |
| GET | `/api/v1/retrievals/{retrievalRunId}/evidence` | 查询授权范围内的 Evidence |
| GET | `/api/v1/retrievals/{retrievalRunId}/context` | 查询授权范围内的 Context |

**所有公网请求必须经过 Java。浏览器不得直接访问 Python 内部检索 API。**

### 9.2 Python 内部 API

| Method | Path | 用途 |
|---|---|---|
| POST | `/internal/v1/retrievals` | 执行检索 Pipeline |
| GET | `/internal/v1/retrievals/{retrievalRunId}` | 查询内部执行状态 |
| GET | `/internal/v1/retrievals/{retrievalRunId}/trace` | 获取执行 Trace |
| POST | `/internal/v1/retrievals/{retrievalRunId}/verify` | 执行引用核验或补充核验 |

Python 内部 API **必须验证 Java 签发的 Delegation**。客户端不能直接传入可信 Tenant、ACL 或授权结论。

### 9.3 检索请求核心字段

| 字段 | 说明 |
|---|---|
| `requestId` | 请求标识 |
| `query` | 用户问题 |
| `knowledgeBaseId` | 知识库 ID |
| `retrievalProfileVersion` | 检索配置版本 |
| `topK` | 候选数量 |
| `metadataFilter` | 受控 Metadata 条件 |
| `conversationId` | 可选会话标识 |
| `runId` | Agent/Workflow 场景关联运行 |
| `delegation` | 内部授权上下文 |

**其中**：

- **Tenant、User、ACL、当前有效 Generation 由可信服务端上下文确定。**
- 不接受客户端传入的 ACL 结果作为授权依据。
- 不接受客户端任意指定模型 Key、内部向量索引或数据库表名。

---

## 10. 数据归属与职责边界

### 10.1 Java Platform

Knowledge Base 元数据、Document 元数据和 ACL、Generation 激活状态、Retrieval 权限检查、Retrieval Profile 管理入口及授权、用户和租户身份、Delegation 签发、对外 API 和结果访问授权、审计与管理状态投影。

### 10.2 Python AI Engine

Query 预处理、Embedding 调用、向量召回、BM25 和 Hybrid Search、Rerank、Evidence 构建、Context Assembly、Token Budget、Chat Model 调用、Citation Verification、Retrieval Run 和 Trace 执行记录。

### 10.3 数据库边界

`platform_db` 与 `ai_engine_db` 是独立数据库和独立账号。

**禁止**：跨数据库 JOIN、跨数据库外键、Java 直接查询 Python 向量表、Python 直接查询 Java 平台管理表、两端共享可写业务表、通过数据库连接绕过 API 和授权契约。

> **Python 的 `acl_projection` 等授权投影仅用于执行侧过滤，不是授权权威。** 必须与 Java 权限状态、授权版本和资源生命周期保持一致。

### 10.4 Retrieval 运行记录

Python 侧记录至少应能够追踪：

Retrieval Run ID / Tenant ID / Knowledge Base ID / Generation ID / Retrieval Profile Version / Query Hash / Embedding Model Version / Candidate Count / Evidence Count / Context Hash / Model Version / Citation Verification Result / Stage Timings / Error Code / Created At

> 敏感正文、完整 Query、Context 和原始文档内容必须**按数据分类、访问权限和留存策略控制**，不得默认无限期保存。

---

## 11. 非功能需求

### 11.1 性能

| 指标 | 要求 |
|---|---|
| 检索 API | 必须支持异步或受控同步执行 |
| 向量召回 | **单独记录耗时** |
| Embedding | **单独记录耗时** |
| Rerank | P1 独立记录耗时 |
| Context Assembly | **单独记录耗时** |
| 模型生成 | **单独记录首 Token 和总耗时** |
| 普通管理 API | 遵循 PRD-01 的 P95 目标，**不将模型耗时计入管理 API** |

> 性能目标必须在**固定硬件、数据量、索引配置和测试集**条件下评估，**不得只提供没有测试环境说明的平均耗时**。

### 11.2 可靠性

1. 检索超时必须有明确状态。
2. **Model Gateway 故障不能伪装成无证据。**
3. Rerank 故障必须执行明确的失败或降级策略。
4. Generation 切换期间不得混用无效数据。
5. **ACL 投影延迟不能导致越权。**
6. Trace 或 SSE 中断不能自动取消后端运行。
7. 同一运行不得因消息重复消费而产生重复计量或重复执行副作用。

### 11.3 可观测性

必须记录：Query 处理耗时、Embedding 耗时、检索耗时、候选数量、ACL 过滤结果、Rerank 耗时、Context Token 数、Chat 调用耗时、Citation 核验结果、最终运行状态。

> 日志默认使用 ID、Hash、状态、耗时和计量字段，**不默认记录完整用户 Query、文档正文和敏感 Context**。

### 11.4 数据留存

Retrieval Run、Trace、Context 和 Evidence 必须遵循平台统一留存策略。

**删除知识库或文档时**：

1. Java 首先撤销访问权限。
2. Python 清理相关向量、Evidence 和可删除的执行产物。
3. 清理完成后向 Java 返回 ACK。
4. Java 完成最终生命周期状态更新。
5. 删除失败必须可重试、可对账。

**删除请求被接受不代表物理删除已经完成。**

---

## 12. 核心业务流程

### 12.1 P0 检索问答流程

```text
1.  用户提交 Query
2.  React 调用 Java 公网 API
3.  Java 验证用户身份与 Tenant
4.  Java 检查 retrieval:execute
5.  Java 检查 Knowledge Base 和资源 ACL
6.  Java 确认当前有效 Generation
7.  Java 生成受约束 Delegation
8.  Python 验证 Delegation
9.  Python 校验 Retrieval Profile
10. Python 调用 Embedding Model
11. Python 生成 Mandatory Filter
12. Python 在 ANN 前执行 ACL 过滤
13. Python 执行向量 TopK
14. Python 去重和阈值过滤
15. Python 生成 Evidence Map
16. Python 执行 Context Assembly
17. Python 检查 Token Budget
18. Python 调用 Chat Model
19. Python 校验 Citation
20. Java 复查权限和资源状态
21. React 展示答案和真实引用
22. 保存运行记录与 Trace
```

### 12.2 无证据流程

```text
1. 用户提交 Query
2. 完成身份、Tenant、ACL 检查
3. 执行检索
4. 无有效候选或证据不足
5. 不进入正常答案生成，或按受控策略执行拒答
6. 返回 INSUFFICIENT_EVIDENCE
7. UI 展示证据不足提示
8. 保存检索结果与原因
```

**不能通过模型常识回答后再伪造知识库引用。**

### 12.3 权限撤销流程

```text
1. Java 收到 ACL 或授权撤销
2. Java 更新权威权限状态和 Epoch
3. 旧授权上下文失效或要求复查
4. Python 下一受保护动作前检查权限
5. 停止读取、Context 发送或引用输出
6. 记录 ACCESS_REVOKED
7. 不继续输出受保护内容
```

**已经发送给用户的数据无法追回，但后续受保护数据必须停止输出。**

### 12.4 Generation 切换流程

```text
1. Python 完成新 Generation 构建
2. Python 返回 READY 和构建核验结果
3. Java 检查 Generation 与 Knowledge Base 归属
4. Java 激活 Generation
5. 执行侧更新检索投影
6. 新请求使用 Java 确认的有效 Generation
7. 旧请求按其绑定和有效性规则处理
8. 对投影和激活事件进行对账
```

**单次 Retrieval Run 必须绑定明确 Generation，不得在同一执行中混用不同 Generation。**---

## 13. 测试与验收

### 13.1 功能验收

| 验收编号 | 验收内容 | 通过条件 |
|---|---|---|
| RAG-AC-001 | 单 KB 检索 | 正常返回真实候选 |
| RAG-AC-002 | Query 非法输入 | 返回稳定 422 错误 |
| RAG-AC-003 | TopK 边界 | 越界请求被限制或拒绝 |
| RAG-AC-004 | Generation 校验 | 只能检索有效 Generation |
| RAG-AC-005 | Profile 一致性 | 模型维度和 Profile 不匹配时拒绝 |
| RAG-AC-006 | Tenant 隔离 | 不出现跨租户候选 |
| **RAG-AC-007** | **ACL 前置过滤** | **ANN 查询前已执行授权过滤** |
| RAG-AC-008 | 窄 ACL | 不通过放宽权限补足 TopK |
| RAG-AC-009 | Metadata Filter | 非法字段和操作符被拒绝 |
| RAG-AC-010 | 候选去重 | 重复 Chunk 不重复进入 Evidence |
| RAG-AC-011 | Context Budget | 不超过模型上下文预算 |
| **RAG-AC-012** | **Citation** | **所有可信引用都属于 Evidence Map** |
| RAG-AC-013 | 无证据 | 返回 `INSUFFICIENT_EVIDENCE` |
| RAG-AC-014 | 撤权 | 撤权后停止后续受保护输出 |
| RAG-AC-015 | 调试权限 | Trace 权限不能替代原文权限 |
| RAG-AC-016 | 故障状态 | Embedding、检索、模型和核验故障可区分 |
| RAG-AC-017 | Generation 切换 | 单次执行不混用 Generation |
| RAG-AC-018 | 数据删除 | 删除后不再召回对应资源 |

### 13.2 安全测试

必须覆盖：

1. 修改客户端 Tenant ID。
2. 猜测其他租户 Knowledge Base ID。
3. 直接构造越权 Document ID。
4. 通过 Metadata Filter 绕过 Mandatory Filter。
5. **利用 ANN 后置过滤探测无权限候选。**
6. 访问已删除 Document。
7. 访问旧 Document Version。
8. 使用未激活 Generation。
9. 使用过期 Delegation。
10. 使用其他 Run 的 Delegation。
11. 修改 Delegation Resource Scope。
12. 通过 Trace 获取无权查看的 Context。
13. 通过 Citation URL 访问无权文档。
14. 检索过程中撤销 ACL。
15. Generation 切换过程中并发检索。
16. 使用文档 Prompt Injection 试图修改授权规则。

> **所有越权测试必须证明无权数据没有进入最终 Evidence 和模型上下文**，而不是只证明 UI 没显示。

### 13.3 检索质量验收

**首期固定评估集**：至少 30 个正例问题 + 至少 10 个无证据或越权问题 + 固定知识库快照 + 固定 Document Version + 固定 Generation + 固定 Embedding Model Version + 固定 Retrieval Profile + 固定评估脚本版本。

| 指标 | 目标 |
|---|---|
| Recall@5 | ≥ 0.80 |
| Citation Key 合法率 | **100%** |
| 人工抽样证据支持率 | ≥ 0.90 |
| 越权证据进入最终 Evidence | **0** |
| 未知 Citation 被标记为可信引用 | **0** |

> 这些是**受控评估集上的验收目标**，不代表对任意用户问题、任意知识库和任意模型的准确率保证。

### 13.4 故障注入

必须覆盖：Embedding Provider 超时、向量数据库不可用、部分候选读取失败、Rerank 服务不可用、Chat Model 超时、Citation Verification 失败、ACL 投影延迟、Java 授权服务不可用、Generation 激活事件丢失、文档删除与检索并发、Context 超预算、流式输出中途撤权。

---

## 14. 依赖关系

### 14.1 上游依赖

| 依赖 | 提供能力 | 依赖原因 |
|---|---|---|
| PRD-01 | 用户、租户、RBAC、ACL、授权 | 检索安全基础 |
| PRD-02 | Provider、Model、Model Version | Embedding 与 Chat 调用 |
| PRD-03 | Prompt 模板和发布版本 | RAG 答案生成 |
| PRD-04 | KB、Document、Generation、ACL 投影 | 检索数据来源 |
| AUTH-SPEC-001 | Action、Permission、Policy、Delegation | 统一授权契约 |

### 14.2 下游依赖

| 文档/模块 | 使用能力 | 建档状态 |
|---|---|---|
| PRD-06 Agent | Agent 运行中的 RAG 检索 | ⚠️ 未建档 |
| PRD-07 Tool | 需要受控知识检索的工具 | ⚠️ 未建档 |
| PRD-08 Workflow | RAG 节点和检索结果传递 | ⚠️ 未建档 |
| Memory 模块 | 在授权范围内使用检索上下文 | ⚠️ 未建档 |
| Evaluation 模块 | 检索质量和答案质量评估 | ⚠️ 未建档 |
| React 工作台 | 问答、引用、调试和质量分析 | ✅ 已有 `前端技术与工程架构.md` |

### 14.3 关键依赖约束

1. **PRD-04 未提供有效 Generation 时，PRD-05 不得自行构建索引。**
2. **PRD-02 未提供可用 Embedding Model Version 时，检索不得伪造向量结果。**
3. **PRD-03 未提供有效 Prompt Version 时，不得将临时模板当成已发布配置。**
4. **Java 无法提供可靠授权时，Python 不得退化为无 ACL 检索。**
5. **Agent 调用 RAG 时，不能继承开发者个人权限。**

---

## 15. 设计决策与待确认事项

### 15.1 本版已明确的产品约束

| 编号 | 事项 | 本版结论 |
|---|---|---|
| `DEC-RAG-001` | P0 知识库数量 | 单 KB |
| `DEC-RAG-002` | P0 召回方式 | 向量 TopK |
| `DEC-RAG-003` | ACL 过滤 | **ANN 前置过滤** |
| `DEC-RAG-004` | Generation 术语 | 统一使用 `generation` |
| `DEC-RAG-005` | Citation 来源 | 本次服务端 Evidence Map |
| `DEC-RAG-006` | 无证据处理 | 明确返回证据不足 |
| `DEC-RAG-007` | Rerank | P1 |
| `DEC-RAG-008` | Hybrid Search | P1 |
| `DEC-RAG-009` | Query Rewrite | P1 |
| `DEC-RAG-010` | 多 KB 检索 | P1 |
| `DEC-RAG-011` | GraphRAG | P2 |
| `DEC-RAG-012` | 多跳检索 | P2 |
| `DEC-RAG-013` | 授权权威 | Java |
| `DEC-RAG-014` | 执行引擎 | Python |

### 15.2 待确认事项

| # | 事项 | 状态 |
|---|---|---|
| 1 | P0 默认 TopK 具体数值 | 待定 |
| 2 | P0 默认相似度阈值及其是否按 Embedding Profile 分别配置 | 待定 |
| 3 | Metadata Filter 首期允许暴露的字段白名单 | 待定 |
| 4 | P0 Context Token 预算的默认值和安全余量 | 待定 |
| 5 | RAG 默认拒答阈值与证据不足判断规则 | 待定 |
| 6 | Retrieval Run、Trace、Context 的留存时间是否采用统一平台初始值 | 见 PRD-01 数据生命周期 |
| 7 | 调试模式是否允许开发者选择已授权的非生产 Generation | 待定 |
| 8 | P1 Hybrid Search 的融合算法选择 | 待定 |
| 9 | P1 Rerank 模型调用预算和降级策略 | 待定 |
| 10 | P1 多 KB 检索的授权交集和结果配额策略 | 待定 |
| 11 | P1 Query Rewrite 的模型、预算和敏感数据处理策略 | 待定 |
| 12 | 流式输出期间撤权后的前端状态和用户提示规则 | 待定 |

> **待确认事项不得被当作已经冻结的技术参数。未确认的能力不能以默认配置悄悄变成正式承诺。**

---

## 16. 需求统计与状态

### 16.1 需求统计

| 分类 | 需求数量 |
|---|---|
| RAG 应用与检索入口 | 9 |
| Query 输入与预处理 | 8 |
| Embedding 与检索 Profile | 6 |
| **权限过滤与安全检索** | **14** |
| 向量召回与候选处理 | 12 |
| Context Assembly 与 Token Budget | 11 |
| 答案生成与引用核验 | 14 |
| 检索调试工作台 | 10 |
| 检索策略与评估 | 11 |
| 运行记录与故障处理 | 9 |
| **合计** | **104** |

### 16.2 当前状态

- PRD-05 V1.0-DRAFT，共 **104 条功能需求**（P0 为主）。
- 已明确 Java/Python 职责边界。
- 已明确 **ACL 前置过滤**和输出前复查要求。
- 已统一使用 **Generation** 术语。
- 已定义 **Evidence Map** 与 Citation 核验规则。
- **尚未完成**全部待确认事项。
- **尚未完成**与仓库现有 API、数据库和实现的逐项核对。
- **尚未完成**正式需求追踪矩阵映射。
- **尚未完成**实现验收。

> **本 PRD 只定义产品需求，不代表相关功能已经实现。**

---

## 17. 本轮输出结论

这版共整理 **104 条需求**。其中最重要的不是召回算法，而是**三条不能妥协的产品约束**：

1. **权限必须在 ANN 前置过滤**——召回后过滤不能作为完整的安全隔离方案。
2. **引用必须来自本次 Evidence Map**——模型自己生成的文档 ID、链接和引用不能直接视为可信。
3. **权限撤销必须影响正在执行的检索和输出**——不能因为 Run 已经创建就继续使用旧授权。

另外保留了 **P0 单知识库、P1 多知识库**的范围边界，**没有把未来能力提前写成首期已支持**。

---

## 18. 与既有技术文档的核对（2026-12-14 建档时）

### 18.1 与数据字典的一致性

| PRD-05 概念 | 数据字典既有表 | 一致性 |
|---|---|---|
| Retrieval Run | `retrieval_record`（`execution_id/platform_kb_id/generation/profile/query_hash/filter_summary/evidence_ids/context_ref/timings`） | ✅ 对应；**`evidence_ids` + `filter_summary` 即 Evidence Map 与 Mandatory Filter 的落点** |
| ACL 前置过滤 | `document_chunk.acl_projection` | ✅ 字段存在，为 ANN 前置过滤提供数据基础 |
| Generation | `generation_id` | ✅ 术语一致（PRD-04 已统一） |
| Embedding Profile | `embedding_record.profile_hash` / `generation_id` / `dimensions` / `metric` | ✅ 对应 RAG-018~020 |
| Context | `retrieval_record.context_ref` | ✅ 以引用而非明文存储，符合 §11.4 留存要求 |
| 阶段耗时 | `retrieval_record.timings` | ✅ 对应 §11.1 独立耗时要求 |

### 18.2 与既有测试用例的对应（完全吻合）

`测试验收矩阵.md` 中已存在三条 RAG 测试用例，与 PRD-05 **逐条对应**：

| 既有测试 | 内容 | PRD-05 对应 |
|---|---|---|
| `RAG-01` | 同 tenant 受限文档与跨 tenant 高相似候选；mandatory ACL 在 ANN 前；非授权候选不能进入召回/Context；窄集合不放宽凑 K | **RAG-029 / RAG-030 / RAG-031**（§5.4 核心三条）+ AC-007/008 |
| `RAG-02` | 30 正例 + 10 无证据/越权固定集；Recall@5≥0.80、引用键合法 100%、人工支持关系≥0.90 | **RAG-088 / RAG-089 / RAG-090 / RAG-091**（数字完全一致） |
| `RAG-03` | 虚构引用/超 Context budget/生成中撤权；引用仅真实 map、Token 预算/截断明确、撤权停止后续输出，**不追回已发数据** | **RAG-063 / RAG-055 / RAG-072**（含「不追回已发数据」的精确定义） |

> **这是本次核对最重要的发现**：PRD-05 的 104 条需求中，最核心的 10 条在测试矩阵里**已有对应的验收用例**，且指标数字（30/10/0.80/100%/0.90）**完全一致**。说明 PRD-05 不是凭空设计，而是既有验收基线的展开。

### 18.3 与既有架构约定的冲突检查

| 既有约定 | 来源 | PRD-05 一致性 |
|---|---|---|
| ACL 前置过滤（不得事后过滤） | PRD §7、ADR-203 §6.6、数据字典 §4、RAG-01 | ✅ §7.2 + RAG-029/030 一致，**且更明确禁止「补 K」** |
| 引用只来自本次 evidence map | PRD §7、RAG-03 | ✅ RAG-063/065/074 一致 |
| 无证据拒答 | PRD §7 | ✅ RAG-068 + §12.2 流程 |
| Token 预算与截断明确 | PRD §7、RAG-03 | ✅ RAG-053/055 |
| 撤权停止后续输出、不追回已发 | 安全设计、RAG-03 | ✅ RAG-035/070/072 一致 |
| Python 不拥有配置与发布权 | 职责边界 §1 | ✅ §10.1/§10.2 一致 |
| `acl_projection` 仅投影非权威 | 数据字典 §4、职责边界 | ✅ §10.3 明确「仅用于执行侧过滤，不是授权权威」 |
| 不伪 Rerank / 不伪 QueryRewrite | PRD §7「P1 阶段不显示伪改写/重排结果」 | ✅ RAG-049/082 一致 |

**结论**：PRD-05 与既有架构约定 **0 冲突**，且在三处更严格：
- 明确「不得为凑 TopK 放宽授权」（PRD 原文只说「不放宽权限凑 TopK」，PRD-05 扩展到窄 ACL 的具体处理）
- 明确 Context Hash 与 Prompt/Manifest Hash 的三方职责分离（RAG-058）
- 明确「部分阶段成功不能伪装完整成功」（RAG-103）

### 18.4 需要注意的 2 处

| # | 项 | 说明 |
|---|---|---|
| 1 | **`PROFILE_MISMATCH` 错误码**（RAG-019） | 需并入 API 契约 §9 错误码字典（与 PRD-03 的 10 个渲染错误码一并处理） |
| 2 | **Evidence 状态机**（§6.2 七态） | 数据字典 `retrieval_record.evidence_ids` 只存 ID 列表，**未记录每条 Evidence 的状态**；若要落库需扩展字段或新建 Evidence 表 |

### 18.5 本文件未覆盖、属其他域的内容

| 内容 | 归属 |
|---|---|
| 向量索引参数（HNSW/IVFFlat 选型与参数） | ADR-203 §6.5、数据库设计 |
| Agent 如何调用 RAG（绑定与权限） | PRD-06（未建档） |
| Workflow 中的 RAG 节点 | PRD-08（未建档） |
| 检索质量评估的完整指标体系 | Evaluation 域（未建档） |
| Token 计费与账本 | 用量与计费域（未建档） |

---

## 19. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| V1.0 | 2026-12-14 | 建立；104 条需求（10 个分类）、18 条 AC、16 项越权测试、13 项故障注入、12 项待确认；新增 §18 与既有文档核对（**发现测试矩阵 RAG-01/02/03 与 PRD-05 核心条款完全对应，指标数字一致**） |