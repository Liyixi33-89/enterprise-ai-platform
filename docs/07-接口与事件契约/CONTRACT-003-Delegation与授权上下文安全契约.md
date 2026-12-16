# CONTRACT-003《Delegation 与授权上下文安全契约》

**文档编号：** CONTRACT-003  
**版本：** V1.0-DRAFT  
**所属项目：** Enterprise AI Agent / RAG Platform  
**所属阶段：** 07-接口与事件契约  
**关联文档：**
- CONTRACT-001《契约产物清单与目录映射》
- CONTRACT-002《公共基础 Schema 与统一响应契约》
- ARCH-008《Agent、Tool 与 Workflow 安全执行架构设计》
- ARCH-011《API 契约、内部服务通信与接口治理架构设计》
- `docs/09-安全设计/安全设计.md`
- `docs/02-系统架构/Java-Python职责边界.md`

**状态：** V1.0-DRAFT，待安全设计决策冻结

---

# 1. 文档目的

本文件定义 Java Platform 与 Python AI Engine 之间的 Delegation 安全委托契约，以及执行过程中使用的授权上下文结构。

主要解决：

1. Python 如何确认某次执行是 Java 授权发起的。
2. Python 如何确认当前执行代表哪个租户和用户。
3. Delegation 如何绑定具体 Run 和 Manifest。
4. Delegation 如何限制可执行动作和资源范围。
5. 用户权限发生变化后，如何阻止 Python 继续执行。
6. Agent、Tool、Workflow 如何获得最小范围的执行权限。
7. 高风险 Tool 如何通过 Java 审批系统完成授权。
8. 如何防止 Delegation 被伪造、篡改、跨租户使用或过期使用。
9. Java 与 Python 如何在服务间传递安全上下文。
10. 如何避免把服务身份误认为用户业务授权。

本文件定义的是跨服务安全契约，不负责实现完整的认证授权服务。

# 2. 核心安全原则

## 2.1 职责边界

<text weight="semibold">Java Platform：身份和授权权威</text>

负责：

- 用户身份认证。
- 租户上下文确定。
- 用户角色和权限检查。
- 资源 ACL 检查。
- Agent、Tool、Workflow 使用权限检查。
- 执行前授权。
- Delegation 签发。
- 授权变更与撤销。
- 审批创建和审批消费。
- 授权 Epoch 管理。

<text weight="semibold">Python AI Engine：受控执行方</text>

负责：

- 服务身份验证。
- Delegation 签名验证。
- Delegation 有效期验证。
- Audience 验证。
- Run 和 Manifest 绑定验证。
- 动作与资源范围检查。
- 执行期间动态授权复查。
- Tool 调用前权限检查。
- 权限失效后的执行中止。
- 安全执行记录。

核心关系：

```text
                    Java Platform
                          |
                          |
              身份认证、授权与资源 ACL
                          |
                          v
                 Delegation Issuer
                          |
                          |
                  签发短期委托票据
                          |
                          v
                   Python AI Engine
                          |
                 验证 Delegation
                          |
                 验证执行上下文
                          |
                 动态授权复查
                          |
                          v
                 Agent / Tool / RAG
```

## 2.2 四个概念必须分离

| 概念 | 作用 | 是否代表用户授权 |
|---|---|---|
| Service Identity | 证明调用服务的身份 | 否 |
| Delegation | Java 签发的短期执行委托 | 是，但受范围和时效限制 |
| Authorization Context | 当前执行所需的授权主体和资源上下文 | 是授权判断的输入，不是独立凭证 |
| Manifest | 冻结本次执行的非秘密配置版本 | 否 |

禁止出现以下错误设计：

- Python 仅凭 mTLS 服务身份就允许执行任意用户操作。
- Python 仅凭 Agent 配置中的 Tool 绑定就认为用户具有调用权限。
- Manifest 中记录了某个权限，就认为该权限永远有效。
- Delegation 有效期尚未结束，就认为用户授权一定仍然有效。
- 用户在聊天中表达同意，就认为高风险 Tool 已获得正式审批。

## 2.3 权限取交集

某次 Tool 调用必须同时满足：

```text
Effective Permission
    =
Current User Authorization
    ∩ AgentVersion Tool Binding
    ∩ Tool Policy
    ∩ Delegation Allowed Actions
    ∩ Delegation Resource Scopes
    ∩ Current Resource ACL
    ∩ Approval Requirement (when applicable)
```

任何一项不满足，都不得执行。

这里的交集是安全判断原则，不是要求所有权限都必须采用相同的数据结构。

---

# 3. 安全契约文件清单

本文件对应以下机器可读契约文件：

```text
contracts/
└── security/
    ├── README.md
    │
    ├── delegation.schema.json
    ├── authorization-context.schema.json
    ├── authorization-check-request.schema.json
    ├── authorization-check-response.schema.json
    │
    ├── service-identity.schema.json
    ├── approval-ticket.schema.json
    └── validation-receipt.schema.json
```

本文件重点定义前四项。

| 编号 | 文件 | 职责 | 状态 |
|---|---|---|---|
| SC-001 | `delegation.schema.json` | Delegation 票据结构 | 本文定义 |
| SC-002 | `authorization-context.schema.json` | 执行授权上下文 | 本文定义 |
| SC-003 | `authorization-check-request.schema.json` | 动态授权检查请求 | 本文定义 |
| SC-004 | `authorization-check-response.schema.json` | 动态授权检查结果 | 本文定义 |
| SC-005 | `service-identity.schema.json` | 服务身份声明 | 本文定义 |
| SC-006 | `approval-ticket.schema.json` | 审批票据 | 后续进一步细化 |
| SC-007 | `validation-receipt.schema.json` | 定义校验回执 | 后续进一步细化 |

说明：

这些文件属于目标契约资产。本文件提供其内容草案，但尚不代表文件已经实际写入仓库。

---

# 4. Delegation 设计

## 4.1 定义

Delegation 是 Java Platform 在完成用户身份验证和初始授权后，签发给 Python AI Engine 的短期执行委托凭证。

它用于证明：

- 哪个用户发起了执行。
- 用户属于哪个租户。
- 哪个 Run 获得了执行委托。
- 执行使用哪个 Manifest。
- 允许执行哪些动作。
- 允许访问哪些资源。
- 授权上下文属于哪个版本。
- 委托何时生效和失效。
- 哪个签发方负责签发。

Delegation 不能用于任意业务 API 调用。

它必须绑定具体执行上下文。

## 4.2 Token 格式

建议采用：

**非对称签名的 JWS Compact Serialization。**

结构：

