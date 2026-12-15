# ARCH-003：Python AI Engine 详细架构设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-003** |
| 文档版本 | **V2.2-DRAFT** |
| 上层架构 | **ARCH-001《系统总体架构设计》** |
| 关联架构 | **ARCH-002《Java Platform 详细架构设计》**、**ARCH-005《双后端通信与事件架构》** |
| 架构基线 | V2.0-DUAL |
| 目标 Python | **3.12+** |
| Web / 验证 / ORM / 迁移 | FastAPI / Pydantic 2.x / SQLAlchemy 2.x / Alembic |
| Agent 框架 | LangGraph |
| 数据库 | 独立 PostgreSQL `ai_engine_db`（+ pgvector） |
| 文档状态 | 设计草案，待架构评审 |
| 建立日期 | 2026-12-14 |
| 前身 | V2.0 版本文档（约 3.7KB / 45 行），按 `文档索引` #12 计划升级并改名至此 |

> ### 三个不可改变的原则
>
> 1. **Python 是 AI 执行中心，不是第二个平台管理中心。** 用户、租户、RBAC、Provider 配置、发布、审批和唯一账本仍归 Java。
> 2. **Agent、Workflow、RAG、Tool、Memory 是不同的执行能力。** **不能全部塞进一个 LangGraph Agent。**
> 3. **执行事实必须持久化、可恢复、可审计。** 不能把内存状态、LangGraph State 或 MQ 消息当成唯一真源。

> ### ⚠️ 两处需按既有裁定修正（用户稿 vs 已裁定）
>
> | 项 | 用户稿 | 已裁定 | 处理 |
> |---|---|---|---|
> | **Execution 状态集** | 9 态（含 `WAITING`、`TIMEOUT`，**无** `CANCEL_REQUESTED`） | `ADR-208` §5.2 **9 态**（含 `CANCEL_REQUESTED`，**无** `WAITING`/`TIMEOUT`） | **按 `ADR-208`**（见 §24.1） |
> | **Checkpoint 字段** | 含 `pending_operation`、`remaining_budget` | `数据字典` `engine_checkpoint`：`execution_id/checkpoint_seq/graph_version/next_action/state_json` | **按数据字典**（见 §24.2） |

> ⚠️ 现有 `python-ai/src/ai_platform` 是**原型目录**，目标工程为 `backend-python/src/ai_engine`。**本文描述目标架构，不代表已经迁移或实现。**

---

## 1. 设计目标

### 1.1 设计目的

定义 Python AI Engine 的**内部工程结构、执行模块、运行时架构、持久化模型、Worker 调度、AI 能力接口、异常恢复和安全边界**。

> **Python AI Engine 是平台的 AI 执行中心。** 它负责将 Java Platform 发布的配置和授权上下文转换为真实的 AI 执行过程，并持久化执行事实。

**主要目标（11 项）**：统一模型网关 / 可恢复 Document Pipeline / 安全 Embedding·Retrieval·RAG / 持久化 Agent Runtime / 受控 Tool·MCP Runtime / 确定性 Workflow Runtime / Conversation Context·Memory Runtime / Evaluation Runtime / 持久化 Execution·Step·Checkpoint·Event / 逐次 Provider Attempt Usage 事实 / 跨服务命令消费与事件投递。

### 1.2 核心职责边界

| 能力 | Java Platform | Python AI Engine |
|---|---|---|
| 用户身份 | **唯一身份权威** | 验证可信执行上下文 |
| 租户 | 租户管理和状态 | 执行时核验 |
| RBAC / ACL | **权限策略和授权决策** | 获取当前授权并执行强制检查 |
| Provider | 配置、Key、能力、版本 | 协议适配和实际调用 |
| Model | 模型定义、版本、路由策略 | 候选模型选择和实际执行 |
| Prompt | 模板、变量、版本、发布 | 渲染和执行 |
| KB / Document | 元数据、ACL、生命周期 | 解析、切片、索引和检索 |
| Agent | 定义、绑定、版本、发布 | LangGraph 执行 |
| Tool / MCP | 注册、审核、版本、审批 | 工具发现和执行 |
| Workflow | 定义、布局、版本、发布 | 图验证和节点执行 |
| Conversation | 会话元数据、访问权限 | Message、Context 和 Memory 执行 |
| Task / Run | 创建、控制意图、状态投影 | **Worker 租约、Attempt、Checkpoint、执行终态** |
| Evaluation | 数据集元数据和任务管理 | 实际评估执行 |
| Usage | **唯一账本**、计价和结算 | **逐 Attempt 原始 Usage 事实** |
| Audit | 平台审计策略 | 脱敏执行事件和 Trace |

> **核心规则：Java 管理配置与治理，Python 管理执行事实。**
> **Python 不得创建第二套用户管理、配置发布、审批、账本和平台权限系统。**

### 1.3 架构模式

**模块化单体 + 分层架构 + Ports and Adapters + 异步 Worker。**

**首期不把每一个 AI 能力拆成独立微服务。** 建议按运行负载拆分进程：

| 进程 | 职责 |
|---|---|
| API Server | 处理内部请求和执行入口 |
| Worker | 处理耗时 AI 任务 |
| **Outbox Relay** | 发送执行结果和 Usage 事件（见 ARCH-005 §3.1 归属） |
| Scheduler | 租约过期、超时和恢复扫描 |
| 可选 Evaluation Worker | 隔离评估负载 |

> **这些进程共享业务模块和数据库访问层，但不能各自维护不同的业务规则。**

---

## 2. 技术架构

### 2.1 技术选型

| 技术 | 用途 |
|---|---|
| Python 3.12+ | 运行环境 |
| FastAPI | 内部 HTTP API |
| Pydantic 2.x | DTO、Schema 和配置验证 |
| SQLAlchemy 2.x | ORM 和数据库访问 |
| Alembic | 数据库版本迁移 |
| PostgreSQL | 执行事实持久化 |
| pgvector | 向量存储与检索 |
| LangGraph | Agent 状态图和恢复编排 |
| HTTPX | 异步 HTTP Client |
| Redis | 缓存、通知和短期协调 |
| RocketMQ | 跨服务消息 |
| OpenTelemetry | Trace |
| structlog / 标准结构化日志 | 日志 |
| pytest | 自动化测试 |
| Ruff | Lint 和格式检查 |
| Mypy | 静态类型检查 |
| uv | Python 依赖管理 |

**技术选型约束**：

1. **所有模型 SDK 必须封装在 Model Adapter 中。**
2. **业务模块不得直接依赖具体 Provider SDK。**
3. **LangGraph 只用于 Agent 执行编排，不负责平台权限和业务发布。**
4. **SQLAlchemy 只连接 `ai_engine_db`。**
5. PostgreSQL 正式迁移使用 Alembic。
6. **不允许通过 `Base.metadata.create_all()` 代替生产迁移。**
7. **SQLite 测试不能证明 PostgreSQL、pgvector 和多租户隔离正确。**
8. 具体依赖版本和兼容矩阵以**实际锁定文件和集成测试**为准。

### 2.2 目标工程目录

```text
backend-python/
├── pyproject.toml / uv.lock / alembic.ini
├── alembic/{env.py, versions/}
├── src/ai_engine/
│   ├── main.py / config.py
│   ├── api/{internal, health, dependencies, middleware}/
│   ├── application/
│   │   └── {execution, document, embedding, retrieval, rag,
│   │        model, prompt, agent, tool, workflow, memory, evaluation}/
│   ├── domain/
│   │   └── {execution, document, generation, model, agent,
│   │        tool, workflow, memory, usage}/
│   ├── infrastructure/
│   │   └── {persistence, messaging, model_adapters, embeddings,
│   │        vector_store, object_storage, security,
│   │        observability, external_clients}/
│   └── worker/{runtime, handlers, scheduler, relay, health}/
├── tests/{unit, integration, contract, security, recovery, evaluation}/
└── scripts/{dev.py, check_architecture.py}
```

**说明**：

- **当前 `python-ai` 原型不应通过改名直接宣称成为目标工程。**
- **迁移必须按模块、数据和测试逐步进行。**
- **`domain` 不依赖 FastAPI、SQLAlchemy 和具体 Provider SDK。**
- `application` 负责用例编排；`infrastructure` 负责外部技术适配；`worker` 负责执行任务，**不重复实现业务规则**。

> 与 `02-系统架构/模块划分.md` 的目标结构一致。

### 2.3 进程架构

```text
Java Platform ──► FastAPI Internal API ──┐
      │                                   │
      └──► RocketMQ ──► Execution Worker ─┤
                                          ▼
                              ┌───────────────────────┐
                              │ Application Services  │
                              │        Domain         │
                              │    Infrastructure     │
                              └───────────┬───────────┘
                                          │
        ┌─────────────┬───────────────────┼──────────────┐
        ▼             ▼                   ▼              ▼
   ai_engine_db   Redis            Object Storage   Provider
        ▲
        ├── Outbox Relay ──► RocketMQ ──► Java Projection
        └── Recovery Scheduler
```

> **API 和 Worker 可以独立扩缩容。**
> **模型调用和文档处理不能占用 API 请求线程完成长时间执行。**

---

## 3. 内部模块划分

### 3.1 模块总览

| 模块 | 主要能力 | 输入真源 |
|---|---|---|
| **Execution** | 执行实例、事件、Checkpoint、恢复 | Java Manifest 和执行命令 |
| Model | Chat、Embedding、Rerank、路由执行 | Java 模型与路由版本 |
| Prompt | 渲染、变量和上下文预算 | Java Prompt Version |
| Document | 扫描、解析、清洗、切片 | Java Document Version |
| Embedding | 向量生成和索引构建 | 固定 Embedding Profile |
| Retrieval | 权限过滤、ANN、召回 | 当前授权和有效 Generation |
| RAG | 检索、重排、Context、引用核验 | Query、Manifest 和授权 |
| Agent | LangGraph 执行循环 | Java Agent Manifest |
| Tool | Schema、授权核验、执行 Adapter | Java Tool Version 和审批结果 |
| Workflow | 图验证、节点执行、分支和恢复 | Java Workflow Version |
| Memory | Context、摘要、长期记忆 | Java Conversation 权限 |
| Evaluation | 模型、RAG、Agent 评估 | Java Dataset 和 Evaluation Task |

### 3.2 模块协作原则

**通过公开 Application API 或 Domain Port 协作**：

- Agent 调用 `ModelGateway`，**不直接调用 OpenAI SDK**。
- Agent 调用 `RetrievalService`，**不自行编写向量 SQL**。
- Workflow 调用 `ToolRuntime`，**不重复实现工具权限**。
- Document Pipeline 调用 `EmbeddingService`，**不直接管理模型 Key**。
- Evaluation 调用 ModelGateway、Retrieval 和 Agent 的公开能力。
- **所有模块通过 Execution Service 获取运行上下文。**

**禁止**：

- 模块直接修改其他模块的 Repository。
- 模块读取其他模块的私有数据库表。
- **Agent 内部再次实现 Tool Runtime。**
- **RAG 直接依赖 LangGraph State。**
- **Workflow 通过 Agent 模拟所有节点。**
- **Memory 直接使用用户传入的 `tenantId` 决定隔离范围。**

---

## 4. API Server 架构

### 4.1 API 定位

> **Python API 是内部执行入口，不是面向浏览器的公共业务 API。**
> **React 不允许直接访问 Python 内部 API。**
> Java 负责调用 Python 内部 API，或通过 MQ 提交异步命令。

