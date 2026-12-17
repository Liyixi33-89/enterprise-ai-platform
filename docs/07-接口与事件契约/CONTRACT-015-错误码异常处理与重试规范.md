# CONTRACT-015《错误码、异常处理与重试规范》

**文档编号**：CONTRACT-015  
**文档名称**：错误码、异常处理与重试规范  
**版本**：V1.0-DRAFT  
**所属阶段**：07-接口与事件契约  
**适用系统**：Enterprise AI Agent / RAG Platform  
**适用服务**：React、Java Platform、Python AI Engine

**关联文档：**

- CONTRACT-001《契约产物清单与目录映射》
- CONTRACT-002《公共基础 Schema 与统一响应契约》
- CONTRACT-003《Delegation 与授权上下文安全契约》
- CONTRACT-004《Manifest 与执行配置快照契约》
- CONTRACT-006《Tool Adapter、MCP 与外部系统连接器契约》
- CONTRACT-008《Run、Task、Execution 与状态投影契约》
- CONTRACT-009《Usage 计量、Token 消耗与成本归集契约》
- CONTRACT-010《审批、人工介入与高风险操作授权契约》
- CONTRACT-011《文件上传、对象存储与文件访问安全契约》
- CONTRACT-012《RAG 检索、证据引用与上下文安全契约》
- CONTRACT-013《模型调用、Embedding、Rerank 与 Provider 计量契约》
- CONTRACT-014《模型评测、质量评分与评测结果契约》
- DB-011《Outbox、Inbox 与事件持久化数据库设计》

---

## 1. 文档目的

本文统一平台中所有接口、内部服务、模型调用、Tool 执行、异步任务、消息事件和流式响应的错误表达、异常分类、重试规则与故障恢复语义。

重点解决：

1. 全局错误码如何命名和管理。
2. HTTP 状态码与业务错误码如何对应。
3. 参数校验错误如何返回。
4. 身份认证和权限错误如何区分。
5. 业务状态冲突如何表达。
6. Provider 错误如何归一化。
7. 超时后如何判断执行结果。
8. 哪些错误允许自动重试。
9. 如何防止重复执行和重复副作用。
10. MQ 重复投递、乱序和死信如何处理。
11. SSE 流式执行发生异常时如何表达。
12. UNKNOWN 状态如何核对和恢复。
13. 错误日志、Trace 和审计如何关联。

### 1.1 核心原则

| 原则 | 规范 |
|---|---|
| 全局错误码统一 | 所有服务使用统一错误码注册表 |
| HTTP 与业务错误分离 | HTTP 状态表达协议层结果，错误码表达业务原因 |
| 错误结构统一 | Public API、Internal API 使用统一 Envelope |
| 错误信息安全 | 不暴露 SQL、Secret、Provider 原始敏感响应 |
| 重试必须有边界 | 次数、时间、预算和 Deadline 必须受控 |
| 幂等优先 | 有副作用的操作必须先建立幂等约束 |
| 超时不等于失败 | 需要区分明确失败与结果未知 |
| UNKNOWN 独立存在 | 不能把 UNKNOWN 自动转换为 FAILED 或成功 |
| 不盲目重试 | 外部副作用结果未知时先核对 |
| 消息至少一次 | 使用 Outbox、Inbox、幂等和序列保护 |
| 错误可观测 | 所有异常可以通过 Trace 关联 |
| 错误可恢复 | 对可恢复故障提供明确恢复机制 |

### 1.2 非目标

本文不负责：

- 决定所有业务模块的完整业务规则。
- 规定每个 Provider 的所有原始错误码。
- 为所有接口设置统一固定超时时间。
- 要求所有错误都自动重试。
- 承诺跨服务端到端 Exactly-once。
- 将所有系统异常都暴露给终端用户。
- 代替各模块的状态机设计。
- 声明错误码注册表或重试框架已经实现。

---

## 2. 错误处理架构

### 2.1 三层错误体系

平台错误分为三层：

| 层级 | 负责内容 | 示例 |
|---|---|---|
| Transport Error | HTTP、MQ、SSE、网络协议错误 | HTTP 503、连接断开 |
| Application Error | 统一业务错误码和异常分类 | ACCESS_DENIED |
| Execution Outcome | 业务执行最终结果 | FAILED、UNKNOWN、SUCCEEDED |

三层不能混为一谈。

例如：

一次模型调用可能出现：

- HTTP 504：调用方等待超时。
- `MODEL_PROVIDER_TIMEOUT`：模型调用超时。
- `UNKNOWN`：无法确认 Provider 是否已经处理请求或产生费用。

HTTP 504 不能直接推导出业务执行 FAILED。

### 2.2 服务边界

**React**

- 处理 Java Public API 返回的错误。
- 展示安全、可理解的错误消息。
- 根据错误类型决定是否允许用户重新提交。
- 不自行修改业务状态来模拟重试成功。
- 不直接调用 Python 内部接口恢复任务。

**Java Platform**

- 负责 Public API 异常统一转换。
- 负责身份、权限、业务规则和状态冲突错误。
- 负责向 Python 发送内部命令。
- 负责 Outbox / Inbox 错误恢复。
- 负责平台唯一 Usage Ledger 的异常补偿与核对。
- 负责审计和管理端错误投影。

**Python AI Engine**

- 负责 AI 执行异常归一化。
- 负责 Provider 错误适配。
- 负责 Tool Adapter 错误适配。
- 负责 Execution、Attempt、Checkpoint 的异常记录。
- 负责执行级重试策略。
- 负责将运行事实和异常事件上报 Java。

**外部 Provider / Connector**

- 可能返回厂商专有错误码。
- 可能在请求超时后仍然完成处理。
- 可能发生限流、服务不可用或配额耗尽。
- 可能不提供幂等能力或结果查询能力。

Python 必须将外部异常转换为平台标准错误语义，不得将厂商原始异常直接暴露给 React。

### 2.3 错误处理链路

```text
External Provider / Tool
          |
          v
Python Adapter Error Mapping
          |
          v
Python Execution Error Classification
          |
          v
Engine Outbox Event
          |
          v
Java Inbox Deduplication
          |
          v
Java Business Error Projection
          |
          v
Java Public API / SSE
          |
          v
React Error Presentation
```

同步 HTTP 请求可以直接返回错误。

异步任务和消息处理必须通过持久化状态和事件表达最终结果，不能只依赖一次 HTTP 响应。

---

## 3. 全局错误码规范

### 3.1 命名规则

错误码采用：

`{DOMAIN}_{REASON}`

例如：

- `COMMON_INVALID_ARGUMENT`
- `AUTH_TOKEN_EXPIRED`
- `MODEL_PROVIDER_TIMEOUT`
- `RAG_RETRIEVAL_FAILED`
- `TOOL_EXECUTION_UNKNOWN`
- `RUN_STATE_CONFLICT`

规则：

