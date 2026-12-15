# CONTRACT-006：Tool Adapter、MCP 与外部系统连接器契约

**版本：** V1.0-DRAFT  
**所属阶段：** 07-接口与事件契约  
**所属项目：** Enterprise AI Agent / RAG Platform  
**适用系统：** Java Platform、Python AI Engine  
**契约类型：** Tool Adapter、MCP 与外部系统连接器集成契约  
**状态：** DRAFT  
**上游文档：** ARCH-001～ARCH-013、DB-001～DB-012、CONTRACT-001～CONTRACT-005  
**下游文档：** API-007、API-008、API-009、API-010、API-011、API-012、API-015

---

## 1. 文档目的

本契约定义平台如何统一接入和执行不同类型的 Tool，重点规范：

1. Tool Adapter 的统一抽象接口。
2. MCP Server 的发现、连接、能力读取和调用。
3. HTTP API、数据库、文件、企业业务系统等外部连接器。
4. 连接器配置、版本和生命周期。
5. 连接器认证、凭据注入和 Secret Lease。
6. 不同协议之间的参数与结果转换。
7. 连接器超时、重试、幂等和错误处理。
8. 连接器安全隔离、网络访问和资源控制。
9. 连接器执行审计与可观测性。
10. 连接器兼容性和扩展机制。

本契约的目标是让 Python AI Engine 可以使用统一执行接口承载不同实现，而不让 Agent、Workflow 或上层业务逻辑依赖某个具体协议。

### 1.1 核心原则

| 原则 | 约束 |
|---|---|
| 统一接口 | 不同连接器通过统一 Adapter 接口执行 |
| 协议隔离 | Agent 不直接依赖 HTTP、MCP 或 SDK 实现 |
| 安全继承 | 连接器不得绕过 CONTRACT-005 |
| 配置权威 | Java 管理连接器定义、配置和发布 |
| 执行权威 | Python 管理连接器运行时执行事实 |
| 版本固定 | Manifest 引用明确的连接器版本 |
| 凭据隔离 | Secret 不进入 Manifest 和普通调用参数 |
| 最小权限 | 连接器只获得必要的资源和操作权限 |
| 可替换 | 连接器实现可以替换，但契约保持稳定 |
| 可审计 | 每次连接和调用均可追踪 |

---

## 2. 总体架构与职责边界

### 2.1 三层结构

连接器采用三层结构：

```text
┌─────────────────────────────────────────┐
│              Java Platform              │
│                                         │
│ Connector Definition                    │
│ Connector Configuration                │
│ Connector Version                      │
│ Connector Credential Reference         │
│ Connector Policy                       │
│ Connector Publish / Disable             │
└───────────────────┬─────────────────────┘
                    │
                    │ Manifest / Delegation
                    ▼
┌─────────────────────────────────────────┐
│              Python AI Engine           │
│                                         │
│             Tool Runtime                │
│                    │                    │
│              Adapter Registry           │
│                    │                    │
│        ┌───────────┼───────────┐         │
│        ▼           ▼           ▼         │
│    HTTP Adapter  MCP Adapter  SDK Adapter│
│        │           │           │         │
│        └───────────┼───────────┘         │
│                    │                    │
│             Execution Sandbox           │
└────────────────────┬────────────────────┘
                     │
                     ▼
            External Systems
```

### 2.2 Java Platform 职责

Java Platform 负责：

- Connector 定义和注册。
- Connector 类型管理。
- Connector 配置和版本管理。
- Connector 能力元数据管理。
- Connector 凭据引用管理。
- Connector Policy 管理。
- Connector 发布、停用和撤销。
- Tenant 级连接器使用权限。
- Agent 与 Connector Tool Binding。
- 审批规则和高风险操作配置。
- Connector 管理审计。

Java 不负责实际运行 Python Adapter，也不直接承担 Python Runtime 中的连接池、协议会话和执行状态。

### 2.3 Python AI Engine 职责

Python AI Engine 负责：

- Adapter Registry。
- Adapter 生命周期管理。
- MCP Client。
- HTTP Client。
- SDK Client。
- 连接器协议转换。
- 参数 Schema 校验。
- 运行时授权检查。
- Secret Lease 获取和注入。
- 网络出口控制。
- 执行超时和资源限制。
- Tool Execution / Attempt 记录。
- 结果规范化。
- 运行时健康状态。
- 连接器错误转换和审计事件上报。

### 2.4 外部系统职责

外部系统负责：

- 认证和身份验证。
- 实际业务处理。
- 外部资源授权。
- 幂等键支持（如果协议支持）。
- 业务结果返回。
- 外部请求 ID 和状态查询（如果支持）。

平台不得假设外部系统支持事务回滚、统一幂等或统一查询接口。

---

## 3. 核心概念与术语

| 术语 | 定义 |
|---|---|
| Connector | 平台管理的外部系统连接定义 |
| ConnectorVersion | 已发布的连接器配置和能力版本 |
| ConnectorInstance | 某个 Tenant 或环境中的具体连接实例 |
| Tool | Agent 可以调用的标准能力单元 |
| ToolVersion | 已发布的 Tool 定义版本 |
| ToolBinding | Agent 与 Tool 的绑定关系 |
| Adapter | 将统一 Tool 契约转换为具体协议调用的执行组件 |
| AdapterRegistry | Adapter 类型和实现注册中心 |
| MCP Server | 实现 MCP 协议并提供 Tools 等能力的服务端 |
| MCP Client | Python AI Engine 内部的 MCP 客户端 |
| MCP Tool | MCP Server 暴露并由平台封装的 Tool 能力 |
| Capability Snapshot | 连接器发布或执行时记录的能力描述快照 |
| Connection Profile | 外部系统连接参数及受控引用 |
| Secret Lease | 有期限、有范围的凭据使用授权 |
| External Request ID | 外部系统分配的请求标识 |
| Connector Health | 连接器连通性和运行健康信息 |

