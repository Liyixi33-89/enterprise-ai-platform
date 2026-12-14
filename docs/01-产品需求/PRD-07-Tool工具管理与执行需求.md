# PRD-07：Tool 工具管理与执行需求

| 属性 | 内容 |
|---|---|
| 文档编号 | PRD-07 |
| 文档版本 | V1.0-DRAFT |
| 所属项目 | Enterprise AI Agent / RAG Platform |
| 技术架构 | React + Java Platform + Python AI Engine |
| 当前状态 | 需求初稿，待评审 |
| 建立日期 | 2026-12-14 |
| 依赖文档 | PRD-01、PRD-02、PRD-03、PRD-04、PRD-05、PRD-06、AUTH-SPEC-001、ADR-207 |

---

## 1. 产品目标

建设统一的企业级 Tool 管理与执行体系，使企业能够将内部 API、业务服务和受控外部能力封装为标准化工具，并提供工具注册、配置、版本管理、授权、审批、执行、监控和审计能力。

**Tool 是 Agent 和 Workflow 可以引用的独立能力资源，不属于某个 Agent 的私有配置。**

### 1.1 核心目标

1. 提供统一 Tool 注册和管理能力。
2. 支持多种工具类型和执行适配器。
3. 统一定义工具输入、输出 Schema。
4. 支持工具配置、版本和发布管理。
5. 支持工具权限、数据范围和网络范围控制。
6. 支持工具调用参数校验和执行结果校验。
7. 支持高风险工具调用审批。
8. 支持超时、重试、幂等和未知副作用处理。
9. 支持 Agent、Workflow 等执行主体调用工具。
10. 提供工具调用记录、监控、审计和异常定位能力。

### 1.2 非目标

以下能力由其他 PRD 负责：

| 能力 | 归属 |
|---|---|
| Provider、Model 管理 | PRD-02 |
| Prompt 管理 | PRD-03 |
| Knowledge Base 和 Document 管理 | PRD-04 |
| RAG 检索 | PRD-05 |
| Agent 管理与运行 | PRD-06 |
| Workflow 编排 | 后续 Workflow PRD（PRD-08） |
| 平台统一用户、租户和 RBAC | PRD-01 |
| 平台级 Usage Ledger | 计量相关 PRD |
| 平台统一审计基础设施 | 治理相关 PRD |

**本篇定义 Tool 如何被管理和执行，不重复定义上述系统的完整能力。**

---

## 2. Tool 核心概念

### 2.1 Tool

工具的逻辑资源，具有唯一标识、名称、类型、描述、所属租户或共享范围、维护人和生命周期状态。

### 2.2 Tool Version

工具的**不可变发布版本**，包含：

- 工具描述。
- Input Schema。
- Output Schema。
- 执行适配器类型。
- 执行配置引用。
- 权限要求。
- 网络访问策略。
- 超时与重试策略。
- 幂等策略。
- 风险等级。

### 2.3 Tool Call

一次具体的工具调用请求，关联调用主体、Agent Run 或 Workflow Execution、Tool Version、参数摘要及执行结果。

### 2.4 Tool Adapter

负责将统一 Tool Call 转换为具体执行动作的适配层。

### 2.5 Tool Credential

执行工具所需的认证凭证或密钥引用。

**凭证由平台安全管理机制保护，不能以明文形式返回前端或交给模型。**

---

## 3. Tool 类型与首版范围

| 类型 | 说明 | 优先级 |
|---|---|---|
| HTTP API Tool | 调用受控 HTTP API | **P0** |
| Internal Service Tool | 调用平台内部业务服务 | **P0** |
| **MCP Tool** | **调用 MCP Server 暴露的工具**（见 §3.1） | **P0**（⚠️ 待确认，见 `DEC-TOOL-013`） |
| Database Read Tool | 受控只读查询 | P1 |
| Database Write Tool | 受控数据修改 | P1 |
| Built-in Tool | 平台内置能力 | P1 |
| External Connector Tool | 第三方系统连接器 | P1 |
| Code Execution Tool | 执行代码或脚本 | P2，**需专项安全评审** |

首版以 HTTP API Tool、Internal Service Tool 为主要交付范围。

### 3.1 MCP Tool 的必要性（2026-12-14 建档时补充）

> ⚠️ **这是与既有数据字典的差异发现**：`ai_tool_config.type` 注释明确写「HTTP/MCP连接与风险管理」，说明架构上**已预留 MCP 类型**，但原 PRD-07 的类型表遗漏。

