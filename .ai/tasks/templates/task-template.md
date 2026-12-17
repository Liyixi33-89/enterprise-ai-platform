# 任务卡模板（Task Template）

> 用法：复制本文件到 `.ai/tasks/<task-id>.md` 填写；**不要**改写模板本身。

| 字段 | 内容 |
|---|---|
| Task ID | `TASK-____` |
| 标题 | |
| 关联规则 | `AI-RULE-____`（见 `.ai/governance/AI-GOV-001-开发约束规则清单.md`） |
| 关联需求 | `PRD-__` §__（或 `需求追踪矩阵` TR-___） |
| 前置 | 依赖已满足？阻塞项：`BLOCK-___` / 无 |
| 创建日期 | 2026-__-__ |
| 状态 | `PROPOSED` / `ACTIVE` / `BLOCKED` / `DONE` |

---

## 1. 目标（Goal）

一句话说明这次要达成什么（可验证）。

## 2. 修改范围（Scope）

| 允许修改 | 明确不做 |
|---|---|
| | |

**规则**：范围外的文件不得改动（`AI-RULE-CORE-004/005`）。

## 3. 权威依据（Authority）

| 文档 | 章节 | 用途 |
|---|---|---|
| `docs/…` | §__ | |

> 若依据缺失或冲突 → 暂停并走 `AI-GOV-001` §16 冲突处理，不得自行补全设计。

## 4. 验收条件（Acceptance）

- [ ] 条件 1
- [ ] 条件 2

## 5. 验证计划（Verification）

```bash
python scripts/verify_docs.py
python scripts/contracts/validate_contracts.py
python database/scripts/check_ddl.py
python scripts/testcases/validate_testcases.py
python .ai/scripts/verify_all.py
# 业务测试（任务卡指定）
```

- 缺环境 → `BLOCKED`；未执行 → `NOT_RUN`；失败 → `FAIL`；**禁止** SKIP 后整体 `PASS`（`AI-RULE-CORE-007/008`）。

## 6. 风险与待人工确认

| 项 | 说明 | 是否阻断 |
|---|---|---|
| | | |

## 7. 交付记录（完成后填写）

| 项 | 内容 |
|---|---|
| 修改文件 | |
| 验证结果（命令 + 退出码） | |
| 未解决 / 阻塞 | |