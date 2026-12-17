# CONTRACT-002《公共基础 Schema 与统一响应契约》

**文档编号：** CONTRACT-002  
**版本：** V1.0-DRAFT  
**所属项目：** Enterprise AI Agent / RAG Platform  
**所属阶段：** 07-接口与事件契约  
**关联文档：** CONTRACT-001《契约产物清单与目录映射》  
**上游架构：** ARCH-011《API 契约、内部服务通信与接口治理架构设计》  
**主要来源：** `docs/07-接口与事件契约/API契约.md`  
**状态：** DRAFT，待确认

---

# 1. 文档目的

本文件定义整个平台跨服务共享的基础数据结构和统一 API 响应规范。

主要解决以下问题：

1. Java、Python、React 对 ID 的表达不一致。
2. 时间字段存在时区和格式差异。
3. 金额使用浮点数导致精度问题。
4. 不同 API 的成功响应结构不统一。
5. 分页接口的字段和语义不统一。
6. 不同模块返回不同的错误结构。
7. 并发更新、幂等请求和 SSE 续传缺少统一请求头定义。
8. OpenAPI 文件重复定义公共 Schema，导致跨接口维护困难。

本文件只定义公共契约，不定义具体业务 API。

例如：

- 用户创建接口的请求字段由 API-003 定义。
- 模型供应商创建接口的请求字段由 API-004 定义。
- Agent 发布接口的请求字段由 API-007 定义。
- Run 创建接口的请求字段由 API-008 定义。

这些接口都必须引用本文件定义的公共类型和响应规范。

## 1.1 适用范围

| 系统 | 使用范围 |
|---|---|
| React | Java 公网 API 的请求与响应 |
| Java Platform | 公网 API、内部 API |
| Python AI Engine | 内部 API、事件数据结构 |
| MQ | 消息中的公共标识和时间字段 |
| SSE | 事件中的公共标识和时间字段 |

## 1.2 不适用范围

本文件不负责定义：

- 数据库表结构。
- Java Entity 和 DTO 的完整结构。
- Python Pydantic 业务模型的完整结构。
- MQ 具体 Topic 的业务处理逻辑。
- Delegation 和 Manifest 的完整安全字段。
- 业务模块专属错误码。
- 具体 API 的权限规则。

这些内容分别由数据库设计、业务 API、安全契约和事件契约定义。

---

# 2. 公共契约目录

本文件对应以下文件：

```text
contracts/
└── openapi/
    └── common/
        ├── README.md
        │
        ├── schemas/
        │   ├── common.yaml
        │   ├── identifiers.yaml
        │   ├── timestamps.yaml
        │   ├── pagination.yaml
        │   └── error.yaml
        │
        └── parameters/
            ├── idempotency-key.yaml
            ├── if-match.yaml
            └── last-event-id.yaml
```

文件职责：

| 文件 | 职责 |
|---|---|
| `common.yaml` | 通用响应、金额、Trace ID 等公共结构 |
| `identifiers.yaml` | ID 类型 |
| `timestamps.yaml` | 时间类型 |
| `pagination.yaml` | 分页请求和响应 |
| `error.yaml` | 统一错误响应 |
| `idempotency-key.yaml` | 幂等请求头 |
| `if-match.yaml` | 乐观并发控制请求头 |
| `last-event-id.yaml` | SSE 事件续传请求头 |

## 2.1 Schema 技术基线

建议采用：

| 项目 | 规范 |
|---|---|
| OpenAPI | 3.1.x |
| JSON Schema | Draft 2020-12 |
| 文件格式 | YAML 1.2 / JSON |
| 字符编码 | UTF-8 |
| 字段命名 | lowerCamelCase |
| Schema 引用 | 相对路径 `$ref` |
| ID | 十进制数字字符串 |
| 时间 | RFC 3339 UTC |
| 金额 | Decimal 字符串 + Currency |

以上是本项目建议采用的契约技术基线，正式冻结前需要确认工具链是否完整支持这些规范。

---

# 3. ID 公共类型

## 3.1 设计原则

所有跨服务传递的业务 ID 统一使用字符串。

例如：

```json
{
  "tenantId": "100001",
  "userId": "100002",
  "agentId": "100003",
  "runId": "100004"
}
```

不允许直接使用 JSON Number 表示业务 ID。

原因：

Java 的 `long` 可以表示较大的整数，但 JavaScript 的 Number 只能精确表示一定范围内的整数。

