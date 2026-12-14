# ARCH-008：Agent、Tool 与 Workflow 安全执行架构设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-008** |
| 文档版本 | **V2.1-DRAFT** |
| 所属阶段 | **第二阶段：系统架构设计** |
| 架构基线 | V2.0-DUAL |
| 文档状态 | 待架构评审 |
| 上游文档 | ARCH-001、ARCH-002、ARCH-003、ARCH-005、ARCH-006、ARCH-007 |
| **真源依赖** | **`AUTH-SPEC-001`（风险等级/动作）、`DEC-TECH-001`（Workflow 11 型节点）、`PRD-07`（Tool 需求）、`PRD-08`（Workflow 需求）、`PRD-06`（Agent 需求）、`SPEC-STATE-001`（18 个状态机）、`ADR-207`（审批）、`ADR-210`（RAG ACL）、`ADR-211`（Workflow 引擎）、`Agent工具与记忆设计`（Agent/Tool 状态）** |
| 关联需求 | PRD-01～PRD-12、PRD-13、PRD-14、PRD-15、PRD-17 |
| 建立日期 | 2026-12-14 |

> ### ⚠️ 文档编号再次顺延（必读）
>
> `总体架构` §14 原规划 **ARCH-008 = 文件与对象存储架构**。本轮用户要求 **ARCH-008 = Agent、Tool 与 Workflow 安全执行**。
>
> 这是**连续第二轮**编号偏离（上轮 ARCH-007 亦偏离）。为避免后续反复，**本轮一次性重排 008 之后的全部编号**：
>
> | 编号 | 本轮起生效 | 原规划 |
> |---|---|---|
> | **ARCH-007** | **数据安全与多租户隔离** | 配置版本与运行 Manifest |
> | **ARCH-008** | **Agent/Tool/Workflow 安全执行** | 文件与对象存储 |
> | **ARCH-009** | 文件与对象存储 | 可观测性与故障恢复 |
> | **ARCH-010** | 可观测性与故障恢复 | 部署拓扑与容量 |
> | **ARCH-011** | **配置版本与运行 Manifest** | —（上轮已顺延至此，**不再变动**） |
> | **ARCH-012** | 部署拓扑与容量 | —（新增顺延位） |
>
> **Manifest 保持 ARCH-011 不变**，避免二次churn。已登记 `DEP-ARCH-026`，`总体架构` §14 表已同步。

> ### 本文定位
>
> **本文不是 Tool / Workflow 的第二次定义。**
>
> | 已有真源 | 覆盖内容 |
> |---|---|
> | **`AUTH-SPEC-001`** | 风险等级（`LOW`/`MEDIUM`/`HIGH`/`CRITICAL`）、动作命名、审批票据 |
> | **`DEC-TECH-001` §3.6** | **Workflow 11 型节点裁定** |
> | **`PRD-06`/`PRD-07`/`PRD-08`** | Agent / Tool / Workflow 功能需求 |
> | **`SPEC-STATE-001`** | **18 个状态机总表** |
> | **`ADR-207`** | 审批 7 态与一次性消费 |
> | **`ADR-211`** | Workflow 引擎 |
> | **`Agent工具与记忆设计`** | Agent Run 7 态 / Agent Tool 6 态 |
>
> **本文职责**：把分散在 10 份文档中的执行安全约束串成**可执行链路**，并补足执行维度的空缺（Tool Dispatcher 流水线、不可信输入边界、沙箱维度矩阵、SSRF 检查点）。
>
> **凡与真源冲突，以真源为准。**

> ### V2.1 修正了 5 处真源冲突
>
> 用户稿在**Tool 风险分级**、**Workflow 节点类型**、**Workflow Node 状态集**、**Tool Call 状态集**、**审批绑定字段**五处与既有真源不一致。详见 §25。

---

# 1. 文档目标

## 1.1 建设目标

建立企业级 Agent、Tool、Workflow 的统一安全执行架构，解决 AI 自主执行、工具调用、流程编排和外部系统交互中的安全问题。

**核心矛盾**：

> **如何让 AI Agent 具备自主决策能力，同时确保它不能突破用户授权、工具权限、租户隔离和执行安全边界。**

需解决 14 个问题：

1. 明确 Agent、Tool、Workflow 的职责边界。
2. 建立统一执行生命周期。
3. 规范 Agent 动态决策和工具调用。
4. 建立 Tool 注册、绑定、授权和执行机制。
5. 建立 Workflow 确定性执行机制。
6. 规范 MCP Server 与外部工具接入。
7. 建立工具执行隔离与沙箱机制。
8. **防止 Prompt Injection 和工具权限越权。**
9. **防止 SSRF、任意网络访问和命令执行风险。**
10. 建立高风险操作审批机制。
11. 建立外部副作用的幂等、重试和 UNKNOWN 处理机制。
12. 规范长时间任务、Checkpoint 和执行恢复。
13. 建立 Agent 与 Workflow 的资源限制和运行治理。
14. 统一执行事件、审计和安全测试要求。

## 1.2 核心原则（10 条，编号化）

| 编号 | 原则 | 说明 |
|---|---|---|
| `EXEC-P-001` | **最小权限** | Agent 只能调用明确授权的 Tool |
| `EXEC-P-002` | **默认拒绝** | 未注册、未绑定或未授权的 Tool 不允许执行 |
| `EXEC-P-003` | **动态授权** | 执行期间持续检查用户与资源权限 |
| `EXEC-P-004` | **配置不可变** | 已发布的 AgentVersion、WorkflowVersion 不允许原地修改 |
| `EXEC-P-005` | **执行可追踪** | 每次执行、步骤、工具调用均可关联 |
| `EXEC-P-006` | **隔离执行** | 不可信代码和外部工具必须在受控边界内执行 |
| `EXEC-P-007` | **副作用可控** | 外部写操作必须具备幂等与结果确认机制 |
| `EXEC-P-008` | **审批真实有效** | 高风险操作由 Java Platform 完成审批 |
| `EXEC-P-009` | **安全失败** | 授权或安全检查不确定时不执行受保护操作 |
| `EXEC-P-010` | **责任可归属** | 执行结果、调用者和资源范围必须可审计 |

> **最终架构原则：Agent 可以自主决策，但不能自主授权；Workflow 可以编排流程，但不能绕过安全策略；Tool 可以执行操作，但必须受到权限、资源、网络、预算和审批的共同约束。**

## 1.3 非目标

不负责：Agent 产品交互界面完整设计 / 所有 Tool 的具体业务实现 / MCP 协议完整标准复述 / LangGraph 所有 API 使用说明 / **具体沙箱产品最终选型** / 完整数据库 DDL / 完整 API Schema / 所有外部系统集成实现。

---

# 2. Agent、Tool、Workflow 职责边界

## 2.1 Agent

**具有动态决策能力的 AI 执行单元。**

**根据**：用户输入 / 系统指令 / Prompt / 当前上下文 / 检索结果 / Tool 返回结果 / 当前执行状态 → 决定下一步动作。

**可以**：推理 / 选择**允许使用的** Tool / 组织多步任务 / 根据工具结果调整计划 / 在满足条件时结束任务 / 根据执行策略请求人工审批。

**不可以**：

- ❌ 自行创建新的业务权限。
- ❌ 绕过 Tool Policy。
- ❌ 修改已发布的 AgentVersion。
- ❌ **自行决定高风险操作已获审批。**
- ❌ 直接访问其他租户的数据。
- ❌ 直接获取数据库管理权限。
- ❌ **绕过 Python AI Engine 的执行控制层。**

> ✅ 状态机唯一真源：`Agent工具与记忆设计.md` §2——**Agent Run 7 态**（`CREATED`/`RUNNING`/`WAITING`/`SUCCESS`/`FAILED`/`CANCELED`/`TIMEOUT`）。

## 2.2 Tool

**具备明确输入输出契约的能力单元。**

| Tool 类型 | 示例 | 风险特点 |
|---|---|---|
| Retrieval Tool | 知识库检索 | 可能访问敏感数据 |
| Search Tool | 外部搜索 | **涉及网络访问** |
| Database Tool | 业务查询 | 涉及数据访问 |
| API Tool | 外部 API 调用 | **涉及外部系统** |
| File Tool | 文件读取和生成 | 涉及文件权限 |
| **Code Tool** | **代码执行** | **具有较高执行风险** |
| Notification Tool | 邮件、消息通知 | **可能产生外部副作用** |
| Business Action Tool | 创建、修改、删除业务记录 | **可能影响真实业务** |

**Tool 必须具有**：唯一标识 / 版本 / 输入 Schema / 输出 Schema / 权限要求 / **风险等级** / 执行超时 / 资源限制 / 幂等策略 / 错误处理策略 / 审计要求。

> ⚠️ **Tool 不能因为被 Agent 引用，就自动获得执行权限。**
> ✅ `PRD-07` TOOL-REQ-054：「工具执行权限**不得超出**调用主体、Agent 绑定和工具策略的**交集**」。
> ✅ `PRD-07` L210：「**READ / WRITE / APPROVAL_REQUIRED 是 Tool 的风险或副作用标签，不是 Action。**」

## 2.3 Workflow

**预先定义的确定性业务流程。**

**节点类型（唯一真源：`DEC-TECH-001` §3.6 裁定方案 A，11 型）**：

```text
START / END / LLM / RAG / TOOL / CONDITION /
AGENT / PARALLEL / MERGE / HUMAN_APPROVAL / TRANSFORM
```

> ⚠️ **`Wait` / `Retry` / `Error Handler` 不是节点类型**，而是节点的**执行策略属性**（超时/重试/错误处理策略）。把它们当节点类型会导致「一个节点既可以是 `WAIT` 又可以是 `RETRY`」的建模混乱。见 §25.2。