### 4.2 内部接口分类

| 类别 | 示例 | 作用 |
|---|---|---|
| Execution | 创建或查询执行实例 | 执行入口与状态 |
| Validation | Agent / Workflow Validate | **无副作用**执行校验 |
| Document | 文档处理入口 | 解析和索引 |
| Generation | 索引 Generation 管理 | 构建状态和核验 |
| Tool | 受控 Tool 执行 | 授权后的执行 |
| Debug | 受权调试查询 | 检索、Trace 和阶段耗时 |
| Health | Liveness / Readiness | 服务健康 |

> 实际路径由后续 `API契约` 统一定义。已存在：`/internal/v1/executions`、`/definitions/validate`、`/retrievals`、`/reconciliation`、`/runtime-events`。

### 4.3 请求处理流程（8 步）

```text
1. 验证服务身份
2. 验证 Delegation 签名及受众
3. 检查有效期和执行绑定
4. 校验 runId / tenantId / manifestHash
5. 检查当前资源授权
6. 校验请求 Schema
7. 进入 Application
8. 对有副作用的操作进行持久化和幂等处理
```

> **健康探针可以使用独立的最小权限入口，但不能借此公开调试数据、用户正文或秘密。**

### 4.4 API 超时规则

**适合同步**：Manifest 格式验证 / 基础配置校验 / 执行入口受理 / 短期状态查询。

**必须异步化**：文档解析 / 大批量 Embedding / 长时间 Agent / Workflow / Evaluation / 大批量删除。

> **异步操作返回稳定的执行标识，不等待整个 AI 执行完成。**

---

## 5. Execution Runtime

### 5.1 设计目标

所有耗时任务必须具备统一的：`Execution ID` / `Tenant ID` / `Run ID` / `Manifest Hash` / `Attempt` / `Worker Lease` / `Fencing Token` / `Deadline` / `Event Sequence` / `Checkpoint` / **执行终态**。

> **不能让 Agent、Workflow、Document 和 Evaluation 各自建立一套互不兼容的任务持久化机制。**

### 5.2 执行模型

```text
Java Command → Inbox → Execution Intent → Worker Claim
→ Lease + Fencing Token → Task Handler
  ├── Step
  ├── Checkpoint
  ├── Event
  └── Usage Fact
→ Outbox → RocketMQ → Java Projection
```

### 5.3 Execution 类型

`AGENT_RUN` / `WORKFLOW_RUN` / `DOCUMENT_PROCESSING` / `INDEX_BUILD` / `INDEX_DELETE` / `EVALUATION_RUN`

> **不同 Execution Type 使用不同 Handler。**
> **Handler 负责具体业务执行，Execution Runtime 负责统一生命周期和可靠性。**

### 5.4 执行状态 ✅ **按 `ADR-208` §5.2 的 9 态**

| 状态 | 含义 |
|---|---|
| `CREATED` | Execution 已创建 |
| `QUEUED` | 等待 Worker |
| `RUNNING` | Worker 正在执行 |
| **`WAITING_APPROVAL`** | **等待审批**（唯一合法等待态） |
| **`SUCCESS`** | 执行成功 |
| `FAILED` | 执行失败 |
| **`CANCEL_REQUESTED`** | **收到取消请求**（≠ 已取消） |
| `CANCELED` | 执行已取消 |
| `UNKNOWN` | 执行结果无法确定 |

**约束**：

- **Java 的 Task 状态是管理投影，不是 Python 执行事实的替代品。**
- **Java 收到取消请求只能先记录取消意图。**
- **Python 确认后才上报 `CANCELED`。**
- **`UNKNOWN` 不能被自动转换为 `FAILED` 后重新执行。**
- 具体状态转换必须在执行状态机设计中逐项定义。

> ⚠️ 用户稿的 `WAITING`（泛化等待）与 `TIMEOUT` 未采用，理由见 §24.1。

### 5.5 Worker Claim

**执行记录至少具备**（对齐 `数据字典` `engine_execution`）：

```text
execution_id / tenant_id / run_id / execution_type / status
/ lease_owner / lease_until / fencing_token / attempt_no
/ deadline_at / manifest_hash / heartbeat_at / created_at / updated_at
```

> ✅ `数据字典` L60 已有：`run_id/user_id/type/config_version/manifest_json/hash/status/deadline/attempt_no/lease_owner/lease_until/fencing_token`。**本文的 `heartbeat_at` 为新增建议**（见 §24.3）。

**领取规则**：

```text
1. Worker 选择符合条件的执行记录
2. 使用数据库时间和原子条件更新进行 Claim
3. fencing_token 单调递增
4. 记录 lease_owner 和 lease_until
5. 定期续租
6. 提交执行结果时再次检查租约和 fencing_token
```

> **旧 Worker 恢复后不能使用过期 token 覆盖新 Worker 的状态。**
> **租约过期不代表外部 HTTP 副作用一定停止**，因此仍需要 Tool 幂等和 `UNKNOWN` 机制。

### 5.6 Deadline

**执行 Deadline 是整个运行的绝对时间限制**，必须跨越：消息等待 / Worker Claim / 模型调用 / Tool 调用 / 审批等待 / 重试 / Checkpoint 恢复。

> **不能因为重新进入 Worker 或重新投递 MQ 消息而重置 Deadline。**

| 概念 | 判据 |
|---|---|
| **Worker Lease** | Worker 是否仍拥有执行权 |
| **Execution Deadline** | 整个执行是否仍有时间预算 |

> **两者不同，不可混用。**

### 5.7 Checkpoint ✅ **按 `数据字典` `engine_checkpoint` 实际字段**

**现有字段**：`execution_id / checkpoint_seq / graph_version / next_action / state_json`（UK `tenant,execution,seq`）

**Checkpoint 不允许包含**：

- **原始 API Key**
- **完整 Secret Lease**
- **永久用户 Token**
- **可重复使用的审批秘密**
- **不受控的任意 Python 对象序列化内容**

**恢复时**：

```text
1. 验证执行归属
2. 验证 Manifest Hash
3. 验证 Checkpoint Schema Version
4. 重新检查当前授权
5. 恢复尚未完成的步骤
6. 复用已成功且可证明结果的步骤
7. 对 UNKNOWN 副作用进入核验流程
```

> ⚠️ 用户稿的 `pending_operation` / `remaining_budget` 字段当前**不在数据字典中**，见 §24.2。

### 5.8 Event Sequence

**事件至少包含**（对齐 `数据字典` `engine_event`）：`event_id / tenant_id / run_id / execution_id / event_seq / event_type / schema_version / occurred_at / trace_id / payload`

**要求**：

- 同一执行实例内 `event_seq` 唯一。
- **事件持久化后才能对外发送。**
- 重复发送不能重复产生业务效果。
- **乱序事件不能覆盖更新的状态投影。**
- **SSE 断开不能取消执行。**
- 事件续传使用 `Last-Event-ID` 或等效游标。

> ✅ `数据字典` L77：`engine_event` = `execution_id/event_seq/type/payload_redacted/expires_at`，**「事务分配游标，SSE 先落库」**。

---

## 6. Model Gateway

### 6.1 职责

Python **所有模型调用**的统一入口：Chat Completion / Chat Streaming / Embedding / Rerank / Structured Output / Native Tool Calling / Provider Adapter / 模型路由执行 / 并发和超时 / **逐 Attempt Usage**。

> **业务模块不允许直接调用 Provider SDK。**

### 6.2 统一接口（Port）

```python
class ChatPort:
    async def complete(self, request, context): ...
    async def stream(self, request, context): ...

class EmbeddingPort:
    async def embed(self, request, context): ...

class RerankPort:
    async def rank(self, request, context): ...
```

**统一请求必须关联**：`tenantId` / `runId` / `callId` / `attemptNo` / `modelVersionId` / `manifestHash` / `deadline` / `traceId`。

### 6.3 Provider Adapter 结构

```text
ModelGateway
├── ModelRouter
├── ChatPort
│   ├── OpenAICompatibleAdapter
│   └── AnthropicAdapter
├── EmbeddingPort
│   └── EmbeddingAdapter
└── RerankPort
    └── RerankAdapter
```

**Adapter 负责**：协议转换 / 参数映射 / 错误分类 / Streaming 转换 / Tool Call 解析 / **Usage 解析** / **Provider Request ID 提取**。

> **业务层不得依赖供应商原生响应对象。**

### 6.4 模型路由

**Java 管理路由策略和约束版本；Python 执行符合条件的候选选择。**

**强制约束**：模型能力 / 租户授权 / Provider 状态 / 数据驻留要求 / 价格上限 / 运行预算 / Model Version / 当前秘密租约。

> **健康状态、负载均衡和有限降级只能在符合上述约束的候选中执行。**
> **不得因主模型失败就切换到未经 Manifest 授权的模型。**

### 6.4.1 候选集收敛（降级的前提）

降级**只能在候选集内部发生**。候选集由以下 8 项约束**逐层过滤**得到，顺序不可调换：

| 序 | 过滤条件 | 来源 | 不过滤的后果 |
|---|---|---|---|
| 1 | **Model Version 在 Manifest 冻结范围内** | Manifest（`ARCH-013` 决策 4） | 运行不可复现 |
| 2 | **模型能力匹配**（chat/embed/rerank/结构化/tool call/上下文长度） | `ai_model_version.capabilities_json` | 调用必然失败 |
| 3 | **租户已授权使用该模型版本** | `AUTH-SPEC-001` + `ai_model_version` | 越权使用模型 |
| 4 | **数据驻留要求满足** | 租户策略 | 合规违规 |
| 5 | **价格上限**（单次/累计） | 预算策略版本 | 成本失控 |
| 6 | **运行预算仍有余额** | Manifest `execution` 预算 | 超预算继续扣费 |
| 7 | **Provider 状态健康** | `ARCH-009` 健康指标 | 必然超时 |
| 8 | **当前秘密租约有效** | `API契约` §4 secret-leases | 无法鉴权 |

**过滤后候选集为空 → 直接失败（`UPSTREAM_UNAVAILABLE`），不做任何降级。**

### 6.4.2 允许的降级决策矩阵

> **这是本节核心**：明确「什么情况下允许切换到什么」，以及「什么情况必须失败」。
> **降级不是重试**——降级换目标，重试换时机。两者不可混淆。

| # | 触发场景 | 允许动作 | 硬约束 | 不得做 |
|---|---|---|---|---|
| **D1** | 主模型 **429 限流** | 切同 Provider 内**同能力**的备用 Model Version | 备用版本必须在候选集内；受价格上限约束 | ❌ 无限重试同一模型 |
| **D2** | 主模型 **5xx / 连接失败** | 切候选集内其他 Provider 的等价模型 | 数据驻留要求仍须满足 | ❌ 切到未冻结的模型 |
| **D3** | 主模型 **超时** | 在 **Deadline 剩余时间**允许时切备用模型 | 新模型预估耗时 < Deadline 剩余 | ❌ 在 Deadline 不足时切换（必然二次超时） |
| **D4** | **上下文超长**（超主模型窗口） | 切候选集内**更大窗口**的模型 | 需该模型已在 Manifest 冻结范围 | ❌ 截断用户输入冒充成功 |
| **D5** | **能力不满足**（如需要 tool call 但主模型不支持） | 切候选集内具备该能力的模型 | 能力差异必须在 Manifest 冻结时已声明 | ❌ 运行时才发现能力缺失 |
| **D6** | **Provider 整体不可用** | 切其他 Provider | 必须仍满足数据驻留 | ❌ 跨数据驻留区域切换 |
| **D7** | **价格上限即将触达** | 切**更便宜**的等价模型，或直接失败 | 更便宜模型须在候选集内 | ❌ 自动放宽价格上限 |
| **D8** | **备用模型也失败** | **直接失败**，不继续链式降级 | 记录每个 Attempt | ❌ 无限链式降级 |

