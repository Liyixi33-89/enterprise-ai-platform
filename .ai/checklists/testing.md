# 检查清单：测试（Testing）

| 属性 | 内容 |
|---|---|
| 用途 | 测试执行与结果记录自检 |
| 关联规则 | `AI-RULE-TEST-001~012`、`AI-RULE-CORE-007/008/009` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

---

## A. 执行前

- [ ] 本次变更对应的测试用例已存在 / 已补（`AI-RULE-TEST-001`）
- [ ] 架构规则改动已配正例 + 违规反例（`AI-RULE-TEST-002`）
- [ ] 安全相关改动已配拒绝访问的负向测试（`AI-RULE-TEST-003`）

## B. 必须执行的验证命令（真实执行，记录退出码）

```bash
python scripts/verify_docs.py
python scripts/contracts/validate_contracts.py
python database/scripts/check_ddl.py
python scripts/testcases/validate_testcases.py
python .ai/scripts/verify_all.py
```

| 规则 | 是否必须 |
|---|---|
| 数据库变更 → 真实 Migration 测试（`AI-RULE-TEST-004`） | 若触及 DB |
| Outbox/Inbox 故障恢复（`AI-RULE-TEST-005`） | 若触及 MQ |
| Tool UNKNOWN 中断/恢复（`AI-RULE-TEST-006`） | 若触及副作用 |
| RAG 固定正负评测集（`AI-RULE-TEST-007`） | 若触及 RAG |
| 真实 Provider 兼容性（`AI-RULE-TEST-008`） | 不得用 Mock 替代 |
| ANN 前 ACL 验收（`AI-RULE-TEST-009`） | 不得用 Mock 替代 |
| 端到端测试（`AI-RULE-TEST-010`） | 关键功能 |

## C. 状态标注（严禁混用）

| 状态 | 含义 |
|---|---|
| `PASS` | **真实执行**并通过（必须带命令 + 退出码/证据） |
| `FAIL` | 执行失败 |
| `BLOCKED` | 环境缺失导致无法执行 |
| `NOT_RUN` | 未执行 |
| `SKIP` | 跳过（不得换算为 `PASS`） |

- [ ] 无「`NOT_RUN` / `BLOCKED` / `SKIP` → `PASS`」的转换（`AI-RULE-CORE-008`）
- [ ] 无删除测试 / 降低断言 / 忽略失败（`AI-RULE-CORE-009`）
- [ ] 未用历史原型测试数量证明新架构验收（`AI-RULE-TEST-012`）
- [ ] 报告保留执行命令与退出码（`AI-RULE-TEST-011`）

## D. 覆盖维度（`AI-GOV-001` §13.1，每个核心能力至少考虑 12 类）

正常流程 / 参数异常 / 权限拒绝 / 跨租户访问 / 重复请求 / 并发请求 /
超时 / 依赖服务不可用 / 进程重启 / 数据恢复 / 资源删除 / 状态不一致。

> 不允许通过随意设置测试数量代替覆盖质量。