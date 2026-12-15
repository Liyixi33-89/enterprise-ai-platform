# CONTRACT-005：Tool 执行策略、资源范围与安全约束契约

**版本：** V1.0-DRAFT  
**所属阶段：** 07-接口与事件契约  
**所属项目：** Enterprise AI Agent / RAG Platform  
**适用系统：** Java Platform、Python AI Engine  
**契约类型：** Tool 执行安全、授权策略与资源隔离契约  
**状态：** DRAFT  
**上游文档：** ARCH-001～ARCH-013、DB-001～DB-012、CONTRACT-001～CONTRACT-004  
**下游文档：** API-007、API-008、API-009、API-010、API-011、API-012、API-015

---

## 1. 文档目的

本契约定义平台中 Tool 的安全执行模型、权限计算规则、资源范围限制、风险分级、审批流程、网络访问控制、执行隔离和外部副作用处理机制。

Tool 是 Agent 或 Workflow 在运行过程中调用的能力单元，可以包括：

- 平台内置 Tool。
- 企业自定义 Tool。
- HTTP API Tool。
- 数据库查询 Tool。
- 文件处理 Tool。
- MCP Tool。
- 第三方 SaaS Tool。
- Python 沙箱 Tool。
- 具有外部副作用的业务 Tool。

Tool 可以访问数据、调用外部系统或产生业务状态变化，因此不能仅依赖 Agent 配置中的 Tool Binding 作为执行授权。

### 1.1 核心目标

1. 防止越权访问 Tenant、Document、Knowledge Base 和业务资源。
2. 防止 Tool 通过参数注入扩大授权范围。
3. 防止 Agent 通过 Prompt Injection 调用未授权 Tool。
4. 防止 Tool 越权访问内部网络和云元数据服务。
5. 防止高风险操作绕过人工审批。
6. 防止外部副作用在超时或重试时重复发生。
7. 确保每次 Tool 调用可审计、可追踪、可归责。

### 1.2 核心原则

| 原则 | 约束 |
|---|---|
| 最小权限 | 仅授予完成任务所需的最小权限 |
| 多层授权 | 用户、Agent、Tool、Delegation 和资源策略共同约束 |
| 默认拒绝 | 未明确允许的操作一律拒绝 |
| 动态授权 | 每次敏感操作重新检查当前授权 |
| 资源绑定 | 权限绑定具体 Tenant 和资源范围 |
| 网络隔离 | Tool 不得任意访问内部网络 |
| 审批独立 | 高风险审批必须由 Java Platform 管理 |
| 幂等优先 | 外部副作用必须具备明确的幂等策略 |
| 可审计 | 每次执行都能够关联 Run、Tool 和调用主体 |
| Fail Closed | 安全服务不可用时拒绝受保护操作 |

---

## 2. Tool 安全架构与职责边界

### 2.1 Java Platform 职责

Java Platform 负责：

- Tool 定义和版本管理。
- Tool 发布与停用。
- Tool 风险等级管理。
- Tool Policy 管理。
- Agent Tool Binding 管理。
- 用户 Tool 授权管理。
- Tenant 级 Tool 使用策略。
- 资源范围授权。
- 高风险操作审批。
- 审批票据签发和一次性消费。
- 授权撤销和审计。
- Tool 执行策略版本管理。

Java Platform 是业务授权和审批的权威系统。

### 2.2 Python AI Engine 职责

Python AI Engine 负责：

- 接收 Tool 调用请求。
- 验证 Service Identity 和 Delegation。
- 验证 Run 与 Manifest 绑定。
- 执行 Tool 参数 Schema 校验。
- 执行动态授权检查。
- 执行资源范围约束。
- 执行网络和执行环境隔离。
- 调用 Tool Adapter。
- 执行幂等与结果核验。
- 记录 Tool Execution、Attempt 和结果。
- 向 Java 上报运行事实和审计事件。

Python 不得自行授予用户业务权限，不得自行批准高风险操作。

### 2.3 React 职责

React 只调用 Java Public API。

React 不得：

- 直接调用 Python Tool Runtime API。
- 直接向 Python 提交未经 Java 授权的 Tool 定义。
- 自行签发审批票据。
- 自行决定 Tool 风险等级。
- 直接访问 Secret。
- 绕过 Java 修改 Tool Policy。

### 2.4 Tool 执行边界

```text
React
  |
  | Public API
  v
Java Platform
  |
  | 解析 Agent / Tool Binding
  | 当前用户授权检查
  | Policy 检查
  | 审批判断
  | Manifest / Delegation 绑定
  |
  v
Python AI Engine
  |
  | Delegation 校验
  | Tool Schema 校验
  | 动态授权检查
  | Resource Scope 检查
  | Approval Ticket 校验
  | Network / Sandbox 隔离
  |
  v
Tool Adapter
  |
  v
External Resource / Business System
```

---

## 3. Tool 身份与版本模型

### 3.1 Tool 标识

每个 Tool 必须具有稳定标识：

| 字段 | 说明 |
|---|---|
| toolId | Tool 唯一标识 |
| toolVersionId | Tool 发布版本标识 |
| toolCode | Tool 业务编码 |
| toolType | Tool 类型 |
| riskLevel | 风险等级 |
| ownerTenantId | 所属 Tenant，平台级 Tool 可使用平台标识 |
| policyVersionId | Tool Policy 版本 |
| configSchemaVersion | Tool 配置 Schema 版本 |
| contentHash | Tool 定义内容 Hash |

所有 ID 使用字符串。

### 3.2 Tool 类型

建议支持以下枚举：

