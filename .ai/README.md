# `.ai/` — AI Engineering Governance（AI 工程治理目录）

| 属性 | 内容 |
|---|---|
| 目录定位 | 项目 **AI Engineering Governance** 目录：AI Coding Agent（Claude Code / Cursor / Codex 等）与人工开发共用的规则管理中心 |
| 规则注册表 | `governance/AI-GOV-001-开发约束规则清单.md`（规则编号与状态的唯一索引） |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |
| 加载入口 | 根 `AGENTS.md`（工具原生入口保留）→ 本目录 |

> ⚠️ **状态声明（必读）**：自动化门禁脚本（`.ai/scripts/`）、违规反例（`.ai/fixtures/`）、执行证据（`.ai/reports/`）**已建立**；
> CI 已建立（`.github/workflows/ci.yml`：4 job）；但仅部分规则有静态门禁（其余为 `MANUAL`）。
> 「规则已写明」≠「检查已生效」≠「生产实现已验收」——三者分开记录。

---

## 1. 这个目录是什么

- **规则**：AI Agent 与人工开发必须遵守的工程约束（编号 `AI-RULE-{DOMAIN}-{NNN}`）。
- **规则注册表**：`governance/AI-GOV-001-开发约束规则清单.md`——所有规则编号、等级、检查等级的**唯一索引**。
- **领域规则**：`rules/*.md`——Agent 实际读取的规则文件，包含每条规则的**设计依据 → 检查方法 → 当前检查状态**。
- **入口**：根 `AGENTS.md`、`CLAUDE.md` 及各 Agent 原生规则文件只做加载入口，不重复定义规则。

## 2. 当前已创建文件（与目标结构对照）

```text
.ai/
├── README.md                                ← 本文件（已建）
├── governance/
│   └── AI-GOV-001-开发约束规则清单.md        ← 规则注册表（已建，V1.0-DRAFT）
├── rules/
│   ├── 00-core.md  ~  12-governance.md      ← 12 个领域规则文件（全部已建）
├── workflows/                               ← feature-development / bug-fix / refactoring /
│                                              contract-change / database-migration / release（已建）
├── tasks/
│   ├── README.md
│   └── templates/task-template.md            ← 已建
├── checklists/                              ← development / testing / delivery（已建）
├── scripts/
│   ├── _common.py
│   ├── verify_architecture.py
│   ├── verify_database.py
│   ├── verify_contracts.py
│   ├── verify_security.py
│   ├── verify_dependencies.py
│   └── verify_all.py                        ← 已建（首批 5 个检查器 + 汇总）
├── fixtures/
│   ├── run_fixtures.py                      ← 正例 + 反例验证运行器（5 正例 + 25 反例）
│   ├── architecture-violations/             ← 10 反例 + README
│   ├── database-violations/                 ← 5 反例 + README
│   ├── contract-violations/                 ← 4 反例 + README
│   └── security-negative-cases/             ← 6 反例 + README
├── reports/
│   ├── README.md                            ← 证据规范（已建）
│   └── 2026-12-17-ai-gov-gate-evidence.md   ← 本轮门禁实测证据（已建）
```

**尚未创建**（属计划，不是现状）：

| 目标路径 | 现状 |
|---|---|
| `governance/rule-lifecycle.md` / `exception-policy.md` / `change-policy.md` | ⏳ 未建（生命周期/例外/变更口径暂以 `AI-GOV-001` §2 与 `docs/00-项目治理/文档状态与变更规范.md` 为准） |

**已补的工程配置**（新增）：
- `frontend/eslint.config.js`（ESLint 扁平配置 + 4 条安全自定义规则，使用既有 devDependencies，未新增依赖）

## 3. 规则文件索引

