# ADR-201：Java Platform 与 Python AI Engine 权威职责边界

| 元数据 | 值 |
|---|---|
| ADR ID | ADR-201 |
| 标题 | Java Platform 与 Python AI Engine 权威职责边界 |
| 版本 | V3.0.0-draft |
| 决策状态 | CONFIRMED（沿用 V2.0-DUAL 汇总决策；尚未 CLOSED） |
| 文档状态 | DRAFT |
| 适用基线 | V2.0-DUAL |
| Owner | UNASSIGNED，待项目负责人指定 |
| Reviewer | UNASSIGNED |
| Approver | UNASSIGNED |
| 决策日期 | 2026-12-10（依据现有架构决策记录） |
| 本记录整理日期 | 2026-12-11 |
| 上游依据 | V2.0-DUAL《架构决策记录》《Java-Python职责边界》《系统架构设计》《数据字典》《ER图》《API契约》《核心业务流程》 |
| 关联追踪 | GOV-TRACE-001：TR-001、TR-002、TR-003、TR-005～TR-025 |
| 关联决策 | ADR-202、ADR-203、ADR-204、ADR-205、ADR-206、ADR-207、ADR-208、ADR-209、ADR-210、ADR-212 |

> **状态说明：** V2.0-DUAL 架构决策汇总表将 ADR-201 记为“设计已定”。本独立记录据此保留 `CONFIRMED`，但没有证据证明本决策已完成代码实现、集成验证、生产验收或治理签署，因此不得标记 `IMPLEMENTED`、`VERIFIED`、`ACCEPTED` 或 `CLOSED`。

---

## 1. 决策摘要

采用 Java Platform 与 Python AI Engine 双后端职责分离架构：

- **Java Platform 是平台管理与治理事实的唯一权威方**：负责用户、租户、组织、RBAC/ACL、Provider/Key/Model/Prompt/Agent/Tool/Workflow/KB 等配置元数据及版本发布、平台任务控制、授权与审批、预算/计价策略、唯一 Usage Ledger、审计策略与平台生命周期。
- **Python AI Engine 是 AI 执行事实的唯一权威方**：负责模型调用、文档扫描/解析/切分、Embedding、RAG 检索、Agent/Tool/Workflow Runtime、执行租约、attempt、Checkpoint、实际执行状态、执行事件、Usage 原始事实及评估执行。
- **React 只负责交互与展示**：浏览器访问 Java 公网 API；不直接访问 Python 内部 API，不持有 Provider Key，不自行决定权限或执行状态。
- 两个后端通过受控 API、短期授权上下文、Manifest/Hash、Outbox/Inbox 与事件协议协作；禁止跨库 join、跨库外键、共享表和对方数据库账号读取。
- Java 对平台管理事实负责，Python 对真实执行事实负责；Java 的任务状态是控制意图和执行状态投影，不得成为第二套执行状态机。

本决策不要求按业务模块拆分为大量微服务。V2.0-DUAL 的部署基线为 Java API、Python API、Python Worker 三个独立进程/部署单元，后端内部先采用模块化单体。具体部署形态由 ADR-202 负责。

## 2. 背景与问题

项目从旧有单后端/原型形态演进为 Java + Python 双后端平台。平台同时包含企业管理能力和 AI 执行能力：

- 企业管理侧需要稳定的租户、用户、角色、权限、配置发布、密钥治理、审批、审计、任务管理和费用账本。
- AI 执行侧需要模型与向量计算生态、Python AI 框架、Agent/Workflow Runtime、文档处理、Checkpoint、异步执行和执行事实记录。
- React 前端需要统一、可控的公网入口，不能绕过平台授权直接访问内部执行服务。
- 若两个后端同时维护用户/配置/权限/账本或同时维护执行状态，将形成双真源、状态竞争和难以审计的跨服务一致性问题。
- 若两个后端共享数据库表或直接跨库查询，将使服务边界、权限隔离、迁移和独立扩展失去意义。

因此必须明确：谁拥有哪类事实、谁能改变状态、如何跨边界传递信息，以及在部分失败时如何保持一致性。