| 类型 | 说明 |
|---|---|
| BUILTIN | 平台内置 Tool |
| HTTP_API | HTTP API Tool |
| MCP | MCP Tool |
| DATABASE | 数据库访问 Tool |
| FILE | 文件访问 Tool |
| CODE_SANDBOX | 代码沙箱 Tool |
| BUSINESS | 企业业务 Tool |
| CUSTOM | 自定义 Tool |

类型仅用于能力分类，不代表默认授权。

### 3.3 版本不可变

Tool 发布后：

- ToolVersion 不得原地修改。
- PolicyVersion 不得原地修改。
- Schema 变化必须产生新版本。
- Agent Binding 必须引用明确版本。
- Manifest 必须固定 ToolVersion 和 PolicyVersion 引用。
- 历史 Run 不得自动切换至最新 ToolVersion。

### 3.4 Tool 运行时策略

需要区分：

1. Manifest 固化的 Tool 配置版本。
2. 当前仍然有效的安全策略和授权状态。
3. Python 执行环境中的系统级安全限制。

即使历史 Manifest 引用了旧 ToolVersion，也不能绕过当前的紧急停用、资源撤销和安全封禁策略。

---

## 4. Tool 权限判定模型

### 4.1 权限交集

Tool 的最终可执行权限必须满足：

```text
EffectivePermission =
    CurrentUserAuthorization
  ∩ AgentVersionToolBinding
  ∩ ToolPolicy
  ∩ DelegationAllowedActions
  ∩ DelegationResourceScopes
  ∩ CurrentResourceACL
  ∩ TenantToolPolicy
  ∩ EnvironmentSecurityPolicy
```

如果 Tool 需要审批，还必须满足：

```text
ApprovalRequirement = APPROVED_AND_VALID
```

任何一项不满足，拒绝执行。

### 4.2 各权限来源

| 来源 | 权限作用 | 权威主体 |
|---|---|---|
| CurrentUserAuthorization | 用户当前是否有权限 | Java |
| AgentVersionToolBinding | Agent 是否绑定 Tool | Java |
| ToolPolicy | Tool 自身允许的操作 | Java |
| Delegation.allowedActions | 本次 Run 被委托的动作 | Java 签发 |
| Delegation.resourceScopes | 本次 Run 的资源范围 | Java 签发 |
| CurrentResourceACL | 当前资源访问权限 | Java |
| TenantToolPolicy | 租户级 Tool 使用限制 | Java |
| EnvironmentSecurityPolicy | 运行环境安全限制 | 平台安全配置 |
| Approval | 高风险操作审批 | Java |

### 4.3 不允许的行为

- 仅因为 Tool 已绑定 Agent 就允许执行。
- 仅因为 Delegation 包含 `tool.execute` 就允许访问所有 Tool。
- 仅因为用户拥有 Tool 权限就允许访问所有资源。
- 仅因为历史 Manifest 引用某个 Tool 就允许执行。
- 使用客户端传入的 Tenant ID 作为可信授权依据。
- 将模型生成的参数视为用户已授权的参数。
- 以 Python 本地缓存代替必须进行的实时授权检查。

### 4.4 默认拒绝

以下情况必须拒绝：

- 缺少 Tool Policy。
- ToolVersion 不存在。
- Delegation 无效。
- Tenant 不一致。
- Run 不一致。
- Tool 未绑定 Agent。
- Resource Scope 不匹配。
- 当前资源 ACL 拒绝。
- Tool 已被紧急禁用。
- 审批尚未完成。
- 审批票据已消费或过期。
- 安全策略服务不可用。

---

## 5. Action 权限模型

### 5.1 Action 定义

Tool 不应只提供一个笼统的 `execute` 权限。

应将具体动作拆分为可独立授权的 Action。

例如：

| Tool | Action | 说明 |
|---|---|---|
| file_tool | file.read | 读取文件 |
| file_tool | file.write | 写入文件 |
| file_tool | file.delete | 删除文件 |
| database_tool | db.query | 查询数据 |
| database_tool | db.update | 更新数据 |
| http_tool | http.get | 发起 GET |
| http_tool | http.post | 发起 POST |
| crm_tool | crm.customer.read | 查询客户 |
| crm_tool | crm.customer.update | 修改客户 |
| crm_tool | crm.order.create | 创建订单 |
| crm_tool | crm.order.cancel | 取消订单 |

### 5.2 Action 命名

建议格式：

```text
<domain>.<resource>.<operation>
```

例如：

```text
crm.customer.read
crm.customer.update
crm.order.create
crm.order.cancel
knowledge.document.read
file.object.download
file.object.delete
```

Action 必须稳定、可审计，不得直接使用模型自由生成的任意字符串作为授权规则。

### 5.3 Action 分类

| 分类 | 示例 | 默认策略 |
|---|---|---|
| READ | 查询、读取 | 按当前资源权限检查 |
| WRITE | 创建、修改 | 需要明确写入权限 |
| DELETE | 删除 | 高风险评估 |
| EXTERNAL_SIDE_EFFECT | 外部通知、下单 | 需要副作用策略 |
| ADMIN | 修改系统配置 | 禁止普通 Agent 默认执行 |

### 5.4 参数绑定

授权检查必须基于实际执行参数解析出的资源范围。

不得只校验模型声明的资源 ID，而不校验最终发送给外部系统的资源 ID。

例如，模型请求：

```json
{
  "customerId": "customer-001"
}
```

如果执行前参数被修改为：

```json
{
  "customerId": "customer-002"
}
```

必须针对最终参数重新进行授权检查。

---

## 6. Resource Scope 资源范围

### 6.1 设计目标

Resource Scope 用于约束一次 Delegation 或 Tool 调用能够访问的具体资源。

