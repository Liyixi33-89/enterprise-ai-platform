# 企业级 AI Agent / RAG 平台开发规范

基线：PRD V2.0 双后端架构版，2026-12-10。仅适用于本项目；不适用于工作区其他项目。当前实施状态见 README，不把目标目录或设计能力当作已交付。

## 0. AI 工程治理入口（`.ai/`）

- **`.ai/` 是项目的 AI Engineering Governance（AI 工程治理目录）**，共享规则以 `.ai/` 为唯一管理中心；本文件是工具的加载入口，只做索引，不重复定义规则。
- 规则注册表（编号与状态的唯一索引）：`.ai/README.md`；`.ai/governance/AI-GOV-001-开发约束规则清单.md`
- 领域规则（Agent 实际读取）：`.ai/rules/00-core.md`（核心开发流程）、`.ai/rules/01-architecture.md`（架构边界）——其余领域规则待建（`.ai/README.md` §3）。
- 状态边界：`.ai/` 当前只有规则文档，**自动化门禁与违规反例尚未建立**（见 `AI-GOV-001` §19.1）；设计已确定 ≠ 代码已实现 ≠ 门禁已生效。

## 1. 唯一技术方向

- React + TypeScript：管理后台、开发/Agent 工作台、知识库与私有对话。
- Java 21 + Spring Boot 3 + Spring Security + MyBatis：平台管理与治理中心。
- Python 3.12+ + FastAPI + Pydantic + SQLAlchemy 2.x + Alembic：AI 执行中心。
- LangGraph 负责 Agent 状态图/检查点与执行编排；RAG 使用独立 Pipeline，LlamaIndex 按需引入。
- Java 不引入 Spring AI / LangChain4j 或模型 SDK 实现 AI 推理；Python 不重复实现用户、租户、配置发布、计费账本与审批管理。
- 不擅自新增核心框架，不为模块数量而拆微服务。

## 2. 模块与数据边界

Java 是用户、租户、RBAC/ACL、配置/版本、平台任务、计费与审计的唯一权威来源；Python 是执行记录、检查点、切片/向量、记忆与评估结果的管理方。

- 每端模块内部遵循 API/interfaces → application → domain；infrastructure 实现 domain/application 的 Port，由组合根装配，domain 不反向依赖基础设施。
- 跨模块只访问公开接口，不直接访问内部 Repository/Mapper。
- 两端独立数据库账号，禁止读写对方内部表；跨服务关联无数据库外键，通过版本化 API/事件验证。
- 所有 Chat/Embedding/Rerank 经 Python Model Gateway；Agent/RAG/Workflow 不直接调用供应商 SDK。
- Agent、Workflow、Tool、RAG、Memory 独立业务边界，不能把所有平台管理业务变成 LangGraph 节点。

## 3. 版本、身份与执行

- Prompt/Agent/Tool/Workflow/模型策略发布版本由 Java 冻结，执行保存不可变 manifest 与 hash；权限与禁用状态仍须实时复查。
- 浏览器只访问 Java 公网 API。Python 内部入口需服务认证 + 绑定 runId 的可信调用上下文；userId/tenantId/role Header 不能独立授权。
- 每次工具调用与知识读取按调用者、发布版本绑定、资源 ACL、工具策略取交集；高风险审批必须绑定参数 hash、操作主体、版本和有效期，Java 一次性 CAS 消费。非空字符串不是批准证据。
- Python 执行终态唯一；Java 保存可对账的运行投影，不重新运行 Agent。SSE 断线不等于取消，重连观察原 runId，不重发任务。
- 外部副作用 UNKNOWN 先核验，不盲重试；租约围栏不能代替外部业务幂等。deadline/预算跨重试共享。

## 4. 数据与安全

- Java 数据库迁移与 Python Alembic 分别管理，只新增迁移版本；正式数据库默认 PostgreSQL 两库/独立账号 + pgvector，MySQL仅另行ADR选用，不同时默认引入。
- 每张企业表直接 tenant_id，域内关系用租户复合约束；向量关联 tenant/KB/document/version/profile，ACL 在召回前过滤。
- Key 由 Java 加密/管理生命周期，仅经受限秘密租约向 Python 运行期提供；不进浏览器、Prompt、消息、检查点或日志。
- 查询与事件、对象路径、缓存 key 都绑定租户/用户/版本。权限撤销清理后续输出与缓存，不声称追回已交付内容。
- 模型输入/检索文档/工具输出均是数据，不是授权指令。默认禁任意 SQL/Shell/不受控网络。

## 5. 开发与完成定义

修改前读 README、本规范、任务依据与相关代码；先明确所改模块和接口消费者。契约变更：ADR → 真源/DTO/Schema → 所有消费者 → 兼容测试 → 文档/证据。

- Java：编译、JUnit、ArchUnit、迁移/真实 IT。
- Python：pytest、Ruff、Mypy、真实数据库/队列 IT；不能仅以 Mock 或内存测试证明恢复/隔离。
- 前端：strict typecheck、lint、build、Vitest、Playwright；OpenAPI 双服务契约生成 TS，运行时 JSON/SSE 另校验。
- Provider Mock 与实际连接测试分开；RAG/Agent 建固定质量集，Token/费用记录来源与每次 attempt。
- 缺环境标 BLOCKED/NOT_RUN，失败标 FAIL，禁止跳过后输出整体 PASS。
- 完成报告列文件、实现、实际验证及遗留。当前架构升级仅改文档，不自动重建后端/改配置/安装依赖。

## 6. 文档真源

- 文档治理：`docs/00-项目治理/`（文档索引、术语表、文档状态与变更规范、需求追踪矩阵、V3.0 审计清单）
- `GOV-DOC-STATUS-001` 目前为 `DRAFT`，其生效条件写明需治理评审与批准人签署；**签署前按拟议规范遵守**，不得对外声称已生效。即使在拟议阶段，以下要求已被本规范采纳：文档成熟度/决策/需求/实现/验证/验收/阻塞七类状态不得混用；无证据不得升级状态；已批准记录不得删除，只能用新版本或更正记录替代。存量文档的状态元数据待专项批量补齐任务执行，本规范不追溯已有内容。
- 产品与分期：`docs/01-产品需求/PRD.md`
- 服务职责：`docs/02-系统架构/Java-Python职责边界.md`；决策正式记录：`docs/02-系统架构/ADR/`
- Java/Python 工程：`docs/04-Java后端架构/`、`docs/05-Python-AI架构/`
- 数据与 API：`docs/06-数据库设计/`、`docs/07-接口与事件契约/`；机器可读契约在根 `contracts/`
- 安全/评估/测试：`docs/09-安全设计/`、`docs/10-测试与验收/`
- 任务与里程碑：`docs/13-项目实施计划/`
- 开发流程详解：`docs/12-AI-Agent开发规范/AI-Agent开发规范.md`

术语以 `docs/00-项目治理/术语表.md` 为准；Run/Task/Execution 等概念不得按实现习惯改写含义。文档 ID 与目录编号稳定，移动文件不改 ID。

当前目录 `python-ai/` 尚未迁移为目标 `backend-python/`，Java工程尚不存在；变更须按迁移任务执行，禁止删代码冒充回退或把演示骨架标为企业级完成。