```text
BASE64URL(HEADER)
.
BASE64URL(PAYLOAD)
.
BASE64URL(SIGNATURE)
```

Header 示例：

```json
{
  "typ": "JWT",
  "alg": "<APPROVED_ASYMMETRIC_ALGORITHM>",
  "kid": "delegation-key-2026-001"
}
```

说明：

- `alg` 必须采用经过安全决策批准的非对称签名算法。
- `kid` 用于选择对应的公钥。
- 不允许接受 `alg: none`。
- 不允许从 Token 自带的任意 URL 加载验证公钥。
- 验证端必须使用可信密钥注册表。
- 算法、密钥长度、曲线或参数要求由安全决策进一步冻结。

当前已有设计明确要求签名型短期 Delegation。

**原型中使用的 HMAC 方案不能直接视为满足正式目标契约。**

## 4.3 Delegation 标准 Claims

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| iss | string | 是 | 签发方 |
| aud | string 或 array | 是 | 接收方 |
| sub | string | 是 | 被委托执行的用户 |
| tenantId | string | 是 | 所属租户 |
| userId | string | 是 | 用户 ID |
| runId | string | 是 | 执行实例 ID |
| manifestHash | string | 是 | 执行 Manifest Hash |
| allowedActions | array | 是 | 允许动作 |
| resourceScopes | array | 是 | 允许访问的资源范围 |
| authEpoch | integer | 是 | 授权版本 |
| iat | integer | 是 | 签发时间 |
| exp | integer | 是 | 过期时间 |
| jti | string | 是 | Token 唯一标识 |
| cnf | object | 条件必填 | 调用方密钥绑定信息 |

其中：

- `iss` 必须是可信 Java Platform Issuer。
- `aud` 必须精确匹配目标 Python AI Engine 服务。
- `sub` 必须与 `userId` 一致。
- `tenantId` 必须与 Run 所属租户一致。
- `runId` 必须与当前执行实例一致。
- `manifestHash` 必须与当前执行 Manifest 一致。
- `allowedActions` 必须采用最小权限集合。
- `resourceScopes` 不允许使用无边界的通配权限。
- `authEpoch` 用于检测授权版本变化。
- `iat` 和 `exp` 使用 Unix NumericDate，单位为秒。
- `jti` 用于标识某一张 Delegation，不是每个 HTTP 请求的幂等键。

## 4.4 Token 示例

以下仅用于解释结构，不能作为真实凭证使用：

```json
{
  "iss": "https://platform.internal",
  "aud": "python-ai-engine",
  "sub": "100002",
  "tenantId": "100001",
  "userId": "100002",
  "runId": "100004",
  "manifestHash": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "allowedActions": [
    "agent.execute",
    "model.invoke",
    "rag.retrieve",
    "tool.invoke"
  ],
  "resourceScopes": [
    {
      "resourceType": "agent",
      "resourceId": "200001",
      "actions": [
        "agent.execute"
      ]
    },
    {
      "resourceType": "knowledge_base",
      "resourceId": "300001",
      "actions": [
        "rag.retrieve"
      ]
    }
  ],
  "authEpoch": 12,
  "iat": 1797321600,
  "exp": 1797321900,
  "jti": "delegation-unique-identifier"
}
```

示例中的 ID 和时间仅用于说明格式。

---

# 5. Delegation 字段约束

## 5.1 Issuer

`iss` 表示 Delegation 签发方。

规则：

1. 只能由 Java Platform 的授权服务签发。
2. Python 必须使用预先配置的可信 Issuer 列表。
3. 必须严格匹配 Issuer。
4. 不允许使用任意字符串作为可信签发方。
5. Issuer 的变更必须通过安全配置和密钥治理流程完成。

## 5.2 Audience

`aud` 表示 Delegation 的接收服务。

规则：

1. 必须包含目标 Python AI Engine 的准确服务标识。
2. 不允许跨服务复用。
3. 其他内部服务不能因为拥有同一 Issuer 的 Token 就自动接受。
4. Audience 不匹配时必须拒绝请求。

例如：

```json
{
  "aud": "python-ai-engine"
}
```

不能将 `aud` 设置为：

```json
{
  "aud": "*"
}
```

## 5.3 Subject 与 User

`sub` 与 `userId` 均表示用户主体。

约束：

```text
sub == userId
```

两者必须一致。

保留两个字段的原因是：

- `sub` 遵循标准 Token Subject 语义。
- `userId` 是平台明确使用的业务主体字段。

如果未来决定只保留一个字段，应通过版本兼容变更完成，不能静默改变语义。

## 5.4 Tenant

`tenantId` 表示执行所属租户。

必须与以下对象一致：

- Run。
- Manifest。
- 用户授权上下文。
- 相关业务资源。
- Python 执行记录。

跨租户访问必须被拒绝。

Python 不允许因为请求体传入另一个 `tenantId` 就切换租户上下文。

## 5.5 Run

`runId` 用于将 Delegation 绑定到一个具体执行实例。

规则：

1. Delegation 不能脱离对应 Run 使用。
2. Delegation 不能被用于另一个 Run。
3. Run 终止、取消或权限撤销后，后续执行必须根据 Run 状态和授权结果判断是否允许继续。
4. 同一 Run 的不同执行阶段是否复用 Delegation，由有效期和授权状态共同决定。
5. 不允许使用 Run A 的 Delegation 执行 Run B。

## 5.6 Manifest Hash

`manifestHash` 用于绑定本次执行所使用的配置快照。

采用：

```text
<64 位小写十六进制，无前缀>   —— DEC-API-004
```

例如：

```text
aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
```

规则：

1. Java 生成并确认 Manifest。
2. Java 计算 Manifest Hash。
3. Java 签发 Delegation 时将 Hash 写入 Token。
4. Python 获取 Manifest 后重新计算 Hash。
5. 两者不一致时拒绝执行。
6. 不允许执行期间悄悄替换 Manifest。
7. Manifest 不包含永久密钥或明文 Secret。
8. Manifest 冻结配置，不冻结授权。

Hash 的计算必须使用明确的规范化序列化规则。

不能直接对不同语言默认 JSON 序列化结果进行 Hash，因为字段顺序、数字表达和 Unicode 编码可能不同。

建议后续确定统一的 Canonical JSON 规则，或者采用明确版本化的规范化编码方案。

## 5.7 Allowed Actions

`allowedActions` 表示本次执行被委托允许的动作集合。

建议采用命名空间：