1. 使用大写英文。
2. 单词使用下划线分隔。
3. 领域前缀稳定。
4. 错误码一经发布，不得随意修改语义。
5. 错误码不得包含用户 ID、租户 ID、Run ID 等动态内容。
6. 不得将 HTTP 状态码直接作为错误码。
7. 不得用一个过于宽泛的错误码覆盖不同恢复语义。

### 3.2 错误码领域前缀

建议统一注册以下领域：

| 前缀 | 领域 |
|---|---|
| COMMON | 公共基础与参数 |
| AUTH | 身份认证 |
| SEC | 安全与授权上下文 |
| TENANT | 租户与组织 |
| MEMBER | 成员与邀请 |
| USER | 用户与角色 |
| MODEL | Provider 与 Model |
| PROMPT | Prompt |
| KB | 知识库与文档 |
| RAG | 检索与证据 |
| AGENT | Agent |
| TOOL | Tool 与 Connector |
| WF | Workflow |
| RUN | Run 与 Execution |
| TASK | Task |
| APPROVAL | 审批 |
| USG | Usage 与计量 |
| BILLING | 费用与预算 |
| FILE | 文件与对象存储 |
| EVAL | 模型评测 |
| MSG | MQ、Outbox、Inbox |
| STREAM | SSE 与流式响应 |
| STORAGE | 数据存储 |
| INTERNAL | 内部服务通信 |
| RATE | 限流与配额 |

新增领域必须经过错误码注册流程。

### 3.3 错误码分类

每个错误码必须标记以下属性：

| 属性 | 说明 |
|---|---|
| code | 稳定错误码 |
| domain | 所属领域 |
| httpStatus | 默认 HTTP 状态 |
| category | 错误类别 |
| retryable | 是否允许自动重试 |
| outcome | 对执行结果的影响 |
| userAction | 是否需要用户处理 |
| severity | 严重程度 |
| messageKey | 用户消息映射键 |

`retryable` 不代表客户端可以无条件重复提交。

真正的重试权限还要考虑幂等性、Deadline、预算和副作用状态。

### 3.4 错误码不可复用

已经发布的错误码不能被赋予新的含义。

如果错误原因发生变化：

- 新增错误码。
- 更新注册表。
- 更新 Schema。
- 更新测试用例。
- 更新调用方映射。
- 保留旧错误码的兼容映射策略。

### 3.5 错误码注册表

规范机器文件：

`contracts/errors/error-codes.yaml`

建议字段：

```yaml
schemaVersion: "1.0"

errors:
  - code: COMMON_INVALID_ARGUMENT
    domain: COMMON
    httpStatus: 400
    category: VALIDATION
    retryable: false
    outcome: NOT_EXECUTED
    severity: WARN
    messageKey: error.common.invalid_argument
    description: Request argument is invalid

  - code: MODEL_PROVIDER_TIMEOUT
    domain: MODEL
    httpStatus: 504
    category: DEPENDENCY
    retryable: CONDITIONAL
    outcome: UNKNOWN
    severity: ERROR
    messageKey: error.model.provider_timeout
    description: Provider request exceeded the configured deadline
```

该文件是目标机器可读契约示例，不代表已经在仓库创建。

---

## 4. 统一错误响应结构

### 4.1 标准 Error Envelope

沿用现有 API 契约的结构：

```json
{
  "error": {
    "code": "COMMON_INVALID_ARGUMENT",
    "message": "请求参数不合法",
    "details": {
      "errors": [
        {
          "path": "/name",
          "code": "COMMON_FIELD_REQUIRED",
          "message": "名称不能为空"
        }
      ]
    }
  },
  "traceId": "trace_001"
}
```

字段说明：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| error | object | 是 | 错误对象 |
| error.code | string | 是 | 稳定错误码 |
| error.message | string | 是 | 安全的错误摘要 |
| error.details | object/null | 否 | 结构化错误详情 |
| error.details.errors | array | 否 | 字段级校验错误 |
| traceId | string | 是 | 链路追踪 ID |

### 4.2 Field Error

字段错误使用 JSON Pointer 表达位置。

例如：

```json
{
  "path": "/tools/0/timeout",
  "code": "COMMON_VALUE_OUT_OF_RANGE",
  "message": "超时时间超出允许范围"
}
```

规则：

- `path` 必须符合 JSON Pointer 语义。
- 对象数组必须使用明确索引或约定的元素定位方式。
- 不得把整个请求体作为错误详情返回。
- 不得在字段错误中返回敏感值。
- 字段级错误码必须来自错误码注册表。

### 4.3 Message 规则

`message` 仅作为安全展示信息。

不能把 `message` 当作程序判断依据。

客户端必须根据 `error.code` 决定处理逻辑。

不得将以下内容直接返回给客户端：

- SQL 语句。
- 数据库连接信息。
- Java 堆栈。
- Python Traceback。
- Provider 原始响应正文。
- API Key。
- Secret Lease。
- 内部网络地址。
- 内部服务拓扑。
- 文件系统绝对路径。
- 未脱敏的 Prompt 或模型上下文。

### 4.4 错误详情

`details` 允许包含经过脱敏的结构化信息。

例如：

```json
{
  "currentVersion": "12",
  "expectedVersion": "11"
}
```

但必须遵循：

- 只返回调用方有权查看的信息。
- 不暴露其他租户资源。
- 不暴露 Secret。
- 不暴露内部异常对象。
- 不把任意外部 Provider 响应原样透传。

### 4.5 Trace ID

每个错误响应必须包含 `traceId`。

要求：

1. 请求进入系统时生成或接受可信 Trace Context。
2. Java 调用 Python 时透传 Trace Context。
3. Python 调用 Provider 时继续关联 Trace。
4. MQ Envelope 携带 Trace Context。
5. Outbox / Inbox 保留关联信息。
6. SSE 错误事件携带 Trace ID。
7. 日志、审计和错误记录可以通过 Trace ID 关联。

Trace ID 不作为授权凭证，也不能代替业务幂等键。

---

## 5. HTTP 状态码规范

### 5.1 标准映射

| HTTP | 使用场景 | 典型错误码 |
|---|---|---|
| 400 | 请求格式或参数错误 | COMMON_INVALID_ARGUMENT |
| 401 | 未认证、认证凭据无效 | UNAUTHORIZED（令牌过期用 AUTH_TOKEN_EXPIRED） |
| 403 | 已认证但无权执行 | ACCESS_DENIED |
| 404 | 资源不存在或按策略隐藏 | COMMON_RESOURCE_NOT_FOUND |
| 405 | HTTP Method 不支持 | COMMON_METHOD_NOT_ALLOWED |
| 409 | 业务状态或幂等冲突 | RUN_STATE_CONFLICT |
| 412 | If-Match / ETag 不匹配 | COMMON_VERSION_MISMATCH |
| 413 | 请求内容过大 | FILE_SIZE_EXCEEDED |
| 415 | 不支持的媒体类型 | FILE_MEDIA_TYPE_UNSUPPORTED |
| 422 | Schema、图或语义校验失败 | COMMON_SCHEMA_INVALID |
| 428 | 缺少必需的 If-Match | COMMON_PRECONDITION_REQUIRED |
| 429 | 限流、配额或预算限制 | RATE_LIMIT_EXCEEDED |
| 500 | 未预期的内部异常 | INTERNAL_UNEXPECTED_ERROR |
| 502 | 上游依赖返回无效响应 | INTERNAL_UPSTREAM_INVALID_RESPONSE |
| 503 | 依赖暂时不可用 | INTERNAL_DEPENDENCY_UNAVAILABLE |
| 504 | 调用等待超过 Deadline | INTERNAL_UPSTREAM_TIMEOUT |

