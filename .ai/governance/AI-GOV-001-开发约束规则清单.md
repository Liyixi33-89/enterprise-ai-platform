# AI Agent 开发约束规则清单

| 属性 | 内容 |
|---|---|
| 文档编号 | **AI-GOV-001** |
| 版本 | **V1.0-DRAFT** |
| 归属 | `.ai/` — AI Engineering Governance |
| 文档状态 | `DRAFT`（规则注册表 V1.0-DRAFT；规则生命周期逐条区分） |
| 建立日期 | 2026-12-17 |
| 适用范围 | Claude Code、Cursor、Codex 及其他 AI Coding Agent；同时适用于人工开发人员和代码审查人员 |
| 规则总数 | **168 条**（13 个领域：CORE 10 / ARCH 15 / JAVA 10 / PY 12 / FE 10 / DB 12 / API 12 / SEC 23 / AI 14 / DATA 22 / TEST 12 / OPS 8 / GOV 8） |
| 自动化门禁状态 | 仅存量 4 个脚本覆盖部分规则（§19.1）；ArchUnit / Import Linter / ESLint 安全规则 / Secret Scanner / CI 门禁**尚未建立** |

> 本文件是 `.ai/` 规则体系的**总索引和规则注册表**：规则编号与状态的唯一索引。
> Agent 实际读取的领域规则文件在 `.ai/rules/`（逐条设计依据、检查方法、检查状态）。
> 根目录 `AGENTS.md`、`CLAUDE.md` 与工具原生规则文件保留为**加载入口**，共享规则以 `.ai/` 为唯一管理中心。

---

# 1. 文档目的

本清单用于建立项目统一的 AI Coding Agent 开发约束规则。

目标不是单纯告诉 AI Agent 如何编写代码，而是建立一套可以被检查、验证和执行的工程约束体系。

所有 AI Agent 在本项目中执行开发任务，必须遵守：

1. 项目架构和职责边界。
2. 数据库和数据访问约束。
3. API、事件和 Schema 契约。
4. 身份认证、授权与安全规则。
5. 代码分层与模块依赖规则。
6. 测试、质量和交付要求。
7. 架构决策和变更管理流程。

## 1.1 核心原则

**AI Agent 可以提出设计建议，但不能自行改变已经确认的项目基线。**

AI Agent 可以：

- 在授权范围内编写代码。
- 根据契约实现接口。
- 根据数据库设计实现 Repository。
- 根据任务要求补充测试。
- 提出架构优化建议。
- 发现设计缺陷并提交变更建议。

AI Agent 不可以：

- 自行改变 Java/Python 职责边界。
- 自行改变数据库归属。
- 自行修改已冻结的 API 契约。
- 自行降低安全要求。
- 自行绕过审批、授权和审计。
- 通过删除测试或降低断言让检查通过。
- 将尚未验证的实现报告为已完成。

---

# 2. 规则管理模型

## 2.1 规则强制等级

| 等级 | 含义 | 执行要求 |
|---|---|---|
| MUST | 必须遵守 | 不允许无授权例外 |
| MUST NOT | 严禁行为 | 违反必须阻断 |
| SHOULD | 强烈建议 | 例外必须记录原因 |
| MAY | 可选规则 | 根据任务需要采用 |

## 2.2 规则检查等级

| 等级 | 含义 | 处理方式 |
|---|---|---|
| BLOCKER | 关键架构或安全违规 | 阻断任务或合并 |
| ERROR | 明确违反工程规则 | 检查失败 |
| WARNING | 推荐规范未满足 | 提示并记录 |
| INFO | 信息性提示 | 不阻断 |

注意：规则强制等级和检查等级是两个不同维度。

例如，某项规则属于 MUST，但当前尚无自动化检测工具，那么它仍然是必须遵守的规则，只是暂时无法通过机器门禁证明。

## 2.3 规则生命周期

每条规则必须有明确的实施状态。

| 状态 | 含义 |
|---|---|
| PROPOSED | 提议中，尚未正式确认 |
| APPROVED | 规则已批准，等待实施 |
| IMPLEMENTED | 已有自动化或人工检查机制 |
| VERIFIED | 已通过正例和违规反例验证 |
| EXCEPTION | 经授权存在临时例外 |
| DEPRECATED | 已废弃，由新规则替代 |

禁止把 APPROVED 直接当成 VERIFIED。

## 2.4 规则唯一编号

规则编号采用：

`AI-RULE-{DOMAIN}-{NNN}`

领域编号：

| DOMAIN | 领域 |
|---|---|
| CORE | 核心开发流程 |
| ARCH | 架构边界 |
| JAVA | Java Platform |
| PY | Python AI Engine |
| FE | React 前端 |
| DB | 数据库 |
| API | API 与事件契约 |
| SEC | 安全与授权 |
| AI | Agent、Tool 与 AI 执行 |
| DATA | 数据与生命周期 |
| TEST | 测试与质量 |
| OPS | 运维与交付 |
| GOV | 项目治理与变更管理 |

---

# 3. 核心开发流程规则（CORE）

| 规则编号 | 等级 | 规则内容 | 强制检查 | 失败处理 |
|---|---|---|---|---|
| AI-RULE-CORE-001 | MUST | 开发前必须读取根目录 AGENTS.md 和相关模块规则 | 任务执行记录 | BLOCKER |
| AI-RULE-CORE-002 | MUST | 开发前必须读取任务涉及的 PRD、ARCH、DB、CONTRACT | 任务依据检查 | ERROR |
| AI-RULE-CORE-003 | MUST | 每个任务必须明确目标、修改范围和验收条件 | Task Schema | ERROR |
| AI-RULE-CORE-004 | MUST NOT | 不得一次性擅自实现未授权的多个模块 | Git Diff 范围检查 | ERROR |
| AI-RULE-CORE-005 | MUST NOT | 不得擅自修改无关文件或删除已有功能 | Git Diff 检查 | ERROR |
| AI-RULE-CORE-006 | MUST | 修改冻结设计前必须先提交变更建议并取得批准 | ADR/变更记录 | BLOCKER |
| AI-RULE-CORE-007 | MUST | 必须如实记录测试执行结果 | 命令、退出码和测试报告 | BLOCKER |
| AI-RULE-CORE-008 | MUST NOT | 不得将未运行的测试报告为 PASS | 测试报告校验 | BLOCKER |
| AI-RULE-CORE-009 | MUST NOT | 不得通过删除测试、降低断言、忽略失败掩盖问题 | 测试 Diff 审查 | BLOCKER |
| AI-RULE-CORE-010 | MUST | 任务完成时必须提供修改范围、验证结果和未解决问题 | 交付报告模板 | ERROR |