如果后端返回超过 JavaScript 安全整数范围的数字，前端可能发生精度丢失。

因此统一采用字符串表达。

## 3.2 ID 约束

| 属性 | 约束 |
|---|---|
| JSON 类型 | string |
| 内容 | 十进制数字 |
| 长度 | 1～20 位 |
| 前导零 | 不允许，除非后续明确引入固定宽度编码 ID |
| 空字符串 | 不允许 |
| null | 仅在业务字段明确允许为空时使用 |
| 比较 | 按业务 ID 语义比较，不依赖字符串字典序 |

注意：

ID 的字符串格式不代表数据库必须使用 VARCHAR 存储。

数据库仍可以根据 DB-001～DB-012 的设计使用 BIGINT 等类型。

跨服务传输时统一序列化为字符串。

## 3.3 文件：identifiers.yaml

```yaml
components:
  schemas:
    Identifier:
      type: string
      minLength: 1
      maxLength: 20
      pattern: '^[1-9][0-9]*$'
      description: >
        Platform business identifier represented as a decimal string.
        Must not be serialized as a JSON number.

    NullableIdentifier:
      oneOf:
        - $ref: '#/components/schemas/Identifier'
        - type: 'null'
      description: Optional nullable business identifier.
```

## 3.4 使用约束

所有业务模块必须引用公共 Identifier。

例如：

```yaml
tenantId:
  $ref: './identifiers.yaml#/components/schemas/Identifier'

userId:
  $ref: './identifiers.yaml#/components/schemas/Identifier'

runId:
  $ref: './identifiers.yaml#/components/schemas/Identifier'
```

禁止在各业务 API 中自行定义不同的 ID 正则表达式。

---

# 4. 时间公共类型

## 4.1 设计原则

所有跨服务传输的时间统一采用 UTC 时间。

格式：

```text
YYYY-MM-DDTHH:mm:ss.sssZ
```

例如：

```json
{
  "createdAt": "2026-12-15T08:30:00.000Z",
  "updatedAt": "2026-12-15T09:30:00.000Z",
  "expiresAt": "2026-12-15T10:30:00.000Z"
}
```

## 4.2 时间字段约束

| 属性 | 规则 |
|---|---|
| JSON 类型 | string |
| 标准 | RFC 3339 |
| 时区 | 必须为 UTC |
| 时区标记 | 使用 `Z` |
| 精度 | 毫秒 |
| 本地时间 | 不允许直接传递 |
| Unix Timestamp | 不作为通用 API 时间格式 |

如果业务需要更高精度，应在具体契约中单独定义，不允许不同服务自行决定时间精度。

## 4.3 文件：timestamps.yaml

```yaml
components:
  schemas:
    UtcTimestamp:
      type: string
      format: date-time
      pattern: '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\.[0-9]{3}Z$'
      examples:
        - '2026-12-15T08:30:00.000Z'
      description: >
        UTC timestamp in RFC 3339 format with millisecond precision.
        Local time and non-UTC offsets are not accepted.

    NullableUtcTimestamp:
      oneOf:
        - $ref: '#/components/schemas/UtcTimestamp'
        - type: 'null'
```

## 4.4 时间字段使用规则

以下字段统一引用 `UtcTimestamp`：

- `createdAt`
- `updatedAt`
- `publishedAt`
- `startedAt`
- `completedAt`
- `occurredAt`
- `expiresAt`
- `deletedAt`
- `scheduledAt`

不同字段的业务含义由对应模块定义。

例如：

- `createdAt`：资源创建时间。
- `occurredAt`：事件实际发生时间。
- `completedAt`：任务完成时间。
- `expiresAt`：授权票据或租约失效时间。

不能因为时间格式相同，就认为时间字段具有相同的业务语义。

---

# 5. 金额公共类型

## 5.1 设计原则

涉及金额的字段必须使用 Decimal 字符串，禁止使用浮点数。

正确：

```json
{
  "amount": "12.500000",
  "currency": "USD"
}
```

错误：

```json
{
  "amount": 12.5
}
```

原因：

JSON Number 无法保证所有十进制金额在不同语言运行时之间具有完全一致的精度语义。

Java、Python、React 应使用适合金额的十进制处理方式。

## 5.2 金额结构

统一采用：