### 3.1 重要区别

Connector、Adapter 和 Tool 不是同一个对象。

| 对象 | 示例 | 职责 |
|---|---|---|
| Connector | Salesforce 连接器 | 标识外部系统连接 |
| Adapter | Salesforce Adapter | 实现协议和 SDK 调用 |
| Tool | crm.customer.read | 暴露给 Agent 的具体操作 |
| ToolBinding | Agent A 绑定 crm.customer.read | 限定 Agent 可使用的能力 |

一个 Connector 可以提供多个 Tool。

一个 Tool 可以通过不同 Adapter 实现，但必须保持相同的输入输出契约和安全约束。

---

## 4. Connector 类型

### 4.1 类型枚举

建议支持：

| Connector Type | 说明 |
|---|---|
| HTTP_API | REST / HTTP API |
| MCP_SERVER | MCP Server |
| DATABASE | 数据库连接器 |
| FILE_STORAGE | 文件和对象存储 |
| MESSAGE_BROKER | 消息系统连接器 |
| SAAS | 第三方 SaaS |
| CLOUD_SERVICE | 云平台服务 |
| CUSTOM_SDK | 自定义 SDK |
| INTERNAL_SERVICE | 企业内部服务 |

类型用于选择 Adapter 和安全策略，不意味着默认允许连接。

### 4.2 Adapter Type

建议支持：

| Adapter Type | 说明 |
|---|---|
| HTTP | 标准 HTTP 请求 |
| MCP | MCP Client |
| DATABASE | 数据库协议客户端 |
| S3_COMPATIBLE | S3 兼容对象存储客户端 |
| MESSAGE_BROKER | 消息客户端 |
| SDK | 经过审核的 SDK |
| CUSTOM | 平台扩展 Adapter |

### 4.3 Connector 类型与 Adapter 类型的关系

Connector Type 是管理层概念。

Adapter Type 是 Python 执行层概念。

二者通过明确映射关联，不允许由模型自由指定 Adapter 类名或 Python 模块路径。

---

## 5. 统一 Adapter 接口

### 5.1 设计要求

所有 Adapter 必须实现统一生命周期和执行接口。

建议抽象：

```python
from abc import ABC, abstractmethod
from typing import Any


class ToolAdapter(ABC):

    @abstractmethod
    async def initialize(self, context: "AdapterContext") -> None:
        """初始化 Adapter。"""

    @abstractmethod
    async def health_check(self) -> "HealthResult":
        """检查连接器健康状态。"""

    @abstractmethod
    async def execute(
        self,
        request: "AdapterExecuteRequest"
    ) -> "AdapterExecuteResult":
        """执行一次 Tool 调用。"""

    @abstractmethod
    async def close(self) -> None:
        """释放资源。"""
```

上述代码为接口设计示例，不代表已存在对应实现。

### 5.2 生命周期接口

建议统一：

| 方法 | 说明 |
|---|---|
| initialize | 初始化连接器 |
| health_check | 检查健康状态 |
| discover_capabilities | 发现或读取能力 |
| validate_configuration | 校验连接配置 |
| execute | 执行 Tool |
| cancel | 尝试取消执行 |
| reconcile | 核验外部执行结果 |
| refresh_credentials | 刷新短期凭据 |
| close | 释放连接资源 |

不是所有 Adapter 都必须支持全部可选方法。

对于不支持的方法必须明确声明能力，不允许返回伪造的成功结果。

### 5.3 Adapter 能力声明

建议：

```json
{
  "adapterType": "HTTP",
  "adapterVersion": "1.0.0",
  "capabilities": {
    "healthCheck": true,
    "discoverCapabilities": false,
    "cancellation": false,
    "idempotency": true,
    "reconciliation": false,
    "streaming": false,
    "batchExecution": false
  }
}
```

能力声明应在 Adapter 发布或注册时确定。

运行时不得仅因为接口存在就假设底层外部系统支持对应能力。

---

## 6. AdapterContext 与执行上下文

### 6.1 AdapterContext

Adapter 初始化时使用受控上下文。

建议结构：

```json
{
  "tenantId": "tenant-001",
  "connectorId": "connector-001",
  "connectorVersionId": "connector-version-001",
  "connectorInstanceId": "instance-001",
  "environment": "production",
  "adapterType": "HTTP",
  "policyVersionId": "policy-version-001"
}
```

### 6.2 AdapterExecuteRequest

建议结构：

```json
{
  "toolExecutionId": "execution-001",
  "runId": "run-001",
  "tenantId": "tenant-001",
  "toolId": "tool-001",
  "toolVersionId": "tool-version-001",
  "connectorId": "connector-001",
  "connectorVersionId": "connector-version-001",
  "action": "crm.customer.read",
  "arguments": {
    "customerId": "customer-001"
  },
  "argumentsHash": "sha256:...",
  "deadlineAt": "2026-12-15T09:00:00Z",
  "idempotencyKey": "stable-logical-operation-key"
}
```

### 6.3 不允许传递的内容

AdapterExecuteRequest 不得包含：

- Delegation Token 明文。
- API Key 明文。
- 长期凭据。
- 数据库密码。
- 无限制文件系统路径。
- 未授权的任意 URL。
- 任意 Python 类名。
- 任意模块导入路径。

Delegation 验证由 Tool Runtime 执行。

Adapter 只接收已经经过校验的最小执行上下文。

---

## 7. Adapter Registry

### 7.1 职责

AdapterRegistry 负责：

- Adapter 类型注册。
- Adapter 实现版本管理。
- Adapter 创建。
- Adapter 能力查询。
- Adapter 初始化。
- Adapter 资源释放。
- Adapter 运行状态维护。

### 7.2 注册信息

建议结构：