补充要求：

- 未执行的检查状态为 `NOT_RUN`。
- 环境缺失导致无法执行的状态为 `BLOCKED`。
- 检查执行失败的状态为 `FAIL`。
- 只有真实执行并通过的检查才能标记为 `PASS`。
- 不允许把 `SKIP`、`NOT_RUN` 或 `BLOCKED` 转换为 `PASS`。

> 逐条设计依据、人工检查步骤与检查状态见 **`.ai/rules/00-core.md`**。

---

# 4. 系统架构约束规则（ARCH）

项目架构基线为：

**Java Platform 管理配置与治理，Python AI Engine 管理实际执行。**

## 4.1 服务职责边界

| 规则编号 | 等级 | 规则内容 | 强制检查 | 失败处理 |
|---|---|---|---|---|
| AI-RULE-ARCH-001 | MUST | Java 是身份、租户、权限和治理的唯一权威 | 架构测试、代码审查 | BLOCKER |
| AI-RULE-ARCH-002 | MUST | Python 是模型调用、Agent、Tool、Workflow、RAG 执行中心 | 模块依赖检查 | ERROR |
| AI-RULE-ARCH-003 | MUST NOT | Java 不得实现第二套 AI 推理、Agent 或 RAG 执行引擎 | 依赖扫描、代码审查 | BLOCKER |
| AI-RULE-ARCH-004 | MUST NOT | Python 不得独立发布 Java 管理的 Agent、Tool、Workflow 配置 | API 与模块审查 | BLOCKER |
| AI-RULE-ARCH-005 | MUST | React 只能通过 Java Public API 访问平台业务能力 | API 地址扫描、E2E | BLOCKER |
| AI-RULE-ARCH-006 | MUST NOT | React 不得直接访问 Python 内部 API | ESLint、自定义检查 | BLOCKER |
| AI-RULE-ARCH-007 | MUST | Java 与 Python 只能通过受控 API、MQ 和事件协作 | 架构测试 | ERROR |
| AI-RULE-ARCH-008 | MUST NOT | Java 和 Python 不得共享业务实现或直接跨服务导入内部模块 | Import 检查 | BLOCKER |
| AI-RULE-ARCH-009 | MUST | Java/Python 各自独立管理内部模块和依赖 | 模块依赖检查 | ERROR |
| AI-RULE-ARCH-010 | MUST | 发布前 Java 必须取得与准确配置版本及 Hash 绑定的 Python Validate 回执 | 集成测试 | BLOCKER |

## 4.2 模块依赖约束

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-ARCH-011 | MUST | Domain 不得依赖 Framework 和 Infrastructure | ArchUnit / Import Linter |
| AI-RULE-ARCH-012 | MUST | 模块之间只能依赖公开接口，不得直接访问其他模块内部实现 | 架构测试 |
| AI-RULE-ARCH-013 | MUST NOT | Agent 与 Workflow 不得形成双向模块依赖 | Import 图检测 |
| AI-RULE-ARCH-014 | MUST | Python API 和 Worker 应复用统一执行模块 | 集成测试 |
| AI-RULE-ARCH-015 | MUST | 新增基础设施依赖必须经过任务授权和依赖审查 | 依赖 Diff |

> 逐条设计依据、人工检查步骤与检查状态见 **`.ai/rules/01-architecture.md`**。

---

# 5. Java Platform 规则（JAVA）

目标技术基线：Java 21、Spring Boot 3、Spring Security、MyBatis、Springdoc。

具体依赖版本以经过批准的版本锁定文件为准。

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-JAVA-001 | MUST | Java Domain 层使用纯领域类型 | ArchUnit |
| AI-RULE-JAVA-002 | MUST NOT | Domain 不得直接依赖 Spring、MyBatis 或 HTTP 框架 | ArchUnit |
| AI-RULE-JAVA-003 | MUST | 数据库访问只能通过本模块 Repository/Mapper | 架构测试 |
| AI-RULE-JAVA-004 | MUST NOT | Java 不得直接访问 Python AI Engine 内部表 | 数据库权限、代码扫描 |
| AI-RULE-JAVA-005 | MUST | Java 负责模型、Prompt、KB、Agent、Tool、Workflow 的管理配置 | 模块测试 |
| AI-RULE-JAVA-006 | MUST | Java 负责用户授权、审批、Usage 唯一账本和审计 | 集成测试 |
| AI-RULE-JAVA-007 | MUST NOT | Java 不得使用模型 SDK 承担实际 AI 执行 | 依赖扫描 |
| AI-RULE-JAVA-008 | MUST | Java 通过公开 Port 调用 Python 执行校验能力 | 契约测试 |
| AI-RULE-JAVA-009 | MUST | 配置发布必须验证版本、Hash 和回执绑定关系 | 集成测试 |
| AI-RULE-JAVA-010 | MUST NOT | 不得使用 SQLAlchemy 或其他 Python 执行层技术代替 Java 平台治理 | 依赖检查 |

补充：

- Java 模块之间通过公开 API 交互。
- Mapper、HTTP、MQ 等框架实现属于 Adapter。
- Common 模块不得引入供应商 SDK 或数据库实现。
- Java 的 Task 状态属于控制意图和执行投影，不得冒充 Python 的实际执行状态。

---

# 6. Python AI Engine 规则（PY）

目标技术基线：Python 3.12+、FastAPI、Pydantic、SQLAlchemy、Alembic、LangGraph。