MCP（Model Context Protocol）Tool 的特征：

| 维度 | HTTP API Tool | MCP Tool |
|---|---|---|
| 工具发现 | 手工配置 Endpoint | **由 MCP Server 动态声明** |
| Schema 来源 | 平台内配置 | **Server 提供，需导入后固化到 Tool Version** |
| 调用方式 | HTTP 请求 | MCP 协议（stdio / SSE / HTTP） |
| 认证 | API Key / Bearer | 依 MCP Server 实现 |
| 安全边界 | Endpoint 白名单 | **MCP Server 白名单 + 其暴露工具白名单** |

**关键约束**：MCP Server 动态声明的工具 **不能直接透传给模型**，必须先导入为平台内 Tool Version 并完成审核，否则等于放弃了 SSRF/权限/审计的所有控制点。

---

## 4. 功能需求

### 4.1 Tool 基础管理

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| TOOL-REQ-001 | P0 | 创建 Tool | 授权用户可以创建工具资源 |
| TOOL-REQ-002 | P0 | Tool 基础信息 | 支持名称、描述、类型、标签和维护人 |
| TOOL-REQ-003 | P0 | Tool 唯一标识 | 创建后生成稳定唯一标识 |
| TOOL-REQ-004 | P0 | Tool 列表 | 支持按名称、类型、状态和维护人查询 |
| TOOL-REQ-005 | P0 | Tool 详情 | 展示工具基础信息、版本、权限和使用引用 |
| TOOL-REQ-006 | P0 | Tool 编辑 | 允许授权用户修改草稿配置 |
| TOOL-REQ-007 | P0 | Tool 复制 | 支持复制工具配置形成新草稿，**不复制凭证明文** |
| TOOL-REQ-008 | P0 | Tool 停用 | 停用后禁止新的普通调用 |
| TOOL-REQ-009 | P0 | Tool 删除 | 删除前检查发布版本和 Agent、Workflow 等引用 |
| TOOL-REQ-010 | P0 | 租户隔离 | 私有 Tool 仅在所属租户授权范围内访问 |
| TOOL-REQ-011 | P1 | 平台共享 Tool | 支持平台发布可被多个租户授权使用的共享工具 |

### 4.2 Tool 定义与 Schema

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| TOOL-REQ-012 | P0 | Tool 描述 | 支持面向模型的功能描述和使用说明 |
| TOOL-REQ-013 | P0 | Input Schema | 支持使用 **JSON Schema** 定义输入参数 |
| TOOL-REQ-014 | P0 | Output Schema | 支持定义工具返回结果结构 |
| TOOL-REQ-015 | P0 | 参数类型 | 支持字符串、数字、布尔值、对象、数组等类型 |
| TOOL-REQ-016 | P0 | 必填约束 | 支持 `required` 字段 |
| TOOL-REQ-017 | P0 | 枚举约束 | 支持 `enum` 等参数约束 |
| TOOL-REQ-018 | P0 | 长度和数值约束 | 支持最大长度、最小长度、数值范围等约束 |
| TOOL-REQ-019 | P0 | Schema 校验 | 保存和发布前执行 Schema 校验 |
| TOOL-REQ-020 | P0 | Schema 版本 | **已发布版本的 Schema 不允许原地修改** |
| TOOL-REQ-021 | P0 | 敏感参数标记 | 支持标记敏感参数，限制日志和界面展示 |
| TOOL-REQ-022 | P1 | 参数示例 | 支持维护输入和输出示例 |
| TOOL-REQ-023 | P1 | Schema 兼容性检查 | 新版本发布时检查输入输出结构变化 |

### 4.3 执行适配器配置

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| TOOL-REQ-024 | P0 | HTTP Adapter | 支持受控 HTTP API 调用 |
| TOOL-REQ-025 | P0 | HTTP Method | 支持受允许的方法配置 |
| TOOL-REQ-026 | P0 | Endpoint 配置 | 支持配置目标服务地址或**受控地址引用** |
| TOOL-REQ-027 | P0 | Header 配置 | 支持配置允许的请求 Header，**不允许模型任意注入认证 Header** |
| TOOL-REQ-028 | P0 | Query 参数映射 | 支持将经过 Schema 校验的输入映射到 Query 参数 |
| TOOL-REQ-029 | P0 | Body 参数映射 | 支持将经过 Schema 校验的输入映射到请求 Body |
| TOOL-REQ-030 | P0 | Internal Service Adapter | 支持调用已注册的内部服务能力 |
| TOOL-REQ-031 | P0 | 适配器白名单 | **只能使用平台允许的适配器类型** |
| TOOL-REQ-032 | P0 | 目标地址限制 | 对目标域名、IP、端口和协议执行安全校验 |
| TOOL-REQ-033 | P0 | **SSRF 防护** | 阻止访问未经允许的内网地址、云元数据地址及危险重定向目标 |
| TOOL-REQ-034 | P0 | 重定向控制 | **重定向必须重新执行目标地址安全检查** |
| TOOL-REQ-035 | P1 | Database Read Adapter | 支持受控只读数据查询 |
| TOOL-REQ-036 | P2 | Code Execution Adapter | 仅在独立安全评审通过后开放 |