```json
{
  "amount": "12.500000",
  "currency": "USD"
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| amount | string | 十进制金额 |
| currency | string | ISO 4217 货币代码 |

约束：

- `amount` 不允许科学计数法。
- 不允许千位分隔符。
- 不允许货币符号混入金额字符串。
- 货币代码使用大写。
- 负数是否允许由具体业务决定。
- 精度和小数位上限由具体业务定义。
- 不能将 Token 数量、调用次数、耗时等计量数据误用金额 Schema。

## 5.3 文件：common.yaml

```yaml
components:
  schemas:
    CurrencyCode:
      type: string
      pattern: '^[A-Z]{3}$'
      minLength: 3
      maxLength: 3
      description: ISO 4217 currency code.

    DecimalAmount:
      type: string
      minLength: 1
      maxLength: 40
      pattern: '^-?(0|[1-9][0-9]*)(\.[0-9]+)?$'
      description: >
        Decimal amount represented as a string.
        Scientific notation, thousands separators and currency symbols
        are not allowed.

    Money:
      type: object
      additionalProperties: false
      required:
        - amount
        - currency
      properties:
        amount:
          $ref: '#/components/schemas/DecimalAmount'
        currency:
          $ref: '#/components/schemas/CurrencyCode'
```

## 5.4 金额使用范围

适用：

- 模型调用成本。
- Token 计费金额。
- 租户预算金额。
- 账单金额。
- 费用调整金额。
- 计费单价。

不适用：

- `inputTokens`
- `outputTokens`
- `totalTokens`
- `latencyMs`
- `requestCount`
- `retryCount`

这些字段应采用整数或专用计量类型。

---

# 6. Trace ID 公共类型

## 6.1 设计原则

所有 API 请求和跨服务调用必须能够关联追踪信息。

统一响应中包含：

```json
{
  "data": {},
  "traceId": "trace-123456"
}
```

`traceId` 用于业务排障和请求关联。

它不能替代 W3C Trace Context 中的 `traceparent`。

二者职责不同：

| 字段 | 用途 |
|---|---|
| traceId | API 响应和日志中的追踪标识 |
| traceparent | 分布式追踪上下文传播 |
| spanId | 单个调用片段的追踪标识 |

## 6.2 Schema

在 `common.yaml` 中定义：

```yaml
TraceId:
  type: string
  minLength: 1
  maxLength: 128
  pattern: '^[A-Za-z0-9._:-]+$'
  description: Request correlation identifier.
```

要求：

1. Java 接收公网请求时建立或接续追踪上下文。
2. Java 调用 Python 时传播追踪上下文。
3. Python 调用 Java 内部 API 时继续传播。
4. MQ 消息通过 `traceparent` 传播分布式追踪上下文。
5. API 响应返回 `traceId`。
6. 不得将用户输入的任意追踪字符串直接当作可信身份信息。

---

# 7. 统一成功响应

## 7.1 标准结构

所有正常返回业务数据的 API 使用：

```json
{
  "data": {},
  "traceId": "trace-123456"
}
```

结构：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| data | 任意合法 JSON 数据 | 是 | 业务响应主体 |
| traceId | string | 是 | 请求追踪 ID |

## 7.2 Schema 定义

文件：`contracts/openapi/common/schemas/common.yaml`

```yaml
components:
  schemas:
    TraceId:
      type: string
      minLength: 1
      maxLength: 128
      pattern: '^[A-Za-z0-9._:-]+$'

    CurrencyCode:
      type: string
      pattern: '^[A-Z]{3}$'

    DecimalAmount:
      type: string
      minLength: 1
      maxLength: 40
      pattern: '^-?(0|[1-9][0-9]*)(\.[0-9]+)?$'

    Money:
      type: object
      additionalProperties: false
      required:
        - amount
        - currency
      properties:
        amount:
          $ref: '#/components/schemas/DecimalAmount'
        currency:
          $ref: '#/components/schemas/CurrencyCode'

    SuccessEnvelope:
      type: object
      additionalProperties: false
      required:
        - data
        - traceId
      properties:
        data: {}
        traceId:
          $ref: '#/components/schemas/TraceId'
      description: Standard successful API response envelope.
```

说明：

`data: {}` 表示该位置允许任意合法 JSON Schema 实例。

具体 API 必须在自己的 OpenAPI Operation 中进一步约束 `data` 的实际类型。

例如：

```yaml
responses:
  '200':
    description: User retrieved successfully.
    content:
      application/json:
        schema:
          allOf:
            - $ref: '../common/schemas/common.yaml#/components/schemas/SuccessEnvelope'
            - type: object
              properties:
                data:
                  $ref: '#/components/schemas/User'
