# 03-python —— Python AI Engine 规则（PY）

| 属性 | 内容 |
|---|---|
| 规则域 | `PY`（Python AI Engine） |
| 规则数量 | **12 条**（`AI-RULE-PY-001` ~ `AI-RULE-PY-012`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |
| 技术基线 | Python 3.12+ / FastAPI / Pydantic / SQLAlchemy / Alembic / LangGraph（版本以 `docs/02-系统架构/版本基线.md` 的 M0.1 锁定为准） |

> ⚠️ **当前事实**：`python-ai/` 仍是原型（`README.md`「当前真实状态」；`版本基线.md` §1 记录依赖现状与目标差异）。
> 以下规则的检查状态如实标注——**Import Linter 尚未加装，真实 PostgreSQL / MQ 集成测试尚未建立**。

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| Python 详细架构 | `docs/05-Python-AI架构/ARCH-003-Python-AI-Engine详细架构.md`（§3 内部模块划分、§4 API Server、§5 Execution Runtime、§6 Model Gateway、§9 RAG、§10 Agent Runtime、§11 Tool/MCP Runtime、§12 Workflow Runtime、§15 数据持久化、§16 MQ/Outbox/Inbox） |
| 分层与依赖 | `docs/02-系统架构/模块划分.md` §3；根 `AGENTS.md` §2 |
| 职责边界 | `docs/02-系统架构/Java-Python职责边界.md`；`ADR-201` |
| 数据归属 | `ADR-203`；`docs/06-数据库设计/数据字典.md` |
| 版本基线 | `docs/02-系统架构/版本基线.md` |

---

### AI-RULE-PY-001（MUST / ERROR）— Python 必须采用 api/application/domain/infrastructure 分层

**设计依据**：`模块划分.md` §3「api/interfaces → application → domain；infrastructure → domain/application ports；bootstrap/apps → 装配实现与入口」；根 `AGENTS.md` §2「每端模块内部遵循 API/interfaces → application → domain」。

**检查方法**：Import Linter 分层契约（`api → application → domain`；`infrastructure → domain/application`，禁止反向）；反例样本必须 FAIL。

**当前检查状态**：`PARTIAL`（`python-ai/.importlinter` 4 契约 `lint-imports` → 4 kept；违规探针（rag import langgraph）→ BROKEN exit=1 已证；`verify_dependencies.py` 静态扫描 + 反例 AV-007；目标 backend-python 目录尚未迁移）。

---

### AI-RULE-PY-002（MUST NOT / ERROR）— Domain 不得直接依赖 FastAPI、SQLAlchemy 等框架

**设计依据**：`模块划分.md` §3「Python domain 用纯领域类型与 Protocol，HTTP/Pydantic 传输 DTO 在 api/application，SQLAlchemy 只进入 infrastructure」；根 `AGENTS.md` §2「domain 不反向依赖基础设施」。

**检查方法**：Import Linter / AST 扫描（`domain` 包不得 import fastapi / pydantic / sqlalchemy）；反例样本必须 FAIL。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-PY-003（MUST / ERROR）— 跨模块使用公开 Port、Protocol 或公开 Application API

**设计依据**：根 `AGENTS.md` §2「跨模块只访问公开接口，不直接访问内部 Repository/Mapper」；`模块划分.md` §3「Python domain 用纯领域类型与 Protocol」；`ARCH-003` §3。

**检查方法**：AST / Import 检查（跨模块 import 仅允许 `application` 公开接口或 `core` 中的 Protocol）；代码审查。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-PY-004（MUST / ERROR）— 模型调用统一经过 Model Gateway

**设计依据**：根 `AGENTS.md` §2「所有 Chat/Embedding/Rerank 经 Python Model Gateway」；`ARCH-003` §6「Model Gateway」；`docs/05-Python-AI架构/模型网关与Prompt设计.md`。

**检查方法**：依赖扫描（业务模块不得直接调用供应商 SDK / HTTP 客户端）；代码审查。

**当前检查状态**：`PARTIAL`（`verify_dependencies.py` 检查 agent/rag/workflow/tool 无 httpx 直连；运行期 Gateway 调用测试未建）。

---

### AI-RULE-PY-005（MUST / ERROR）— Provider SDK 只能存在于对应 Adapter

**设计依据**：根 `AGENTS.md` §2「Agent/RAG/Workflow 不直接调用供应商 SDK」；`ARCH-003` §6；`AI-Agent开发规范.md` §3「模型调用统一 Gateway，SDK 只 Adapter」。

**检查方法**：Import 检查（`openai`/`anthropic` 等只允许出现在 infrastructure/integrations 适配层）；反例样本必须 FAIL。

**当前检查状态**：`PARTIAL`（`verify_dependencies.py` 检查 Provider SDK 仅允许 Adapter/infrastructure + 反例 AV-008）。

---

### AI-RULE-PY-006（MUST NOT / BLOCKER）— 不得直接实现第二套 Java 用户、租户和权限管理系统

**设计依据**：根 `AGENTS.md` §1「Python 不重复实现用户、租户、配置发布、计费账本与审批管理」；`Java-Python职责边界.md` §1、§6。

**检查方法**：架构审查 + 代码扫描（Python 侧不得出现用户/租户/权限表建模与对应管理 API）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-PY-007（MUST NOT / BLOCKER）— 不得直接连接 platform_db