| 动作 | 说明 |
|---|---|
| `agent.execute` | 执行 Agent |
| `workflow.execute` | 执行 Workflow |
| `model.invoke` | 调用模型 |
| `embedding.invoke` | 调用 Embedding |
| `rerank.invoke` | 调用 Rerank |
| `rag.retrieve` | 执行知识检索 |
| `tool.invoke` | 调用 Tool |
| `memory.read` | 读取记忆 |
| `memory.write` | 写入记忆 |
| `document.process` | 处理文档 |
| `evaluation.execute` | 执行评估 |

约束：

1. 只能签发实际需要的动作。
2. Python 只能执行 Delegation 允许的动作。
3. AgentVersion 的 Tool Binding 不能扩大 Delegation 权限。
4. Tool Policy 不能扩大 Delegation 权限。
5. 新增动作需要版本化登记。
6. 未知动作必须默认拒绝。

禁止使用：

```json
{
  "allowedActions": ["*"]
}
```

---

# 6. Resource Scopes

## 6.1 设计目的

Delegation 不能只限定动作，还必须限定资源。

例如：

用户有 `rag.retrieve` 权限，不代表其可以检索所有租户的所有 Knowledge Base。

资源范围必须同时限制：

- 资源类型。
- 资源 ID。
- 允许动作。

## 6.2 标准结构

```json
{
  "resourceScopes": [
    {
      "resourceType": "knowledge_base",
      "resourceId": "300001",
      "actions": [
        "rag.retrieve"
      ]
    },
    {
      "resourceType": "agent",
      "resourceId": "200001",
      "actions": [
        "agent.execute"
      ]
    }
  ]
}
```

## 6.3 Resource Type

初始建议支持：

| resourceType | 资源 |
|---|---|
| `agent` | Agent |
| `workflow` | Workflow |
| `tool` | Tool |
| `knowledge_base` | Knowledge Base |
| `document` | Document |
| `model` | Model |
| `prompt` | Prompt |
| `conversation` | Conversation |
| `file` | File |
| `business_resource` | 受控业务资源 |

具体资源类型需要与 Java Platform 的资源模型保持一致。

## 6.4 Scope 匹配规则

必须满足：

```text
Requested Resource
    ∈ Delegation Resource Scopes
```

并且：

```text
Requested Action
    ∈ Matched Scope Actions
```

例如：

Delegation 允许：

```json
{
  "resourceType": "knowledge_base",
  "resourceId": "300001",
  "actions": ["rag.retrieve"]
}
```

则不能据此访问：

- 其他 Knowledge Base。
- 未授权 Document。
- 其他租户资源。
- Knowledge Base 管理操作。
- 文档删除操作。

## 6.5 禁止无限范围

禁止使用：

- 任意租户通配。
- 任意资源通配。
- 未定义的全局 Scope。
- 仅凭资源类型、不限定资源 ID 的访问范围。

如果某种业务确实需要集合范围，必须明确集合标识、租户边界、查询约束和授权验证方式，不能简单使用 `*` 代替。

---

# 7. Authorization Epoch

## 7.1 定义

`authEpoch` 是 Java Platform 维护的授权版本标识。

当关键授权状态发生变化时，Java 可以推进对应主体或授权上下文的 Epoch。

例如：

- 用户被禁用。
- 用户被移出租户。
- 角色权限发生变化。
- 资源 ACL 被撤销。
- Agent 使用权限被撤销。
- 租户安全状态发生变化。

## 7.2 校验规则

Delegation 携带：

```json
{
  "authEpoch": 12
}
```

Python 在关键执行节点向 Java 请求当前授权状态。

如果当前 Epoch 已经变化，Python 必须重新执行授权判断。

不能简单认为：

```text
Token 未过期 = 用户授权仍然有效
```

正确判断：

```text
Token 有效
    AND
Service Identity 有效
    AND
Run 状态允许
    AND
Manifest Hash 匹配
    AND
Authorization Epoch 有效
    AND
当前资源 ACL 允许
    AND
当前动作允许
```

## 7.3 Epoch 作用域

需要注意：

`authEpoch` 必须有明确的作用域。

例如：

- 用户级 Epoch。
- 租户级 Epoch。
- 资源授权级 Epoch。

如果一个整数同时代表所有授权变化，就必须明确它的递增和比较规则。

当前草案建议将 Token 中的 `authEpoch` 定义为本次执行授权快照所绑定的主体授权版本。

资源 ACL 等其他授权变化仍必须通过动态授权检查发现，不能只依赖用户级 Epoch。

---

# 8. Authorization Context

## 8.1 定义

Authorization Context 是 Python 执行某个动作时所需的授权上下文。

它不是 Delegation Token 的替代品。

它可以从以下来源组合得到：

- 已验证的 Delegation。
- 当前 Run。
- 当前 Manifest。
- 当前 Tool Binding。
- 当前资源。
- Java 返回的动态授权结果。

## 8.2 标准字段

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| tenantId | string | 是 | 租户 |
| userId | string | 是 | 用户 |
| runId | string | 是 | Run |
| delegationId | string | 是 | Delegation 的 jti |
| manifestHash | string | 是 | Manifest Hash |
| authEpoch | integer | 是 | 授权版本 |
| allowedActions | array | 是 | 当前委托动作 |
| resourceScopes | array | 是 | 委托资源范围 |
| evaluatedAt | timestamp | 是 | 最近一次授权评估时间 |
| authorizationStatus | string | 是 | 当前授权状态 |

## 8.3 状态定义

| 状态 | 说明 |
|---|---|
| `AUTHORIZED` | 当前授权检查通过 |
| `DENIED` | 当前授权检查拒绝 |
| `REVOKED` | 授权已撤销 |
| `EXPIRED` | Delegation 已过期 |
| `STALE` | 授权上下文版本已过期，需要重新检查 |

注意：

`AUTHORIZED` 只代表指定动作和资源在本次检查时通过，不代表整个 Run 永久获得所有权限。

---

# 9. 动态授权检查契约

## 9.1 为什么需要动态授权

用户权限可能在 Run 执行期间发生变化。

例如：

```text
09:00 用户启动 Agent
09:01 Java 签发 Delegation
09:02 Python 开始执行
09:03 管理员撤销用户的知识库访问权限
09:04 Agent 尝试再次读取知识库
```

此时：

- Delegation 可能尚未过期。
- Manifest 可能完全没有变化。
- Run 可能仍处于 RUNNING。

但用户的当前授权已经发生变化。

Python 必须重新向 Java 查询授权状态。

## 9.2 检查接口

建议使用：

```http
POST /internal/v1/authorizations/check
```

调用方向：

```text
Python AI Engine → Java Platform
```

接口定义将在 API-011 和 API-010 中进一步细化。

## 9.3 请求结构