| 文件 | 领域 | 规则 | 状态 |
|---|---|---|---|
| `governance/AI-GOV-001-开发约束规则清单.md` | 全部（168 条） | 规则注册表 | `DRAFT` V1.0-DRAFT |
| `rules/00-core.md` | CORE 核心开发流程 | CORE-001 ~ CORE-010（10 条） | 已建 |
| `rules/01-architecture.md` | ARCH 架构边界 | ARCH-001 ~ ARCH-015（15 条） | 已建 |
| `rules/02-java.md` | JAVA | JAVA-001 ~ JAVA-010（10 条） | ✅ 已建（2026-12-17） |
| `rules/03-python.md` | PY | PY-001 ~ PY-012（12 条） | ✅ 已建（2026-12-17） |
| `rules/04-frontend.md` | FE | FE-001 ~ FE-010（10 条） | ✅ 已建（2026-12-17） |
| `rules/05-database.md` | DB | DB-001 ~ DB-012（12 条） | ✅ 已建（2026-12-17） |
| `rules/06-api-contracts.md` | API | API-001 ~ API-012（12 条） | ✅ 已建（2026-12-17） |
| `rules/07-security.md` | SEC | SEC-001 ~ SEC-023（23 条） | ✅ 已建（2026-12-17） |
| `rules/08-agent-execution.md` | AI | AI-001 ~ AI-014（14 条） | ✅ 已建（2026-12-17） |
| `rules/09-rag-data.md` | DATA | DATA-001 ~ DATA-022（22 条） | ✅ 已建（2026-12-17） |
| `rules/10-testing.md` | TEST | TEST-001 ~ TEST-012（12 条） | ✅ 已建（2026-12-17） |
| `rules/11-operations.md` | OPS | OPS-001 ~ OPS-008（8 条） | ✅ 已建（2026-12-17） |
| `rules/12-governance.md` | GOV | GOV-001 ~ GOV-008（8 条） | ✅ 已建（2026-12-17，GOV 域新增文件） |

## 4. 规则怎么写（新增/修改规则时的约定）

1. **编号**：`AI-RULE-{DOMAIN}-{NNN}`，在 `AI-GOV-001` 注册表登记后才能被引用。
2. **必填字段**：规则编号、强制等级（MUST / MUST NOT / SHOULD / MAY）、检查等级（BLOCKER / ERROR / WARNING / INFO）、规则内容、**设计依据**（文档编号 + 章节）、**检查方法**、**当前检查状态**。
3. **设计依据**必须可定位到项目现有真源（PRD / ARCH / ADR / DB / CONTRACT / AUTH-SPEC / 治理规范），不得凭空新造第二套架构。
4. **状态语义**（`AI-GOV-001` §2.3）：`APPROVED` ≠ `VERIFIED`。没有真实执行通过的正例与反例验证，不得标 `VERIFIED`。
5. **例外**：走 `AI-GOV-001` §15 `AI-RULE-GOV-007/008`——AI Agent 不得自行批准自己的例外。

## 5. 当前检查状态（如实）

| 层 | 现状 |
|---|---|
| 规则文档 | ✅ 已建（`AI-GOV-001` + 12 个领域规则文件） |
| 领域规则拆分 | ✅ 完成（12 个领域文件，覆盖 168 条规则；2026-12-17） |
| 工作流 / 任务模板 / 检查清单 | ✅ 已建（`workflows/` 6 个、`tasks/`、`checklists/` 3 个；2026-12-17） |
| 自动化门禁 | ✅/⏳ **部分**：`.ai/scripts/` 已建 5 个检查器（架构边界 / 双库隔离 / 契约一致性 / 安全静态 / 依赖分层）+ `verify_all.py`；`frontend/eslint.config.js` 内置 4 条安全规则；其余规则仍 `MANUAL`（见 `AI-GOV-001` §19.1） |
| 违规反例 | ✅ **已建**：25 反例（架构 10 / 数据库 5 / 契约 4 / 安全 6）全部被拦截 + ESLint 探针反向验证通过 + ArchUnit 3 违规反例 |
| 执行证据归档 | ✅ `.ai/reports/2026-12-17-ai-gov-gate-evidence.md`（5 检查器 + 反例 + 全局门禁 + ESLint，实测退出码） |
| CI 强制门禁 | ✅ `.github/workflows/ci.yml`（4 job：契约/文档/.ai、Java、React、Python）；`verify.py` 10 步骤统一门禁（缺工具 BLOCKED 非 PASS） |
| 生产实现验收 | ⏳ 未开始（Java 工程尚不存在；Python/前端仍是原型） |

**可复跑命令**：

```bash
python .ai/scripts/verify_all.py        # 5 个检查器汇总
python .ai/fixtures/run_fixtures.py     # 5 正例 + 25 反例
cd frontend && npx eslint .             # 前端 ESLint（含 4 条安全自定义规则）
```

## 6. 相关入口

- 根 `AGENTS.md`——所有 Coding Agent 的加载入口（指向本目录）
- `docs/12-AI-Agent开发规范/AI-Agent开发规范.md`——AI Agent 开发规范（V2.0-DUAL 基线）
- `docs/00-项目治理/文档状态与变更规范.md`——文档状态、变更控制、AI Agent 文档执行协议（§9）
- `docs/00-项目治理/DOC-001-文档注册与真源清单.md`——文档编号与真源分配