实际依赖版本以批准后的锁定文件为准。

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-PY-001 | MUST | Python 必须采用 api/application/domain/infrastructure 分层 | Import Linter |
| AI-RULE-PY-002 | MUST NOT | Domain 不得直接依赖 FastAPI、SQLAlchemy 等框架 | Import Linter |
| AI-RULE-PY-003 | MUST | 跨模块使用公开 Port、Protocol 或公开 Application API | AST/Import 检查 |
| AI-RULE-PY-004 | MUST | 模型调用统一经过 Model Gateway | 依赖扫描 |
| AI-RULE-PY-005 | MUST | Provider SDK 只能存在于对应 Adapter | Import 检查 |
| AI-RULE-PY-006 | MUST NOT | 不得直接实现第二套 Java 用户、租户和权限管理系统 | 架构审查 |
| AI-RULE-PY-007 | MUST NOT | 不得直接连接 platform_db | 数据库权限、配置检查 |
| AI-RULE-PY-008 | MUST | Python 只连接 ai_engine_db | 数据库账号权限 |
| AI-RULE-PY-009 | MUST | Python 保存执行 Manifest、Step、Attempt、Checkpoint 和执行事实 | 数据库测试 |
| AI-RULE-PY-010 | MUST NOT | 不得使用 SQLAlchemy create_all 代替正式数据库迁移 | 迁移检查 |
| AI-RULE-PY-011 | MUST | 数据库变更必须通过 Alembic 迁移管理 | Migration 检查 |
| AI-RULE-PY-012 | MUST | RAG 核心流程不得绑定 LangGraph 节点类型 | Import 检查 |

Python 工程质量门禁：

- Ruff。
- Mypy。
- Pytest。
- Alembic Migration Check。
- Import Linter。
- 真实 PostgreSQL 集成测试。
- 真实 MQ 集成测试。

---

# 7. React 前端规则（FE）

目标技术基线：React、TypeScript Strict、Vite。

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-FE-001 | MUST | TypeScript 必须启用 Strict 模式 | TypeScript Compiler |
| AI-RULE-FE-002 | MUST | 页面和业务功能采用 Feature-based 模块组织 | ESLint、自定义检查 |
| AI-RULE-FE-003 | MUST | 服务端状态通过统一 Query 层管理 | 代码审查 |
| AI-RULE-FE-004 | MUST | 编辑器本地状态与服务端状态明确分离 | 代码审查 |
| AI-RULE-FE-005 | MUST NOT | 不得将 Bearer Token 或 Provider Key 存入 localStorage | 安全扫描 |
| AI-RULE-FE-006 | MUST NOT | 不得将 Token、Key 或敏感参数放入 URL | 安全扫描 |
| AI-RULE-FE-007 | MUST | 用户身份切换时清理相关 Query、Store、Editor、SSE 状态 | E2E |
| AI-RULE-FE-008 | MUST NOT | 不得通过隐藏按钮代替服务端授权 | 安全集成测试 |
| AI-RULE-FE-009 | MUST | 共享 API 类型从正式契约生成或同步 | OpenAPI Diff |
| AI-RULE-FE-010 | MUST NOT | 不得将生成的 TypeScript 类型当作运行时输入校验 | Schema 测试 |

前端质量门禁：

- Typecheck。
- ESLint。
- Vitest。
- Build。
- Playwright。
- CSP 实际浏览器验证。

---

# 8. 数据库约束规则（DB）

架构决策 ADR-203：同一 PostgreSQL 实例内使用两个独立数据库和独立账号。

| 规则编号 | 等级 | 规则内容 | 强制检查 | 失败处理 |
|---|---|---|---|---|
| AI-RULE-DB-001 | MUST | Java 业务数据只存储在 platform_db | DB 权限测试 | BLOCKER |
| AI-RULE-DB-002 | MUST | Python 执行数据只存储在 ai_engine_db | DB 权限测试 | BLOCKER |
| AI-RULE-DB-003 | MUST NOT | 禁止跨数据库 JOIN | SQL 检查、DB 权限 | BLOCKER |
| AI-RULE-DB-004 | MUST NOT | 禁止跨数据库外键 | DDL 检查 | BLOCKER |
| AI-RULE-DB-005 | MUST NOT | 禁止通过共享数据库账号绕过服务边界 | DB 权限检查 | BLOCKER |
| AI-RULE-DB-006 | MUST | 业务表必须具备正确的租户隔离设计 | DDL 检查、集成测试 | BLOCKER |
| AI-RULE-DB-007 | MUST | 跨租户关联必须校验 tenant_id 一致性 | 复合外键/集成测试 | BLOCKER |
| AI-RULE-DB-008 | MUST | 所有数据库结构变更必须有迁移文件 | Migration Check | ERROR |
| AI-RULE-DB-009 | MUST NOT | 不得擅自删除或重命名已被消费者使用的字段 | Schema Diff | BLOCKER |
| AI-RULE-DB-010 | MUST | 唯一索引、幂等键和状态约束必须与正式契约一致 | DDL 测试 | ERROR |
| AI-RULE-DB-011 | MUST | 金额使用 Decimal/Numeric，禁止浮点金额计算 | 静态检查 | ERROR |
| AI-RULE-DB-012 | MUST | 未知 Usage 数据必须保留 NULL/UNKNOWN 语义 | 数据测试 | BLOCKER |

补充：

- PostgreSQL 是当前数据库架构基线。
- Python Engine 使用 pgvector。
- MySQL 不作为默认新增数据库。
- 不允许为了方便查询而将两个服务的数据复制成共享业务表。
- 跨服务数据必须通过 API、事件或受控投影获取。---