### 4.4 凭证与认证管理

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| TOOL-REQ-037 | P0 | 凭证引用 | Tool 配置**只保存凭证安全引用，不保存明文密钥** |
| TOOL-REQ-038 | P0 | 凭证加密 | 凭证由安全密钥管理机制保护 |
| TOOL-REQ-039 | P0 | 凭证访问控制 | 只有获授权的执行身份能够获取必要凭证 |
| TOOL-REQ-040 | P0 | 凭证脱敏 | 凭证**不得出现在 API 响应、普通日志和 Trace 中** |
| TOOL-REQ-041 | P0 | 认证方式 | 首版支持经过安全评审的 API Key、Bearer Token 等方式 |
| TOOL-REQ-042 | P0 | 凭证轮换 | 凭证更新**不应要求模型或 Agent 获得凭证明文** |
| TOOL-REQ-043 | P0 | 凭证失效处理 | 凭证失效时返回明确认证错误并阻止后续调用 |
| TOOL-REQ-044 | P1 | OAuth 凭证 | 支持经过独立设计的 OAuth 授权和 Token 更新流程 |

### 4.5 权限与风险管理

> ⚠️ **动作命名以 `AUTH-SPEC-001` §14/§15.2 为准**：`tool:view` / `tool:create` / `tool:update` / `tool:publish` / `tool:disable` / `tool:execute` / `tool:approve` / `tool:view_trace`。**本 PRD 不新增 `TOOL_*` 权限体系。**

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| TOOL-REQ-045 | P0 | Tool 管理权限 | 区分创建、编辑、发布、停用和删除权限（对应 `tool:create` / `tool:update` / `tool:publish` / `tool:disable`） |
| TOOL-REQ-046 | P0 | Tool 使用权限 | **区分工具管理权限与工具执行权限**（`tool:execute` 独立于 `tool:*` 管理动作） |
| TOOL-REQ-047 | P0 | 调用主体校验 | 每次调用校验用户、租户和执行主体授权 |
| TOOL-REQ-048 | P0 | Agent 绑定限制 | Agent 只能绑定当前主体有权使用的**已发布**工具版本 |
| TOOL-REQ-049 | P0 | Workflow 绑定限制 | Workflow 只能引用已授权的工具版本 |
| TOOL-REQ-050 | P0 | 权限动态复核 | 敏感调用前重新检查当前授权，**不只依赖创建 Run 时的结果** |
| TOOL-REQ-051 | P0 | 权限范围限制 | 支持限定工具可访问的资源、数据和操作范围 |
| TOOL-REQ-052 | P0 | 风险等级 | 支持低、中、高等风险分类 |
| TOOL-REQ-053 | P0 | 审批策略绑定 | 支持为指定工具或操作绑定审批策略 |
| TOOL-REQ-054 | P0 | 最小权限 | 工具执行权限**不得超出**调用主体、Agent 绑定和工具策略的**交集** |
| TOOL-REQ-055 | P1 | 数据范围模板 | 支持可复用的数据访问范围策略 |

**关键边界（承接 AUTH-SPEC-001 §15.2）**：

> **READ / WRITE / APPROVAL_REQUIRED 是 Tool 的风险或副作用标签，不是 Action。**
> **不能因为用户拥有 `agent:execute` 就自动拥有 Agent 绑定的所有工具权限。**

