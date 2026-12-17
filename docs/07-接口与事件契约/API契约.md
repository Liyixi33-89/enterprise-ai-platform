# API-DUAL-1：公网平台与内部AI执行契约

V2.0目标契约，未实现接口不得宣称可用。现有Python `/api/v1/ai/*` 原型与直连前端尚未迁移；本文件不声称兼容原型请求/响应。

## 1. 公共规则

- 公网只到Java `/api/v1/**`；Python内部 `/internal/v1/**`，两端健康探针按网络策略单独开放。
- ID十进制字符串/全局runId，UTC ISO时间，金额Decimal字符串+currency；配置带schemaVersion/versionId/hash。
- 单资源 `{data,traceId}`；分页 `{data:{items,total,page,size},traceId}`，page≥1/size≤100；204无body。
- 错误 `{error:{code,message,details:{errors?:[{path,code,message,nodeId?,edgeId?}]}},traceId}`，path为JSON Pointer，脱敏、不返回SQL/Key/原始Provider body。
- 401未认证、403无动作权限；越权资源404；409幂等/状态冲突；412版本冲突；缺If-Match428；422Schema/图校验；429预算；503依赖不可用；504deadline。
- 管理PUT/PATCH/发布用If-Match父对象rowVersion；详情ETag同值。创建运行/任务/删除/审批消费用Idempotency-Key绑定tenant/user/action/key+规范化请求hash，同键不同内容409。
- GET无副作用，不在URL放Prompt/message/Key/token。浏览器Bearer只内存；CORS精确白名单，敏感响应no-store；若改Cookie另评CSRF。

## 2. Java公网：配置/治理与运行入口

