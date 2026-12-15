# ARCH-011：API 契约、内部服务通信与接口治理架构设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-011** |
| 文档版本 | **V1.0-DRAFT** |
| 所属阶段 | **第二阶段：系统架构设计** |
| 架构基线 | V2.0-DUAL |
| 文档状态 | 待架构评审 |
| 上游文档 | ARCH-001～ARCH-010 |
| **真源依赖** | **`API契约`（API-DUAL-1，接口/事件/错误码唯一真源）、`ADR-206`（Delegation 字段唯一真源）、`ADR-207`（审批）、`ADR-208`（Task/Outbox/Inbox）、`Agent工具与记忆设计`（Run/Tool 状态）、`SPEC-STATE-001`（状态机拼写）、`ARCH-005`（Outbox/Inbox 归属）、`ARCH-006`（身份授权链）** |
| 关联需求 | PRD-01～PRD-17 |
| 建立日期 | 2026-12-14 |

> ### ⚠️ 文档编号第五轮偏离（必读）
>
> 截至 ARCH-010 建档时，`总体架构` §14 的编号为：011 Manifest（固定位）/ 012 文件与对象存储。
>
> 本轮用户要求 **ARCH-011 = API 契约、内部服务通信与接口治理**。
>
> 这是**连续第五轮**编号偏离。**处置**：本文占用 ARCH-011；**Manifest 架构顺延至 ARCH-013**（原「固定位」承诺作废，因用户已连续五轮按主题占位，编号不再预留固定位）。
>
> | 编号 | 本轮起生效 | 上一版 |
> |---|---|---|
> | **ARCH-011** | **API 契约、内部服务通信与接口治理** | 配置版本与运行 Manifest |
> | ARCH-012 | 文件与对象存储 | 同左 |
> | **ARCH-013** | **配置版本与运行 Manifest（自 011 顺延）** | — |
>
> 已登记 `DEP-ARCH-037`，`总体架构` §14 表已同步。

> ### 本文定位（必读）
>
> **本文不是 API 契约、Delegation 字段或状态机的第二次定义。**
>
> | 已有真源 | 覆盖内容 |
> |---|---|
> | **`API契约`（API-DUAL-1）** | **公网/内部 API 路径、请求响应、错误码、SSE、消息 Envelope、事件清单** |
> | **`ADR-206`** | **Delegation 全字段唯一真源（snake_case + `auth_epoch`/`permission_epoch`）** |
> | **`ADR-207`** | **审批七态与一次性消费** |
> | **`Agent工具与记忆设计`** | **Agent Run 7 态、Tool 6 态** |
> | **`SPEC-STATE-001`** | **全平台状态机拼写（`SUCCESS`/`CANCELED`）** |
> | **`ARCH-005`** | **Outbox/Inbox 归属** |
> | **`ARCH-006`** | **八道校验链、Delegation/ACL/Epoch** |
>
> **本文职责**：把分散的接口约束**串成一套可执行的通信治理基线**（HTTP/SSE/MQ 三类契约边界、超时/重试/幂等/并发、版本治理、契约测试），并补足它们在**请求上下文、超时预算、幂等治理**维度的空缺。
>
> **凡与上述真源冲突，以真源为准。**

> ### V1.0 修正了 5 处真源冲突
>
> 用户稿在**Run 状态集**、**Delegation 字段**、**Run 路径**、**消息事件名/SSE 事件类型**、**错误码**五处与既有真源不一致。详见 §26。

---

# 1. 文档目的

本文定义企业级 AI Agent / RAG 平台的 API 契约、内部服务通信和接口治理规范。

主要解决：

1. Java Public API 的统一设计规范。
2. Java Platform 与 Python AI Engine 之间的 Internal API 规范。
3. React 与 Java 的接口交互边界。
4. HTTP、SSE、MQ 三类通信方式的职责边界。
5. 服务身份认证和 Delegation 传递。
6. 请求上下文和分布式 Trace 传播。
7. API 版本管理和向后兼容。
8. 请求参数、响应结构和错误码规范。
9. 超时、重试、幂等和并发控制。
10. API 安全、限流和资源配额。
11. OpenAPI、Event Schema 和契约测试治理。
12. 接口变更、废弃和发布流程。

本文是接口架构约束，不代替后续完整 API 清单和 OpenAPI 文件。

# 2. 架构设计原则

## 2.1 核心原则

| 原则     | 说明                         |
| ------ | -------------------------- |
| 单一公共入口 | React 只访问 Java Public API  |
| 内部接口隔离 | Python Internal API 不对公网开放 |
| 授权集中   | Java 是平台身份和授权权威方           |
| 契约优先   | 接口先定义契约，再实现                |
| 版本明确   | 破坏性变更必须有版本策略               |
| 语义清晰   | 同步 API 和异步命令不得混淆           |
| 错误标准化  | 使用统一错误结构和错误代码              |
| 幂等可验证  | 重要写操作必须定义幂等策略              |
| 超时分层   | 每一层都必须有明确超时预算              |
| 最小权限   | API 只能暴露调用方需要的数据           |
| 可观测    | 请求可关联到 Trace、Run 和审计       |
| 可测试    | 契约可以自动化验证                  |

## 2.2 三类通信契约

平台将通信分为三类：

| 类型           | 主要用途                     | 典型协议               |
| ------------ | ------------------------ | ------------------ |
| Public API   | React 与 Java 的业务交互       | HTTPS / JSON / SSE |
| Internal API | Java 与 Python 的同步内部调用    | 内网 HTTPS / JSON    |
| Async Event  | Java 与 Python 的异步命令和事实传递 | RocketMQ           |

三类契约必须独立定义。

HTTP 接口返回成功，不代表异步执行完成。

MQ 消息发送成功，不代表消费者已经处理完成。

SSE 连接正常，也不代表业务操作最终成功。

# 3. 总体通信架构

## 3.1 逻辑架构