### 4.6 Tool 版本与发布

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| TOOL-REQ-056 | P0 | 草稿配置 | 支持独立维护工具草稿 |
| TOOL-REQ-057 | P0 | 版本创建 | 发布时生成**不可变** Tool Version |
| TOOL-REQ-058 | P0 | 版本快照 | 快照包含 Schema、适配器、策略和配置引用 |
| TOOL-REQ-059 | P0 | 配置 Hash | 对规范化工具配置计算 Hash |
| TOOL-REQ-060 | P0 | 发布前校验 | 检查 Schema、适配器、凭证引用和安全策略 |
| TOOL-REQ-061 | P0 | 发布权限 | 只有具有发布权限（`tool:publish`）的用户可以发布 |
| TOOL-REQ-062 | P0 | 版本不可变 | **已发布版本不允许原地修改** |
| TOOL-REQ-063 | P0 | 版本绑定 | **Agent 和 Workflow 的运行必须固定 Tool Version** |
| TOOL-REQ-064 | P0 | 版本回滚 | 可恢复历史版本，但**必须重新检查当前授权和资源有效性** |
| TOOL-REQ-065 | P1 | 版本差异 | 支持比较不同版本的 Schema、适配器和策略变化 |

### 4.7 工具调用执行

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| TOOL-REQ-066 | P0 | 统一调用入口 | Python Runtime 通过统一 **Tool Executor** 执行工具 |
| TOOL-REQ-067 | P0 | 调用标识 | 每次调用具有唯一 **Tool Call ID** |
| TOOL-REQ-068 | P0 | 版本校验 | 执行前确认请求引用的 Tool Version 有效 |
| TOOL-REQ-069 | P0 | 参数校验 | 执行前使用对应版本的 **Input Schema** 校验参数 |
| TOOL-REQ-070 | P0 | 参数映射 | 根据**固定版本**配置将参数映射到适配器请求 |
| TOOL-REQ-071 | P0 | 执行超时 | 支持工具级和调用级超时约束 |
| TOOL-REQ-072 | P0 | 结果校验 | 执行后使用 **Output Schema** 校验结果 |
| TOOL-REQ-073 | P0 | 结果脱敏 | 对敏感字段执行脱敏后再进入普通日志或 Trace |
| TOOL-REQ-074 | P0 | 错误分类 | 区分认证失败、权限失败、参数错误、网络错误、超时和远端业务错误 |
| TOOL-REQ-075 | P0 | 调用状态 | 支持 `PENDING`/`RUNNING`/`SUCCESS`/`FAILED`/`UNKNOWN` 等状态语义 |
| TOOL-REQ-076 | P0 | 幂等支持 | 对声明支持幂等的工具传递**稳定幂等键** |
| TOOL-REQ-077 | P0 | **未知结果处理** | 外部副作用结果未知时进入 `UNKNOWN`，**不允许自动盲目重试** |
| TOOL-REQ-078 | P0 | 重试策略 | 仅对**明确可安全重试**的失败执行受控重试 |
| TOOL-REQ-079 | P0 | 并发控制 | 支持工具级并发限制 |
| TOOL-REQ-080 | P0 | 调用隔离 | 不同租户的调用上下文、凭证和结果相互隔离 |
| TOOL-REQ-081 | P1 | 熔断机制 | 支持连续失败后的受控熔断 |
| TOOL-REQ-082 | P1 | 限流策略 | 支持工具级、租户级和调用主体级限流 |

### 4.8 审批与恢复

> ⚠️ **审批字段以 `ADR-207` §6.2 为准**。本节原用 `argsHash`，**ADR-207 正式字段为 `payload_hash`**（见 §9.2 差异说明）。

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| TOOL-REQ-083 | P0 | 审批触发 | 高风险工具调用可以进入审批流程 |
| TOOL-REQ-084 | P0 | 审批请求 | 审批请求绑定具体调用主体和 Tool Version |
| TOOL-REQ-085 | P0 | **参数 Hash** | 审批请求绑定 **`payload_hash`**（规范化操作参数摘要），**审批后不得任意改变参数** |
| TOOL-REQ-086 | P0 | 审批权威 | **Java Platform 是审批结果和授权票据的权威** |
| TOOL-REQ-087 | P0 | 一次性票据 | 审批票据**只能被原子消费一次**（CAS） |
| TOOL-REQ-088 | P0 | 票据有效期 | 票据具有明确有效期和受众范围 |
| TOOL-REQ-089 | P0 | 恢复校验 | Python 恢复执行前**验证 Java 消费回执** |
| TOOL-REQ-090 | P0 | 防重复执行 | **已确认成功的副作用不能因 Resume 被重复执行** |
| TOOL-REQ-091 | P0 | UNKNOWN 人工核验 | 未知副作用结果应支持查询、人工核验和明确处置 |
| TOOL-REQ-092 | P1 | 审批策略模板 | 支持按工具类别复用审批规则 |

