# 01-architecture —— 系统架构约束规则（ARCH）

| 属性 | 内容 |
|---|---|
| 规则域 | `ARCH`（架构边界） |
| 规则数量 | **15 条**（`AI-RULE-ARCH-001` ~ `AI-RULE-ARCH-015`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |
| 架构基线 | **Java Platform 管理配置与治理，Python AI Engine 管理实际执行**（ADR-201） |

> ⚠️ 本文件写的是**规则 → 设计依据 → 检查方法 → 当前检查状态**。
> 检查脚本尚未建立或未接入 CI 的，状态如实标注为 `MANUAL` / `PARTIAL`，**不得**因为规则是 MUST 就标 `VERIFIED`。

---

## 0. 权威基线（只读引用，不在此重新定义）

| 主题 | 唯一真源 |
|---|---|
| Java / Python 职责边界 | `docs/02-系统架构/Java-Python职责边界.md`；`ADR-201` |
| 三进程 / 模块化单体 | `ADR-202`；`docs/02-系统架构/模块划分.md` |
| 双数据库隔离 | `ADR-203`；`docs/06-数据库设计/数据字典.md` |
| 模块依赖图 / 分层 | `docs/02-系统架构/模块划分.md` §2、§3 |
| 配置冻结 + Validate 回执 | `ADR-205`（独立记录未建档，语义以 `Java-Python职责边界.md` §3.1 / `ARCH-013` 为准） |
| 总体架构 | `docs/02-系统架构/总体架构.md` |

---

## 4.1 服务职责边界（ARCH-001 ~ ARCH-010）

### AI-RULE-ARCH-001（MUST / BLOCKER）— Java 是身份、租户、权限和治理的唯一权威

**设计依据**：`Java-Python职责边界.md` §1（身份/成员/授权/撤权/租户状态）、§3.1；`ADR-201` §5.1；`docs/09-安全设计/安全设计.md`。

**检查方法**：代码审查 +（待建）ArchUnit 模块依赖测试；检查 Python 是否出现第二套用户/租户/权限管理实现（见 `AI-RULE-PY-006`）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-ARCH-002（MUST / ERROR）— Python 是模型调用、Agent、Tool、Workflow、RAG 执行中心

**设计依据**：`Java-Python职责边界.md` §1；`ADR-201` §5.2；`docs/05-Python-AI架构/ARCH-003`。

**检查方法**：模块依赖检查；确认执行逻辑落在 Python 执行中心。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-ARCH-003（MUST NOT / BLOCKER）— Java 不得实现第二套 AI 推理、Agent 或 RAG 执行引擎

**设计依据**：`Java-Python职责边界.md` §2「Java 不得实现另一套 LLM/Agent/RAG 以『备用』」；根 `AGENTS.md` §1「Java 不引入 Spring AI / LangChain4j 或模型 SDK 实现 AI 推理」；`版本基线.md` §1「Spring AI 不纳入 Java 依赖」。

**检查方法**：依赖扫描（Java `pom.xml`/依赖清单不得出现 Spring AI / LangChain4j / 模型 SDK）+ 代码审查。

**当前检查状态**：`MANUAL`（Java 工程尚不存在，无依赖可扫；`.ai/scripts/verify_dependencies.py` 未建）。

---

### AI-RULE-ARCH-004（MUST NOT / BLOCKER）— Python 不得独立发布 Java 管理的 Agent、Tool、Workflow 配置

**设计依据**：`Java-Python职责边界.md` §2「Python 不得独立发布 Java 管理对象」；`ADR-205`（配置冻结由 Java 冻结版本）。

**检查方法**：API / 模块审查；检查 Python 是否暴露发布/激活配置的写接口。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-ARCH-005（MUST / BLOCKER）— React 只能通过 Java Public API 访问平台业务能力

**设计依据**：`docs/03-前端架构/ARCH-004`；根 `AGENTS.md` §3「浏览器只访问 Java 公网 API」；`API契约.md` §1「公网只到 Java `/api/v1/**`」。

**检查方法**：API 地址扫描（前端调用地址白名单 `/api/v1/**`）+ E2E。

**当前检查状态**：`MANUAL`（ESLint 自定义规则未建）。

---

### AI-RULE-ARCH-006（MUST NOT / BLOCKER）— React 不得直接访问 Python 内部 API

**设计依据**：根 `AGENTS.md` §3；`API契约.md` §1；`ARCH-004`（`/internal/v1/**` 前端不可访问）。

**检查方法**：ESLint 自定义规则 / 正则扫描前端代码是否出现 `/internal/v1`；反向验证样本：故意在 React 中写 `fetch('/internal/v1/...')` 必须 FAIL。

**当前检查状态**：`PARTIAL`（`verify_architecture.py` 静态扫描 + 反例 AV-001；非 ESLint 规则、非运行期证明）。

---

### AI-RULE-ARCH-007（MUST / ERROR）— Java 与 Python 只能通过受控 API、MQ 和事件协作

**设计依据**：`Java-Python职责边界.md` §3「内部协作」；`ARCH-005`；`API契约.md` §3、§4。