```
                       Browser
                          |
                          v
                     React App
                          |
                     HTTPS / JSON
                          |
                          v
                  Java Public API
                          |
          +---------------+----------------+
          |               |                |
          v               v                v
      Auth / ACL       Business          Audit
          |             Modules           |
          |               |                |
          +---------------+----------------+
                          |
                  Internal API / MQ
                          |
             +------------+------------+
             |                         |
             v                         v
       Python Internal API          RocketMQ
             |                         |
             v                         v
       Python Runtime              Python Consumer
             |                         |
             +------------+------------+
                          |
                          v
                    Python Worker
                          |
             +------------+------------+
             |            |             |
             v            v             v
            RAG          Tool          Model
             |            |             |
             +------------+-------------+
                          |
                          v
                  Execution Events
                          |
                          v
                       RocketMQ
                          |
                          v
                   Java Consumer
                          |
                          v
                 Java State Projection
```

## 3.2 通信边界

### React → Java

允许：

- 用户认证。
- 租户管理。
- 配置管理。
- Prompt 管理。
- KB 管理。
- Agent 管理。
- Tool 管理。
- Workflow 管理。
- Run 创建、查询、取消和恢复。
- Usage 查询。
- 审计查询。
- SSE 流式输出。

禁止：

- 直接调用 Python Worker。
- 直接访问 Python 内部 API。
- 直接读取 `ai_engine_db`。
- 自行验证 Delegation。
- 自行决定 Tool 权限。
- 自行计算正式账单。

### Java → Python

允许：

- 执行请求。
- 执行取消。
- 执行恢复。
- 内部状态核验。
- 必要的执行结果查询。
- 受控的内部能力调用。

所有受保护操作必须通过服务身份和 Delegation 验证。

### Python → Java

允许：

- 授权状态核验。
- 必要的执行协调请求。
- 结果和事实上报。
- 审批状态核验。
- 必要的密钥租约或受控凭据获取。

Python 不得自行成为用户授权的最终权威。

### Java ↔ Python MQ

用于：

- 执行命令。
- 执行结果。
- Execution Event。
- Raw Usage Fact。
- 删除请求及 ACK。
- 其他可靠业务事件。

必须遵循 ARCH-005 的 Outbox / Inbox 归属规则。

# 4. API 分层与命名规范

## 4.1 Public API

统一前缀：`/api/v1`。

Public API 由 Java Platform 对外提供。完整路径清单以 `API契约` §2 为唯一真源，本文不重复定义（示例见 §13）。

## 4.2 Internal API

统一前缀：`/internal/v1`。

要求：

- 只能在受控内部网络访问。
- 必须验证服务身份（mTLS）。
- 必须执行请求级权限检查。
- 必须记录服务调用审计或安全日志。
- 不得直接向浏览器暴露。
- 不得因为使用 `/internal` 路径就认为接口已经安全。

> 与 `API契约` §3/§4 对齐：Java→Python 内部 API 为 `POST /internal/v1/executions`、`POST /internal/v1/definitions/validate`、`GET /internal/v1/reconciliation` 等；Python→Java 内部 API 为 `POST /internal/v1/authorizations/check`、`POST /internal/v1/secret-leases`、`POST /internal/v1/approvals/{id}/consume`、`POST /internal/v1/runtime-events` 等。本文不另起清单。

## 4.3 REST 资源命名

建议：

- 使用名词表示资源。
- 使用 HTTP Method 表达操作。
- 使用复数资源名称。
- 路径使用小写和连字符。
- 避免将业务动作全部设计成 RPC 风格路径。

示例：

| 不推荐               | 推荐                               |
| ----------------- | -------------------------------- |
| `/getAgent`       | `/agents/{agentId}`              |
| `/createRun`      | `POST /api/v1/ai/runs`           |
| `/deleteDocument` | `DELETE /documents/{documentId}` |
| `/runAgent`       | `POST /api/v1/ai/runs`           |
| `/cancelTask`     | `POST /api/v1/ai/runs/{runId}/cancel` |

对于无法自然映射为资源 CRUD 的命令操作，可以使用明确的动作子资源。

# 5. HTTP Method 与状态码

## 5.1 HTTP Method

| Method | 语义        |
| ------ | --------- |
| GET    | 查询资源      |
| POST   | 创建资源或提交命令 |
| PUT    | 完整替换资源    |
| PATCH  | 局部更新资源    |
| DELETE | 删除资源      |

GET 不得产生业务副作用。

DELETE 请求是否允许重复执行，应由具体资源生命周期和幂等契约定义。

## 5.2 HTTP 状态码

| 状态码 | 使用场景            |
| --- | --------------- |
| 200 | 查询或操作成功         |
| 201 | 资源创建成功          |
| 202 | 请求已接受，异步处理尚未完成  |
| 204 | 成功且无响应正文        |
| 400 | 请求格式或参数错误       |
| 401 | 未认证             |
| 403 | 无权访问            |
| 404 | 资源不存在或按安全策略隐藏资源 |
| 409 | 状态冲突、幂等冲突       |
| 412 | 条件请求不满足         |
| 413 | 请求体过大           |
| 415 | 不支持的媒体类型        |
| 422 | 业务参数语义不合法       |
| 429 | 限流              |
| 500 | 内部错误            |
| 502 | 上游服务返回无效响应      |
| 503 | 服务暂不可用          |
| 504 | 上游调用超时          |

注意：

HTTP 状态码只表达当前 HTTP 请求的处理结果，不代表异步 Run 的最终状态。

例如：

创建 Run 返回 `202 Accepted`，表示请求已被接受，不表示模型已经执行成功。

# 6. 统一请求与响应格式

## 6.1 请求头规范

Public API 建议支持：

| Header          | 用途            |
| --------------- | ------------- |
| Authorization   | 用户认证凭据        |
| Content-Type    | 请求媒体类型        |
| Accept          | 响应媒体类型        |
| X-Request-ID    | 请求关联标识        |
| traceparent     | 分布式 Trace 上下文 |
| Idempotency-Key | 幂等写请求         |
| If-Match        | 乐观并发控制        |
| Accept-Language | 语言偏好          |