```

注意：

上面的示例是结构表达方式。正式生成 API 文件时，应验证 `allOf` 与引用组合后的 Schema 是否符合预期，并确保 `data` 的最终类型没有被宽泛定义削弱。

## 7.3 HTTP 状态码与响应体

| 状态码 | 是否返回业务响应体 | 说明 |
|---|---|---|
| 200 | 是 | 查询或更新成功 |
| 201 | 是 | 资源创建成功 |
| 202 | 是 | 异步任务已接受 |
| 204 | 否 | 操作成功，无响应体 |

特别约束：

`204 No Content` 不允许返回 JSON 响应体。

例如删除成功可以返回：

```http
HTTP/1.1 204 No Content
```

不能再附加：

```json
{
  "data": null,
  "traceId": "trace-123"
}
```

如果业务需要返回删除任务 ID，应使用 `200` 或 `202`，并定义相应响应结构。

---

# 8. 统一分页响应

## 8.1 分页响应结构

统一采用：

```json
{
  "data": {
    "items": [],
    "total": 120,
    "page": 1,
    "size": 20
  },
  "traceId": "trace-123456"
}
```

字段说明：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| items | array | 是 | 当前页数据 |
| total | integer | 是 | 符合查询条件的总记录数 |
| page | integer | 是 | 当前页码，从 1 开始 |
| size | integer | 是 | 每页请求数量 |

## 8.2 分页规则

| 项目 | 规则 |
|---|---|
| page 起始值 | 1 |
| size 最小值 | 1 |
| size 默认值 | 20 |
| size 最大值 | 100 |
| total | 非负整数 |
| items | 即使没有数据也返回空数组 |
| 排序 | 必须明确稳定排序规则 |

特别说明：

`total` 表示符合过滤条件的总记录数，不是当前页数量。

如果后续某些大规模查询改用游标分页，必须由具体 API 明确说明，不能把游标分页强行包装成 `page/size`。

## 8.3 文件：pagination.yaml

```yaml
components:
  schemas:
    PaginationRequest:
      type: object
      properties:
        page:
          type: integer
          minimum: 1
          default: 1
        size:
          type: integer
          minimum: 1
          maximum: 100
          default: 20

    PageMetadata:
      type: object
      additionalProperties: false
      required:
        - total
        - page
        - size
      properties:
        total:
          type: integer
          format: int64
          minimum: 0
        page:
          type: integer
          minimum: 1
        size:
          type: integer
          minimum: 1
          maximum: 100

    PaginatedData:
      type: object
      additionalProperties: false
      required:
        - items
        - total
        - page
        - size
      properties:
        items:
          type: array
          items: {}
        total:
          type: integer
          format: int64
          minimum: 0
        page:
          type: integer
          minimum: 1
        size:
          type: integer
          minimum: 1
          maximum: 100

    PaginatedResponse:
      type: object
      additionalProperties: false
      required:
        - data
        - traceId
      properties:
        data:
          $ref: '#/components/schemas/PaginatedData'
        traceId:
          type: string
          minLength: 1
          maxLength: 128
