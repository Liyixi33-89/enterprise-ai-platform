# 检查清单：交付（Delivery）

| 属性 | 内容 |
|---|---|
| 用途 | 任务完成时的交付报告自检 |
| 关联规则 | `AI-RULE-CORE-010`、`GOV-DOC-STATUS-001` §9.5 |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

---

## A. 必交内容（缺一不可）

| 项 | 要求 | 已填 |
|---|---|---|
| 修改文件 | 路径 + Document ID（如有） | [ ] |
| 权威真源 | 本次变更的事实来源（文档编号 + 章节） | [ ] |
| 实现范围 | 做了什么 / 明确没做什么 | [ ] |
| 验证结果 | 命令 + 退出码 + 状态（`PASS` / `FAIL` / `BLOCKED` / `NOT_RUN`） | [ ] |
| 未解决 / 阻塞 | BLOCK 编号 / 风险 / 待人工确认项 | [ ] |

## B. 状态诚实性

- [ ] 未将未运行/跳过/阻塞的检查写成 `PASS`（`AI-RULE-CORE-008`）
- [ ] 未使用历史原型测试数字作为本次验收依据（`AI-RULE-TEST-012`）
- [ ] `PASS` 项均有真实执行证据（命令 + 退出码）
- [ ] 未编造 Owner、审批人、Commit、PR、测试报告、环境或运行结果

## C. 变更完整性

- [ ] 若改冻结设计 → 已有 ADR / DEC 记录（`AI-RULE-GOV-001`）
- [ ] 若改契约 → 已同步机器契约 + 文档 + fixture（`AI-RULE-GOV-003`）
- [ ] 若改 DB → 已同步 ddl / migrations / rollback / 文档（`AI-RULE-GOV-002`）
- [ ] 若改规则 → 已更新 `AI-GOV-001` 注册表（`AI-RULE-GOV-005`）
- [ ] 例外项已记录责任人 / 理由 / 范围 / 到期条件（`AI-RULE-GOV-007`）；非 Agent 自批（`AI-RULE-GOV-008`）

## D. 交付模板（可直接复制）

| 项 | 内容 |
|---|---|
| Change / 提交 | `<commit>` |
| 修改文件 | `<路径>` |
| 权威真源 | `<文档> §<章节>` |
| 验证结果 | `verify_docs.py PASS (exit 0)`；`validate_contracts.py PASS (exit 0)`；… |
| 未解决 / 阻塞 | `<BLOCK-xxx / 无>` |