### 6.4.3 必须失败的场景（禁止降级）

| 场景 | 必须行为 | 理由 |
|---|---|---|
| 候选集为空 | `UPSTREAM_UNAVAILABLE` | 无合法目标 |
| **认证失败（401/403）** | 失败，**不降级** | 凭据问题，换模型无效 |
| **参数 Schema 错误（400）** | 失败，**不降级** | 请求本身错误，换模型同样错 |
| **内容安全拒绝** | 失败，**不降级到更宽松的模型** | 降级会绕过安全策略 |
| **数据驻留要求无法满足** | 失败 | 合规红线 |
| **超出运行预算** | `RUN_BUDGET_EXCEEDED` (429) | 预算红线 |
| **Deadline 已过期** | 失败 | 切换无意义 |
| **审批未通过的高风险调用** | 失败 | 换模型不构成审批替代 |

> ⚠️ **关键红线**：**认证失败与参数错误绝不能用降级掩盖**。这两类降级的典型后果是「换一个模型后碰巧成功」，从而掩盖了真正的配置错误，在生产中造成间歇性故障难以定位。

### 6.4.4 降级与 Attempt 的关系

**每次降级产生独立的 Attempt**（`CREATED`/`RUNNING`/`SUCCESS`/`FAILED`/`UNKNOWN`）。

| 要求 | 说明 |
|---|---|
| **一次降级 = 一条 Attempt 记录** | 不可合并成一条 |
| **每个 Attempt 独立产生 Usage 事实** | 即便失败也可能计费 |
| **Attempt 必须记录 `model_version_id`** | 用于追溯「最终用了哪个模型」 |
| **降级链总 Attempt 数受预算约束** | 不得超过 `max_tool_calls`/并发预算的等价上限 |
| **降级链总耗时计入 Deadline** | 不是每个 Attempt 各自重置 |

**UNKNOWN 语义**：

- 若某次 Attempt 超时且**无法确认 Provider 是否处理**，该 Attempt 为 `UNKNOWN`。
- **不得因为后续 Attempt 成功就把前一个 `UNKNOWN` 当成零费用**（`ARCH-009` §10.4）。
- 降级成功**不消除**前序 `UNKNOWN` 事实。

### 6.4.5 降级可观测性

必须记录（对应 `ARCH-009` §7 指标）：

| 记录项 | 用途 |
|---|---|
| 降级发生次数（按触发场景 D1~D8 分类） | 定位 Provider 稳定性 |
| 每类触发场景的频次 | 判断是限流问题还是能力问题 |
| 降级后成功率 | 评估备用模型可用性 |
| 降级导致的额外成本 | 成本归因 |
| 链式降级深度分布 | 发现配置问题 |

> **降级率异常升高本身就是一个告警项**——它通常意味着主模型配置、配额或网络出了问题，而不是「系统在正常工作」。

### 6.5 Secret Lease

> **Python 不能直接访问 Java 的密钥数据库。**

**租约绑定**：`tenant_id` / `run_id` / `provider_id` / `model_version_id` / `purpose` / `delegation_jti` / `issued_at` / `expires_at`

**使用规则**：

1. **只在 Adapter 调用范围内使用。**
2. **不写入数据库。**
3. **不写入日志。**
4. **不写入 MQ。**
5. **不写入 Checkpoint。**
6. 过期和禁用后停止新的模型调用。
7. **不得缓存为长期共享 Provider Key。**

### 6.6 Retry 与 UNKNOWN

**每次 Provider 请求必须记录独立 Attempt。** 状态：`CREATED` / `RUNNING` / `SUCCESS` / `FAILED` / `UNKNOWN`

**禁止**：

- 重试认证失败。
- 重试参数 Schema 错误。
- **对已经向客户端交付的流式文本透明重试拼接。**
- **将未知 Provider 结果当成零费用。**
- **因 Provider 降级重新运行整个 Agent。**

> **每个 Attempt 必须独立产生 Usage 事实。**

---

## 7. Prompt Engine

### 7.1 职责

**Java**：Template / Variable Schema / Version / 权限和发布。
**Python**：渲染 / 变量验证 / Context 预算 / **渲染结果 Hash** / 实际执行。

### 7.2 渲染约束

- 加载 **Manifest 指定的** Prompt Version。
- 校验变量存在性、类型。
- **拒绝未知变量。**
- **拒绝未授权外部资源读取。**
- **拒绝任意代码执行。**
- 记录实际渲染版本和 Hash。

> **不得在执行时自动读取最新 Prompt。**

### 7.3 Token 预算

```text
system tokens + user tokens + history tokens
+ tool definitions tokens + RAG evidence tokens
+ output reserve + safety margin
```

**超出预算时必须按明确策略处理**：拒绝执行 / 按规则裁剪历史 / 按相关性减少证据 / 使用明确版本的摘要。

> **不能静默删除证据后仍声称引用完整。**

---

## 8. Document Processing Pipeline

### 8.1 职责

**Python**：文件安全检查 / 解析 / 清洗 / 切片 / Embedding / Generation 构建 / Generation 核验 / 索引清理。
**Java**：文件登记 / 元数据 / Document Version / ACL / 对象归属 / 生命周期 / **Generation 激活决策**。

### 8.2 处理流程

```text
Java 创建 DocumentVersion + Task → Python 接收 → 获取授权对象读取
→ 扫描/MIME/大小校验 → 解析 → 清洗与 Locator 映射 → Chunking
→ Embedding → 写入 Generation → 核验 Chunk/Vector/Hash
→ 报告 READY → Java 决定激活 → Python 更新检索投影
```

### 8.3 文件安全

**首期类型**：PDF / DOCX / TXT / Markdown。**后续**：表格 / 网页 / PPT / OCR / 多模态。

**解析必须限制**：MIME / 文件大小 / 页数 / 解压比例 / ZIP 条目数 / 解析 CPU / 内存 / 临时空间 / 处理 Deadline。

> **禁止解析器任意访问公网、内网或读取外部实体。**
> **扫描服务不可用时 fail-closed。**
> **扫描 PDF 无文本时明确返回 `OCR_REQUIRED`，不能伪造成功解析。**

### 8.4 Locator

| 类型 | 定位 |
|---|---|
| PDF | **真实页码，从 1 开始** |
| DOCX | 标题、段落和结构位置 |
| TXT | 行号或字节区间 |
| Markdown | 标题层级和段落位置 |

> **没有可靠页码时返回 `null`，不能伪造页码。**
> **清洗内容必须能够映射回原始证据。**

### 8.5 Chunking

**Profile 至少绑定**：`embedding_model_version` / `dimensions` / `distance_metric` / `tokenizer` / `chunk_policy_hash` / `chunk_size` / `overlap`

约束：`0 ≤ overlap < chunkSize ≤ modelTokenLimit`

> **Profile 改变时建立新的 Generation。**
> **不同 Embedding 维度不能混入同一向量索引。**

**首版先支持定长 Token + 段落边界切片**；后续再增加递归/标题/语义/父子分块。

### 8.6 Generation

**Document Version 和 Index Generation 必须分离。**

```text
1. 创建 Generation
2. 固定 Profile
3. 写入 Chunk
4. 生成 Embedding
5. 核验 Chunk 数量和向量数量
6. 核验 Profile 和 Hash
7. 报告 READY
8. Java 决定是否激活
9. Python 接收激活命令更新检索投影
```

> **首版在同一个 KB 构建新 Generation 时采用明确的变更封锁策略**，避免并发修改导致索引快照不一致。
> **Java 是激活决策权威，Python 是索引构建事实权威。**

> 检索投影状态（5 态）见 `数据字典` §4.1。

---

## 9. Embedding / Retrieval / RAG

### 9.1 三者职责分离

| 模块 | 职责 |
|---|---|
| Embedding | 文本向量生成 |
| Retrieval | 过滤、向量召回和候选排序 |
| RAG | Query、Context、模型生成和引用核验 |

> **RAG 不负责用户授权，也不能自己决定某个 Document 是否可读。**

### 9.2 检索 Pipeline

```text
Query + Conversation → Java 当前授权核验 → 加载冻结 Manifest
→ Query Embedding → 生成 Mandatory Filter
→ 【ANN 前执行 Tenant / ACL / Generation 过滤】 → 向量召回
→ 候选权限复核 → 可选 Rerank → Context Assembly
→ Chat Completion → Citation Verifier → 答案 + 证据引用
```

### 9.3 Mandatory Filter

**由服务端生成强制过滤条件**：`tenant` / 当前用户授权范围 / ACL 允许的 Document / **有效 Document Version** / **已激活 Generation** / 资源当前状态。

> 用户和模型**只能增加**受控 Metadata Filter。
> **禁止用户或模型移除 Mandatory Filter。**

### 9.4 ANN 前授权 ⭐ **本篇最关键的安全要求**

**必须在 ANN 候选召回之前执行授权过滤。**

**可采用**：PostgreSQL `WHERE` / RLS / 安全分区 / 有界迭代检索 / 必要时精确检索。

> **不能先召回所有租户数据，再依靠 Python 内存过滤。**
> **窄 ACL 下 HNSW 可能导致有效 TopK 不足，不能为了凑够 TopK 扩大权限范围。**
> **召回后和输出前还必须再次检查当前授权。**
> **后置检查是第二道防线，不是 ANN 前过滤的替代品。**

> 设计真源：`ADR-210` + `数据字典` §4（「ANN query 在 tenant/generation/有效文档版本与服务端授权集合 WHERE 内执行，**不事后才过滤**；窄 ACL 可采用精确搜索/有界迭代，**不放宽权限凑 TopK**」）。

### 9.5 Context Assembly 与 Citation

**本次检索生成唯一证据映射**：`evidence_id` / `document_id` / `document_version_id` / `chunk_id` / `generation_id` / `locator` / `original_excerpt` / `content_hash`

> **模型只能引用本次证据映射中真实存在的 `evidence_id`。**

**Citation Verifier 必须**：检查 `evidence_id` / Document Version / Generation / Locator / **原始证据是否仍可访问** / **拒绝模型自行创造来源**。

> **无有效证据时返回 `INSUFFICIENT`。**
> **不能将模型生成的内容伪装为原文摘录。**

> ✅ 契约 L54：「`**mode(execute\|test)**`…返回检索/evidence/timings/Context 受限详情」；L56：「**分层裁剪**…服务端按授权填充字段，不接受客户端指定层级」。

### 9.6 RAG 分期

| 阶段 | 范围 |
|---|---|
| **P0** | 单 KB 向量检索 / 强制 ACL 前置过滤 / 固定 Chunking Profile / Context Assembly / 真实证据引用 / **无证据拒绝生成** |
| P1 | BM25 / Hybrid / Rerank / Query Rewrite / Multi Query / 多 KB |
| P2 | GraphRAG / 多跳 / 多模态 |