```

说明：

`PaginatedData.items.items` 使用通用 Schema 占位。

实际 API 必须通过 `allOf`、具体 Schema 或独立响应定义进一步约束数组元素类型。

分页接口必须声明稳定排序字段。仅使用非唯一字段排序时，需要增加唯一字段作为最终排序条件，避免翻页时出现重复或遗漏。

---

# 9. 统一错误响应

## 9.1 标准结构

统一采用：

```json
{
  "error": {
    "code": "VALIDATION_ERROR",
    "message": "Request validation failed.",
    "details": {
      "errors": [
        {
          "path": "/name",
          "code": "REQUIRED_FIELD",
          "message": "Name is required."
        }
      ]
    }
  },
  "traceId": "trace-123456"
}
```

字段说明：

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| error | object | 是 | 错误主体 |
| error.code | string | 是 | 稳定错误码 |
| error.message | string | 是 | 可读错误说明 |
| error.details | object | 否 | 扩展错误详情 |
| error.details.errors | array | 否 | 字段或结构校验错误 |
| traceId | string | 是 | 请求追踪 ID |

## 9.2 错误码要求

错误码必须满足：

1. 全局唯一。
2. 不随错误文案变化。
3. 不使用 HTTP 状态码替代业务错误码。
4. 不包含数据库内部错误信息。
5. 不包含 Provider Key。
6. 不返回完整 Provider 原始错误响应。
7. 不直接返回 SQL、堆栈和内部路径。

> **常量真源**：错误码的 `code`/`module`/`httpStatus`/`retryable`/`owner` 以
> `contracts/errors/error-catalog.yaml` 为唯一真源。本节只定义结构与要求，
> 不重复列出常量清单（避免双真源）。
>
> **命名规范**见 `DEC-API-001` §2.2：存量 22 个码已冻结不迁移；**新增码必须带
> 模块前缀**（`AUTH_`/`MODEL_`/`KB_`/`AGENT_`/`RUN_`/`APPROVAL_`/`FILE_`/
> `CONFIG_`/`COMMON_`/`EVAL_`/`TENANT_`/`SEC_`/`MEMBER_`），与 HTTP 语义强绑定的通用码（如 `UNAUTHORIZED`）
> 可标注 `generic: true` 后豁免。

## 9.3 文件：error.yaml

```yaml
components:
  schemas:
    ErrorFieldDetail:
      type: object
      additionalProperties: true
      required:
        - path
        - code
        - message
      properties:
        path:
          type: string
          description: JSON Pointer identifying the invalid field or structure.
          examples:
            - /name
            - /nodes/0/config/modelId
        code:
          type: string
          minLength: 1
          maxLength: 128
        message:
          type: string
          minLength: 1
          maxLength: 2000
        nodeId:
          type: string
        edgeId:
          type: string

    ErrorDetails:
      type: object
      additionalProperties: true
      properties:
        errors:
          type: array
          items:
            $ref: '#/components/schemas/ErrorFieldDetail'

    ErrorBody:
      type: object
      additionalProperties: false
      required:
        - code
        - message
      properties:
        code:
          type: string
          minLength: 1
          maxLength: 128
        message:
          type: string
          minLength: 1
          maxLength: 2000
        details:
          $ref: '#/components/schemas/ErrorDetails'

    ErrorResponse:
      type: object
      additionalProperties: false
      required:
        - error
        - traceId
      properties:
        error:
          $ref: '#/components/schemas/ErrorBody'
        traceId:
          type: string
          minLength: 1
          maxLength: 128
```

## 9.4 JSON Pointer 规则

校验错误路径使用 JSON Pointer。

示例：

| 字段 | path |
|---|---|
| 顶层 name | `/name` |
| 嵌套 modelId | `/config/modelId` |
| 数组第一个元素 | `/nodes/0` |
| 数组元素内字段 | `/nodes/0/config/modelId` |

路径中的特殊字符必须遵循 JSON Pointer 转义规则：

- `~` 转义为 `~0`。
- `/` 转义为 `~1`。

不得混用 Java 字段路径、Python 异常路径和 JSON Pointer。

---

# 10. 公共请求头契约

公共请求头由各 API 按实际操作引用，不要求每个 API 都携带全部请求头。

## 10.1 Idempotency-Key

适用操作：

- 创建 Run。
- 创建 Task。
- 创建需要避免重复执行的资源。
- 删除或其他具有外部副作用的操作。
- 审批消费。
- 其他明确要求幂等的写操作。

不要求普通 GET 请求携带。

### 文件：idempotency-key.yaml

```yaml
components:
  parameters:
    IdempotencyKey:
      name: Idempotency-Key
      in: header
      required: true
      description: >
        Client-generated key used to make supported write operations
        idempotent.
      schema:
        type: string
        minLength: 16
        maxLength: 128
        pattern: '^[A-Za-z0-9._:-]+$'
```

### 服务端幂等规则

幂等键作用域至少绑定：

```text
tenantId
userId
action
idempotencyKey
```

服务端还必须保存规范化请求内容的 Hash。

处理规则：

| 场景 | 结果 |
|---|---|
| 首次提交 | 执行业务操作 |
| 相同 Key + 相同请求 Hash | 返回原结果或原任务标识 |
| 相同 Key + 不同请求 Hash | 返回 409 |
| 原请求正在处理 | 返回可识别的处理中状态 |
| 外部副作用结果未知 | 进入 UNKNOWN 裁决流程 |

不能仅凭请求头相同就认定两个请求完全相同。

## 10.2 If-Match

适用操作：

- 修改具有版本控制的资源。
- 更新 Agent 或 Workflow 定义。
- 修改 Prompt。
- 修改 Model 配置。
- 发布需要校验父版本的资源。
- 其他需要防止并发覆盖的操作。

### 文件：if-match.yaml

```yaml
components:
  parameters:
    IfMatch:
      name: If-Match
      in: header
      required: true
      description: >
        Entity tag of the resource version that the client expects
        to update.
      schema:
        type: string
        minLength: 1
        maxLength: 256
      example: '"resource-version-12"'