```json
{
  "adapterId": "adapter-http-v1",
  "adapterType": "HTTP",
  "adapterVersion": "1.0.0",
  "implementation": "platform.adapters.http.HttpAdapter",
  "supportedConnectorTypes": [
    "HTTP_API",
    "SAAS",
    "INTERNAL_SERVICE"
  ],
  "supportedProtocolVersions": [
    "HTTP/1.1",
    "HTTP/2"
  ],
  "enabled": true
}
```

`implementation` 只能来自受信任的部署注册配置，不得由 Tenant、用户或模型自由指定。

### 7.3 注册约束

- 只允许经过审核和发布的 Adapter。
- 不允许运行时动态下载并执行未知代码。
- 不允许用户输入 Python import path。
- Adapter 版本必须可追踪。
- Adapter 依赖必须进行供应链安全扫描。
- 生产环境不允许加载未经审核的本地插件。
- Adapter 升级应经过兼容性测试。

### 7.4 Adapter 与 Connector 的绑定

ConnectorVersion 必须明确引用 Adapter Type 和兼容版本范围。

Python 在加载时检查：

- Adapter 是否已注册。
- Adapter 是否启用。
- Connector 类型是否支持。
- 版本范围是否匹配。
- 所需能力是否可用。

不满足时拒绝初始化。

---

## 8. MCP 接入架构

### 8.1 MCP 定位

MCP 是一种外部能力连接协议，不是平台的身份授权系统。

MCP Server 提供的能力必须先经过平台 Connector 和 Tool 管理流程，才能被 Agent 使用。

平台不得将 MCP Server 暴露的全部能力自动授予所有 Agent。

### 8.2 MCP 接入模式

建议支持：

| 模式 | 说明 |
|---|---|
| STDIO | 通过受控子进程进行通信 |
| STREAMABLE_HTTP | 通过 HTTP 流式传输进行通信 |
| 其他已批准传输方式 | 由 Adapter 版本明确支持 |

具体支持范围应由实际选用的 MCP SDK 和协议版本决定。

### 8.3 MCP Client 职责

Python MCP Adapter 负责：

- 建立 MCP 会话。
- 执行协议初始化。
- 读取 Server 能力。
- 发现 Tools。
- 解析 Tool Schema。
- 调用指定 Tool。
- 处理协议错误。
- 处理会话关闭。
- 维护必要的连接状态。

### 8.4 MCP Server 不具备平台授权权威

MCP Server 返回的 Tool 列表不代表这些 Tool 已经通过平台安全审核。

每个 MCP Tool 必须经过：

1. 能力发现。
2. Schema 检查。
3. 风险分类。
4. 网络和资源策略检查。
5. 平台管理员审核。
6. Tool 定义发布。
7. Agent Binding。
8. 运行时授权检查。

### 8.5 MCP Tool 映射

建议将 MCP Tool 映射为平台标准 Tool：

```json
{
  "toolId": "tool-001",
  "toolCode": "crm.customer.read",
  "toolType": "MCP",
  "connectorId": "connector-001",
  "connectorVersionId": "connector-version-001",
  "mcpServerToolName": "get_customer",
  "inputSchemaHash": "sha256:...",
  "outputSchemaHash": "sha256:..."
}
```

映射必须固定 MCP Server、ConnectorVersion 和远端 Tool Name。

模型不得直接指定任意 MCP Server 或任意远端 Tool Name。

---

## 9. MCP 能力发现与快照

### 9.1 能力发现

Connector 注册或管理员主动刷新时，MCP Adapter 可以读取 MCP Server 的 Tools 能力。

能力发现不应在每次模型生成 Tool Call 时无条件触发。

### 9.2 Capability Snapshot

建议记录：

- MCP Server 标识。
- MCP 协议版本。
- Adapter 版本。
- Tools 列表。
- Tool Name。
- Input Schema。
- 描述。
- 能力 Hash。
- 发现时间。
- 发现结果。
- ConnectorVersion。

### 9.3 能力变化

如果 MCP Server 的 Tool 定义发生变化：

- 不能静默覆盖已发布 ToolVersion。
- 必须生成新的能力快照。
- 必须重新校验 Input Schema。
- 必须重新执行风险分类。
- 可能影响授权时必须重新审核。
- 已有 Run 继续使用原始 Manifest 引用，但仍受当前安全撤销约束。

### 9.4 Tool Name 冲突

平台必须使用内部稳定 Tool ID 作为调用标识。

MCP Server 的远端 Tool Name 只作为 Adapter 映射字段。

不同 MCP Server 可以存在同名远端 Tool，不得因此发生平台 Tool 身份冲突。

---

## 10. MCP 安全要求

### 10.1 Server 身份验证

MCP Server 连接必须具有明确的连接身份。

根据传输方式采用受控认证机制：

- STDIO：受控进程身份和部署配置。
- HTTP：TLS 和适用的服务端认证机制。
- OAuth：受控授权流程和短期访问令牌。

具体认证方式由 Connector 配置和环境安全策略确定。

### 10.2 STDIO 安全

STDIO Adapter 必须：

- 仅启动受信任程序。
- 禁止模型提供启动命令。
- 禁止模型提供任意执行参数。
- 使用固定部署路径。
- 限制环境变量。
- 限制文件系统访问。
- 限制进程权限。
- 限制 CPU、内存和执行时间。
- 不向 MCP Server 传递不必要的凭据。

### 10.3 HTTP 安全

MCP HTTP 连接必须继承 CONTRACT-005 的网络出口控制：

- Host Allowlist。
- DNS 和 IP 校验。
- TLS 证书验证。
- 受控端口。
- 请求大小限制。
- 响应大小限制。
- 超时限制。
- 重定向重新校验。

### 10.4 MCP Tool 输出

MCP Server 返回内容属于不可信外部数据。

必须执行：

- 协议结构校验。
- Output Schema 校验。
- 大小限制。
- 敏感信息检测。
- Secret 脱敏。
- 必要的内容安全检查。

