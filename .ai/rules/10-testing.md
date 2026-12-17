# 10-testing —— 测试与质量规则（TEST）

| 属性 | 内容 |
|---|---|
| 规则域 | `TEST`（测试与质量） |
| 规则数量 | **12 条**（`AI-RULE-TEST-001` ~ `AI-RULE-TEST-012`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

> ⚠️ **当前事实**：测试用例集已建 2 套（`TC-001` 26 条 / `TC-002` 22 条，全部 `NOT_RUN`），校验器 `scripts/testcases/validate_testcases.py` 已接入；
> 但**架构反例、故障注入、固定评测集、E2E 均未建立**。

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| 测试层级与验收门 | `docs/10-测试与验收/测试验收矩阵.md`（§1 层级与环境、§2 管理与执行一致性、§3 AI 功能与安全、§4 治理/前端/部署、§4.1 身份与审批专项、§5 压测与证据、§6 交付清单） |
| 评估与治理 | `docs/10-测试与验收/评估与治理设计.md` |
| 测试用例 | `docs/10-测试与验收/测试用例/TC-001-租户管理.yaml`、`TC-002-用户与成员管理.yaml` |
| 用例校验器 | `scripts/testcases/validate_testcases.py` |
| 契约双向 fixture | `contracts/compatibility/fixtures/{positive,negative}/cases.yaml` |
| 验证脚本 | `scripts/verify.py`（旧 backend/Maven，需 M0.1 修复）、`scripts/verify_docs.py`、`scripts/contracts/validate_contracts.py`、`database/scripts/check_ddl.py` |
| 状态语义 | `docs/00-项目治理/文档状态与变更规范.md` §3.5；根 `AGENTS.md` §5「缺环境标 BLOCKED/NOT_RUN，失败标 FAIL，禁止跳过后输出整体 PASS」 |

---

### AI-RULE-TEST-001（MUST / ERROR）— 每个业务功能必须有对应测试用例

**设计依据**：`测试验收矩阵.md`；`docs/00-项目治理/需求追踪矩阵.md`；`scripts/testcases/validate_testcases.py`（用例集结构校验）。

**检查方法**：测试追踪矩阵（需求 → 用例覆盖）；`validate_testcases.py`（YAML 结构 / ID 唯一 / 引用有效 / 状态升级需证据）。

**当前检查状态**：`PARTIAL`（`validate_testcases.py` 已接入 `verify.py`，当前 2 集 48 条；**覆盖率（需求 → 用例）未自动统计**）。

---

### AI-RULE-TEST-002（MUST / ERROR）— 每个关键架构规则必须有合法正例和违规反例

**设计依据**：`测试验收矩阵.md`；`docs/02-系统架构/模块划分.md` §4「每条规则需合法样本 PASS 与违规样本 FAIL」；`AI-GOV-001` §18「正例 / 反例」。

**检查方法**：架构测试（ArchUnit / Import Linter）+ 反例 fixture（`.ai/fixtures/architecture-violations/`）。

**当前检查状态**：`MANUAL`（`.ai/fixtures/` 未创建；无 ArchUnit / Import Linter）。

---

### AI-RULE-TEST-003（MUST / BLOCKER）— 安全规则必须有拒绝访问的负向测试

**设计依据**：`测试验收矩阵.md` §3「AI 功能与安全」、§4.1「身份与审批专项」；`安全设计.md` §7；`AI-GOV-001` §10。

**检查方法**：安全测试（负向用例：越权、伪造、过期、跨租户均必须拒绝）。

**当前检查状态**：`MANUAL`（`contracts/security/auth-reason-codes.yaml` 等契约层已建，但运行期负向安全测试未建）。

---

### AI-RULE-TEST-004（MUST / ERROR）— 核心数据库变更必须执行真实 Migration 测试

**设计依据**：`DB-013`（CI 四类检查 C1-C4）；`database/README.md`「实机验证结果（2026-12-15）」；`测试验收矩阵.md`。

**检查方法**：DB Integration（真实 PostgreSQL 16.15 / WSL Ubuntu 的空库全量执行 + 回滚链）。

**当前检查状态**：`PARTIAL`（`database/README.md` 记录了 2026-12-15 实机验证 PASS：platform 81→82 表、回滚至空库 0 表；**但 `DEC-DB-006` 新增 `sys_member_invitation` 后的实机重跑尚未执行**）。

---

### AI-RULE-TEST-005（MUST / ERROR）— Outbox/Inbox 必须执行重复投递和故障恢复测试

**设计依据**：`ADR-208`；`ARCH-005`；`测试验收矩阵.md`。

**检查方法**：故障注入（重复投递去重 / 崩溃恢复）。