它必须比 Action 更精确。

例如：

```text
Action: crm.customer.read
Resource Scope: tenant-001/customer-001
```

拥有查询客户的动作权限，不代表能够查询任意租户的客户数据。

### 6.2 资源类型

建议支持：

| Resource Type | 示例 |
|---|---|
| tenant | tenant-001 |
| user | user-001 |
| agent | agent-001 |
| workflow | workflow-001 |
| tool | tool-001 |
| knowledge_base | kb-001 |
| document | doc-001 |
| generation | generation-001 |
| file | file-001 |
| conversation | conversation-001 |
| model | model-001 |
| business_resource | order-001 |
| external_endpoint | endpoint-001 |

### 6.3 Scope 数据结构

```json
{
  "resourceScopes": [
    {
      "resourceType": "business_resource",
      "resourceIds": [
        "customer-001",
        "customer-002"
      ],
      "operations": [
        "crm.customer.read"
      ]
    }
  ]
}
```

### 6.4 Scope 规则

1. 必须明确资源类型。
2. 必须明确允许的资源标识或受控范围表达式。
3. 必须明确允许的 Action。
4. 不允许跨 Tenant 扩大资源范围。
5. 不允许将空资源列表解释为全部资源。
6. 不允许使用无边界通配符。
7. 资源范围必须与 Delegation 和当前 ACL 同时匹配。
8. 资源 ID 必须在执行时重新校验。

### 6.5 范围表达式

如果需要支持资源集合、组织范围或层级范围，应使用经过定义的 Scope 类型，而不是任意字符串表达式。

建议枚举：

| Scope Type | 说明 |
|---|---|
| EXACT | 明确资源 ID 集合 |
| TENANT | 当前 Tenant 下指定资源类型 |
| ORGANIZATION | 指定组织及授权的子组织 |
| OWNED | 当前用户拥有的资源 |
| FILTERED | 受控条件表达式 |

`TENANT`、`ORGANIZATION`、`OWNED` 和 `FILTERED` 必须由 Java 授权服务解释。

Python 不得自行解析并扩大这些范围。

### 6.6 Scope 优先级

如果多个策略存在冲突，采用拒绝优先原则。

```text
Explicit DENY > Explicit ALLOW > Default DENY
```

不允许通过低优先级策略覆盖高优先级拒绝规则。

---

## 7. Tool 风险等级

### 7.1 风险分类

建议分为四级：

| 等级 | 名称 | 典型操作 |
|---|---|---|
| R0 | LOW | 无副作用计算、只读公开信息 |
| R1 | MODERATE | 读取受控业务数据、生成临时文件 |
| R2 | HIGH | 修改业务数据、发送外部消息 |
| R3 | CRITICAL | 删除关键数据、资金相关操作、权限变更 |

### 7.2 风险判定原则

风险等级应根据实际操作能力决定，而不是根据 Tool 名称决定。

例如：

- `crm_tool` 只读客户信息可能是 R1。
- `crm_tool` 修改客户信息可能是 R2。
- `crm_tool` 删除客户主数据可能是 R3。

同一个 Tool 的不同 Action 可以具有不同风险等级。

### 7.3 风险等级约束

| 风险等级 | 默认授权策略 | 审批要求 |
|---|---|---|
| R0 | 明确授权即可 | 通常不需要 |
| R1 | 需要资源 ACL | 根据租户策略 |
| R2 | 强授权与副作用控制 | 默认要求审批，允许受控例外 |
| R3 | 严格授权和独立审批 | 必须审批 |

R2 和 R3 的最终审批规则必须由平台安全策略与 Tenant Policy 共同决定。

对于资金、权限、不可逆删除等特定操作，不能仅通过普通 Agent 配置降低风险等级。

### 7.4 风险等级不能由模型决定

风险等级必须来自 Java 管理的 Tool Action Policy。

模型输出、Prompt 文本、Tool 参数均不得降低风险等级。

---

## 8. Approval 高风险审批机制

### 8.1 审批权威

Java Platform 是审批的唯一权威系统。

Python AI Engine 不得：

- 自行创建已批准状态。
- 自行签发审批票据。
- 将 LangGraph interrupt 视为审批。
- 通过模型回答“用户已经同意”来替代审批。
- 复用已消费的审批票据。

### 8.2 审批流程

```text
Python Tool Runtime
       |
       | 发现需要审批的 Action
       v
Java Approval API
       |
       | 创建审批请求
       v
React 审批工作台
       |
       | 用户完成审批
       v
Java Platform
       |
       | 记录审批决定
       | 签发受限 Approval Ticket
       v
Python Tool Runtime
       |
       | 消费审批票据
       | 校验参数 Hash
       | CAS 一次性消费
       v
Tool Adapter
```

### 8.3 Approval Ticket 绑定字段

建议结构：

```json
{
  "approvalTicketId": "approval-ticket-001",
  "tenantId": "tenant-001",
  "runId": "run-001",
  "toolId": "tool-001",
  "toolVersionId": "tool-version-001",
  "action": "crm.order.cancel",
  "resourceScopeHash": "sha256:...",
  "argumentsHash": "sha256:...",
  "manifestHash": "sha256:...",
  "approvedBy": "user-001",
  "issuedAt": "2026-12-15T08:00:00Z",
  "expiresAt": "2026-12-15T08:05:00Z",
  "jti": "unique-ticket-id"
}
```

以上字段为建议结构，最终 Schema 由后续安全契约定义。

### 8.4 参数绑定

审批必须绑定实际执行参数。

如果审批通过后发生以下变化，原审批不得直接复用：