MCP Server 不得通过返回内容修改平台的 Tool Policy、Delegation 或 Approval 状态。

---

## 11. HTTP API Connector

### 11.1 适用范围

HTTP Connector 用于接入：

- REST API。
- 企业内部 HTTP 服务。
- 第三方 SaaS API。
- 符合约定协议的 Webhook。
- 受控 HTTP 服务。

### 11.2 Connector 配置

建议结构：

```json
{
  "connectorType": "HTTP_API",
  "baseUrl": "https://api.example.com",
  "authentication": {
    "type": "BEARER_SECRET_REFERENCE",
    "secretRefId": "secret-ref-001"
  },
  "networkPolicyId": "network-policy-001",
  "timeoutSeconds": 15,
  "maxResponseBytes": 10485760
}
```

### 11.3 请求映射

Tool 定义应固定：

- HTTP Method。
- Path Template。
- Query 参数映射。
- Header 白名单。
- Body Schema。
- Response Schema。
- 超时。
- 幂等策略。

不得允许模型自由生成完整请求 URL、任意 Header 或任意代理地址。

### 11.4 Header 安全

禁止模型设置：

- Host。
- Content-Length。
- Connection。
- Transfer-Encoding。
- Proxy-Authorization。
- Authorization。
- 内部追踪或安全头。

认证头由 Adapter 从 Secret Lease 中注入。

### 11.5 响应处理

- 限制响应大小。
- 校验 Content-Type。
- 校验 JSON Schema。
- 过滤敏感 Header。
- 脱敏错误内容。
- 不直接将完整原始响应交给模型。

---

## 12. Database Connector

### 12.1 使用边界

数据库连接器属于高敏感连接器。

默认不允许 Agent 获得任意 SQL 执行权限。

优先采用预定义查询、受控查询模板和参数化执行。

### 12.2 数据访问方式

建议：

| 模式 | 说明 | 默认策略 |
|---|---|---|
| TEMPLATE_QUERY | 预定义 SQL 模板 | 推荐 |
| READ_ONLY_QUERY | 受限只读查询 | 受控允许 |
| STORED_PROCEDURE | 白名单存储过程 | 受控允许 |
| ARBITRARY_SQL | 任意 SQL | 默认禁止 |
| WRITE_QUERY | 数据写入 | 高风险审批 |

### 12.3 数据库安全约束

- 使用专用低权限数据库账号。
- 禁止超级用户。
- 禁止默认 DDL 权限。
- 禁止访问系统数据库。
- 限制 Schema 和 Table。
- 强制参数化查询。
- 限制返回行数。
- 限制查询时间。
- 限制连接数。
- 限制数据输出大小。
- 对敏感字段执行脱敏或拒绝访问。

### 12.4 Tenant 数据隔离

数据库 Connector 必须明确租户隔离模型。

如果外部数据库采用共享 Schema：

- 查询必须包含受控 Tenant 条件。
- Tenant 条件不能由模型任意修改。
- 执行前必须验证当前 Tenant。
- 数据库自身如支持 Row-Level Security，应结合数据库策略实施。

如果采用独立数据库或独立 Schema，连接身份和连接目标必须绑定 Tenant。

不得仅依赖 Prompt 要求模型记住 Tenant 条件。

---

## 13. File Storage Connector

### 13.1 适用范围

用于接入：

- 平台对象存储。
- S3 兼容对象存储。
- 企业文件服务。
- 受控文件共享服务。

### 13.2 文件访问规则

所有文件操作必须通过平台资源授权：

- file.read。
- file.upload。
- file.write。
- file.delete。
- file.metadata.read。

### 13.3 路径安全

禁止直接使用模型生成的文件系统绝对路径。

必须：

- 使用平台 File ID。
- 通过 Java 检查 Tenant 和文件 ACL。
- 将 File ID 映射为受控对象存储 Key。
- 防止路径穿越。
- 防止跨 Tenant 对象访问。
- 使用短期下载授权或受控流式访问。

### 13.4 文件删除

文件删除必须继承 DB-012 的数据生命周期约束。

Tool 不得绕过 Java 的文件生命周期管理直接删除平台对象。

涉及平台托管文件的删除，应由 Java 管理授权和删除流程，Python 仅在受控范围内执行相关处理。

---

## 14. SaaS 与企业业务连接器

### 14.1 适用范围

例如：

- CRM。
- ERP。
- OA。
- HR。
- 工单系统。
- 企业协作系统。
- 电子签署平台。
- 客服平台。
- 采购与供应链平台。

### 14.2 统一映射

建议统一转换：

```text
Agent Tool Call
      |
      v
Platform Tool Schema
      |
      v
Connector Adapter
      |
      v
SaaS API / Enterprise SDK
      |
      v
Normalized Result
```

### 14.3 业务约束

Connector 必须明确：

- 外部租户或组织身份。
- 当前授权用户。
- 外部系统账号。
- 可访问资源范围。
- 允许操作。
- 幂等能力。
- 外部请求 ID。
- 结果查询能力。
- 错误码映射。

### 14.4 用户身份传递

不能假设平台用户 ID 与外部 SaaS 用户 ID 一致。

需要明确身份映射关系：

- 平台用户。
- 外部账号。
- 外部组织。
- 外部授权主体。
- 连接器身份。

如果外部系统支持用户委托授权，应优先评估用户级 OAuth 或等效机制。

如果使用共享服务账号，必须通过平台资源授权限制可访问范围，并明确审计归责方式。

---

## 15. Connection Profile 与配置管理

### 15.1 配置组成

Connector 配置应拆分为：

| 配置类别 | 示例 |
|---|---|
| Endpoint | Base URL、Server 地址 |
| Protocol | HTTP、MCP、SDK |
| Authentication | OAuth、API Key、证书 |
| Network | Egress Policy |
| Timeout | 请求和连接超时 |
| Capability | 支持的 Tool 能力 |
| Mapping | 参数和结果映射 |
| Resource Scope | 可访问资源范围 |
| Retry | 重试和幂等策略 |