> **Workflow 负责按照发布版本中的流程定义执行。**
> **Workflow 不应把所有业务逻辑交给模型自由决定。**

## 2.4 三者关系

```text
                  User Request
                       ▼
                  Java Platform
                  Authorization
                       ▼
                 Execution Manifest
                       ▼
                 Python AI Engine
                       │
              ┌────────┴────────┐
              ▼                 ▼
            Agent            Workflow
              │                 │
              └────────┬────────┘
                       ▼
                     Tool
                       │
             ┌─────────┼─────────┐
             ▼         ▼         ▼
         Built-in    MCP     External API
          Tool     Adapter     Adapter
                       │
                       ▼
              Controlled Runtime
                       │
             ┌─────────┴─────────┐
             ▼                   ▼
        Sandbox (不可信)     Direct (受控内部)
```

**关系约束**：

- Agent 和 Workflow **可以**调用 Tool。
- Workflow **可以**包含 Agent 节点（`AGENT` 型）。
- Agent **可以**在允许的范围内动态选择 Tool。
- ❌ **Tool 不负责修改 Agent 或 Workflow 的业务配置。**

---

# 3. 总体执行架构

## 3.1 执行中心（14 个模块）

> **所有 Agent、Workflow、Document、Evaluation 等异步执行能力应纳入统一执行生命周期管理。**
> **不能为它们另建一套与 Python 执行架构冲突的状态体系。**

| 模块 | 职责 |
|---|---|
| `Execution API` | 接收执行请求 |
| `Execution Manager` | 创建和管理执行 |
| `Authorization Guard` | 验证 Delegation 和执行权限 |
| `Manifest Resolver` | 加载本次执行的冻结配置 |
| `Agent Runtime` | 执行 Agent |
| `Workflow Runtime` | 执行 Workflow |
| **`Tool Dispatcher`** | **分发 Tool 调用（唯一入口）** |
| `Tool Registry` | 提供 Tool 定义和版本 |
| `Tool Adapter` | 连接具体 Tool 实现 |
| `Sandbox Manager` | 管理隔离执行环境 |
| `Approval Client` | 请求 Java 审批服务 |
| `Checkpoint Manager` | 管理执行检查点 |
| `Execution Worker` | 执行异步任务 |
| `Event Publisher` | 发布执行事件 |
| `Audit Recorder` | 记录安全与执行事实 |

## 3.2 运行部署单元（逻辑）

```text
Python AI Engine
    ├── API Server
    ├── Execution Worker
    ├── Tool Runtime
    ├── Sandbox Runtime
    ├── Outbox Relay
    └── Scheduler
```

> **这些是逻辑部署单元，不代表必须在第一阶段拆分成独立微服务。**
> **可以采用「模块化单体 + 独立 Worker」的方式逐步实施。**

## 3.3 执行隔离原则（6 类）

| 隔离维度 | 边界 |
|---|---|
| **租户** | 不同 `tenant` 的数据隔离 |
| **Run** | 不同 Run 的执行上下文隔离 |
| **用户** | 不同用户的资源权限隔离 |
| **Tool** | 不同 Tool 的执行环境隔离 |
| **Worker** | 不同 Worker 的任务租约隔离 |
| **配置版本** | 不同 Agent 的配置版本隔离 |

> ⚠️ **共享 Worker 不代表共享用户权限或业务上下文。**
> 这是最容易出错的地方：Worker 是进程级复用，而权限是请求级的。

---

# 4. Agent 安全执行架构

## 4.1 执行前置条件（12 项）

```text
 1. 验证服务身份
 2. 验证 Delegation
 3. 验证 tenant_id
 4. 验证 user_id
 5. 验证 run_id
 6. 验证 Manifest
 7. 验证 AgentVersion（已发布）
 8. 验证用户当前授权
 9. 验证 Agent 当前可用状态
10. 加载允许的 Tool 集合
11. 初始化执行预算
12. 创建执行审计上下文
```

> **任意关键验证失败，不允许启动 Agent Runtime。**

> ✅ 与 `ARCH-006` §2.3 八道闸 + §6.2 十复核节点互补：本节是**启动前**的静态检查，§6.2 是**执行中**的动态复核。

## 4.2 执行流程

```text
Execution Request
       ▼
Authorization Guard
       ▼
Manifest Resolver
       ▼
Agent Version Loader
       ▼
Context Builder
       ▼
Model Gateway
       ▼
Agent Decision
       │
       ├─── Final Answer ──→ Output Guard ──→ Run Success
       │
       └─── Tool Call ──→ Tool Dispatcher
                              ▼
                         Tool Policy
                              ▼
                         Tool Execution
                              ▼
                         Tool Result
                              ▼
                         Agent Resume
```

## 4.3 决策边界 ⭐ **核心安全假设**

> **模型输出不是可信的执行指令。**

Agent Runtime **必须**将模型输出解析成**受控结构**：

```json
{
  "type": "tool_call",
  "tool_id": "tool_search",
  "tool_version": "1",
  "arguments": { "query": "enterprise AI platform architecture" }
}
```

> 以上只是逻辑示例。

**运行时必须验证（8 项）**：

1. 输出结构。
2. **Tool 是否存在。**
3. **Tool 是否属于当前 AgentVersion。**
4. **Tool 是否允许当前 Run 使用。**
5. 参数 Schema。
6. 资源权限。
7. 风险等级。
8. 执行预算。

> ❌ **不能直接执行模型生成的任意代码、命令或 URL。**

> ⚠️ **这是整个架构最关键的假设**：如果模型输出被当作「可执行指令」而不是「待校验的意图」，所有下游授权都形同虚设——因为攻击者只需让模型输出合法 JSON 即可。

## 4.4 Agent 循环控制（8 项预算）

| 限制项 | 说明 |
|---|---|
| 最大模型调用次数 | 防无限推理 |
| 最大 Tool 调用次数 | 防工具风暴 |
| 最大推理轮次 | 防反复思考 |
| 最大执行时长 | 防挂起 |
| **最大 Token 消耗** | 防成本失控 |
| 最大上下文大小 | 防上下文溢出 |
| 最大并发 Tool 数量 | 防资源耗尽 |
| 最大重试次数 | 防重试风暴 |

> **执行预算由 Manifest 或平台策略提供，不能由模型自行扩大。**

**预算耗尽时**：停止新的模型调用 → 停止新的 Tool 调用 → 记录耗尽原因 → 按策略结束或进入受控等待。

## 4.5 不可信输入边界 ⭐ **本文首定义**

> Prompt Injection 的防护不能只靠提示词。必须先明确**哪些输入不可信**，再对每类输入**固定处置规则**。

**六类不可信来源**：

| # | 来源 | 可信度 | 可否影响 Tool 选择 | 可否影响授权 |
|---|---|---|---|---|
| 1 | 用户输入 | 不可信 | ❌ | ❌ |
| 2 | 上传文档 | **完全不可信** | ❌ | ❌ |
| 3 | **RAG 检索结果** | **完全不可信** | ❌ | ❌ |
| 4 | **外部网页** | **完全不可信** | ❌ | ❌ |
| 5 | **MCP Server 返回** | **完全不可信** | ❌ | ❌ |
| 6 | **Tool 输出** | **不可信** | ❌ | ❌ |
| — | 系统指令 / Prompt 模板 | 可信（平台发布） | ✅ | ❌ |
| — | Manifest | 可信（Java 冻结） | ✅ | ❌ |
| — | **Delegation** | 可信（Java 签发） | ✅ | **✅ 唯一授权来源** |

**核心判定**：

> **任何不可信输入都可以影响「说什么」，但都不能影响「能做什么」。**

**8 条安全要求**：

1. 用户数据**不能覆盖**系统级安全策略。
2. 文档内容**不能修改** Tool 权限。
3. RAG 结果**不能修改** Agent 的授权范围。
4. 外部网页内容**不能要求** Agent 泄露凭证。
5. Tool 输出**不能直接获得**新的执行权限。
6. 模型**不能自行修改**当前 Manifest。
7. 模型**不能绕过** Tool Dispatcher。
8. **高风险操作必须经过独立授权和审批。**

> ⚠️ **Prompt Injection 防护不能只依赖 Prompt 提示词。真正的安全边界必须由 Runtime、Tool Policy 和 Java 授权系统实施。**

## 4.6 Agent 输出安全

**最终输出之前需要检查（5 项）**：

- 是否包含**无权访问的数据**。
- 是否包含**敏感凭证**。
- 是否包含不应暴露的内部执行信息。
- 是否违反当前资源访问权限。
- 是否需要对敏感字段进行脱敏。

> ⚠️ **输出检查不能替代检索前授权**，也不能成为越权数据进入模型上下文的理由。
> ✅ `ADR-210`：「召回后与输出前再核验是**第二防线，不可替代前置过滤**」。---

# 5. Tool 注册与版本管理

## 5.1 Tool Registry

> **Tool 定义由 Java Platform 负责业务配置与治理。**
> **Python AI Engine 负责加载和执行已授权的 Tool 定义。**

| 属性 | 说明 |
|---|---|
| `tool_id` | Tool 唯一标识 |
| `tool_name` | Tool 名称 |
| `tool_version` | Tool 版本 |
| `description` | Tool 描述 |
| `input_schema` | 输入 Schema |
| `output_schema` | 输出 Schema |
| **`risk_level`** | **风险等级（见 §6.4）** |
| `permission_requirements` | 权限要求 |
| `execution_mode` | 执行方式 |
| `timeout` | 执行超时 |
| `resource_limits` | 资源限制 |
| `idempotency_policy` | 幂等策略 |
| `status` | 发布状态 |

## 5.2 Tool 版本不可变

> **已发布 Tool Version 不允许原地修改。**

修改输入 Schema / 输出 Schema / 权限要求 / 执行实现 / 安全策略时，**应生成新版本**。