> **注册状态（`DEC-API-009`）**：500 的 `INTERNAL_UNEXPECTED_ERROR` 已注册到
> `contracts/errors/error-catalog.yaml`（module=`INTERNAL`，retryable=false）；
> 503 / 504 的 `INTERNAL_*` 建议码映射冻结码 `UPSTREAM_UNAVAILABLE` / `UPSTREAM_TIMEOUT`（不新建同义码）；
> 502 的 `INTERNAL_UPSTREAM_INVALID_RESPONSE` 仍开放（无冻结码覆盖，后续裁定）。

### 5.2 状态码使用约束

**401 与 403**

- 401 表示认证缺失或无效。
- 403 表示身份有效，但没有执行权限。
- 不得使用 401 隐藏所有业务错误。

**404**

对需要隐藏资源存在性的场景，越权资源可以返回 404。

必须统一资源隐藏策略，避免同一类接口有的返回 403、有的返回 404 而泄露资源存在性。

**409 与 412**

- 409：业务状态冲突、幂等键冲突、重复消费等。
- 412：客户端提交的 If-Match / ETag 版本条件不满足。

**422**

用于请求结构基本合法，但业务 Schema 或语义校验不通过。

**429**

必须尽可能提供 `Retry-After`，但不能承诺所有限流都可以在该时间后成功。

**503**

表示依赖暂时不可用，不表示此前提交的业务操作一定没有执行。

**504**

表示等待上游结果超时。对于可能已经产生副作用的操作，业务状态必须进一步判断是否 UNKNOWN。

### 5.3 HTTP 状态码不能代替业务状态

例如：

```text
POST /api/v1/runs
```

如果请求已被 Java 接受并成功创建 Run，后续 Python 执行失败，不应再把原始创建请求解释为失败。

应该：

- 创建请求返回任务或 Run 标识。
- 执行结果通过查询接口、事件或 SSE 获取。
- 最终执行状态按 Run 状态机表达。

---

## 6. 业务异常分类

### 6.1 分类定义

| 类别 | 说明 | 默认重试 |
|---|---|---|
| VALIDATION | 参数或 Schema 不合法 | 否 |
| AUTHENTICATION | 身份认证失败 | 否 |
| AUTHORIZATION | 权限不足 | 否 |
| BUSINESS_CONFLICT | 业务状态冲突 | 通常否 |
| NOT_FOUND | 资源不存在 | 否 |
| RATE_LIMIT | 限流 | 条件允许 |
| QUOTA_EXCEEDED | 配额耗尽 | 否，等待配额恢复 |
| DEPENDENCY | 外部依赖异常 | 条件允许 |
| TRANSIENT_NETWORK | 短暂网络异常 | 条件允许 |
| TIMEOUT | 超时 | 取决于执行结果 |
| INTERNAL | 内部异常 | 需要判断 |
| DATA_INTEGRITY | 数据一致性异常 | 不自动盲目重试 |
| SECURITY | 安全策略拒绝 | 否 |
| CANCELLED | 主动取消 | 否 |
| UNKNOWN | 无法确认结果 | 先核对 |

### 6.2 认证异常

包括：

- Token 缺失。
- Token 过期。
- Token 签名无效。
- Audience 不匹配。
- Delegation 绑定不匹配。
- Service Identity 无效。

认证异常不得通过自动重复请求无限重试。

凭据刷新必须走正式认证流程。

### 6.3 授权异常

包括：

- 用户无权限。
- Tenant 不匹配。
- Resource Scope 不匹配。
- Delegation 已撤销。
- Authorization Epoch 过期。
- Manifest 绑定不匹配。
- 审批票据无效或已消费。

授权异常必须 Fail Closed。

不能通过降低安全检查、扩大 Resource Scope 或使用旧授权缓存来规避。

### 6.4 参数与业务异常

例如：

- 缺少必填字段。
- 目标版本不存在。
- Dataset 尚未发布。
- Prompt Version 不合法。
- Workflow 图校验失败。
- 当前状态不允许取消。
- 幂等键与请求内容不匹配。

这类异常一般需要调用方修正请求或业务状态。

### 6.5 依赖异常

例如：

- PostgreSQL 暂时不可用。
- Redis 不可用。
- MQ Broker 不可用。
- Provider 限流。
- Provider 连接失败。
- 对象存储超时。
- MCP Server 不可用。

是否重试必须根据操作是否已经执行、是否幂等、是否具有结果核对能力来决定。

---

## 7. 全局重试原则

### 7.1 重试前必须判断

每次重试之前必须回答：

1. 原请求是否已经被执行？
2. 是否已经产生外部副作用？
3. 是否已经产生 Provider 费用？
4. 是否具有稳定的逻辑操作 ID？
5. 是否具有幂等键？
6. 是否能够查询原操作结果？
7. 当前用户授权是否仍有效？
8. 是否仍处于有效 Deadline？
9. 剩余预算是否允许？
10. 重试是否会放大故障？

如果无法确认原操作结果，必须先进入核对流程，而不是默认重试。

### 7.2 重试分类

建议统一使用：

| retryClass | 含义 |
|---|---|
| NEVER | 禁止自动重试 |
| SAFE | 满足条件时可自动重试 |
| CONDITIONAL | 必须先判断状态和幂等能力 |
| RECONCILE_FIRST | 先核对原操作结果 |
| MANUAL | 必须人工介入 |

### 7.3 重试策略必须版本化

重试策略至少记录：

- retryPolicyId。
- retryPolicyVersion。
- maxAttempts。
- baseDelay。
- maxDelay。
- jitterStrategy。
- retryableErrorCodes。
- operationDeadline。
- retryBudget。
- idempotencyMode。
- reconciliationRequired。

对于同一 Run 或业务操作，重试策略应在 Manifest 或执行配置快照中绑定版本。

策略变更不能悄悄改变正在运行任务的历史执行语义。

---

## 8. 自动重试算法

### 8.1 指数退避

建议采用带随机抖动的指数退避。

逻辑：

\[
d_n = \min(d_{\max}, d_0 \times 2^{n-1})
\]

带 Full Jitter 时：

\[
sleep_n \sim U(0,d_n)
\]

其中：

- \(d_0\)：初始退避时间。
- \(d_{\max}\)：最大退避时间。
- \(n\)：当前重试次数。