### 15.2 配置分层

建议分为：

1. Connector Definition：连接器类型定义。
2. ConnectorVersion：不可变的连接器配置版本。
3. ConnectorInstance：Tenant 或环境中的实例。
4. Secret Reference：凭据引用。
5. Runtime State：连接健康和运行时状态。

### 15.3 环境隔离

开发、测试、生产环境必须具有独立的：

- ConnectorInstance。
- Secret Reference。
- Endpoint。
- Network Policy。
- OAuth 授权关系。
- 访问范围。

生产凭据不得复制到开发环境。

### 15.4 Manifest 绑定

Manifest 至少必须能够定位：

- connectorId。
- connectorVersionId。
- connectorInstanceId。
- adapterType。
- adapterVersion 或兼容版本约束。
- capabilitySnapshotHash。
- toolVersionId。

具体字段应纳入 CONTRACT-004 的 Tool 配置引用扩展。

运行时密钥不进入 Manifest。

---

## 16. 连接器认证与 Secret Lease

### 16.1 支持的认证类型

建议：

| 类型 | 说明 |
|---|---|
| NONE | 无认证，仅限明确批准的公开服务 |
| API_KEY | API Key |
| BEARER_TOKEN | Bearer Token |
| OAUTH2_CLIENT_CREDENTIALS | OAuth2 客户端凭据 |
| OAUTH2_AUTHORIZATION_CODE | 用户授权流程 |
| MTLS | 双向 TLS |
| BASIC | Basic Auth，仅限兼容场景 |
| CUSTOM | 经过审核的认证适配器 |

### 16.2 凭据注入

凭据获取流程：

1. Python Tool Runtime 确定 ConnectorInstance。
2. 检查当前 Service Identity。
3. 检查 Delegation。
4. 请求 Java Secret Lease。
5. Java 检查当前授权和 Secret Reference。
6. Java 返回短期受限凭据。
7. Adapter 在内存中使用凭据。
8. 执行结束后尽可能释放敏感对象和连接。
9. 记录 Lease 使用事实，不记录 Secret 明文。

### 16.3 OAuth Refresh

OAuth Refresh Token 应由受控凭据服务管理。

禁止：

- 写入 Manifest。
- 写入普通 Connector 配置。
- 放入 MQ 消息。
- 放入 Tool Arguments。
- 输出给模型。

### 16.4 凭据轮换

凭据轮换后：

- 新执行使用有效的新凭据。
- 不允许历史 Manifest 保存旧凭据明文。
- 活动连接是否需要重建，由 Adapter 的凭据轮换策略决定。
- 凭据撤销后必须停止后续受保护调用。

---

## 17. 协议转换与结果标准化

### 17.1 统一输入

不同协议必须映射为统一 Tool 输入结构：

```json
{
  "toolId": "tool-001",
  "toolVersionId": "tool-version-001",
  "action": "crm.customer.read",
  "arguments": {
    "customerId": "customer-001"
  },
  "argumentsHash": "sha256:..."
}
```

### 17.2 统一结果

建议：

```json
{
  "executionId": "execution-001",
  "status": "SUCCEEDED",
  "result": {
    "customerId": "customer-001",
    "name": "Example"
  },
  "externalRequestId": "external-request-001",
  "error": null,
  "metadata": {
    "connectorType": "SAAS",
    "adapterType": "HTTP"
  }
}
```

### 17.3 结果状态

统一状态：

| 状态 | 说明 |
|---|---|
| SUCCEEDED | 明确成功 |
| FAILED | 明确失败 |
| UNKNOWN | 外部执行结果不确定 |
| REJECTED | 安全或授权拒绝 |
| CANCELLED | 取消 |
| TIMED_OUT | 执行超时，是否发生副作用需单独判断 |

`TIMED_OUT` 不能自动解释为外部操作未执行。若存在副作用且结果无法确定，应进入 UNKNOWN。

### 17.4 错误转换

Adapter 必须把底层错误映射到平台统一错误分类。

不得把完整第三方错误响应、请求头、认证信息直接返回模型。

---

## 18. Streaming 与长连接

### 18.1 支持范围

部分连接器可能提供：

- MCP Streamable HTTP。
- HTTP Streaming。
- SSE。
- WebSocket。
- 长轮询。
- 长任务状态查询。

是否支持取决于 Adapter 能力声明。

### 18.2 连接约束

- 必须限制连接持续时间。
- 必须限制并发连接数。
- 必须限制响应缓冲区。
- 必须支持客户端取消。
- 必须明确断线后的恢复方式。
- 必须处理重复事件。
- 不得因重连自动重复触发非幂等副作用。

### 18.3 平台事件边界

外部 Connector 的 Streaming 数据不能直接当作平台 SSE 事件。

Python 应先将其转换为内部执行事件，再由平台统一事件机制处理。

平台对外 SSE 仍遵循 API-008、API-011 和 API-012 的约定。

---

## 19. 超时、重试与熔断

### 19.1 超时层级

必须区分：

- 连接建立超时。
- 协议初始化超时。
- 认证超时。
- 单次请求超时。
- Tool 总执行超时。
- 外部业务处理超时。
- 结果核验超时。

### 19.2 重试规则

| 情况 | 默认策略 |
|---|---|
| 连接建立失败 | 根据安全策略重试 |
| 认证失败 | 不自动重复认证风暴 |
| 只读查询失败 | 受控重试 |
| 幂等写入失败 | 使用相同幂等键重试 |
| 非幂等写入超时 | 进入 UNKNOWN 核验 |
| MCP Session 失效 | 重新初始化后按安全规则处理 |
| Tool 被撤销 | 禁止重试 |

### 19.3 熔断

连接器应支持：