- Tool ID 变化。
- ToolVersion 变化。
- Action 变化。
- Resource Scope 变化。
- 关键业务参数变化。
- Manifest Hash 变化。

应重新申请审批。

### 8.5 一次性消费

Approval Ticket 必须通过 Java 审批服务执行原子 CAS 消费。

消费条件至少包括：

- 票据存在。
- 票据属于当前 Tenant。
- Run 一致。
- Tool 和 Action 一致。
- Resource Scope Hash 一致。
- Arguments Hash 一致。
- Manifest Hash 一致。
- 票据未过期。
- 票据未撤销。
- 票据尚未消费。

消费成功后才能执行受审批保护的外部副作用。

### 8.6 审批与执行之间的撤销

审批通过不代表执行时仍然有权限。

执行前必须再次检查：

- 当前用户权限。
- 当前资源 ACL。
- Tool 当前安全状态。
- Delegation 状态。
- 资源是否已撤销。
- 审批票据是否仍有效。

---

## 9. Network Egress 网络访问控制

### 9.1 设计目标

Tool 不能任意访问网络。

特别需要防止：

- SSRF。
- 内部管理接口探测。
- 云元数据访问。
- 未授权外部域名访问。
- DNS Rebinding。
- 私有 IP 绕过。
- 恶意重定向。
- 通过代理绕过出口规则。

### 9.2 网络访问策略

建议每个 HTTP/MCP Tool 绑定独立 Network Policy。

示例：

```json
{
  "networkPolicy": {
    "allowedSchemes": [
      "https"
    ],
    "allowedHosts": [
      "api.example.com"
    ],
    "allowedPorts": [
      443
    ],
    "allowPrivateNetworks": false,
    "allowRedirects": false,
    "maxResponseBytes": 10485760,
    "timeoutSeconds": 15
  }
}
```

### 9.3 强制限制

默认禁止访问：

- Loopback 地址。
- RFC1918 私有地址空间。
- Link-local 地址。
- 云平台元数据服务地址。
- Kubernetes 管理接口。
- 数据库管理端口。
- Redis、消息队列和内部控制面端口。
- 未授权的内部域名。

如确实需要内部服务访问，必须使用独立的服务身份、明确目标范围和专用 Network Policy，不得通过普通 HTTP Tool 绕过隔离。

### 9.4 DNS 与 IP 校验

网络访问必须：

1. 校验原始 URL Scheme。
2. 校验 Host Allowlist。
3. 解析 DNS。
4. 校验解析结果是否属于允许地址范围。
5. 在实际连接时防止 DNS 解析结果被替换。
6. 每次重定向重新执行完整校验。
7. 禁止通过 IP 表示形式绕过 Host Policy。

默认关闭重定向。

如果业务必须支持重定向，每一跳都必须重新检查 Host、IP、端口和协议。

### 9.5 出口代理

生产环境建议使用受控 Egress Gateway。

Python Tool Runtime 不应拥有任意出站网络权限。

网络策略应能限制：

- 目标域名。
- 目标 IP。
- 目标端口。
- 协议。
- 请求大小。
- 响应大小。
- 连接超时。
- 总请求时长。

---

## 10. Secret 与凭据管理

### 10.1 基本规则

Tool 不得把 Secret 保存在：

- Manifest 明文。
- Prompt 内容。
- Agent 描述。
- Tool 参数。
- 普通日志。
- MQ 消息正文。
- SSE 事件。
- 错误响应。

### 10.2 Secret Reference

Tool 配置只保存受控引用：

```json
{
  "credential": {
    "secretRefId": "secret-ref-001",
    "purpose": "external-api-auth"
  }
}
```

### 10.3 Secret Lease

Python 获取 Secret 时必须使用受控 Secret Lease。

Lease 至少应绑定：

- Tenant。
- Run。
- Tool。
- Action。
- Secret Reference。
- Service Identity。
- 过期时间。
- 使用范围。

### 10.4 Secret 使用限制

- 只在执行所需的最小时间内持有。
- 不允许将 Secret 返回模型。
- 不允许将 Secret 注入 Prompt。
- 不允许通过 Tool 输出暴露 Secret。
- 不允许记录完整 Secret。
- 不允许跨 Tenant 使用。
- 访问失败时不得降级为无授权访问。

---

## 11. Tool 参数与输出安全

### 11.1 输入校验

每次 Tool 调用必须按照 Manifest 固定的 Input Schema 校验参数。

校验内容包括：

- 必填字段。
- 类型。
- 长度。
- 数值范围。
- 枚举。
- 格式。
- 嵌套对象。
- 数组大小。
- 资源 ID 格式。
- 业务不变量。

禁止仅依赖模型输出的 JSON 格式正确性。

### 11.2 参数规范化

参数校验前应进行确定性解析和规范化。

必须避免：

- 重复 JSON 属性名。
- 类型混淆。
- 超大数值。
- Unicode 混淆。
- 路径穿越。
- SQL 注入。
- 命令注入。
- URL 注入。
- 参数覆盖。
- 未声明字段。

对于具有外部副作用的 Tool，规范化后的实际参数必须用于 Arguments Hash。

### 11.3 输出校验

Tool 输出应执行：

- Output Schema 校验。
- 大小限制。
- 敏感信息检测。
- Secret 脱敏。
- 错误信息过滤。
- 必要的内容安全检查。

Tool 输出不能自动成为新的授权凭证。

### 11.4 Prompt Injection 防护

来自以下位置的内容均属于不可信数据：

- 网页。
- 文件。
- 用户上传文档。
- 检索结果。
- 第三方 API。
- MCP Tool 返回值。
- Tool 输出。

不可信内容不得修改：