### 8.2 Retry-After

当 Provider 或服务端返回明确的 `Retry-After`：

1. 解析服务端建议等待时间。
2. 与本地最大退避策略比较。
3. 不超过剩余 Deadline。
4. 不超过系统配置的最大等待边界。
5. 仍然检查重试预算。

不能忽略 Provider 的限流建议而持续高频重试。

### 8.3 最大尝试次数

最大尝试次数必须明确区分：

- 初始请求。
- 后续重试。

例如 `maxAttempts = 3` 表示总请求尝试次数最多为 3 次，而不是初始请求之外再重试 3 次。

所有 SDK 内部自动重试也必须纳入实际 Attempt 统计。

### 8.4 总 Deadline

重试必须受总 Deadline 约束。

例如：

```text
Operation Deadline: 30 seconds

Attempt 1: 5 seconds
Backoff:   1 second
Attempt 2: 5 seconds
Backoff:   2 seconds
Attempt 3: 5 seconds

Remaining time is checked before each new attempt.
```

以上仅为示例，不是平台统一固定参数。

### 8.5 Retry Budget

系统需要限制单位时间内的重试总量，避免故障期间重试放大。

可以按以下维度实施：

- 服务级。
- Provider 级。
- Tenant 级。
- Model 级。
- Tool Connector 级。
- Operation 级。

Retry Budget 耗尽后停止自动重试，并返回可识别的错误或进入延迟队列。

### 8.6 重试抖动

大量任务同时失败时，应避免同步重试。

建议使用随机抖动，减少：

- Provider 恢复瞬间的流量尖峰。
- MQ 消费者同步重试。
- 数据库连接池集中冲击。
- 多租户任务同时恢复造成的雪崩。

---

## 9. 错误码与重试矩阵

### 9.1 公共错误

| 错误码 | HTTP | retryClass | 处理 |
|---|---:|---|---|
| COMMON_INVALID_ARGUMENT | 400 | NEVER | 修正参数 |
| COMMON_SCHEMA_INVALID | 422 | NEVER | 修正 Schema |
| COMMON_RESOURCE_NOT_FOUND | 404 | NEVER | 检查资源 |
| COMMON_VERSION_MISMATCH | 412 | NEVER | 拉取最新版本 |
| COMMON_STATE_CONFLICT | 409 | CONDITIONAL | 查询当前状态 |
| COMMON_IDEMPOTENCY_CONFLICT | 409 | NEVER | 更换或修正幂等请求 |
| COMMON_PRECONDITION_REQUIRED | 428 | NEVER | 补充 If-Match |
| COMMON_REQUEST_TOO_LARGE | 413 | NEVER | 缩小请求 |
| COMMON_METHOD_NOT_ALLOWED | 405 | NEVER | 修正 Method |

> **注册状态（`DEC-API-006`）**：本表 9 个 `COMMON_*` 均已注册到 `contracts/errors/error-catalog.yaml`
> （`COMMON_SCHEMA_INVALID` 见 `DEC-API-005`，其余 8 个见 `DEC-API-006`）。
> ⚠️ `COMMON_STATE_CONFLICT` 注册表 `retryable: false`（布尔）——本表 `CONDITIONAL` 的语义已写入其描述：须先查询当前状态再决定。

### 9.2 认证与授权错误

| 错误码 | HTTP | retryClass | 处理 |
|---|---:|---|---|
| AUTH_TOKEN_INVALID | 401 | NEVER | 重新认证 |
| AUTH_TOKEN_EXPIRED | 401 | NEVER | 正式刷新凭据 |
| AUTH_PERMISSION_DENIED | 403 | NEVER | 申请权限 |
| SEC_INVALID_DELEGATION | 401/403 | NEVER | 重新获取合法 Delegation |
| SEC_DELEGATION_EXPIRED | 401/403 | NEVER | 重新授权 |
| SEC_DELEGATION_REVOKED | 403 | NEVER | 停止执行 |
| SEC_RESOURCE_SCOPE_DENIED | 403 | NEVER | 不得扩大 Scope 绕过 |
| SEC_AUTHORIZATION_UNAVAILABLE | 503 | CONDITIONAL | 授权服务恢复后重新检查 |

> **注册状态（`DEC-API-006`）**：本表 `SEC_*` 中 `SEC_INVALID_DELEGATION` / `SEC_DELEGATION_EXPIRED` /
> `SEC_RESOURCE_SCOPE_DENIED` 映射到已冻结码（`DELEGATION_INVALID` / `DELEGATION_EXPIRED` /
> `DELEGATION_SCOPE_EXCEEDED`）；`SEC_DELEGATION_REVOKED` / `SEC_AUTHORIZATION_UNAVAILABLE` 已注册为 `SEC_*`。
>
> **注册状态（`DEC-API-007`）**：本表 `AUTH_*` 中 `AUTH_TOKEN_EXPIRED` 已注册（401，retryable=false）；
> `AUTH_TOKEN_INVALID` 映射 `UNAUTHORIZED`、`AUTH_PERMISSION_DENIED` 映射 `ACCESS_DENIED`（不新建同义码）。

### 9.3 Provider 错误

| 错误码 | HTTP | retryClass | 处理 |
|---|---:|---|---|
| MODEL_PROVIDER_RATE_LIMITED | 429 | SAFE | 遵循 Retry-After 和预算 |
| MODEL_PROVIDER_UNAVAILABLE | 503 | SAFE | 退避后重试 |
| MODEL_PROVIDER_TIMEOUT | 504 | CONDITIONAL | 先判断是否产生费用或输出 |
| MODEL_PROVIDER_CONNECTION_FAILED | 503 | CONDITIONAL | 根据请求是否发出判断 |
| MODEL_PROVIDER_AUTH_FAILED | 502/503 | NEVER | 修复凭据配置 |
| MODEL_PROVIDER_QUOTA_EXCEEDED | 429 | NEVER | 等待配额或调整配置 |
| MODEL_INVALID_REQUEST | 400/422 | NEVER | 修正请求 |
| MODEL_CONTEXT_LENGTH_EXCEEDED | 422 | NEVER | 缩短上下文 |
| MODEL_CONTENT_FILTERED | 422 | NEVER | 处理内容策略 |
| MODEL_PROVIDER_INVALID_RESPONSE | 502 | CONDITIONAL | 判断请求是否已经计费 |
| MODEL_OUTPUT_INCOMPLETE | 502 | CONDITIONAL | 根据调用语义决定恢复 |

### 9.4 Tool 与 Connector 错误