## 3. 决策驱动因素

按重要性排序：

1. **权威归属唯一**：每类管理或执行事实只有一个写入权威方。
2. **安全与租户隔离**：不能依赖浏览器自报身份、裸 Header 或共享数据库账号。
3. **执行事实可信**：真实执行状态、Checkpoint、Tool 副作用结果由执行方记录。
4. **可审计与可对账**：跨服务消息可去重、重放、补偿和核验。
5. **技术生态适配**：Java 承担企业平台治理，Python 承担 AI Runtime。
6. **可渐进迁移**：保留现有 Python 原型作为迁移来源，不通过删除原型制造“已迁移”假象。
7. **可独立扩展**：AI Worker 可按执行负载扩容，而不要求平台管理服务同步扩容。

## 4. 候选方案

### 4.1 方案 A：Java 统一实现平台与 AI Runtime

Java 同时负责平台管理、模型调用、RAG、Agent 和 Workflow。

- 优点：单一语言和运行时，部分内部调用与部署关系简单。
- 缺点：不能充分利用项目确定的 Python AI 生态；Java 管理层与 AI 执行层耦合；需要在 Java 侧重复建设 AI Runtime 能力。

### 4.2 方案 B：Python 统一实现平台与 AI Runtime

Python 同时负责租户、权限、配置、发布、AI 执行和计量。

- 优点：AI Runtime 集成路径较短。
- 缺点：与项目确定的 Java 后端方向冲突；企业平台治理和 AI 执行边界混合；无法满足当前双后端目标。

### 4.3 方案 C：Java 管理治理，Python 执行 AI，React 只访问 Java

两端按事实归属分工，跨服务通过明确契约协作。

- 优点：权威边界清楚；Java 与 Python 可独立演进；执行事实不被管理投影覆盖；前端入口统一；可逐步迁移。
- 代价：需要维护跨服务身份/授权、Manifest/Hash、事件投递、投影、对账和故障恢复机制；分布式一致性复杂度更高。

## 5. 决策

<badge color="success">CONFIRMED</badge>

选择**方案 C：Java Platform 管理与治理，Python AI Engine 执行 AI，React 仅访问 Java 公网 API**。

### 5.1 Java Platform 唯一职责

| 领域 | Java 权威职责 | 不应承担的职责 |
|---|---|---|
| 身份与租户 | 用户、租户、组织、成员、RBAC、ACL、禁用与撤权 | 不让 Python 创建或修改平台身份 |
| Provider/Key/Model | Provider 配置、Key 加密/轮换/禁用、模型能力与版本、路由策略版本 | 不实现实际模型推理 |
| Prompt | 模板、变量定义、版本、发布和权限 | 不作为模型执行 Runtime |
| Knowledge Base/Document | KB/文档元数据、对象归属、ACL、版本指针、生命周期和删除政策 | 不实现解析、切片、Embedding 或 RAG Runtime |
| Agent | Agent 配置、工具/知识绑定、版本、发布、权限 | 不执行 LangGraph Agent 循环 |
| Tool/MCP | Tool 注册、Schema、版本、审核、风险分级、连接策略与审批策略 | 不因 Python 执行需要而允许其自注册或扩大权限 |
| Workflow | Workflow 定义、布局、版本、资源绑定、发布入口和任务查询 | 不拥有实际节点执行状态 |
| Conversation/Memory | 私有会话元数据、所有权、可读范围、保留与删除政策 | 不成为消息正文/上下文/记忆执行存储的第二真源 |
| Task/Run | 接收用户意图、创建平台任务、授权取消/恢复、状态投影 | 不伪造 Python 实际执行终态 |
| Evaluation | 数据集元数据、权限、评估任务和报表 | 不执行模型/RAG/Agent 评估计算 |
| Billing/Usage | 配额与计价策略、价格版本、唯一 Usage Ledger、币种和账单对账 | 不创建第二份 AI 执行 Usage 事实 |
| Audit/Monitoring | 审计策略、受权查询、平台指标与告警管理 | 不替代 Python 的运行事实与 Trace 事件 |