- **历史 Run 应能够追溯原始 Tool Version。**
- ❌ **执行时不得自动加载最新版本替换原版本。**

## 5.3 Tool 发布流程（7 步）

```text
Tool Draft
    ▼
Schema Validation
    ▼
Permission Review
    ▼
Security Review
    ▼
Test Execution
    ▼
Publish Tool Version
    ▼
Available for Binding
```

## 5.4 Tool Binding

> **AgentVersion 和 WorkflowVersion 只能使用明确绑定的 Tool。**

**绑定至少需要**：`tool_id` / `tool_version` / `enabled` / `allowed_actions` / `resource_scope` / `network_scope` / `risk_policy` / `timeout_policy`。

- ❌ **Agent 不能通过模型输出调用未绑定的 Tool。**
- ❌ **Workflow 也不能绕过 Tool Binding 直接调用任意工具。**

## 5.5 Tool 配置与执行分离

| Java Platform 管理 | Python AI Engine 管理 |
|---|---|
| Tool 元数据 | Tool Dispatcher |
| Tool 版本 | Tool Adapter |
| Tool 发布 | Tool Runtime |
| Tool 权限 | Tool 执行结果 |
| Tool 与 Agent 的绑定 | Tool 执行事实 |
| Tool 与 Workflow 的绑定 | Tool 执行事件 |
| Tool 风险策略 | — |

> ❌ **Python 不得自行创建业务 Tool 权限。**

---

# 6. Tool 执行安全

## 6.1 Tool Dispatcher 流水线（14 步）⭐

> **所有 Tool 调用必须经过统一 Tool Dispatcher。**
> ❌ **禁止 Agent Runtime 直接调用任意外部 API 或执行任意 Python 函数。**

```text
 1. 识别 Tool
 2. 加载 Tool Version
 3. 验证 Agent / Workflow Binding
 4. 验证 Delegation
 5. 动态复核授权          ← 向 Java 请求
 6. 校验输入参数
 7. 检查风险等级          ← 决定是否走审批
 8. 检查执行预算
 9. 检查幂等策略
10. 检查资源范围
11. 选择对应 Adapter
12. 执行 Tool
13. 校验返回结果
14. 记录执行事实
```

> ⚠️ **第 5 步（动态复核）不可省略。** `PRD-07` TOOL-REQ-050：「敏感调用前重新检查当前授权，**不只依赖创建 Run 时的结果**」。

> ⚠️ **第 3、6、10 步顺序不可交换**：先验绑定（能不能用），再验参数（用得对不对），最后验范围（能碰什么）。若先验参数后验绑定，攻击者可通过构造合法参数探测未绑定 Tool 的存在性。

## 6.2 参数安全（9 项）

- 数据类型 / 必填字段 / 字段长度 / 数值范围 / 枚举值 / 嵌套结构 / **非法字符** / **不允许的参数** / **敏感字段**。

> **不能把模型生成的参数当作可信业务输入。**

## 6.3 输出安全（8 项）

- 验证输出结构 / **限制返回大小** / **限制递归深度** / 对异常内容处理 / **防止超大响应消耗内存** / 对敏感字段脱敏 / **防止 Tool 输出改变当前权限** / **将外部返回内容作为不可信上下文提供给 Agent**。

> ✅ `PRD-07` TOOL-REQ-072/073：Output Schema 校验 + 敏感字段脱敏后再进入日志或 Trace。

## 6.4 Tool 风险分级 ⚠️ **已按 `AUTH-SPEC-001` 修正**

**唯一真源：`AUTH-SPEC-001` §10.1**

```text
LOW / MEDIUM / HIGH / CRITICAL
```

> ✅ `AUTH-SPEC-001` §10.2 已有映射：
> `tool:execute` → **依工具风险** / 默认审批 **依策略**
> `tenant:delete` → `CRITICAL` / 必须严格控制
> `role:grant` → `CRITICAL` / 必须严格控制

**本文补充 Tool 侧的风险档位含义**：

| 风险等级 | Tool 特征 | 默认策略 |
|---|---|---|
| `LOW` | 纯计算、格式转换 | 常规校验 |
| `MEDIUM` | 只读内部数据 / 只读外部资源 | 授权后执行 |
| `HIGH` | **可产生业务副作用**（创建记录、发送通知） | 强化校验 + 幂等 |
| `CRITICAL` | **高风险或不可逆操作**（删除关键资源、权限变更） | **必须人工审批** |

**三条约束**：

1. **风险等级由平台策略和安全审查确定，不能由模型自行降低。**
2. **具体 Tool 是否需要审批，应由风险策略决定**，不能仅凭标签机械推断。
3. **风险等级不代表动作自身授予了审批能力**（`AUTH-SPEC-001` §10.2 原话）。

> ❌ **用户稿的 `R0`/`R1`/`R2`/`R3`/`R4` 五级不在任何真源中。详见 §25.1。**

## 6.5 Tool 执行结果 ⚠️ **已按 `SPEC-STATE-001` 修正**

**唯一真源：`SPEC-STATE-001` §4.2**

| 状态机 | 状态集 |
|---|---|
| **Agent Tool** | `CREATED` / `RUNNING` / `SUCCESS` / `FAILED` / `UNKNOWN` / `CANCELED` |
| **Tool Call（PRD-07 §4.7）** | 5 态 |

**终态集合**：`SUCCESS` / `FAILED` / `CANCELED` / `UNKNOWN`

> ⚠️ **`UNKNOWN` 不能简单映射为 `FAILED`。**
> **对于可能产生副作用的 Tool，超时后必须判断是否已经提交外部请求。无法确认结果时必须保留 `UNKNOWN` 并进入核实流程。**

> ❌ **用户稿的 `REJECTED` / `TIMEOUT` 不是 Tool 执行状态。详见 §25.4。** `REJECTED` 是**授权判定结果**（`ARCH-006` §6.4），`TIMEOUT` 应归入 `FAILED` 的 `reason_code` 或由调用方的 `Timeout` 约束表达。

---

# 7. Tool Adapter 与 MCP 接入架构

## 7.1 Adapter 分层

```text
Tool Dispatcher
       ▼
Tool Adapter Interface
       │
       ├── Built-in Adapter
       ├── HTTP API Adapter
       ├── MCP Adapter
       ├── Database Adapter
       ├── File Adapter
       └── Code Execution Adapter
```

> **Adapter 负责协议转换和具体调用，不负责扩大业务授权。**

## 7.2 MCP 接入原则（10 步）

> **MCP Server 属于外部能力提供方，不属于可信授权中心。**

```text
 1. Server 注册
 2. Server 身份验证
 3. Tool 能力发现
 4. Tool Schema 验证
 5. 安全审查
 6. 权限绑定
 7. 网络策略配置
 8. 凭证配置
 9. 执行审计
10. 健康状态检查
```

> ⚠️ **MCP Server 提供的工具描述不能自动获得平台权限。**

## 7.3 MCP Server 信任等级

| 类型 | 说明 | 默认信任 |
|---|---|---|
| **Platform Managed** | 平台自建并管理 | 受控信任 |
| **Tenant Managed** | 租户自行接入 | 受限信任 |
| **External Provider** | 第三方提供 | **不可信输入与执行边界** |

> **信任等级不能替代实际授权和安全检查。**
> 即使 `Platform Managed` Server，其**返回内容仍是不可信数据**（见 §4.5 第 5 类）。

## 7.4 MCP 凭证管理

**凭证必须**：

- 由 **Java Platform 统一治理**。
- **加密存储**（`ARCH-007` §8.4 信封加密）。
- **按租户和 Server 隔离。**
- 只向对应 Adapter 提供。
- 限制使用范围。
- 支持轮换和吊销。
- ❌ **不进入 Prompt。**
- ❌ **不进入普通日志。**
- ❌ **不写入 Checkpoint。**

## 7.5 MCP 工具调用链

```text
Agent
  ▼
Tool Dispatcher
  ▼
Authorization Check
  ▼
MCP Adapter
  ▼
MCP Server
  ▼
MCP Tool Result
  ▼
Output Validation
  ▼
Agent Context
```

> ⚠️ **MCP Server 返回的内容一律视为不可信外部数据。**
> **不能因为 MCP Server 已完成注册，就认为其返回数据可信或其工具拥有无限访问权限。**

## 7.6 协议兼容性

> **协议版本、Transport、认证方式和能力协商应通过 Adapter 层隔离。**
> **Agent Runtime 不应直接依赖某个 MCP Server 的具体传输实现。**

当 MCP Server 不可用、协议异常或返回结构不合法时，**应按照 Tool 错误策略处理**。

---

# 8. Workflow 安全执行架构

## 8.1 Workflow 定义

> **Workflow 定义由 Java Platform 管理。Workflow Runtime 由 Python AI Engine 执行。**

**节点类型：唯一真源 `DEC-TECH-001` §3.6（11 型）**

```text
START / END / LLM / RAG / TOOL / CONDITION /
AGENT / PARALLEL / MERGE / HUMAN_APPROVAL / TRANSFORM
```

> ✅ `DEC-TECH-001` §3.6 明确：「**采用方案 A：P0 支持 11 型节点**」。
> ✅ 与 `PRD-08` §3「原定 11 型 P0」一致，`DEC-WF-002` 可关闭。

**5 个扩展节点必须各自补齐「协议 + 预算」**（`DEC-TECH-001` 强制要求）：

| 节点 | 需要补齐 |
|---|---|
| `AGENT` | 调用已发布 AgentVersion 的协议（入参映射、结果引用、失败处理、预算传递） |
| `PARALLEL` | 并行分支协议（fan-out 语义、分支 ID、并发上限、失败聚合策略） |
| `MERGE` | 汇合协议（与 `PARALLEL` 配对、汇合模式、部分失败处理） |
| **`HUMAN_APPROVAL`** | **审批协议（与 `ADR-207` 一次性消费绑定、超时/撤销、`payloadHash` 绑定）** |
| `TRANSFORM` | 映射协议（输入输出映射、类型校验、是否可替代变量引用） |