| 错误码 | HTTP | retryClass | 处理 |
|---|---:|---|---|
| TOOL_NOT_FOUND | 404 | NEVER | 修正 Tool 绑定 |
| TOOL_ARGUMENT_INVALID | 422 | NEVER | 修正参数 |
| TOOL_PERMISSION_DENIED | 403 | NEVER | 拒绝执行 |
| TOOL_APPROVAL_REQUIRED | 409 | NEVER | 进入审批流程 |
| TOOL_APPROVAL_INVALID | 403 | NEVER | 重新走合法审批 |
| TOOL_CONNECTOR_UNAVAILABLE | 503 | CONDITIONAL | 检查操作幂等性 |
| TOOL_EXECUTION_TIMEOUT | 504 | RECONCILE_FIRST | 核对外部结果 |
| TOOL_EXECUTION_UNKNOWN | 409/504 | RECONCILE_FIRST | 不盲目重试 |
| TOOL_SIDE_EFFECT_UNCERTAIN | 409/504 | RECONCILE_FIRST | 对账或人工介入 |

### 9.5 RAG 与文件错误

| 错误码 | HTTP | retryClass | 处理 |
|---|---:|---|---|
| RAG_KB_NOT_FOUND | 404 | NEVER | 检查 KB |
| RAG_GENERATION_NOT_READY | 409 | CONDITIONAL | 等待索引构建 |
| RAG_PROFILE_MISMATCH | 422 | NEVER | 修正 Profile |
| RAG_RETRIEVAL_TIMEOUT | 504 | CONDITIONAL | 检查检索状态 |
| RAG_EVIDENCE_ACCESS_DENIED | 403/404 | NEVER | 拒绝输出证据 |
| FILE_NOT_FOUND | 404 | NEVER | 检查文件 |
| FILE_SIZE_EXCEEDED | 413 | NEVER | 缩小文件 |
| FILE_MEDIA_TYPE_UNSUPPORTED | 415 | NEVER | 使用受支持格式 |
| FILE_STORAGE_UNAVAILABLE | 503 | CONDITIONAL | 检查上传状态 |
| FILE_UPLOAD_UNKNOWN | 409/504 | RECONCILE_FIRST | 核对对象状态 |

### 9.6 Run、Task 与消息错误

| 错误码 | HTTP | retryClass | 处理 |
|---|---:|---|---|
| RUN_STATE_CONFLICT | 409 | CONDITIONAL | 查询 Run 状态 |
| RUN_CANCELLED | 409 | NEVER | 不继续执行 |
| RUN_EXECUTION_UNKNOWN | 409/504 | RECONCILE_FIRST | 核对 Execution |
| TASK_ALREADY_COMPLETED | 409 | NEVER | 返回现有结果 |
| TASK_LEASE_LOST | 409 | SAFE | 重新获取合法 Lease |
| MSG_DUPLICATE_EVENT | 内部 | SAFE | Inbox 幂等去重 |
| MSG_SEQUENCE_STALE | 内部 | NEVER | 丢弃旧投影更新 |
| MSG_SCHEMA_INVALID | 内部 | NEVER | 隔离并告警 |
| MSG_DELIVERY_FAILED | 内部 | CONDITIONAL | 按投递策略重试 |
| MSG_DEAD_LETTERED | 内部 | MANUAL | 进入死信处理 |

---

## 10. 幂等性与重试安全

### 10.1 幂等键

以下操作必须具备明确幂等机制：

- 创建 Run。
- 创建 Task。
- 启动 Evaluation Job。
- 取消 Run。
- 恢复 Run。
- 创建审批决定。
- 消费 Approval Ticket。
- 删除资源。
- 上传文件完成确认。
- 发送有副作用的 Tool 请求。
- 产生业务写入的外部 Connector 操作。

公共 API 沿用 `Idempotency-Key`。

### 10.2 幂等键绑定

幂等键必须绑定：

- tenantId。
- userId 或可信 Service Identity。
- action。
- idempotencyKey。
- normalizedRequestHash。

同一幂等键：

| 情况 | 行为 |
|---|---|
| 相同请求内容 | 返回原操作结果或当前状态 |
| 不同请求内容 | 返回 409 |
| 原操作执行中 | 返回处理中状态，不重复执行 |
| 原操作已成功 | 返回原结果 |
| 原操作失败且明确无副作用 | 按策略允许重新尝试 |
| 原操作 UNKNOWN | 进入核对流程 |

### 10.3 逻辑操作 ID

对外部副作用，应使用稳定的 `logicalCallId` 或业务操作 ID。

每个实际请求 Attempt 单独记录。

逻辑操作与物理请求 Attempt 不能混为一谈。

### 10.4 Provider 幂等

如果 Provider 支持幂等键：

- 使用稳定的逻辑操作标识。
- 每次重试保持同一逻辑幂等键。
- Attempt 编号单独递增。
- 记录 Provider 是否真正支持该能力。
- 记录 Provider 幂等键有效期。

如果 Provider 不支持幂等键，不能假设网络重试天然安全。

### 10.5 Tool 副作用

对以下操作必须尤其谨慎：

- 创建订单。
- 付款。
- 发送消息。
- 修改第三方业务数据。
- 创建用户。
- 删除资源。
- 执行数据库写操作。
- 调用外部工作流。

外部系统超时后，如果无法确认操作是否完成，应进入 UNKNOWN 并核对业务结果。

禁止把“没有收到响应”解释为“操作没有执行”。

---

## 11. UNKNOWN 结果处理

### 11.1 UNKNOWN 定义

UNKNOWN 表示：

系统无法可靠判断一次操作是否已经成功完成、产生副作用或产生费用。

典型原因：

- 请求已经发送，但响应丢失。
- Provider 超时后仍可能继续处理。
- 外部 Tool 已执行，但回调丢失。
- 连接在结果返回前断开。
- 服务在外部操作完成后、本地状态持久化前崩溃。
- MQ 事件丢失或延迟，当前状态无法确认。

### 11.2 UNKNOWN 与其他状态的区别

| 状态 | 含义 |
|---|---|
| SUCCEEDED | 已确认成功 |
| FAILED | 已确认失败 |
| CANCELLED | 已确认取消 |
| TIMED_OUT | 等待超过 Deadline，具体副作用结果仍需结合操作判断 |
| UNKNOWN | 无法确认实际结果 |

UNKNOWN 不是 FAILED 的同义词。

UNKNOWN 也不是零费用或零副作用。

### 11.3 UNKNOWN 处理流程

```text
Operation Timeout / Response Lost
              |
              v
        Mark UNKNOWN
              |
              v
   Preserve Call / Attempt Facts
              |
              v
   Query Provider / Tool Result
              |
        +-----+-----+
        |           |
        v           v
  Confirmed     Still Unknown
  Success            |
        |            v
        v       Reconciliation
  Mark Success       |
                     v
               Manual Review
                     |
                     v
              Explicit Resolution
```

### 11.4 核对优先级

建议依次使用：

1. Provider 原始 Request ID 查询。
2. Connector 业务操作 ID 查询。
3. 外部系统业务记录查询。
4. 回调或事件记录核对。
5. 本地 Outbox / Inbox 核对。
6. 人工业务核对。

### 11.5 UNKNOWN 恢复

只有以下条件满足时才允许重新执行：

