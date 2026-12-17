# 工作流：功能开发（Feature Development）

| 属性 | 内容 |
|---|---|
| 适用场景 | 新功能 / 新模块 / 新接口的实现 |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 关联规则 | `AI-RULE-CORE-001~010`、`AI-RULE-ARCH-*`、`AI-RULE-GOV-*` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

> 本工作流是**执行流程索引**，规则本身不在此重复——引用 `AI-GOV-001` 与 `.ai/rules/`。

---

## 0. 前提（开工前必须满足）

1. 目标模块的**设计依赖已就绪**：PRD 条目、ARCH/ADR、DB、CONTRACT 均已存在（`AI-RULE-CORE-002`）。
2. 任务卡已存在且前置满足（`AI-RULE-CORE-003`）；不允许「一次性实现多个模块」（`AI-RULE-CORE-004`）。
3. 已读取 `AGENTS.md` 与对应领域规则（`AI-RULE-CORE-001`）。

**若设计未定或存在冲突**：不得自行补全设计——先走 §18 的冲突处理（`AI-GOV-001` §16）。

## 0.1 当前实施状态声明（如实）

- Java 工程**尚不存在**；`python-ai/`、`frontend/` 仍是原型。
- 「正式开发」须按 `docs/00-项目治理/PLAN-001` 的**第九阶段**进入；本工作流可先用于文档/契约类任务，或按任务卡授权的原型改造。
- 自动化门禁尚不完整：`.ai/scripts/` 当前仅覆盖架构边界 / 双库隔离 / 契约一致性三项（见 `.ai/scripts/verify_all.py`）。

---

## 1. 执行前计划（必须输出，`GOV-DOC-STATUS-001` §9.2）

- 用户目标与理解
- 本次变更范围 / 明确不做
- 权威真源判定及依据（文档编号 + 章节）
- 拟修改文件清单
- 影响域矩阵（谁消费）
- 需要新建/更新的 ADR、DEC、Change ID
- 风险、未决问题与需人工确认的决策点
- 验证命令 / 测试计划

## 2. 执行顺序（`GOV-DOC-STATUS-001` §9.3）

1. 建立或更新 Change Record
2. 修改**唯一权威真源**（先改源，不改副本）
3. 更新消费者文档与交叉引用
4. 更新 DB/API/Event Schema、DDL、Migration、Fixtures（如涉及）
5. 更新测试用例与验收矩阵（如涉及）
6. 更新部署 / 监控 / Runbook（如涉及）
7. 更新术语表、文档索引、追踪矩阵、变更历史
8. 运行可执行的检查与测试
9. 汇总未解决 BLOCK 与风险

## 3. 验证（必须实际执行并记录命令 + 退出码）

| 层级 | 命令 |
|---|---|
| 文档 | `python scripts/verify_docs.py` |
| 契约 | `python scripts/contracts/validate_contracts.py` |
| DDL | `python database/scripts/check_ddl.py` |
| 测试用例 | `python scripts/testcases/validate_testcases.py` |
| AI 工程治理门禁 | `python .ai/scripts/verify_all.py` |
| 业务单测/集成 | 见任务卡（缺环境标 `BLOCKED`） |

> 缺环境标 `BLOCKED`，未运行标 `NOT_RUN`，失败标 `FAIL`；**禁止跳过之后整体 PASS**（`AI-RULE-CORE-007/008`）。

## 4. 完成报告（`GOV-DOC-STATUS-001` §9.5）

| 项 | 内容 |
|---|---|
| 修改文件 | 路径 + Document ID |
| 权威真源 | 本次变更的事实来源 |
| 实现范围 | 做了什么 / 明确没做什么 |
| 验证结果 | 命令 + 退出码 + 结果（`PASS`/`FAIL`/`BLOCKED`/`NOT_RUN`） |
| 未解决 / 阻塞 | BLOCK 编号、风险、待人工确认项 |

## 5. 检查清单

- [ ] `.ai/checklists/development.md` 全部勾选
- [ ] `.ai/checklists/testing.md` 全部勾选（含命令与退出码）
- [ ] `.ai/checklists/delivery.md` 全部勾选

## 6. 禁止（`GOV-DOC-STATUS-001` §9.4）

- 自行确认/关闭 ADR/Decision/BLOCK/需求
- 声称执行了未实际运行的命令或测试
- 通过删除测试、降低断言、忽略失败让检查通过（`AI-RULE-CORE-009`）
- 擅自改变 Java/Python/React 职责边界或数据权威归属