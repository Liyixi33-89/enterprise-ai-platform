# OpenAPI 契约索引

> **机器可读真源在仓库根目录**：`contracts/openapi/`
> 本目录只放**说明与索引**，不复制 YAML（避免双真源，见 `API-000` §2 B2）。

## 三份主契约

| 文件 | 范围 | 权威维护方 | 状态 |
|---|---|---|---|
| `contracts/openapi/java-platform/public-v1.yaml` | React → Java 公网 | Java Platform | ⏳ 待建 |
| `contracts/openapi/java-platform/internal-v1.yaml` | Python → Java 内部 | Java Platform | ⏳ 待建 |
| `contracts/openapi/python-ai-engine/internal-v1.yaml` | Java → Python 内部 | Python AI Engine | ⏳ 待建 |

## 为什么只有三份，不是十五份

`ARCH-011` §18.1 要求**先建立服务边界，再按模块拆分**。三个服务边界对应三份契约：

- 公网只有 Java 一个入口 → 一份 `public-v1.yaml`
- 内部两个方向 → 各一份 `internal-v1.yaml`

模块拆分通过 OpenAPI `$ref` 实现，**不产生第二套版本边界**。

## 公共 Schema

`contracts/openapi/common/`

| 文件 | 内容 |
|---|---|
| `schemas/common-response.schema.json` | `{data, traceId}` / `{data:{items,total,page,size},traceId}` |
| `schemas/common-error.schema.json` | 错误响应（与 `contracts/errors/error-response.schema.json` 对齐） |
| `schemas/pagination.schema.json` | 分页结构（page≥1、size≤100） |
| `schemas/trace-context.schema.json` | Trace 传播字段 |
| `parameters/id.yaml` | ID 参数（十进制字符串） |
| `parameters/idempotency-key.yaml` | `Idempotency-Key` 头 |

## SSE 不在 OpenAPI 中完整表达

OpenAPI 只能描述**订阅入口**（`GET /api/v1/ai/runs/{runId}/events`）。
事件顺序、游标续传、重放规则由 `contracts/events/sse/` 表达，见 `API-008`。

## 验证

```bash
python scripts/contracts/validate_contracts.py
```

校验 L2（语法）+ L3（语义与引用）。L4 兼容性校验未实现。

> ⚠️ **OpenAPI 通过校验 ≠ 接口已实现**（`API-000` §12.1）。