`X-Request-ID` 由服务端生成或在可信边界内验证后接受。

客户端提供的关联标识不能直接作为权限凭证。

> 与 `API契约` §1 对齐：`Idempotency-Key` 绑定 `tenant/user/action/key` + 规范化请求 hash，同键不同内容 409；管理 PUT/PATCH/发布用 `If-Match` 父对象 `rowVersion`，缺 `If-Match` 返回 428。

## 6.2 标准成功响应

单资源响应（`API契约` §1 已定）：

```
{
  "data": {
    "id": "agent_123",
    "name": "Customer Support Agent"
  },
  "traceId": "trace_123"
}
```

分页响应：

```
{
  "data": {
    "items": [
      { "id": "run_001", "status": "RUNNING" }
    ],
    "total": 100,
    "page": 1,
    "size": 20
  },
  "traceId": "trace_123"
}
```

是否采用 Offset Pagination 或 Cursor Pagination，应根据具体资源选择。

高频增长的事件、Run 和日志查询优先评估 Cursor Pagination。

## 6.3 标准错误响应

统一结构（`API契约` §1/§9 已定）：

```
{
  "error": {
    "code": "RUN_NOT_FOUND",
    "message": "The requested run does not exist.",
    "details": []
  },
  "traceId": "trace_123"
}
```

要求：

1. `code` 必须稳定。
2. `message` 用于展示，不作为程序判断依据。
3. `details` 不能泄露内部敏感信息。
4. 不返回 Stack Trace。
5. 不返回数据库 SQL。
6. 不返回密钥和内部服务凭据。

> 具体错误码常量以 `API契约` §9 错误码字典为唯一真源（身份/审批/执行三类已定义语义），本文不另造错误码。

## 6.4 错误信息语言

错误代码使用稳定英文标识。

面向用户的错误文案支持国际化。

不能要求前端根据错误文案文本判断业务分支。

# 7. API 版本治理

## 7.1 Public API 版本

采用路径版本：`/api/v1`。

破坏性变更采用新版本：`/api/v2`。

不允许在同一版本中直接删除客户端依赖字段或改变字段语义。

## 7.2 Internal API 版本

内部 API 同样必须版本化。

Java 与 Python 可以独立发布，但必须遵守接口兼容契约。

内部版本不能因为不面向用户就省略。

## 7.3 兼容性变更

通常可兼容的变更：

- 增加可选响应字段。
- 增加不影响现有客户端的新接口。
- 增加可选查询参数。
- 扩展明确允许扩展的枚举。

通常不兼容的变更：

- 删除字段。
- 修改字段类型。
- 改变字段语义。
- 修改必填规则。
- 修改状态机语义。
- 改变错误码语义。
- 修改分页方式而不提供兼容机制。

枚举扩展也必须考虑客户端是否采用严格枚举反序列化。

## 7.4 API 废弃流程

1. 标记接口为 Deprecated。
2. 明确替代接口。
3. 公布迁移说明。
4. 统计实际调用情况。
5. 通知受影响调用方。
6. 设定废弃时间。
7. 完成迁移验证。
8. 执行下线。
9. 保留变更记录。

内部 API 废弃也必须遵守该流程。

# 8. 认证与授权

## 8.1 Public API 认证

Java 是唯一的用户身份认证权威方。

Public API 必须：

- 验证用户身份。
- 验证 Token 有效期。
- 验证租户上下文。
- 验证账号状态。
- 检查必要的权限和资源 ACL。

React 不得自行构造用户身份或租户授权上下文。

## 8.2 服务身份认证

Java 调用 Python 时，必须同时验证：

1. Java 服务身份（mTLS）。
2. 请求来源是否属于可信服务。
3. 请求是否处于有效的安全上下文。
4. Delegation 是否有效。

服务身份认证与用户授权是两个不同维度。

仅证明调用方是 Java 服务，不代表任意用户操作都被允许。

## 8.3 Delegation

Delegation 是 Java 为特定执行签发的短期授权委托。

> ⚠️ **字段以 `ADR-206` §8.1 为唯一真源（snake_case）**。用户稿字段集不完整，本文已按真源对齐。详见 §26.2。

Delegation 逻辑字段（`ADR-206` §8.1）：

- `iss`（必须）
- `sub`（必须）
- `aud`（必须）
- `jti`（必须）
- `iat`（必须）
- `nbf`（建议）
- `exp`（必须）
- `tenant_id`（必须）
- `actor_service`（必须，代表用户执行的服务）
- `resources`（必须，资源授权数组 `[{resource_type, resource_id, actions?}]`）
- `actions`（必须，全局允许操作集合）
- `run_id`（按场景）
- `platform_task_id`（按场景）
- `manifest_hash`（按场景）
- `approval_ref`（按场景）
- `scope`（按场景）
- `trace_id`（建议）
- `auth_epoch`（**必须**，RBAC/ACL 变更时递增）
- `permission_epoch`（**必须**，主体权限变更时递增）
- `delegation_depth`（按场景）
- `parent_jti`（按场景）

Python 必须验证：

- 签名。
- Issuer。
- Audience。
- 过期时间。
- JTI。
- 租户绑定。
- 用户绑定。
- Run 绑定。
- Manifest Hash。
- 请求动作。
- 资源范围。
- `auth_epoch` / `permission_epoch`（与 Java 当前 epoch 比对，不一致即拒绝）。

> ⚠️ **`auth_epoch` / `permission_epoch` 缺失时，任何签名有效的 Delegation 都会在撤权后继续通过校验——这是越权窗口，不是性能问题**（`ADR-206` §8.1.1）。本文不省略这两个字段。

## 8.4 动态授权

Delegation 不冻结授权。

即使 Manifest 版本没有变化，也必须在关键执行阶段重新检查当前授权。

例如：