**当前检查状态**：`MANUAL`（无 MQ 实现、无故障注入脚本）。

---

### AI-RULE-TEST-006（MUST / BLOCKER）— Tool UNKNOWN 必须执行中断和恢复测试

**设计依据**：`ADR-208` §5.4；`docs/05-Python-AI架构/Agent工具与记忆设计.md` §4；`ARCH-008`；`测试验收矩阵.md`。

**检查方法**：故障注入（UNKNOWN 中断 + 恢复 + 不重放已成功副作用）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-TEST-007（MUST / ERROR）— RAG 必须使用固定正向和负向评测集

**设计依据**：`docs/10-测试与验收/评估与治理设计.md`；`docs/05-Python-AI架构/RAG与文档处理设计.md` §6「质量与验收」；`DEC-RAG-001`。

**检查方法**：Evaluation（固定评测集正/负向）。

**当前检查状态**：`MANUAL`（无固定评测集）。

---

### AI-RULE-TEST-008（MUST / ERROR）— Mock 测试不得替代真实 Provider 兼容性验收

**设计依据**：`测试验收矩阵.md`；根 `AGENTS.md` §5「Provider Mock 与实际连接测试分开」；`docs/12-AI-Agent开发规范/AI-Agent开发规范.md` §6「Mock/内存正例不等于模型兼容」。

**检查方法**：集成测试（真实 Provider 兼容性验收）。

**当前检查状态**：`MANUAL`（无真实 Provider 连接测试）。

---

### AI-RULE-TEST-009（MUST / BLOCKER）— Mock ACL 测试不得替代 ANN 前权限过滤验收

**设计依据**：根 `AGENTS.md` §5「RAG/Agent 建固定质量集」；`RAG与文档处理设计.md` §4；`测试验收矩阵.md` §3；`docs/12-AI-Agent开发规范/AI-Agent开发规范.md` §6。

**检查方法**：检索集成测试（真实 pgvector + ACL 前置验证）。

**当前检查状态**：`MANUAL`（无 pgvector 真实查询）。

---

### AI-RULE-TEST-010（MUST / ERROR）— 关键功能必须具备端到端测试

**设计依据**：`测试验收矩阵.md`；`README.md`「完成标准：真实页面→Java 管理与授权→Python 执行→事件/账本/结果→故障恢复证据」。

**检查方法**：Playwright / API E2E。

**当前检查状态**：`MANUAL`（Playwright 脚本存在但本轮未跑；双后端 E2E 不可能，Java 工程不存在）。

---

### AI-RULE-TEST-011（MUST / BLOCKER）— 测试报告必须保留执行命令和退出码

**设计依据**：`GOV-DOC-STATUS-001` §9.5「验证报告格式」；根 `AGENTS.md` §5；`docs/12-AI-Agent开发规范/AI-Agent开发规范.md` §6「完成报告：文件/实现范围、环境/commit/命令/退出码」。

**检查方法**：报告检查（命令 + 退出码 + 环境/commit）。

**当前检查状态**：`MANUAL`（`.ai/reports/` 未建；提交信息中的验证段落是当前事实上的记录形式）。

---

### AI-RULE-TEST-012（MUST NOT / BLOCKER）— 不得以历史原型测试数量证明新架构验收完成

**设计依据**：根 `AGENTS.md` §5；`README.md`「历史 73 项 Python / 16 项前端测试只证明原型部分行为」；`版本基线.md` §2「历史日志与现在不能宣称的结论」。

**检查方法**：报告审查（不得引用历史数字作为新架构验收结论）。

**当前检查状态**：`MANUAL`。

---

## 测试覆盖要求（`AI-GOV-001` §13.1，每个核心业务能力至少考虑 12 类）

正常流程 / 参数异常 / 权限拒绝 / 跨租户访问 / 重复请求 / 并发请求 / 超时 / 依赖服务不可用 / 进程重启 / 数据恢复 / 资源删除 / 状态不一致。

> 具体数量与通过阈值由对应测试用例及验收基线确定；**不允许通过随意设置测试数量代替覆盖质量**。

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| TEST-001 | `PARTIAL`（`validate_testcases.py` 结构校验 + 2 集 48 条；覆盖率未统计） |
| TEST-004 | `PARTIAL`（2026-12-15 实机验证记录存在；`DEC-DB-006` 之后未重跑） |
| TEST-002、TEST-003、TEST-005 ~ TEST-012 | `MANUAL` |

**可复跑命令**：
- `python scripts/testcases/validate_testcases.py`
- `python scripts/contracts/validate_contracts.py`
- `python database/scripts/check_ddl.py`
- `python scripts/verify_docs.py`