### 5.2 Python AI Engine 唯一职责

| 领域 | Python 权威职责 | 不应承担的职责 |
|---|---|---|
| Model Runtime | 实际 Chat/Embedding/Rerank 调用、Provider 协议适配、有限重试/降级 | 不管理 Provider 主配置或 Key 生命周期 |
| Document Processing | 文件扫描、解析、切分、索引构建、Embedding | 不拥有平台文档元数据和 ACL 决策 |
| RAG | 检索、重排、Context 组装、证据与引用生成 | 不自行扩大租户/用户可检索范围 |
| Agent Runtime | Agent 循环、工具调度、预算执行、Checkpoint | 不发布或修改 Java 管理的 Agent 配置 |
| Tool Runtime | 在已授权能力范围内发现/执行 Tool、校验输出、记录副作用事实 | 不自行注册工具、授予权限或批准高风险操作 |
| Workflow Runtime | 执行图校验、确定性节点、分支/并行、审批等待与恢复 | 不管理 Workflow 配置主对象与发布指针 |
| Conversation Runtime | 消息、上下文、摘要、Memory 策略执行与检索 | 不决定会话所有权、跨用户可见性和删除政策 |
| Execution | 执行租约、Worker claim、attempt、Checkpoint、真实状态与事件 | 不创建平台用户任务或覆盖 Java 平台账本 |
| Evaluation Runtime | 模型/RAG/Agent 评估执行、结果与误差事实 | 不管理数据集权限和平台报表访问权限 |
| Usage Facts | 按实际模型调用 attempt 产生 Usage 原始事实 | 不维护第二个权威计费账本 |

### 5.3 React 前端职责

- 通过 Java `/api/v1/**` 公网 API 完成身份、配置、管理、运行创建、查询、SSE 观察和用户交互。
- 不直接访问 Python `/internal/v1/**`。
- 不保存 Provider Key、长期 Delegation、审批 Token 或可绕过 Java 的内部凭据。
- 页面上的按钮、角色标签和前端预校验不构成后端授权；所有操作由 Java 校验，Python 在受保护执行动作前按协议复查。
- 前端展示的运行状态必须区分 Java 平台任务投影和 Python 执行事实，不将投影延迟隐藏成实时事实。

## 6. 权威数据与数据库边界

### 6.1 数据库归属

| 数据库 | 权威方 | 主要数据 |
|---|---|---|
| `platform_db` | Java Platform | tenant/user/RBAC/ACL、Provider/Key/Model/Prompt/Agent/Tool/Workflow/KB/Document 元数据、Platform Task、Approval、Usage Ledger、Audit、Platform Outbox/Inbox |
| `ai_engine_db` | Python AI Engine | Engine Execution/Step/Checkpoint、Document Chunk/Embedding/Generation索引数据、Retrieval、Agent/Tool/Workflow Execution、Conversation Context/Message/Memory、Evaluation Result、Usage Event、Engine Event/Outbox/Inbox |

V2.0-DUAL 的数据库目标是 PostgreSQL 同一实例下的两个独立数据库与独立账号；`pgvector` 位于 `ai_engine_db`。不默认增加 MySQL 第三数据库引擎。具体数据库部署和版本属于 ADR-203/相关数据库设计的细化范围。

### 6.2 强制隔离规则

1. 不共享业务表。
2. 不跨数据库 JOIN。
3. 不建立跨数据库 Foreign Key。
4. Java 数据库账号不得读取 `ai_engine_db`。
5. Python 数据库账号不得读取 `platform_db`。
6. 两端只能通过 API、Manifest/Hash、事件和受控对账协议交换必要信息。
7. 跨库 ID 是弱引用，接收方必须验证 tenant、资源类型、版本、Hash 和授权上下文。
8. 不得把“同一 PostgreSQL 实例”误解为“共享数据库权限”。
9. 正式隔离必须由数据库账号/权限与集成负例测试证明，不能仅由 ER 图或文档声明证明。

### 6.3 关键对象的双侧关系