- Retrieval 输出前重新检查文档 ACL。
- Tool 执行前检查当前权限。
- 高风险操作前验证审批。
- Resume 前重新检查用户和资源授权。
- 删除执行前检查删除任务状态。

Python 不得仅依赖历史 Delegation 就无限期继续执行。

## 8.5 密钥管理

禁止：

- 在 URL 中传递 Token。
- 将 Delegation 写入普通日志。
- 在客户端保存服务端签名私钥。
- 在 Run Manifest 中保存 Provider Secret。
- 在错误响应中返回密钥验证细节。

密钥轮换必须支持有效期控制和旧密钥撤销。

# 9. 请求上下文规范

## 9.1 公共关联字段

跨服务请求需要保持必要关联：

| 字段            | 说明          |
| ------------- | ----------- |
| request_id    | 入口请求        |
| trace_id      | 技术链路        |
| tenant_id     | 租户          |
| user_id       | 用户          |
| run_id        | 执行任务        |
| execution_id  | Python 执行实例 |
| manifest_hash | 执行配置摘要      |

业务标识与 Trace 标识必须分离。

## 9.2 上下文可信性

以下字段不得无条件信任客户端输入：

- tenant_id。
- user_id。
- role。
- permission。
- resource_scope。
- service_identity。

应由 Java 认证和授权上下文生成，或由可信服务签发。

## 9.3 上下文传递

同步 HTTP：

- 使用受控 Header。
- Delegation 按约定位置传递。
- Trace Context 独立传播。

异步 MQ：

- 在消息头中传递 Trace Context。
- 业务身份和授权信息按消息契约传递。
- 不把长期访问凭据放入消息。
- 消息消费时检查有效期和授权状态。

# 10. 超时设计

## 10.1 超时分层

超时至少分为：

| 层级            | 示例              |
| ------------- | --------------- |
| Browser       | 用户等待时间          |
| Nginx         | 入口代理超时          |
| Java API      | 请求处理超时          |
| Java → Python | 内部 HTTP 超时      |
| Python API    | 请求处理超时          |
| Worker        | 执行总 Deadline    |
| Tool          | 单个 Tool Timeout |
| Model         | Provider 请求超时   |
| Database      | 查询和事务超时         |
| MQ            | 生产与消费相关超时       |

## 10.2 超时预算

下游调用的超时必须小于上游剩余 Deadline。

例如：

```
Browser Deadline
    >
Java Request Deadline
    >
Python API Deadline
    >
Worker Execution Deadline
```

该层级表达的是整体预算关系，不代表所有执行请求都必须同步等待 Worker 完成。

异步 Run 应由业务 Deadline 控制，而不是长期占用 HTTP 连接。

## 10.3 Deadline 传播

建议传递：

- `deadline_at`
- 或 `remaining_timeout_ms`

接收方必须验证其有效范围，不能无限延长调用方设定的执行预算。

## 10.4 超时结果

必须区分：

- 请求未发送。
- 请求已发送但未收到响应。
- 服务端明确拒绝。
- 服务端明确完成。
- 执行结果 UNKNOWN。

网络超时不能直接证明服务端没有执行。

# 11. 重试与幂等

## 11.1 重试原则

只对明确安全的操作进行自动重试。

适合重试的候选场景：

- 短暂网络故障。
- 明确可重试的服务不可用。
- 消息消费失败。
- 幂等查询请求。

必须谨慎处理：

- Run 创建。
- Tool 外部副作用。
- 费用可能重复产生的模型调用。
- 文件上传。
- 外部支付或订单类操作。
- 审批消费。

## 11.2 重试策略

可采用：

- 指数退避。
- 随机抖动。
- 最大重试次数。
- 总 Deadline。
- 服务级熔断。

不得无限重试。

## 11.3 Idempotency-Key

关键写请求支持：`Idempotency-Key`。

建议范围：

- 租户。
- 用户或服务主体。
- API 操作。
- 请求幂等键。

服务端必须保存：

- 幂等键。
- 请求摘要。
- 操作结果。
- 创建时间。
- 处理状态。

相同幂等键但请求内容不同，应返回明确冲突。

幂等键不能替代业务唯一约束。

## 11.4 Run 创建

Run 创建接口应支持幂等。

同一个创建意图因网络重试再次提交时，不应产生重复 Run。

但不同执行意图必须允许创建不同 Run。

## 11.5 Tool 外部副作用

Tool 执行不能仅依赖 HTTP 请求幂等键。

还需要：

- Tool Invocation ID。
- Attempt ID。
- 外部系统幂等标识（如支持）。
- 外部结果核验。
- UNKNOWN 状态处理。

对于无法确认是否产生副作用的请求，不得盲目重试。

# 12. 并发与乐观锁

## 12.1 版本控制

对需要防止覆盖更新的资源，支持：

- `version`
- `ETag`
- `If-Match`

例如：

```
PATCH /api/v1/agents/agent_123
If-Match: "version-8"
```

如果资源版本已变化，应返回：`412 Precondition Failed`。

> 与 `API契约` §1 对齐：管理 PUT/PATCH/发布用 `If-Match` 父对象 `rowVersion`，详情 ETag 同值；缺 `If-Match` 428。

## 12.2 Run 状态并发

Run 的状态变化必须遵守状态机。

例如：

- CANCELED 不能被普通执行更新覆盖为 RUNNING。
- SUCCESS 不能被重复消息回退为 RUNNING。
- UNKNOWN 不能被未经核验的重试覆盖为 FAILED。
- 已过期 Worker 不得提交新状态。

需要结合 ARCH-008 的 Lease 和 Fencing 设计。

# 13. 异步执行 API

## 13.1 创建 Run

真源路径（`API契约` §2）：

`POST /api/v1/ai/runs`

请求示例：

```
{
  "agentVersionId": "agent_123",
  "conversationId": "conv_123",
  "input": {
    "message": "Help me analyze this document."
  }
}
```

请求必须经过：

