# 工作流：重构（Refactoring）

| 属性 | 内容 |
|---|---|
| 适用场景 | 不改变外部行为与契约的内部结构调整（目录、分层、命名、依赖清理） |
| 关联规则 | `AI-RULE-CORE-004/005/006`、`AI-RULE-ARCH-*`、`AI-RULE-GOV-*` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

---

## 0. 硬前提：重构不得改变行为与契约

| 允许 | 不允许 |
|---|---|
| 内部模块/包结构调整（保持公开接口） | 修改已冻结的 API / 事件 / DB 契约 |
| 消除重复、整理依赖方向 | 改变 Java/Python/React 职责边界（`AI-RULE-ARCH-001/002`） |
| 删除死代码（需有依据） | 删除既有功能 / 改业务语义 |
| 拆分过大的文件 | 一次性重构多个未授权模块（`AI-RULE-CORE-004`） |

**若重构涉及职责边界或契约** → 先走 `contract-change.md` + `AI-RULE-CORE-006`（变更建议 + 批准）。

## 1. 执行前

- [ ] 记录重构前的可执行基线（现有测试命令 + 退出码）
- [ ] 列出拟移动/改名的文件清单与影响面
- [ ] 确认目标目录符合 `docs/02-系统架构/模块划分.md` §1、§3

## 2. 执行

1. 小步提交，每步后跑一次验证；
2. 不改无关文件（`AI-RULE-CORE-005`）；
3. 跨模块引用只经公开接口（`AI-RULE-ARCH-012`）；
4. 保持 `domain` 不依赖框架/基础设施（`AI-RULE-ARCH-011`）。

## 3. 验证

| 层 | 命令 |
|---|---|
| 文档 | `python scripts/verify_docs.py` |
| 契约 | `python scripts/contracts/validate_contracts.py` |
| DDL | `python database/scripts/check_ddl.py` |
| 测试用例 | `python scripts/testcases/validate_testcases.py` |
| AI 治理门禁 | `python .ai/scripts/verify_all.py` |
| 行为等价 | 重构前后同一套测试均 PASS（命令 + 退出码） |

## 4. 交付

- 修改文件清单（移动/改名需单独列出）
- 重构前后验证结果对比
- 未解决项