- Delegation。
- Tool Policy。
- Agent Tool Binding。
- Resource Scope。
- 审批状态。
- 系统级安全规则。

模型受到 Prompt Injection 影响时，最终 Tool 执行层仍必须执行独立授权和参数校验。

---

## 12. 执行隔离与沙箱安全

### 12.1 隔离要求

Python AI Engine 应将不同风险的 Tool 放入不同的执行隔离等级。

建议分为：

| 隔离等级 | 使用场景 |
|---|---|
| ISOLATION-0 | 纯计算、无外部访问 |
| ISOLATION-1 | 受控文件读写 |
| ISOLATION-2 | 受控网络访问 |
| ISOLATION-3 | 第三方代码或高风险业务操作 |

### 12.2 沙箱约束

对于 CODE_SANDBOX：

- 不允许默认访问宿主机文件系统。
- 不允许默认访问容器运行时 Socket。
- 不允许访问宿主机凭据。
- 不允许访问其他 Tenant 的数据目录。
- 不允许访问 Kubernetes Service Account Token。
- 不允许访问未授权环境变量。
- 不允许执行未经授权的系统级操作。
- 必须限制 CPU、Memory、Disk、进程数和执行时间。

### 12.3 资源配额

建议配置：

| 配额 | 约束 |
|---|---|
| CPU | 最大 CPU 配额 |
| Memory | 最大内存 |
| Disk | 临时磁盘空间 |
| Process | 最大进程数量 |
| File Size | 单文件最大尺寸 |
| Output Size | 输出最大字节数 |
| Execution Time | 最大执行时间 |
| Network | 出口流量与连接数 |

具体数值由部署和租户策略决定，不在本契约中固定。

---

## 13. 外部副作用与幂等性

### 13.1 副作用分类

| 类别 | 示例 | 默认策略 |
|---|---|---|
| PURE | 纯计算 | 可按规则重试 |
| READ_ONLY | 只读查询 | 可按规则重试 |
| IDEMPOTENT_WRITE | 幂等写入 | 使用稳定幂等键 |
| NON_IDEMPOTENT_WRITE | 非幂等写入 | 必须有结果核验机制 |
| IRREVERSIBLE | 不可逆操作 | 强审批与严格恢复 |

### 13.2 Idempotency Key

外部副作用 Tool 应使用稳定 Idempotency Key。

建议：

```text
SHA256(
  tenantId
  + runId
  + toolVersionId
  + action
  + logicalOperationId
)
```

`logicalOperationId` 必须在同一逻辑操作的重试过程中保持不变。

不得简单使用每次 Attempt 的随机 ID，否则无法防止同一逻辑操作被重复执行。

### 13.3 执行记录

建议每次调用记录：

- toolExecutionId。
- runId。
- tenantId。
- toolId。
- toolVersionId。
- action。
- argumentsHash。
- resourceScopeHash。
- approvalTicketId。
- idempotencyKey。
- attemptNumber。
- externalRequestId。
- executionStatus。
- startedAt。
- completedAt。

### 13.4 UNKNOWN 处理

外部系统调用超时，不代表外部操作没有发生。

如果无法确定外部副作用是否成功：

```text
executionStatus = UNKNOWN
```

必须：

1. 停止自动重放。
2. 保存外部请求标识。
3. 记录超时和结果不确定事实。
4. 使用外部系统查询接口核验。
5. 在确认未执行后，才允许按幂等策略重试。
6. 确认已执行后，记录成功事实。
7. 无法核验时进入人工处理流程。

禁止将 UNKNOWN 当作 FAILED 后直接重新执行。

### 13.5 补偿机制

对于支持补偿的业务操作，应明确：

- 原操作。
- 补偿操作。
- 补偿适用条件。
- 补偿执行权限。
- 补偿幂等键。
- 补偿结果记录。

补偿操作不是回滚事务的同义词，不能保证外部系统恢复到完全相同的原始状态。

---

## 14. 超时、重试与熔断

### 14.1 超时层级

至少应区分：

- Tool 总执行超时。
- 单次 Attempt 超时。
- 网络连接超时。
- 网络读取超时。
- 外部业务处理超时。
- 授权服务超时。
- 审批服务超时。

### 14.2 重试原则

| 操作类型 | 重试策略 |
|---|---|
| PURE | 可以受控重试 |
| READ_ONLY | 可以受控重试 |
| IDEMPOTENT_WRITE | 必须携带稳定幂等键 |
| NON_IDEMPOTENT_WRITE | 先核验外部结果 |
| IRREVERSIBLE | 禁止自动重放 |

### 14.3 重试约束

- 不能超过 Manifest 固定的重试上限。
- 不能突破系统级重试上限。
- 不能绕过授权检查。
- 每次敏感重试都要重新检查当前授权。
- 已撤销权限不得因重试继续执行。
- UNKNOWN 不允许直接自动重试。

### 14.4 熔断

当外部依赖持续失败时，应通过熔断机制阻止持续调用。

熔断只控制调用可用性，不代表授权发生变化。

---

## 15. Tool 生命周期与紧急撤销

### 15.1 Tool 状态

建议状态：

| 状态 | 说明 |
|---|---|
| DRAFT | 草稿 |
| VALIDATING | 校验中 |
| PUBLISHED | 已发布 |
| DISABLED | 已停用 |
| REVOKED | 已撤销 |
| DEPRECATED | 已废弃 |
| ARCHIVED | 已归档 |

### 15.2 紧急撤销

出现以下情况时，平台可以紧急撤销 Tool：