> **没有真实实现和测试的能力不能在 UI 中显示为已启用。**

---

## 10. Agent Runtime

### 10.1 职责

LangGraph 执行图 / 模型推理 / Tool Call 调度 / RAG 调用 / Memory 调用 / 执行预算 / Checkpoint / 中断和恢复。

> **Java 管理 Agent 配置和版本；Python 负责执行。**

### 10.2 执行图

```text
Authorize + Budget → Load Context/RAG/Memory → Model Gateway
→ 模型是否请求 Tool？
   ├─ 否 → Citation/Output Validation → Persist Result
   └─ 是 → Tool Schema Validation → Current Authorization Check
            → 是否需要审批？
               ├─ 是 → WAITING / Java Approval → 核验一次性消费回执
               └─ 否 → Register Tool Intent
            → Tool Adapter Execute
            → SUCCESS → Persist Tool Result → 回到 Model Gateway
            → UNKNOWN → WAITING / Result Reconciliation
            → FAILED  → Error Handling
```

### 10.3 Manifest（冻结项）

Agent Version / Model Version / Prompt Version / Tool Version / Knowledge Binding / Memory Policy / Max Iterations / Max Tool Calls / Token Budget / Concurrency Budget / Deadline / **Configuration Hash**

> **Python 不允许运行过程中静默切换到最新发布版本。**

### 10.4 LangGraph 边界 ⭐ **本篇关键的边界声明**

**用于**：StateGraph / Node / Edge / Interrupt / Resume / Checkpoint Adapter。

> **LangGraph 内部 State 不得成为平台公开 API 协议。**

**必须建立明确映射**：

```text
platform runId
    ↕
engine executionId
    ↕
LangGraph threadId
    ↕
checkpointId
```

> **映射由服务端创建和验证。不得直接信任用户传入的 `threadId`。**

**LangGraph 不自动保证**：

- 外部副作用幂等
- 工具权限正确
- 租户隔离
- 授权动态撤销
- 任务 Deadline
- MQ 消息可靠性
- 审批真实有效

> **这些能力由 Python Runtime、Java 授权服务和持久化协议共同保证。**

### 10.5 首期限制（建议初始值，非全局常量）

| 限制 | 建议值 |
|---|---|
| 最大 Iterations | 8 |
| 最大 Tool Calls | 10 |
| 最大 Duration | 120 秒 |
| 最大 Tokens | 20000 |

> **租户策略可以进一步收紧。**
> **动态 Planning、无限循环和 Multi-Agent 协作不属于首期默认开放能力。**

---

## 11. Tool / MCP Runtime

### 11.1 职责边界

**Java**：注册 / Schema / Version / 风险等级 / 审核 / 网络策略 / Secret Reference / 审批策略 / 禁用与发布。
**Python**：参数 Schema 校验 / 当前授权核验 / Tool Adapter / MCP Client / 执行记录 / 输出 Schema 校验 / **副作用核验**。

### 11.2 Tool 权限交集

```text
当前用户授权
∩ AgentVersion 绑定
∩ ToolVersion 策略
∩ 资源范围
∩ 网络出口范围
```

> **任何一项不满足都必须拒绝执行。**
> **`READ` / `WRITE` / `APPROVAL_REQUIRED` 是副作用分类，不是授权凭证。**

### 11.3 执行流程

```text
Model Native Tool Call → 累积完整参数 → Validate JSON Schema
→ Check Manifest Binding → Check Current Authorization
→ Check Risk Policy
   ├─ 需要审批 → Java Approval Consume
   └─ 不需要
→ Create Tool Intent → Execute Adapter → Validate Output
→ Persist Result / UNKNOWN
```

> **模型输出的参数必须累积成完整 JSON 并通过 Schema 验证后才能执行。**
> **不能把模型生成的普通文本直接当作命令。**

### 11.4 高风险审批

**审批票据由 Java 签发并一次性消费，必须绑定**：`tenantId` / `userId` / `runId` / `toolVersionId` / `action` / `argsHash` / `nonce` / `expiresAt`

> **Python 必须验证 Java 返回的真实消费结果。**
> **LangGraph interrupt 仅表示 WAITING。**
> **非空 token、用户自然语言"同意"、模型自行判断批准，都不能代替真实审批。**

> ✅ `数据字典` `ai_approval` L50 已含 `consumption_mode`/`status`/`consumed_at`/`row_version`，「一次性 CAS 消费」；`ai_approval_consumption` L52 有**双 UK**（`tenant,approval_id` 一次性 + `tenant,idempotency_key` 重试幂等）。

### 11.5 外部副作用

**`WRITE` Tool**：

```text
1. 先登记 Tool Intent
2. 生成稳定 logicalCallId
3. 保存 argsHash
4. 使用业务幂等键
5. 执行外部请求
6. 持久化结果
7. 失败时核验外部结果
```

**外部请求超时无法判断是否成功**：状态标记 `UNKNOWN` / 保留原 `logicalCallId` / 查询外部结果或人工核验 / **禁止盲目重新执行**。

> ✅ `数据字典` `tool_execution` L69：`logical_call_id`/`business_key`/`args_hash`/`external_request_id`，「**UNKNOWN 独立核验**」。
> **成功的 Tool 结果必须复用**，不能因 Agent 恢复而重复扣款、发邮件或创建业务记录。

### 11.6 MCP 安全

**MCP Server 和 Tool 的发现不能自动授予执行权限。**

**必须**：Java 审核 Tool Version / 使用允许的 Server / 限制网络出口 / 校验 DNS 解析和重定向 / 使用 TLS / 限制响应大小 / 设置连接与读取超时 / 验证输入输出 Schema / **禁止任意 Shell、任意 SQL 和任意代码执行**。

> ✅ `ai_tool_config` 的 `type` 注释含 MCP（数据字典 L40），**MCP 已纳入 Tool 治理体系**。

---

## 12. Workflow Runtime

### 12.1 定位

> **Agent 是动态决策执行；Workflow 是确定性流程执行。**
> 两者可以复用 ModelGateway、ToolRuntime、Retrieval 和 Execution Runtime，**但不能合并为一个万能 Agent**。

### 12.2 图协议

`schemaVersion` / `inputSchema` / `outputSchema` / `nodes` / `edges` / `uiMetadata`

- `nodes`/`edges` 构成执行定义。
- **`uiMetadata` 只保存编辑器布局信息**，不含执行输出或脚本，**不参与 `definitionHash`**。

### 12.3 首期节点 ⚠️ **已裁定为 11 型**

> **`DEC-TECH-001` §一（用户 2026-12-14 裁定方案 A）**：P0 支持 **11 型**。
>
> `START` / `END` / `LLM` / `RAG` / `TOOL` / `CONDITION` / **`AGENT`** / **`PARALLEL`** / **`MERGE`** / **`HUMAN_APPROVAL`** / **`TRANSFORM`**

**新增 5 型必须各自补齐「协议 + 预算」**：

| 节点 | 需补齐 |
|---|---|
| `AGENT` | 调用已发布 AgentVersion 的协议（入参映射、结果引用、失败处理、预算传递） |
| `PARALLEL` | fan-out 语义、分支 ID、并发上限、失败聚合 |
| `MERGE` | 与 `PARALLEL` 配对、汇合模式、部分失败处理 |
| **`HUMAN_APPROVAL`** | **与 `ADR-207` 一次性消费绑定、`payloadHash`、超时/撤销**（风险最高：会阻塞的持久化等待态） |
| `TRANSFORM` | 映射协议、类型校验 |

> ⚠️ **`HUMAN_APPROVAL` 协议未完成前，高风险 Tool 在 Workflow 内仍须禁用。**
> 待确认：若变量引用足以跨节点传值，`TRANSFORM` 可能冗余（实际 10 型）。

### 12.4 图验证（15 项）

`1` 只有一个 START / `2` 至少一个 END / `3` Node ID 唯一 / `4` Edge 唯一 / `5` 无非法节点引用 / `6` 无非法环路 / `7` 无不可达节点 / `8` 每条路径可达 END / `9` CONDITION 分支完整 / `10` 变量引用存在 / `11` 变量类型正确 / `12` Schema 匹配 / `13` 资源归属正确 / `14` 节点能力可用 / `15` 运行预算可满足

**发布流程**：

```text
Java Draft → Java Structural/Resource Validation → Freeze Version + Hash
→ Python Pure Validation → Validation Receipt
→ Java Verify Hash + Receipt → Java CAS Publish
```

> ✅ 契约 L51：`/internal/v1/definitions/validate` 返回 `valid/errors/engineProtocolVersion/receiptHash/expiry`；**「无模型/工具副作用」**。

### 12.5 节点执行

**每节点记录**：`nodeId` / `attemptNo` / `inputHash` / `outputRef` / `branchResult` / `status` / `startedAt` / `finishedAt` / `errorCode` / `toolExecutionId`

**节点状态**：`PENDING` / `RUNNING` / `SUCCESS` / `FAILED` / `SKIPPED` / `UNKNOWN` / `CANCELED` / `TIMEOUT`

> ✅ `SPEC-STATE-001` 第 7 项 Workflow Node 8 态，与本文一致。
> **未选中的 CONDITION 分支标记 `SKIPPED`，不得当作 `SUCCESS`。**

### 12.6 Checkpoint

保存：下一执行节点 / 已完成节点引用 / 已选择分支 / 当前输入输出引用 / 剩余预算 / 待处理审批 / **当前 Workflow Version** / **Manifest Hash**

> **恢复时不能重新求值已经提交的分支，也不能读取最新 Workflow Version 替代原运行版本。**

---

## 13. Conversation / Memory Runtime

### 13.1 职责边界

| 责任 | Java | Python |
|---|---|---|
| Conversation 元数据 / 所有者 / 标题 | ✅ | ❌ |
| 访问权限 / 租户归属 / 保留政策 | ✅ | ❌ |
| 删除状态（`DELETING`/`DELETED`） | ✅ | ❌ |
| Message 正文 | ❌ | ✅ |
| Context 装配 | ❌ | ✅ |
| Summary 生成 | ❌ | ✅ |
| Memory 存储与检索 | ❌ | ✅ |
| Memory Embedding | ❌ | ✅ |

> **关键边界**：Java 拥有「谁能读这段会话」，Python 拥有「这段会话的内容是什么」。**二者不可互换**。

### 13.2 Message 模型与配对完整性

**必须保留真实类型**：`SYSTEM` / `USER` / `ASSISTANT` / `TOOL`

> **Tool Call 和 Tool Result 必须通过稳定 `toolCallId` 配对。**

**历史裁剪不能破坏**：

- Assistant 的 Tool Call 与其对应 Tool Result（成对出现）。
- 已提交的执行步骤（`agent_execution_step` 已落库部分）。
- 当前待处理的 Pending Tool Call。
- Message 的原始顺序。

> **不能仅按最近 N 条消息简单截断。** 简单截断会切断 Tool Call/Result 配对，导致模型收到「有调用无结果」的非法上下文。

**裁剪判定必须基于语义单位**（完整对话轮次 / 完整 Tool 调用链），不是消息条数。

### 13.3 短长期记忆的分层模型

> **三层必须区分，不可合并成一个「记忆池」。**