| Method | Path | 契约要点 |
|---|---|---|
| POST / GET | /api/v1/auth/login / /api/v1/auth/me | Java认证；me含tenant/user/roles/permissions/authEpoch/authorizationEpoch，不接收自报role |
| POST / GET / PUT | /api/v1/tenants、/users、/roles | 平台/企业权限分别校验，禁用提升授权epoch |
| POST | /api/v1/tenants/{tenantId}/invitations、/api/v1/invitations/{invitationId}/accept、/revoke、/api/v1/tenants/{tenantId}/members/{userId}/remove | 成员邀请/接受/撤销、成员移除；邀请绑定唯一租户 + 5 态状态机 + 令牌仅存 SHA-256 摘要（`DEC-DB-006`） |
| GET / PUT | /api/v1/resources/{type}/{id}/acl | 管理者可操作，同tenant，不能自授越权 |
| POST / GET / PUT | /api/v1/providers、/models | 管理配置/能力，返回maskedKey/hasKey，Key另受控提交/轮换 |
| POST | /api/v1/providers/{id}/test | Java授权→Python连接测试，按attempt计量 |
| POST / GET | /api/v1/prompts、/agents、/tools、/workflows | Java管理主对象，Tool含审核/Schema/网络/风险 |
| POST / GET | /api/v1/{resource}/{id}/versions | 不可变草稿versionId/definitionHash，带If-Match父对象 |
| POST | /api/v1/{resource}/{id}/publish | versionId；Agent/Workflow先Pythonvalidate同hash回执，再CAS发布 |
| POST / GET | /api/v1/knowledge-bases、/knowledge-bases/{id}/documents | KB元数据/ACL，multipart上传→对象隔离→202documentVersionId/taskId |
| GET | /api/v1/documents/{id}、/content、/chunks | 状态投影；内容/chunk走Java鉴权代理原文/engine，无永久URL |
| POST / DELETE | /api/v1/documents/{id}/reindex、/api/v1/documents/{id} | 202任务，DELETING立即撤权，完成需Python ACK |
| POST | /api/v1/knowledge-bases/{id}/search | query/topK/filter/**mode(execute\|test)**，Java权限→Python，返回检索/evidence/timings/Context受限详情；test校验`retrieval:test` |
| GET | /api/v1/retrievals/{retrievalRunId} | 检索记录元数据；校验`retrieval:view_trace`+租户+运行归属 |
| GET | /api/v1/retrievals/{retrievalRunId}/trace | **分层裁剪**：traceMetadata(L1)/context(L2)/documents(L3)，服务端按授权填充字段，不接受客户端指定层级 |
| POST | /api/v1/ai/runs | agentVersionId/workflowVersionId（二选一）、conversationId?、input；202runId/taskId/eventsUrl |
| GET | /api/v1/ai/runs/{runId} | Java实时代理/核验engine状态与投影seq，输出受权限与脱敏 |
| GET | /api/v1/ai/runs/{runId}/events | SSE观察原run，Last-Event-ID；不创建/取消运行 |
| POST | /api/v1/ai/runs/{runId}/cancel、/resume | Java授权cancelRequested/恢复指令→202；UNKNOWN必须先裁决 |
| GET | /api/v1/tasks、/tasks/{id} | 平台排队/状态投影/attempt，明确projection延迟 |
| POST / GET | /api/v1/conversations、/conversations/{id}/messages | 用户私有元数据/消息代理，不能靠企业管理员菜单读他人私聊 |
| DELETE | /api/v1/conversations/{id} | 撤访问+Python正文/记忆清理ACK |
| POST / GET | /api/v1/evaluations、/usage/summary、/audit-logs | Java任务与报表、唯一账本/币种分组、脱敏审计 |
| POST | /api/v1/approvals/{approvalId}/decision | 审批人决策（APPROVE/REJECT），不接受模型自行批准；校验审批人权限，禁止重复决策 |

审批相关契约以 [ADR-207](../02-系统架构/ADR/ADR-207-Approval审批状态机与一次性消费设计.md) 为设计真源：状态机（`PENDING/APPROVED/REJECTED/EXPIRED/REVOKED/CONSUMED/CANCELED`）、决策与消费分离、绑定 `manifestHash`/`payloadHash`、一次性 CAS 消费与幂等键。最终路径与请求 Schema 待 API 契约冻结时确认，此处不作为已冻结接口。

resource只允许白名单prompts/agents/tools/workflows/models，动态路径不允许任意表名。debug先保存草稿版本再创建授权debug Run，不直接从浏览器传执行Key或临时权限。

## 3. Java→Python内部API

| Method | Path | 关键输入/响应 |
|---|---|---|
| POST | /internal/v1/definitions/validate | manifest/schemaVersion/hash，返回 **`validationStatus`(PASS\|FAIL\|INDETERMINATE) + `valid`(派生布尔) + `contentHash` + `errors`/`warnings` + engineProtocolVersion/receiptHash/expiry**；无模型/工具副作用。⚠️ **`validationStatus` 为三态真源，`valid` 仅为向后兼容派生**（`DEC-DB-001` 裁定三） |
| POST | /internal/v1/executions | commandId/runId/manifest/delegation，幂等创建或返回既有execution；202accepted |
| GET | /internal/v1/executions/{runId} | 实际status/checkpoint摘要/lastEventSeq/resultRef；资源授权 |
| GET | /internal/v1/executions/{runId}/events | 持久事件续传，Java代理不改eventId/type/payload语义 |
| POST | /internal/v1/executions/{runId}/cancel、/resume | commandId/授权/deadline，重复不重复恢复；结果不确定时WAITING |
| POST | /internal/v1/retrievals | query/KB/profile/generation/filter/授权上下文，返回真正证据/Context/阶段timings；**独立检索 executionId 为 NULL** |
| GET | /internal/v1/retrievals/{retrievalRunId} | 内部执行状态+Trace（合并）；校验Delegation |
| POST | /internal/v1/retrievals/{retrievalRunId}/verify | 引用补充核验；引用仅限本次 Evidence Map |
| POST | /internal/v1/providers/test | modelVersion/secretLeaseRef/限额；不接受任意BaseURL |
| GET | /internal/v1/reconciliation | 有界cursor/type/runId列表，返回event/usage/删除ACK等事实以补投影 |

长任务优先MQ提交命令；内部POST与MQ消费共用command去重，不构造第二条重跑路径。Python不开放配置发布/租户账本管理API。

## 4. Python→Java内部API

| Method | Path | 授权与绑定 |
|---|---|---|
| POST | /internal/v1/authorizations/check | run/tenant/user/action/resource/version/argsHash，返回allow/epoch/短期capability；不接受裸role |
| GET | /internal/v1/runs/{runId}/manifest | 固定版本hash/资源/deadline预算，不能获取“最新”替换 |
| POST | /internal/v1/secret-leases | provider/modelVersion/run/purpose；返回最小范围短期秘密或安全引用，响应no-store |
| POST | /internal/v1/approvals/{approvalId}/consume | run/toolVersion/user/action/argsHash/nonce；CAS一次消费，重复只返回原消费回执，不授权新动作 |
| POST | /internal/v1/runtime-events | engine producer/eventId/schemaVersion/payload；幂等登记投影/审计/usage，MQ不可用可作为受控补报 |
| POST | /internal/v1/tools/{toolVersionId}/business-call | 仅Java拥有的平台管理动作经该受控API；其他企业业务调用经审核Adapter，不是任意代理 |

服务身份不等于用户授权。秘密/审批API须验证delegation audience/run与当前Java权限，不能由Python自报userHeader决定范围。

## 5. 信任上下文与票据

服务通道采用 mTLS + 短期签名 delegation。逻辑字段：iss/aud/sub/tenantId/userId/runId/manifestHash/allowedActions/resourceScopes/authEpoch/iat/nbf/exp/jti。Java 是唯一签发权威，Python 验证签名、issuer、audience、scope，且**当前时间不得≥exp**，只给 iat 小幅 clock skew；两端都做撤权复查。

> Token 具体格式（JWT / PASETO / 其他）与签名算法、密钥管理方案**尚未冻结**，见 [ADR-206](../02-系统架构/ADR/ADR-206-mTLS服务身份与短期Delegation授权上下文设计.md) 与 `BLOCK-ADR206-003/005`。本节描述的是必须满足的校验语义，不是已选定的 Token 技术方案。当前 HMAC 原型不满足此协议。

delegation 不得扩大用户权限（`P_delegation ⊆ P_user ∩ P_resource ∩ P_operation`），长任务须向 Java 重新授权而非延长旧 Token。

审批票据由Java创建，绑定user/run/toolVersion/规范化argsHash/action/nonce/expiry，消费原子且可审计。LangGraph interrupt/resume和用户聊天“同意”均不能直接变批准。消费后崩溃通过logicalCallId/external业务键恢复，不重新发副作用请求。

## 6. SSE封装与续传

```text
id: 12
event: tool_result
data: {"runId":"20001","traceId":"...","eventType":"tool_result","payload":{"toolExecutionId":"50001","status":"SUCCESS"},"createdAt":"2026-12-10T01:14:00Z"}
```

message_start/text_delta/tool_call/tool_result/citation/usage/message_end/error；Workflow另node_start/node_end/run_status。eventSeq在engine检查点事务分配，先落库后传；Java代理完整透传并逐批复查授权，不自行重新编号。

重放至少一次，客户端按runId+eventSeq去重；空洞补拉，不跳游标；过期410、未来游标422、撤权404/ACCESS_REVOKED后关闭。订阅与历史补拉避免live交界丢事件；通知Redis可丢，DB游标不可丢。GET不触发AI执行，正文只在POST。

## 7. 消息事件协议

命令topic `platform.ai.commands`；事实topic `engine.platform.events`，各端独立最小生产/消费权限。

Envelope：schemaVersion/eventId/commandId?/producer/type/tenantId/runId?/aggregateVersion/manifestHash/occurredAt/traceparent/payloadRef。payload不含Key、永久用户token或完整文件正文；受信任producer仍需租户/版本核验。

ExecuteRun、CancelRun、ResumeRun、ProcessDocument、DeleteDocument、ActivateGeneration、Evaluate；事实RunStatusChanged、UsageMeasured、DocumentReady、DocumentDeleted、EvaluationFinished。乱序按aggregateVersion/eventSeq忽略旧状态；可观察DEAD/DLQ，Outbox与checkpoint事务原子，失联租约扫描不只等MQ重投。

## 8. 生成与兼容

Java Springdoc与Python FastAPI各产OpenAPI，共享Error/SSE/manifest Schema真源后生成前端TS；Python内部契约不让浏览器随意调用。共享正负fixtures覆盖版本/审批/幂等/UNKNOWN/租户/事件乱序。接口改动先登记schemaVersion/ADR并迁移消费者，不用文档替换自动修改原型源码。
## 9. 错误码字典（身份 / 租户 / 审批 / 执行）

统一结构：`{error:{code,message,details},traceId}`。以下为语义定义，具体常量的唯一真源待契约代码落库后生成；此处只固定**分类与含义**，避免各模块自造近似字符串。


### 公共基础（`DEC-API-006`）

| code | HTTP | 含义 | 客户端处置 |
|---|---|---|---|
| `COMMON_INVALID_ARGUMENT` | 400 | 请求参数不合法（语法/类型错） | 修正参数 |
| `COMMON_SCHEMA_INVALID` | 422 | 请求结构/字段校验失败（`details.errors[]` 含 JSON Pointer） | 修正请求 |
| `COMMON_RESOURCE_NOT_FOUND` | 404 | 资源不存在或按策略隐藏 | 检查资源 |
| `COMMON_VERSION_MISMATCH` | 412 | If-Match / ETag 不匹配 | 拉取最新版本 |
| `COMMON_STATE_CONFLICT` | 409 | 业务状态冲突（`CONTRACT-015` 标 CONDITIONAL：先查状态再决定） | 查询当前状态 |
| `COMMON_IDEMPOTENCY_CONFLICT` | 409 | 同一幂等键搭配不同请求内容 | 更换或修正幂等请求 |
| `COMMON_PRECONDITION_REQUIRED` | 428 | 缺少必需的 If-Match | 补充 If-Match |
| `COMMON_REQUEST_TOO_LARGE` | 413 | 请求体过大 | 缩小请求 |
| `COMMON_METHOD_NOT_ALLOWED` | 405 | HTTP Method 不支持 | 修正 Method |

### 安全与授权上下文（`DEC-API-006`）

| code | HTTP | 含义 | 客户端处置 |
|---|---|---|---|
| `SEC_DELEGATION_REVOKED` | 403 | Delegation 已撤销（服务间委托层；≠ `ACCESS_REVOKED`） | 停止执行并重新申请授权 |
| `SEC_RUN_BINDING_MISMATCH` | 403 | Delegation 的 run_id 不匹配 | 不得重试 |
| `SEC_TENANT_BINDING_MISMATCH` | 403 | Delegation 的 tenant_id 不匹配（≠ `TENANT_CONTEXT_MISMATCH`） | 不得重试 |
| `SEC_MANIFEST_HASH_MISMATCH` | 403 | Delegation 的 manifest_hash 不匹配 | 不得重试 |
| `SEC_AUTHORIZATION_STALE` | 403 | 授权上下文过期（authEpoch/permissionEpoch 已变更） | 重新获取授权上下文 |
| `SEC_AUTHORIZATION_UNAVAILABLE` | 503 | 授权服务不可用（fail-closed，**可重试**） | 服务恢复后重新检查 |
| `SEC_APPROVAL_REQUIRED` | 403 | 高风险操作缺少必需审批 | 进入审批流程 |
| `SEC_APPROVAL_INVALID` | 403 | 审批票据无效 | 重新走合法审批流程 |

> ⚠️ `CONTRACT-003` §14 的 17 个 `SEC_*` 建议码中，9 个映射到已冻结码、不新建同义码（`DEC-API-006` §2.2.1）；
> 上表 8 个为无冻结码覆盖而新注册。

### 租户管理（`DEC-API-005`）

| code | HTTP | 含义 | 客户端处置 |
|---|---|---|---|
| `TENANT_ALREADY_EXISTS` | 409 | 租户标识（code）全局唯一冲突 | 更换租户标识或查询既有租户 |
| `TENANT_NOT_FOUND` | 404 | 租户不存在或调用方无权查看（不区分） | 确认租户 ID |
| `TENANT_STATE_CONFLICT` | 409 | 租户当前状态不允许该操作 | 查询当前状态后再操作 |
| `TENANT_CONTEXT_MISMATCH` | 403 | 请求身份与租户上下文不匹配（含伪造 tenantId） | 重新登录并选择正确租户上下文 |

> ⚠️ `TENANT_STATE_CONFLICT` 用 409 而非 403：已认证且有权限，「状态冲突」≠「权限不足」。
>
> ⚠️ `TENANT_CONTEXT_MISMATCH` 用 403 而非 401：401 是认证缺失（`UNAUTHORIZED`）。
>
> 通用 422 校验失败码：`COMMON_SCHEMA_INVALID`（`details.errors[].path` 为 JSON Pointer）。

### 成员与邀请（`DEC-DB-006`）

| code | HTTP | 含义 | 客户端处置 |
|---|---|---|---|
| `MEMBER_INVITATION_NOT_FOUND` | 404 | 邀请不存在或调用方无权查看；跨租户使用邀请亦归此码 | 确认邀请 ID 与租户上下文 |
| `MEMBER_INVITATION_ALREADY_EXISTS` | 409 | 同租户同邮箱已存在 PENDING 邀请 | 先撤销旧邀请或复用既有邀请 |
| `MEMBER_INVITATION_STATE_CONFLICT` | 409 | 邀请当前状态不允许该操作（过期/已撤销/已接受/已拒绝） | 查询邀请状态后再操作 |
| `MEMBER_INVITATION_TOKEN_INVALID` | 403 | 邀请令牌无效/摘要不符/不属于当前租户上下文 | 重新获取合法邀请或正常登录 |

> ⚠️ `MEMBER_INVITATION_TOKEN_INVALID` 用 403 而非 401：身份有效但邀请绑定校验失败。
> 邀请令牌不能当登录凭证（当 Access Token 用由认证层返回 401 `UNAUTHORIZED`）。
>
> 复用既有码：邀请角色超授权范围 → 403 `ACCESS_DENIED`；接受前未认证 → 401 `UNAUTHORIZED`。

### 身份与授权（ADR-206）

| code | HTTP | 含义 | 客户端处置 |
|---|---|---|---|
| `UNAUTHORIZED` | 401 | 缺少有效凭证或用户身份校验失败 | 重新登录 |
| `AUTH_TOKEN_EXPIRED` | 401 | 访问令牌已过期（`exp` 已过） | 走 Refresh Token 轮换（不必重新登录） |
| `SERVICE_IDENTITY_REJECTED` | 403 | mTLS 服务身份不在白名单/证书无效 | 不可重试，运维排障 |
| `DELEGATION_INVALID` | 403 | 签名/issuer/audience/scope 校验失败 | 不可重试 |
| `DELEGATION_EXPIRED` | 403 | 已过 `exp`（含时钟偏差）；不得当作可重试 | 重新申请授权 |
| `DELEGATION_SCOPE_EXCEEDED` | 403 | 请求操作超出 delegation 允许范围 | 不可重试 |
| `ACCESS_DENIED` | 403 | 用户当前权限不足 | 不可重试 |
| `ACCESS_REVOKED` | 403 | 执行期间权限被撤销 | 停止后续输出 |

> `CONTRACT-015` §9.2 的 `AUTH_TOKEN_INVALID` / `AUTH_PERMISSION_DENIED` 为建议码，已映射 `UNAUTHORIZED` / `ACCESS_DENIED`、不单独注册（`DEC-API-007`）.

### 审批（ADR-207）

| code | HTTP | 含义 |
|---|---|---|
| `APPROVAL_NOT_FOUND` | 404 | 审批不存在或调用方无权查看 |
| `APPROVAL_STATE_INVALID` | 409 | 当前状态不允许该操作（如对 `REJECTED` 再次批准） |
| `APPROVAL_EXPIRED` | 409 | 已过期，不可消费，需重新申请 |
| `APPROVAL_REVOKED` | 409 | 已撤销，不可消费 |
| `APPROVAL_ALREADY_CONSUMED` | 409 | 一次性审批已被消费；不同幂等键再次消费被拒 |
| `APPROVAL_BINDING_MISMATCH` | 409 | `tenantId`/`resourceId`/`runId`/`manifestHash`/`payloadHash`/action 任一不符 |
| `APPROVAL_NOT_PERMITTED` | 403 | 审批人无对应审批权限（含自审批被禁止的场景） |
| `APPROVAL_DECISION_DUPLICATED` | 409 | 重复决策同一审批 |

幂等语义：相同 `Idempotency-Key` 重复请求返回**原消费结果**（成功仍是 200/原 body），不返回 `APPROVAL_ALREADY_CONSUMED`。该错误码只用于**不同**幂等键的二次消费。

### 执行与外部副作用

| code | HTTP | 含义 |
|---|---|---|
| `RUN_BUDGET_EXCEEDED` | 429 | 轮次/工具次数/Token/deadline 超限 |
| `TOOL_RESULT_UNKNOWN` | 202 | 已发出但结果无法确认，进入核验（非错误终态） |
| `TOOL_SCHEMA_INVALID` | 422 | 工具入参或出参不符合 Schema |
| `UPSTREAM_UNAVAILABLE` | 503 | 依赖服务/供应商不可用 |
| `UPSTREAM_TIMEOUT` | 504 | 依赖调用超时 |

`TOOL_RESULT_UNKNOWN` 用 202 而不是 5xx，是为了明确表达「状态未知、需核验」而非「失败可重试」；客户端不得据此自动重发写操作。

### 配置发布校验（`DEC-DB-001` 裁定三）

| code | HTTP | 含义 | 客户端处置 |
|---|---|---|---|
| `CONFIG_VALIDATION_FAILED` | 422 | 配置校验未通过（`errors` 含具体项） | 修正配置后重试 |
| `CONFIG_VALIDATION_INDETERMINATE` | **503** | 校验无法判定（引擎异常/超时） | **可重试**，非配置问题 |

> ⚠️ **`INDETERMINATE` 用 503 而非 422**：422 表示「请求有问题」，503 表示「暂时无法判断」——**责任方不同**。若折叠为 422，运维会去查配置而非查引擎。
>
> `ADR-205` 决策 3 的发布门禁：**只有 `validationStatus == PASS` 才允许发布**，其余状态一律拒绝，且必须返回上述区分错误码。