- Tool 发现安全漏洞。
- 第三方 API 凭据泄露。
- Tool 访问越权。
- 外部系统存在风险。
- Tool 行为违反租户安全策略。
- 供应链安全事件。

撤销后：

- 新执行必须拒绝。
- 未开始的待执行调用必须重新检查。
- 活动中的执行按风险策略终止或隔离。
- 已发生的外部副作用不能假设自动撤销。
- 已完成的执行事实必须保留审计记录。

### 15.3 版本兼容与撤销

Manifest 固定历史 ToolVersion 不代表历史版本永远有权执行。

安全撤销优先于历史版本兼容。

---

## 16. Tool 执行状态机

### 16.1 状态定义

建议状态：

| 状态 | 说明 |
|---|---|
| CREATED | 调用记录已创建 |
| VALIDATING | 参数和策略校验中 |
| AUTHORIZING | 当前授权检查中 |
| WAITING_APPROVAL | 等待审批 |
| READY | 满足执行条件 |
| RUNNING | 正在执行 |
| SUCCEEDED | 执行成功 |
| FAILED | 明确执行失败 |
| UNKNOWN | 外部结果不确定 |
| CANCELLED | 已取消 |
| REJECTED | 安全策略拒绝 |
| COMPENSATING | 正在执行补偿 |
| COMPENSATED | 补偿完成 |

### 16.2 典型流转

```text
CREATED
   |
VALIDATING
   |
AUTHORIZING
   |
   +----> REJECTED
   |
   +----> WAITING_APPROVAL
   |              |
   |              v
   |            READY
   |
   v
 READY
   |
 RUNNING
   |
   +----> SUCCEEDED
   |
   +----> FAILED
   |
   +----> UNKNOWN
   |
   +----> CANCELLED
```

### 16.3 状态约束

- `SUCCEEDED` 只能在执行结果得到确认后进入。
- `FAILED` 必须代表已确认失败。
- `UNKNOWN` 代表结果不确定。
- `REJECTED` 代表安全或授权条件不满足。
- `CANCELLED` 不代表外部副作用一定未发生。
- 补偿执行必须形成独立记录。

---

## 17. Tool 审计事件

建议定义以下事件：

| 事件 | 说明 |
|---|---|
| ToolExecutionCreated | Tool 调用记录创建 |
| ToolAuthorizationGranted | 授权通过 |
| ToolAuthorizationDenied | 授权拒绝 |
| ToolApprovalRequested | 审批请求创建 |
| ToolApprovalGranted | 审批通过 |
| ToolApprovalRejected | 审批拒绝 |
| ToolExecutionStarted | 开始执行 |
| ToolExecutionSucceeded | 执行成功 |
| ToolExecutionFailed | 执行失败 |
| ToolExecutionUnknown | 外部结果不确定 |
| ToolExecutionCancelled | 执行取消 |
| ToolPolicyRevoked | 策略撤销 |
| ToolVersionDisabled | Tool 版本停用 |
| ToolCompensationStarted | 开始补偿 |
| ToolCompensationCompleted | 补偿完成 |

事件应遵循 CONTRACT-002、DB-011 和 API-012 的统一事件 Envelope。

事件不得包含 Secret 明文、完整凭据、未经脱敏的敏感参数或完整外部请求体。

---

## 18. API 契约建议

本节只定义职责与建议路径，不代表接口已实现。

### 18.1 Java Public API

建议：

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | `/api/v1/tools` | 查询 Tool |
| POST | `/api/v1/tools` | 创建 Tool |
| GET | `/api/v1/tools/{toolId}` | 查询 Tool 详情 |
| POST | `/api/v1/tools/{toolId}/versions` | 创建 ToolVersion |
| POST | `/api/v1/tools/{toolId}/publish` | 发布 Tool |
| POST | `/api/v1/tools/{toolId}/disable` | 停用 Tool |
| POST | `/api/v1/tools/{toolId}/revoke` | 紧急撤销 |
| GET | `/api/v1/tools/{toolId}/policies` | 查询策略 |
| PUT | `/api/v1/tools/{toolId}/policies` | 更新策略 |
| POST | `/api/v1/tool-approvals` | 创建审批请求 |
| POST | `/api/v1/tool-approvals/{approvalId}/approve` | 批准 |
| POST | `/api/v1/tool-approvals/{approvalId}/reject` | 拒绝 |

管理配置的更新与发布应遵循 API-001 的版本控制和 If-Match 规则。

高风险写操作必须使用 Idempotency-Key。

### 18.2 Java Internal API

建议：

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/internal/v1/authorizations/check` | 动态授权 |
| POST | `/internal/v1/approvals/tool-requests` | 创建 Tool 审批 |
| POST | `/internal/v1/approvals/tool-tickets/consume` | 一次性消费审批票据 |
| POST | `/internal/v1/secrets/leases` | 申请 Secret Lease |
| POST | `/internal/v1/tool-policies/check` | 检查 Tool 策略 |

### 18.3 Python Internal API

建议：

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/internal/v1/tool-executions` | 创建 Tool 执行 |
| GET | `/internal/v1/tool-executions/{executionId}` | 查询执行记录 |
| POST | `/internal/v1/tool-executions/{executionId}/cancel` | 取消执行 |
| POST | `/internal/v1/tool-executions/{executionId}/reconcile` | 核验 UNKNOWN 结果 |

### 18.4 接口安全要求

- 内部接口使用服务身份认证。
- 服务间通信采用受控安全通道。
- 用户权限必须通过 Delegation 和 Java 授权服务校验。
- 不允许 React 直接调用 Python 内部接口。
- 不允许 Python 自行消费审批结果。
- 不允许通过客户端字段覆盖服务端 Tenant 和 User 身份。