| Java 管理对象 | Python 执行/数据对象 | 关系与约束 |
|---|---|---|
| `platform_task.run_id` | `engine_execution.run_id` | 同一 Run 关联；Manifest/Hash、命令去重、事件投影和对账 |
| `ai_document_version` | `document_chunk` / `embedding_record` | 通过 Document Version、Embedding Profile、Index Generation 和 READY/Activate/Delete ACK 协议关联 |
| `ai_agent_version` / `ai_tool_version` | `agent_execution` / `tool_execution` | 冻结版本绑定；运行期授权动态复查；审批票据绑定参数 Hash 并一次消费 |
| `ai_workflow_version` | `workflow_execution` | 绑定 definitionHash；恢复时使用原版本 |
| `ai_conversation` | `conversation_context` / `engine_message` / `memory_record` | Java 管所有权、可见性、保留与删除；Python 管正文、上下文和记忆执行数据 |
| `ai_evaluation_job` | `evaluation_result` | Java 管数据集权限和任务；Python 执行并回报结果 |
| `ai_usage_record` | `engine_usage_event` | Python 产生事实；Java 按 callId/attempt 去重形成唯一账本；UNKNOWN 可补报 |

## 7. 跨服务协作约束

### 7.1 身份与授权

- 服务身份不等于用户授权。
- Java 是身份、租户、角色、ACL、审批与授权决策的权威方。
- 内部服务通道使用 mTLS 与短期签名 Delegation；Delegation 必须绑定 issuer、audience、tenant、user、run、manifestHash、allowedActions、resourceScopes、authEpoch、签发/过期时间和唯一标识。
- Python 不接受裸 `role`、任意 `userHeader` 或模型生成的授权范围。
- Python 在受保护动作前向 Java 检查当前授权；Java 不可用时受保护操作 fail-closed。
- Provider Key 由 Java 管理；Python 仅获取同 tenant/run/modelVersion/purpose 绑定的最小短期秘密租约。

### 7.2 配置发布与运行冻结

- Java 保存配置版本和发布指针。
- 运行创建时生成冻结 Manifest，包含准确版本 ID、定义 Hash、资源绑定、非秘密配置、deadline 和预算。
- Python 执行前校验 Manifest 与 Hash；Workflow/Agent 校验回执绑定同一 Hash。
- 已发布版本内容不可原地修改；运行期间不查询“最新配置”替换已绑定版本。
- 配置冻结不等于权限冻结：工具禁用、ACL 撤销、用户/租户禁用必须在下一受保护动作和输出前复查。

### 7.3 任务、执行与事件

- Java `platform_task` 管理用户意图、平台排队/控制状态和执行状态投影。
- Python `engine_execution` 管真实执行状态、租约、attempt、Checkpoint 和终态。
- Java 创建 Task/Outbox；Python消费命令并执行；Python通过事件/Outbox回报事实；Java去重后更新投影和账本。
- 使用至少一次投递、Inbox/Outbox、稳定 commandId/eventId、幂等消费、序号和对账。
- 不承诺跨库或端到端 exactly-once。
- Java 不得仅凭超时或取消请求将仍在执行的 Python Run 标记为终态。
- 外部写操作结果不确定时，Python记录 `ToolExecution.UNKNOWN` 并先核验，不盲目重放副作用。

### 7.4 文档、索引和删除

- Java 控制文档元数据、ACL、版本指针和生命周期。
- Python 管扫描、解析、切分、Embedding、Index Generation、检索与引用。
- 新索引 Generation 由 Python 构建和核验；Java控制面决定激活元数据指针；Python接收激活命令更新检索副本。
- Java 将对象标记 `DELETING` 时立即撤权；Python按稳定 commandId 清理 Chunk、Embedding 和相关执行产物并 ACK；Java收到 ACK 后才可最终 `DELETED`。
- 删除失败或 ACK 丢失时保留待办并通过对账修复；不能因旧索引/缓存仍存在而继续授权访问。

### 7.5 Usage 与计量