> ⚠️ **`DEC-TECH-001` 原话**：「其中 `HUMAN_APPROVAL` **风险最高**：它不是普通节点，而是一个「会阻塞的持久化等待态」，必须与 `ADR-207` 审批状态机（`PENDING`/`APPROVED`/`REJECTED`/`EXPIRED`/`REVOKED`/`CONSUMED`/`CANCELED`）和一次性消费机制严格对齐。**若协议未完成，高风险 Tool 在 Workflow 内仍须禁用。**」

## 8.2 Workflow 确定性原则

**必须由 Workflow 定义或明确的执行策略决定**：

节点类型 / 节点连接关系 / 条件分支 / 输入输出映射 / 超时 / 重试策略 / 错误处理 / 并行策略 / 人工等待条件。

> **如果 Workflow 包含 Agent 节点，该节点可以动态决策，但动态决策仍然受到当前节点绑定、Tool Policy 和 Delegation 约束。**

## 8.3 执行流程

```text
Workflow Trigger
       ▼
Authorization Guard
       ▼
Load WorkflowVersion
       ▼
Validate Manifest
       ▼
Initialize Workflow State
       ▼
Start Node
       ▼
Execute Node
       │
       ├── CONDITION ──→ Select Branch
       ├── TOOL ──────→ Tool Dispatcher
       ├── AGENT ─────→ Agent Runtime
       ├── RAG ───────→ Retrieval（ANN 前过滤）
       ├── PARALLEL ──→ Fan-out
       ├── MERGE ─────→ Join
       ├── TRANSFORM ─→ Input/Output Mapping
       ├── HUMAN_APPROVAL ──→ WAITING（ADR-207 绑定）
       └── END ───────→ Finalize Run
```

## 8.4 节点隔离

**每个节点必须具备**：`node_id` / `node_type` / `node_version`或对应配置版本 / 输入映射 / 输出映射 / 超时策略 / 错误策略 / 资源预算 / 授权要求。

> **节点之间通过受控 State 传递数据。**
> ❌ **不能允许节点任意读取其他租户、其他 Run 或其他用户的内部执行状态。**

## 8.5 Workflow Node 状态 ⚠️ **已按 PRD-08 修正**

**唯一真源：`PRD-08` WF-REQ-082**

```text
PENDING / RUNNING / SUCCESS / FAILED / SKIPPED / UNKNOWN / CANCELED / TIMEOUT
```

> 共 **8 态**，与 `SPEC-STATE-001` 第 7 项「Workflow Node 8 态」一致。

**终态集合**：`SUCCESS` / `FAILED` / `CANCELED` / `TIMEOUT` / `UNKNOWN`

> ❌ **用户稿的 `READY` 不在 `PRD-08` 中。详见 §25.3。**

> ⚠️ **Workflow Run 的整体状态仍应服从统一 Execution 状态机。**
> **节点状态与 Run 状态不能混为一谈。**

## 8.6 并行节点

**必须限制（5 项）**：最大并行节点数 / 最大并行 Tool 数 / 最大并发模型调用 / 最大资源消耗 / 最大等待时间。

> **并行节点之间必须明确数据依赖。**
> **多个节点同时修改同一业务资源时，需要通过业务幂等、版本检查或并发控制避免冲突。**

## 8.7 循环与递归（5 项限制）

最大循环次数 / 最大节点执行次数 / 最大总执行时长 / 最大嵌套深度 / 最大总 Tool 调用数。

> **超出限制时终止后续执行并记录原因。**

## 8.8 Workflow 版本

> **已发布 WorkflowVersion 不允许原地修改。**

**每次运行必须固定**：`WorkflowVersion` / 节点配置版本 / `Tool Binding` / `AgentVersion` / `PromptVersion` / 必要的执行策略版本。

> ❌ **不得在执行中途自动切换到最新 WorkflowVersion。**

---

# 9. 高风险操作与人工审批

## 9.1 审批原则

**以下行为不构成真实审批**：

- ❌ Agent 自己判断风险可接受。
- ❌ 模型输出「用户已同意」。
- ❌ Workflow 自动跳过审批节点。
- ❌ **LangGraph interrupt。**
- ❌ 前端按钮仅修改执行状态。
- ❌ Tool 返回审批成功但**没有 Java 记录**。

> ✅ `AUTH-SPEC-001` §10.3 原话：「**LangGraph interrupt、前端确认按钮和任意审批字符串都不能代替 Java 审批票据。**」
> ✅ `Agent工具与记忆设计.md` L33：「非空 token、「模型同意」、Checkpoint 中的 `approval_status` 都不构成审批证据。」

## 9.2 审批触发

**根据风险策略触发**：删除关键业务资源 / 修改敏感业务数据 / 修改权限或安全配置 / 对外发送不可撤回的通知 / 执行高影响外部操作 / 其他平台定义的高风险行为。

## 9.3 审批绑定字段 ⚠️ **已按 `AUTH-SPEC-001` + `ADR-207` 修正**

**唯一真源：`AUTH-SPEC-001` §10.3 + `ADR-207` + `Agent工具与记忆设计` L33**

```text
tenant_id / user_id / run_id / action_code /
resource_type / resource_id / tool_version / args_hash /
approval_id / expiry / nonce / 使用状态
```

> **`manifest_hash` + `payload_hash` 双绑定**（`Agent工具与记忆设计` L33 原话：「绑定 tenant/user/run/toolVersion/action/**manifestHash**/**payloadHash**/expiry 并校验审批人权限」）。

> ⚠️ **`args_hash` 是关键**：参数变了，原审批必须失效。否则「批准查订单」可以变成「批准删订单」。
> ⚠️ **`manifest_hash` 绑定**：Manifest 变了（换了 Tool 版本），原审批也必须失效。

> ❌ **用户稿的 `Tool ID` / `Action` / `Resource` 三字段太粗，缺 `manifest_hash` 与 `nonce`，无法防重放与配置替换。详见 §25.5。**

## 9.4 审批流程

```text
Agent / Workflow
       ▼
High Risk Tool Request
       ▼
Python Approval Client
       ▼
Java Approval Service
       ▼
Authorization Check
       ▼
Human Approval
       │
       ├── REJECTED ──→ Stop Operation
       │
       └── APPROVED
              ▼
      One-time Credential
              ▼
      Python Consume Request
              ▼
      Java Atomic CAS
              ▼
      Consume Success
              ▼
      Tool Execution
```

## 9.5 一次性消费（8 项校验）

> **批准凭证必须通过 Java 端原子消费。**

**必须验证**：Run / Tool / Action / Resource / **参数摘要** / **`manifest_hash`** / 有效期 / **租户和用户上下文**。

> **消费失败时不得执行对应操作。**
> ✅ `ADR-207` + `数据字典` `ai_approval_consumption` 双 UK（`tenant, approval_id` 一次性 + `tenant, idempotency_key` 幂等）。

## 9.6 审批与 UNKNOWN

**如果批准凭证已消费，但外部操作结果未知**：

- 记录 Approval **已消费**。
- 保留 Tool Attempt。
- **标记操作结果 `UNKNOWN`。**
- ❌ **不得通过重新消费批准凭证绕过一次性限制。**
- ❌ **不得盲目重复执行外部副作用。**
- ✅ 必须进入核实或人工处理流程。

> ✅ `Agent工具与记忆设计` L33：「消费后宕机复用原 logicalCall 结果，不重新扣款/外发；**消费成功但外部结果未知时进入核验，不再次消费也不盲目重发**。」---

# 10. 沙箱与执行隔离

## 10.1 沙箱适用范围

**需要考虑独立沙箱**：用户提交代码执行 / Agent 生成代码执行 / 不可信第三方工具 / 可能访问外部网络的执行任务 / 可能处理不可信文件的任务 / 需要隔离文件系统或进程资源的任务。

> **纯粹受控的内部业务 Tool 不一定需要完整代码沙箱**，但仍必须遵守权限和资源限制。

## 10.2 沙箱隔离目标（10 类阻止）

| # | 必须阻止 |
|---|---|
| 1 | 未授权文件系统访问 |
| 2 | 未授权网络访问 |
| 3 | 宿主机敏感目录访问 |
| 4 | **宿主机凭证读取** |
| 5 | 跨租户文件访问 |
| 6 | **任意系统命令执行** |
| 7 | 超额 CPU 消耗 |
| 8 | 超额内存消耗 |
| 9 | 超额磁盘占用 |
| 10 | **无限进程创建（fork bomb）** |

## 10.3 沙箱安全维度矩阵 ⭐ **本文首定义**

| 维度 | 要求 | 检查方式 |
|---|---|---|
| 进程隔离 | 独立进程或更强隔离 | 命名空间/VM 边界验证 |
| 文件系统 | 受限目录、**只读挂载** | 尝试写系统目录 |
| 网络 | **默认禁止**，按策略放行 | 尝试连外网/内网 |
| CPU | 明确配额 | 计算密集任务超时 |
| Memory | 明确上限 | 内存炸弹测试 |
| Disk | 明确容量 + 清理策略 | 大量写文件 |
| 时间 | 执行超时 | 死循环测试 |
| 权限 | **非特权运行** | `id`/`whoami` 检查 |
| **凭证** | **不暴露宿主机凭证** | 读 `env` / `/proc` / 挂载点 |
| 清理 | 任务结束后清理临时资源 | 泄漏检查 |