### 4.9 工具测试与调试

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| TOOL-REQ-093 | P0 | 工具连接测试 | 支持对工具配置执行受控连通性测试 |
| TOOL-REQ-094 | P0 | 参数测试 | 支持使用符合 Schema 的测试参数 |
| TOOL-REQ-095 | P0 | 测试权限 | **测试调用仍执行真实权限校验** |
| TOOL-REQ-096 | P0 | 测试隔离 | 测试环境与生产调用标识明确区分 |
| TOOL-REQ-097 | P0 | 测试结果 | 展示状态、耗时、错误类别和脱敏结果 |
| TOOL-REQ-098 | P0 | 风险提示 | **执行可能产生外部副作用的测试前明确提示风险** |
| TOOL-REQ-099 | P1 | Mock 模式 | 支持不产生真实外部副作用的模拟测试 |
| TOOL-REQ-100 | P1 | 测试用例管理 | 支持保存和复用经过授权的测试用例 |

### 4.10 监控、记录与审计

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| TOOL-REQ-101 | P0 | 调用记录 | 记录 Tool Call ID、Tool Version 和调用来源 |
| TOOL-REQ-102 | P0 | 调用耗时 | 记录调用开始、结束和总耗时 |
| TOOL-REQ-103 | P0 | 执行结果记录 | 记录成功、失败和 `UNKNOWN` 等结果状态 |
| TOOL-REQ-104 | P0 | 调用链关联 | 支持关联 Agent Run、Execution 和 Workflow Execution |
| TOOL-REQ-105 | P0 | 敏感数据保护 | **不记录凭证明文和未经脱敏的敏感参数** |
| TOOL-REQ-106 | P0 | 权限审计 | 记录工具授权检查和审批结果的关联信息 |
| TOOL-REQ-107 | P0 | 异常监控 | 支持按工具、租户和错误类别查看异常 |
| TOOL-REQ-108 | P1 | 成功率统计 | 展示工具调用成功率和失败率 |
| TOOL-REQ-109 | P1 | 延迟统计 | 支持统计 P50、P95、P99 调用耗时 |
| TOOL-REQ-110 | P1 | 保留策略 | 支持按平台数据保留策略管理工具调用记录 |

**合计：110 条需求（P0 94 / P1 15 / P2 1）**---

## 5. 核心业务流程

### 5.1 Tool 创建和发布

```text
1.  用户进入 Tool 管理页面
2.  Java 校验 tool:create
3.  用户选择适配器类型
4.  填写工具名称、描述和 Schema
5.  配置 Endpoint、参数映射及凭证引用
6.  配置风险等级、权限范围和执行限制
7.  保存草稿
8.  发起发布
9.  Java 校验 tool:publish 和资源引用
10. Python 对执行配置和适配器执行**无副作用校验**
11. Java 生成不可变 Tool Version
12. 后续 Agent 和 Workflow 可以绑定已发布版本
```

### 5.2 Tool 调用

```text
1.  Agent 或 Workflow 发起工具调用
2.  Python 校验运行 Manifest
3.  Python 校验 Delegation（含 auth_epoch / permission_epoch）
4.  Python 检查调用主体对 Tool Version 的有效授权
5.  检查输入参数 Schema
6.  检查风险等级和审批要求
7.  如需审批，进入 WAITING
8.  审批完成并获得**有效消费回执**后继续
9.  Tool Executor 选择适配器
10. 获取必要凭证并执行
11. 校验返回结果
12. 记录 Tool Call 状态及执行事实
13. 将经过校验和脱敏的结果返回 Runtime
```

### 5.3 未知副作用处理

```text
1. 工具调用请求已发送
2. 远端超时或连接中断
3. 无法确认远端是否完成操作
4. 将 Tool Call 标记为 UNKNOWN
5. 不自动重放
6. 根据工具能力查询远端状态或进入人工核验
7. 明确结果后再决定后续动作
```

---

## 6. 关键业务规则

### 6.1 工具权限

工具实际执行权限必须取以下授权范围的**交集**：

1. 当前用户的有效授权。
2. Agent 或 Workflow 的资源绑定范围。
3. Tool Version 声明的权限要求。
4. 当前 Delegation 的动作和资源范围。
5. 数据、网络及其他安全策略。

**任何一项不满足，均不得执行。**

### 6.2 模型与工具边界

- 模型**只负责提出 Tool Call 请求**。
- 模型**不能决定自己拥有何种工具权限**。
- 模型**不能直接访问工具凭证**。
- 模型输出必须经过 Tool Call 协议解析。
- 所有参数必须经过 Input Schema 校验。
- Tool 执行结果必须经过输出校验和安全处理。
- **工具执行权属于受控 Runtime，而不是模型。**