**检查方法**：架构测试 + 代码审查（确认无跨进程直接调用数据库或共享内存）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-ARCH-008（MUST NOT / BLOCKER）— Java 和 Python 不得共享业务实现或直接跨服务导入内部模块

**设计依据**：`Java-Python职责边界.md` §6「禁止项：…共享执行 table」；根 `AGENTS.md` §2「两端独立数据库账号，禁止读写对方内部表；跨服务关联无数据库外键」。

**检查方法**：Import 检查（两种语言无共享源码目录）+ 依赖审查。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-ARCH-009（MUST / ERROR）— Java/Python 各自独立管理内部模块和依赖

**设计依据**：`模块划分.md` §1「Monorepo 目标」；`ADR-202` §5。

**检查方法**：模块依赖检查（各自的模块清单与依赖图独立）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-ARCH-010（MUST / BLOCKER）— 发布前 Java 必须取得与准确配置版本及 Hash 绑定的 Python Validate 回执

**设计依据**：`Java-Python职责边界.md` §2「发布时 Java 调用 Python 无副作用 validate 接口，携带准确 version/hash；校验回执绑定同 hash 后 Java 才发布」；`ADR-205`；`ARCH-013`；`API契约.md` §3 `/internal/v1/definitions/validate`。

**检查方法**：集成测试（发布链路必须先 validate 后发布；hash 不一致应拒）。

**当前检查状态**：`MANUAL`。

---

## 4.2 模块依赖约束（ARCH-011 ~ ARCH-015）

### AI-RULE-ARCH-011（MUST / ERROR）— Domain 不得依赖 Framework 和 Infrastructure

**设计依据**：`模块划分.md` §3「api/interfaces → application → domain；infrastructure → domain/application ports；bootstrap/apps → 装配实现与入口」；根 `AGENTS.md` §2「domain 不反向依赖基础设施」；`ARCH-003`（Python 侧同规则）。

**检查方法**：Java ArchUnit / Python Import Linter / AST 检查；反向样本：Domain 类中 `import org.springframework...` 或 `from fastapi import ...` 必须 FAIL。

**当前检查状态**：`PARTIAL`（`verify_architecture.py` 检查 python domain/ 依赖框架 + 反例 AV-003；当前仓库无 domain/ 目录 → NOT_APPLICABLE）。

---

### AI-RULE-ARCH-012（MUST / ERROR）— 模块之间只能依赖公开接口，不得直接访问其他模块内部实现

**设计依据**：`模块划分.md` §3「Java repository 只读写本模块拥有表；跨模块使用公开 api」；根 `AGENTS.md` §2「跨模块只访问公开接口，不直接访问内部 Repository/Mapper」。

**检查方法**：架构测试（跨模块 import 仅允许公开包/接口）；代码审查。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-ARCH-013（MUST NOT / ERROR）— Agent 与 Workflow 不得形成双向模块依赖

**设计依据**：`模块划分.md` §2「Agent 与 Workflow 不互相依赖；未来 Agent 节点/Multi-Agent 须用统一 ExecutionPort 或上层协调，禁止双向 import」。

**检查方法**：Import 图检测（依赖图不得有 `agent → workflow` 与 `workflow → agent` 同时存在）。

**当前检查状态**：`PARTIAL`（`verify_architecture.py` 检查 agent↔workflow 双向依赖 + 反例 AV-006）。

---

### AI-RULE-ARCH-014（MUST / ERROR）— Python API 和 Worker 应复用统一执行模块

**设计依据**：`ADR-202` §5.2「Python API 与 Worker 的代码复用边界」；`模块划分.md` §1「apps/{api,worker}」共享 `src/ai_engine` 执行模块。

**检查方法**：集成测试 / 代码审查（确认 API 与 Worker 共用执行模块，而非各写一套）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-ARCH-015（MUST / ERROR）— 新增基础设施依赖必须经过任务授权和依赖审查

**设计依据**：根 `AGENTS.md` §1「不擅自新增核心框架」；`版本基线.md` §3「M0.1 锁定产物」。

**检查方法**：依赖 Diff（`package.json` / `pyproject.toml` / `pom.xml` 变更）+ 人工授权确认。

**当前检查状态**：`MANUAL`。

---

## 附：检查状态汇总

| 规则 | 状态 |
|---|---|
| ARCH-006、ARCH-011、ARCH-013 | `PARTIAL`（`.ai/scripts/verify_architecture.py` + 反例 AV-001 / AV-003 / AV-006；非 ESLint / ArchUnit / Import Linter 级门禁） |
| ARCH-001 ~ ARCH-005、ARCH-007 ~ ARCH-010、ARCH-012、ARCH-014、ARCH-015 | `MANUAL`（Java 工程未建、Import Linter 未装、ESLint 规则未写） |

**当前可执行的部分验证**：
- `python scripts/contracts/validate_contracts.py`——校验 `contracts/` 契约与 `modules/*.yaml` 一致性（间接支撑 ARCH-004 的契约侧，不等同于架构门禁）。
- `python scripts/verify_docs.py`——校验文档链接与 ER 表名（避免文档层引用断裂）。

> 不得把上述脚本通过写成「ARCH 规则已 VERIFIED」——它们不是 ArchUnit / Import Linter / ESLint 反例门禁。