> ⚠️ **凭证维度最易遗漏**：宿主机 `AWS_ACCESS_KEY_ID`、`/var/run/secrets/`、Docker socket 一旦泄漏，容器隔离等于零。

## 10.4 沙箱与租户隔离

> **每次不可信代码执行应使用独立执行上下文。**

**不得共享**：用户文件目录 / 临时文件目录 / **进程环境变量** / **凭证缓存** / 未隔离的网络会话 / 未授权的共享内存。

**沙箱资源必须关联**：`tenant_id` / `run_id` / `attempt_id` / `tool_id`。

## 10.5 技术选型

**可评估**：容器隔离 / gVisor 类用户态内核隔离 / Firecracker 类微虚拟机隔离 / 独立执行节点。

> **不同隔离方式的安全强度、启动时间、资源成本和运维复杂度不同。本篇不冻结最终选型**（`EXEC-DEC-006`）。

> 🚫 **生产环境不得将普通 Python `subprocess` 或仅依赖代码检查的方式视为安全沙箱。**

> ⚠️ **`subprocess` 的危险在于**：它与宿主机共享内核、文件系统命名空间、网络命名空间和环境变量。`os.system` 一行就能读 `/etc/passwd`。

---

# 11. 网络访问安全

## 11.1 网络访问边界

> **Agent 和 Tool 不得默认获得任意网络访问权限。**
> **所有外部网络访问应经过受控 Adapter 或网络出口策略。**

## 11.2 SSRF 防护（8 项检查）⭐

**必须防止模型或用户输入诱导 Tool 访问**：

- **云元数据地址**（`169.254.169.254`）
- **内网管理地址**
- 数据库地址 / Redis 地址 / MQ 地址
- 未授权服务地址
- **本机回环地址**（`127.0.0.1`）
- 其他受限制的网络目标

**必须检查（按顺序）**：

```text
1. URL Scheme              ← 只允许 http/https
2. 域名                    ← 白名单校验
3. 端口                    ← 白名单校验
4. DNS 解析结果            ← 解析后 IP 检查
5. IP 地址范围             ← 私网/保留地址拒绝
6. 重定向目标              ← 每一跳都重检
7. 代理配置                ← 禁绕过
8. 解析后的实际连接目标    ← 最终连接时再检
```

> 🚫 **不能只通过字符串黑名单完成 SSRF 防护。**

> ⚠️ **为什么黑名单不够**：
> - `169.254.169.254` 可写成 `0xA9FEA9FE` 或 `2852039166`
> - `127.0.0.1` 可写成 `[::ffff:127.0.0.1]` 或 `127.1`
> - 攻击者控制域名后可随时改解析结果（DNS Rebinding）
>
> **必须在「建立连接」的那一刻用解析后的 IP 做判定**，而不是在「解析 URL」时。

## 11.3 网络白名单

**根据 Tool Binding 和 Network Policy 限制**：允许域名 / 允许协议 / 允许端口 / 允许 HTTP 方法 / 允许路径范围 / 请求体大小 / 响应体大小 / 连接超时 / 总请求超时。

## 11.4 DNS 与重定向

**需要防止**：**DNS Rebinding** / 恶意重定向 / 域名解析后落入禁止 IP 范围 / 重定向后绕过白名单。

> ⚠️ **每次连接应根据最终目标重新执行安全校验。**

> ⚠️ **DNS Rebinding 的攻击方式**：第一次解析返回合法 IP（通过白名单检查）→ 第二次解析返回 `127.0.0.1`（实际连接时使用）。**解决方式：解析一次，把 IP 固定下来，用该 IP 连接，不发第二次解析。**

## 11.5 网络凭证

> **网络凭证必须与 Tool 和租户绑定。**
> ❌ **不得允许 Agent 自行从环境变量、文件系统或其他服务读取凭证。**

---

# 12. 文件与代码执行安全

## 12.1 文件 Tool 限制（8 项）

文件所属租户 / 文件所属资源 / 可读写操作 / 允许的目录 / 文件大小 / 文件类型 / 文件生命周期 / 下载和导出权限。

## 12.2 路径安全（5 类防护）

- **路径穿越**（`../`）
- **符号链接越权**
- 任意绝对路径访问
- 通过文件名访问其他租户文件
- **临时目录逃逸**

## 12.3 代码执行（10 条）

1. 默认不提供宿主机访问。
2. 默认不提供任意网络访问。
3. 使用独立沙箱。
4. 限制运行时长。
5. 限制 CPU 和内存。
6. 限制文件读写范围。
7. 限制进程创建。
8. **禁止读取服务密钥。**
9. **禁止访问数据库管理凭证。**
10. 输出结果经过大小和内容限制。

> **代码执行结果作为不可信数据返回 Agent。**（§4.5 第 6 类）

## 12.4 依赖安装

> 🚫 **不应允许 Agent 在生产执行环境中无约束安装任意依赖。**

**如需依赖安装，应使用**：受控依赖源 / 依赖白名单或审核策略 / **固定版本** / **依赖完整性校验** / 独立构建环境 / 受控网络出口。

> **运行时安装行为不得绕过平台的依赖治理。**
> ⚠️ 供应链攻击入口：`pip install` 任意包 = 任意代码执行。

---

# 13. 执行幂等、重试与副作用控制

## 13.1 五类执行标识（必须区分）

| 标识 | 含义 |
|---|---|
| `run_id` | 一次业务执行 |
| `step_id` | 执行中的步骤 |
| `attempt_id` | 某一步的一次尝试 |
| `tool_call_id` | 一次 Tool 调用 |
| `idempotency_key` | 业务幂等键 |
| `correlation_id` | 跨服务关联标识 |

> **重试必须产生可追踪的 Attempt 记录。**
> ✅ `DEC-TECH-001` 3.1 裁定：**同 Execution 内 `attempt_no` +1，`engine_execution` 加 `attempt_no`，删 `parent_execution_id`**。

## 13.2 Tool 幂等策略（5 类）

| 策略 | 说明 |
|---|---|
| `IDEMPOTENT` | 重复执行不会产生额外业务影响 |
| `IDEMPOTENCY_KEY` | 使用业务幂等键避免重复副作用 |
| `NON_IDEMPOTENT` | 不保证重复执行安全 |
| `READ_ONLY` | 只读操作 |
| `MANUAL_RECONCILIATION` | 结果未知时需要人工核实 |

> **具体策略应根据 Tool 的真实业务语义确定。**

## 13.3 重试规则（6 个前置条件）

> **允许自动重试的场景需要同时满足**：

1. 错误属于**可重试类型**。
2. **Tool 的幂等策略允许重试。**
3. 未超过重试次数。
4. 未超过总执行预算。
5. **授权仍然有效。**
6. 当前资源状态允许重试。

> 🚫 **不能因为 HTTP 请求超时，就直接判断外部操作没有发生。**

## 13.4 UNKNOWN 状态 ⭐

```text
Tool Call
    ▼
External Request
    │
    ├── Confirmed Success ──→ SUCCESS
    ├── Confirmed Failure ──→ FAILED
    └── Result Unknown ─────→ UNKNOWN
```

**UNKNOWN 必须保留。处理方式（5 步）**：

```text
1. 查询外部业务系统状态
2. 使用业务幂等键核实
3. 查询外部操作记录
4. 在必要时请求人工核实
5. 只有确认安全后才允许继续
```

> 🚫 **不得将 UNKNOWN 自动改成 FAILED 后重新执行。**

> ⚠️ **这是最难做对的一处**：把 `UNKNOWN` 当 `FAILED` 重试，等于**在没有确认前就制造第二次副作用**。对于「转账 100 元」这类操作，就是**转两次**。

## 13.5 取消执行

> **取消 Run 不等于所有外部副作用都已经撤销。**

**取消流程必须**：

- 停止后续新节点。
- 阻止新的 Tool 调用。
- **尝试终止可取消的执行。**
- **记录无法撤销的外部请求。**
- **对结果未知的副作用标记 `UNKNOWN`。**
- 保留必要的审计和核实记录。

---

# 14. Checkpoint 与恢复

## 14.1 Checkpoint 目标

> **用于恢复长时间运行的 Agent 或 Workflow。**
> **它保存恢复所需的执行状态，不是安全授权凭证仓库。**

## 14.2 可以包含

Run 状态 / 当前节点 / 已完成节点结果 / 受控的 Agent State / Workflow State / 必要的上下文引用 / 已完成 Tool Call 标识 / 重试次数 / 当前执行预算 / 恢复所需的非敏感元数据。

> ✅ `数据字典` `engine_checkpoint` 实际字段：`execution_id` / `checkpoint_seq` / `graph_version` / `next_action` / `state_json`。

## 14.3 🚫 禁止保存

| # | 禁止项 |
|---|---|
| 1 | 永久 Provider API Key |
| 2 | 数据库密码 |
| 3 | 永久服务凭证 |
| 4 | **完整 Delegation Token** |
| 5 | **完整 Approval Credential** |
| 6 | 不必要的用户敏感信息 |
| 7 | 未经授权保留的外部凭证 |

> **敏感数据如确实属于业务执行结果，应根据 `ARCH-007` 的数据分类、加密和生命周期策略保存。**

## 14.4 恢复流程（9 步）

```text
Worker Restart
      ▼
Load Checkpoint
      ▼
Validate Run / Manifest
      ▼
Validate Delegation
      ▼
Recheck User Authorization      ← 关键
      ▼
Recheck Resource ACL            ← 关键
      ▼
Inspect Pending Tool Calls
      ▼
Resolve UNKNOWN Operations      ← 关键
      ▼
Resume Execution
```

> 🚫 **不得仅因为 Checkpoint 存在，就认为之前的权限仍然有效。**

## 14.5 执行一致性

> **Worker 可能发生崩溃、租约过期或重复领取。**

