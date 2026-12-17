# 12-governance —— 项目治理与变更规则（GOV）

| 属性 | 内容 |
|---|---|
| 规则域 | `GOV`（项目治理与变更管理） |
| 规则数量 | **8 条**（`AI-RULE-GOV-001` ~ `AI-RULE-GOV-008`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

> ⚠️ 本文件对应 `AI-GOV-001` §15（GOV 域 8 条）。`AI-GOV-001` §17 目录映射原稿的 `.ai/rules/{00..11}` 未含 GOV，
> 本文件经用户授权后新增为 `12-governance.md`（已在 `AI-GOV-001` §17 与 `.ai/README.md` 同步登记）。

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| 文档状态与变更规范 | `docs/00-项目治理/文档状态与变更规范.md`（§3 状态体系、§6 ADR 与决策闭环、§7 BLOCK 阻塞项治理、§8 变更控制流程、§9 AI Agent 文档执行协议） |
| 文档注册与真源 | `docs/00-项目治理/DOC-001-文档注册与真源清单.md` |
| 跨文件依赖 | `docs/00-项目治理/DOC-002-跨文件依赖矩阵.md` |
| 文档索引 | `docs/00-项目治理/文档索引.md` |
| 需求追踪 | `docs/00-项目治理/需求追踪矩阵.md` |
| 架构决策 | `docs/02-系统架构/架构决策记录.md`；`docs/02-系统架构/ADR/` |
| 变更裁定样例 | `docs/00-项目治理/DEC-DB-001` ~ `DEC-DB-006`、`DEC-API-001` ~ `DEC-API-008` |
| 规则注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |

---

### AI-RULE-GOV-001（MUST / BLOCKER）— 正式架构变更必须有 ADR

**设计依据**：`GOV-DOC-STATUS-001` §6「ADR 与决策闭环规则」（§6.1 ADR 必需内容、§6.2 ADR 关闭检查表）；`架构决策记录.md` §2。

**检查方法**：ADR 检查（`docs/02-系统架构/ADR/` 是否有对应独立记录；未建档事项不得假定已冻结）。当前 **ADR-204/205/209~213 未建档**（`架构决策记录.md`「未建档清单」）。

**当前检查状态**：`MANUAL`（无 ADR 存在性自动校验脚本）。

---

### AI-RULE-GOV-002（MUST / ERROR）— 数据库契约变更必须同步所有消费者

**设计依据**：`GOV-DOC-STATUS-001` §8.4「影响分析最低矩阵」、§8.5「数据库变更门禁」；`DOC-002-跨文件依赖矩阵.md`。

**检查方法**：契约 Diff + 文档引用检查（`scripts/verify_docs.py`：ER 表名 ↔ 数据字典、文档链接；`database/scripts/check_ddl.py` 的 C3 文档↔DDL 一致性）。

**当前检查状态**：`PARTIAL`（C3 与 verify_docs 覆盖表↔字典↔ER；**消费者清单比对**未自动化）。

---

### AI-RULE-GOV-003（MUST / ERROR）— API 变更必须更新机器可读契约

**设计依据**：`GOV-DOC-STATUS-001` §8.6「API/事件契约变更门禁」；`CONTRACT-001` §1.1（机器可读契约在 `contracts/`，`docs/07` 同名子目录只放索引）；`API契约.md` §8。

**检查方法**：OpenAPI 检查（`scripts/contracts/validate_contracts.py` + `scripts/verify_docs.py` 检查 `contracts/` 引用是否存在）。

**当前检查状态**：`PARTIAL`（`validate_contracts.py` 校验契约资产；**文档 ↔ 契约双向同步**未自动断言）。

---

### AI-RULE-GOV-004（MUST / BLOCKER）— 安全规则变更必须有安全影响分析

**设计依据**：`GOV-DOC-STATUS-001` §8.2「变更等级与审批」；`安全设计.md`；`AI-GOV-001` §10。

**检查方法**：安全审查（安全规则/安全契约/授权逻辑变更必须附安全影响分析）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-GOV-005（MUST / ERROR）— 规则变更必须更新规则注册表

**设计依据**：`AI-GOV-001` §2.4「规则唯一编号」、§22「后续实施原则」第 1 条「规则注册表是规则编号和状态的唯一索引」。

**检查方法**：规则 Diff（`.ai/rules/*.md` 的规则编号必须在 `AI-GOV-001` 注册表存在；注册表条目必须在 `.ai/rules/` 有落地定义）。

**当前检查状态**：`MANUAL`（无规则一致性脚本；`.ai/scripts/verify_all.py` 未建）。

---

### AI-RULE-GOV-006（MUST / ERROR）— 规则废弃必须记录替代规则

**设计依据**：`AI-GOV-001` §2.3「规则生命周期」（`DEPRECATED` = 已废弃，由新规则替代）；`GOV-DOC-STATUS-001` §4.4「变更历史」。

**检查方法**：生命周期检查（`DEPRECATED` 条目必须写明 `supersededBy`）。

**当前检查状态**：`MANUAL`（当前无 `DEPRECATED` 规则）。

---

### AI-RULE-GOV-007（MUST / ERROR）— 临时例外必须记录责任人、理由、范围和到期条件

**设计依据**：`AI-GOV-001` §2.3「`EXCEPTION`：经授权存在临时例外」；`GOV-DOC-STATUS-001` §7（BLOCK 阻塞项治理：字段、严重级别、关闭规则）。

**检查方法**：例外登记（`.ai/governance/exception-policy.md` 尚未创建——目标结构；暂以 `GOV-DOC-STATUS-001` §7 的 BLOCK 字段为准）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-GOV-008（MUST NOT / BLOCKER）— AI Agent 不得自行批准自己的规则例外

**设计依据**：`GOV-DOC-STATUS-001` §9.4「Agent 明确禁止事项」；`AI-GOV-001` §1.1「AI Agent 不可以：…自行降低安全要求」；§2.3「`EXCEPTION` 经授权」。

**检查方法**：人工审批（例外必须由人确认；Agent 不得自批）。

**当前检查状态**：`MANUAL`。

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| GOV-002、GOV-003 | `PARTIAL`（`verify_docs.py` / `validate_contracts.py` 覆盖部分一致性；消费者比对未自动化） |
| GOV-001、GOV-004 ~ GOV-008 | `MANUAL` |

**说明**：`AI-GOV-001` §17 的 `.ai/rules/` 目录映射原稿未含 GOV 域文件；本文件为新增，需在 `AI-GOV-001` §17 与 `.ai/README.md` 同步登记。