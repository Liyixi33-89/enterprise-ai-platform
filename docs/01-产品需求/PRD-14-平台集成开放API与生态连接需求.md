# PRD-14：平台集成、开放 API 与生态连接需求

| 文档属性 | 内容 |
|---|---|
| 所属项目 | 企业级 AI Agent / RAG 平台 |
| 产品基线 | PRD V2.0-DUAL（双后端架构版） |
| 文档编号 | PRD-14 |
| 文档版本 | V1.0-DRAFT |
| 文档状态 | 需求初稿，待跨文档核查与决策冻结 |
| 建立日期 | 2026-12-14 |
| 产品主来源 | `01-产品需求/PRD.md` |
| 核心约束来源 | **`07-接口与事件契约/API契约.md`**（V3.0 迁移后目录名） |
| 架构约束来源 | `02-系统架构/系统架构设计.md` |
| 职责约束来源 | `02-系统架构/Java-Python职责边界.md` |
| 安全约束来源 | `09-安全设计/安全设计.md` |
| 适用架构 | React + Java Platform + Python AI Engine |

> ⚠️ **建档时修正的源路径**：原稿引用的 API 契约目录是 V3.0 迁移前的旧名（`07-API接口设计`），仓库实际为 **`07-接口与事件契约`**。正文已按实际路径引用。
>
> ⚠️ **发现一处接口路径偏差**：原稿 §10.1 写 `/api/v1/approvals/{id}/decide`，**API 契约实际为 `/decision`**。已在 §10.1 修正并标注。
>
> ⚠️ **发现两处缺口**：集成域**零动作**（AUTH-SPEC-001 无 `api_client:*`/`integration:*`/`mcp:*`）；集成域**零数据表**。详见 §16。

---

## 1. 文档目的

### 1.1 建设目标

本模块为企业级 AI Agent / RAG 平台提供**受控的开放 API 和生态连接能力**，使企业能够通过标准化接口将平台能力接入现有业务系统，并允许平台在明确授权、权限约束和安全策略下调用外部业务能力。

**本模块主要解决以下问题**：

1. 企业业务系统如何安全地调用平台 AI 能力。
2. 企业如何将平台中的 Agent、Workflow 等已发布能力提供给业务系统使用。
3. AI Agent 如何在受控范围内调用企业外部业务系统。
4. 平台如何管理外部 Tool、MCP 服务及其版本。
5. 如何统一处理外部连接的认证、授权、超时、错误、审计与结果追踪。
6. **如何防止外部集成绕过租户隔离、资源 ACL、Tool 权限和运行时授权。**

### 1.2 产品目标

| 目标 | 说明 |
|---|---|
| 开放调用 | 提供统一的 Java 公网 API，供企业业务系统调用 |
| 能力复用 | 已发布 Agent、Workflow 可以通过平台受控入口被调用 |
| 生态连接 | 支持受控 HTTP Tool，并为 MCP Client / Server 扩展提供需求基础 |
| 统一治理 | 外部连接具有配置、版本、权限、审核和生命周期 |
| 安全执行 | 外部调用遵循用户权限、Agent 绑定、Tool 策略及数据范围的**权限交集** |
| 可追踪 | 外部调用能够关联 tenant、user、run、toolVersion 和 trace |
| 故障可控 | 对超时、重复请求、未知副作用和外部服务故障提供明确处理规则 |

### 1.3 非目标

**不定义以下能力为首版必需功能**：

- 任意第三方插件市场及插件交易。
- 无审核的 MCP Server 自动发现和自动安装。
- 任意 URL 代理或通用网络转发服务。
- 允许外部系统直接访问 Python 内部 API。
- 允许第三方直接访问 `platform_db` 或 `ai_engine_db`。
- 允许外部系统直接修改平台内部数据库。
- 通过 API 参数直接传递 Provider Key 或平台内部授权凭据。
- 通过 LangGraph interrupt/resume 代替平台审批。
- 对所有外部系统承诺端到端 exactly-once。
- **未经产品决策确认的通用 Webhook 订阅与推送平台。**

---

## 2. 需求来源与依据

| 来源标识 | 含义 |
|---|---|
| `SRC-PRD` | 原始产品总 PRD 明确提出 |
| `SRC-API` | API 契约已有明确规定 |
| `SRC-ARCH` | 系统架构或职责边界已有明确规定 |
| `SRC-SEC` | 安全设计已有明确规定 |
| `SRC-DERIVED` | 为实现已有产品目标而推导的必要需求 |
| `SRC-OPEN` | 当前来源无法确定，必须由后续决策确认 |

> **需求来源不是开发状态，也不代表功能已经实现。**

### 2.1 原始产品需求依据（总 PRD V2.0）

1. 产品定位：支持企业业务 API / MCP 集成。
2. 模型管理：支持通过平台统一管理模型供应商与模型能力。
3. Tool：首版支持内置 Tool 和受控 HTTP Tool。
4. Tool 扩展：P1 支持 MCP Client / Server。
5. Agent：通过已发布版本执行工具调用。
6. Workflow：通过已发布版本执行受控节点。
7. 前端：React 只访问 Java 公网 API。
8. API：公网 Java `/api/v1`，内部 Python `/internal/v1`。
9. 安全：**服务身份不等于用户授权**。
10. 异步：跨服务采用 Outbox/Inbox、至少一次投递和幂等处理。

### 2.2 本篇依赖的架构约束

- Java 是平台管理与治理中心；Python 是 AI 能力执行中心。
- Java 管理 Tool 注册、Schema、版本、审核、风险与连接策略。
- Python 负责在授权范围内发现、执行和校验 Tool。
- **Python 不得自行注册 Tool 或扩大 Tool 权限。**
- 跨服务通过 API/MQ 协作，**不允许跨库 JOIN、外键或直接读写**。
- **平台对外部业务调用不提供任意代理能力。**

---

## 3. 业务角色

| 角色 | 主要职责 | 主要权限范围 |
|---|---|---|
| 平台管理员 | 平台级集成政策管理 | 平台级集成配置与审计 |
| 企业管理员 | 企业集成管理 | 本租户集成资源 |
| AI 开发者 | 配置 Agent/Tool 集成 | 已授权的 Tool、Agent 和 Workflow |
| Tool 管理员 | Tool 注册、Schema、风险与审核 | 授权范围内的 Tool 管理 |
| 普通员工 | 使用已发布 AI 应用 | 通过用户授权使用集成能力 |
| 运维人员 | 连接故障排查 | 受权查看连接状态及脱敏日志 |
| 外部业务系统 | 调用平台开放能力 | 仅限已分配的 API 客户端权限 |