| 层 | 载体 | 生命周期 | P 阶段 |
|---|---|---|---|
| **L1 即时上下文（Context Window）** | 运行时装配，不落库 | 本次模型调用 | **P0** |
| **L2 会话记忆（Conversation Memory）** | `conversation_context` / `engine_message` | 会话存续期 | **P0** |
| **L3 长期记忆（Long-term Memory）** | `memory_record`（+ Memory Embedding） | 跨会话，受保留策略约束 | **P1** |

| 阶段 | 范围 |
|---|---|
| **P0** | L1 当前会话 Context / 窗口预算 / L2 基础历史消息持久化 |
| **P1** | 会话摘要 / 显式长期记忆（L3）/ 用户级记忆检索 |
| **P2** | 自动语义记忆 / 记忆重要性与衰减 / 高级记忆整理 |

> ⚠️ **P0 不做自动长期记忆**。L3 在 P0 阶段**必须是显式写入**（用户或系统明确要求保存），不得由模型自行决定沉淀。

### 13.4 上下文压缩（Context Compression）

**触发条件**：装配后的 token 数超过模型可用窗口预算（`ARCH-003` §7.3 Token 预算）。

**允许的压缩策略（按优先级）**：

| 优先级 | 策略 | 约束 |
|---|---|---|
| 1 | **保留 System Prompt 与最近 N 个完整轮次** | 轮次边界必须完整，不得切半 |
| 2 | **对早期轮次生成 Summary** | Summary 必须标记为「压缩产物」，**不得伪装成原始消息** |
| 3 | **丢弃已完成且无后续引用的 Tool Result 正文** | 必须保留 `toolCallId` + 状态摘要 |
| 4 | **检索相关历史片段替代全量历史** | 依赖 L3 检索能力（P1） |

**禁止的压缩方式**：

- ❌ 按消息条数硬截断（破坏配对）。
- ❌ 删除 System Prompt。
- ❌ 把 Summary 当作原始用户消息注入（会污染后续轮次的真实性判断）。
- ❌ 在压缩中丢弃 `toolCallId`。
- ❌ 压缩后丢失「哪些操作已执行」的事实（会导致重复执行副作用）。

> **压缩必须有损但可审计**：压缩后的上下文必须能说明「压缩了什么、依据什么策略、原始消息 ID 范围」。

### 13.5 Memory 隔离（安全硬约束）

> **Memory 必须按 `tenant`、`user` 和 Conversation ACL 隔离。**
> **禁止把不同用户的私有记忆放入不受隔离的公共向量池。**

**四道隔离**：

| 隔离维度 | 要求 |
|---|---|
| **租户** | 跨租户记忆零可见；向量检索必须带 tenant 前置过滤 |
| **用户** | 用户私有记忆不得被同租户其他用户检索到 |
| **会话** | 会话级记忆（L2）不得跨会话泄漏到其他用户 |
| **资源 ACL** | 记忆引用的文档/资源被撤权后，相关记忆必须失效或标记不可用 |

> ⚠️ **与 `ARCH-007` §9.2 一致**：记忆向量检索同样必须 **ANN 前执行 Mandatory Filter**，不能靠 ANN 后再过滤（HNSW 窄 ACL 可能不足 TopK）。

**禁止的隔离方式**：

- ❌ 用客户端传入的 `tenantId`/`userId` 决定隔离范围（`ARCH-003` §3.2 已列为禁止项）。
- ❌ 把用户私有 Memory 与公共知识库文档放入同一未分区向量索引。
- ❌ 仅依赖应用层过滤而无存储层分区或强制 WHERE。

### 13.6 Memory 生命周期与保留

**写入时机**：

| 类型 | 写入时机 | 是否需显式确认 |
|---|---|---|
| L1 即时上下文 | 每次模型调用前装配 | 否（运行时） |
| L2 会话记忆 | 消息提交后 | 否（随会话） |
| L3 长期记忆（P0） | 用户/系统显式请求 | **是** |
| L3 长期记忆（P1+） | 可配置自动沉淀 | 需策略开关 + 可审计 |

**保留策略**：

- 保留期限**由 Java Conversation 保留政策决定**，Python 只是执行方。
- **不设固定天数**——按 `PRD-01` 数据分级 + 租户策略共同约束（`DEC-RAG-001` 同源原则）。
- L3 记忆的保留**不得长于**其来源会话的保留期（除非有独立的法律保留要求且已审计）。

**衰减（P2）**：

- 重要性评分与时间衰减**只是检索排序因子**，不得成为「自动删除」的依据。
- 自动清理必须走保留策略，不得由衰减算法单方决定。

### 13.7 删除与恢复

```text
1. Java 标记 DELETING
2. Java 立即撤销读取权限
3. Python 清理 Message / Context / Summary / Memory / Memory Embedding
4. Python 提交删除 ACK
5. Java 核验 ACK
6. Java 标记最终 DELETED
```

**必须同时清理**：

- `engine_message`（消息正文）
- `conversation_context`（装配上下文）
- Summary 记录
- `memory_record`（L3 记忆）
- Memory Embedding（向量记录）
- 相关 Checkpoint 中对上述内容的引用

> **旧 Checkpoint 不得在撤权后重新读取已删除 Memory。**

**恢复场景的强制检查**（与 `ARCH-008` §14.4 九步一致）：

1. 恢复前必须重新检查 Conversation ACL——**不得因 Checkpoint 存在就认为权限仍有效**。
2. Checkpoint 引用的 Memory 若已被删除，**必须视为不可恢复**，不得用「空记忆」静默继续。
3. 恢复不得重新读取已 `DELETING` 会话的正文。

### 13.8 Memory 与 Run 的绑定关系

| 场景 | 行为 |
|---|---|
| 同一 Run 内多轮 | 复用同一 L2 会话记忆；L1 每次重新装配 |
| Run 中断后恢复 | 使用**原 Manifest** 中的 Memory Policy 版本，不读取最新策略 |
| 跨 Run 同会话 | L2 会话记忆连续；L3 需按 Memory Policy 决定是否注入 |
| 跨会话 | 仅经 L3 显式检索，不得自动注入其他会话的 L2 |

> **Memory Policy 是 Manifest 冻结项之一**（`ARCH-003` §10.3），恢复时必须使用冻结版本（`ARCH-013` 决策 4）。

### 13.9 验收要点

- [ ] L1/L2/L3 三层在实际实现中可区分，不混为一池。
- [ ] 历史裁剪不破坏 Tool Call/Result 配对。
- [ ] 压缩产物被标记，不伪装成原始消息。
- [ ] Memory 按 tenant/user/Conversation ACL 四维隔离。
- [ ] Memory 向量检索在 ANN 前执行 Mandatory Filter。
- [ ] L3 在 P0 阶段只接受显式写入。
- [ ] 删除同时清理消息/上下文/摘要/记忆/向量。
- [ ] 恢复时 Checkpoint 引用的已删记忆导致恢复失败而非静默继续。
- [ ] Memory Policy 恢复使用冻结版本。

---

## 14. Evaluation Runtime

### 14.1 职责

**Java**：Dataset 元数据 / Dataset Version / 数据访问权限 / Evaluation Job / 评估策略和报表元数据。
**Python**：模型·RAG·Agent·Workflow 评估 / 指标计算 / 误差和执行事实 / 结果持久化。

### 14.2 评估能力

| 对象 | 主要指标 |
|---|---|
| Model | 延迟、Token、费用、输出 Schema |
| RAG | `Recall@K`、MRR、NDCG、Faithfulness |
| Citation | 引用键合法率、证据支持率 |
| Agent | 任务完成率、Tool 成功率、预算消耗 |
| Workflow | 节点正确性、分支正确性、恢复成功率 |

**评估结果必须关联**：Dataset Version / Agent·Workflow Version / Model Version / Prompt Version / Embedding Profile / **Evaluation Config Hash**

> **不同版本结果不能混在一起进行无条件比较。**

### 14.3 RAG 初始验收指标（限定数据集与配置）

固定正例 ≥ 30 条 / 无证据或越权问题 ≥ 10 条 / `Recall@5` ≥ 0.80 / **引用键合法率 100%** / 人工证据支持率 ≥ 0.90

> **这些是限定数据集和配置下的验收目标，不是所有模型和所有知识库的通用准确率承诺。**

---

## 15. 数据持久化架构

### 15.1 数据库归属

> **Python 只连接 `ai_engine_db`。**
> Java 不得直接查询 Python 执行表；**Python 不得连接 `platform_db`**。
> Java 配置 ID 在 Python 数据库中**只能作为 Manifest 的外部弱引用，不创建跨库外键**。

### 15.2 实体分类（对齐 `数据字典` §3 实际表名）

| 分类 | **实际表名**（`数据字典`） |
|---|---|
| Execution | `engine_execution` |
| Step | `engine_step` |
| Checkpoint | `engine_checkpoint` |
| Event | `engine_event` |
| Inbox | `engine_inbox` |
| Outbox | `engine_outbox` |
| Provider Usage 事实 | `engine_usage_event` |
| 文档处理事实 | `document_processing_task` |
| Chunk | `document_chunk` |
| Vector | `embedding_record` |
| 检索记录 | `retrieval_record` |
| Tool 执行 | `tool_execution` |
| Agent 执行 | `agent_execution` / `agent_execution_step` |
| Workflow 执行 | `workflow_execution` / `workflow_node_execution` |
| 会话上下文 | `conversation_context` / `engine_message` |
| Memory | `memory_record` |
| Evaluation 结果 | `evaluation_result` |

> ⚠️ **用户稿的 `engine_execution_attempt` / `engine_execution_event` / `engine_outbox_event` / `engine_provider_call` / `engine_usage_fact` / `engine_document_processing` / `engine_document_chunk` / `engine_index_generation` / `engine_vector_record` / `engine_tool_execution` / `engine_workflow_execution` / `engine_memory_record` / `engine_evaluation_result` 均为逻辑名，与数据字典实际表名不同**。见 §24.4。

### 15.3 持久化规则

**必须持久化**：执行事实 / Attempt / Step / Checkpoint / 关键事件 / **Tool Intent** / Tool Result / Provider Usage Fact / Generation 构建状态 / 删除处理事实。

**禁止仅将以下放在内存中作为唯一真源**：Run 状态 / Worker Claim / 审批等待 / Tool 执行结果 / Checkpoint / Event Sequence / Usage 事实。

### 15.4 Alembic 迁移

每个数据库有独立迁移 / Migration 可审查 / 有版本记录 / 破坏性迁移采用兼容性发布 / 大表索引迁移评估锁影响 / **pgvector 扩展与索引版本受控** / 迁移失败可明确恢复 / **启动时不自动修改数据库结构**。

---

## 16. MQ、Outbox 与 Inbox

### 16.1 命令（Java → Python）

`ExecuteRun` / `CancelRun` / `ResumeRun` / `ProcessDocument` / `DeleteDocument` / `ActivateGeneration` / `Evaluate`

> ✅ 与 `API契约` L105、ARCH-005 §4.2 一致。

### 16.2 结果事件（Python → Java）

`RunStatusChanged` / `ExecutionCompleted` / `UsageMeasured` / `DocumentReady` / `DeleteAcknowledged` / `IndexGenerationReady` / `EvaluationFinished`

> ✅ 与 `API契约` L105、ARCH-005 §4.3 一致。**最终 Schema 与命名以 ARCH-005 及事件契约为准。**

### 16.3 命令字段

`commandId` / `commandType` / `schemaVersion` / `tenantId` / `runId` / `resourceId` / `resourceVersion` / `manifestHash` / `deadlineAt` / `occurredAt` / `traceId` / `payloadRef`