- 已确认原操作没有发生。
- 或外部系统提供可靠幂等能力。
- 或存在受控补偿流程。
- 或人工批准新的业务操作。

否则不能自动重发。

### 11.6 UNKNOWN 与 Usage

Provider 调用 UNKNOWN 时：

- 记录实际已知的 Token 和费用事实。
- 未知 Token 字段保持 NULL。
- 未知金额不能写成 0。
- 等待 Provider Usage 查询或账单对账。
- 由 Java 唯一 Usage Ledger 处理最终核对。

遵循 CONTRACT-009 的 Usage 计量语义。

---

## 12. Provider 错误处理

### 12.1 Adapter 错误归一化

Python Provider Adapter 负责将厂商异常转换为平台错误。

建议归一化字段：

| 字段 | 说明 |
|---|---|
| providerCode | 内部 Provider 标识 |
| providerErrorCode | 厂商错误码 |
| platformErrorCode | 平台错误码 |
| category | 错误类别 |
| retryClass | 重试分类 |
| providerRequestId | Provider 请求 ID |
| httpStatus | Provider HTTP 状态 |
| outcome | 执行结果判断 |
| occurredAt | 发生时间 |

厂商错误码作为诊断信息保留，不作为全平台错误码。

### 12.2 认证失败

Provider 凭据错误：

- 不进行无限重试。
- 不向终端用户返回 Key。
- 记录凭据引用和配置版本。
- 触发配置检查或凭据轮换流程。
- 不通过切换未授权 Provider 绕过权限策略。

### 12.3 限流

遇到 Provider 429：

1. 解析 Provider 错误。
2. 读取 Retry-After。
3. 检查当前任务 Deadline。
4. 检查剩余预算。
5. 检查 Provider 并发限制。
6. 决定延迟重试或失败。

不能通过持续增加并发来应对 Provider 限流。

### 12.4 Provider 不可用

Provider 暂时不可用时，可以考虑：

- 熔断。
- 退避重试。
- 队列延迟。
- 受策略允许的备用模型路由。

备用模型路由必须重新检查：

- Tenant Provider 权限。
- 模型能力。
- 数据外发策略。
- Model Version 绑定。
- Manifest 约束。
- 预算。
- Usage 归集规则。

不能因为主 Provider 故障就自动切换到未授权模型。

### 12.5 Provider 返回无效响应

包括：

- JSON 结构损坏。
- 响应缺少必要字段。
- Token Usage 格式异常。
- 返回内容不符合请求协议。
- 流式事件格式错误。

必须保存经过脱敏的诊断信息。

如果无法确认 Provider 是否已完成调用，仍需保留 UNKNOWN 语义。

---

## 13. Tool、Connector 与外部副作用异常

### 13.1 Tool 异常分类

建议区分：

- 参数校验失败。
- 权限拒绝。
- 审批未完成。
- Connector 不可用。
- 网络失败。
- 请求超时。
- 外部系统拒绝。
- 外部操作结果未知。
- 结果格式不合法。
- 补偿失败。

### 13.2 Tool 重试

只对明确安全的操作执行自动重试。

例如：

- 无副作用的健康检查。
- 可安全重复的只读查询。
- 具有可靠幂等键的写操作。

不应默认重试：

- 付款。
- 发送通知。
- 创建外部订单。
- 删除外部资源。
- 发送不可撤销消息。
- 未知是否成功的数据库写操作。

### 13.3 审批异常

涉及审批的操作：

- 未审批：停止执行。
- 审批过期：拒绝执行。
- 审批参数 Hash 不匹配：拒绝执行。
- 审批已消费：返回原消费记录或冲突。
- 消费成功后执行状态未知：进入核对流程。

审批异常不能通过重试 LangGraph Resume 或重新调用 Tool 绕过。

### 13.4 补偿

补偿不是普通重试。

补偿必须：

- 有独立业务操作标识。
- 有明确补偿规则。
- 有授权检查。
- 有审计记录。
- 能区分补偿成功和补偿失败。
- 不能假设所有外部操作都可逆。

---

## 14. Java 与 Python 内部通信异常

### 14.1 Java 调用 Python

Java 调用 Python 内部 API 时，应区分：

- 请求尚未发送。
- 请求已发送但连接失败。
- Python 明确拒绝。
- Python 已接受任务。
- Python 执行中。
- Python 执行完成。
- Python 响应丢失。

不能把 HTTP 连接异常一律解释为 Python 未收到请求。

### 14.2 异步命令

长时间运行任务优先使用 MQ 命令。

Java 应：

1. 在本地事务创建业务状态。
2. 写入 Outbox。
3. Relay 投递命令。
4. Python Inbox 去重。
5. Python 创建或恢复执行。
6. Python 写入执行事实。
7. Python 写入 Outbox 事件。
8. Java Inbox 去重并更新投影。

### 14.3 内部 API 重试

内部 API 重试必须：

- 使用稳定请求 ID。
- 使用稳定业务幂等键。
- 检查 Deadline。
- 检查授权是否仍有效。
- 区分任务创建和任务执行。
- 防止重复创建 Execution。

### 14.4 服务不可用

Python 不可用时：

- Java 不应无限同步等待。
- 已创建任务保留可恢复状态。
- Outbox 继续可靠投递。
- 达到告警阈值后触发运维告警。
- 恢复后通过幂等消费继续处理。

Java 不可用时：

- Python 不得绕过 Java 授权继续启动受保护操作。
- 已经运行的操作按照既定授权有效期和安全策略处理。
- 需要重新授权的操作必须 Fail Closed。

---

## 15. Outbox、Inbox 与 MQ 异常

### 15.1 基础原则

消息采用至少一次投递。

不承诺端到端 Exactly-once。

必须结合：

- Outbox。
- Inbox。
- eventId。
- commandId。
- 幂等消费。
- Aggregate Sequence。
- Lease。
- Fencing。
- Dead Letter。
- 人工恢复。

### 15.2 消息异常分类

| 异常 | 处理 |
|---|---|
| Broker 不可用 | Relay 退避重试 |
| 消息重复 | Inbox 去重 |
| 消息乱序 | 序列检查 |
| 消息过期 | 按事件语义处理 |
| Schema 不兼容 | 隔离并告警 |
| 消费事务失败 | 事务回滚后重试 |
| Lease 过期 | 重新竞争并校验 Fencing |
| Poison Message | 进入死信 |
| 业务状态冲突 | 按状态机核对，不无限重试 |

### 15.3 Inbox 去重

重复事件必须根据稳定 `eventId` 去重。

去重与业务更新应处于正确的事务边界，避免：

- 先标记已消费，业务更新失败。
- 业务更新成功，但去重标记丢失。
- 重复事件覆盖更新状态。

### 15.4 死信

死信处理必须记录：

- 原始 eventId。
- commandId。
- Producer。
- Consumer。
- Error Code。
- 失败次数。
- 首次失败时间。
- 最后失败时间。
- 最后错误摘要。
- 关联 Trace ID。

死信消息不能直接无限重新投递。