```json
{
  "delegationId": "delegation-unique-identifier",
  "tenantId": "100001",
  "userId": "100002",
  "runId": "100004",
  "manifestHash": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "authEpoch": 12,
  "action": "rag.retrieve",
  "resource": {
    "resourceType": "knowledge_base",
    "resourceId": "300001"
  },
  "requestId": "authorization-check-001"
}
```

请求必须由已认证的 Python 服务发起。

Python 不允许通过修改请求体中的 `userId` 或 `tenantId` 冒充其他主体。

## 9.4 响应结构

授权通过：

```json
{
  "decision": "ALLOW",
  "authorizationStatus": "AUTHORIZED",
  "evaluatedAt": "2026-12-15T08:30:00.000Z",
  "authEpoch": 12,
  "reasonCode": "AUTHORIZATION_VALID"
}
```

授权拒绝：

```json
{
  "decision": "DENY",
  "authorizationStatus": "REVOKED",
  "evaluatedAt": "2026-12-15T08:31:00.000Z",
  "authEpoch": 13,
  "reasonCode": "RESOURCE_ACCESS_REVOKED"
}
```

## 9.5 检查时机

至少在以下时机执行授权检查：

| 时机 | 检查内容 |
|---|---|
| 创建 Run | 用户是否可以执行对应 Agent/Workflow |
| 开始执行 | Delegation、Run、Manifest 是否匹配 |
| 模型调用前 | 模型使用权限、租户预算与策略 |
| RAG 检索前 | Knowledge Base 与 Document ACL |
| Tool 调用前 | Tool 权限、资源范围和网络范围 |
| 高风险副作用前 | 正式审批与当前授权 |
| 长时间等待恢复后 | 重新检查授权 |
| 执行恢复后 | Run、Delegation 和资源权限 |
| 权限变化通知后 | 立即更新本地授权状态 |

执行过程中的授权检查不能只在 Run 启动时做一次。

## 9.6 检查失败处理

| 情况 | Python 处理 |
|---|---|
| ALLOW | 继续对应动作 |
| DENY | 拒绝对应动作 |
| REVOKED | 停止受影响动作 |
| EXPIRED | 拒绝执行 |
| STALE | 重新检查 |
| Java 超时 | 按失败关闭策略处理受保护动作 |
| Java 不可用 | 不允许绕过授权继续执行受保护动作 |
| 响应结构非法 | 拒绝执行并记录安全事件 |

对于不涉及受保护副作用的内部清理操作，可以由独立系统级权限执行，但不能借此继续执行原用户委托动作。

## 9.7 授权缓存

可以使用短时缓存降低 Java 授权服务压力，但必须遵守：

1. 缓存只能作为性能优化。
2. 不能延长 Delegation 的有效期。
3. 不能绕过关键副作用前的授权检查。
4. 权限撤销通知必须能够使缓存失效。
5. 缓存失效机制不可用时，受保护动作必须失败关闭。
6. 缓存键必须包含租户、用户、Run、动作和资源上下文。

缓存具体 TTL 不在本文件中冻结，需要结合授权撤销延迟要求单独决策。

---

# 10. Service Identity 契约

## 10.1 定义

Service Identity 用于证明调用服务本身的身份。

例如：

```text
java-platform
python-ai-engine
```

它与 Delegation 不同。

| 身份 | 证明什么 |
|---|---|
| Service Identity | 谁在调用 |
| Delegation | 代表哪个用户、针对哪个 Run、被允许执行什么 |

必须同时验证服务身份和 Delegation。

## 10.2 传输安全

Java 与 Python 之间的内部通信采用：

- TLS。
- 双向 TLS（mTLS）。
- 服务身份校验。
- Delegation 签名校验。
- 请求级授权检查。

mTLS 证明服务间通信对端身份，不能替代用户级授权。

## 10.3 服务身份示例

```json
{
  "serviceId": "python-ai-engine",
  "serviceType": "internal-service",
  "environment": "production"
}
```

该结构用于解释身份信息，不代表所有 mTLS 证书字段必须以 JSON 形式传输。

真正的服务身份应从可信证书或经过批准的工作负载身份机制中验证。

## 10.4 服务间调用规则

Java → Python：

1. Java 使用自身服务身份建立 mTLS 连接。
2. Java 提供 Delegation。
3. Python 验证 Java 服务身份。
4. Python 验证 Delegation。
5. Python 验证 Run 和 Manifest 绑定。

Python → Java：

1. Python 使用自身服务身份建立 mTLS 连接。
2. Java 验证 Python 服务身份。
3. Python 提供对应执行上下文。
4. Java 根据当前授权状态执行判断。
5. Java 不因为请求来自可信 Python 服务就自动批准用户动作。

---

# 11. Delegation 生命周期

## 11.1 签发流程

```text
React
  |
  | 创建 Run
  v
Java Platform
  |
  | 认证用户
  | 检查 Tenant
  | 检查 Agent/Workflow 权限
  | 检查资源 ACL
  | 构建 Manifest
  | 计算 Manifest Hash
  | 签发 Delegation
  v
Python AI Engine
  |
  | 验证 mTLS
  | 验证 JWS
  | 验证 Issuer/Audience
  | 验证 Run/Manifest
  | 验证有效期
  | 动态授权检查
  v
执行 Agent / Workflow
```

## 11.2 续期

Delegation 不允许通过无限延长 `exp` 的方式变成长期授权。

如果长时间执行需要续期：

1. Python 向 Java 发起续期请求。
2. Java 重新检查用户和资源授权。
3. Java 检查 Run 是否仍允许执行。
4. Java 检查 Manifest 是否仍然一致。
5. Java 重新签发短期 Delegation。
6. Python 验证新票据。
7. 旧票据在规定时间后失效。

续期不能自动扩大动作和资源范围。

## 11.3 撤销

以下情况应触发 Delegation 撤销或授权失效：

- 用户禁用。
- 用户被移出租户。
- 资源 ACL 被撤销。
- Run 被取消或终止。
- 租户被禁用。
- Tool 权限被撤销。
- 管理员触发安全中止。
- 关键授权版本变化。

撤销不应只依赖 Token 到期。

Java 可以通过以下方式通知 Python：

- 授权撤销事件。
- Run 状态变更事件。
- 授权 Epoch 更新。
- 主动授权检查。

通知用于快速响应，关键动作前的动态授权检查仍是必要的最终防线。

## 11.4 过期

Python 必须检查：

```text
now < exp
```

过期后：

- 拒绝新的受保护动作。
- 不允许继续调用模型或 Tool。
- 不允许利用旧 Delegation 创建新的子执行。
- 按 Run 状态机执行安全中止或等待重新授权。