- Python 对每次模型调用 attempt 产生 Usage Event 事实，区分 Provider 实际值、估算值和未知值。
- Java 按 tenant/call/attempt 等幂等键形成唯一 Usage Ledger，并应用价格版本和币种规则。
- UNKNOWN 不得记为零；不得将 Python Usage Event 视为第二份计费账本。
- 补报、重复、乱序和价格版本差异必须有可审计处理规则。

## 8. 失败模式与降级边界

| 故障 | 必须行为 | 禁止行为 |
|---|---|---|
| Python API/Worker 不可用 | Java 管理、授权和审计能力可继续；AI 任务显示明确排队/失败/阻塞状态 | 宣称 AI 运行仍正常或伪造执行终态 |
| Java 授权服务不可用 | Python 对受保护动作 fail-closed | 使用过期角色缓存继续高风险 Tool/RAG 访问 |
| MQ 延迟/重复/乱序 | Outbox 重投、Inbox 去重、序号投影、对账 | 假设只投递一次或直接覆盖新状态 |
| Java 投影落后 | 以 Python 执行事实核验并补投影 | 将投影状态当作真实执行状态 |
| Worker 租约过期 | 新 Worker 使用 fencing token 接管；旧 Worker 提交被拒绝 | 仅依赖进程存活状态或 Redis 锁 |
| 外部 Tool 结果未知 | 标记 UNKNOWN，按业务键查询/核验 | 盲目重试外部写请求 |
| 文档删除未完成 | 保持 DELETING、撤权、重试清理和对账 | 提前显示最终删除完成或继续召回旧证据 |
| Usage 事件丢失/重复 | 通过 Outbox/对账补报，Java 幂等入账 | 以“没有事件”推断零费用 |

## 9. 明确不在本 ADR 决策范围内

以下事项由相关 ADR、架构/数据库/API/安全文档继续细化，本 ADR 不替代它们：

- 三个进程的部署拓扑、模块化单体边界、扩容策略：ADR-202。
- PostgreSQL 版本、两库物理部署、账号权限和 pgvector 细节：ADR-203 及 DB 文档。
- 浏览器公网入口与内部 API 认证边界：ADR-204。
- Manifest、版本发布、Hash 与校验回执协议：ADR-205。
- mTLS、Delegation、授权撤销与 epoch：ADR-206。
- Approval 票据和 CAS 一次消费：ADR-207。
- Outbox/Inbox、事件投递、任务与执行恢复：ADR-208。
- Provider Key 信封加密与秘密租约：ADR-209。
- RAG ACL 前置过滤和输出前复查：ADR-210。
- 首版 Workflow/Agent 节点范围：ADR-211。
- Run 创建与 SSE 观察/重放：ADR-212。
- 文档先行、任务卡迁移与原型保留：ADR-213。

这些 ADR 可以细化本决策，但不得反向改变“管理事实由 Java 权威、执行事实由 Python 权威”的基本边界；如需改变，必须创建新的替代 ADR 并完成影响分析。

## 10. 影响分析

| 影响域 | 影响 | 必须同步的文档/资产 |
|---|---|---|
| PRD | 产品功能必须区分平台管理能力与 AI 执行能力 | PRD、需求追踪矩阵 |
| Java 架构 | Java 聚焦控制面、治理、授权、投影和账本 | Java平台服务架构、模块划分 |
| Python 架构 | Python 聚焦执行、RAG、Runtime、事件和事实 | Python AI架构、Agent工具与记忆、RAG、Workflow |
| React | 浏览器只访问 Java，状态展示区分投影与执行事实 | 前端架构、API Client、SSE |
| 数据库 | 双库、独立账号、表归属和弱引用 | 数据字典、ER图、DDL/Migration、集成测试 |
| API/Event | 内部授权、Manifest、命令/事件、对账协议 | API契约、事件Schema、契约测试 |
| 安全 | Delegation、动态授权、秘密租约、ACL、删除 | 安全设计、威胁模型、安全测试 |
| 测试 | 跨库拒绝、授权撤销、重复乱序、UNKNOWN、删除 ACK | 测试验收矩阵、自动化测试 |
| 部署运维 | Java/Python独立部署、故障边界、可观测与恢复 | 部署架构、Runbook、监控告警 |
| 迁移 | 保留 Python 原型，按任务卡迁移，不宣称已有 Java 实现 | 现状与迁移、开发任务清单 |