重新投递必须先明确失败原因并执行必要的修复。

### 15.5 乱序

同一 Aggregate 的事件需要序列保护。

旧序列不能覆盖新状态。

对不要求严格顺序的独立 Case 结果，可以按稳定业务键去重，而不是强制所有 Case 串行执行。

---

## 16. SSE 与流式异常

### 16.1 流式事件

SSE 沿用既有事件结构。

建议错误事件：

```text
event: error
data: {
  "error": {
    "code": "MODEL_PROVIDER_TIMEOUT",
    "message": "模型调用超时",
    "details": null
  },
  "traceId": "trace_001",
  "runId": "run_001",
  "eventSeq": 18
}
```

实际 SSE Envelope 必须遵循现有事件契约。

### 16.2 流式异常场景

| 场景 | 行为 |
|---|---|
| 建立连接前失败 | 返回标准 HTTP Error Envelope |
| 已开始输出后失败 | 发送 SSE error 事件 |
| 客户端断开 | 记录断开事实，按 Run 策略处理 |
| Provider 流中断 | 判断输出是否完整、Usage 是否未知 |
| 事件重放 | 按 eventSeq 去重 |
| 授权撤销 | 关闭连接，停止后续敏感输出 |
| 游标过期 | 返回 410 |
| 未来游标 | 返回 422 |

### 16.3 已输出内容

流式响应中已经发出的内容无法通过后续错误事件撤回。

如果执行失败：

- 明确标记消息未完成。
- 不把部分输出当作完整答案。
- 保存已产生的执行事实。
- 按策略决定是否允许恢复。
- 保留实际 Usage。

### 16.4 客户端重连

客户端重连不得直接创建新的 Run。

应使用原 Run ID 和 Last-Event-ID 恢复事件。

如果原 Run 已完成，应读取最终结果，而不是再次触发模型调用。

---

## 17. 熔断、隔离与限流

### 17.1 熔断状态

建议支持：

- CLOSED：正常请求。
- OPEN：暂时拒绝请求。
- HALF_OPEN：有限探测恢复。

### 17.2 熔断对象

可以按以下对象分别熔断：

- Provider Endpoint。
- Model。
- Connector。
- MCP Server。
- 对象存储。
- 内部服务。

不能因为一个 Provider 故障就无差别熔断所有模型服务。

### 17.3 熔断原则

熔断必须具备：

- 失败率或连续失败阈值。
- 统计窗口。
- Open 持续时间。
- Half-open 探测数量。
- 恢复判定。
- 租户或模型隔离范围。

具体数值由运行环境和压测结果确定，不在本文冻结。

### 17.4 隔离

对不同租户、Provider 和高成本任务，应考虑：

- 并发隔离。
- 队列隔离。
- 连接池隔离。
- 预算隔离。
- 重试预算隔离。

避免单一租户或单一 Provider 故障拖垮整个平台。

---

## 18. 错误日志与可观测性

### 18.1 错误日志字段

建议统一记录：

| 字段 | 说明 |
|---|---|
| timestamp | 发生时间 |
| traceId | Trace ID |
| spanId | Span ID |
| serviceName | 服务名 |
| serviceVersion | 服务版本 |
| tenantId | 租户 ID（受控） |
| userId | 用户 ID（受控） |
| runId | Run ID |
| taskId | Task ID |
| executionId | Execution ID |
| attemptNo | Attempt |
| errorCode | 平台错误码 |
| errorCategory | 异常分类 |
| retryClass | 重试分类 |
| retryAttempt | 当前重试次数 |
| outcome | 执行结果 |
| dependency | 依赖名称 |
| providerRequestId | Provider 请求 ID |
| durationMs | 耗时 |

### 18.2 敏感信息

不得在普通日志中记录：

- 密码。
- API Key。
- Access Token。
- Secret Lease。
- 私钥。
- 完整 Prompt。
- 完整模型响应。
- 未脱敏 Tool 参数。
- 文件正文。
- 用户敏感数据。

需要诊断时使用受控、脱敏的证据引用。

### 18.3 监控指标

建议监控：

| 指标 | 说明 |
|---|---|
| error_total | 错误总数 |
| error_by_code_total | 按错误码统计 |
| retry_total | 重试次数 |
| retry_exhausted_total | 重试耗尽次数 |
| unknown_outcome_total | UNKNOWN 数量 |
| reconciliation_pending | 待核对数量 |
| dead_letter_total | 死信数量 |
| provider_timeout_total | Provider 超时次数 |
| provider_rate_limit_total | Provider 限流次数 |
| circuit_breaker_state | 熔断状态 |
| request_deadline_exceeded_total | Deadline 超限次数 |

不要将 Trace ID、Run ID、用户 ID、完整错误消息作为高基数 Metrics Label。

### 18.4 告警

建议重点告警：

- UNKNOWN 数量持续增加。
- Provider 超时率突增。
- 死信积压。
- Outbox 投递延迟。
- Inbox 消费失败。
- 重试次数异常增加。
- 数据库连接耗尽。
- 授权服务不可用。
- 预算核对异常。
- 同一错误码在短时间大量出现。

---

## 19. 错误码注册表建议分类

目标文件：

`contracts/errors/error-codes.yaml`

建议按以下目录组织辅助文档：

```text
contracts/
└── errors/
    ├── README.md
    ├── error-codes.yaml
    ├── error-envelope.schema.json
    ├── error-detail.schema.json
    ├── retry-policy.schema.json
    ├── provider-error-mapping.yaml
    ├── http-status-mapping.yaml
    ├── error-code-deprecation.yaml
    └── fixtures/
        ├── validation-error.json
        ├── authorization-error.json
        ├── provider-timeout.json
        ├── unknown-outcome.json
        ├── rate-limit.json
        └── idempotency-conflict.json
```

### 19.1 注册表必备校验

自动化检查至少验证：

1. 错误码唯一。
2. 错误码命名符合规则。
3. 每个错误码有领域。
4. 每个错误码有默认 HTTP 状态。
5. 每个错误码有异常类别。
6. 每个错误码有重试分类。
7. UNKNOWN 错误不能配置为无条件 SAFE。
8. 安全拒绝错误不能被配置为自动重试。
9. 已发布错误码不能被静默删除。
10. 废弃错误码必须提供替代映射或说明。

### 19.2 错误码废弃

错误码废弃流程：

1. 标记 DEPRECATED。
2. 记录废弃原因。
3. 指定替代错误码。
4. 通知调用方。
5. 更新测试。
6. 保留兼容周期。
7. 到期后根据版本策略移除。

不得将旧错误码直接改成另一个错误的含义。

---

## 20. 自动化契约测试

### 20.1 HTTP 错误测试

- 标准 Error Envelope。
- HTTP 状态与错误码映射。
- 缺少 Trace ID。
- 非法 JSON Pointer。
- 错误详情泄露敏感字段。
- 401 / 403 / 404 隐藏策略。
- 409 与 412 区分。
- 429 Retry-After。
- 503 依赖不可用。
- 504 超时与 UNKNOWN 区分。