### 6.3 重试与幂等

- GET 等只读操作也**必须结合具体服务语义**判断是否安全重试。
- 写操作必须明确幂等能力和幂等键策略。
- **网络超时不等于远端执行失败。**
- **UNKNOWN 不等于 FAILED。**
- **不允许将 UNKNOWN 自动转换为可重试失败。**
- 无法确认副作用结果时，**必须先核验**。

### 6.4 SSRF 与网络安全

- **禁止模型任意指定 URL。**
- Endpoint 必须来自**已发布的工具配置**。
- 禁止访问未授权内网地址。
- 禁止访问云元数据服务地址。
- DNS 解析和重定向必须进行安全检查。
- 防止 **DNS Rebinding**。
- 执行环境必须限制不必要的网络出口。
- 禁止通过 Header、代理或重定向绕过目标地址限制。

---

## 7. 系统职责边界

| 能力 | Java Platform | Python AI Engine | React |
|---|---|---|---|
| Tool CRUD | **权威管理** | 不负责 | 管理页面 |
| Tool Version | **创建和发布** | 校验和执行固定版本 | 版本展示 |
| Schema 管理 | **权威配置** | 执行前后校验 | Schema 编辑 |
| 凭证管理 | **安全管理和授权** | 按需获取 | **只展示脱敏信息** |
| 权限管理 | **授权权威** | 校验 Delegation | 权限配置界面 |
| 审批 | **审批权威、票据消费** | 暂停和恢复 | 审批交互 |
| Tool Adapter | 注册和策略配置 | **实际执行** | 不直接执行 |
| Tool Call | 平台侧关联和查询 | **执行事实记录** | 记录展示 |
| 监控 | 平台治理 | 执行指标和事件 | 指标页面 |
| 审计 | **平台审计权威** | 提交执行事实 | 审计展示 |

---

## 8. 数据边界

### 8.1 Java Platform 数据归属

Tool / Tool Draft / Tool Version / Tool Schema / Tool Adapter Configuration / Tool Credential Reference / Tool Permission / Tool Risk Policy / Tool Publish Record / Tool Approval Policy

### 8.2 Python AI Engine 数据归属

Tool Call / Tool Execution Attempt / Tool Execution Result / Tool Execution Event / Tool Execution Timing / Tool Execution Error / 与 Execution·Step 的关联记录

### 8.3 数据隔离

- `platform_db` 与 `ai_engine_db` **独立**。
- 使用**独立数据库账号**。
- **禁止跨库 JOIN、外键和共享表。**
- Python 不直接读取 Java 平台业务表。
- Java 不直接读取 Python 执行数据库。
- 通过 API、Command/Event 和幂等协议同步必要信息。

> **本节只定义逻辑数据归属，不代表表名、DDL 和字段已经冻结。**

---

## 9. 首版验收标准

### 9.1 功能验收

- 可以创建、编辑和发布 HTTP API Tool。
- 可以创建和发布 Internal Service Tool。
- 可以定义和校验 Input / Output Schema。
- 可以安全引用凭证。
- Agent 可以绑定指定 Tool Version。
- Python Runtime 可以执行实际工具调用。
- 参数校验失败时**不执行外部请求**。
- 未授权调用被拒绝。
- 高风险调用进入 Java 审批流程。
- 审批票据**不能重复消费**。
- 调用超时未知时进入 `UNKNOWN`。
- **不会因 `UNKNOWN` 自动重复执行副作用。**
- 可以查看工具调用记录和错误信息。

### 9.2 安全验收

- 凭证明文**不会返回浏览器**。
- 凭证明文**不会进入普通日志**。
- 未授权 Endpoint 无法调用。
- SSRF 测试目标被阻止。
- 未授权工具**无法进入有效调用候选集**。
- 输入 Schema 不合法时调用被拒绝。
- 未通过审批的高风险操作不能执行。
- 不同租户的工具、凭证和调用结果相互隔离。

### 9.3 验收补充（2026-12-14 建档时补充）

| 补充项 | 要求 |
|---|---|
| **MCP Tool 导入** | MCP Server 声明的工具**必须先导入为 Tool Version 并审核**，不得动态透传给模型 |
| **审批参数绑定** | 审批时看到的参数与执行时参数 `payload_hash` 一致，不一致拒绝执行 |
| **epoch 失效** | Delegation 的 `auth_epoch`/`permission_epoch` 失效后，未开始的调用必须拒绝 |
| **SSRF 绕过测试** | 覆盖 DNS Rebinding、重定向跳转、Header 注入、代理绕过四类 |