- 连续失败阈值。
- 熔断打开时间。
- 半开探测。
- 恢复成功判定。
- 按 Tenant 或 ConnectorInstance 隔离的熔断状态。

熔断只影响可用性，不授予或撤销业务授权。

---

## 20. 连接池与资源生命周期

### 20.1 连接池隔离

连接池至少按以下维度隔离：

- ConnectorInstance。
- Tenant。
- 环境。
- 认证身份。
- 连接器协议。
- 需要隔离的安全策略。

不得将不同 Tenant 的凭据混用在同一连接会话中。

### 20.2 连接生命周期

建议：

```text
UNINITIALIZED
      |
INITIALIZING
      |
READY
      |
ACTIVE
      |
DRAINING
      |
CLOSED
```

### 20.3 连接回收

以下情况应关闭或回收连接：

- Connector 被撤销。
- Secret 被撤销。
- 凭据轮换要求重建连接。
- ConnectorVersion 不再允许执行。
- Tenant 被禁用。
- 环境安全策略发生变化。
- 连接池超过空闲期限。

### 20.4 资源限制

必须限制：

- 最大连接数。
- 最大空闲连接数。
- 最大连接寿命。
- 空闲超时。
- 每 Tenant 并发数。
- 每 Connector 并发数。
- 每 Run 并发数。

具体阈值由运行配置和平台资源配额决定。

---

## 21. Connector 生命周期

### 21.1 状态

建议：

| 状态 | 说明 |
|---|---|
| DRAFT | 草稿 |
| VALIDATING | 校验中 |
| VERIFIED | 已通过连接验证 |
| PUBLISHED | 已发布 |
| DISABLED | 已停用 |
| REVOKED | 已撤销 |
| DEPRECATED | 已废弃 |
| ARCHIVED | 已归档 |

### 21.2 发布流程

1. 创建 Connector Definition。
2. 配置 Connection Profile。
3. 绑定 Secret Reference。
4. 选择 Adapter Type。
5. 配置 Network Policy。
6. 校验 Endpoint。
7. 执行认证验证。
8. 发现或导入能力。
9. 生成 Capability Snapshot。
10. 执行安全评估。
11. 创建 ConnectorVersion。
12. 发布 ConnectorVersion。
13. 创建或更新 Agent Tool Binding。

### 21.3 停用与撤销

停用和撤销应区别处理：

- DISABLED：禁止新执行，可按策略允许已开始任务完成。
- REVOKED：紧急安全撤销，可能要求中止活动任务。
- DEPRECATED：不建议新使用，但是否允许历史 Run 继续执行由安全策略决定。

紧急撤销优先于历史 Manifest 版本兼容。

---

## 22. Connector 健康检查与能力探测

### 22.1 健康检查

健康状态建议：

| 状态 | 说明 |
|---|---|
| HEALTHY | 可正常使用 |
| DEGRADED | 部分能力异常 |
| UNAVAILABLE | 无法连接 |
| AUTH_FAILED | 认证失败 |
| DISABLED | 管理员停用 |
| UNKNOWN | 状态未知 |

### 22.2 检查规则

健康检查必须：

- 使用受控测试操作。
- 不产生真实业务副作用。
- 限制调用频率。
- 限制响应大小。
- 不暴露凭据。
- 不绕过网络策略。
- 记录检查结果和时间。

### 22.3 健康检查不等于业务授权

即使 Connector 状态为 HEALTHY，也不能证明当前用户有权限调用它。

健康状态只表示连接可用性，不代表 Tool 授权。

---

## 23. 可观测性与审计

### 23.1 必须关联的标识

每次 Connector 调用应能够追踪：

- tenantId。
- runId。
- manifestId。
- manifestHash。
- toolExecutionId。
- toolId。
- toolVersionId。
- connectorId。
- connectorVersionId。
- connectorInstanceId。
- adapterType。
- adapterVersion。
- externalRequestId。
- traceId。

### 23.2 指标

建议：

- connector_requests_total。
- connector_request_duration_seconds。
- connector_failures_total。
- connector_timeouts_total。
- connector_unknown_total。
- connector_auth_failures_total。
- connector_active_connections。
- connector_pool_wait_seconds。
- connector_circuit_breaker_state。
- mcp_session_reconnect_total。
- mcp_capability_change_total。

### 23.3 审计事件

| 事件 | 说明 |
|---|---|
| ConnectorCreated | 创建连接器 |
| ConnectorValidated | 连接验证成功 |
| ConnectorValidationFailed | 连接验证失败 |
| ConnectorPublished | 发布连接器 |
| ConnectorDisabled | 停用连接器 |
| ConnectorRevoked | 撤销连接器 |
| ConnectorCapabilityDiscovered | 发现能力 |
| ConnectorCapabilityChanged | 能力发生变化 |
| ConnectorExecutionStarted | 开始执行 |
| ConnectorExecutionSucceeded | 执行成功 |
| ConnectorExecutionFailed | 执行失败 |
| ConnectorExecutionUnknown | 执行结果不确定 |
| ConnectorHealthChanged | 健康状态变化 |
| ConnectorCredentialRotated | 凭据轮换 |

事件遵循 CONTRACT-002 和 API-012 的统一 Envelope。

不得在事件中传递 Secret 明文、完整认证头和不必要的业务敏感数据。

---

## 24. 错误码建议

以下错误码为建议注册项，最终统一纳入错误码契约。

