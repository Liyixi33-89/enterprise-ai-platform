# 工作流：缺陷修复（Bug Fix）

| 属性 | 内容 |
|---|---|
| 适用场景 | 缺陷 / 回归修复（不改变已冻结设计） |
| 关联规则 | `AI-RULE-CORE-001~010`、`AI-RULE-GOV-001~008`、`AI-RULE-TEST-*` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

---

## 0. 判型（先回答三个问题）

1. 这是**实现偏离设计**，还是**设计要求本身有缺陷**？
   - 实现偏离 → 本工作流（按设计改代码/文档）。
   - 设计要求有缺陷 → 走 `.ai/workflows/contract-change.md`（或先提 ADR/DEC，`AI-RULE-CORE-006`），**不得**在修复中顺手改设计。
2. 缺陷是否触及**安全边界**（授权、审批、密钥、租户隔离、ACL）？
   - 否 → 正常修复。
   - 是 → 必须先做安全影响分析（`AI-RULE-GOV-004`）+ 负向测试（`AI-RULE-TEST-003`）。
3. 缺陷是否已登记在**阻塞项/追踪矩阵**（`GOV-DOC-STATUS-001` §7）？

## 1. 执行前

- [ ] 读取 `AGENTS.md` + 对应领域规则（`AI-RULE-CORE-001`）
- [ ] 定位唯一权威真源与受影响消费者（`AI-RULE-CORE-002`）
- [ ] 明确：目标 / 修改范围 / 验收条件（`AI-RULE-CORE-003`）
- [ ] 复现缺陷（最小复现 + 证据）

## 2. 修复

1. **先补失败测试**（能证明缺陷存在的用例）——再改实现。
2. 只改范围内文件；不顺手重构、不删既有功能（`AI-RULE-CORE-005`）。
3. 若修复涉及接口/表结构/契约 → 改走对应工作流（`contract-change.md` / `database-migration.md`）。
4. 更新相关文档（若文档描述同步变更）。

## 3. 验证

| 层 | 命令 |
|---|---|
| 文档 | `python scripts/verify_docs.py` |
| 契约 | `python scripts/contracts/validate_contracts.py` |
| DDL | `python database/scripts/check_ddl.py` |
| 测试用例 | `python scripts/testcases/validate_testcases.py` |
| AI 治理门禁 | `python .ai/scripts/verify_all.py` |
| 业务测试 | 任务卡指定命令（缺环境 `BLOCKED`） |

**注意**：修复后必须确认「缺陷用例由 FAIL 变 PASS」，并保留命令与退出码（`AI-RULE-CORE-007`）。

## 4. 禁止

- 通过删除失败测试 / 降低断言 / 加 `skip` 让检查通过（`AI-RULE-CORE-009`）
- 将历史测试数字当成修复验证（`AI-RULE-TEST-012`）
- 在缺陷修复中顺带修改已冻结契约或数据归属

## 5. 交付

按 `.ai/checklists/delivery.md` 输出报告：修改文件 + 复现/修复证据 + 命令/退出码 + 未解决项。