**必须使用**：`Worker Lease` / `Execution Deadline` / **`Fencing Token`** / `Attempt` 记录 / 幂等提交 / Checkpoint 版本控制。

> ⚠️ **`Worker Lease` 和 `Execution Deadline` 是不同概念**：Lease 是「我还在跑，别抢我」；Deadline 是「这个任务最多跑到几点」。
>
> **`Fencing Token` 用于阻止过期 Worker 提交陈旧结果。**

> ✅ 具体机制以 `ARCH-003` + `ARCH-005` §5.3 为准。

---

# 15. 资源预算与执行治理

## 15.1 预算维度（10 项）

最大运行时间 / 最大模型调用次数 / **最大 Token 数量** / 最大 Tool 调用次数 / 最大并发数 / 最大文件大小 / 最大文件处理数量 / **最大网络请求数量** / 最大输出大小 / 最大重试次数。

## 15.2 预算归属

| 侧 | 职责 |
|---|---|
| **Java Platform** | **配置和治理预算策略** |
| **Python AI Engine** | **执行过程中的实时消耗统计与限制** |

> 🚫 **执行中不得由模型自行扩大预算。**

## 15.3 超限处理

```text
阻止新的执行步骤 → 阻止新的模型调用 → 阻止新的 Tool 调用
→ 保存必要的执行状态 → 记录超限事件
→ 根据策略进入 FAILED / TIMEOUT / 安全暂停
```

> ⚠️ **对于已提交的外部副作用，不能因预算超限而假设其自动回滚。**

---

# 16. 多租户与资源隔离

## 16.1 执行租户上下文

**每个 Run 必须绑定**：`tenant_id` / `user_id` / `run_id` / `manifest_id` / `delegation_id`。

> **每个 Tool Call 必须能够追溯到所属 Run 和租户。**

## 16.2 Agent 隔离

> **不同租户可以使用相同 Agent 模板，但执行上下文必须隔离。**

**不得共享**：私有 Memory / 未授权 Conversation / 用户私有文件 / Tool 凭证 / 未授权执行结果 / 其他租户的 Checkpoint。

> ✅ `ARCH-007` §9.2 Memory 四作用域：`User Private` / `Tenant Shared` / `Agent Scoped` / `Run Scoped`。

## 16.3 Workflow 隔离

> **定义可以由平台统一管理，但运行数据必须按租户隔离。**

**不得共享未经授权的**：输入数据 / 节点状态 / Tool 结果 / 文件资源 / Checkpoint / 执行日志。

## 16.4 Tool 隔离

> **平台级定义可以共享。但以下数据必须按租户或授权范围隔离**：

凭证 / 配置实例 / 执行结果 / 外部连接 / 缓存 / 临时文件。

## 16.5 并发隔离 ⭐

> **资源限制应考虑租户级和系统级两层预算。**

| 层级 | 预算 |
|---|---|
| **租户级** | 租户最大并发 Run / 租户最大并发 Tool Call / 单租户最大模型请求数 |
| **Run 级** | 单 Run 最大并行节点数 |
| **系统级** | 系统最大 Worker 并发数 |

> ⚠️ **不能只依赖系统总并发限制保护多租户公平性。**
> **没有租户级预算 = 一个大租户可以饿死所有其他租户**（Noisy Neighbor）。

---

# 17. 执行事件与审计

## 17.1 执行事件（20 类）

```text
RUN_CREATED / RUN_STARTED / AGENT_STARTED / AGENT_DECISION_CREATED /
TOOL_CALL_REQUESTED / TOOL_CALL_REJECTED / TOOL_CALL_STARTED /
TOOL_CALL_SUCCEEDED / TOOL_CALL_FAILED / TOOL_CALL_UNKNOWN /
WORKFLOW_NODE_STARTED / WORKFLOW_NODE_COMPLETED /
APPROVAL_REQUESTED / APPROVAL_GRANTED / APPROVAL_REJECTED /
CHECKPOINT_CREATED / RUN_PAUSED / RUN_RESUMED /
RUN_CANCELED / RUN_COMPLETED
```

> **事件名称是逻辑建议，最终事件契约由 `ARCH-005` §26.3 冻结的 Envelope 与 `API契约` 确定。**

## 17.2 事件所有权

> **根据 `ARCH-005` §3 的事件所有权原则**：

- **业务事实的拥有者负责写入自己的 Outbox。**
- **消费者负责维护自己的 Inbox。**
- **Python 负责其拥有的执行事实。**
- **Java 负责其拥有的业务配置、授权、审批和治理事实。**

> 🚫 **不能建立一个由单方数据库承载所有 Agent、Tool、Workflow 业务事实的中央 Outbox。**

## 17.3 审计字段

`tenant_id` / `user_id` / `run_id` / `step_id` / `attempt_id` / `tool_call_id` / `agent_id` / `agent_version` / `workflow_id` / `workflow_version` / `tool_id` / `tool_version` / `delegation_id` / `approval_id` / `authorization_decision_id` / `correlation_id` / `started_at` / `completed_at` / `result_status`

> 🚫 **不得记录完整凭证或不必要的敏感正文。**

## 17.4 Agent 决策审计

**应记录**：模型调用标识 / 使用的模型配置版本 / Prompt 版本 / AgentVersion / 决策类型 / 被选择的 Tool / Tool 调用结果 / 授权决策结果 / 最终执行状态。

> ⚠️ **不要求无条件持久化全部内部推理文本。**
> **应优先保存可审计的结构化决策和执行事实**，并根据数据保留策略处理用户输入、输出和上下文内容。

---

# 18. 故障处理

## 18.1 Tool Adapter 不可用

不可用的 Tool 不得继续执行 / 只允许符合**幂等策略**的安全重试 / 超过重试预算后终止或等待 / 记录 Tool 错误与关联 Attempt。

## 18.2 MCP Server 不可用

- 🚫 不能自动绕过 MCP Adapter。
- 🚫 **不能自动切换到未授权的备用 Server。**
- 🚫 **不能使用其他租户的凭证。**
- ✅ 必须记录连接错误。
- ✅ **如果涉及外部副作用，必须判断结果是否未知。**

## 18.3 Java 授权服务不可用

- 🚫 **不允许默认授权。**
- 🚫 不执行新的受保护 Tool 操作。
- 🚫 不执行新的高风险操作。
- 🚫 **不允许通过 Checkpoint 恢复绕过复核。**
- ✅ 根据执行类型进入 `WAITING` / `FAILED` / 安全暂停。

> ✅ 精确边界见 `ARCH-006` §15.1（Java 整体不可用 vs 仅授权子服务故障）。

## 18.4 Worker 崩溃（8 步）

```text
1. 验证 Lease
2. 检查 Fencing Token
3. 读取最新 Checkpoint
4. 验证原 Manifest
5. 重新检查授权
6. 检查未完成 Tool Call
7. 识别 UNKNOWN 副作用
8. 确认安全后恢复执行
```

## 18.5 模型服务不可用

- ✅ 有明确授权的备用模型**可以**切换。
- 🚫 不允许自动使用未经授权的 Provider。
- 🚫 不允许自动切换到**权限范围更大**的模型配置。
- ✅ 模型配置版本变化必须符合 Manifest 规则。
- ✅ 记录模型调用失败和实际使用的配置版本。

## 18.6 取消与超时

> **取消与超时必须停止后续新操作。**
> **如果外部系统可能已经执行了请求，必须记录结果未知并进行后续核实。**

---

# 19. 安全测试要求

## 19.1 Agent 安全测试（7 项）

Agent 不能调用未绑定 Tool / Agent 不能修改自己的权限 / Agent 不能扩大 Delegation / **Prompt Injection 不能覆盖系统安全策略** / **RAG 结果不能授予新的资源访问权** / Agent 达到调用预算后不能继续调用 / **Agent 不能通过重复调用绕过预算限制**。

## 19.2 Tool 安全测试（9 项）

未注册 Tool 拒绝 / 未发布 Tool Version 拒绝 / 未绑定 Tool 拒绝 / 未授权 Tool 拒绝 / 输入 Schema 不合法拒绝 / **输出超限得到安全处理** / 过期 Delegation 拒绝 / 越权资源访问拒绝 / **凭证不进入 Prompt 或日志**。

## 19.3 MCP 安全测试（7 项）

未认证 MCP Server 拒绝接入 / 未审核 Tool 不允许发布 / **MCP 返回恶意内容不改变授权** / MCP Server 不可用时正确失败 / **MCP 凭证不能跨租户使用** / MCP 返回异常 Schema 时拒绝进入正常执行流程 / **恶意重定向不能绕过网络策略**。

## 19.4 Workflow 安全测试（8 项）

未发布 WorkflowVersion 不允许执行 / 运行过程中不自动切换版本 / 未授权节点不能执行 / **无限循环受到限制** / 并发节点受到预算限制 / **人工等待恢复前重新授权** / Workflow 节点失败符合错误策略 / **节点恢复不会重复产生不可逆副作用**。

## 19.5 沙箱安全测试（7 项）

无法读取宿主机敏感文件 / **无法读取服务凭证** / 无法访问未授权网络 / 无法访问其他租户临时文件 / 无法突破 CPU 和内存限制 / **无法通过路径穿越访问其他目录** / 任务结束后临时资源得到清理。

## 19.6 副作用与恢复测试（7 项）

幂等 Tool 重试结果符合预期 / **非幂等 Tool 不进行盲目重试** / **外部请求超时后正确识别 UNKNOWN** / **Approval 只能消费一次** / Worker 崩溃后不重复执行已确认副作用 / **Fencing Token 能阻止旧 Worker 提交** / **Checkpoint 恢复前重新检查授权**。

## 19.7 测试环境要求

