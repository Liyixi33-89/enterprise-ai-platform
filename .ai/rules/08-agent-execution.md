# 08-agent-execution —— Agent、Tool 与 AI 执行规则（AI）

| 属性 | 内容 |
|---|---|
| 规则域 | `AI`（Agent、Tool 与 AI 执行） |
| 规则数量 | **14 条**（`AI-RULE-AI-001` ~ `AI-RULE-AI-014`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |
| 执行中心 | Python AI Engine（`ARCH-003`） |

> ⚠️ **当前事实**：`python-ai/` 仍是手写 Agent 循环（未接 LangGraph 图）、无持久 Worker、无真实 Checkpoint（`README.md`「当前真实状态」）。
> 全部 AI 规则为 `MANUAL`（无故障注入、无恢复测试）。

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| Agent / Tool / Workflow 安全执行 | `docs/02-系统架构/ARCH-008-Agent-Tool与Workflow安全执行架构.md`（§4.1 执行前置条件 12 项、§4.2 执行流程、§4.3 决策边界、§4.4 Agent 循环控制 8 项预算、§4.5 不可信输入边界、§4.6 Agent 输出安全、§5.1 Tool Registry、§5.2 版本不可变、§5.3 发布流程、§5.4 Tool Binding、§6.1 Tool Dispatcher 流水线 14 步、§6.2 参数安全 9 项、§6.3 输出安全 8 项、§6.4 风险分级） |
| Python 执行架构 | `docs/05-Python-AI架构/ARCH-003-Python-AI-Engine详细架构.md` §5 Execution Runtime、§10 Agent Runtime、§11 Tool/MCP Runtime、§12 Workflow Runtime |
| Agent 工具与记忆 | `docs/05-Python-AI架构/Agent工具与记忆设计.md`（§2 LangGraph 执行图、§3 工具输入与副作用、§4 预算/恢复/取消） |
| Workflow 与异步任务 | `docs/05-Python-AI架构/Workflow与异步任务设计.md`（§2 节点与状态、§4 租约与调度、§5 恢复/重跑/审批） |
| Manifest 与配置冻结 | `ADR-205`（独立记录未建档；语义以 `Java-Python职责边界.md` §3.1 / `ARCH-013` 为准）；`CONTRACT-004` |
| 审批 | `ADR-207`；`CONTRACT-010` |
| 状态机 | `docs/00-项目治理/SPEC-STATE-001-统一状态机与终态命名规范.md` |

---

### AI-RULE-AI-001（MUST / BLOCKER）— Agent 执行必须绑定不可变 Manifest

**设计依据**：`ADR-205`；`ARCH-013`；根 `AGENTS.md` §3「Prompt/Agent/Tool/Workflow/模型策略发布版本由 Java 冻结，执行保存不可变 manifest 与 hash」；`ARCH-003` §5。

**检查方法**：集成测试（执行必须带 manifestId/manifestHash；无 Manifest 不得执行）。

**当前检查状态**：`MANUAL`（Python 原型无 Manifest 执行链；`contracts/security/manifest.schema.json` 已建）。

---

### AI-RULE-AI-002（MUST / BLOCKER）— 每次执行必须验证 Manifest Hash

**设计依据**：`ADR-205`；`ARCH-013`（双 Hash 双层结构）；`CONTRACT-004`（Manifest 与执行配置快照契约）。

**检查方法**：正负例测试（Hash 不一致必须拒绝执行）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-003（MUST / BLOCKER）— Tool 执行必须先验证权限和资源范围

**设计依据**：`ARCH-008` §6.1「Tool Dispatcher 流水线（14 步）」；`AUTH-SPEC-001` §9.3；根 `AGENTS.md` §3。

**检查方法**：安全测试（无权限/超范围必须拒绝）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-004（MUST / ERROR）— Tool 输入必须执行 Schema 校验

**设计依据**：`ARCH-008` §6.2「参数安全（9 项）」；`ARCH-008` §4.5「不可信输入边界」；`ARCH-003` §11。

**检查方法**：单元测试（非法输入必须被拒；含注入载荷）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-005（MUST / ERROR）— Tool 输出必须执行 Schema 校验和安全处理

**设计依据**：`ARCH-008` §6.3「输出安全（8 项）」；`ARCH-008` §4.6「Agent 输出安全」；`ARCH-003` §11。

