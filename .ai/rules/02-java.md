# 02-java —— Java Platform 规则（JAVA）

| 属性 | 内容 |
|---|---|
| 规则域 | `JAVA`（Java Platform） |
| 规则数量 | **10 条**（`AI-RULE-JAVA-001` ~ `AI-RULE-JAVA-010`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |
| 技术基线 | Java 21 / Spring Boot 3 / Spring Security / MyBatis / Springdoc（版本以 `docs/02-系统架构/版本基线.md` 的 M0.1 锁定为准） |

> ⚠️ **当前事实**：Java 工程**尚不存在**（`README.md`「当前真实状态」/ `版本基线.md` §1「Java 当前工程不存在」）。
> 全部 JAVA 规则的检查状态为 `MANUAL`——**没有任何 ArchUnit 或编译门禁可执行**。

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| Java 详细架构 | `docs/04-Java后端架构/ARCH-002-Java-Platform详细架构.md`（§4 模块内部架构、§7 数据访问与表所有权、§10 Manifest 与配置发布、§11 身份认证与授权、§16 API 设计规范） |
| 职责边界 | `docs/02-系统架构/Java-Python职责边界.md`；`ADR-201` |
| 模块划分与依赖图 | `docs/02-系统架构/模块划分.md` §1、§2 |
| 分层 | `docs/02-系统架构/模块划分.md` §3 |
| 版本基线 | `docs/02-系统架构/版本基线.md` |
| 数据归属 | `ADR-203`；`docs/06-数据库设计/数据字典.md` |

---

### AI-RULE-JAVA-001（MUST / ERROR）— Java Domain 层使用纯领域类型

**设计依据**：`ARCH-002` §4 模块内部架构；根 `AGENTS.md` §2「domain 不反向依赖基础设施」；`docs/12-AI-Agent开发规范/AI-Agent开发规范.md` §2「domain 零框架」。

**检查方法**：ArchUnit 测试（Domain 包只能依赖 JDK 与本模块 domain 类型）；代码审查。反例样本：Domain 类中出现 `@Entity` / `@Service` / `org.springframework.*` 必须 FAIL。

**当前检查状态**：`MANUAL`（Java 工程未创建；ArchUnit 未配置）。

---

### AI-RULE-JAVA-002（MUST NOT / ERROR）— Domain 不得直接依赖 Spring、MyBatis 或 HTTP 框架

**设计依据**：同上（`ARCH-002` §4；`模块划分.md` §3「domain 不反向依赖基础设施」）。

**检查方法**：ArchUnit `noClasses().that().resideInAPackage("..domain..").should().dependOnClassesThat()...`；反例样本必须 FAIL。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-JAVA-003（MUST / ERROR）— 数据库访问只能通过本模块 Repository/Mapper

**设计依据**：`ARCH-002` §7 数据访问与表所有权；`模块划分.md` §3「Java repository 只读写本模块拥有表；跨模块使用公开 api」；根 `AGENTS.md` §2「跨模块只访问公开接口，不直接访问内部 Repository/Mapper」。

**检查方法**：架构测试（跨模块不得直接引用他模块 Repository/Mapper 类型）；代码审查。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-JAVA-004（MUST NOT / BLOCKER）— Java 不得直接访问 Python AI Engine 内部表

**设计依据**：`Java-Python职责边界.md` §6「禁止项：禁止跨库读写」；根 `AGENTS.md` §2「两端独立数据库账号，禁止读写对方内部表」；`ADR-203` §4.2。

**检查方法**：数据库权限测试（Java 账号不得有 `ai_engine_db` 权限）+ 代码扫描（无 `ai_engine_db` 连接串/表名）。

**当前检查状态**：`MANUAL`（无 Java 工程；`check_ddl.py` 的 C4 跨库红线目前只校验 DDL 文本，不等同于运行期权限验证）。

---

### AI-RULE-JAVA-005（MUST / ERROR）— Java 负责模型、Prompt、KB、Agent、Tool、Workflow 的管理配置

**设计依据**：`Java-Python职责边界.md` §1（Provider/Key/Model、Prompt、KB/Document、Agent、Tool/MCP、Workflow 的配置归属列）；`ADR-201` §5.1。

**检查方法**：模块测试 + 代码审查（配置对象、版本、发布逻辑在 Java 侧）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-JAVA-006（MUST / ERROR）— Java 负责用户授权、审批、Usage 唯一账本和审计

**设计依据**：`Java-Python职责边界.md` §1（Evaluation/Billing/Audit 行）；§3.1「身份与审批的唯一归属」；`ADR-207`；`ARCH-002` §11、§14。

**检查方法**：集成测试 + 代码审查（无第二套账本、审批状态机只在 Java）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-JAVA-007（MUST NOT / BLOCKER）— Java 不得使用模型 SDK 承担实际 AI 执行

**设计依据**：根 `AGENTS.md` §1「Java 不引入 Spring AI / LangChain4j 或模型 SDK 实现 AI 推理」；`版本基线.md` §1「Spring AI 不纳入 Java 依赖」；`ARCH-002`（Java 只做管理配置）。

**检查方法**：依赖扫描（`pom.xml` / 依赖清单不得含 Spring AI / LangChain4j / 模型供应商 SDK）+ 代码审查。

**当前检查状态**：`MANUAL`（无 Java 工程可扫）。

---

### AI-RULE-JAVA-008（MUST / ERROR）— Java 通过公开 Port 调用 Python 执行校验能力

**设计依据**：`模块划分.md` §2「j_agent/j_workflow 通过调用方定义的 EngineValidationPort 获取执行校验回执；platform-integration 基础设施实现该 Port，bootstrap 装配，不引入循环 Maven 依赖」；`Java-Python职责边界.md` §2。

**检查方法**：契约测试 + 架构测试（Port 定义在被调用方模块、实现放在 infrastructure、由 bootstrap 装配）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-JAVA-009（MUST / BLOCKER）— 配置发布必须验证版本、Hash 和回执绑定关系

**设计依据**：`Java-Python职责边界.md` §2「发布时 Java 调用 Python 无副作用 validate 接口，携带准确 version/hash；校验回执绑定同 hash 后 Java 才发布」；`ADR-205`；`ARCH-013`；`ARCH-002` §10。

**检查方法**：集成测试（validate 回执 hash 与发布版本 hash 不一致 → 拒绝发布）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-JAVA-010（MUST NOT / ERROR）— 不得使用 SQLAlchemy 或其他 Python 执行层技术代替 Java 平台治理

**设计依据**：`Java-Python职责边界.md` §6「禁止项」；根 `AGENTS.md` §2「两端独立数据库账号」；`ADR-203`（两库独立账号）。

**检查方法**：依赖检查 + 代码审查（Java 侧不出现 Python 执行层/ORM 类依赖；治理逻辑不写在 Python）。

**当前检查状态**：`MANUAL`。

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| JAVA-001 ~ JAVA-010（全部 10 条） | `MANUAL`（Java 工程未创建，ArchUnit / 依赖扫描 / 契约测试均未建立） |

**现有脚本能做的间接检查**：`database/scripts/check_ddl.py` 的 C4 跨库红线条目（属 DB 域，不替代 JAVA-004 的运行期权限测试）。