| 错误码 | 说明 |
|---|---|
| CONNECTOR_NOT_FOUND | Connector 不存在 |
| CONNECTOR_VERSION_NOT_FOUND | ConnectorVersion 不存在 |
| CONNECTOR_DISABLED | Connector 已停用 |
| CONNECTOR_REVOKED | Connector 已撤销 |
| CONNECTOR_UNAVAILABLE | Connector 不可用 |
| CONNECTOR_CONFIGURATION_INVALID | Connector 配置不合法 |
| CONNECTOR_AUTH_FAILED | Connector 认证失败 |
| CONNECTOR_SECRET_LEASE_DENIED | Secret Lease 获取失败 |
| CONNECTOR_NETWORK_DENIED | 网络访问被拒绝 |
| CONNECTOR_EGRESS_POLICY_DENIED | 出口策略拒绝 |
| CONNECTOR_ADAPTER_NOT_FOUND | Adapter 未注册 |
| CONNECTOR_ADAPTER_VERSION_UNSUPPORTED | Adapter 版本不兼容 |
| CONNECTOR_CAPABILITY_UNSUPPORTED | 不支持所需能力 |
| CONNECTOR_CAPABILITY_CHANGED | 远端能力发生变化 |
| CONNECTOR_PROTOCOL_ERROR | 协议错误 |
| CONNECTOR_SCHEMA_MISMATCH | 输入输出 Schema 不匹配 |
| CONNECTOR_RATE_LIMITED | 触发限流 |
| CONNECTOR_TIMEOUT | 连接器超时 |
| CONNECTOR_EXECUTION_UNKNOWN | 外部执行结果不确定 |
| CONNECTOR_SESSION_EXPIRED | 会话过期 |
| CONNECTOR_RESOURCE_LIMIT_EXCEEDED | 连接器资源限制超出 |
| CONNECTOR_IDEMPOTENCY_UNSUPPORTED | 外部系统不支持所需幂等能力 |

错误响应不得暴露原始认证信息、内部网络拓扑和第三方敏感响应内容。

---

## 25. 与数据库设计的关系

本契约提出以下逻辑实体，不代表现有 DB-001～DB-012 已经全部包含这些表。

| 逻辑实体 | 主要用途 | 数据归属建议 |
|---|---|---|
| platform_connector | Connector 主定义 | platform_db |
| platform_connector_version | Connector 发布版本 | platform_db |
| platform_connector_instance | Tenant / 环境连接实例 | platform_db |
| platform_connector_capability | 能力发现记录 | platform_db |
| platform_connector_policy | 连接器策略 | platform_db |
| platform_connector_health | 连接器健康投影 | platform_db |
| platform_connector_secret_ref | Secret 引用关系 | platform_db |
| engine_adapter_registry | Adapter 运行时注册信息 | ai_engine_db |
| engine_connector_session | 运行时连接会话 | ai_engine_db |
| engine_connector_execution | 连接器执行事实 | ai_engine_db |

### 25.1 数据边界

- Java 负责 Connector 管理元数据。
- Python 负责实际连接会话和执行事实。
- Python 不得直接访问 `platform_db`。
- Java 不得依赖直接查询 Python 数据库获取运行时事实。
- 跨服务状态通过 API、事件和必要的投影同步。

### 25.2 数据库设计待同步

新增的 Connector 逻辑实体应在后续数据库契约或 DB 变更任务中统一确认。

不得因为本契约提出逻辑实体，就直接认定数据库 DDL 已经存在。

---

## 26. 安全测试要求

### 26.1 Adapter 测试

- [ ] 未注册 Adapter 不允许加载。
- [ ] 不支持的 Connector Type 不允许初始化。
- [ ] 不兼容 AdapterVersion 被拒绝。
- [ ] Adapter 不得动态加载用户指定 Python 模块。
- [ ] Adapter 初始化失败后资源得到释放。
- [ ] Adapter 不得输出 Secret。

### 26.2 MCP 测试

- [ ] 未审核 MCP Tool 不允许绑定 Agent。
- [ ] MCP Server Tool 列表变化不会静默覆盖已发布版本。
- [ ] MCP Tool Name 冲突不会造成身份混淆。
- [ ] MCP Server 返回的恶意内容不会修改平台权限。
- [ ] MCP HTTP 连接执行 Egress Policy 校验。
- [ ] STDIO Server 使用受信任程序路径。
- [ ] MCP Session 过期后安全恢复。

### 26.3 HTTP 测试

- [ ] 不允许模型指定任意 Host。
- [ ] 不允许模型设置 Authorization Header。
- [ ] DNS Rebinding 无法绕过出口限制。
- [ ] 重定向目标重新执行安全检查。
- [ ] 超大响应被限制。
- [ ] 错误响应中的敏感字段被脱敏。

### 26.4 Database 测试

- [ ] 默认禁止任意 SQL。
- [ ] 参数化查询正确执行。
- [ ] 跨 Tenant 查询被拒绝。
- [ ] 只读账号无法写入。
- [ ] 超大查询结果被限制。
- [ ] 查询超时后释放连接。

### 26.5 凭据测试

- [ ] Manifest 不包含凭据明文。
- [ ] MQ 不包含 Secret 明文。
- [ ] Secret Lease 与 Tenant、Run、Tool 绑定。
- [ ] 凭据撤销后阻止后续调用。
- [ ] 凭据轮换不泄露旧凭据。
- [ ] 不同 Tenant 不共享凭据会话。

### 26.6 副作用测试

- [ ] 非幂等调用超时后进入 UNKNOWN。
- [ ] UNKNOWN 不直接自动重放。
- [ ] 外部请求 ID 被正确记录。
- [ ] 外部结果核验后才允许恢复。
- [ ] Tool 撤销后阻止新执行。

---

## 27. 待确认决策

以下候选项不代表已经正式冻结。