**设计依据**：根 `AGENTS.md` §2「两端独立数据库账号，禁止读写对方内部表」；`Java-Python职责边界.md` §6；`ADR-203` §4.1/§4.2。

**检查方法**：配置检查（Python 连接串不得指向 `platform_db`）+ 数据库账号权限测试（Python 账号对 `platform_db` 无任何权限）。

**当前检查状态**：`PARTIAL`（`verify_architecture.py` 扫描连接串/配置字符串（排除注释与错误文案）+ 反例 AV-005；运行期 DB 权限测试未建）。

---

### AI-RULE-PY-008（MUST / BLOCKER）— Python 只连接 ai_engine_db

**设计依据**：`ADR-203` §4.2「ai_engine_db：Python AI Engine 权威数据库」；`ARCH-003` §15 数据持久化架构；`数据字典.md` 归属规则。

**检查方法**：数据库账号权限测试（Python 账号仅连接 `ai_engine_db`）；配置检查。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-PY-009（MUST / ERROR）— Python 保存执行 Manifest、Step、Attempt、Checkpoint 和执行事实

**设计依据**：`ARCH-003` §5 Execution Runtime、§15；`docs/05-Python-AI架构/Workflow与异步任务设计.md` §2「节点与状态」；`数据字典.md` `ai_engine_db` 归属。

**检查方法**：数据库测试 + 代码审查（执行事实表与写入逻辑在 Python 侧）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-PY-010（MUST NOT / ERROR）— 不得使用 SQLAlchemy create_all 代替正式数据库迁移

**设计依据**：`Java-Python职责边界.md` §6「禁止项：…用 SQLAlchemy create_all 当正式迁移」；`docs/06-数据库设计/DB-013`；根 `AGENTS.md` §4「Java 数据库迁移与 Python Alembic 分别管理，只新增迁移版本」。

**检查方法**：迁移检查（代码中不得出现 `Base.metadata.create_all(`）+ 代码审查。

**当前检查状态**：`PARTIAL`（`verify_database.py` 检查 `create_all` 是否有测试环境守卫 + 反例 DV-005）。

---

### AI-RULE-PY-011（MUST / ERROR）— 数据库变更必须通过 Alembic 迁移管理

**设计依据**：`ADR-203`；`DB-013`；`AGENTS.md` §4；`docs/12-AI-Agent开发规范/AI-Agent开发规范.md` §3。

**检查方法**：Migration 检查（DDL 变更必须有对应 Alembic revision；`python-ai/migrations/versions/` 可验证）；`database/scripts/check_ddl.py` 已校验 platform 侧 Flyway / engine 侧 Alembic 归属（M6 约束）。

**当前检查状态**：`PARTIAL`（`check_ddl.py` 的 M6 门禁覆盖迁移工具归属；Alembic revision 内容与模型等价性未自动化）。

---

### AI-RULE-PY-012（MUST / ERROR）— RAG 核心流程不得绑定 LangGraph 节点类型

**设计依据**：根 `AGENTS.md` §2「Agent、Workflow、Tool、RAG、Memory 独立业务边界，不能把所有平台管理业务变成 LangGraph 节点」；`模块划分.md` §3「RAG stage 不依赖 LangGraph 节点类型」；`ARCH-003` §9。

**检查方法**：Import 检查（`rag` / `retrieval` 模块不得 import `langgraph`）；反例样本必须 FAIL。

**当前检查状态**：`PARTIAL`（`verify_architecture.py` 检查 RAG 模块 import langgraph + 反例 AV-004）。

---

## Python 工程质量门禁（对应 `AI-GOV-001` §6）

| 门禁 | 目标工具 | 当前现状（`版本基线.md`） |
|---|---|---|
| Lint | Ruff | 原型前轮日志通过，**需按新契约重测** |
| 类型 | Mypy | 同上 |
| 单测 | Pytest | 同上（历史 73 项只证原型部分行为） |
| 迁移 | Alembic Migration Check | `migration versions` 为空，无真实迁移 |
| 分层 | Import Linter | **未加装** |
| 真实 DB | 真实 PostgreSQL 集成测试 | **未建立** |
| 真实 MQ | 真实 MQ 集成测试 | **未建立** |

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| PY-011 | `PARTIAL`（`check_ddl.py` M6 迁移工具归属） |
| PY-001、PY-004、PY-005、PY-007、PY-010、PY-012 | `PARTIAL`（`.ai/scripts/verify_dependencies.py` / `verify_architecture.py` / `verify_database.py` + `python-ai/.importlinter` `lint-imports` 4 kept（分层/禁止 SDK/双向依赖/rag-langgraph）+ 反例 AV-007 / AV-008 / AV-005 / DV-005 / AV-004） |
| PY-002、PY-003、PY-006、PY-008、PY-009 | `MANUAL` |

> 不得把原型时期的历史 pytest 日志写成「PY 规则已 VERIFIED」。
> Import Linter 已在 `python-ai/.importlinter` 落地（4 契约 `lint-imports` 4 kept；违规探针 BROKEN exit=1 已证）；目标 `backend-python/` 与 `api/application/domain/infrastructure` 目录尚未迁移（当前是 `core/infrastructure/modules/apps`）。