# 工作流：契约变更（Contract Change）

| 属性 | 内容 |
|---|---|
| 适用场景 | 修改 `contracts/`（OpenAPI / JSON Schema / 错误码 / 安全结构 / 事件 / 兼容性政策）或 `docs/07-接口与事件契约/` 契约文档 |
| 关联规则 | `AI-RULE-API-001~012`、`AI-RULE-GOV-002/003`、`AI-RULE-CORE-006` |
| 真源 | `contracts/`（机器契约）+ `docs/07-接口与事件契约/CONTRACT-001~015`（说明与映射） |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

> ⚠️ 双真源禁令：`docs/07` 的子目录只放索引，**不得复制** YAML/JSON（`CONTRACT-001` §1.1）。

---

## 0. 变更前判定（决定是否走 ADR）

| 变更类型 | 是否需 ADR/DEC | 说明 |
|---|---|---|
| 新增**兼容**字段/可选值/新码（带模块前缀） | 可走 DEC（记录裁定） | 见 `DEC-API-005`~`008` 先例 |
| 破坏性变更（改字段语义、删除码、改枚举含义） | **必须** ADR + 版本与迁移方案 | `AI-RULE-API-004/005` |
| 修改已冻结存量码（`DEC-API-001` 冻结 22 码） | **不允许**；只能新增 | `AI-RULE-CORE-006` |

---

## 1. 契约变更必须完成的 6 步（`AI-GOV-001` §9）

| # | 步骤 | 现状（自动/人工） |
|---|---|---|
| 1 | 修改**唯一事实来源** | `python scripts/contracts/validate_contracts.py`（机器契约） |
| 2 | 检查所有生产者与消费者 | `contracts/compatibility/contract-consumers.yaml`（登记；自动比对**未建**） |
| 3 | 执行 Schema 校验 | `validate_contracts.py`（L2 语法 + L3 语义） |
| 4 | 执行兼容性 Diff | 政策文件已校验；**`contracts/compatibility/baseline/` 未建 → 演进 diff 未启用** |
| 5 | 执行正例与负例测试 | `contracts/compatibility/fixtures/{positive,negative}/cases.yaml`（双向 fixture） |
| 6 | 生成变更报告 | `.ai/reports/` 未建；当前以提交信息 + 验证段落记录 |

---

## 2. 执行顺序

1. 若需 ADR/DEC → 先写裁定（`docs/00-项目治理/DEC-*` 或 `docs/02-系统架构/ADR/`）
2. 改机器契约（`contracts/`）
3. 改说明文档（`docs/07-接口与事件契约/`）
4. 补/改正负 fixture（`contracts/compatibility/fixtures/`）
5. 同步所有消费者文档与引用
6. 跑验证

## 3. 验证命令

```bash
python scripts/contracts/validate_contracts.py
python .ai/scripts/verify_contracts.py
python .ai/scripts/verify_all.py
python scripts/verify_docs.py
```

> 契约一致性门禁（`.ai/scripts/verify_contracts.py`）当前覆盖：
> ① `error-catalog.yaml` ↔ `errors/modules/*.yaml` 双向覆盖；
> ② `auth-reason-codes.yaml` ↔ `authorization-check-response.schema.json` 的 enum 一致；
> ③ `public-v1.yaml` 路径不得含 `/internal/` 且不得与 Python 内部端点的路径重合。

## 4. 禁止

- 直接改已发布接口字段语义而无审批（`AI-RULE-API-004`）
- 在 `docs/` 复制一份 YAML/JSON（双真源）
- 只改文档不改机器契约，或只改机器契约不改文档
- 通过删改 fixture 让校验通过（`AI-RULE-CORE-009`）

## 5. 交付

按 `.ai/checklists/delivery.md` 输出；契约变更必须附：
变更前后差异、受影响消费者、正负 fixture 结果、命令 + 退出码。