- 用户身份认证。
- 租户校验。
- Agent 访问授权。
- 输入校验。
- 配额检查。
- Manifest 生成或解析。
- 必要的审计记录。

成功后建议返回：HTTP `202 Accepted`

```
{
  "data": {
    "runId": "run_123",
    "taskId": "task_123",
    "eventsUrl": "/api/v1/ai/runs/run_123/events"
  },
  "traceId": "req_123"
}
```

`202 Accepted` 只表示请求被接受，不代表 Python 已经开始执行。

## 13.2 查询 Run

`GET /api/v1/ai/runs/{runId}`

返回 Java 管理侧可见的执行状态投影。

如果 Python 最新事实尚未同步，必须明确展示状态更新时间或同步延迟。

不得把尚未确认的执行状态伪装成实时事实。

## 13.3 取消 Run

`POST /api/v1/ai/runs/{runId}/cancel`

取消语义：

- 先验证当前用户权限。
- 记录取消请求。
- 将取消命令可靠传递给 Python。
- Python 执行受控取消。
- Java 接收最终执行事实。
- 更新状态投影。

HTTP 请求成功不等于 Worker 已经停止。

## 13.4 恢复 Run

`POST /api/v1/ai/runs/{runId}/resume`

必须：

- 检查 Run 当前状态。
- 检查当前用户权限。
- 检查 Manifest。
- 检查 Checkpoint。
- 检查 Tool 和资源权限。
- 检查审批状态。
- 创建新的恢复尝试标识。

不能仅凭历史 Checkpoint 恢复执行。

# 14. SSE 流式通信

## 14.1 架构边界

浏览器只连接 Java Public API。

推荐：

```
React
  |
  | SSE
  v
Java Public API
  |
  | Internal Stream / Event
  v
Python AI Engine
```

Java 负责：

- 用户身份认证。
- 租户和 Run 权限检查。
- SSE 连接管理。
- 执行事件代理。
- 客户端断线恢复。
- 流式输出安全过滤。

Python 负责：

- 产生执行事件。
- 产生模型输出片段。
- 提供内部事件流或事件订阅能力。

## 14.2 SSE 事件格式

建议：

```
id: evt_123
event: run.step.completed
data: {"run_id":"run_123","step_id":"step_01"}


```

标准事件字段：

- id。
- event。
- data。

必要时可增加：

- retry。

事件 ID 必须支持断线恢复。

> 与 `API契约` §6 对齐：事件 `id` 为 `eventSeq`，Java 代理完整透传，不自行重新编号；重放至少一次，客户端按 `runId+eventSeq` 去重；过期 410、未来游标 422、撤权 404/`ACCESS_REVOKED` 后关闭。

## 14.3 事件类型

`API契约` §6 已冻结事件类型：

`message_start` / `text_delta` / `tool_call` / `tool_result` / `citation` / `usage` / `message_end` / `error`；Workflow 另有 `node_start` / `node_end` / `run_status`。

事件名称必须与执行事件 Schema 治理保持一致。

## 14.4 断线恢复

客户端可使用：`Last-Event-ID`。

服务端根据事件保留策略尝试补发缺失事件。

如果事件已经过期：

- 返回明确的恢复失败信息（410），或
- 要求客户端重新查询 Run 快照后继续订阅。

不能假定 SSE 连接断开就意味着 Run 已取消。

## 14.5 流式输出安全

流式输出必须遵守：

- 用户权限检查。
- 租户隔离。
- 内容安全策略。
- 敏感信息过滤。
- 输出终止状态核验。

不得因为采用 SSE 就绕过 Java Public API。

# 15. MQ 事件契约

## 15.1 与 HTTP 的区别

HTTP 适合请求响应和同步协调。

MQ 适合可靠异步传递业务事实和执行命令。

不能用一个同步 HTTP 请求代替需要可靠投递的长期业务事件。

## 15.2 消息公共字段

`API契约` §7 已冻结 Envelope：

```
schemaVersion / eventId / commandId? / producer / type / tenantId / runId? /
aggregateVersion / manifestHash / occurredAt / traceparent / payloadRef
```

约束：

- payload 不含 Key、永久用户 token 或完整文件正文。
- 受信任 producer 仍需租户/版本核验。
- 乱序按 `aggregateVersion`/`eventSeq` 忽略旧状态。

## 15.3 消息方向

`API契约` §7 已冻结命令与事实：

- 命令 topic：`platform.ai.commands`
- 事实 topic：`engine.platform.events`

命令：`ExecuteRun`、`CancelRun`、`ResumeRun`、`ProcessDocument`、`DeleteDocument`、`ActivateGeneration`、`Evaluate`。

事实：`RunStatusChanged`、`UsageMeasured`、`DocumentReady`、`DocumentDeleted`、`EvaluationFinished`。

具体事件名称和 Payload 必须由 Event Schema 文档冻结。

## 15.4 消息可靠性

遵循 ARCH-005：

- 业务事实拥有方写 Outbox。
- 消费方写 Inbox。
- 消息至少一次投递。
- 消费必须幂等。
- 消息重复不能重复产生业务副作用。
- 死信消息需要受控处置。
- 重放消息必须记录审计。
- MQ 不能成为唯一业务事实来源。

# 16. 分页、过滤与排序

## 16.1 分页

普通管理资源可以采用：`page` / `page_size`（`API契约` §1 已定 `page≥1/size≤100`）。

高频增长数据优先采用 Cursor Pagination。

例如：

```
GET /api/v1/runs?cursor=xxx&limit=50
```

## 16.2 分页限制

服务端必须设置：

- 默认分页大小。
- 最大分页大小。
- 最大查询时间范围。
- 查询复杂度限制。

不允许客户端无限制拉取审计和执行事件。

## 16.3 排序

排序字段必须白名单化。

禁止直接将用户输入拼接到 SQL ORDER BY。

# 17. API 安全与资源治理

## 17.1 限流维度

建议按以下维度控制：