## 11. 验证与验收标准

本节定义未来验证标准，不表示验证已经执行。

### 11.1 架构边界验证

- [ ] Java 与 Python 分别拥有明确的模块和写入权限清单。
- [ ] 同一业务事实不存在两个可写权威方。
- [ ] React 构建产物和运行时网络请求不存在直连 Python 内部 API 的路径。
- [ ] Java 不包含另一套 AI 推理/RAG/Agent 执行实现。
- [ ] Python 不提供独立的租户/用户/平台配置发布/唯一账本管理入口。

### 11.2 数据库隔离验证

- [ ] Java DB 账号访问 `ai_engine_db` 被拒绝。
- [ ] Python DB 账号访问 `platform_db` 被拒绝。
- [ ] 不存在跨库 JOIN、跨库 FK 或共享业务表。
- [ ] 跨库 ID 使用 API/Manifest/Event 协议验证 tenant、资源、版本与 Hash。
- [ ] 关键复合 FK、唯一约束、CAS 和隔离负例测试通过。

### 11.3 跨服务事实验证

- [ ] Java Platform Task 与 Python Execution 的映射和状态投影可对账。
- [ ] 重复、乱序、延迟和丢失事件不会造成错误终态或重复计量。
- [ ] Worker lease/fencing 能拒绝旧 Worker 写入。
- [ ] UNKNOWN 外部写操作不会被自动盲重试。
- [ ] 删除流程只有在 Python 清理 ACK 后才最终完成。
- [ ] Usage Event 可补报、可去重，Java Ledger 是唯一权威账本。

### 11.4 验收门槛

本 ADR 的 `VERIFIED` 需要上述适用验证全部有可定位报告，且报告绑定具体代码版本、数据库版本、环境和执行日期。`ACCEPTED` 需要产品/架构责任人正式验收。`CLOSED` 还需完成第 10 节影响同步、关联 BLOCK 处理和治理签署。

## 12. 当前实施与验证状态

| 项目 | 当前可确认状态 | 依据/限制 |
|---|---|---|
| 双后端职责设计 | CONFIRMED | V2.0-DUAL 架构决策记录、职责边界文档 |
| Java 工程实现 | NOT_VERIFIED | 现状与迁移文档指出当前尚无 Java 工程 |
| Python 原型 | EXISTS / NOT_TARGET_COMPLIANT | 原型存在，但不满足目标边界；具体差距以现状与迁移文档为准 |
| 双库真实账号隔离 | NOT_VERIFIED | 数据字典明确要求集成测试验证 |
| API/事件契约实现 | NOT_VERIFIED | API 文档是目标契约，不代表接口已实现 |
| 端到端状态/计量/删除对账 | NOT_VERIFIED | 需要集成与故障注入测试 |
| 生产部署与验收 | NOT_ACCEPTED | 架构文档明确描述目标架构，不表示服务已部署 |

## 13. 未决事项与关联 BLOCK 建议

以下是本 ADR 当前需要进一步治理的事项。建议在正式 BLOCK Register 中分配稳定编号；这里的临时建议编号不得视为已正式登记或已关闭。

| 建议 BLOCK | 未决事项 | 影响 | 关闭条件 |
|---|---|---|---|
| BLOCK-ADR201-001 | Java/Python 模块级写入权限清单尚需对照最终工程结构确认 | 可能出现职责重叠或双写 | 对照代码模块、DB grants、API 路由形成经双方 Owner 签署的责任矩阵 |
| BLOCK-ADR201-002 | 双库独立账号和跨库访问拒绝尚无真实集成测试证据 | 数据隔离边界未验证 | 在目标 PostgreSQL 版本执行双向拒绝测试并保存报告 |
| BLOCK-ADR201-003 | Run、Platform Task、Execution 的映射与基数需独立冻结 | 任务状态、恢复和对账可能歧义 | 形成状态机/基数决策，补 DB/API/测试同步并签署 |
| BLOCK-ADR201-004 | 跨服务事件、Manifest、Usage、删除 ACK 的协议细节分散在后续 ADR/契约中 | 实现时可能发生协议漂移 | 关联 ADR-205/208/209/210 与 API/Event Schema 完成契约一致性评审 |
| BLOCK-ADR201-005 | 当前 Python 原型与目标架构差距尚需逐项实测 | 迁移范围和风险不完整 | 按开发任务清单完成代码/配置/数据库盘点并提供证据 |