> **外部系统身份不得自动继承企业员工身份。**
> **外部系统获得 API 调用资格，不代表它有权读取任意用户会话、知识库或其他租户数据。**

---

## 4. 系统职责边界

### 4.1 总体架构

| 层级 | 负责内容 | **禁止事项** |
|---|---|---|
| React | 集成管理界面、调用调试、连接状态展示 | **直接访问 Python 内部 API** |
| Java Platform | 公网 API、API 客户端治理、集成配置、权限、审批、审计 | **实现第二套 Agent/Tool 执行引擎** |
| Python AI Engine | AI 运行期间的 Tool/MCP 执行 | **独立发布平台管理对象** |
| MQ | Java 与 Python 的受控命令和事实事件 | **作为任意外部系统的公共 API** |
| 外部业务系统 | 调用被授权的平台能力或提供受控业务能力 | **直接访问平台内部数据库** |

### 4.2 API 访问边界

| 接口范围 | 路径 | 访问方 | 是否公网 |
|---|---|---|---|
| 平台公共 API | `/api/v1/**` | React、授权外部业务系统 | **是** |
| Python 内部 API | `/internal/v1/**` | Java、经过授权的内部服务 | **否** |
| MQ 命令通道 | `platform.ai.commands` | Java 与 Python | 否 |
| MQ 事实事件通道 | `engine.platform.events` | Python 与 Java | 否 |

> **外部业务系统不得因为拥有公共 API 凭据，就获得访问 `/internal/v1/**` 的能力。**

---

## 5. 功能需求

### 5.1 开放 API 基础能力

| 需求编号 | 需求名称 | 详细需求 | 优先级 | 来源 |
|---|---|---|---|---|
| INT-001 | 统一公网 API 入口 | 平台对外提供统一 Java 公网 API，基础路径为 `/api/v1`。 | P0 | SRC-API |
| INT-002 | 统一身份认证 | 所有受保护 API 必须经过 Java 身份认证，**不允许仅凭客户端自报 `userId` 或 `tenantId` 建立身份**。 | P0 | SRC-API、SRC-SEC |
| INT-003 | 租户上下文 | API 请求的 tenant 上下文必须来自**可信认证主体和服务端授权关系**。 | P0 | SRC-SEC |
| INT-004 | 统一请求格式 | API 统一使用 JSON 请求与响应；文件上传等特殊场景使用明确规定的媒体类型。 | P0 | SRC-API |
| INT-005 | 统一响应封装 | 单资源响应采用 `{data, traceId}`；分页响应提供 `items/total/page/size`。 | P0 | SRC-API |
| INT-006 | 统一错误结构 | 错误采用稳定错误码、脱敏 message、可选 details 和 `traceId`。 | P0 | SRC-API |
| INT-007 | HTTP 状态码约定 | 统一处理 401/403/404/409/412/422/428/429/503/504 等状态。 | P0 | SRC-API |
| INT-008 | API 版本管理 | 公网 API 使用显式版本路径，避免无版本接口长期演进造成消费者兼容问题。 | P0 | SRC-DERIVED |
| INT-009 | 请求追踪 | 每个 API 请求应具有 `traceId`，并将 W3C `traceparent` 传递到内部调用链。 | P0 | SRC-PRD、SRC-API |
| INT-010 | 敏感响应控制 | 含凭据、授权或个人数据的响应必须设置合理缓存策略；**敏感响应使用 `no-store`**。 | P0 | SRC-API、SRC-SEC |

### 5.2 API 客户端与调用授权

| 需求编号 | 需求名称 | 详细需求 | 优先级 | 来源 |
|---|---|---|---|---|
| INT-011 | 外部调用主体管理 | 平台应能够识别外部业务系统的调用主体，并将其与租户及授权范围建立关联。 | P0 | SRC-DERIVED |
| INT-012 | 客户端授权范围 | 外部调用主体只能执行被**明确授予**的 API 动作和资源范围。 | P0 | SRC-SEC |
| INT-013 | 最小权限原则 | **API 客户端权限不得默认等同于企业管理员或平台管理员权限。** | P0 | SRC-SEC |
| INT-014 | 凭据生命周期 | API 客户端认证凭据应具有创建、禁用、轮换和失效管理能力。 | P0 | SRC-DERIVED |
| INT-015 | 凭据安全存储 | 凭据不得明文展示或写入前端代码、URL、普通日志和非授权配置。 | P0 | SRC-SEC |
| INT-016 | 认证失败处理 | 无效、过期、禁用或签名校验失败的调用凭据必须拒绝访问。 | P0 | SRC-SEC |
| INT-017 | API 资源授权 | API 对 Agent、Workflow、Conversation、Knowledge Base 等资源的访问必须进行**资源级授权**。 | P0 | SRC-PRD、SRC-SEC |
| INT-018 | 跨租户隔离 | 外部调用主体不得通过修改资源 ID、tenant 参数或请求 Header 访问其他租户资源。 | P0 | SRC-SEC |
| INT-019 | 调用审计 | 平台应记录外部调用主体、租户、动作、资源、时间、结果和 `traceId` 等审计信息。 | P0 | SRC-SEC |
| INT-020 | 凭据撤销 | **凭据禁用或授权撤销后，后续受保护调用必须拒绝，不得仅依赖长期缓存权限。** | P0 | SRC-SEC |

> **说明**：INT-011~020 是实现企业业务系统开放接入所需的产品需求细化。源文件**没有冻结**具体 API Key、OAuth2 Client Credentials 或其他客户端认证方案，因此本篇**不将某一种认证机制写成已经确定的架构决策**（见 `INT-DEC-001`）。

### 5.3 已发布 AI 能力开放调用