# 9. API 与事件契约规则（API）

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-API-001 | MUST | Java Public API 与 Python Internal API 必须明确分离 | OpenAPI 检查 |
| AI-RULE-API-002 | MUST | 内部 API 必须校验服务身份 | 安全集成测试 |
| AI-RULE-API-003 | MUST | 请求和响应结构必须与正式 Schema 一致 | JSON Schema 校验 |
| AI-RULE-API-004 | MUST NOT | 不得在未批准的情况下修改已发布接口字段语义 | OpenAPI Diff |
| AI-RULE-API-005 | MUST | 破坏性 API 变更必须有版本和迁移方案 | 契约兼容检查 |
| AI-RULE-API-006 | MUST | MQ 消息必须有稳定消息 ID 和幂等处理 | 集成测试 |
| AI-RULE-API-007 | MUST | Outbox/Inbox 必须支持至少一次投递和去重 | 故障注入测试 |
| AI-RULE-API-008 | MUST NOT | 不得宣称跨服务端到端 Exactly Once | 文档与代码审查 |
| AI-RULE-API-009 | MUST | SSE 必须支持原 Run 事件重放 | E2E |
| AI-RULE-API-010 | MUST NOT | SSE 断线不得自动创建新 Run | E2E |
| AI-RULE-API-011 | MUST | API 错误响应必须遵守统一错误契约 | Contract Test |
| AI-RULE-API-012 | MUST | 请求幂等键必须绑定租户、主体、操作和请求内容 | 安全集成测试 |

任何契约变更必须完成：

1. 修改唯一事实来源。
2. 检查所有生产者和消费者。
3. 执行 Schema 校验。
4. 执行兼容性 Diff。
5. 执行正例与负例测试。
6. 生成变更报告。

---

# 10. 安全与授权规则（SEC）

安全规则是最高优先级约束。

## 10.1 身份与 Delegation

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-SEC-001 | MUST | Java 是用户身份与授权的唯一权威 | 安全集成测试 |
| AI-RULE-SEC-002 | MUST | Java→Python 使用 mTLS 和短期签名 Delegation | 安全集成测试 |
| AI-RULE-SEC-003 | MUST | Delegation 必须验证 iss、aud、tenant、user、run、manifestHash 和授权范围 | 正负例测试 |
| AI-RULE-SEC-004 | MUST NOT | 不得使用裸 Header 或客户端自报角色作为授权依据 | 静态检查、反例测试 |
| AI-RULE-SEC-005 | MUST | 必须严格校验 Delegation exp | 边界测试 |
| AI-RULE-SEC-006 | MUST | 受保护操作执行前必须动态检查当前授权 | 集成测试 |
| AI-RULE-SEC-007 | MUST | Java 授权服务不可用时受保护操作必须 Fail Closed | 故障注入 |
| AI-RULE-SEC-008 | MUST NOT | 不得使用过期 Delegation 放行执行 | 反例测试 |

## 10.2 Tool 与审批

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-SEC-009 | MUST | Tool 权限必须取当前用户授权、发布绑定、Tool Policy 和资源范围的交集 | 权限测试 |
| AI-RULE-SEC-010 | MUST | 高风险操作必须经过 Java 审批服务 | 安全集成测试 |
| AI-RULE-SEC-011 | MUST | 审批必须绑定 tenant、user、run、toolVersion、argsHash、action、expiry、nonce | 参数绑定测试 |
| AI-RULE-SEC-012 | MUST | 审批票据必须通过 Java 原子 CAS 一次消费 | 并发测试 |
| AI-RULE-SEC-013 | MUST NOT | 不得将 LangGraph interrupt 当成审批 | 反例测试 |
| AI-RULE-SEC-014 | MUST NOT | 不得使用任意非空字符串作为审批凭据 | 反例测试 |
| AI-RULE-SEC-015 | MUST NOT | 模型不得自行批准高风险操作 | 对抗测试 |

## 10.3 密钥、网络和文件

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-SEC-016 | MUST | Provider Key 由 Java 管理生命周期和加密 | 安全审查 |
| AI-RULE-SEC-017 | MUST | Python 只能使用最小权限、短期 Secret Lease | 安全集成测试 |
| AI-RULE-SEC-018 | MUST NOT | Secret 不得进入 Manifest、MQ、Prompt、SSE、日志和 Checkpoint | 敏感信息扫描 |
| AI-RULE-SEC-019 | MUST | 外部 HTTP/MCP 连接必须实施 SSRF 防护 | 网络安全测试 |
| AI-RULE-SEC-020 | MUST | 上传文件必须隔离扫描和解析 | 文件安全测试 |
| AI-RULE-SEC-021 | MUST NOT | 不得提供永久公开文件 URL 作为授权下载机制 | 安全检查 |
| AI-RULE-SEC-022 | MUST | Markdown、HTML、SVG 等内容必须进行安全渲染 | 浏览器安全测试 |
| AI-RULE-SEC-023 | MUST | 日志不得记录完整密钥、Token、敏感正文或隐藏思维链 | 日志扫描 |

---

# 11. Agent、Tool 与 AI 执行规则（AI）

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-AI-001 | MUST | Agent 执行必须绑定不可变 Manifest | 集成测试 |
| AI-RULE-AI-002 | MUST | 每次执行必须验证 Manifest Hash | 正负例测试 |
| AI-RULE-AI-003 | MUST | Tool 执行必须先验证权限和资源范围 | 安全测试 |
| AI-RULE-AI-004 | MUST | Tool 输入必须执行 Schema 校验 | 单元测试 |
| AI-RULE-AI-005 | MUST | Tool 输出必须执行 Schema 校验和安全处理 | 单元测试 |
| AI-RULE-AI-006 | MUST NOT | 不得根据模型输出动态注册新 Tool 或扩大权限 | 反例测试 |
| AI-RULE-AI-007 | MUST | 外部副作用执行前必须持久化 Intent/LogicalCallId | 数据库集成测试 |
| AI-RULE-AI-008 | MUST | 外部副作用超时且结果不确定时必须进入 UNKNOWN | 故障注入 |
| AI-RULE-AI-009 | MUST NOT | UNKNOWN 不得直接盲目重试 | 故障注入 |
| AI-RULE-AI-010 | MUST | Checkpoint 必须保留原始版本和 Attempt 历史 | 恢复测试 |
| AI-RULE-AI-011 | MUST NOT | Checkpoint 不得保存长期 Key 或长期授权 Token | 敏感信息扫描 |
| AI-RULE-AI-012 | MUST | 恢复执行必须重新验证当前权限 | 恢复安全测试 |
| AI-RULE-AI-013 | MUST | Deadline、Token Budget、Tool 次数限制必须跨 Attempt 共享 | 状态测试 |
| AI-RULE-AI-014 | MUST NOT | 恢复执行不得重复执行已经成功的外部副作用 | 故障恢复测试 |