---

## 19. 错误码建议

以下错误码为建议注册项，最终由统一错误码契约维护。

| 错误码 | 说明 |
|---|---|
| TOOL_NOT_FOUND | Tool 不存在 |
| TOOL_VERSION_UNAVAILABLE | Tool 版本不可用 |
| TOOL_DISABLED | Tool 已停用 |
| TOOL_REVOKED | Tool 已撤销 |
| TOOL_NOT_BOUND | Agent 未绑定 Tool |
| TOOL_ACTION_NOT_ALLOWED | Action 不允许 |
| TOOL_POLICY_MISSING | Tool Policy 缺失 |
| TOOL_POLICY_DENIED | Tool Policy 拒绝 |
| TOOL_RESOURCE_SCOPE_DENIED | 资源范围不允许 |
| TOOL_RESOURCE_ACCESS_REVOKED | 资源访问已撤销 |
| TOOL_SCHEMA_INVALID | 参数 Schema 校验失败 |
| TOOL_ARGUMENTS_HASH_MISMATCH | 参数 Hash 不匹配 |
| TOOL_APPROVAL_REQUIRED | 需要审批 |
| TOOL_APPROVAL_REJECTED | 审批被拒绝 |
| TOOL_APPROVAL_EXPIRED | 审批已过期 |
| TOOL_APPROVAL_CONSUMED | 审批票据已消费 |
| TOOL_APPROVAL_BINDING_MISMATCH | 审批绑定不匹配 |
| TOOL_NETWORK_DENIED | 网络访问被拒绝 |
| TOOL_EGRESS_POLICY_DENIED | 出口策略拒绝 |
| TOOL_SECRET_LEASE_DENIED | Secret Lease 申请失败 |
| TOOL_SANDBOX_LIMIT_EXCEEDED | 沙箱资源限制超出 |
| TOOL_EXECUTION_TIMEOUT | Tool 执行超时 |
| TOOL_EXECUTION_UNKNOWN | 外部副作用结果不确定 |
| TOOL_IDEMPOTENCY_CONFLICT | 幂等请求冲突 |
| TOOL_RETRY_NOT_ALLOWED | 当前状态不允许重试 |
| TOOL_AUTHORIZATION_UNAVAILABLE | 授权服务不可用 |

错误响应遵循 CONTRACT-002 的统一格式。

---

## 20. 安全测试要求

### 20.1 权限测试

- [ ] 未绑定 Tool 时拒绝调用。
- [ ] 用户没有 Action 权限时拒绝调用。
- [ ] Delegation 缺少 Action 时拒绝调用。
- [ ] Resource Scope 不匹配时拒绝调用。
- [ ] 跨 Tenant 访问时拒绝调用。
- [ ] 资源 ACL 撤销后拒绝调用。
- [ ] Tool 被紧急撤销后拒绝调用。
- [ ] 授权服务不可用时失败关闭。

### 20.2 审批测试

- [ ] R2/R3 Action 按策略触发审批。
- [ ] 模型声称用户已批准时仍要求真实审批。
- [ ] 修改 Arguments 后原票据不能使用。
- [ ] 修改 Resource Scope 后原票据不能使用。
- [ ] 修改 Manifest Hash 后原票据不能使用。
- [ ] 过期票据不能消费。
- [ ] 已消费票据不能重复消费。
- [ ] 并发消费只能成功一次。
- [ ] 审批后权限撤销时执行被拒绝。

### 20.3 网络安全测试

- [ ] 禁止访问 Loopback。
- [ ] 禁止访问私有地址。
- [ ] 禁止访问云元数据地址。
- [ ] 禁止未授权域名。
- [ ] DNS 解析结果变更不能绕过策略。
- [ ] 重定向目标必须重新校验。
- [ ] 非允许协议和端口必须拒绝。
- [ ] 不允许通过代理绕过出口策略。

### 20.4 参数安全测试

- [ ] 未声明参数被拒绝。
- [ ] 重复 JSON 属性名被拒绝。
- [ ] 参数类型混淆被拒绝。
- [ ] 资源 ID 被篡改后重新授权检查。
- [ ] 超大参数和超大输出被限制。
- [ ] Secret 不出现在输出和日志。
- [ ] Prompt Injection 无法修改 Tool 权限。

### 20.5 副作用测试

- [ ] 同一逻辑操作重试使用相同幂等键。
- [ ] 超时后结果不确定时进入 UNKNOWN。
- [ ] UNKNOWN 不会被直接自动重放。
- [ ] 外部结果核验后才能决定后续处理。
- [ ] 补偿操作具有独立记录和幂等控制。

---

## 21. 与其他契约的关系

| 契约 | 本契约依赖 |
|---|---|
| CONTRACT-001 | 契约产物目录和管理规范 |
| CONTRACT-002 | 公共 Schema 和统一响应 |
| CONTRACT-003 | Delegation、Authorization Context |
| CONTRACT-004 | Manifest、ToolVersion、PolicyVersion、Hash |
| CONTRACT-006 | 后续执行环境与隔离相关契约（如规划） |
| API-007 | Tool 管理、Binding 与版本 |
| API-008 | Run、取消、恢复 |
| API-009 | 审批、Usage 和审计 |
| API-010 | Python 内部执行接口 |
| API-011 | 执行回调与事件 |
| API-012 | Outbox、Inbox 和事件 Envelope |
| API-015 | 错误码、异常和重试规范 |

### 21.1 关键一致性约束