已发生的执行事实和审计记录不得因 Delegation 过期而删除。

---

# 12. 重放与滥用防护

## 12.1 jti

`jti` 是 Delegation 的唯一标识。

要求：

- 由可信签发方生成。
- 在 Issuer 范围内唯一。
- 不得被调用方自行修改。
- 用于审计、撤销和关联。
- 可用于识别同一 Delegation 的重复使用。

重要：

Delegation 可能需要在同一个 Run 的多个内部调用中重复使用，因此不能简单地把 `jti` 设计成“使用一次就永久消费”的请求令牌。

单个操作是否允许重复，应该由操作自身的幂等键、状态机和副作用控制决定。

## 12.2 防止跨 Run 重放

必须检查：

```text
delegation.runId == request.runId
```

任何不一致都必须拒绝。

## 12.3 防止跨租户重放

必须检查：

```text
delegation.tenantId == run.tenantId
```

任何不一致都必须拒绝。

## 12.4 防止 Manifest 替换

必须检查：

```text
delegation.manifestHash == actualManifestHash
```

不匹配时不能继续执行。

## 12.5 防止跨服务重放

必须检查：

```text
delegation.aud == currentServiceIdentity
```

目标服务不一致时必须拒绝。

---

# 13. 高风险 Tool 与审批票据

## 13.1 基本原则

Delegation 中存在：

```json
{
  "allowedActions": [
    "tool.invoke"
  ]
}
```

不代表所有 Tool 都能直接执行。

高风险 Tool 必须额外通过 Java 审批系统。

例如：

- 发送邮件。
- 创建或删除外部业务资源。
- 修改企业业务数据。
- 触发付款或订单操作。
- 执行具有不可逆副作用的外部调用。

具体风险等级由 Tool Policy 定义。

## 13.2 审批关系

```text
Python Agent
    |
    | 请求执行高风险 Tool
    v
Java Approval Service
    |
    | 创建审批请求
    v
审批人
    |
    | 正式审批
    v
Java Approval Service
    |
    | 签发/确认审批票据
    v
Python AI Engine
    |
    | 提交审批票据
    v
Java Approval Consume API
    |
    | 原子 CAS 消费
    v
允许受控业务调用
```

## 13.3 Approval Ticket 必须绑定

- Tenant。
- User。
- Run。
- Tool Version。
- Tool Action。
- Arguments Hash。
- Approval ID。
- Nonce。
- Expiry。

如果 Tool 参数发生变化，原审批不得自动适用于新的参数。

## 13.4 原子消费

审批消费必须由 Java 执行原子状态转换。

例如：

```text
APPROVED
   |
   | CAS consume
   v
CONSUMED
```

不能出现：

```text
检查审批有效
    |
    | 并发请求
    v
两个调用同时成功
```

Python 不能自行将本地状态改为 APPROVED，也不能把 LangGraph interrupt/resume 当作审批完成。

## 13.5 外部副作用 UNKNOWN

如果 Java 或 Python 调用外部系统后无法确认是否成功：

```text
UNKNOWN
```

不能直接再次执行。

必须先通过外部业务键、幂等记录或对账机制确认最终结果。

---

# 14. 安全失败与错误语义

以下错误码为本契约建议的稳定错误标识，最终注册位置为 `contracts/errors/error-catalog.yaml`。

| 错误码 | 含义 | 建议 HTTP |
|---|---|---|
| `SEC_INVALID_DELEGATION` | Delegation 格式非法 | 401 |
| `SEC_INVALID_SIGNATURE` | 签名验证失败 | 401 |
| `SEC_INVALID_ISSUER` | Issuer 不可信 | 401 |
| `SEC_INVALID_AUDIENCE` | Audience 不匹配 | 401 |
| `SEC_DELEGATION_EXPIRED` | Delegation 已过期 | 401 |
| `SEC_DELEGATION_REVOKED` | Delegation 已撤销 | 403 |
| `SEC_RUN_BINDING_MISMATCH` | Run 绑定不匹配 | 403 |
| `SEC_TENANT_BINDING_MISMATCH` | Tenant 绑定不匹配 | 403 |
| `SEC_MANIFEST_HASH_MISMATCH` | Manifest Hash 不匹配 | 403 |
| `SEC_ACTION_NOT_ALLOWED` | 动作不在委托范围 | 403 |
| `SEC_RESOURCE_SCOPE_DENIED` | 资源不在委托范围 | 403 |
| `SEC_AUTHORIZATION_STALE` | 授权上下文过期 | 403 |
| `SEC_AUTHORIZATION_UNAVAILABLE` | 授权服务不可用 | 503 |
| `SEC_SERVICE_IDENTITY_INVALID` | 服务身份无效 | 401 |
| `SEC_APPROVAL_REQUIRED` | 缺少审批 | 403 |
| `SEC_APPROVAL_INVALID` | 审批票据无效 | 403 |
| `SEC_APPROVAL_CONSUMED` | 审批票据已经消费 | 409 |

注意：

- 错误码与 HTTP 状态码是两个不同层次。
- 错误码应保持稳定。
- 不得将内部签名、密钥或验证细节暴露给外部用户。
- 不得在授权服务不可用时默认 ALLOW。

### 14.1 注册结果（`DEC-API-006`，2026-12-16）

上表 17 个建议码已裁定处置：

| 处置 | 数量 | 清单 |
|---|---|---|
| **映射到已冻结码**（不新注册） | 9 | `SEC_INVALID_DELEGATION`/`SEC_INVALID_SIGNATURE`/`SEC_INVALID_ISSUER`/`SEC_INVALID_AUDIENCE` → `DELEGATION_INVALID`；`SEC_DELEGATION_EXPIRED` → `DELEGATION_EXPIRED`；`SEC_ACTION_NOT_ALLOWED`/`SEC_RESOURCE_SCOPE_DENIED` → `DELEGATION_SCOPE_EXCEEDED`；`SEC_SERVICE_IDENTITY_INVALID` → `SERVICE_IDENTITY_REJECTED`；`SEC_APPROVAL_CONSUMED` → `APPROVAL_ALREADY_CONSUMED` |
| **已注册为 `SEC_*`**（module=SEC） | 8 | `SEC_DELEGATION_REVOKED`/`SEC_RUN_BINDING_MISMATCH`/`SEC_TENANT_BINDING_MISMATCH`/`SEC_MANIFEST_HASH_MISMATCH`/`SEC_AUTHORIZATION_STALE`/`SEC_AUTHORIZATION_UNAVAILABLE`/`SEC_APPROVAL_REQUIRED`/`SEC_APPROVAL_INVALID` |