---

# 12. RAG 与数据生命周期规则（DATA）

## 12.1 RAG

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-DATA-001 | MUST | RAG 检索必须在 ANN 前应用 Tenant 和 ACL 过滤 | 检索集成测试 |
| AI-RULE-DATA-002 | MUST | 必须绑定有效 Generation 和 Document Version | 检索测试 |
| AI-RULE-DATA-003 | MUST | 不得因为召回不足而放宽权限过滤 | 安全反例 |
| AI-RULE-DATA-004 | MUST | 输出前必须重新验证证据访问权限 | 安全集成测试 |
| AI-RULE-DATA-005 | MUST | 引用必须来自真实 Evidence Map | 引用测试 |
| AI-RULE-DATA-006 | MUST NOT | 模型不得自行创建不存在的 Evidence ID | 反例测试 |
| AI-RULE-DATA-007 | MUST | 原始 Locator 必须可追溯到实际文档位置 | 数据测试 |
| AI-RULE-DATA-008 | MUST | 未检索到充分证据时必须允许返回证据不足 | 评测测试 |

## 12.2 生命周期

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-DATA-009 | MUST | 文档进入 DELETING 后必须立即撤销访问能力 | 集成测试 |
| AI-RULE-DATA-010 | MUST | Python 清理成功后必须发送删除 ACK | 事件测试 |
| AI-RULE-DATA-011 | MUST | Java 收到有效 ACK 后才可以完成最终删除状态 | 状态测试 |
| AI-RULE-DATA-012 | MUST | Generation 必须先构建并验证，再由 Java 控制面激活 | 流程测试 |
| AI-RULE-DATA-013 | MUST NOT | 未 READY 或未激活的 Generation 不得参与检索 | 负例测试 |
| AI-RULE-DATA-014 | MUST | Memory 必须具备用户和租户范围隔离 | 安全集成测试 |

## 12.3 Usage 与计量

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-DATA-015 | MUST | Java 是唯一 Usage 账本 | 数据一致性测试 |
| AI-RULE-DATA-016 | MUST | Python 必须逐 Provider Attempt 上报原始计量事实 | 事件测试 |
| AI-RULE-DATA-017 | MUST NOT | Python 不得建立第二套独立业务计费账本 | 架构检查 |
| AI-RULE-DATA-018 | MUST | callId 与 attemptNo 必须能够唯一识别实际调用尝试 | 唯一索引测试 |
| AI-RULE-DATA-019 | MUST | 未知 Token 或成本不得记为 0 | 数据测试 |
| AI-RULE-DATA-020 | MUST | Usage 重复事件必须幂等处理 | 并发和重复投递测试 |
| AI-RULE-DATA-021 | MUST | 多币种成本必须保留原始币种 | 数据测试 |
| AI-RULE-DATA-022 | MUST | Pricing Snapshot 必须绑定明确版本 | 账本测试 |

---

# 13. 测试与质量规则（TEST）

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-TEST-001 | MUST | 每个业务功能必须有对应测试用例 | 测试追踪矩阵 |
| AI-RULE-TEST-002 | MUST | 每个关键架构规则必须有合法正例和违规反例 | 架构测试 |
| AI-RULE-TEST-003 | MUST | 安全规则必须有拒绝访问的负向测试 | 安全测试 |
| AI-RULE-TEST-004 | MUST | 核心数据库变更必须执行真实 Migration 测试 | DB Integration |
| AI-RULE-TEST-005 | MUST | Outbox/Inbox 必须执行重复投递和故障恢复测试 | 故障注入 |
| AI-RULE-TEST-006 | MUST | Tool UNKNOWN 必须执行中断和恢复测试 | 故障注入 |
| AI-RULE-TEST-007 | MUST | RAG 必须使用固定正向和负向评测集 | Evaluation |
| AI-RULE-TEST-008 | MUST | Mock 测试不得替代真实 Provider 兼容性验收 | 集成测试 |
| AI-RULE-TEST-009 | MUST | Mock ACL 测试不得替代 ANN 前权限过滤验收 | 检索集成测试 |
| AI-RULE-TEST-010 | MUST | 关键功能必须具备端到端测试 | Playwright/API E2E |
| AI-RULE-TEST-011 | MUST | 测试报告必须保留执行命令和退出码 | 报告检查 |
| AI-RULE-TEST-012 | MUST NOT | 不得以历史原型测试数量证明新架构验收完成 | 报告审查 |

## 13.1 测试覆盖要求

每个核心业务能力至少考虑：

- 正常流程。
- 参数异常。
- 权限拒绝。
- 跨租户访问。
- 重复请求。
- 并发请求。
- 超时。
- 依赖服务不可用。
- 进程重启。
- 数据恢复。
- 资源删除。
- 状态不一致。

具体测试数量和通过阈值由对应测试用例及验收基线确定，不允许通过随意设置测试数量代替覆盖质量。

---

# 14. 运维与交付规则（OPS）

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-OPS-001 | MUST | 所有环境配置必须区分开发、测试和生产 | 配置检查 |
| AI-RULE-OPS-002 | MUST NOT | 不得将真实生产 Secret 提交到 Git | Secret Scanner |
| AI-RULE-OPS-003 | MUST | 数据库迁移必须具备版本记录 | Migration 检查 |
| AI-RULE-OPS-004 | MUST | 生产发布必须执行质量门禁 | CI/CD |
| AI-RULE-OPS-005 | MUST | 关键操作必须具备 TraceId 和可审计记录 | 集成测试 |
| AI-RULE-OPS-006 | MUST | 监控必须覆盖服务健康、错误率、延迟和资源使用 | 监控检查 |
| AI-RULE-OPS-007 | MUST | 部署必须具备回滚和故障恢复方案 | 发布验收 |
| AI-RULE-OPS-008 | MUST NOT | 不得将本地开发环境通过当作生产部署验收 | 部署验收 |