| 需求编号 | 需求名称 | 详细需求 | 优先级 | 来源 |
|---|---|---|---|---|
| INT-021 | Agent 开放调用 | 外部授权系统可以通过 Java 公网 API 调用**已发布且有权访问**的 Agent 版本。 | P0 | SRC-PRD、SRC-API |
| INT-022 | Workflow 开放调用 | 外部授权系统可以通过 Java 公网 API 调用**已发布且有权访问**的 Workflow 版本。 | P0 | SRC-PRD、SRC-API |
| INT-023 | 版本指定 | 调用请求必须绑定**明确的已发布版本**，不允许运行时静默替换为未授权的新版本。 | P0 | SRC-API、SRC-ARCH |
| INT-024 | 可靠创建运行 | 创建 AI 运行必须经过 Java 认证、授权和可靠任务创建流程。 | P0 | SRC-API |
| INT-025 | 异步响应 | 长时间运行的 Agent/Workflow 应通过异步任务机制执行，创建成功后返回 **202 + `runId`/`taskId`**。 | P0 | SRC-PRD、SRC-API |
| INT-026 | 运行状态查询 | 外部调用主体**只能查询自己有权访问**的运行状态和结果。 | P0 | SRC-API、SRC-SEC |
| INT-027 | 运行事件订阅 | 授权调用方可以通过 Java 公网事件接口观察指定 run 的执行事件。 | P0 | SRC-API |
| INT-028 | 事件断点续传 | 事件订阅支持 `Last-Event-ID`，断线后可以继续观察原 run。 | P0 | SRC-API |
| INT-029 | 订阅与执行分离 | **事件订阅仅用于观察运行，不得创建新运行或隐式取消现有运行。** | P0 | SRC-API |
| INT-030 | 独立取消入口 | 外部系统如获授取消权限，可以通过 Java 公网 API 提交取消意图；**只有 Python 确认后才能显示取消完成**。 | P0 | SRC-PRD、SRC-API |
| INT-031 | 幂等创建 | 创建运行、任务等有副作用操作必须支持 `Idempotency-Key`，并绑定请求规范化 Hash。 | P0 | SRC-API |
| INT-032 | 幂等冲突 | **相同 `Idempotency-Key` 对应不同请求内容时必须返回 409，不得执行第二次操作。** | P0 | SRC-API |
| INT-033 | 版本与授权分离 | **运行 manifest 冻结配置版本，但运行期间仍需动态复查用户及资源授权。** | P0 | SRC-PRD、SRC-SEC |
| INT-034 | 运行结果脱敏 | 返回运行结果、事件、Trace 或引用时，必须根据原始资源权限进行校验和必要脱敏。 | P0 | SRC-SEC |

### 5.4 外部业务系统连接

| 需求编号 | 需求名称 | 详细需求 | 优先级 | 来源 |
|---|---|---|---|---|
| INT-035 | 外部连接登记 | 平台应能够登记**经审核的**外部业务连接及其所属租户、用途和管理状态。 | P0 | SRC-DERIVED |
| INT-036 | 连接配置管理 | 外部连接配置应与普通 Tool 配置**分离管理**，避免连接凭据和业务参数混杂。 | P0 | SRC-DERIVED |
| INT-037 | 连接版本 | 已发布 Agent/Workflow 所引用的连接配置必须具有可追踪版本或稳定引用。 | P0 | SRC-ARCH |
| INT-038 | 连接测试 | 管理员可在授权范围内测试连接可用性，**测试结果不得泄露凭据或敏感响应正文**。 | P0 | SRC-DERIVED |
| INT-039 | 连接禁用 | 管理员禁用连接后，后续调用必须拒绝使用该连接。 | P0 | SRC-DERIVED |
| INT-040 | 连接范围限制 | **连接必须限定可访问的主机、协议、路径或业务操作，不允许演变为任意 URL 代理。** | P0 | SRC-SEC |
| INT-041 | 连接超时 | 外部连接调用必须具有连接超时、读取超时和整体执行截止时间约束。 | P0 | SRC-PRD、SRC-SEC |
| INT-042 | 响应大小限制 | 外部服务响应必须受到大小、格式和解析资源限制。 | P0 | SRC-SEC |
| INT-043 | 连接失败分类 | 外部连接应区分认证失败、权限拒绝、超时、网络错误、协议错误和业务错误。 | P0 | SRC-DERIVED |
| INT-044 | 敏感信息保护 | **外部连接凭据不得进入浏览器、Prompt、checkpoint、MQ 消息或普通执行日志。** | P0 | SRC-SEC |

### 5.5 HTTP Tool 集成

| 需求编号 | 需求名称 | 详细需求 | 优先级 | 来源 |
|---|---|---|---|---|
| INT-045 | 受控 HTTP Tool | 平台首版支持经过**注册和审核**的受控 HTTP Tool。 | P0 | SRC-PRD |
| INT-046 | Tool 注册 | Java 负责 HTTP Tool 注册、描述、版本和生命周期管理。 | P0 | SRC-ARCH |
| INT-047 | 输入 Schema | Tool 必须定义输入 JSON Schema，执行前由 Python 进行**严格校验**。 | P0 | SRC-PRD、SRC-SEC |
| INT-048 | 输出 Schema | Tool 应定义输出结构或输出校验规则，防止未预期的数据结构进入 Agent 上下文。 | P0 | SRC-PRD |
| INT-049 | Tool 风险标签 | Tool 应具有 `READ`、`WRITE` 或 `APPROVAL_REQUIRED` 等**效果标签**。 | P0 | SRC-SEC |
| INT-050 | Tool 权限交集 | Tool 执行权限必须满足**用户权限、AgentVersion 绑定、Tool 策略和数据/网络范围的交集**。 | P0 | SRC-PRD、SRC-SEC |
| INT-051 | Tool 版本冻结 | Agent 运行应使用**已绑定**的 Tool 版本，不能因后台更新而静默改变运行定义。 | P0 | SRC-ARCH |
| INT-052 | Tool 输出校验 | Python 应对外部返回内容执行 Schema 校验、必要的脱敏及预算控制。 | P0 | SRC-ARCH、SRC-SEC |
| INT-053 | Tool 调用审计 | 每次 Tool 调用应记录 `toolVersion`、`runId`、调用主体、结果状态及 trace 信息。 | P0 | SRC-SEC |
| INT-054 | **高风险 Tool 禁用保护** | **未实现 Java 真实审批和一次性票据消费前，高风险 Tool 必须保持禁用。** | P0 | SRC-SEC |
| INT-055 | **外部副作用 UNKNOWN** | 写操作结果未知时必须进入 `UNKNOWN` 或待核验状态，**禁止盲目重试**。 | P0 | SRC-PRD、SRC-SEC |
| INT-056 | 幂等调用保护 | 对外部写操作应使用稳定业务幂等标识或结果查询机制，**不能仅依赖 HTTP 重试**。 | P0 | SRC-SEC |
| INT-057 | 工具调用预算 | Tool 执行必须遵守运行 deadline、调用次数及其他已配置预算。 | P0 | SRC-PRD |

### 5.6 MCP 生态连接

> **原始总 PRD 将 MCP Client / Server 列为 P1 扩展能力。本节不将 MCP 写成首版 P0 的已实现功能。**