> ⚠️ 映射项 HTTP 状态**以冻结码为准**（如 `DELEGATION_EXPIRED` 403，而非建议表的 401）。
> 常量真源：`contracts/errors/error-catalog.yaml`；视图：`contracts/errors/modules/sec.yaml`。

---

# 15. 机器可读 Schema

以下文件为本契约建议内容，使用 JSON Schema Draft 2020-12。

## 15.1 delegation.schema.json

目标路径：

`contracts/security/delegation.schema.json`

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://contracts.enterprise-ai-platform/security/delegation.schema.json",
  "title": "Delegation Claims",
  "type": "object",
  "additionalProperties": false,
  "required": [
    "iss",
    "aud",
    "sub",
    "tenantId",
    "userId",
    "runId",
    "manifestHash",
    "allowedActions",
    "resourceScopes",
    "authEpoch",
    "iat",
    "exp",
    "jti"
  ],
  "properties": {
    "iss": {
      "type": "string",
      "minLength": 1,
      "maxLength": 256
    },
    "aud": {
      "oneOf": [
        {
          "type": "string",
          "minLength": 1
        },
        {
          "type": "array",
          "minItems": 1,
          "uniqueItems": true,
          "items": {
            "type": "string",
            "minLength": 1
          }
        }
      ]
    },
    "sub": {
      "$ref": "#/$defs/Identifier"
    },
    "tenantId": {
      "$ref": "#/$defs/Identifier"
    },
    "userId": {
      "$ref": "#/$defs/Identifier"
    },
    "runId": {
      "$ref": "#/$defs/Identifier"
    },
    "manifestHash": {
      "$ref": "#/$defs/Sha256Hash"
    },
    "allowedActions": {
      "type": "array",
      "minItems": 1,
      "uniqueItems": true,
      "items": {
        "type": "string",
        "pattern": "^[a-z][a-z0-9]*(\\.[a-z][a-z0-9_-]*)+$",
        "maxLength": 128
      }
    },
    "resourceScopes": {
      "type": "array",
      "minItems": 1,
      "items": {
        "$ref": "#/$defs/ResourceScope"
      }
    },
    "authEpoch": {
      "type": "integer",
      "minimum": 0
    },
    "iat": {
      "type": "integer",
      "minimum": 0
    },
    "exp": {
      "type": "integer",
      "minimum": 1
    },
    "jti": {
      "type": "string",
      "minLength": 16,
      "maxLength": 128,
      "pattern": "^[A-Za-z0-9._:-]+$"
    },
    "cnf": {
      "type": "object",
      "additionalProperties": false,
      "properties": {
        "x5t#S256": {
          "type": "string",
          "minLength": 1,
          "maxLength": 128
        }
      }
    }
  },
  "allOf": [
    {
      "properties": {
        "sub": {
          "$ref": "#/$defs/Identifier"
        },
        "userId": {
          "$ref": "#/$defs/Identifier"
        }
      }
    }
  ],
  "$defs": {
    "Identifier": {
      "type": "string",
      "pattern": "^[1-9][0-9]{0,19}$"
    },
    "Sha256Hash": {
      "type": "string",
      "pattern": "^[0-9a-f]{64}$"
    },
    "ResourceScope": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "resourceType",
        "resourceId",
        "actions"
      ],
      "properties": {
        "resourceType": {
          "type": "string",
          "enum": [
            "agent",
            "workflow",
            "tool",
            "knowledge_base",
            "document",
            "model",
            "prompt",
            "conversation",
            "file",
            "business_resource"
          ]
        },
        "resourceId": {
          "$ref": "#/$defs/Identifier"
        },
        "actions": {
          "type": "array",
          "minItems": 1,
          "uniqueItems": true,
          "items": {
            "type": "string",
            "maxLength": 128
          }
        }
      }
    }
  }
}
```

实现注意：

JSON Schema 无法单独完成所有跨字段业务校验。

例如：

```text
sub == userId
iat < exp
```

必须由 Java 签发服务和 Python 验证服务进行额外语义校验。

此外，JSON Schema 只描述 Claims，不负责验证 JWS 签名。

## 15.2 authorization-context.schema.json

目标路径：

`contracts/security/authorization-context.schema.json`

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://contracts.enterprise-ai-platform/security/authorization-context.schema.json",
  "title": "Authorization Context",
  "type": "object",
  "additionalProperties": false,
  "required": [
    "tenantId",
    "userId",
    "runId",
    "delegationId",
    "manifestHash",
    "authEpoch",
    "allowedActions",
    "resourceScopes",
    "evaluatedAt",
    "authorizationStatus"
  ],
  "properties": {
    "tenantId": {
      "$ref": "#/$defs/Identifier"
    },
    "userId": {
      "$ref": "#/$defs/Identifier"
    },
    "runId": {
      "$ref": "#/$defs/Identifier"
    },
    "delegationId": {
      "type": "string",
      "minLength": 16,
      "maxLength": 128
    },
    "manifestHash": {
      "type": "string",
      "pattern": "^[0-9a-f]{64}$"
    },
    "authEpoch": {
      "type": "integer",
      "minimum": 0
    },
    "allowedActions": {
      "type": "array",
      "uniqueItems": true,
      "items": {
        "type": "string",
        "minLength": 1
      }
    },
    "resourceScopes": {
      "type": "array",
      "items": {
        "type": "object",
        "additionalProperties": false,
        "required": [
          "resourceType",
          "resourceId",
          "actions"
        ],
        "properties": {
          "resourceType": {
            "type": "string",
            "minLength": 1
          },
          "resourceId": {
            "$ref": "#/$defs/Identifier"
          },
          "actions": {
            "type": "array",
            "minItems": 1,
            "uniqueItems": true,
            "items": {
              "type": "string"
            }
          }
        }
      }
    },
    "evaluatedAt": {
      "type": "string",
      "format": "date-time"
    },
    "authorizationStatus": {
      "type": "string",
      "enum": [
        "AUTHORIZED",
        "DENIED",
        "REVOKED",
        "EXPIRED",
        "STALE"
      ]
    }
  },
  "$defs": {
    "Identifier": {
      "type": "string",
      "pattern": "^[1-9][0-9]{0,19}$"
    }
  }
}
```

说明：

Authorization Context 是内部执行上下文，不允许由 React 直接提交并作为可信授权依据。

Python 必须根据已验证的 Delegation 和 Java 的动态授权结果构造该上下文。

## 15.3 authorization-check-request.schema.json

目标路径：