---

# 15. 项目治理与变更规则（GOV）

| 规则编号 | 等级 | 规则内容 | 强制检查 |
|---|---|---|---|
| AI-RULE-GOV-001 | MUST | 正式架构变更必须有 ADR | ADR 检查 |
| AI-RULE-GOV-002 | MUST | 数据库契约变更必须同步所有消费者 | 契约 Diff |
| AI-RULE-GOV-003 | MUST | API 变更必须更新机器可读契约 | OpenAPI 检查 |
| AI-RULE-GOV-004 | MUST | 安全规则变更必须有安全影响分析 | 安全审查 |
| AI-RULE-GOV-005 | MUST | 规则变更必须更新规则注册表 | 规则 Diff |
| AI-RULE-GOV-006 | MUST | 规则废弃必须记录替代规则 | 生命周期检查 |
| AI-RULE-GOV-007 | MUST | 临时例外必须记录责任人、理由、范围和到期条件 | 例外登记 |
| AI-RULE-GOV-008 | MUST NOT | AI Agent 不得自行批准自己的规则例外 | 人工审批 |

---

# 16. 规则与项目正式设计的映射

规则必须追溯到项目事实来源，不能成为独立的第二套架构文档。

| 规则领域 | 主要事实来源 |
|---|---|
| 核心开发流程 | `AGENTS.md` / `docs/12-AI-Agent开发规范/AI-Agent开发规范.md` / `docs/00-项目治理/文档状态与变更规范.md` §9 |
| Java/Python 职责 | `docs/02-系统架构/Java-Python职责边界.md` / `ADR-201` / `ADR-202` |
| 架构决策 | `docs/02-系统架构/架构决策记录.md` / `docs/02-系统架构/ADR/`（ADR-201~208） |
| 模块依赖 | `docs/02-系统架构/模块划分.md` §2、§3、§4 |
| 技术版本 | `docs/02-系统架构/版本基线.md` / `docs/02-系统架构/技术选型.md` |
| 数据库归属 | `docs/06-数据库设计/数据字典.md` / `docs/02-系统架构/ADR/ADR-203` |
| API 与事件 | `docs/07-接口与事件契约/API契约.md` / `docs/07-接口与事件契约/CONTRACT-001~015` / `contracts/` |
| 安全与授权 | `docs/09-安全设计/安全设计.md` / `docs/02-系统架构/ARCH-006` / `ADR-206` / `ADR-207` |
| RAG | `docs/05-Python-AI架构/RAG与文档处理设计.md` / `docs/02-系统架构/ARCH-007` |
| Agent 与 Workflow | `docs/05-Python-AI架构/Agent工具与记忆设计.md` / `docs/05-Python-AI架构/Workflow与异步任务设计.md` / `docs/02-系统架构/ARCH-008` |
| 评测 | `docs/10-测试与验收/评估与治理设计.md` |
| 需求依据 | `docs/01-产品需求/`（PRD-01~17） / `docs/00-项目治理/需求追踪矩阵.md` |

当不同来源出现冲突时：

1. 不允许 AI Agent 自行判断哪个设计更合理。
2. 必须指出冲突文件、章节和具体内容。
3. 暂停受影响的实现。
4. 通过正式变更流程确定唯一有效版本。
5. 同步所有受影响的消费者和规则。

---

# 17. `.ai/` 规则目录映射

本清单是规则注册表，详细规则按领域拆分到 `.ai/rules/`。

```text
.ai/
├── README.md
│
├── governance/
│   ├── AI-GOV-001-开发约束规则清单.md     ← 本文件（规则编号与状态的唯一索引）
│   ├── rule-lifecycle.md
│   ├── exception-policy.md
│   └── change-policy.md
│
├── rules/                                ← Agent 实际读取的领域规则文件
│   ├── 00-core.md
│   ├── 01-architecture.md
│   ├── 02-java.md
│   ├── 03-python.md
│   ├── 04-frontend.md
│   ├── 05-database.md
│   ├── 06-api-contracts.md
│   ├── 07-security.md
│   ├── 08-agent-execution.md
│   ├── 09-rag-data.md
│   ├── 10-testing.md
│   ├── 11-operations.md
│   └── 12-governance.md              ← GOV 域（§15 的 8 条；原稿目录未含，DEC 后补）
│
├── workflows/
│   ├── feature-development.md
│   ├── bug-fix.md
│   ├── refactoring.md
│   ├── contract-change.md
│   ├── database-migration.md
│   └── release.md
│
├── tasks/
│   ├── README.md
│   └── templates/
│       └── task-template.md
│
├── scripts/
│   ├── verify_architecture.py
│   ├── verify_contracts.py
│   ├── verify_dependencies.py
│   ├── verify_security.py
│   ├── verify_tests.py
│   └── verify_all.py
│
├── fixtures/
│   ├── architecture-violations/
│   ├── security-negative-cases/
│   └── contract-breaking-changes/
│
├── checklists/
│   ├── development.md
│   ├── testing.md
│   └── delivery.md
│
└── reports/
    └── README.md
```

> ⚠️ **该结构是目标结构，不代表这些文件和脚本已经创建。**
> 当前已创建文件见 §19.2「本文件落地状态」。

根目录 `AGENTS.md`、`CLAUDE.md` 和工具原生规则文件仍然保留，作为不同 Coding Agent 的加载入口；共享规则以 `.ai/` 为唯一管理中心。

---

# 18. 自动化门禁映射

规则不能只依赖 AI Agent 自我检查。后续需要把规则转换成机器可以执行的检查。