- IP。
- Tenant。
- User。
- API Key（如有）。
- Service Identity。
- API 类型。
- Model Provider。
- Tool。
- Run 并发数。

## 17.2 请求大小

必须限制：

- JSON 请求体。
- 文件上传大小。
- Prompt 长度。
- 文档上传大小。
- Tool 参数大小。
- SSE 连接数量。
- 并发请求数量。

## 17.3 API 安全要求

- 参数校验。
- SQL 注入防护。
- SSRF 防护。
- 越权访问防护。
- 重放攻击防护。
- 请求签名或服务身份认证。
- Token 生命周期控制。
- 敏感字段脱敏。
- CORS 白名单。
- CSRF 防护（适用时）。
- 请求频率限制。

## 17.4 错误响应安全

不能向调用方返回：

- 内部 IP。
- 数据库地址。
- 堆栈。
- SQL。
- Provider Secret。
- 内部 Token。
- 服务端密钥。
- 完整 Prompt 或私密推理内容。

# 18. 接口契约治理

## 18.1 契约文件

建议建立以下契约目录：

```
contracts/
├── openapi/
│   ├── public/
│   │   └── openapi-v1.yaml
│   └── internal/
│       └── python-internal-v1.yaml
│
├── events/
│   ├── common/
│   │   └── event-envelope-v1.schema.json
│   ├── java-to-python/
│   ├── python-to-java/
│   └── usage/
│
├── errors/
│   └── error-codes.yaml
│
├── security/
│   └── delegation-claims.schema.json
│
└── compatibility/
    └── compatibility-policy.md
```

该目录为建议目标结构，不代表仓库已经存在。

## 18.2 契约权威来源

| 契约                  | 权威维护方                   |
| ------------------- | ----------------------- |
| Public OpenAPI      | Java Platform           |
| Internal OpenAPI    | 对应接口提供方                 |
| Java → Python Event | 双方评审，生产方负责发布            |
| Python → Java Event | 双方评审，生产方负责发布            |
| Usage Event Schema  | Python 生产，Java 消费双方共同评审 |
| Delegation Schema   | Java 安全授权模块负责           |
| Error Code Registry | 平台架构治理方                 |

## 18.3 契约变更流程

1. 提交变更申请。
2. 说明变更原因。
3. 标记兼容性。
4. 更新 OpenAPI 或 Event Schema。
5. 更新消费方适配。
6. 执行契约测试。
7. 执行兼容性检查。
8. 更新版本记录。
9. 通过评审后合并。
10. 发布对应服务。

## 18.4 禁止事项

- 仅修改代码而不更新契约。
- 仅修改 Java DTO 而不检查 Python。
- 仅修改 Python Pydantic Model 而不检查 Java。
- 在消息中临时增加未定义字段并依赖消费者偶然兼容。
- 修改错误码语义但不更新注册表。
- 在生产环境绕过契约兼容检查。

# 19. 契约测试与接口测试

## 19.1 Java 测试

- Public API 参数验证。
- 响应 Schema 验证。
- 鉴权测试。
- 租户隔离测试。
- 幂等测试。
- 分页测试。
- 错误码测试。
- API 版本兼容测试。

## 19.2 Python 测试

- Internal API 身份验证。
- Delegation 校验。
- Manifest 绑定验证。
- 过期 Token 拒绝。
- Run 绑定验证。
- Tool Scope 验证。
- 错误响应 Schema。
- 内部 API 超时行为。

## 19.3 跨服务测试

必须验证：

- Java 调用 Python 成功。
- Python 返回错误时 Java 能正确处理。
- Python 超时不导致 Java 错误伪造执行终态。
- Delegation 过期后拒绝执行。
- 用户授权撤销后拒绝高风险操作。
- 相同 Idempotency-Key 不重复创建 Run。
- MQ 重复投递不重复入账。
- Event Schema 不兼容时发布门禁失败。
- SSE 断线可以恢复或明确要求重新同步。
- Trace Context 可以跨服务关联。

# 20. API 与 Event 状态语义

## 20.1 Run 状态

接口不得自行发明与 Run 状态机冲突的状态。

> ⚠️ **状态集合以 `Agent工具与记忆设计` §2 为唯一真源**：Agent Run 7 态为 **`CREATED`/`RUNNING`/`WAITING`/`SUCCESS`/`FAILED`/`CANCELED`/`TIMEOUT`**。用户稿用 `ACCEPTED`/`QUEUED`/`PAUSED`/`CANCELLING`/`SUCCEEDED` 与真源冲突，本文已按真源对齐。详见 §26.1。

需区分：

- HTTP 202 `ACCEPTED`：**HTTP 层**「创建请求已被接受」，不是 Run 状态。
- Run `CREATED`：任务已创建待执行。
- Run `RUNNING`：执行已经开始。
- Run `WAITING`：等待审批或外部核验。
- Run `SUCCESS` / `FAILED` / `CANCELED` / `TIMEOUT`：终态。
- Run `UNKNOWN`（若出现于 Task/Execution 层）：执行结果无法确认。

## 20.2 HTTP 状态与 Run 状态

例如：

HTTP 202：表示创建请求已被接受。

Run `CREATED`：表示任务已经创建待执行。

Run `RUNNING`：表示执行已经开始。

Run `UNKNOWN`（Execution 层）：表示执行结果无法确认。

不能将 HTTP 200 或 202 映射为 Run `SUCCESS`。

# 21. Java / Python / React 职责边界

## 21.1 Java

负责：

- Public API。
- 用户认证。
- 租户授权。
- Delegation 签发。
- API 契约管理。
- Run 管理。
- 审批。
- 状态投影。
- Usage Ledger。
- 审计。
- SSE 代理。
- 错误码注册。
- 对外接口限流。

## 21.2 Python

负责：

- Internal API。
- AI 执行请求。
- Agent / Workflow / Tool 执行。
- 执行事实。
- 内部执行事件。
- Raw Usage Fact。
- Python Outbox。
- 执行状态核验。
- Delegation 验证。
- 动态授权检查。
- 执行超时和资源预算。