**消息不能包含**：原始 API Key / 永久用户 Token / 完整 Secret Lease / 不受控的用户身份 Header / 超出执行所需范围的用户正文。

### 16.4 Inbox ⭐ **关键区分**

**必须区分**：

```text
消息已经被接收  ≠  执行已经被创建
执行已经被创建  ≠  执行已经成功
执行已经成功  ≠  外部副作用已经产生
```

> **Inbox 已存在不意味着任务已经成功，也不意味着宕机后不需要恢复 Execution。**

> ✅ `ADR-208` §7.3「**去重不等于业务校验**」。
> ✅ `数据字典` `engine_inbox` L79：`UK tenant,command,producer`，**「同 command 不同 hash 拒绝」**。

### 16.5 Outbox

**Python 在本地数据库事务中提交**：Execution 状态 / Step / Checkpoint / Event / Outbox。**Relay 独立发送消息。**

> **Relay 归属与租约见 `ARCH-005` §3.1 与 `数据字典` §4.4**（`lease_owner`/`lease_until`/`fencing_token`/`retry_count`/`last_error`）。
> **至少一次投递是基础保证，不承诺端到端 exactly-once。**

> ### ⭐ Python Relay 的发布职责边界（与 `ARCH-002` §8.2 对称）
>
> **Python Outbox Relay 只发布 Python 自己产生的执行事实**（`ARCH-005` §3.4）。
>
> | 允许写入 `engine_outbox` | 禁止写入 `engine_outbox` |
> |---|---|
> | Execution 状态变化 | ❌ 租户 / 用户 / 权限变更（Java 事实） |
> | Step / Attempt 执行结果 | ❌ 计费 / 审批决策（Java 事实） |
> | Document 解析 / Generation 构建结果 | ❌ Agent / Workflow **配置发布**（Java 事实） |
> | Tool 执行结果 | |
> | **Provider Usage 原始事实** | |
> | Evaluation 结果 | |
>
> **Python 不得将 Java 产生的业务事实写入 Python Outbox** —— 否则 Python 就变成了 Java 事实的第二个发布源。
>
> **Python 也不得直接写 `platform_outbox`**（跨库写入，`ARCH-005` §3.7 红线）。

---

## 17. 安全架构

### 17.1 服务身份

**建议**：mTLS / 服务身份 / 短期 Delegation / 请求签名或等效完整性校验。

> **不能只依靠内网 IP 或 URL 路径认定调用可信。**

### 17.2 Delegation 验证

**必须验证**：`issuer` / `audience` / `signature` / `tenantId` / `userId` / `runId` / `manifestHash` / `actions` / `resources` / `iat` / `exp` / `jti`

> **必须与当前执行实例和 Manifest 绑定。**

### 17.3 动态授权 ⭐

> **运行 Manifest 冻结配置，不冻结权限。**

**必须在以下时点核验当前授权**：创建执行 / **检索前** / **文档访问前** / **Tool 执行前** / 高风险操作前 / **输出敏感证据前** / **恢复执行前**。

> **Java 授权服务不可用时，受保护操作必须 fail-closed。**

### 17.4 网络出口

**所有外部 HTTP 和 MCP 请求都必须执行网络策略。**

**重点防护**：SSRF / **DNS Rebinding** / 私有 IP 访问 / 非法重定向 / 不可信证书 / 响应体过大 / 无限连接 / 超长读取 / 未授权内网服务。

> **管理员填写的 URL 不代表自动允许访问。**

### 17.5 数据保护

**禁止记录**：API Key / Authorization Header / 完整 Delegation / Secret Lease / 未经授权的完整文档正文 / 用户私有 Memory / 不受控的 Provider 原始异常响应。

---

## 18. 故障恢复与可靠性

### 18.1 故障场景

| 故障 | 处理策略 |
|---|---|
| Worker 宕机 | Lease 过期，安全接管 |
| **旧 Worker 恢复** | **Fencing Token 拒绝旧提交** |
| MQ 重复投递 | Inbox 幂等 |
| MQ 暂时不可用 | Outbox 保留待发送 |
| Provider 超时 | 根据结果确定 `FAILED` 或 `UNKNOWN` |
| **Tool 超时** | **外部结果核验，不盲目重试** |
| Java 授权不可用 | 受保护操作拒绝 |
| Redis 不可用 | 持久事实不丢失，按策略降级 |
| 对象存储不可用 | 文档处理失败或等待恢复 |
| **Checkpoint 损坏** | **明确失败和人工处置，不静默重置** |
| Delete ACK 丢失 | 幂等重报与对账 |
| Usage 事件丢失 | Outbox 重投和 Java 对账 |
| SSE 断开 | 事件持久化后续传 |

### 18.2 自动重试（6 个条件全满足）

```text
1. 错误明确为暂时性
2. 操作没有不确定外部副作用
3. 剩余 Deadline 允许
4. Attempt 未超过上限
5. 资源预算允许
6. 当前授权仍然有效
```

> **默认临时错误重试最多 3 次，使用指数退避和随机抖动。**
> 这是初始策略值，实际按 Provider 和业务类型配置。

### 18.3 恢复规则

**使用**：原 Run / 原 Manifest / 原配置版本 / 原 Checkpoint / 复用成功步骤 / 不重复已成功 Tool / **对 `UNKNOWN` 先核验** / 重新检查当前授权 / **不重置 Deadline**。

> **整体重新执行必须创建新的 Run。**（`DEC-TECH-001` §二）

### 18.4 对账（8 类）

过期 Worker Lease 扫描 / 长时间 `RUNNING` 扫描 / Outbox 积压扫描 / Inbox 异常扫描 / Execution 与事件一致性扫描 / **Usage Outbox 补报** / Generation 构建状态核验 / 删除清理状态核验。

> **Redis 通知丢失不能导致执行事实丢失。**
> ✅ 契约 L60：`/internal/v1/reconciliation` 返回「event/usage/删除 ACK 等事实以补投影」。

---

## 19. 可观测性

### 19.1 Trace 上下文

`traceId` / `spanId` / `tenantId` / `userId` / `runId` / `executionId` / `commandId` / `eventId` / `callId` / `attemptNo` / `providerRequestId`

> **Trace 必须从 Java 传递到 Python，再传播到模型和外部工具调用。**

### 19.2 Metrics（17 项）

`api_request_duration` / `execution_queue_depth` / `worker_active_count` / **`worker_lease_expired_total`** / `execution_duration` / `execution_failed_total` / **`execution_unknown_total`** / `provider_latency` / `provider_error_total` / `token_usage_total` / **`outbox_pending_count`** / `inbox_duplicate_total` / `generation_build_duration` / `retrieval_latency` / **`tool_unknown_total`** / `checkpoint_restore_total`

> **禁止使用 `tenantId`、`runId` 等高基数 ID 作为无约束的 Prometheus 标签。**

### 19.3 Debug

**可查询**：模型版本 / Prompt 版本 / 检索阶段 / Tool 执行阶段 / Workflow 节点 / Token / 估算费用 / Trace / 阶段耗时 / 参数 Hash / 脱敏结果。

> **禁止将隐藏思维链作为调试数据输出。**
> **调试访问必须继续受到原始资源 ACL 约束。**

---

## 20. 测试架构

### 20.1 单元测试

Domain 状态转换 / Prompt 变量验证 / Model 路由约束 / Attempt 状态 / Budget 计算 / Tool Schema / Workflow 图验证 / Chunking / **Mandatory Filter 生成** / **Citation Verifier**

### 20.2 集成测试（**必须真实 PostgreSQL**）

Alembic Migration / SQLAlchemy Repository / **pgvector** / 唯一索引 / 事务回滚 / **Inbox 去重** / **Outbox Relay** / **Worker Claim** / **Lease** / **Fencing Token** / Checkpoint / **Event Sequence**

> **SQLite 和 Mock 只能用于辅助单元测试。**

### 20.3 Provider 测试

普通 Chat / Streaming / Native Tool Calling / Structured Output / Embedding / Rerank / **Usage 缺失** / 429 / Timeout / **Provider Request ID** / **Key 禁用** / **Secret Lease 过期** / 能力不支持时拒绝执行

### 20.4 RAG 安全测试

**跨租户召回拒绝** / **ACL 前置过滤** / **失效 Generation 不可召回** / **`DELETING` Document 不可访问** / Generation 切换一致性 / **撤权后输出停止** / **Citation 不可伪造** / **窄 ACL 下 TopK 正确处理**

### 20.5 Agent / Tool 测试

Native Tool Call 参数完整性 / JSON Schema 负例 / **工具越权拒绝** / **审批过期拒绝** / **审批参数篡改拒绝** / **审批重复消费拒绝** / **外部副作用 `UNKNOWN`** / **成功 Tool 结果复用** / **Agent 恢复不重复扣款** / **Deadline 跨恢复保持不变**

### 20.6 Workflow 测试

START/END 数量 / 非法节点 / 非法连线 / 环路 / 孤立节点 / 不可达节点 / 变量类型错误 / CONDITION 分支 / **成功节点不重复执行** / **原版本恢复** / **旧 Worker 提交拒绝**

### 20.7 故障恢复测试

Worker 执行中宕机 / MQ 重复投递 / 消息乱序 / Outbox Relay 宕机 / **Provider 成功但本地尚未提交时宕机** / **Tool 外部成功但响应丢失** / Checkpoint 恢复 / Java 授权撤销 / Delete ACK 丢失 / Usage 延迟投递 / SSE 断线与续传

> **测试结果必须区分 `PASS`、`FAIL`、`BLOCKED`、`NOT_RUN`。**
> **Mock 测试通过不代表生产执行引擎完成。**

---

## 21. 实施阶段

> ⚠️ **本节 P0～P11 属 `PLAN-001` 的【第九阶段：正式开发与交付】。** 当前处于**第二阶段【系统架构设计】**，本节尚未进入执行。

| 阶段 | 模块 | 关键交付 | 验收 |
|---|---|---|
| P0 | 工程骨架 | FastAPI、配置、分层、依赖锁定 | 启动、构建、类型检查 |
| P1 | 数据层 | PostgreSQL、SQLAlchemy、Alembic | 真实迁移、独立账号 |
| P2 | **Execution Runtime** | Execution、Worker、Lease、Checkpoint、Event | 崩溃恢复和 Fencing |
| P3 | **Model Gateway** | Provider Adapter、Usage Fact | 真实模型调用 |
| P4 | Prompt Engine | 变量、预算、渲染 Hash | 版本与负例测试 |
| P5 | Document / Embedding | 解析、切片、索引 | Generation 构建 |
| P6 | Retrieval / RAG | **ANN 前 ACL**、Citation | 越权与证据测试 |
| P7 | Tool / MCP | Schema、审批、`UNKNOWN` | 真实副作用安全测试 |
| P8 | Agent Runtime | LangGraph、Memory、恢复 | Agent 持久化运行 |
| P9 | Workflow Runtime | 图验证、节点和恢复 | 确定性流程验收 |
| P10 | Evaluation | Dataset、评估任务、指标 | 固定评估集 |
| P11 | 可靠性与运维 | 对账、指标、故障恢复 | 故障演练 |

> **建议优先完成 Execution Runtime、Model Gateway 和授权边界**，再开展 Agent、RAG 与 Workflow 的实际执行集成。

---

## 22. 当前实现状态与目标差距