| 检查类别 | 建议技术 | 主要检查对象 |
|---|---|---|
| Java 架构 | ArchUnit | Domain、模块依赖 |
| Python 架构 | Import Linter、AST | 分层、跨模块依赖 |
| 前端边界 | ESLint、自定义脚本 | Python 内部 API、危险存储 |
| 数据库 | PostgreSQL 权限测试、Alembic | 两库隔离、迁移 |
| API 契约 | OpenAPI Diff、JSON Schema | 请求响应和兼容性 |
| 安全 | Secret Scanner、自定义负例 | Secret、授权和敏感信息 |
| RAG | 真实 PostgreSQL/pgvector 测试 | ACL 前置、Generation |
| Agent | Pytest、故障注入 | UNKNOWN、Checkpoint、审批 |
| 消息 | MQ 集成测试 | Outbox、Inbox、重复投递 |
| 前端 | Vitest、Playwright | 身份切换、SSE、权限体验 |
| 综合门禁 | CI/CD | 全部强制规则 |

每个自动化规则必须具备两种验证：

**正例：** 合法代码能够通过。
**反例：** 故意引入违规代码，检查系统能够发现并失败。

例如：

| 规则 | 正例 | 反例 |
|---|---|---|
| AI-RULE-ARCH-006 | React 只调用 Java API | React 调用 Python Internal API |
| AI-RULE-DB-007 | Tenant A 访问自己的资源 | Tenant A 关联 Tenant B 的资源 |
| AI-RULE-SEC-005 | 有效 Delegation | 过期 Delegation |
| AI-RULE-SEC-013 | Java 审批票据验证通过 | 仅调用 LangGraph interrupt |
| AI-RULE-DATA-001 | ANN 前应用 ACL | ANN 后才过滤 ACL |
| AI-RULE-AI-009 | UNKNOWN 先查询外部结果 | UNKNOWN 直接重试 |
| AI-RULE-DATA-020 | 重复 Usage 事件只记一次 | 重复事件重复入账 |

反例测试本身必须隔离执行，不能把故意违规代码合入正常生产模块。

---

# 19. 规则执行状态与当前实施边界

当前需要区分三种事实：

1. **设计规则已明确：** 现有架构、职责边界、安全设计中已有明确依据。
2. **自动化门禁待实现：** 尚未建立对应的检查脚本或 CI 规则。
3. **生产实现待验收：** 即使规则和检查脚本存在，也必须用真实运行环境验证。

### 19.1 自动化门禁覆盖现状（实测）

| 已有脚本 | 覆盖规则 | 说明 |
|---|---|---|
| `scripts/verify_docs.py` | AI-RULE-CORE-002（部分）、GOV-002/003（部分） | 文档链接 / ER 表名 / 字典一致 / 任务编号 |
| `scripts/contracts/validate_contracts.py` | AI-RULE-API-003（部分）、AI-RULE-DB-010（部分） | Schema / 错误码 / 安全契约 / 兼容性政策 / 双向 fixture |
| `database/scripts/check_ddl.py` | AI-RULE-DB-001~007（部分）、DB-010、DB-011 结构侧 | 结构 / 唯一约束 / 跨库红线 C4 / C3 文档一致 / migrations / rollback / 租户状态与成员门禁 |
| `scripts/testcases/validate_testcases.py` | AI-RULE-TEST-001（部分） | 测试用例 YAML 结构 / ID 唯一 / 引用有效 / 无证据不升级状态 |
| **`.ai/scripts/verify_architecture.py`** | ARCH-006 / ARCH-011 / ARCH-013 / PY-007 / PY-012 / FE-005 | 前端 /internal/v1、localStorage、domain 框架依赖、RAG↔langgraph、agent↔workflow 双向依赖、python 连接串 |
| **`.ai/scripts/verify_database.py`** | DB-001 / DB-002 / DB-003·004 / DB-006 / PY-010 | 双库表前缀隔离、跨库限定名、业务表 tenant_id、`create_all` 守卫 |
| **`.ai/scripts/verify_contracts.py`** | API-001 / API-003 / API-011 / DATA reasonCode | OpenAPI 前缀边界、CONTRACT-001 引用存在性、错误码↔模块视图双向覆盖、SC-016↔SC-004 enum |
| **`.ai/scripts/verify_security.py`** | SEC-004 / SEC-005 / SEC-018 / SEC-022 / FE-006 | 裸信任头、JWT 未验签、密钥/凭据字面量、危险 HTML 渲染、Token 进 URL |
| **`.ai/scripts/verify_dependencies.py`** | PY-001 / PY-004 / PY-005 / ARCH-003 / JAVA-004 / JAVA-007 / JAVA-010（PY-002 NOT_APPLICABLE） | Python 分层反向依赖、Provider SDK 位置、业务模块 httpx 直连、Java 18 个构建文件无禁用模型 SDK、Java 无 `ai_engine_db` 连接串 |
| **`.ai/scripts/verify_all.py`** | 汇总 | 依次运行上述 5 个检查器 |
| **`.ai/fixtures/run_fixtures.py`** | 正例 + 反例 | 5 正例（真实仓库 PASS）+ 25 反例（违规必须 FAIL，含规则标签） |
| **`backend-java/platform-bootstrap` ArchUnit** | JAVA-001 / JAVA-002 / JAVA-003（+ 模块依赖集合 / common 边界） | `ModuleArchTest` 覆盖 15 个业务模块；`ArchRulesNegativeTest` 3 条违规反例必须 FAIL（`mvn -o test` → 8 tests PASS） |
| **`frontend/eslint.config.js`** | ARCH-006 / FE-005 / FE-006 / SEC-022 | ESLint 扁平配置 + 4 条 `no-restricted-syntax` 安全规则（探针反向验证已捕获） |

**尚未建立**（对应规则当前仅有「人工检查」或「无检查机制」）：
Secret Scanner 完整引擎（本仓库仅有正则静态扫描 `verify_security.py`）；
运行期测试与真实 PostgreSQL IT（M1.1 起）。
**已补建**：`frontend/eslint.config.js`（ESLint 安全规则，4 条自定义 `no-restricted-syntax`）；
`backend-java/platform-bootstrap` ArchUnit 门禁（`ModuleArchTest` + `ArchRulesNegativeTest`）；
`python-ai/.importlinter`（Import Linter 4 契约：分层/禁止 SDK/Agent↔Workflow 双向/rag-langgraph）；
`.github/workflows/ci.yml`（CI 接入：4 job = 契约与文档 + Java + React + Python）。