1. ToolVersion 必须与 Manifest 中的版本引用一致。
2. Tool PolicyVersion 必须能够定位到对应配置版本。
3. Delegation 必须限制本次 Run 的 Action 和 Resource Scope。
4. Approval Ticket 必须绑定 Manifest Hash。
5. Approval Ticket 必须绑定实际 Arguments Hash。
6. Tool 执行前必须动态检查授权。
7. RAG、File 和 Business Resource 的 ACL 不能由 Tool 绕过。
8. 外部副作用 UNKNOWN 必须与 Run 状态和审计记录保持一致。

---

## 22. 待确认决策

以下内容为候选决策，不代表已经正式冻结。

| 决策编号 | 决策主题 | 候选方案 | 建议 |
|---|---|---|---|
| TOOL-DEC-001 | 风险等级体系 | 三级 / 四级 / 五级 | 四级 |
| TOOL-DEC-002 | R2 默认审批 | 强制 / 按租户策略 | 默认要求，允许受控例外 |
| TOOL-DEC-003 | R3 审批 | 单人 / 双人 / 多人 | 至少独立审批，特定操作双人审批 |
| TOOL-DEC-004 | Resource Scope | ID 集合 / 类型化表达式 | 类型化 Scope |
| TOOL-DEC-005 | Network Egress | 直接访问 / Egress Gateway | 生产环境受控 Gateway |
| TOOL-DEC-006 | Tool 隔离 | 进程隔离 / 容器隔离 / 微虚拟机 | 按风险分级 |
| TOOL-DEC-007 | Secret Lease | 固定 TTL / 动态 TTL | 短 TTL |
| TOOL-DEC-008 | Approval Ticket TTL | 固定 / 策略决定 | 短 TTL，策略决定 |
| TOOL-DEC-009 | UNKNOWN 核验 | 自动查询 / 人工介入 | 自动核验优先，人工兜底 |
| TOOL-DEC-010 | 幂等键生成 | Attempt ID / Logical Operation ID | Logical Operation ID |
| TOOL-DEC-011 | 紧急撤销 | 仅阻止新调用 / 同时中止活动调用 | 根据风险等级中止 |
| TOOL-DEC-012 | 工具输出审查 | Schema / Schema + 敏感检测 | 两者结合 |
| TOOL-DEC-013 | 内部网络访问 | 完全禁止 / 独立服务身份白名单 | 独立白名单 |

### 22.1 决策落地要求

正式冻结后，应同步更新：

- Tool Policy Schema。
- ToolVersion Schema。
- Approval Ticket Schema。
- Manifest Tool 引用 Schema。
- Delegation Resource Scope Schema。
- Java Tool Management API。
- Python Tool Runtime API。
- 安全测试用例。
- 对应 ADR / DEC 记录。

---

## 23. 后续机器可读契约产物

建议新增：

```text
contracts/
└── security/
    ├── tool-policy.schema.json
    ├── tool-action-policy.schema.json
    ├── resource-scope.schema.json
    ├── approval-ticket.schema.json
    ├── approval-consume-request.schema.json
    ├── approval-consume-response.schema.json
    ├── secret-lease-request.schema.json
    ├── secret-lease-response.schema.json
    └── network-egress-policy.schema.json

contracts/
└── tools/
    ├── tool-definition.schema.json
    ├── tool-version.schema.json
    ├── tool-binding.schema.json
    ├── tool-execution-request.schema.json
    ├── tool-execution-result.schema.json
    ├── tool-execution-event.schema.json
    └── tool-idempotency.schema.json
```

测试数据建议：

```text
contracts/
└── compatibility/
    └── tool-fixtures/
        ├── valid/
        │   ├── read-only-tool.json
        │   ├── approved-write-tool.json
        │   └── restricted-network-tool.json
        └── invalid/
            ├── cross-tenant-scope.json
            ├── missing-action.json
            ├── wildcard-resource.json
            ├── expired-approval.json
            └── secret-in-manifest.json
```

上述为待创建文件清单，不代表文件已经写入仓库。

---

## 24. 文档结论

CONTRACT-005 确立以下约束：

1. Tool Binding 不等于执行授权。
2. Tool 权限必须由当前用户授权、Agent Binding、Tool Policy、Delegation、Resource Scope 和当前资源 ACL 共同决定。
3. Action 必须细化到具体操作，不得依赖笼统的 `tool.execute`。
4. Resource Scope 必须明确 Tenant、资源类型、资源标识和允许动作。
5. Tool 风险等级由平台策略确定，模型不得修改。
6. 高风险审批由 Java Platform 负责，必须绑定实际参数和 Manifest Hash。
7. 审批票据必须原子一次性消费。
8. 网络访问必须使用明确的出口策略，默认拒绝内部网络和未授权目标。
9. Secret 只能通过受控 Reference 和短期 Lease 使用。
10. Tool 输入和输出必须执行 Schema、安全与敏感数据校验。
11. 高风险 Tool 必须运行在受控隔离环境中。
12. 外部副作用必须具有幂等策略和 UNKNOWN 核验流程。
13. 紧急撤销优先于历史版本兼容。
14. 所有 Tool 执行必须能够关联 Run、Manifest、Delegation、ToolVersion 和审计事件。

**最终职责边界：**

- Java Platform：管理 Tool、Policy、授权、审批和资源访问决策。
- Python AI Engine：验证约束并在隔离环境中执行 Tool。
- Delegation：限定本次 Run 可执行的动作与资源范围。
- Manifest：固定 Tool 配置版本，不授予动态权限。
- Approval Service：对需要人工确认的高风险操作进行独立授权。
- External System：执行真实业务操作，其结果必须经过核验并形成可审计事实。

本文件属于 V1.0-DRAFT 契约设计，不代表 JSON Schema、API、沙箱、网络策略或审批代码已经实现。