| 需求编号 | 需求名称 | 详细需求 | 优先级 | 来源 |
|---|---|---|---|---|
| INT-058 | MCP Client 能力 | 平台后续支持受控连接外部 MCP Server，并将其能力纳入 Tool 治理体系。 | **P1** | SRC-PRD |
| INT-059 | MCP Server 能力 | 平台后续支持在受控条件下向外部 MCP Client 提供平台能力。 | **P1** | SRC-PRD |
| INT-060 | MCP 服务登记 | MCP Server 必须经过**登记、审核和连接策略配置**后才能使用。 | P1 | SRC-ARCH、SRC-SEC |
| INT-061 | **MCP 工具发现** | Python 可以在授权连接范围内发现 MCP Server 提供的工具，**但发现结果不得自动获得执行权限**。 | P1 | SRC-ARCH |
| INT-062 | MCP Schema 校验 | **MCP 工具的输入输出结构必须经过校验，不能信任外部 Server 提供的描述或 Schema。** | P1 | SRC-SEC |
| INT-063 | MCP 工具绑定 | MCP 工具必须绑定**已审核的 Tool 版本**及允许的 Agent/Workflow 范围。 | P1 | SRC-ARCH、SRC-SEC |
| INT-064 | MCP 连接授权 | MCP 连接必须具有明确的租户、服务、资源和操作授权范围。 | P1 | SRC-SEC |
| INT-065 | MCP 凭据隔离 | MCP 凭据不得进入前端、Prompt、checkpoint、MQ 或普通日志。 | P1 | SRC-SEC |
| INT-066 | MCP 网络安全 | MCP 连接必须遵循 HTTPS 白名单、IP 解析校验、**DNS rebinding 防护**和重定向检查等安全要求。 | P1 | SRC-SEC |
| INT-067 | MCP 连接审计 | MCP 工具发现、执行、失败和连接变更应可审计。 | P1 | SRC-DERIVED |
| INT-068 | MCP 服务撤销 | MCP Server 被禁用或撤销授权后，不得继续接受新的受保护调用。 | P1 | SRC-SEC |

### 5.7 外部事件与异步协作

| 需求编号 | 需求名称 | 详细需求 | 优先级 | 来源 |
|---|---|---|---|---|
| INT-069 | 平台内部命令通道 | Java 与 Python 使用受控 MQ 命令通道传递执行、取消、恢复及文档处理等命令。 | P0 | SRC-API、SRC-ARCH |
| INT-070 | 平台内部事实事件 | Python 通过受控事实事件通道报告运行状态、Usage、删除 ACK 和评估结果等事实。 | P0 | SRC-API、SRC-ARCH |
| INT-071 | 事件 Envelope | 事件应包含 `schemaVersion`/`eventId`/`producer`/`type`/`tenantId`/`runId`/`occurredAt`/`traceparent` 等必要字段。 | P0 | SRC-API |
| INT-072 | 事件去重 | 消费者应根据稳定 `eventId`、`commandId` 等标识执行**幂等处理**。 | P0 | SRC-API |
| INT-073 | 事件乱序处理 | 消费者应根据 `aggregateVersion` 或 `eventSeq` 识别并处理乱序事件，**不能让旧事件覆盖新状态**。 | P0 | SRC-API |
| INT-074 | Outbox/Inbox | 需要可靠跨服务投递的命令和事实事件必须使用**本地事务、Outbox/Inbox 和幂等消费机制**。 | P0 | SRC-PRD、SRC-ARCH |
| INT-075 | 对账补偿 | 消息丢失、消费失败或投影不一致时，应提供**受控对账能力**恢复事实与平台投影。 | P0 | SRC-API |
| INT-076 | **外部事件隔离** | **内部 MQ 事件不能直接暴露给外部业务系统**；如需外部事件订阅，应经过单独的公共接口授权设计。 | P0 | SRC-SEC、SRC-DERIVED |

### 5.8 前端集成管理

| 需求编号 | 需求名称 | 详细需求 | 优先级 | 来源 |
|---|---|---|---|---|
| INT-077 | 集成管理入口 | 管理工作台应提供受授权的集成配置与状态管理入口。 | P1 | SRC-PRD、SRC-DERIVED |
| INT-078 | 连接详情 | 展示连接名称、类型、所属租户、版本、启用状态和**脱敏配置摘要**。 | P1 | SRC-DERIVED |
| INT-079 | 连接测试界面 | 提供连接测试入口和脱敏结果展示，**不展示凭据原文**。 | P1 | SRC-DERIVED |
| INT-080 | Tool 集成管理 | 管理员可查看 Tool 的 Schema、版本、风险标签、绑定关系和审核状态。 | P0 | SRC-PRD |
| INT-081 | MCP 管理界面 | MCP Client / Server 能力进入 P1 后，再提供相应的连接管理和工具发现界面。 | P1 | SRC-PRD |
| INT-082 | API 调试 | 授权开发者可以调试已开放的 API，**但调试过程不能绕过服务端授权、预算和审计**。 | P1 | SRC-DERIVED |
| INT-083 | 敏感状态清理 | 退出登录或身份变化时，应清理 API 调试状态、敏感缓存、连接编辑状态和活动订阅。 | P0 | SRC-SEC |

**合计：83 条需求（P0 67 / P1 16）**---

## 6. 核心业务流程

### 6.1 外部业务系统调用 Agent

```text
1.  外部系统向 Java 公网 API 发起请求
2.  Java 验证调用主体及凭据
3.  Java 根据调用主体确定可信租户和授权范围
4.  Java 验证 Agent 资源、已发布版本和调用权限
5.  Java 创建可靠任务并写入 Outbox
6.  Java 将受控执行命令发送至 Python
7.  Python 验证服务身份、Delegation、manifestHash 和运行范围
8.  Python 执行 Agent，并在工具、知识读取和输出前复查必要权限
9.  Python 持久化执行事实和事件
10. Java 消费事件并更新平台状态投影
11. 外部系统通过 Java API 查询状态、结果或订阅 SSE
```

**约束**：

- **外部系统不能直接启动 Python 执行接口。**
- **不能因调用主体认证成功就跳过资源授权。**
- 创建运行失败不能伪装为运行成功。
- **SSE 断线不能触发第二次 Agent 运行。**

### 6.2 Agent 调用外部 HTTP Tool

```text
1.  Java 管理员注册 HTTP Tool
2.  Tool 配置输入输出 Schema、风险标签、连接范围和版本
3.  Tool 经过审核后，允许绑定到指定 AgentVersion
4.  Agent 运行时 Python 读取已冻结的 Tool 版本
5.  Python 验证 Delegation 和当前用户授权
6.  Python 校验参数 Schema、网络目标和执行预算
7.  高风险操作向 Java 请求审批和一次性票据
8.  Python 执行外部请求并校验响应
9.  Python 持久化 Tool 调用结果及副作用状态
10. Java 接收事实事件并记录审计
```