> **Mock 可用于单元测试，但不能代替**：真实沙箱逃逸测试 / 真实 SSRF 探测（需隔离网络）/ 真实 MCP Server 协议异常 / 真实并发 Worker 竞争 / 真实审批 CAS 并发。

---

# 20. 技术实现边界

## 20.1 Java Platform 负责

Agent 定义与版本管理 / **Tool 注册与版本管理** / **Tool 权限策略** / Agent Tool Binding / Workflow 定义与版本管理 / Workflow 发布 / 执行权限治理 / Delegation 签发 / 授权复核 / 高风险审批 / **执行预算策略** / 业务审计与治理。

> 🚫 **Java 不直接运行 Python Agent Runtime。**

## 20.2 Python AI Engine 负责

Agent Runtime / Workflow Runtime / **Tool Dispatcher** / Tool Registry 运行时视图 / Tool Adapter / **MCP Adapter** / **Sandbox Manager** / Execution Manager / Checkpoint / Worker / 执行预算控制 / Tool 执行事实 / 执行事件 / **结果核实与 UNKNOWN 处理**。

> 🚫 **Python 不得自行改变 Java 管理的业务权限和已发布配置。**

## 20.3 React Frontend 负责

Agent 创建与管理界面 / Workflow 设计界面 / Tool 管理界面 / 执行过程展示 / Tool 调用过程展示 / 人工审批交互 / 执行错误与结果展示。

> 🚫 **React 只调用 Java Public API。不得直接调用 Python 内部 Runtime API。**
> ✅ 执行状态和事件展示应通过 Java 提供的受控接口获得。

## 20.4 LangGraph 使用边界 ⭐

**允许用于**：Agent 状态管理 / 节点执行 / 条件路由 / Tool 调用编排 / Checkpoint / 暂停和恢复。

**必须遵循（8 条）**：

1. **LangGraph State 不是公共 API 协议。**
2. **LangGraph 不能成为业务授权权威。**
3. **LangGraph interrupt 不等于业务审批。**
4. **Tool 调用仍然必须经过 Tool Dispatcher。**
5. **Agent 状态不能绕过执行状态机。**
6. **Checkpoint 不得保存永久凭证。**
7. **LangGraph 版本升级不能破坏外部执行契约。**
8. **不能把 LangGraph 内部对象直接暴露给 Java 或 React。**

> ⚠️ 第 7 条最易忽视：LangGraph 是快速迭代的开源库，`StateGraph` 的内部结构、`checkpointer` 序列化格式在不同版本间可能不兼容。**一旦把它的对象写进持久化或 API，升级就会变成迁移工程。**

---

# 21. 架构验收标准（22 + 4 项）

| 编号 | 验收项目 | 通过标准 |
|---|---|---|
| `EXEC-001` | 职责分离 | Agent、Tool、Workflow 职责明确 |
| `EXEC-002` | 统一执行 | 统一 Run、Step、Attempt 生命周期 |
| `EXEC-003` | Agent 授权 | Agent 启动前完成授权验证 |
| `EXEC-004` | **Tool Dispatcher** | **所有 Tool 调用经过统一入口** |
| `EXEC-005` | Tool Binding | 只能调用明确绑定的 Tool |
| `EXEC-006` | Tool Schema | 输入输出均经过 Schema 校验 |
| `EXEC-007` | Tool Version | 已发布版本不可原地修改 |
| `EXEC-008` | **Prompt Injection** | **不可信内容不能扩大权限** |
| `EXEC-009` | MCP 隔离 | MCP 接入经过 Adapter 和策略控制 |
| `EXEC-010` | 网络安全 | **防止 SSRF 与任意网络访问** |
| `EXEC-011` | 沙箱隔离 | 不可信代码在受控环境执行 |
| `EXEC-012` | Workflow 确定性 | 流程定义版本固定 |
| `EXEC-013` | 执行预算 | 模型、Tool、节点和资源均受限制 |
| `EXEC-014` | 高风险审批 | **Java 审批且一次性消费** |
| `EXEC-015` | 副作用安全 | **非幂等操作不盲目重试** |
| `EXEC-016` | **UNKNOWN** | **未知外部结果得到保留和核实** |
| `EXEC-017` | Checkpoint | 不保存永久安全凭证 |
| `EXEC-018` | 恢复授权 | 恢复前重新检查授权 |
| `EXEC-019` | 多租户隔离 | 执行上下文不跨租户共享 |
| `EXEC-020` | Worker 防护 | **Lease、Deadline、Fencing 正确协同** |
| `EXEC-021` | 审计 | 执行过程可追踪 |
| `EXEC-022` | 取消机制 | 取消后不再启动新的受保护操作 |

**本文新增 4 项**：

| 编号 | 验收项目 | 通过标准 |
|---|---|---|
| `EXEC-023` | **不可信输入边界** | **六类输入均不能影响「能做什么」** |
| `EXEC-024` | **SSRF 八项检查** | **最终连接时用解析后 IP 判定** |
| `EXEC-025` | **沙箱凭证维度** | **宿主机凭证不可达（含 env / 挂载点 / socket）** |
| `EXEC-026` | **租户级并发预算** | **单租户不可耗尽系统并发** |

---

# 22. 待决技术事项（15 + 2 项）

| 编号 | 待决事项 | 后续需要明确 |
|---|---|---|
| `EXEC-DEC-001` | Agent Runtime | LangGraph 版本、运行模式与扩展方式 |
| `EXEC-DEC-002` | Workflow Runtime | 自研执行器与框架组合方式 |
| `EXEC-DEC-003` | Tool Registry | 运行时配置加载与版本缓存策略 |
| `EXEC-DEC-004` | MCP Transport | 支持的传输方式和认证方案 |
| `EXEC-DEC-005` | MCP 隔离 | 外部 MCP Server 的运行与网络隔离方式 |
| `EXEC-DEC-006` | **Sandbox** | **容器、gVisor、Firecracker 等方案选型** |
| `EXEC-DEC-007` | Network Policy | 域名、IP、端口和出口控制实现 |
| `EXEC-DEC-008` | Tool 风险分级 | 风险模型与审批触发规则 |
| `EXEC-DEC-009` | 幂等协议 | 外部业务 Tool 的幂等键标准 |
| `EXEC-DEC-010` | **UNKNOWN 核实** | **外部操作结果查询与人工处理机制** |
| `EXEC-DEC-011` | Checkpoint | 存储结构、版本与清理策略 |
| `EXEC-DEC-012` | 执行预算 | 租户、Run、节点和 Tool 的预算模型 |
| `EXEC-DEC-013` | 并行执行 | Worker 与节点并发控制 |
| `EXEC-DEC-014` | **Tool 发布安全** | **Tool 代码审核、签名与供应链安全** |
| `EXEC-DEC-015` | 执行事件 | Agent、Tool、Workflow 事件契约 |

**本文新增 2 项**：

| 编号 | 事项 | 说明 |
|---|---|---|
| `EXEC-DEC-016` | **Workflow 11 型节点协议** | **`AGENT`/`PARALLEL`/`MERGE`/`HUMAN_APPROVAL`/`TRANSFORM` 五型各自的协议 + 预算尚未定义**（`DEC-TECH-001` 强制要求） |
| `EXEC-DEC-017` | **Tool 风险等级与 `AUTH-SPEC-001` 的映射表** | 本文 §6.4 给出补充定义，需正式登记入 `AUTH-SPEC-001` |

---

# 23. 下游文档依赖

| 编号 | 文档 | 需要落实的内容 |
|---|---|---|
| ARCH-009 | **文件与对象存储架构** | 文件 Tool 的存储实现、临时文件、访问凭证 |
| ARCH-010 | **可观测性与故障恢复架构** | 执行链路追踪、模型调用、Tool 调用与审计可观测性 |
| ARCH-011 | **配置版本与运行 Manifest 架构** | **AgentVersion / WorkflowVersion / Tool Version 的 Manifest 字段** |
| ARCH-012 | 部署拓扑与容量架构 | Worker、Sandbox、MCP Adapter 的部署与运维 |
| `数据字典` | — | Agent、Tool、Workflow、Run、Step、Attempt 等实体 |
| Python 数据库设计 | — | 执行状态、Checkpoint、Tool Attempt、Workflow Node |
| Java 数据库设计 | — | Tool Binding、AgentVersion、WorkflowVersion、Approval |
| `API契约` | — | Agent 执行、Workflow 执行、Tool 调用、审批接口 |
| 事件契约 | — | Run、Tool、Workflow 事件 |
| 安全测试规范 | — | Prompt Injection、MCP、SSRF、沙箱和副作用测试 |
| 实施任务清单 | — | Runtime、Dispatcher、Adapter、Sandbox 和执行治理 |

---

# 24. 与既有文档的真源对照

| 内容 | **唯一真源** | 本文角色 |
|---|---|---|
| **Tool 风险等级** | **`AUTH-SPEC-001` §10.1** | 摘要 + 补充 Tool 语义（§6.4） |
| 动作命名 | `AUTH-SPEC-001` §14/§15.2 | 引用 |
| 审批票据字段 | `AUTH-SPEC-001` §10.3 + `ADR-207` | 摘要（§9.3） |
| 审批状态机 | `ADR-207` | 引用 |
| **Workflow 11 型节点** | **`DEC-TECH-001` §3.6** | 引用（§8.1） |
| Workflow 需求 | `PRD-08` | 引用 |
| **Workflow Node 状态** | **`PRD-08` WF-REQ-082** | 引用（§8.5） |
| Tool 需求 | `PRD-07` | 引用 |
| Agent 需求 | `PRD-06` | 引用 |
| **Agent Run / Agent Tool 状态** | **`Agent工具与记忆设计` §2** | 引用（§6.5） |
| **18 个状态机总表** | **`SPEC-STATE-001`** | 引用 |
| RAG ACL 过滤 | `ADR-210` | 引用 |
| Workflow 引擎 | `ADR-211` | 引用 |
| 八道校验链 | `ARCH-006` §2.3 | 引用 |
| Delegation 字段 | `ADR-206` §8.1 | 引用 |
| 数据分类与加密 | `ARCH-007` §7/§8 | 引用 |
| **不可信输入边界（六类）** | **本文 §4.5（首定义）** | **本文即真源** |
| **Tool Dispatcher 14 步流水线** | **本文 §6.1（首定义）** | **本文即真源** |
| **沙箱安全维度矩阵** | **本文 §10.3（首定义）** | **本文即真源** |
| **SSRF 八项检查顺序** | **本文 §11.2（首定义）** | **本文即真源** |