| 能力 | 当前已知 | 目标 |
|---|---|---|
| Python 工程 | 仍有 `python-ai/src/ai_platform` 原型 | 迁移至 `backend-python/src/ai_engine` |
| FastAPI | 已有原型基础 | 完整内部 API |
| Model Gateway | 内存 / Mock 原型 | 真实 Provider Adapter |
| Prompt | 内存 Registry 原型 | Java Version 驱动 |
| **LangGraph** | **尚未实际接入** | 持久化 Agent Runtime |
| Document | 有设计和原型能力 | 安全解析与持久 Pipeline |
| **Vector** | **尚未完成生产持久化** | PostgreSQL + pgvector |
| Retrieval | 有简化实现 | **ANN 前 ACL** |
| Workflow | 演示级基础 | 确定性持久执行 |
| **Worker** | **尚未完成完整持久执行** | Lease / Fencing / Recovery |
| Memory | 有原型设计 | 持久化、用户隔离和生命周期 |
| Evaluation | 有设计 | 可复现评估 |
| **MQ** | **尚未完成真实可靠链路** | Outbox / Inbox |
| Usage | 有事实模型设计 | 逐 Attempt 上报 |
| **Delegation** | **尚未完成生产验证** | Java 权威签发和实时核验 |

> **此表记录当前已知快照状态，不代表已检查当前最新仓库，也不代表上述能力已通过生产验收。**
> 实施状态唯一真源：`02-系统架构/现状与迁移.md`。

---

## 23. 架构验收条件

### 23.1 工程

- [ ] Python 3.12+ 环境可重复构建。
- [ ] 依赖通过锁文件管理。
- [ ] `api`/`application`/`domain`/`infrastructure` 分层明确。
- [ ] **Domain 不依赖 FastAPI。**
- [ ] **Domain 不依赖 SQLAlchemy。**
- [ ] 所有模块通过公开 Port 协作。
- [ ] 没有循环依赖。
- [ ] Alembic 迁移真实可执行。

### 23.2 数据

- [ ] Python 只访问 `ai_engine_db`。
- [ ] 不存在跨库 JOIN 或外键。
- [ ] Execution 事实持久化。
- [ ] Checkpoint 持久化。
- [ ] Event Sequence 持久化。
- [ ] Usage Fact 持久化。
- [ ] pgvector 索引可验证。

### 23.3 执行可靠性

- [ ] Worker Lease 正确。
- [ ] **Fencing Token 正确。**
- [ ] **Deadline 跨恢复不重置。**
- [ ] 重复命令幂等。
- [ ] Outbox / Inbox 可恢复。
- [ ] **成功步骤不重复执行。**
- [ ] **`UNKNOWN` 不盲目重试。**
- [ ] SSE 可续传。

### 23.4 AI 执行

- [ ] 所有模型调用统一走 ModelGateway。
- [ ] **Provider SDK 只存在于 Adapter。**
- [ ] Prompt 使用 Java 指定版本。
- [ ] Document Pipeline 支持 Generation。
- [ ] **RAG ANN 前执行 Mandatory Filter。**
- [ ] **Citation 来自真实证据映射。**
- [ ] Agent 使用持久化执行。
- [ ] **Tool 有真实授权和审批核验。**
- [ ] Workflow 使用确定性节点调度。
- [ ] Memory 按用户和租户隔离。
- [ ] Evaluation 结果可以复现。

### 23.5 安全

- [ ] Delegation 签名和受众验证。
- [ ] 执行与 Manifest 绑定。
- [ ] **当前授权动态核验。**
- [ ] Key 只通过短期租约使用。
- [ ] Tool 外部副作用有幂等和 `UNKNOWN` 处理。
- [ ] 删除撤权后旧数据不可访问。
- [ ] 网络出口有 SSRF 防护。
- [ ] 日志和 Trace 完成脱敏。

---

## 24. 与既有裁定的差异

### 24.1 ⚠️ Execution 状态集：用户稿 vs `ADR-208` §5.2

| 项 | 用户稿（9 态） | **已裁定（`ADR-208` §5.2，9 态）** |
|---|---|---|
| `CREATED` | ✅ | ✅ |
| `QUEUED` | ✅ | ✅ |
| `RUNNING` | ✅ | ✅ |
| 等待态 | **`WAITING`**（泛化：审批/外部结果/恢复条件） | **`WAITING_APPROVAL`**（仅审批） |
| `SUCCESS` | ✅ | ✅ |
| `FAILED` | ✅ | ✅ |
| 取消 | **仅 `CANCELED`** | **`CANCEL_REQUESTED` + `CANCELED`** |
| `UNKNOWN` | ✅ | ✅ |
| 超时 | **`TIMEOUT`** | **无**（超时归入 `FAILED` 或 `UNKNOWN`） |

**处理**：**本文按 `ADR-208` §5.2 的 9 态执行。**

**理由**：

1. **`CANCEL_REQUESTED` 不可省略**：`ADR-208` §12.1 明确「**取消是 Command，不是事实**」，`ARCH-002` §13.4 亦要求「**不能将『请求已发送』显示为『任务已取消』**」。**有 `CANCEL_REQUESTED` 才能表达这个中间态**；只有 `CANCELED` 会导致"收到请求即视为已取消"的误判。
2. **`WAITING` 泛化会丢失语义**：`ADR-208` 要求区分"等待审批"与"等待外部结果核验"。后者已有专门机制（`tool_execution` 的 `UNKNOWN` + 人工核验），不应与审批混在一个 `WAITING` 里——**否则状态无法回答"在等谁"**。
3. **`TIMEOUT` 与 `SPEC-STATE-001` 冲突**：`SPEC-STATE-001` L183 的 Platform Task 终态含 `TIMEOUT`，但 **Python Execution 状态集（第 3 项，9 态）不含**。若 Python 侧新增 `TIMEOUT`，需同步修改 `ADR-208` §5.2 与 `SPEC-STATE-001` 第 3 项。

> **登记 `DEP-PRD-112`。** 若确需 `WAITING`/`TIMEOUT`，须同步修订 `ADR-208` §5.2 与 `SPEC-STATE-001` 第 3 项，**不能只在 ARCH-003 单方面改**。

### 24.2 ⚠️ Checkpoint 字段：用户稿 vs `数据字典`

| 用户稿字段 | `数据字典` `engine_checkpoint` 实际 |
|---|---|
| `checkpoint_id` | ✅ `id`（共性） |
| `execution_id` | ✅ |
| `tenant_id` | ✅（共性） |
| `run_id` | ❌ 无（经 `execution_id` 关联） |
| `manifest_hash` | ❌ 无（在 `engine_execution.hash`） |
| `checkpoint_version` | ✅ `checkpoint_seq` |
| `state_schema_version` | ✅ `graph_version` |
| `next_step` | ✅ `next_action` |
| `completed_step_refs` | ❌ 无独立字段 |
| `pending_operation` | ❌ **无** |
| `remaining_budget` | ❌ **无** |
| — | ✅ `state_json` |

**处理**：**本文按数据字典实际字段**。`pending_operation` / `remaining_budget` **建议纳入 `state_json`**，或作为阶段三的字段扩展提案。

> 理由：`数据字典` L62 明确「UK `tenant,execution,seq`；**无 Key/长期授权 token**」——`state_json` 已是既定的状态容器。**单独增列需 DDL 变更并说明理由**，不宜由架构文档单方面宣布。
>
> **登记 `DEP-PRD-113`**。

### 24.3 `heartbeat_at` 为新增建议

`数据字典` `engine_execution` 现有字段**不含 `heartbeat_at`**。

**建议**：Worker 续租时更新 `lease_until` 即可，**`heartbeat_at` 非必需**（`lease_until` 已能表达"最近一次续租后的到期时间"）。

> 若需独立观测 Worker 存活，可加 `heartbeat_at`，但**须与 `lease_until` 语义不重叠**（前者是"上次心跳"，后者是"租约到期"）。

### 24.4 ⚠️ 表名：用户稿逻辑名 vs 数据字典实际名

用户稿 §15.2 列了 17 个 `engine_*` 逻辑实体名，**其中 13 个与数据字典实际表名不同**：

| 用户稿逻辑名 | **数据字典实际表名** |
|---|---|
| `engine_execution` | ✅ 一致 |
| `engine_execution_step` | **`engine_step`** |
| `engine_execution_attempt` | **不存在**（attempt 是 `engine_execution.attempt_no` + `engine_step.attempt`） |
| `engine_checkpoint` | ✅ 一致 |
| `engine_execution_event` | **`engine_event`** |
| `engine_inbox` | ✅ 一致 |
| `engine_outbox_event` | **`engine_outbox`** |
| `engine_provider_call` | **不存在**（`engine_usage_event` 承载 usage fact） |
| `engine_usage_fact` | **`engine_usage_event`** |
| `engine_document_processing` | **`document_processing_task`** |
| `engine_document_chunk` | **`document_chunk`** |
| `engine_index_generation` | **不存在**（generation 存于 `document_chunk.generation_id` / `embedding_record.generation_id` / `ai_knowledge_base.active_generation_id`） |
| `engine_vector_record` | **`embedding_record`** |
| `engine_tool_execution` | **`tool_execution`** |
| `engine_workflow_execution` | **`workflow_execution`** |
| `engine_memory_record` | **`memory_record`** |
| `engine_evaluation_result` | **`evaluation_result`** |

**处理**：**本文 §15.2 一律使用数据字典实际表名**，用户稿逻辑名标注为"待阶段三确认是否新增"。

> 理由：`数据字典` 是**表结构唯一真源**（`DOC-001`）。若架构文档使用不同表名，阶段三 DDL 会出现两套命名。

**登记 `DEP-PRD-114`**。

---

## 24A. 与 ARCH-005 的一致性修订记录（2026-12-14）

> 与 `ARCH-002` §24A 对称。逐项记录：原文依据 / 冲突位置 / 修订内容 / 影响引用 / 关闭条件。

### 24A.1 Outbox / Inbox 归属

| 项 | 内容 |
|---|---|
| **原文依据** | `ARCH-005` V2.1 §3.1：「**双后端独立 Outbox + 双后端独立 Inbox**；**Python Outbox/Inbox 在 `ai_engine_db`**；物理表由基础设施组件唯一维护，不归任何业务模块」 |
| **冲突位置** | §15.2 实体表已列 `engine_outbox`/`engine_inbox`，但**未说明归属**；§16.5 原只写「Relay 独立发送消息」 |
| **修订内容** | ① §2.3 进程架构已标「Outbox Relay（见 ARCH-005 §3.1 归属）」<br>② §16.5 补「**Python Relay 的发布职责边界**」表（允许/禁止写入 `engine_outbox`）<br>③ §16.5 补「**Python 不得直接写 `platform_outbox`**」跨库红线 |
| **影响引用** | 无外部引用 |
| **关闭条件** | ✅ 已补；✅ 表名用实际名 `engine_outbox`/`engine_inbox` |

### 24A.2 `engine_outbox` 是否需要保留 ⭐

> **用户明确要求核对此点。**