### 19.2 本文件落地状态

| 项 | 状态 |
|---|---|
| `.ai/governance/AI-GOV-001-开发约束规则清单.md` | ✅ 已创建（本文件，V1.0-DRAFT） |
| `.ai/rules/00-core.md` | ✅ 已创建 |
| `.ai/rules/01-architecture.md` | ✅ 已创建 |
| `.ai/rules/02-java.md` ~ `12-governance.md` | ✅ 已创建（2026-12-17，全部 12 个领域文件） |
| `.ai/workflows/` | ✅ 已创建（2026-12-17：feature-development / bug-fix / refactoring / contract-change / database-migration / release） |
| `.ai/tasks/` | ✅ 已创建（README + `templates/task-template.md`） |
| `.ai/checklists/` | ✅ 已创建（development / testing / delivery） |
| `.ai/scripts/` | ✅ 已创建（2026-12-17：`_common.py`、`verify_architecture.py`、`verify_database.py`、`verify_contracts.py`、`verify_security.py`、`verify_dependencies.py`、`verify_all.py`） |
| `.ai/fixtures/` | ✅ 已创建（2026-12-17：architecture-violations 8 + database-violations 5 + contract-violations 4 + security-negative-cases 6 + `run_fixtures.py`） |
| `.ai/reports/` | ✅ 已创建（2026-12-17：`README.md` + `2026-12-17-ai-gov-gate-evidence.md`） |
| `frontend/eslint.config.js` | ✅ 已创建（2026-12-17：ESLint 扁平配置 + 4 条安全自定义规则） |
| `backend-java/` | ✅ 已创建（2026-12-17：17 模块多模块骨架 + 父 POM + ArchUnit 门禁；`mvn -o test` 26 tests PASS；`platform-security` 授权判定领域层 + `platform-tenant` 状态枚举） |
| 根目录 `AGENTS.md` 加载入口指向 `.ai/` | ✅ 已更新（2026-12-17） |

当前项目不是一个已经全部通过这些规则的生产系统。

特别是以下内容不能提前宣称已经完成：

- Java Platform 正式工程和模块边界。
- Java/Python 两数据库真实账号隔离。
- Delegation 的 mTLS、签名、撤销和动态授权。
- 高风险审批的一次性 CAS。
- ANN 前 ACL 过滤。
- UNKNOWN 外部副作用恢复。
- Outbox/Inbox 故障恢复。
- Provider 实际调用与 Usage 对账。
- 完整 CI 架构反例门禁。

这些必须在对应实现任务中逐步完成和验证。

---

# 20. 本规则清单验收标准

本文件完成的标准：

- 建立统一规则编号。
- 建立 MUST/MUST NOT/SHOULD/MAY 等级。
- 建立 BLOCKER/ERROR/WARNING/INFO 检查等级。
- 建立规则生命周期。
- 覆盖 Java、Python、React。
- 覆盖架构、数据库、API、事件。
- 覆盖身份、Delegation、审批、Tool。
- 覆盖 RAG、Usage、数据生命周期。
- 覆盖测试、交付与项目治理。
- 建立规则与正式设计文件的映射。
- 建立 `.ai/` 目录映射。
- 建立自动化正例与反例验证要求。
- 逐条完成正式规则批准。 ⏳ 本文件 V1.0-DRAFT，逐条批准待做
- 将规则拆分到 `.ai/rules/`。 ⏳ 已拆 00-core / 01-architecture，其余待做
- 建立各工具的规则加载入口。 ⏳ 根 `AGENTS.md` 已指向 `.ai/`，Claude Code / Cursor / Codex 原生入口待做
- 实现自动化检查脚本。 ⏳/✅ 部分（`.ai/scripts/` 已建 5 个检查器：架构边界 / 双库隔离 / 契约一致性 / 安全静态 / 依赖分层；`frontend/eslint.config.js` 内置 4 条安全规则；其余规则仍 MANUAL）
- 建立违规反例测试集。 ⏳/✅ 部分（`.ai/fixtures/` 已建 23 反例 + ESLint 探针反向验证，`run_fixtures.py` 5 正例 + 23 反例全部符合预期；其余规则反例待建）
- 接入 CI/CD 强制门禁。 ⏳ 待做（`verify_all.py` 当前需手工执行）

**验收结论：** 本文件作为 AI 工程治理规则注册表 V1.0-DRAFT，规则体系和覆盖范围已建立；
`.ai/scripts/` 5 个静态检查器 + 23 反例 + `frontend/eslint.config.js` 已落地并有实测证据
（`.ai/reports/2026-12-17-ai-gov-gate-evidence.md`）；运行期门禁（ArchUnit / Import Linter / CI）**尚未实施**，
不得宣称整个 AI Agent 开发约束体系已经验收通过。

---

# 21. 后续实施原则

后续不再通过增加大量规范文档来重复定义规则。

所有实施工作围绕 `.ai/` 展开：

1. 规则注册表是规则编号和状态的唯一索引。
2. `.ai/rules/` 是 Agent 实际读取的规则文件。
3. `AGENTS.md` 等是工具加载入口。
4. `.ai/workflows/` 定义标准开发流程。
5. `.ai/scripts/` 执行机器检查。
6. `.ai/fixtures/` 保存违规反例。
7. CI/CD 执行强制门禁。
8. `.ai/reports/` 保存真实执行证据。

**最终目标：无论使用哪个 AI Coding Agent，都必须在同一套架构、安全、契约和质量规则下开发。**

---

# 22. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| V1.0-DRAFT | 2026-12-17 | 建立；168 条规则（13 领域）；规则注册表 + `.ai/rules/00-core.md` + `.ai/rules/01-architecture.md` 首批落地 |