`contracts/security/authorization-check-request.schema.json`

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://contracts.enterprise-ai-platform/security/authorization-check-request.schema.json",
  "title": "Authorization Check Request",
  "type": "object",
  "additionalProperties": false,
  "required": [
    "delegationId",
    "tenantId",
    "userId",
    "runId",
    "manifestHash",
    "authEpoch",
    "action",
    "resource",
    "requestId"
  ],
  "properties": {
    "delegationId": {
      "type": "string",
      "minLength": 16,
      "maxLength": 128
    },
    "tenantId": {
      "$ref": "#/$defs/Identifier"
    },
    "userId": {
      "$ref": "#/$defs/Identifier"
    },
    "runId": {
      "$ref": "#/$defs/Identifier"
    },
    "manifestHash": {
      "type": "string",
      "pattern": "^[0-9a-f]{64}$"
    },
    "authEpoch": {
      "type": "integer",
      "minimum": 0
    },
    "action": {
      "type": "string",
      "minLength": 1,
      "maxLength": 128
    },
    "resource": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "resourceType",
        "resourceId"
      ],
      "properties": {
        "resourceType": {
          "type": "string",
          "minLength": 1
        },
        "resourceId": {
          "$ref": "#/$defs/Identifier"
        }
      }
    },
    "requestId": {
      "type": "string",
      "minLength": 16,
      "maxLength": 128
    }
  },
  "$defs": {
    "Identifier": {
      "type": "string",
      "pattern": "^[1-9][0-9]{0,19}$"
    }
  }
}
```

## 15.4 authorization-check-response.schema.json

目标路径：

`contracts/security/authorization-check-response.schema.json`

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://contracts.enterprise-ai-platform/security/authorization-check-response.schema.json",
  "title": "Authorization Check Response",
  "type": "object",
  "additionalProperties": false,
  "required": [
    "decision",
    "authorizationStatus",
    "evaluatedAt",
    "authEpoch",
    "reasonCode"
  ],
  "properties": {
    "decision": {
      "type": "string",
      "enum": [
        "ALLOW",
        "DENY"
      ]
    },
    "authorizationStatus": {
      "type": "string",
      "enum": [
        "AUTHORIZED",
        "DENIED",
        "REVOKED",
        "EXPIRED",
        "STALE"
      ]
    },
    "evaluatedAt": {
      "type": "string",
      "format": "date-time"
    },
    "authEpoch": {
      "type": "integer",
      "minimum": 0
    },
    "reasonCode": {
      "type": "string",
      "pattern": "^[A-Z][A-Z0-9_]*$",
      "minLength": 1,
      "maxLength": 128,
      "enum": [
        "AUTHORIZATION_VALID",
        "AUTHENTICATION_REQUIRED",
        "TENANT_MISMATCH",
        "ACTION_NOT_REGISTERED",
        "ACTION_DISABLED",
        "PERMISSION_DENIED",
        "RESOURCE_SCOPE_DENIED",
        "RESOURCE_ACCESS_REVOKED",
        "POLICY_DENIED",
        "APPROVAL_REQUIRED",
        "APPROVAL_INVALID",
        "APPROVAL_EXPIRED",
        "APPROVAL_REPLAYED",
        "DELEGATION_INVALID",
        "DELEGATION_EXPIRED",
        "DELEGATION_SCOPE_MISMATCH",
        "AUTHORIZATION_UNAVAILABLE"
      ]
    }
  }
}
```

> **词表真源（`DEC-API-008`）**：`reasonCode` 17 个枚举值（1 ALLOW + 16 DENY）的唯一机器可读真源为
> `contracts/security/auth-reason-codes.yaml`（`SC-016`）；与 `SC-004` Schema 同步校验。

跨字段语义约束：

| decision | authorizationStatus | reasonCode | 语义 |
|---|---|---|---|
| ALLOW | AUTHORIZED | `AUTHORIZATION_VALID` | 允许指定动作 |
| DENY | DENIED / REVOKED / EXPIRED / STALE | 非 `AUTHORIZATION_VALID` | 拒绝 / 撤销 / 过期 / 需重评估 |

不能出现 `ALLOW + REVOKED` 或 `DENY + AUTHORIZATION_VALID` 这种矛盾结果（`SC-004` `allOf` 已强制约束）。

## 15.5 service-identity.schema.json

目标路径：