### 20.2 幂等测试

- 相同幂等键和相同请求。
- 相同幂等键和不同请求。
- 原操作执行中重复请求。
- 原操作已成功重复请求。
- 原操作明确失败重复请求。
- 原操作 UNKNOWN 重复请求。
- 并发提交相同幂等键。

### 20.3 重试测试

- 确定性参数错误不重试。
- 权限错误不重试。
- Provider 429 遵循 Retry-After。
- Provider 503 指数退避。
- Deadline 到期停止重试。
- Retry Budget 耗尽停止重试。
- 随机抖动生效。
- SDK 隐式重试可观测。
- 重试不会重复产生未授权副作用。

### 20.4 UNKNOWN 测试

- 请求已发送但响应丢失。
- Provider 已执行但本地崩溃。
- Tool 已产生副作用但回调丢失。
- Usage 延迟返回。
- Provider Request ID 核对成功。
- 核对失败转人工处理。
- UNKNOWN 不自动标记 FAILED。
- UNKNOWN 不自动按零费用处理。

### 20.5 MQ 测试

- 重复投递。
- 事件乱序。
- 消费事务失败。
- Lease 过期。
- Fencing 失效。
- Poison Message。
- 死信重投。
- Outbox 发送失败。
- Inbox 幂等。
- 投影序列保护。

### 20.6 SSE 测试

- 连接建立前错误。
- 输出开始后异常。
- 客户端断开。
- 重连续传。
- Last-Event-ID 重复。
- 游标过期。
- 授权撤销。
- 部分输出标记。
- UNKNOWN Usage 核对。

### 20.7 安全测试

- 错误消息泄露 SQL。
- 错误消息泄露 Secret。
- Provider 原始响应泄露。
- 越权资源存在性泄露。
- Delegation 过期后继续重试。
- 授权服务不可用时 Fail Closed。
- 错误日志记录完整敏感输入。

---

## 21. 验收标准

### L1：错误模型验收

- 错误码命名统一。
- 领域前缀统一。
- Transport Error、Application Error、Execution Outcome 分离。
- 错误响应 Envelope 统一。
- Trace ID 关联明确。

### L2：重试模型验收

- 重试分类明确。
- Retry Policy 可版本化。
- 指数退避和抖动规则明确。
- Deadline 和 Retry Budget 有约束。
- 幂等键规则明确。
- UNKNOWN 有独立恢复流程。

### L3：跨服务语义验收

- Java / Python 错误映射一致。
- Provider 错误归一化。
- Tool 副作用重试受控。
- MQ 至少一次语义明确。
- SSE 异常语义明确。
- Usage UNKNOWN 处理一致。
- 审批异常不允许绕过。

### L4：自动化验收

- 错误码注册表可校验。
- 错误 Envelope Schema 可校验。
- HTTP 状态映射可测试。
- 重试策略可测试。
- 幂等并发测试通过。
- UNKNOWN 核对测试通过。
- MQ 重复与乱序测试通过。
- 敏感信息泄露测试通过。

---

## 22. 待决策事项

以下事项不在本文件中擅自冻结。

| 决策编号 | 主题 | 待明确内容 |
|---|---|---|
| ERR-DEC-001 | Error Registry | 错误码注册表的唯一维护方式 |
| ERR-DEC-002 | HTTP Mapping | 是否允许少量模块自定义 HTTP 映射 |
| ERR-DEC-003 | Error Details | 允许公开的结构化错误详情白名单 |
| ERR-DEC-004 | Retry Engine | Java 与 Python 是否采用统一策略模型 |
| ERR-DEC-005 | Retry Defaults | 默认退避、最大次数与抖动参数 |
| ERR-DEC-006 | Deadline | 不同 API、Run、Tool 的 Deadline 策略 |
| ERR-DEC-007 | Retry Budget | 服务、租户和 Provider 预算边界 |
| ERR-DEC-008 | Provider Mapping | Provider 原始错误码映射管理 |
| ERR-DEC-009 | UNKNOWN Reconciliation | UNKNOWN 核对任务的统一调度机制 |
| ERR-DEC-010 | Idempotency Retention | 幂等记录保留时间 |
| ERR-DEC-011 | Dead Letter | 死信保留和人工恢复流程 |
| ERR-DEC-012 | Circuit Breaker | 熔断阈值与隔离维度 |
| ERR-DEC-013 | SSE Error | 流式错误事件 Schema |
| ERR-DEC-014 | Error Localization | messageKey 与多语言消息管理 |
| ERR-DEC-015 | Error Deprecation | 错误码废弃和兼容周期 |
| ERR-DEC-016 | Error Severity | 错误等级与告警分级 |
| ERR-DEC-017 | Retry Observability | 重试和核对指标标准 |
| ERR-DEC-018 | Manual Recovery | 人工恢复和审批授权机制 |

---

## 23. 最终约束总结

1. 所有服务必须使用统一错误码注册表。
2. HTTP 状态码和业务错误码必须分离。
3. 所有标准错误响应必须包含 Error Code 和 Trace ID。
4. 错误消息必须脱敏。
5. 程序逻辑只能依赖稳定错误码，不能依赖错误消息文本。
6. 参数、认证、授权和业务冲突错误默认不自动重试。
7. Provider 限流和暂时不可用可以按策略重试。
8. 重试必须受到 Deadline、Attempt 次数和 Retry Budget 限制。
9. 有副作用的操作必须使用稳定幂等标识。
10. SDK 隐式重试必须纳入 Attempt 统计。
11. 网络超时不能直接推导为业务失败。
12. UNKNOWN 必须作为独立执行结果保留。
13. UNKNOWN 必须先核对，禁止盲目重试外部副作用。
14. Usage 未知字段保持 NULL，不得将未知写成零。
15. MQ 使用至少一次投递、Inbox 去重和序列保护。
16. 死信消息必须经过受控恢复。
17. SSE 中断不能把部分输出当作完整答案。
18. 授权失效后不得通过重试绕过安全检查。
19. 错误日志不得泄露 Secret、Prompt 和敏感业务数据。
20. 错误码和重试策略的语义变更必须版本化并验证兼容性。

---

**文档状态：V1.0-DRAFT**

**完成范围：** 全局错误码、统一错误响应、HTTP 映射、异常分类、重试策略、幂等性、UNKNOWN、Provider、Tool、MQ、SSE、熔断、可观测性和自动化验收。

**尚未完成：**

- 全局错误码注册表实际落盘。
- Error Envelope JSON Schema 实际落盘。
- Provider 原始错误映射表落盘。
- Java / Python 错误码实现。
- 重试策略配置实现。
- UNKNOWN 核对流程实现。
- 死信管理和人工恢复实现。
- 自动化契约测试。
- 待决策事项冻结。

本文定义目标契约，不代表错误码、重试框架或恢复机制已经实现或通过验收。