```

### 服务端规则

| 场景 | HTTP 状态 |
|---|---|
| 缺少必需的 If-Match | 428 |
| If-Match 与当前版本不匹配 | 412 |
| 当前版本匹配 | 继续执行更新 |
| 资源不存在或无权访问 | 按统一资源隐藏策略返回 |

约束：

1. ETag 必须对应明确的资源版本。
2. 服务端必须原子校验版本并执行更新。
3. 不能先查询版本，再在不加锁或不带条件更新的情况下执行写操作。
4. 更新成功后必须返回新的 ETag，或在响应中提供可获取新版本的信息。

`If-Match` 与业务字段 `rowVersion` 的具体映射由对应 API 定义。

## 10.3 Last-Event-ID

适用操作：

- SSE 事件流续传。
- Run 执行过程重新连接。
- 浏览器断线恢复事件消费。

### 文件：last-event-id.yaml

```yaml
components:
  parameters:
    LastEventId:
      name: Last-Event-ID
      in: header
      required: false
      description: >
        Last event cursor received by the client. Used to resume
        a persisted SSE event stream.
      schema:
        type: string
        minLength: 1
        maxLength: 256
```

### 续传规则

1. SSE Event ID 必须对应持久化事件序号或可恢复的事件游标。
2. 事件必须先持久化，再向客户端推送。
3. Java 负责公网 SSE 代理。
4. Java 不得擅自重新分配 Python 事件的原始顺序标识。
5. 重放可能出现重复事件，客户端必须支持去重。
6. 已过期游标返回 410。
7. 不合法或超前的游标按既定契约返回 422。
8. 权限撤销后不得继续推送受保护事件。

注意：

`Last-Event-ID` 是 HTTP 请求头，不是业务事件中的 `eventSeq` 字段。具体编码方式由 API-008 和 API-011 进一步定义。

---

# 11. 公共响应与 HTTP 状态码映射

## 11.1 标准映射

| HTTP 状态 | 响应类型 | 说明 |
|---|---|---|
| 200 | SuccessEnvelope | 普通成功 |
| 201 | SuccessEnvelope | 创建成功 |
| 202 | SuccessEnvelope | 异步任务已接受 |
| 204 | 无响应体 | 成功但无返回内容 |
| 400 | ErrorResponse | 请求格式错误 |
| 401 | ErrorResponse | 未认证 |
| 403 | ErrorResponse | 无操作权限 |
| 404 | ErrorResponse | 资源不存在或按策略隐藏 |
| 409 | ErrorResponse | 状态冲突或幂等冲突 |
| 412 | ErrorResponse | If-Match 版本冲突 |
| 422 | ErrorResponse | 请求结构或业务校验失败 |
| 428 | ErrorResponse | 缺少必要的 If-Match |
| 429 | ErrorResponse | 限流或预算限制 |
| 500 | ErrorResponse | 未预期内部错误 |
| 503 | ErrorResponse | 依赖服务不可用 |
| 504 | ErrorResponse | 执行截止时间超时 |

## 11.2 重要语义

HTTP 状态码只说明 HTTP 请求的处理结果类别。

它不代表所有业务副作用都已经发生或一定没有发生。

尤其是：

- 504 不代表下游操作没有成功。
- 503 不代表请求可以无条件重放。
- 500 不代表数据库事务或外部调用一定没有提交。
- UNKNOWN 不代表零计量，也不代表执行失败。

需要结合幂等键、执行状态、外部业务键和对账记录判断。

---

# 12. 安全与数据暴露规则

公共 Schema 不能因为字段定义方便，就把敏感信息暴露给调用方。

统一遵循：

| 数据 | 是否允许出现在公共响应 | 规则 |
|---|---|---|
| Provider API Key | 否 | 不返回明文 |
| 永久访问 Token | 否 | 不返回明文 |
| Delegation 私钥 | 否 | 不允许暴露 |
| 数据库连接密码 | 否 | 不允许暴露 |
| SQL 原始错误 | 否 | 转换为稳定错误码 |
| Provider 原始响应 | 默认否 | 经过脱敏和结构化处理 |
| 内部堆栈 | 否 | 仅内部日志使用 |
| traceId | 是 | 用于排障 |
| 脱敏后的资源标识 | 视 API 权限而定 | 遵循资源授权 |

敏感响应必须使用适当的缓存策略。

对于认证信息、授权信息、执行结果及其他敏感业务数据，按照 API 的安全级别设置：

```http
Cache-Control: no-store
```

不能因为统一响应结构中存在 `data`，就默认所有业务对象都可以直接返回。

---

# 13. 跨语言实现约束

## 13.1 Java Platform

Java 实现必须保证：

- ID 使用字符串 DTO 字段进行 JSON 序列化。
- 时间统一转换为 UTC。
- 金额使用 `BigDecimal`。
- 成功响应统一包装。
- 错误码来自统一注册表。
- If-Match 在服务端执行原子版本校验。
- Idempotency-Key 由服务端持久化管理。

## 13.2 Python AI Engine

Python 实现必须保证：

- 跨服务 ID 使用字符串。
- 时间使用带 UTC 时区的 datetime。
- 金额使用 `Decimal`。
- 内部 API 使用统一错误结构。
- 事件时间统一采用 UTC。
- 消息字段遵循公共 Schema。
- 不自行创造与 Java 不一致的公共类型。

## 13.3 React

React 实现必须保证：

- ID 始终以字符串保存。
- 不使用 `Number(id)` 转换业务 ID。
- 金额展示与计算使用十进制安全方案。
- 时间展示时可转换为用户本地时区，但请求仍传 UTC。
- 分页组件统一使用 page/size/total/items。
- 错误提示根据稳定错误码映射。
- 不将 `traceId` 当作业务资源 ID。

---

# 14. 公共 Schema 引用示例

后续业务 API 不应复制公共字段定义。

例如，用户详情 API：

```yaml
components:
  schemas:
    User:
      type: object
      additionalProperties: false
      required:
        - userId
        - username
        - createdAt
      properties:
        userId:
          $ref: '../../common/schemas/identifiers.yaml#/components/schemas/Identifier'
        username:
          type: string
        createdAt:
          $ref: '../../common/schemas/timestamps.yaml#/components/schemas/UtcTimestamp'