| 决策编号 | 决策主题 | 候选方案 | 建议 |
|---|---|---|---|
| CON-DEC-001 | Adapter 扩展方式 | 内置注册 / Python 插件 / 独立服务 | 生产环境优先受控内置注册 |
| CON-DEC-002 | MCP 传输 | STDIO / Streamable HTTP / 双支持 | 根据部署环境确定 |
| CON-DEC-003 | MCP SDK | 官方 SDK 版本策略 | 固定并定期升级 |
| CON-DEC-004 | MCP Tool 导入 | 自动导入 / 审核后导入 | 审核后导入 |
| CON-DEC-005 | Connector 配置存储 | PostgreSQL JSONB / 结构化表 | 按敏感度分层 |
| CON-DEC-006 | Adapter 部署 | 同进程 / 独立 Worker | 高风险连接器优先独立隔离 |
| CON-DEC-007 | Connector Session | 短会话 / 连接池 | 按协议和风险决定 |
| CON-DEC-008 | OAuth Token 管理 | Java 管理 / 专用 Secret 服务 | 统一受控服务 |
| CON-DEC-009 | Capability Snapshot | 发布时快照 / 定期探测 | 发布时快照，变更后重新审核 |
| CON-DEC-010 | Database Connector | 模板查询 / 受控 SQL | 模板查询优先 |
| CON-DEC-011 | 连接器健康检查 | 主动探测 / 被动指标 | 两者结合 |
| CON-DEC-012 | Adapter 版本兼容 | 严格锁定 / 兼容范围 | 固定范围并记录实际版本 |
| CON-DEC-013 | 连接池隔离 | Tenant / Instance / 凭据维度 | 组合隔离 |

---

## 28. 后续机器可读契约产物

建议新增以下目录和文件：

```text
contracts/
├── connectors/
│   ├── connector-definition.schema.json
│   ├── connector-version.schema.json
│   ├── connector-instance.schema.json
│   ├── connector-capability.schema.json
│   ├── connector-health.schema.json
│   ├── connector-authentication.schema.json
│   ├── connection-profile.schema.json
│   ├── adapter-registration.schema.json
│   ├── adapter-capabilities.schema.json
│   ├── adapter-context.schema.json
│   ├── adapter-execute-request.schema.json
│   ├── adapter-execute-result.schema.json
│   └── connector-execution-event.schema.json
│
├── mcp/
│   ├── mcp-server-profile.schema.json
│   ├── mcp-tool-capability.schema.json
│   ├── mcp-capability-snapshot.schema.json
│   ├── mcp-tool-mapping.schema.json
│   └── mcp-session.schema.json
│
└── compatibility/
    └── connector-fixtures/
        ├── valid/
        └── invalid/
```

所有 Schema 必须：

- 明确 `$schema` 和 `$id`。
- 明确版本号。
- 明确必填字段。
- 限制未知字段。
- 对敏感字段建立禁止或引用约束。
- 通过 JSON Schema 自动验证。
- 建立有效和无效测试样例。

以上为目标产物清单，不代表这些文件已经创建。

---

## 29. 验收标准

### 29.1 统一 Adapter

- [ ] Adapter 接口职责明确。
- [ ] Adapter Registry 只加载可信实现。
- [ ] Connector 与 Adapter 类型映射明确。
- [ ] Adapter 能力声明可验证。
- [ ] 不支持的能力明确返回错误。
- [ ] Adapter 生命周期可管理。

### 29.2 MCP

- [ ] MCP Server 必须注册为 Connector。
- [ ] MCP Tool 必须映射为平台 Tool。
- [ ] MCP 能力发现不会自动授予权限。
- [ ] 能力变化触发版本更新和必要审核。
- [ ] MCP Session 安全管理。
- [ ] MCP 输出视为不可信数据。
- [ ] MCP 调用继承 CONTRACT-005 安全约束。

### 29.3 外部系统

- [ ] HTTP、Database、File、SaaS 等 Connector 类型定义明确。
- [ ] 认证和 Secret Lease 机制明确。
- [ ] 参数映射和结果转换明确。
- [ ] 网络出口限制明确。
- [ ] 超时、重试和 UNKNOWN 规则明确。
- [ ] 外部请求 ID 能够审计追踪。

### 29.4 版本与生命周期

- [ ] ConnectorVersion 不可原地修改。
- [ ] Manifest 可以固定 Connector 版本引用。
- [ ] Capability Snapshot 可追溯。
- [ ] Connector 撤销优先于历史版本兼容。
- [ ] 环境和 Tenant 连接实例隔离。
- [ ] Adapter 版本升级经过兼容性测试。

---

## 30. 文档结论

CONTRACT-006 确立以下约束：

1. Connector、Adapter 和 Tool 是三个不同层次的对象。
2. Java Platform 管理 Connector 配置、版本、权限和生命周期。
3. Python AI Engine 通过 Adapter Registry 统一执行不同协议。
4. Adapter 不允许动态加载不可信代码。
5. MCP Server 必须经过平台注册、能力审核和 Tool 映射。
6. MCP 能力发现不等于平台授权。
7. HTTP、Database、File 和 SaaS Connector 必须使用各自明确的安全策略。
8. Secret 通过受控 Secret Reference 和短期 Lease 使用。
9. ConnectorVersion 和 Capability Snapshot 必须支持版本追溯。
10. Manifest 固定连接器配置引用，但不固定凭据明文或动态授权结果。
11. 所有 Connector 执行必须继承 CONTRACT-003 和 CONTRACT-005。
12. 外部副作用必须执行幂等和 UNKNOWN 处理规则。
13. Adapter、Connector、Session 和执行记录必须具备独立生命周期。
14. 所有连接器调用必须能够关联 Tenant、Run、Manifest、Tool、Connector 和外部请求 ID。

**最终职责边界：**

- Java Platform：连接器管理、配置版本、授权、凭据引用和生命周期。
- Python AI Engine：Adapter 注册、协议转换、运行时连接和执行。
- Tool Runtime：统一执行入口和安全校验。
- Adapter：负责具体协议实现，不负责授予业务权限。
- MCP Server / External System：提供外部能力和业务结果，不具备平台授权权威。
- Manifest：固定执行所依赖的连接器配置版本。
- Delegation 与 Authorization Service：约束当前 Run 可以执行的动作和资源范围。

本文件属于 V1.0-DRAFT 契约设计，不代表连接器数据库表、MCP 客户端、Adapter 实现、API 或自动化测试已经落地。