`contracts/security/service-identity.schema.json`

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://contracts.enterprise-ai-platform/security/service-identity.schema.json",
  "title": "Service Identity",
  "type": "object",
  "additionalProperties": false,
  "required": [
    "serviceId",
    "serviceType",
    "environment"
  ],
  "properties": {
    "serviceId": {
      "type": "string",
      "enum": [
        "java-platform",
        "python-ai-engine"
      ]
    },
    "serviceType": {
      "type": "string",
      "const": "internal-service"
    },
    "environment": {
      "type": "string",
      "enum": [
        "development",
        "test",
        "staging",
        "production"
      ]
    }
  }
}
```

说明：

这是服务身份信息的逻辑结构，不是 mTLS 证书格式定义。

证书签发、SAN、工作负载身份、信任根和证书轮换需要由部署与安全架构定义。

---

# 16. 安全检查矩阵

| 检查项目 | Java | Python | 检查失败处理 |
|---|---|---|---|
| 用户身份认证 | 负责 | 不负责重新认证 | Java 拒绝 |
| Tenant 归属 | 权威判断 | 交叉验证 | 拒绝 |
| Delegation 签发 | 负责 | 不允许签发 | 拒绝 |
| JWS 签名 | 签发并管理密钥 | 验证 | 拒绝 |
| Issuer | 配置可信签发方 | 验证 | 拒绝 |
| Audience | 签发时绑定 | 验证 | 拒绝 |
| Subject/User | 绑定用户 | 验证一致性 | 拒绝 |
| Run 绑定 | 签发时绑定 | 验证 | 拒绝 |
| Manifest Hash | 计算并签发 | 重新计算并验证 | 拒绝 |
| Allowed Actions | 生成最小范围 | 执行时检查 | 拒绝 |
| Resource Scopes | 生成授权范围 | 执行时检查 | 拒绝 |
| Authorization Epoch | 权威维护 | 动态复查 | 重新评估或拒绝 |
| 资源 ACL | 权威判断 | 不得绕过 | 拒绝 |
| 审批消费 | 原子执行 | 调用 Java | 拒绝 |
| 审计记录 | 保存治理记录 | 保存执行记录 | 记录失败 |

---

# 17. 安全审计要求

以下事件应形成安全审计记录：

- Delegation 签发。
- Delegation 验证失败。
- Delegation 过期。
- Delegation 撤销。
- Audience 不匹配。
- Tenant 不匹配。
- Run 绑定不匹配。
- Manifest Hash 不匹配。
- 动作超出委托范围。
- 资源访问被拒绝。
- Authorization Epoch 变化。
- 动态授权拒绝。
- 高风险 Tool 审批创建。
- 审批消费成功或失败。
- 授权服务不可用导致的执行中止。

审计记录至少应能够关联：

- `tenantId`
- `userId`
- `runId`
- `delegationId`
- `action`
- `resourceType`
- `resourceId`
- `reasonCode`
- `occurredAt`
- `traceId`

禁止将以下内容写入普通应用日志：

- Delegation 完整 Token。
- 私钥。
- Provider Key。
- Secret Lease 明文内容。
- 未脱敏的敏感 Tool 参数。

可以记录 Token 的 `jti`、Hash、`kid` 等非秘密关联信息。

---

# 18. 安全决策待确认清单

以下决策不能仅凭本契约草案自动冻结。

| 编号 | 决策事项 | 当前建议 | 影响 |
|---|---|---|---|
| SEC-DEC-001 | Delegation 签名算法 | 采用经过批准的非对称 JWS 算法 | Token 签发与验证 |
| SEC-DEC-002 | 密钥存储 | 私钥由受控密钥管理设施保护 | Java Issuer |
| SEC-DEC-003 | 密钥轮换 | 支持多 `kid` 并行验证与安全退役 | Java/Python |
| SEC-DEC-004 | Token TTL | 短时有效，具体秒数结合执行场景确定 | Delegation |
| SEC-DEC-005 | 时钟偏差 | 明确允许偏差和最大容忍范围 | Token 验证 |
| SEC-DEC-006 | mTLS 身份方案 | 确定证书 SAN 或工作负载身份规范 | 服务通信 |
| SEC-DEC-007 | Authorization Epoch 作用域 | 明确用户、租户、资源版本之间的关系 | 动态授权 |
| SEC-DEC-008 | 授权缓存 TTL | 结合撤销延迟要求确定 | Python |
| SEC-DEC-009 | 撤销通知机制 | MQ 通知与关键动作前主动检查结合 | Java/Python |
| SEC-DEC-010 | Manifest Canonicalization | 确定规范化序列化与 Hash 算法 | Manifest |
| SEC-DEC-011 | Delegation 续期 | 明确续期接口与旧票据失效策略 | 长任务 |
| SEC-DEC-012 | Resource Scope 集合范围 | 明确是否允许受控集合级 Scope | RAG/Tool |
| SEC-DEC-013 | 服务身份环境隔离 | 确保开发、测试、生产身份不可混用 | 部署 |

---

# 19. 安全验收标准

## 19.1 Token 验证

- [ ] 无签名 Token 必须拒绝。
- [ ] 错误签名必须拒绝。
- [ ] 未知 `kid` 必须拒绝。
- [ ] 不受支持的算法必须拒绝。
- [ ] 不可信 Issuer 必须拒绝。
- [ ] Audience 不匹配必须拒绝。
- [ ] 已过期 Token 必须拒绝。
- [ ] 必填 Claims 缺失必须拒绝。
- [ ] `sub` 与 `userId` 不一致必须拒绝。

## 19.2 执行绑定

- [ ] Run 不一致必须拒绝。
- [ ] Tenant 不一致必须拒绝。
- [ ] Manifest Hash 不一致必须拒绝。
- [ ] 动作不在 Allowed Actions 中必须拒绝。
- [ ] 资源不在 Resource Scopes 中必须拒绝。
- [ ] 不允许跨服务使用 Delegation。
- [ ] 不允许通过请求体修改委托主体。

## 19.3 动态授权

- [ ] 用户被禁用后，受保护动作必须拒绝。
- [ ] Tenant 被禁用后，受保护动作必须拒绝。
- [ ] 资源 ACL 被撤销后，相关资源访问必须拒绝。
- [ ] Agent Tool Binding 不允许扩大 Delegation 权限。
- [ ] Tool Policy 不允许扩大用户权限。
- [ ] 授权服务不可用时，受保护动作必须失败关闭。
- [ ] 长时间等待恢复后必须重新检查授权。

## 19.4 审批与副作用

- [ ] 高风险 Tool 必须经过 Java 审批流程。
- [ ] Approval Ticket 必须绑定具体参数 Hash。
- [ ] 同一审批不能被并发消费两次。
- [ ] 审批过期后必须拒绝。
- [ ] 审批撤销后必须拒绝。
- [ ] 外部副作用 UNKNOWN 时不能盲目重试。

---

# 20. 本文档完成状态

| 事项 | 状态 |
|---|---|
| Delegation 概念与职责边界 | 已定义草案 |
| JWS Token 结构 | 已定义草案 |
| Issuer/Audience/Subject | 已定义草案 |
| Tenant/User/Run 绑定 | 已定义草案 |
| Manifest Hash 绑定 | 已定义草案 |
| Allowed Actions | 已定义草案 |
| Resource Scopes | 已定义草案 |
| Authorization Epoch | 已定义草案 |
| Authorization Context | 已定义草案 |
| 动态授权检查请求与响应 | 已定义草案 |
| Service Identity | 已定义草案 |
| 审批票据安全约束 | 已定义原则 |
| JSON Schema | 已提供草案 |
| 签名算法与密钥治理 | 待决策 |
| mTLS 身份规范 | 待决策 |
| TTL 与时钟偏差 | 待决策 |
| 授权缓存与撤销延迟 | 待决策 |
| 实际文件落盘 | 待执行 |
| 自动化校验 | 待执行 |
| 安全决策冻结 | 待确认 |

---

# 21. 下一阶段入口

下一步建议进入：

**CONTRACT-004《Manifest 与执行配置快照契约》**

重点定义：

1. Manifest 的完整结构。
2. AgentVersion 与 WorkflowVersion。
3. Prompt Version。
4. Model Version。
5. Tool Version 与 Tool Binding。
6. Knowledge Base 与 Generation 引用。
7. 配置 Schema Version。
8. Manifest Canonicalization。
9. Manifest Hash 计算。
10. Manifest 与 Delegation 的绑定关系。
11. 运行期间配置不可变规则。
12. 配置快照与动态授权的边界。

必须继续保持：

**Manifest 冻结执行配置；Delegation 委托执行权限；Authorization Context 描述当前授权判断；Java 始终保留最终授权权威。**

本文件是安全契约设计草案，不代表 Delegation 签发、验证、密钥管理或动态授权服务已经实现。