```

例如，分页用户响应：

```yaml
responses:
  '200':
    description: User list retrieved.
    content:
      application/json:
        schema:
          type: object
          required:
            - data
            - traceId
          properties:
            data:
              type: object
              required:
                - items
                - total
                - page
                - size
              properties:
                items:
                  type: array
                  items:
                    $ref: '#/components/schemas/User'
                total:
                  type: integer
                  format: int64
                  minimum: 0
                page:
                  type: integer
                  minimum: 1
                size:
                  type: integer
                  minimum: 1
                  maximum: 100
            traceId:
              $ref: '../../common/schemas/common.yaml#/components/schemas/TraceId'
```

正式 API 文件应将可复用响应结构进一步抽取，避免每个模块重复书写分页包装结构。

---

# 15. Schema 校验要求

本阶段完成文件创建后，至少执行以下校验。

## 15.1 结构校验

- [ ] YAML 语法合法。
- [ ] JSON Schema 语法合法。
- [ ] OpenAPI 引用路径正确。
- [ ] 所有 `$ref` 均可解析。
- [ ] 不存在循环引用导致的解析问题。
- [ ] 必填字段与示例一致。

## 15.2 类型校验

- [ ] ID 不能作为 JSON Number。
- [ ] 时间必须符合 UTC 格式。
- [ ] 金额不能使用浮点数。
- [ ] Currency Code 必须符合定义。
- [ ] 成功响应必须包含 data 和 traceId。
- [ ] 错误响应必须包含 error 和 traceId。
- [ ] 分页响应必须包含 items、total、page、size。
- [ ] 204 响应不能包含响应体。

## 15.3 语义校验

- [ ] GET 请求不能因为响应包装而产生副作用。
- [ ] 需要幂等的写操作必须定义 Idempotency-Key。
- [ ] 需要并发控制的写操作必须定义 If-Match。
- [ ] SSE 接口必须正确支持 Last-Event-ID。
- [ ] 错误码不能随错误文案变化。
- [ ] UNKNOWN 不允许被映射成普通失败并盲目重试。
- [ ] 敏感信息不能进入公共响应。

---

# 16. 与其他契约的依赖关系

| 后续契约 | 对 CONTRACT-002 的依赖 |
|---|---|
| CONTRACT-003 Delegation 与安全上下文契约 | Identifier、UtcTimestamp |
| CONTRACT-004 Manifest 与版本校验契约 | Identifier、UtcTimestamp、Hash 表达规则 |
| CONTRACT-005 Java 公网 OpenAPI | Identifier、UtcTimestamp、SuccessEnvelope、ErrorResponse、Pagination |
| CONTRACT-006 Java 内部 OpenAPI | Identifier、UtcTimestamp、ErrorResponse |
| CONTRACT-007 Python 内部 OpenAPI | Identifier、UtcTimestamp、ErrorResponse |
| CONTRACT-008 MQ Command 与 Event | Identifier、UtcTimestamp、TraceId |
| CONTRACT-009 SSE 事件契约 | Identifier、UtcTimestamp、TraceId、Last-Event-ID |
| CONTRACT-010 错误码注册表 | ErrorResponse |
| CONTRACT-011 幂等与并发控制契约 | Idempotency-Key、If-Match |

具体编号和最终创建顺序可在后续契约总台账中统一维护。

---

# 17. 待确认事项

| 编号 | 待确认事项 | 当前建议 | 影响 |
|---|---|---|---|
| C002-DEC-001 | OpenAPI 规范版本 | 采用 3.1.x | 全部 OpenAPI |
| C002-DEC-002 | JSON Schema 版本 | Draft 2020-12 | Schema 文件 |
| C002-DEC-003 | ID 最大长度 | 暂定 20 位 | 全部 ID |
| C002-DEC-004 | 时间精度 | 暂定毫秒 | 全部时间字段 |
| C002-DEC-005 | 分页最大 size | 暂定 100 | 分页 API |
| C002-DEC-006 | 金额精度 | 由计费业务定义 | Usage、Billing |
| C002-DEC-007 | Trace ID 生成与传播 | Java 统一入口并传播上下文 | 全链路追踪 |
| C002-DEC-008 | 幂等记录保留期限 | 结合 DB-011 与业务副作用确定 | 幂等机制 |
| C002-DEC-009 | ETag 编码形式 | 采用不透明版本标识 | 并发更新 |
| C002-DEC-010 | Last-Event-ID 编码形式 | 由 SSE 持久化事件模型确定 | SSE |

特别说明：

本文件给出的默认值是当前草案的建议，不应在未确认前被描述为已经冻结的项目决策。

---

# 18. 本文档完成标准

| 检查项 | 状态 |
|---|---|
| ID 公共类型定义 | 已定义草案 |
| 时间公共类型定义 | 已定义草案 |
| 金额公共类型定义 | 已定义草案 |
| Trace ID 定义 | 已定义草案 |
| 成功响应结构 | 已定义草案 |
| 分页响应结构 | 已定义草案 |
| 错误响应结构 | 已定义草案 |
| Idempotency-Key | 已定义草案 |
| If-Match | 已定义草案 |
| Last-Event-ID | 已定义草案 |
| 跨语言约束 | 已定义 |
| 自动化 Schema 校验 | 待执行 |
| 机器可读文件落盘 | 待执行 |
| 正式决策冻结 | 待确认 |

---

# 19. 下一阶段入口

公共基础 Schema 定义完成后，下一步进入：

**CONTRACT-003《Delegation 与授权上下文安全契约》**

重点定义：

1. Delegation Token 的完整字段。
2. Issuer、Audience、Subject 约束。
3. Tenant、User、Run 绑定。
4. Manifest Hash 绑定。
5. Actions 和 Resource Scopes。
6. Authorization Epoch。
7. `iat`、`exp` 和 `jti`。
8. 签名验证与密钥轮换要求。
9. 服务身份验证。
10. 动态授权复查要求。

必须继续遵循：

**Java 是身份和授权的唯一权威；Python 是执行方；Delegation 是短期授权委托，不是永久授权凭证。**

本文件只定义公共基础 Schema 与统一响应契约，不代表实际文件已落盘，也不代表 OpenAPI 自动化校验已经通过。