> **如果外部写操作超时、无法确认是否成功，则必须进入 `UNKNOWN` 或核验流程，不能直接重新发送写请求。**

### 6.3 MCP Client 连接外部 Server（P1 目标能力）

```text
1. 管理员登记 MCP Server
2. Java 保存连接配置、授权范围、风险策略和版本
3. 管理员审核连接及可使用的工具范围
4. Python 在受控连接范围内发现 MCP 工具
5. 平台将经过审核的工具绑定到 ToolVersion
6. Agent 运行时按绑定版本调用 MCP 工具
7. Python 执行授权、Schema、网络及预算检查
8. 执行结果进入 Python 执行记录和平台审计链路
```

> **工具发现不代表自动授权；外部 MCP Server 的描述和响应均视为不可信数据。**

---

## 7. 核心业务规则

| 规则编号 | 规则 | 约束 |
|---|---|---|
| `INT-RULE-001` | 公网入口唯一 | React 和外部业务系统通过 Java 公网 API 访问平台 |
| `INT-RULE-002` | 内部 API 隔离 | Python `/internal/v1/**` 不对公网开放 |
| `INT-RULE-003` | **身份与授权分离** | **API 客户端认证成功不代表拥有所有资源权限** |
| `INT-RULE-004` | 租户上下文可信 | tenant 必须来自可信身份和服务端授权关系 |
| `INT-RULE-005` | 版本不可变 | 已发布配置版本不可被原地修改 |
| `INT-RULE-006` | **权限动态复查** | **manifest 冻结配置，不冻结运行期间的权限** |
| `INT-RULE-007` | Tool 权限交集 | 用户权限、Agent 绑定、Tool 策略和数据/网络范围共同决定权限 |
| `INT-RULE-008` | 审批唯一权威 | 高风险审批由 Java 管理并一次性消费 |
| `INT-RULE-009` | **MCP 发现不授权** | **MCP 工具发现不能自动产生执行权限** |
| `INT-RULE-010` | 网络出口受控 | 禁止任意 URL 代理和访问未授权内网目标 |
| `INT-RULE-011` | 敏感信息不传播 | Key、Token 和秘密不得进入 Prompt、checkpoint、MQ 和普通日志 |
| `INT-RULE-012` | 幂等边界明确 | 平台任务创建可通过 `Idempotency-Key` 防重复；**外部副作用仍需独立幂等或核验** |
| `INT-RULE-013` | **UNKNOWN 不盲重试** | 外部写操作结果未知时必须先核验 |
| `INT-RULE-014` | 事件至少一次 | MQ 至少一次投递，消费者必须支持幂等和乱序处理 |
| `INT-RULE-015` | 追踪贯通 | 公网请求、平台任务、Python 执行及外部调用贯穿 `traceparent` 和 `runId` |

---

## 8. 非功能需求

### 8.1 安全要求

1. 所有公网 API 必须经过身份认证和**资源级授权**。
2. API 凭据必须安全保存、轮换和撤销。
3. 服务间通信采用 **mTLS 和短期签名 Delegation**。
4. Python 必须验证 Delegation 的签名、issuer、audience、有效期及授权范围。
5. 外部连接必须执行 **SSRF 防护**。
6. **DNS 解析必须校验全部目标 IP，防止 DNS rebinding。**
7. **重定向必须逐跳校验，跨 origin 不得转发授权头。**
8. HTTP 响应大小、压缩比例、超时和解析资源必须受限。
9. **MCP Server 不得通过工具描述改变平台授权策略。**
10. 连接凭据必须遵循**秘密租约和最小权限原则**。

### 8.2 可用性与可靠性

1. 外部连接失败不能导致平台管理功能整体不可用。
2. Python 不可用时，Java 仍应能够管理集成配置和授权。
3. **Java 授权服务不可用时，Python 对受保护操作必须 fail-closed。**
4. 外部依赖超时不得无限占用执行 Worker。
5. MQ 故障时应依赖 Outbox/Inbox 和对账机制恢复。
6. 重复消息不得导致重复创建任务或重复授权消费。
7. **外部写操作结果未知时，不得以普通重试策略处理。**

### 8.3 性能要求

> 总 PRD 对普通管理 API 给出 **P95 < 500ms** 目标，但**不包含模型调用、文档解析和外部业务系统响应时间**。

- 普通集成管理 API 遵循平台普通管理 API 性能目标。
- **外部业务 API 的端到端耗时受外部系统影响，不能直接套用 500ms SLA。**
- AI 运行入口应**快速完成任务创建并返回 202**。
- 外部 Tool 调用必须受到**独立 deadline 和预算限制**。

### 8.4 可观测性

每次集成调用至少应能关联：

`tenantId` / 调用主体标识 / `runId`（适用时）/ `toolVersionId`（适用时）/ `connectionId`（适用时）/ `traceId`/`traceparent` / 调用时间 / 执行结果状态 / 错误分类 / 耗时 / **是否产生外部副作用** / **UNKNOWN 核验状态**（适用时）

> 日志默认记录 ID、Hash、状态、时间和必要计量信息，**不默认保存完整业务正文或秘密**。

---

## 9. 数据对象需求

> **本节只定义逻辑数据对象，不代表数据库表已经确定。**

| 逻辑对象 | 主要职责 | 归属建议 | 状态 |
|---|---|---|---|
| ApiClient | 外部 API 调用主体 | Java | 待 DB 设计 |
| ApiClientCredential | 外部调用凭据及生命周期 | Java | 待安全设计与 DB 设计 |
| ApiPermissionScope | API 动作与资源授权范围 | Java | 待 DB 设计 |
| IntegrationConnection | 外部业务连接配置 | Java | 待 DB 设计 |
| IntegrationConnectionVersion | 外部连接配置版本 | Java | 待 DB 设计 |
| ToolDefinition | Tool 定义及管理元数据 | Java | **已有架构职责** |
| ToolVersion | Tool 不可变版本 | Java | **已有架构职责** |
| ToolExecution | Tool 实际执行记录 | Python | **待核对现有执行模型** |
| McpServerConnection | MCP Server 连接 | Java | **P1**，待 DB 设计 |
| McpDiscoveredTool | MCP 发现的工具信息 | Python 执行事实与 Java 管理引用需明确 | **P1**，待决策 |
| ExternalCallRecord | 外部调用结果及状态 | 按调用事实归属设计 | 待决策 |
| IntegrationAuditRecord | 集成配置与授权变更审计 | Java | **待核对现有审计模型** |