## 14. 决策状态变更记录

| 日期 | 状态 | 说明 | 证据 |
|---|---|---|---|
| 2026-12-10 | CONFIRMED（历史汇总确认） | V2.0-DUAL《架构决策记录》将 ADR-201 列为“设计已定” | 原始文档 `docs/02-系统架构/架构决策记录.md` |
| 2026-12-11 | CONFIRMED（独立记录整理） | 将汇总决策拆分为独立 ADR；不提升实现、验证、验收或关闭状态 | 本 ADR 基于 V2.0-DUAL 相关文档整理 |

**当前状态：CONFIRMED；文档状态 DRAFT；IMPLEMENTED、VERIFIED、ACCEPTED、CLOSED 均未证明。**

## 15. 变更记录

| 版本 | 日期 | Change ID | 摘要 | 状态 |
|---|---|---|---|---|
| V3.0.0-draft | 2026-12-11 | CHG-2026-ADR-201-001 | 从 V2.0-DUAL 汇总决策与相关架构/数据库/API文档提取独立 ADR-201，补充权威边界、协作约束、影响分析、验证门槛和未决项 | DRAFT |

---

## 附录 A：核心边界速查

| 判断问题 | 权威方 |
|---|---|
| 谁是用户、用户属于哪个租户？ | Java |
| 用户是否有权访问某资源/执行某动作？ | Java 决策；Python 执行前复查 |
| 哪个 Agent/Tool/Workflow/Prompt 版本已发布？ | Java |
| 这次运行实际使用了哪个冻结 Manifest？ | Python 保存执行快照；Java保存管理侧绑定与Hash |
| Run 当前实际执行到哪一步？ | Python |
| 平台任务是否已创建、用户是否请求取消？ | Java |
| Tool 外部写操作是否真实成功/失败/未知？ | Python 记录执行事实；必要时向外部系统核验 |
| 文档是否允许用户检索？ | Java 授权；Python在ANN前过滤并在输出前复查 |
| 向量、Chunk、Index Generation 当前是什么状态？ | Python执行/索引事实；Java控制激活与生命周期 |
| Provider Key 如何加密、轮换、禁用？ | Java |
| 实际模型调用消耗多少 Token？ | Python产生事实 |
| 最终计量金额和账本是什么？ | Java唯一 Usage Ledger |
| 私有会话的所有权、保留和删除政策是什么？ | Java |
| 消息、上下文和 Memory 执行数据是什么？ | Python |

## 附录 B：禁止的架构表述

以下表述与本 ADR 冲突，应在文档评审和代码审查中拦截：

- “Java 和 Python 都可以直接读写同一业务表。”
- “Python 可以根据请求 Header 中的 role 判断用户权限。”
- “Java Task 状态就是 Python Execution 的真实状态。”
- “Java 也实现一套 Agent/RAG 作为 Python 故障备用。”
- “Python 可以独立创建租户、发布 Agent 或修改计费账本。”
- “前端直连 Python 内网 API 以减少 Java 转发。”
- “MQ exactly-once 可以保证跨数据库事务原子性。”
- “SSE 断开就自动取消并重新执行 Run。”
- “删除请求返回 202 就代表所有向量和对象已删除。”
- “Usage Event 缺失可以按零费用处理。”

---

**评审提示：** 本 ADR 是对既有 V2.0-DUAL 设计决策的独立化和治理补充。评审时应重点核对其与 ADR-202～ADR-213、数据字典、API 契约、现状与迁移文档的一致性；如发现边界冲突，登记 BLOCK 并通过正式 ADR 处理，不在本文件中静默改写历史。