---

## 10. 待决策事项

| 决策编号 | 决策主题 | 状态 |
|---|---|---|
| `DEC-TOOL-001` | Tool 是否支持平台共享与租户私有两种资源范围 | `OPEN` |
| `DEC-TOOL-002` | 首版 HTTP Adapter 支持的认证方式 | `OPEN` |
| `DEC-TOOL-003` | Tool Credential 的统一密钥管理方案 | `OPEN` |
| `DEC-TOOL-004` | Tool Adapter 插件化和注册机制 | `OPEN` |
| `DEC-TOOL-005` | SSRF 防护和网络出口控制实现方式 | `OPEN` |
| `DEC-TOOL-006` | Tool Version 与 Agent Manifest 的绑定协议 | `OPEN` |
| `DEC-TOOL-007` | Tool Call 与 Execution Step 的标识和关联协议 | `OPEN` |
| `DEC-TOOL-008` | Tool 重试与幂等能力声明规范 | `OPEN` |
| `DEC-TOOL-009` | UNKNOWN 结果查询和人工核验协议 | `OPEN` |
| `DEC-TOOL-010` | 工具风险等级和审批策略标准 | `OPEN` |
| `DEC-TOOL-011` | 数据库工具首版是否纳入 P0 | `OPEN` |
| `DEC-TOOL-012` | Tool Call 参数、结果和轨迹保留期限 | `OPEN` |
| **`DEC-TOOL-013`** | **MCP Tool 是否纳入 P0**（数据字典已预留类型，本 PRD 原表遗漏） | **`OPEN`（新增）** |

---

## 11. 文档依赖

| 依赖 | 提供能力 | 建档状态 |
|---|---|---|
| PRD-01 | 平台基础与租户管理 | ✅ V1.2 |
| PRD-02 | 模型与 Provider 管理 | ✅ V1.0 |
| PRD-03 | Prompt 管理 | ✅ V1.1 |
| PRD-04 | 知识库与文档管理 | ✅ V1.1 |
| PRD-05 | RAG 检索与问答 | ✅ V1.2 |
| PRD-06 | Agent 管理与运行 | ⚠️ **未建档** |
| PRD-08 | Workflow 编排和工具集成 | ⚠️ **未建档** |
| AUTH-SPEC-001 | 统一权限动作 | ✅ V1.0 |
| ADR-207 | 审批状态机与一次性消费 | ✅ 已建档 |
| ADR-206 | Delegation 授权上下文 | ✅ 已建档 |
| **ADR-203** | **双库隔离（TR-018）**：Tool 注册/Schema/风险/连接策略在 `platform_db`，Tool 执行事实在 `ai_engine_db` | ✅ `CONFIRMED` |

**后续数据库、API、架构和测试设计必须以评审后的需求为依据。**

---

## 12. 与既有技术文档的核对（2026-12-14 建档时）

### 12.1 与数据字典的一致性

| PRD-07 概念 | 数据字典既有表 | 一致性 |
|---|---|---|
| Tool | `ai_tool_config`（`code/type/risk/status/published_version_id`，UK `tenant,code`） | ✅ 对应；**`type` 注释含 MCP，但 PRD 原表遗漏** |
| Tool Version | `ai_tool_version`（`tool_id/version/input_schema/output_schema/config_json/hash`） | ✅ 对应；**`hash` 即工具配置 Hash（TOOL-REQ-059）**；注释「秘密仅 ref，非 Key 本体」印证 TOOL-REQ-037 |
| Tool Call | `tool_execution`（`execution_id/tool_version_id/logical_call_id/business_key/args_hash/status/result_ref/external_request_id`） | ✅ 对应且**字段比 PRD 更细**：`logical_call_id` 支撑防重复、`external_request_id` 支撑 UNKNOWN 核验 |
| Agent 绑定 | `ai_agent_tool`（`agent_version_id/tool_version_id/policy_json`，UK `tenant,agentversion,toolversion`） | ✅ 对应 TOOL-REQ-048 |
| 执行链 | `agent_execution_step`（`tool_execution_id`，外部 call ID 可空） | ✅ 对应 TOOL-REQ-104 |

**关键发现**：`tool_execution` 的 `logical_call_id` 与 `business_key` 是 PRD 未显式提及的字段，但它们正是 **TOOL-REQ-090「已确认成功的副作用不能因 Resume 被重复执行」** 的实现基础。