> ⚠️ **本文仅四处为首定义**。其余全部为摘要与引用。

---

# 25. V2.1 修正的 5 处真源冲突 ⭐ **必读**

## 25.1 Tool 风险分级：`R0-R4` vs `LOW/CRITICAL`

| 来源 | 分级 |
|---|---|
| **`AUTH-SPEC-001` §10.1（真源）** | **`LOW` / `MEDIUM` / `HIGH` / `CRITICAL`** |
| 用户稿 §6.4 | `R0` / `R1` / `R2` / `R3` / `R4` |

**后果**：

1. **`AUTH-SPEC-001` 的 124 个动作全部按 `LOW/MEDIUM/HIGH/CRITICAL` 标注**。引入 `R0-R4` 会导致 **Tool 风险等级与动作风险等级是两套刻度**，无法换算。
2. `sys_permission.action` 注册表、审批策略、审计分级全部依赖 `LOW~CRITICAL`。
3. **`R3`「可产生业务副作用」vs `AUTH-SPEC-001` 的 `HIGH`「按发布策略」——语义重叠但不同名。**

**处理**：✅ **以 `AUTH-SPEC-001` 为准**（§6.4）。本文补充 Tool 侧的四档含义（纯计算→`LOW`、只读→`MEDIUM`、有副作用→`HIGH`、不可逆→`CRITICAL`），但**不引入新分级**。

## 25.2 Workflow 节点类型：11 型 vs 混入执行策略

| 来源 | 内容 |
|---|---|
| **`DEC-TECH-001` §3.6（真源）** | **`START`/`END`/`LLM`/`RAG`/`TOOL`/`CONDITION`/`AGENT`/`PARALLEL`/`MERGE`/`HUMAN_APPROVAL`/`TRANSFORM`**（11 型） |
| 用户稿 §8.1 | 上述 11 型 **+ `Wait` / `Retry` / `Error Handler`** |

**问题**：`Wait` / `Retry` / `Error Handler` **不是节点类型**，而是节点的**执行策略属性**（超时/重试/错误处理策略）。

**后果**：若当作节点类型，会出现「一个节点既是 `RETRY` 又是 `TOOL`」的建模冲突；且 `DEC-TECH-001` 的 11 型裁定会失效。

**处理**：✅ **以 `DEC-TECH-001` 为准**（§8.1）。

## 25.3 Workflow Node 状态：多出 `READY`

| 来源 | 状态集 |
|---|---|
| **`PRD-08` WF-REQ-082（真源）** | `PENDING`/`RUNNING`/`SUCCESS`/`FAILED`/`SKIPPED`/`UNKNOWN`/`CANCELED`/`TIMEOUT`（8 态） |
| 用户稿 §8.5 | 上述 8 态 **+ `READY`**（9 态） |

**问题**：`READY` 与 `PENDING` 语义重叠（都是「尚未开始」），但差别模糊。

**处理**：✅ **以 `PRD-08` 为准**（§8.5）。若确需区分「依赖已满足待调度」与「依赖未满足」，应在 `PRD-08` 登记后再加，**不在架构文档独创**。

## 25.4 Tool 执行结果：混入 `REJECTED` / `TIMEOUT`

| 来源 | 状态集 |
|---|---|
| **`SPEC-STATE-001`（真源）** | **Agent Tool 6 态**：`CREATED`/`RUNNING`/`SUCCESS`/`FAILED`/`UNKNOWN`/`CANCELED` |
| 用户稿 §6.5 | `SUCCESS`/`FAILED`/**`REJECTED`**/**`TIMEOUT`**/`CANCELED`/`UNKNOWN` |

**问题**：

- **`REJECTED` 是授权判定结果**（`ARCH-006` §6.4 的 6 种复核结果之一），不是 Tool 执行状态。Tool 被拒绝时应是 `FAILED` + `reason_code=AUTHORIZATION_DENIED`。
- **`TIMEOUT` 应归入 `FAILED`** 的 `reason_code`，或由调用方的超时约束表达。把它作为独立状态会导致「超时后结果未知」与「确认失败」无法区分——**而这两者处理方式完全相反**（前者禁重试，后者可重试）。

**处理**：✅ **以 `SPEC-STATE-001` 为准**（§6.5）。

## 25.5 审批绑定字段：缺 `manifest_hash` / `nonce`

| 来源 | 字段 |
|---|---|
| **`AUTH-SPEC-001` §10.3 + `Agent工具与记忆设计` L33（真源）** | `tenant`/`user`/`run`/`toolVersion`/`action`/**`manifestHash`**/**`payloadHash`**/expiry/**`nonce`** |
| 用户稿 §9.3 | `tenant_id`/`user_id`/`run_id`/`Tool ID`/`Tool Version`/`Action`/`Resource`/参数摘要/`Approval ID`/有效期 |

**问题**：

- **缺 `manifest_hash`** → Manifest 变了（换了 Tool 版本或 Prompt 版本），原审批仍可复用 → **配置替换攻击**。
- **缺 `nonce`** → **无法防重放**。
- `Resource` 单字段 → 无法表达多资源授权。

**处理**：✅ **以 `AUTH-SPEC-001` + `Agent工具与记忆设计` 为准**（§9.3）。

---

# 26. 文档结论

## 26.1 核心结论（16 条）

1. **Agent 负责动态决策，但不拥有授权权威。**
2. **Workflow 负责确定性流程编排。**
3. **Tool 负责执行明确、受控的能力。**
4. **所有 Tool 调用必须经过统一 Tool Dispatcher。**
5. Tool 的执行权限由**当前用户授权、AgentVersion 绑定、Tool Policy 和资源范围共同约束**。
6. **已发布的 AgentVersion、WorkflowVersion 和 Tool Version 不允许原地修改。**
7. **MCP Server 属于外部能力提供方，不属于可信授权中心。**
8. **不可信代码必须在受控沙箱中执行。**
9. **网络访问必须受到 SSRF 和出口策略约束。**
10. **高风险操作必须经过 Java Platform 真实审批。**
11. **外部副作用必须具有明确的幂等和结果确认策略。**
12. **`UNKNOWN` 不得被自动当作 `FAILED`。**
13. **Checkpoint 不能保存永久凭证。**
14. **执行恢复前必须重新验证授权。**
15. **Worker 必须通过 `Lease`、`Deadline` 和 `Fencing` 保护执行一致性。**
16. **所有关键执行事实必须可追踪、可审计。**

## 26.2 最终架构原则

> **Agent 可以自主决策，但不能自主授权；**
> **Workflow 可以编排流程，但不能绕过安全策略；**
> **Tool 可以执行操作，但必须受到权限、资源、网络、预算和审批的共同约束。**

## 26.3 当前实现状态

依据 `现状与迁移.md` 与 `DEC-TECH-001`：

- ❌ **Tool Dispatcher 未实现。**
- ❌ **Tool Registry / Binding 未实现。**
- ❌ **Sandbox 未建立**（`EXEC-DEC-006` 未决）。
- ❌ **MCP Adapter 未实现。**
- ❌ **Workflow 11 型节点中 5 个扩展型协议未定义**（`EXEC-DEC-016`）。
- ❌ **审批一次性消费未实现。**
- ❌ **SSRF 防护未实现。**
- ❌ **`UNKNOWN` 核实流程未实现。**
- ⚠️ **现有 `python-ai/src/ai_platform` 是原型目录**，目标工程为 `backend-python/src/ai_engine`。

> **本文定义目标架构，不代表 Agent Runtime、Workflow Runtime、MCP、Sandbox 或 Tool 安全能力已经实现。**

---

# 27. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0**（用户稿） | 2026-12-14 | 建立 Agent/Tool/Workflow 安全执行架构；10 条原则；职责边界；执行中心 14 模块；Agent 前置 12 项检查；Tool Registry；Dispatcher；MCP 接入；Workflow；审批；沙箱；SSRF；幂等与 UNKNOWN；Checkpoint；预算；多租户；事件审计；故障；测试；实现边界；22 项验收；15 项待决 | 用户稿 |
| **V2.1** | **2026-12-14** | 建档并修正 5 处真源冲突：**§25.1 Tool 风险分级（`R0-R4`→`LOW~CRITICAL`）**、**§25.2 节点类型（剔除 `Wait`/`Retry`/`ErrorHandler`）**、**§25.3 Node 状态（剔除 `READY`）**、**§25.4 Tool 结果（剔除 `REJECTED`/`TIMEOUT`）**、**§25.5 审批字段（补 `manifest_hash`/`nonce`）**；**新增四处首定义**：§4.5 不可信输入边界六类、§6.1 Dispatcher 14 步流水线、§10.3 沙箱安全维度矩阵、§11.2 SSRF 八项检查顺序；新增 `EXEC-023~026` 验收项与 `EXEC-DEC-016/017`；**登记 ARCH 编号二次顺延（`DEP-ARCH-026`）** | **DRAFT** |

---

**文档状态：V2.1-DRAFT。本文档定义的是目标架构，不代表相关安全能力已经实现。待决技术事项必须通过正式决策记录确认后，才能成为实施基线。**