| 项 | 内容 |
|---|---|
| **结论** | **必须保留，不可合并到 `platform_outbox`。** |
| **依据 1** | `ARCH-005` §3.7 红线第 3 条：「**两个后端共用一个 Outbox 表** → 破坏本地事务边界」 |
| **依据 2** | `ARCH-005` §4.2：「**业务数据与 Outbox 必须同库**」。Python 的业务数据（Execution/Step/Checkpoint）在 `ai_engine_db`，因此 Outbox **必须在同一库** |
| **依据 3** | `ADR-203` §7.1「禁止直接跨库读取」+ §4.3 两库边界 |
| **若合并的后果** | ①Python 需跨库写 `platform_db` → 违反 `ADR-203`；②Python 的本地事务无法覆盖远程库 → **Outbox 与业务数据失去原子性**，这正是 Outbox 模式要解决的核心问题 |
| **状态** | ✅ **保留确认**，无需修改 |

### 24A.3 事件生产与消费职责

| 项 | 内容 |
|---|---|
| **原文依据** | `ARCH-005` §3.4（Python Outbox 只发 Python 事实）+ §3.6（Python Inbox 消费 Java 命令） |
| **冲突位置** | §16.2 结果事件清单与 §16.1 命令清单**方向正确**，但未标注「不得反向」 |
| **修订内容** | §16.5 新增边界表，明确 6 类允许 / 4 类禁止 |
| **影响引用** | 无 |
| **关闭条件** | ✅ 已补 |

### 24A.4 与 ARCH-002 的冲突消除

| 项 | 内容 |
|---|---|
| **潜在冲突** | ARCH-002 §7.2 曾把 `platform_outbox`/`platform_inbox` 列为 Task 模块；ARCH-003 若也把 `engine_outbox` 列为某模块，会形成**两侧不对等** |
| **实际状态** | ARCH-003 §15.2 未指定模块归属，仅列「分类 → 表名」；§16.5 现明确由基础设施组件维护 |
| **两侧对称性** | ✅ **已对称**：ARCH-002 §7.2 与 ARCH-003 §16.5 都改为「基础设施组件维护，业务模块经 Port 写入」 |
| **关闭条件** | ✅ 无冲突 |

### 24A.5 本章待办（2 项）

| # | 待办 | 原因 |
|---|---|---|
| 1 | `engine_outbox`/`engine_inbox` 在 Python 侧的**实现位置**（`infrastructure/messaging` 内 vs 独立包） | 对齐 ARCH-002 §24A.6 待办 2 |
| 2 | Outbox 状态名以 `ADR-208` 五态为准后，`engine_outbox.status` 的 CHECK 约束须相应调整 | 同 `DEP-ARCH-011` |

> **登记为 `DEP-ARCH-018`（见 `DOC-002`）。**

---

## 25. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V2.0 | 2026-12-10 | 初版（约 3.7KB / 45 行，原文件名已废弃） | 历史基线 |
| **V2.1** | **2026-12-14** | **按 `文档索引` #12 计划升级为 `ARCH-003` 并改名**；新增技术栈/工程目录/进程架构/12 模块/API/Execution Runtime/Model Gateway/Prompt/Document/Retrieval-RAG/Agent/Tool-MCP/Workflow/Memory/Evaluation/持久化/MQ/安全/恢复/可观测/测试/实施/验收/关联；**原 V2.0 六节核心内容全部保留并入各章**；**修正用户稿四处与既有裁定不一致**（Execution 9 态、Checkpoint 字段、表名 13 处、`heartbeat_at`）| **DRAFT** |
| **V2.2** | **2026-12-15** | ① **§6.4 扩写为 6.4.1~6.4.5「模型路由降级策略矩阵」**：候选集 8 层收敛顺序（空集直接失败）；**降级决策矩阵 D1~D8**（限流/5xx/超时/超长/能力/Provider 故障/价格/链式）；**必须失败的 8 场景**（认证失败与参数错误**绝不降级掩盖**、内容安全拒绝不得降级到更宽松模型）；降级与 Attempt/`UNKNOWN` 的关系（一次降级一条 Attempt、前序 `UNKNOWN` 不因后续成功消除）；降级可观测性（降级率异常本身即告警项）。② **§13 扩写为完整 9 节 Memory 章节**：三层记忆模型（L1 即时上下文/L2 会话记忆/L3 长期记忆）、上下文压缩 4 优先级策略 + 5 项禁止、**Memory 四维隔离**（租户/用户/会话/资源 ACL，且必须 ANN 前过滤）、生命周期与保留（P0 的 L3 仅显式写入、保留不设固定天数、L3 不得长于来源会话）、衰减仅排序因子不作删除依据、删除 6 步 + 恢复 3 项强制检查、Memory 与 Run 绑定（使用冻结的 Memory Policy 版本）、9 项验收要点。③ 新增 §24B「下游 DB 设计必须承接的实体清单（Python 侧）」 | **DRAFT** |

> **V2.0 保留内容核对**：原 §1 执行模块（10 模块）→ §3.1；原 §2 API 与 Worker → §4/§5；原 §3 LangGraph 边界 → §10.4；原 §4 数据层 → §15；原 §5 Provider/事件/秘密 → §6/§16；原 §6 当前边界 → §22。

---

## 24B. 下游 DB 设计必须承接的实体清单（Python 侧）

> **本节用途**：DB 详细设计阶段逐项核对，避免漏建。实体真源为 `数据字典` §3；本节只列**归属 Python `ai_engine_db`** 的实体与设计要点，不重复字段定义。

### 24B.1 执行与状态域（`数据字典` §3 已定）

`engine_execution` / `engine_step` / `engine_checkpoint` / `engine_event`。

**设计要点**：
- `engine_execution` 的 `lease_owner`/`lease_until`/`fencing_token` 是 **Worker 租约与旧 token 拒绝**的载体（`ADR-208` §12.4）。
- `attempt_no` 语义见 `数据字典` §4.6（**重试递增，不等同 `engine_step.attempt`**）。
- `engine_checkpoint` **禁止**存 Key / 长期授权 token；`graph_version` 是恢复兼容判据（`ARCH-013` §14.3）。
- `engine_event.event_seq` **在 checkpoint 事务内分配**，先落库后传（SSE 游标不可丢）。

### 24B.2 消息可靠性域

`engine_outbox` / `engine_inbox`。

**设计要点**：
- `engine_outbox` 含 `lease_owner`/`lease_until`/`fencing_token`/`retry_count`/`last_error`，Relay 抢占用**单语句 CAS**（`SPEC-CONC-001` C5）。
- `engine_inbox` UK `tenant,command,producer`；**同 command 不同 hash 必须拒绝**——这是 Manifest 篡改重放的检测点（`ARCH-013` §13.3）。
- ⚠️ `engine_inbox` UK 与 `platform_inbox` UK（`tenant,event,producer`）**不等价**，须在阶段三统一（`ARCH-005` §26.2）。

### 24B.3 文档与索引域（`ARCH-012`）

`document_processing_task` / `document_chunk` / `embedding_record` / `retrieval_record`。

**设计要点**：
- `document_processing_task` 按 `commandId` 幂等；`manifest_json` 为处理任务的 manifest 快照。
- `document_chunk` UK `tenant,generation,chunk_key`；`locator` 保真实页码/标题，**不伪造**。
- `embedding_record` UK `tenant,chunk,profile,generation`；**不同 `dimensions`/`profile_hash` 不得混入同一物理 Vector 索引**。
- `retrieval_record.execution_id` **可空**——独立检索合法（`DEC-RAG-001` ③）。

### 24B.4 Agent / Tool / Workflow 域

`agent_execution` / `agent_execution_step` / `tool_execution` / `workflow_execution` / `workflow_node_execution`。

**设计要点**：
- `tool_execution` UK `tenant,execution,logicalcall`；`status` 必须能表达 **`UNKNOWN`**（不可折叠为 `FAILED`）。
- `tool_execution.business_key` + `external_request_id` 支撑外部副作用核验。
- `workflow_execution.definition_hash` 固定原版本——恢复必须匹配（`ARCH-013` §14.2）。

### 24B.5 会话与记忆域（本轮 §13 扩写的落点）

`conversation_context` / `engine_message` / `memory_record`。

**设计要点**：
- `engine_message` UK `tenant,context,seq`，`tool_call_id` 支撑 **Tool Call/Result 配对完整性**（§13.2）。
- `memory_record.acl_epoch` —— **这是记忆失效的载体**：ACL 变更后 epoch 不匹配则记忆不可用（§13.5）。
- `memory_record.expires_at` —— 生命周期载体；**L3 记忆不得长于来源会话保留期**（§13.6）。
- ⚠️ 记忆向量检索**必须带 tenant/user/acl_epoch 前置过滤**，不能 ANN 后再过滤（`ARCH-007` §9.2）。

### 24B.6 事实上报域

`engine_usage_event` / `evaluation_result`。

**设计要点**：
- `engine_usage_event` 是**原始事实**，不是第二账本（唯一账本在 Java `ai_usage_record`）。
- UK `tenant,call,attempt` —— 每次 Provider Attempt 一条，**降级产生的每次 Attempt 都必须独立记录**（§6.4.4）。
- `evaluation_result` UK `tenant,job,case,metricversion`；结果报 Java 投影。

### 24B.7 必须核对的三项一致性

| # | 核对项 | 依据 |
|---|---|---|
| 1 | `engine_inbox` UK 与 `platform_inbox` UK 差异 | `ARCH-005` §26.2 |
| 2 | Outbox 状态名（`ADR-208` 五态）与 CHECK 约束 | `DEP-ARCH-011` |
| 3 | Python 侧不得出现 `platform_*` 前缀表（跨库红线） | `ADR-203` |

---

## 26. 文档状态声明

ARCH-003 V2.2-DRAFT 描述 Python AI Engine 的**目标架构**。

**本文不代表**：目标工程已迁移完成 / LangGraph 已实际接入 / Provider 已全部真实适配 / PostgreSQL 和 pgvector 已完成生产验证 / Worker 租约与 Checkpoint 已实现 / RAG 已完成 ANN 前 ACL 验收 / Tool 审批和外部副作用已通过安全测试 / Workflow 已具备完整持久执行能力。

> **所有完成状态必须由真实代码、数据库迁移、正负测试、集成验证和故障演练证明。**

如本文与 V2.0-DUAL 职责边界、`数据字典`、`API契约` 或已确认架构决策冲突，**必须先登记冲突，明确原文依据和影响范围，再修改权威文档**。
**不得静默改变 Java / Python 唯一真源。**

**ARCH-003 完成标准：架构设计完整、职责边界明确、后续数据库和 API 设计可以据此展开；不以代码实现完成作为本文档的完成条件。**

---

## 附录：四个必须落实的检查点（承接原稿）

| 检查项 | 必须明确的内容 | 本文对应 | 状态 |
|---|---|---|---|
| **Execution Runtime** | Agent/Workflow/Document/Evaluation 如何复用统一执行基础设施 | §5.3 Execution 类型 + Handler 分离 | ✅ 已定 |
| **Checkpoint** | LangGraph Checkpoint 与平台 Execution/Event 的持久化一致性 | §10.4 四层映射 + §5.7 | ⚠️ 字段待阶段三（`DEP-PRD-113`） |
| **RAG 权限** | ANN 前过滤如何真正落实到 PostgreSQL 查询 | §9.4 + `ADR-210` + `数据字典` §4 | ✅ 已定（实现待验） |
| **Tool 副作用** | `UNKNOWN` 如何核验、恢复和避免重复执行 | §11.5 + `tool_execution.logical_call_id` | ✅ 已定（实现待验） |

> 这四项会直接影响后续**数据库结构、接口契约和测试设计**。