### 12.2 与 ADR-207 的一致性

| 维度 | ADR-207 | PRD-07 | 一致性 |
|---|---|---|---|
| 审批状态 | 7 态（`PENDING/APPROVED/REJECTED/EXPIRED/REVOKED/CONSUMED/CANCELED`） | 未列状态机（引用 ADR） | ✅ 一致，PRD 不重复定义 |
| 参数绑定 | **`payload_hash`** | 原写 `argsHash` | ⚠️ **命名不一致，已在 TOOL-REQ-085 统一为 `payload_hash`** |
| 一次性消费 | CAS 原子消费 | TOOL-REQ-087 | ✅ 一致 |
| 审批权威 | Java | TOOL-REQ-086 | ✅ 一致 |
| 恢复校验 | 需消费回执 | TOOL-REQ-089 | ✅ 一致 |

### 12.3 与 API 契约的一致性

| 契约内容 | PRD-07 对应 | 一致性 |
|---|---|---|
| `/api/v1/tools` 管理主对象 | §4.1 | ✅ |
| `/api/v1/approvals/{id}/decision` | TOOL-REQ-083~088 | ✅ |
| `/internal/v1/approvals/{id}/consume`（`argsHash`+nonce，CAS） | TOOL-REQ-087 | ⚠️ 契约用 `argsHash`，ADR-207 用 `payload_hash` —— **同上问题，属契约与 ADR 之间的既有不一致** |
| `/internal/v1/tools/{toolVersionId}/business-call` | TOOL-REQ-030 | ✅ |
| `TOOL_RESULT_UNKNOWN` → **202 非错误终态** | TOOL-REQ-077 | ✅ **契约明确「不得据此自动重发写操作」，与 PRD 一致** |
| `TOOL_SCHEMA_INVALID` → 422 | TOOL-REQ-069/072 | ✅ |
| resource 白名单 `prompts/agents/tools/workflows/models` | — | ✅ 印证 §4.5 资源范围 |

### 12.4 与 AUTH-SPEC-001 的一致性

| 项 | AUTH-SPEC-001 | PRD-07 | 一致性 |
|---|---|---|---|
| Tool 动作 | `tool:view`/`create`/`update`/`publish`/`disable`/`execute`/`approve`/`view_trace` | 全文引用，未新增 `TOOL_*` | ✅ |
| 动作与 API 分离 | §4.4 | §6.2 | ✅ |
| 副作用标签非 Action | §15.2 | §4.5 明确 | ✅ |
| `agent:execute` 不含 `tool:execute` | §15.1 | §4.5 明确 | ✅ |
| 审批票据 | §10.3 | TOOL-REQ-083~090 | ✅ |
| Delegation epoch | §12.2 / ADR-206 | §5.2 步骤 3 | ✅ |

### 12.5 三处需要处理的一致性问题

| # | 问题 | 处置 |
|---|---|---|
| 1 | **`argsHash` vs `payload_hash`** | ADR-207 用 `payload_hash`，API 契约用 `argsHash`。PRD-07 已统一为 `payload_hash`。**API 契约需同步**（登记 `DEP-PRD-034`） |
| 2 | **MCP Tool 类型缺失** | 数据字典 `ai_tool_config.type` 已含 MCP，PRD-07 原表遗漏。已补入 §3.1 并登记 `DEC-TOOL-013` |
| 3 | **`tool_execution.logical_call_id` 未在 PRD 体现** | 这是防重复执行的关键字段，PRD 只写「幂等键」。建议在 TOOL-REQ-076/090 补引该字段名 |

### 12.6 本文件未覆盖、属其他域的内容

| 内容 | 归属 |
|---|---|
| Agent 如何绑定和使用 Tool | PRD-06（未建档） |
| Workflow 中的 Tool 节点 | PRD-08（未建档） |
| 密钥管理系统选型（Vault/KMS） | 部署架构 / 安全设计 |
| MCP Server 治理（谁可以注册 Server） | 待专项设计 |
| 工具调用计费 | 计量 PRD（未建档） |

---

## 13. 修订历史

| 版本 | 日期 | 修改说明 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-14 | 建立；**110 条需求**（P0 94 / P1 15 / P2 1）、10 个分类、13 项待决策；新增 §3.1 MCP Tool 类型（数据字典已预留但原表遗漏）、§9.3 验收补充、§12 与既有文档核对（5 项对应、3 项待处理） | `DRAFT` |

**当前状态：PRD-07 V1.0-DRAFT，尚未冻结。**