**重要约束**：

1. **不得因为新增逻辑对象就直接创建数据库表。**
2. 必须先检查现有数据字典和 ER 图是否已经覆盖相同实体。
3. **Java 管理对象与 Python 执行事实不能因名称相似就合并成共享表。**
4. 两个数据库之间**不得建立跨库外键或直接查询关系**。
5. Tool 执行记录的最终数据归属必须遵守 **Java 管理配置、Python 执行事实**的职责边界。

---

## 10. API 契约范围

> 本篇遵循已有 **`07-接口与事件契约/API契约.md`**。

### 10.1 已有公共接口

| Method | API | 本篇关联 | 核对 |
|---|---|---|---|
| POST | `/api/v1/ai/runs` | 外部系统创建 Agent / Workflow 运行 | ✅ 契约第 57 行 |
| GET | `/api/v1/ai/runs/{runId}` | 查询运行状态 | ✅ 第 58 行 |
| GET | `/api/v1/ai/runs/{runId}/events` | SSE 事件订阅与续传 | ✅ 第 59 行 |
| POST | `/api/v1/ai/runs/{runId}/cancel`、`/resume` | 取消/恢复运行 | ✅ 第 60 行 |
| POST | **`/api/v1/approvals/{approvalId}/decision`** | 审批决策 | ✅ 第 65 行 ⚠️ **原稿写 `/decide` 已修正** |

> 以上公共接口是源 API 契约**已有内容，不代表已经实现**。

### 10.2 已有内部接口

| Method | API | 用途 |
|---|---|---|
| POST | `/internal/v1/definitions/validate` | Python 校验配置定义 |
| POST | `/internal/v1/executions` | 创建或获取既有执行 |
| POST | `/internal/v1/retrievals` | 受控 RAG 检索 |
| POST | `/internal/v1/providers/test` | 模型供应商连接测试 |
| POST | `/internal/v1/authorizations/check` | Python 请求 Java 授权检查 |
| POST | `/internal/v1/secret-leases` | 申请受限秘密租约 |
| POST | `/internal/v1/approvals/{approvalId}/consume` | 一次性审批消费 |
| POST | `/internal/v1/runtime-events` | 执行事实受控回报 |

> **这些内部接口不能作为外部开放 API 使用。**

### 10.3 本篇尚未定义的公共接口

**以下接口属于待补充的产品需求，不应假设已存在**：

- API 客户端管理接口。
- API 客户端凭据轮换接口。
- 外部连接管理接口。
- 外部连接测试接口。
- MCP Server 管理接口。
- MCP 工具发现和审核接口。
- 外部事件订阅接口。
- SDK 授权与管理接口。

> 后续应在 API 契约中统一定义请求、响应、错误码、幂等规则和授权要求。

---

## 11. 验收标准

### 11.1 公网 API 验收

| 验收编号 | 验收场景 | 通过条件 |
|---|---|---|
| INT-AT-001 | 未认证调用 | 返回 401，不创建任务 |
| INT-AT-002 | 无权限调用 | 返回 403 或按资源隐藏策略返回 404 |
| INT-AT-003 | 跨租户资源访问 | 不返回其他租户数据 |
| INT-AT-004 | 错误请求格式 | 返回统一错误结构 |
| INT-AT-005 | 敏感数据响应 | 不返回 Key、Token 和内部凭据 |
| INT-AT-006 | 重复创建请求 | 同一 `Idempotency-Key` 不重复创建运行 |
| INT-AT-007 | 幂等键参数冲突 | 相同键、不同请求内容返回 **409** |
| INT-AT-008 | 事件断线续传 | 使用 `Last-Event-ID` 恢复原运行事件 |
| INT-AT-009 | 事件过期 | 返回明确过期错误，**不创建新运行** |
| INT-AT-010 | Python 服务不可用 | 返回依赖不可用或任务状态，**不伪造成功** |

### 11.2 外部连接验收

| 验收编号 | 验收场景 | 通过条件 |
|---|---|---|
| INT-AT-011 | 未登记连接 | 拒绝执行 |
| INT-AT-012 | 已禁用连接 | 拒绝新的调用 |
| INT-AT-013 | 非白名单主机 | 拒绝连接 |
| INT-AT-014 | **DNS rebinding** | **不得连接未经校验的目标 IP** |
| INT-AT-015 | 恶意重定向 | 逐跳校验失败时拒绝 |
| INT-AT-016 | 响应超限 | 中止读取并记录安全事件 |
| INT-AT-017 | 连接超时 | 在配置的 deadline 内终止 |
| INT-AT-018 | 外部凭据泄露检查 | **前端、日志、Prompt、checkpoint、MQ 中均不存在秘密原文** |

### 11.3 Tool 与 MCP 验收

| 验收编号 | 验收场景 | 通过条件 |
|---|---|---|
| INT-AT-019 | Tool Schema 不匹配 | 执行前拒绝 |
| INT-AT-020 | Agent 未绑定 Tool | 拒绝调用 |
| INT-AT-021 | 用户无资源权限 | 拒绝调用 |
| INT-AT-022 | 高风险 Tool 无审批 | **不执行外部副作用** |
| INT-AT-023 | 审批参数被篡改 | 一次性票据消费失败 |
| INT-AT-024 | **外部写请求超时** | **进入 `UNKNOWN` 或核验流程，不盲重试** |
| INT-AT-025 | MCP 工具未审核 | 不允许 Agent 调用 |
| INT-AT-026 | MCP Server 被撤销 | 后续受保护调用被拒绝 |
| INT-AT-027 | **MCP 描述注入** | **不能改变平台授权和工具策略** |

### 11.4 消息与可靠性验收

| 验收编号 | 验收场景 | 通过条件 |
|---|---|---|
| INT-AT-028 | MQ 重复投递 | 消费端幂等处理 |
| INT-AT-029 | MQ 事件乱序 | **旧事件不能覆盖新状态** |
| INT-AT-030 | Outbox 发布中断 | 可通过扫描和重投恢复 |
| INT-AT-031 | 消费端故障 | 不丢失已持久化事实 |
| INT-AT-032 | 外部副作用未知 | **不自动盲目重放** |
| INT-AT-033 | Trace 关联 | 公网请求、Python 执行和外部调用能够关联 |

---

## 12. 跨文档依赖