**检查方法**：单元测试（非法/恶意输出必须被处理）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-006（MUST NOT / BLOCKER）— 不得根据模型输出动态注册新 Tool 或扩大权限

**设计依据**：`ARCH-008` §5.1「Tool Registry」（注册由 Java 管理）、§5.2「Tool 版本不可变」；`Java-Python职责边界.md` §1「Tool/MCP：Python …不自注册扩大权限」。

**检查方法**：反例测试（模型输出声明新 Tool / 扩大 scope 必须无效）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-007（MUST / BLOCKER）— 外部副作用执行前必须持久化 Intent/LogicalCallId

**设计依据**：`ARCH-008` §6.1；`docs/05-Python-AI架构/Agent工具与记忆设计.md` §3「工具输入与副作用」；`ARCH-003` §5；根 `AGENTS.md` §3「外部副作用 UNKNOWN 先核验，不盲重试」。

**检查方法**：数据库集成测试（副作用执行前必须有 Intent 记录）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-008（MUST / BLOCKER）— 外部副作用超时且结果不确定时必须进入 UNKNOWN

**设计依据**：`ARCH-008`；`docs/05-Python-AI架构/Agent工具与记忆设计.md` §3、§4；`ADR-208` §5.4「UNKNOWN 的语义」；`SPEC-STATE-001`。

**检查方法**：故障注入（超时未确认 → 必须 UNKNOWN，不得标 FAILED/SUCCEEDED）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-009（MUST NOT / BLOCKER）— UNKNOWN 不得直接盲目重试

**设计依据**：`ADR-208` §5.4；`Java-Python职责边界.md` §4「UNKNOWN 请求外部结果查询或经 Java 核验审批，不能从头重跑 Agent/Workflow」；根 `AGENTS.md` §3。

**检查方法**：故障注入（UNKNOWN 后必须先核验外部结果）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-010（MUST / ERROR）— Checkpoint 必须保留原始版本和 Attempt 历史

**设计依据**：`ARCH-003` §5；`docs/05-Python-AI架构/Workflow与异步任务设计.md` §5「恢复、重跑、审批」；`ARCH-008`。

**检查方法**：恢复测试（恢复后保留原版本与 attempt 记录）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-011（MUST NOT / BLOCKER）— Checkpoint 不得保存长期 Key 或长期授权 Token

**设计依据**：根 `AGENTS.md` §3「checkpoint 不含 Key/长期权限 token」；`安全设计.md` §2；`ARCH-008`。

**检查方法**：敏感信息扫描（Checkpoint 快照不得含 Key/Token）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-012（MUST / BLOCKER）— 恢复执行必须重新验证当前权限

**设计依据**：`ARCH-008` §4.2；`ADR-206`（授权复查）；`Java-Python职责边界.md` §4。

**检查方法**：恢复安全测试（恢复时权限已撤销 → 必须拒绝）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-013（MUST / ERROR）— Deadline、Token Budget、Tool 次数限制必须跨 Attempt 共享

**设计依据**：`ARCH-008` §4.4「Agent 循环控制（8 项预算）」；`docs/05-Python-AI架构/Agent工具与记忆设计.md` §4「预算、恢复与取消」；根 `AGENTS.md` §3「deadline/预算跨重试共享」。

**检查方法**：状态测试（重试/恢复后预算不重置）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-AI-014（MUST NOT / BLOCKER）— 恢复执行不得重复执行已经成功的外部副作用

**设计依据**：根 `AGENTS.md` §3；`Java-Python职责边界.md` §4「复用已 SUCCESS 工具结果」；`docs/05-Python-AI架构/Workflow与异步任务设计.md` §5。

**检查方法**：故障恢复测试（已成功副作用不得重放）。

**当前检查状态**：`MANUAL`。

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| AI-001 ~ AI-014（全部 14 条） | `MANUAL`（无故障注入、无持久化恢复测试、无真实 LangGraph 图） |

**现有契约层可复用的验证**：`scripts/contracts/validate_contracts.py`（Manifest / ValidationReceipt / ApprovalTicket / Delegation 等 `contracts/security/*.schema.json` 已纳入校验；属**契约结构层**，不替代运行期执行测试）。