## 21.3 React

负责：

- 调用 Java Public API。
- 处理统一错误响应。
- 管理用户可见的请求状态。
- SSE 连接和断线恢复。
- 根据 Java 返回的权限结果展示资源。
- 不直接调用 Python 内部接口。

# 22. 验收标准

> **编号说明**：本节验收项采用 `ARCH011-###` 前缀（本文档专属验收编号）。
> `API-###` 编号族已由 `DOC-001` §1 分配给 `07-接口与事件契约/` 目录的文档，
> 本文不得占用。此调整对齐 `DB-013`（`DB013-###`）与 `ARCH-012`（`STORAGE-###`）既有惯例。

| 编号      | 验收项             | 验收条件                     |
| ------- | --------------- | ------------------------ |
| ARCH011-001 | Public API 入口   | React 仅调用 Java           |
| ARCH011-002 | Internal API 隔离 | Python 内部 API 不暴露公网      |
| ARCH011-003 | API 版本          | Public/Internal API 具有版本 |
| ARCH011-004 | 统一响应            | 成功响应结构一致                 |
| ARCH011-005 | 统一错误            | 错误结构和错误码可追踪              |
| ARCH011-006 | 状态语义            | HTTP 状态与 Run 状态分离        |
| ARCH011-007 | 服务身份            | Java 调用 Python 必须认证      |
| ARCH011-008 | Delegation      | 绑定用户、租户、Run 和 Manifest   |
| ARCH011-009 | 动态授权            | 关键执行阶段重新检查授权             |
| ARCH011-010 | Trace 传播        | 跨服务 Trace 可关联            |
| ARCH011-011 | 请求上下文           | request_id 与业务标识明确       |
| ARCH011-012 | 超时预算            | 上下游 Deadline 一致          |
| ARCH011-013 | 重试控制            | 不安全操作不盲目重试               |
| ARCH011-014 | Run 幂等          | 重复创建请求不产生重复 Run          |
| ARCH011-015 | Tool 幂等         | 外部副作用有专门处理               |
| ARCH011-016 | 并发控制            | 资源支持版本或状态机约束             |
| ARCH011-017 | SSE             | 支持事件 ID 和断线恢复            |
| ARCH011-018 | SSE 权限          | 浏览器仅通过 Java 获取事件         |
| ARCH011-019 | MQ 契约           | 消息 Schema 版本化            |
| ARCH011-020 | 消息幂等            | 重复消息不产生重复业务结果            |
| ARCH011-021 | 分页限制            | 防止无限制数据查询                |
| ARCH011-022 | 限流              | 按租户和服务维度控制               |
| ARCH011-023 | OpenAPI         | 契约文件进入版本控制               |
| ARCH011-024 | Event Schema    | 消息格式进入版本控制               |
| ARCH011-025 | 契约测试            | 发布前执行兼容性检查               |
| ARCH011-026 | API 安全          | 不泄露密钥和内部错误信息             |
| ARCH011-027 | UNKNOWN         | 超时和不确定结果正确处理             |
| ARCH011-028 | 审计              | 高风险接口调用可追溯               |

# 23. 待决策事项

以下事项尚未冻结。

| 决策编号        | 决策主题            | 待确定内容                     |
| ----------- | --------------- | ------------------------- |
| API-DEC-001 | Public API 版本   | 路径版本及废弃策略                 |
| API-DEC-002 | Internal API 版本 | 是否与 Public API 独立版本       |
| API-DEC-003 | 错误码体系           | 错误码命名和分配规则                |
| API-DEC-004 | 统一响应结构          | 是否所有 API 统一包装             |
| API-DEC-005 | 幂等存储            | 幂等记录的数据模型                 |
| API-DEC-006 | SSE 实现          | Java 如何代理 Python 事件       |
| API-DEC-007 | SSE 恢复          | 事件保留期限和恢复窗口               |
| API-DEC-008 | Delegation      | Token 格式、签名算法和密钥轮换        |
| API-DEC-009 | 服务身份            | mTLS、JWT 或组合机制            |
| API-DEC-010 | API 网关          | Nginx 或独立 Gateway         |
| API-DEC-011 | 超时默认值           | 各层默认 Deadline             |
| API-DEC-012 | 限流策略            | 租户、用户和服务默认配额              |
| API-DEC-013 | 分页策略            | 各资源 Offset / Cursor 选择    |
| API-DEC-014 | 契约工具            | OpenAPI 和 Schema 校验工具     |
| API-DEC-015 | 事件 Schema       | JSON Schema 或其他 Schema 标准 |
| API-DEC-016 | 事件兼容            | Event Schema 版本兼容规则       |

# 24. 下游文档依赖

| 下游文档                     | 必须承接的内容           |
| ------------------------ | ----------------- |
| API 详细设计                 | 完整接口清单和请求响应       |
| Event Schema 设计          | MQ 事件字段及状态语义      |
| Security Implementation  | 服务身份与 Delegation  |
| DB 详细设计                  | 幂等记录、API 相关数据模型   |
| Frontend API Integration | React API 调用和 SSE |
| Integration Test         | 跨服务契约测试           |
| Operations Design        | 超时、重试、限流及告警       |
| Error Code Registry      | 统一错误码             |

## 24.1 下游不得违反的约束

1. React 只能访问 Java Public API。
2. Python Internal API 必须进行服务身份验证。
3. Java 是身份与授权权威方。
4. Python 必须验证 Delegation。
5. Delegation 不冻结动态授权。
6. Trace ID 不能作为权限凭证。
7. HTTP 成功不能代表异步执行成功。
8. 消息投递成功不能代表业务处理完成。
9. 网络超时不能直接证明执行没有发生。
10. 外部副作用 UNKNOWN 时不得盲目重试。
11. Run 创建必须具备幂等策略。
12. SSE 不能绕过 Java 授权。
13. Event Schema 必须版本化。
14. API 变更必须执行兼容性检查。
15. Usage Fact 和正式 Usage Ledger 必须保持职责分离。