| 依赖文档 | 依赖内容 | 状态 |
|---|---|---|
| 总 PRD V2.0 | 企业业务 API、HTTP Tool、MCP、Agent、Workflow | ✅ |
| Java-Python 职责边界 | Tool 管理与执行归属 | ✅ |
| 系统架构设计 | 公网与内部 API、MQ、双数据库 | ✅ |
| **`07-接口与事件契约/API契约.md`** | API 路径、幂等、错误、SSE、事件协议 | ✅ **路径已修正** |
| 安全设计 | Delegation、SSRF、秘密租约、审批 | ✅ |
| 数据字典 | 现有连接、Tool、执行和审计对象 | ✅ **已核对** |
| ER 图 | 实体关系和租户隔离 | ✅ |
| 测试验收矩阵 | 安全、可靠性、集成测试 | ✅ |
| 开发任务清单 | 工程实施状态 | ✅ |
| AUTH-SPEC-001 | 权限动作 | ⚠️ **集成域零动作，见 §16.2** |
| PRD-07 | Tool 注册与执行 | ✅ V1.0 |
| PRD-10 | Task/Run/Execution | ✅ V1.0 |
| PRD-12 | 审计与监控 | ✅ V1.0 |

---

## 13. 待决策事项

| 决策编号 | 待决策事项 | 当前状态 | 影响范围 | 关闭条件 |
|---|---|---|---|---|
| `INT-DEC-001` | 外部 API 客户端认证方式：OAuth2 Client Credentials、API Key 或其他组合 | `OPEN` | API 身份与凭据管理 | 明确认证方式、令牌生命周期及撤销机制 |
| `INT-DEC-002` | 外部 API 是否支持企业级 SDK，以及首批 SDK 语言 | `OPEN` | 开放 API、开发者体验 | 明确 SDK 范围、语言和维护责任 |
| `INT-DEC-003` | 外部连接配置是否需要支持**每租户独立凭据及共享连接** | `OPEN` | IntegrationConnection 数据模型 | 明确连接隔离和凭据归属规则 |
| `INT-DEC-004` | 外部业务系统是否需要接收**平台主动推送事件** | `OPEN` | Webhook / 事件订阅 | 明确事件范围、签名、重试、补偿与安全规则 |
| `INT-DEC-005` | MCP Client 首批支持的传输协议和连接模式 | `OPEN` | Python MCP Adapter | 明确协议、认证、超时和网络限制 |
| `INT-DEC-006` | MCP Server 首批开放哪些平台能力 | `OPEN` | MCP Server | 明确暴露的资源、工具、权限与租户隔离模型 |
| `INT-DEC-007` | MCP 发现工具的审核及版本升级策略 | `OPEN` | ToolVersion、MCP 管理 | 明确自动发现与人工审核的边界 |
| `INT-DEC-008` | API 客户端的限流、配额与计量是否**独立于用户配额** | `OPEN` | API 网关、Billing | 明确客户端、用户和租户的配额关系 |
| `INT-DEC-009` | 外部连接调用记录的保存期限及正文保留策略 | `OPEN` | Audit、Monitoring、数据留存 | 与平台留存政策统一并完成安全审批 |

> **说明**：
> - `OAuth2 Client Credentials`、`API Key` **仅是候选方案**，不是已经冻结的决定。
> - **Webhook 目前不是总 PRD 已明确的 P0 能力。**
> - MCP Client / Server 属于总 PRD 明确列出的 **P1 扩展方向**，但具体协议与能力范围仍需确认。
> - **不将尚未确认的第三方集成平台或插件市场写成首版交付要求。**

---

## 14. 版本与优先级建议

| 能力 | 产品优先级 | 说明 |
|---|---|---|
| Java 公网 API 基础契约 | P0 | 平台基础能力 |
| 外部业务系统调用已发布 Agent | P0 | 核心业务 API |
| 外部业务系统调用已发布 Workflow | P0 | 核心业务 API |
| API 身份、租户、资源授权 | P0 | 安全基础 |
| HTTP Tool 注册与受控执行 | P0 | 首版 Tool 能力 |
| 连接安全、秘密保护、调用审计 | P0 | 随首版交付 |
| MQ Outbox/Inbox 与幂等 | P0 | 可靠性基础 |
| **MCP Client** | **P1** | 生态扩展 |
| **MCP Server** | **P1** | 生态扩展 |
| **API SDK** | **待决策** | 原始 PRD 未冻结语言和范围 |
| **Webhook** | **待决策** | 原始 PRD 未明确列为首版能力 |
| **插件市场** | **P2 候选方向** | 需独立产品范围确认 |

---

## 15. 本篇完成条件

PRD-14 只有满足以下条件，才能从 DRAFT 转为正式基线：

1. 所有功能需求均能追溯到总 PRD、架构、安全约束或明确标记为必要推导。
2. **不与 PRD-07 Tool、PRD-10 Task、PRD-12 Audit 等专题重复定义同一权威规则。**
3. Java 与 Python 的管理/执行职责没有冲突。
4. **公网 API 和内部 API 的访问边界明确。**
5. **API 客户端、外部连接及 MCP 的未决方案没有被伪装成已确定设计。**
6. 数据对象已经与现有数据字典和 ER 图核对。
7. 验收标准能够对应功能需求及安全约束。
8. 相关 API 契约、测试矩阵和实现任务能够在后续阶段建立映射。

---

## 16. 与既有技术文档的核对（2026-12-14 建档时）

### 16.1 ⚠️ 修正的源路径与接口路径

| 项 | 原稿 | 实际 | 处理 |
|---|---|---|---|
| API 契约目录 | `07-API接口设计/API契约.md` | **`07-接口与事件契约/API契约.md`** | ✅ 已按实际路径引用（V3.0 迁移所致） |
| 审批决策接口 | `/api/v1/approvals/{id}/decide` | **`/api/v1/approvals/{approvalId}/decision`** | ✅ 已修正并标注（契约第 65 行） |

### 16.2 ⚠️ 集成域零动作（AUTH-SPEC-001）

扫描结果：

| 关键词 | AUTH-SPEC-001 命中 |
|---|---|
| `api_client` | **0** |
| `integration` | **0** |
| `mcp` | **0** |
| `connection` | **0** |

**集成域在本篇之前完全没有动作定义**——这是继运营域之后的第二个完整空白域。

**建议补充**（登记 `DEP-PRD-074`）：

