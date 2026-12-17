# Errors 契约索引

> **机器可读真源在** `contracts/errors/`。本目录只放说明与索引。

## 真源文件

| 文件 | 内容 | 状态 |
|---|---|---|
| `contracts/errors/error-catalog.yaml` | **50 个错误码注册表**（唯一真源） | ✅ 已建 |
| `contracts/errors/error-response.schema.json` | 统一错误响应结构 | ✅ 已建 |
| `contracts/errors/modules/` | 按模块拆分的错误码（14 个模块视图） | ✅ 已建 |

## 错误码模块前缀（`API-015` 定义）

| 模块 | 前缀 | 现有数量 |
|---|---|---|
| 公共基础 | `COMMON_` | 11 |
| 身份授权 | `AUTH_` | 8（1 个 `AUTH_` 前缀 + 7 个存量无前缀，见 §未决） |
| 模型配置 | `MODEL_` | 0 |
| 知识库 | `KB_` | 0 |
| Agent | `AGENT_` | 1 |
| 执行 | `RUN_` | 3 |
| 审批 | `APPROVAL_` | 8 |
| 文件 | `FILE_` | 0 |
| 配置校验 | `CONFIG_` | 2 |
| 评估 | `EVAL_` | 0 |
| 租户与组织 | `TENANT_` | 4（`DEC-API-005`） |
| 安全与授权上下文 | `SEC_` | 8（`DEC-API-006`） |
| 成员与邀请 | `MEMBER_` | 4（`DEC-DB-006`） |
| 内部服务通信 | `INTERNAL_` | 1（`DEC-API-009`） |

## 每个错误码的定义字段

```yaml
code: CONFIG_VALIDATION_INDETERMINATE
module: CONFIG
httpStatus: 503
retryable: true
message: "Configuration validation indeterminate."
description: "校验无法判定（引擎异常/超时）。"
owner: API-007
```

### `retryable` 不可由 `httpStatus` 推导

这是最容易写错的规则：

| 场景 | HTTP | `retryable` | 原因 |
|---|---|---|---|
| 服务不可用 | 503 | ✅ true | 通常是瞬时故障 |
| 外部写操作结果未知 | 503/202 | ❌ **false** | 重试可能造成重复副作用，须先核验 |
| 校验无法判定 | 503 | ✅ true | 非配置问题，可重试 |

校验脚本会对「同一 `httpStatus` 同时存在 `retryable=true/false`」发出提示，要求逐个人工确认。

## 三条硬规则

1. **错误码不得分散定义**在各 API 文档里。所有码必须在 `error-catalog.yaml` 注册。
2. **描述不得为空** —— 空描述意味着没人知道何时触发。
3. **不得返回敏感信息** —— 错误 `message` 脱敏，不含 SQL、Key、原始 Provider body。

## ⚠️ 未决：错误码前缀迁移（`OPEN-001`）

现有 22 个错误码中 **15 个无模块前缀**：

| 当前码 | 建议目标 |
|---|---|
| `UNAUTHORIZED` | `AUTH_UNAUTHORIZED` |
| `ACCESS_DENIED` | `AUTH_ACCESS_DENIED` |
| `DELEGATION_EXPIRED` | `AUTH_DELEGATION_EXPIRED` |
| `TOOL_RESULT_UNKNOWN` | `RUN_TOOL_RESULT_UNKNOWN` |
| `UPSTREAM_TIMEOUT` | `COMMON_UPSTREAM_TIMEOUT` |
| ...共 15 个 | |

**这是破坏性变更** —— 客户端若做字符串精确匹配会失效。

当前处理：`error-catalog.yaml` 保留原码作为 `code`，用 `legacyCode` 标注建议目标，**待裁定后一次性迁移**。

## 验证

```bash
python scripts/contracts/validate_contracts.py
```

校验项：码格式、module 已注册、`retryable` 为布尔、必填字段完整、描述非空、`httpStatus` 合理性。