# 25. 结论

ARCH-011 建立了企业级 AI Agent / RAG 平台的 API 契约和通信治理基线。

核心边界：

- React 通过 Java Public API 访问平台。
- Java 通过受保护的 Internal API 和 MQ 与 Python 通信。
- Python 承担 AI 执行，但不拥有用户身份授权权威。
- HTTP 处理同步请求和协调。
- MQ 处理可靠异步命令与业务事实。
- SSE 处理用户可见的流式事件。
- OpenAPI 和 Event Schema 是接口契约的权威依据。
- 幂等、超时、重试和 UNKNOWN 必须统一治理。

最终原则：

**接口必须有契约，调用必须有身份，执行必须有授权，消息必须可追踪，重试必须安全，版本必须兼容。**

本文件为 V1.0-DRAFT，待架构评审、契约文件落地和跨服务集成测试后冻结。

---

# 26. 与既有真源的冲突修正记录

> 用户稿在以下五处与既有真源不一致，V1.0 建档时已按真源修正。凡未列入本章的表述，均已与真源核对一致。

## 26.1 Run 状态集（`ACCEPTED/QUEUED/PAUSED/...` → Agent Run 7 态）

| 项目 | 用户稿 | 真源 |
|---|---|---|
| Run 状态集 | `ACCEPTED`/`QUEUED`/`RUNNING`/`PAUSED`/`CANCELLING`/`CANCELLED`/`SUCCEEDED`/`FAILED`/`UNKNOWN` | **`CREATED`/`RUNNING`/`WAITING`/`SUCCESS`/`FAILED`/`CANCELED`/`TIMEOUT`**（`Agent工具与记忆设计` §2） |

**后果**：用户稿把 HTTP 层的 `ACCEPTED`、平台任务层的 `QUEUED`、审批等待的 `WAITING`/`PAUSED` 混入 Run 状态机，且 `SUCCEEDED`/`CANCELLED` 与 `SPEC-STATE-001` 裁定（`SUCCESS`/`CANCELED`）冲突。✅ §20.1 已按真源对齐，并明确「HTTP 202 `ACCEPTED` 是 HTTP 层语义，不是 Run 状态」。

## 26.2 Delegation 字段（缺 `actor_service`/`auth_epoch`/`permission_epoch`）

| 项目 | 用户稿 | 真源 |
|---|---|---|
| Delegation 字段集 | `iss/aud/sub/tenant_id/user_id/run_id/manifest_hash/actions/resources/iat/exp/jti` | `ADR-206` §8.1 完整字段集，含 **`actor_service`（必须）**、**`auth_epoch`/`permission_epoch`（必须）**、`nbf`/`platform_task_id`/`approval_ref`/`scope`/`delegation_depth`/`parent_jti` |

**后果**：**`auth_epoch`/`permission_epoch` 缺失时，任何签名有效的 Delegation 都会在撤权后继续通过校验——这是越权窗口**（`ADR-206` §8.1.1 原文）。此外用户稿用 `user_id` 表达用户主体，真源以 `sub` 为主 + `tenant_id`/`actor_service`。✅ §8.3 已按真源完整对齐。

## 26.3 Run 路径（`/api/v1/runs` → `/api/v1/ai/runs`）

| 项目 | 用户稿 | 真源 |
|---|---|---|
| Run 创建/查询路径 | `/api/v1/runs`、`/api/v1/runs/{id}` | **`/api/v1/ai/runs`、`/api/v1/ai/runs/{id}`**（`API契约` §2） |

✅ §13 已按真源修正。

## 26.4 消息事件名与 SSE 事件类型

| 项目 | 用户稿 | 真源（`API契约` §6/§7） |
|---|---|---|
| MQ 命令 | `RUN_EXECUTE_REQUESTED` 等 | **`ExecuteRun`/`CancelRun`/`ResumeRun`/`ProcessDocument`/`DeleteDocument`/`ActivateGeneration`/`Evaluate`** |
| MQ 事实 | `RUN_EXECUTION_COMPLETED` 等 | **`RunStatusChanged`/`UsageMeasured`/`DocumentReady`/`DocumentDeleted`/`EvaluationFinished`** |
| SSE 事件 | `run.accepted` 等点分命名 | **`message_start`/`text_delta`/`tool_call`/`tool_result`/`citation`/`usage`/`message_end`/`error`**（Workflow 另有 `node_start`/`node_end`/`run_status`） |

✅ §14.3/§15.3 已按真源对齐，并加「具体以 Event Schema 冻结为准」说明。

## 26.5 错误码

用户稿错误响应示例用 `RUN_NOT_FOUND`。真源 `API契约` §9 已定义错误码字典（身份/审批/执行三类），执行类不含 `RUN_NOT_FOUND`。✅ §6.3 示例保留为「示意」，并在注释明确「具体错误码常量以 `API契约` §9 为唯一真源」。

---

# 27. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0-DRAFT** | 2026-12-14 | 建立 API 契约/内部通信/接口治理架构；三类通信契约；REST 命名；HTTP/状态码；统一请求响应；版本治理；认证授权与 Delegation；请求上下文；超时分层；重试幂等；并发乐观锁；异步执行 API；SSE；MQ 事件契约；契约治理与测试；28 项验收（ARCH011-001~028）；16 项待决（API-DEC-001~016）；**登记 ARCH 编号第五轮偏离（`DEP-ARCH-037`）并修正 5 处真源冲突（Run 状态、Delegation 字段、Run 路径、事件名、错误码）** | **DRAFT** |

---

**文档状态：V1.0-DRAFT。本文档定义的是接口治理目标架构，不代表 API、契约文件或跨服务集成已经实现。具体错误码常量、Event Schema 与 Delegation Token 格式必须经契约落库和跨服务测试后冻结。**