| Action Code | 说明 | 风险 |
|---|---|---|
| `api_client:view` | 查看 API 客户端 | LOW |
| `api_client:create` | 创建 API 客户端 | HIGH（等于发放平台访问权） |
| `api_client:manage_credential` | 管理客户端凭据与轮换 | **CRITICAL**（凭据泄露=平台暴露） |
| `api_client:disable` | 禁用客户端 | HIGH |
| `integration:view` | 查看外部连接 | LOW |
| `integration:manage` | 管理外部连接配置与版本 | HIGH（配置错误可致数据外流） |
| `integration:test` | 执行连接测试 | MEDIUM（**有外部副作用风险**） |
| `mcp:view` | 查看 MCP 服务登记 | LOW |
| `mcp:manage` | 管理 MCP Server 与工具审核 | **CRITICAL**（工具发现≠授权，审核是唯一闸门） |
| `mcp:execute` | 执行 MCP 工具 | 依工具风险（同 `tool:execute`） |

**两个必须高等级的**：

- **`api_client:manage_credential` = CRITICAL**：客户端凭据是平台对外开放的唯一门，泄露等于平台被接管。
- **`mcp:manage` = CRITICAL**：`INT-061` 明确「MCP 发现不自动授权」，**审核是唯一的授权闸门**；若审核权过低，等于放弃 MCP 全部安全控制。

### 16.3 ⚠️ 集成域零数据表

| PRD-14 逻辑对象 | 数据字典状态 |
|---|---|
| ToolDefinition / ToolVersion / ToolExecution | ✅ `ai_tool_config` / `ai_tool_version` / `tool_execution` |
| **ApiClient** | ❌ 无表 |
| **ApiClientCredential** | ❌ 无表（可复用 `ai_api_key` 模式，但语义不同） |
| **ApiPermissionScope** | ❌ 无表（可复用 `sys_resource_acl`? 待定） |
| **IntegrationConnection** | ❌ 无表 |
| **IntegrationConnectionVersion** | ❌ 无表 |
| **McpServerConnection** | ❌ 无表 |
| **McpDiscoveredTool** | ❌ 无表 |
| ExternalCallRecord | ❌ 无表（待决策归属） |
| IntegrationAuditRecord | ✅ 可复用 `ai_audit_log` |

**9 类无表，2 类可复用**。

**但有个重要正面信号**：`ai_tool_config` 的注释写「**HTTP/MCP连接与风险管理**」——**MCP 在建模阶段就被纳入 Tool 治理体系**，与 `INT-061`「MCP 工具必须纳入 Tool 治理」完全一致。

已登记 `DEP-PRD-075`。

### 16.4 与 API 契约的一致性（逐项核对）

| 契约内容 | PRD-14 对应 | 一致性 |
|---|---|---|
| 公网只到 Java `/api/v1/**`；Python `/internal/v1/**` | INT-001、INT-RULE-002 | ✅ **逐字对应** |
| 单资源 `{data,traceId}`；分页 `{items,total,page,size}` | INT-005 | ✅ |
| 错误 `{error:{code,message,details}}`，**不返回 SQL/Key/原始 Provider body** | INT-006、SEC-117 | ✅ |
| 401/403/**越权资源 404**/409/412/428/422/429/503/504 | INT-007 | ✅ **九种状态码完全一致** |
| `Idempotency-Key` 绑定 tenant/user/action/key+规范化 hash，**同键不同内容 409** | INT-031/032 | ✅ **逐字对应** |
| **GET 无副作用，不在 URL 放 Prompt/message/Key/token** | INT-029、INT-RULE-011 | ✅ |
| **浏览器 Bearer 只内存；CORS 精确白名单；敏感响应 `no-store`** | INT-010 | ✅ |
| `/api/v1/ai/runs` 202 + runId/taskId/eventsUrl | INT-025 | ✅ |
| SSE `Last-Event-ID`；**不创建/取消运行** | INT-027/028/029 | ✅ **逐字对应** |
| cancel/resume → 202；**UNKNOWN 必须先裁决** | INT-030 | ✅ |
| **`resource` 只允许白名单** prompts/agents/tools/workflows/models | INT-017 | ✅ |
| **debug 先保存草稿版本再创建授权 debug Run，不传执行 Key** | INT-082 | ✅ **逐字对应** |
| 事件 Envelope 字段 | INT-071 | ✅ |
| 至少一次投递 + 幂等 + 乱序处理 | INT-072~074 | ✅ |

> **核对结论**：PRD-14 与 API 契约在**公共规则、幂等语义、SSE 行为、错误码、白名单**上高度一致（约 13 项逐字或逐项对应），**仅一处路径偏差**（`/decide` → `/decision`）。

### 16.5 本文件未覆盖、属其他域的内容

| 内容 | 归属 |
|---|---|
| API 客户端具体认证协议 | `INT-DEC-001` |
| MCP 传输协议与能力范围 | `INT-DEC-005`/`006` |
| Webhook 是否建设 | `INT-DEC-004`（当前非 P0） |
| SDK 语言与范围 | `INT-DEC-002` |
| 连接记录留存期 | `INT-DEC-009` |
| Tool 执行细节 | PRD-07 |
| Task/Run 状态机 | PRD-10 + `SPEC-STATE-001` |
| 审计与监控 | PRD-12 |

---

## 17. 修订历史

| 版本 | 日期 | 修订内容 | 状态 |
|---|---|---|---|
| V1.0-DRAFT | 2026-12-14 | 初始版本；**83 条需求**（INT-001~083，P0 67 / P1 16）、15 条业务规则、33 条验收（4 组）、9 项待决策；**修正源路径**（`07-API接口设计` → `07-接口与事件契约`）与**审批接口路径**（`/decide` → `/decision`）；新增 §16 核对（**发现集成域零动作、9 类数据对象无表，但 MCP 已纳入 Tool 治理体系**） | DRAFT |

---

**当前状态：V1.0-DRAFT。**

本文是基于现有 V2.0-DUAL 文档整理的专题需求初稿，**不代表所有接口、数据库对象、MCP 能力或安全控制已经实现**，也**不代表所有待决策事项已经冻结**。

## 本篇三个核查重点（承接原稿）

1. **INT-011~INT-020**：外部 API 客户端管理是从「企业业务 API 集成」推导出的必要细化，需要核实现有用户、租户和授权模型能否承载，**不能直接据此创建新表**。
2. **INT-058~INT-068**：MCP Client / Server 是原总 PRD 已明确的 P1 方向，但**传输协议、连接认证和工具审核策略尚未冻结**。
3. **INT-076 及 `INT-DEC-004`**：内部 MQ 与外部 Webhook 是**两种不同能力**。**不能把内部事件 Topic 直接当作对外事件订阅接口。**