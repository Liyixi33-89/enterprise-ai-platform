# ARCH-009：可观测性、执行追踪与审计架构设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-009** |
| 文档版本 | **V1.0-DRAFT** |
| 所属阶段 | **第二阶段：系统架构设计** |
| 架构基线 | V2.0-DUAL |
| 文档状态 | 待架构评审 |
| 上游文档 | ARCH-001、ARCH-002、ARCH-003、ARCH-005、ARCH-007、ARCH-008 |
| **真源依赖** | **`ADR-203`（双库隔离）、`ADR-206`（Delegation）、`ADR-208`（Task/Outbox/Inbox）、`SPEC-STATE-001`（状态机拼写）、`PRD-12`（监控/告警/审计）、`PRD-16`（Usage 计量）、`PRD-17`（数据生命周期）、`PRD-10`（Run/Attempt/事件身份）、`API契约`（事件 Envelope）、`数据字典`（usage 表/audit 表）** |
| 关联需求 | PRD-06、PRD-07、PRD-08、PRD-09、PRD-10、PRD-11、PRD-12、PRD-13、PRD-15、PRD-16、PRD-17 |
| 建立日期 | 2026-12-14 |

> ### ⚠️ 文档编号第三轮偏离（必读）
>
> `总体架构` §14 原规划 **ARCH-009 = 文件与对象存储架构**、**ARCH-010 = 可观测性与故障恢复架构**。
>
> 本轮用户要求 **ARCH-009 = 可观测性、执行追踪与审计架构设计**。
>
> 这是**连续第三轮**编号偏离（前两轮见 ARCH-007、ARCH-008 头部说明）。**处置**：本文占用 ARCH-009；**文件与对象存储架构顺延至 ARCH-010**；ARCH-011（Manifest，固定位）与 ARCH-012（部署拓扑）不变。
>
> | 编号 | 本轮起生效 | 上一版 |
> |---|---|---|
> | **ARCH-009** | **可观测性、执行追踪与审计** | 文件与对象存储 |
> | **ARCH-010** | **文件与对象存储** | 可观测性与故障恢复 |
> | **ARCH-011** | 配置版本与运行 Manifest（固定位，不变） | 同左 |
> | **ARCH-012** | 部署拓扑与容量 | 同左 |
>
> 已登记 `DEP-ARCH-031`，`总体架构` §14 表已同步。

> ### 本文定位（必读）
>
> **本文不是 Trace / Usage / Audit 的第二次定义。**
>
> | 已有真源 | 覆盖内容 |
> |---|---|
> | **`ADR-208`** | **Task / Execution / Outbox / Inbox 状态机与可靠投递** |
> | **`SPEC-STATE-001`** | **全平台状态机总表与拼写（`SUCCESS`/`CANCELED`）** |
> | **`PRD-12`** | **监控、日志、指标、告警、审计的业务需求与告警级别** |
> | **`PRD-16`** | **Usage 计量、`PROVIDER`/`ESTIMATED`/`UNKNOWN` 三态、唯一账本、对账** |
> | **`PRD-17`** | **数据生命周期、保留与删除治理** |
> | **`ADR-203`** | **双库隔离（Java 不直读 `ai_engine_db`、Python 不直写 `platform_db`）** |
> | **`ADR-206`** | **Delegation 字段与 Trace 不得作为授权凭证** |
> | **`ARCH-005`** | **双后端通信、Outbox/Inbox 所有权** |
> | **`API契约`** | **事件 Envelope、`UsageMeasured`、`runtime-events`、`reconciliation`** |
>
> **本文职责**：把分散在上述文档中的**观测、追踪、计量、审计约束串成一套跨服务统一观测体系**，并补足它们在**链路关联、三层观测、告警治理、SLO、多租户观测隔离**维度的空缺。
>
> **凡与上述真源冲突，以真源为准。**

> ### V1.0 修正了 3 处真源冲突
>
> 用户稿在**告警级别**、**Usage 来源分类**、**状态值拼写**三处与既有真源不一致。详见 §26。

---

# 1. 文档目的

本文定义企业级 AI Agent / RAG 平台的可观测性、执行追踪与审计架构，解决以下问题：

1. 如何追踪一次用户请求从 React 到 Java，再到 Python AI Engine 的完整执行过程。
2. 如何追踪 Agent、Workflow、Tool、RAG、Embedding、Rerank、模型调用等内部执行步骤。
3. 如何关联 Java Platform 和 Python AI Engine 中独立产生的执行记录。
4. 如何统一日志、指标、Trace、事件和审计记录的关联关系。
5. 如何准确记录模型调用次数、Token、费用及执行状态。
6. 如何区分业务审计记录、技术运行日志和 AI 执行事件。
7. 如何在多租户环境中保证观测数据的访问隔离。
8. 如何满足数据保留、删除、脱敏和审计追溯要求。
9. 如何定位跨服务调用、消息投递、模型调用和 Tool 执行故障。
10. 如何建立可验证的监控指标、告警规则和服务可靠性目标。

本文的目标不是单纯引入日志系统，而是建立一套跨服务、跨执行阶段、跨数据库的统一观测体系。

# 2. 架构设计原则

## 2.1 核心原则

| 原则      | 说明                       |
| ------- | ------------------------ |
| 统一关联    | 所有跨服务执行必须能够通过统一标识关联      |
| 数据归属明确  | 谁产生业务事实，谁负责持久化该事实        |
| 执行与审计分离 | 技术运行日志不能代替业务审计           |
| 计量事实可追溯 | 原始 Usage 事实与最终计费账本分离     |
| 最小必要采集  | 不收集无必要的敏感内容              |
| 多租户隔离   | 观测数据必须遵循租户和授权边界          |
| 异步解耦    | 避免观测系统故障直接影响核心执行         |
| 可重放核查   | 重要业务事实具有可验证的来源和版本        |
| 不承诺绝对实时 | 明确采集、传输和聚合延迟             |
| 不伪造完整性  | 缺失数据、UNKNOWN 和采集失败必须显式表达 |

## 2.2 观测数据分类

平台将观测数据划分为六类：

| 类型              | 主要用途                     | 主要生产方             |
| --------------- | ------------------------ | ----------------- |
| Trace           | 跨服务请求链路追踪                | Java、Python、消息消费者 |
| Log             | 技术运行日志                   | Java、Python、基础设施  |
| Metric          | 系统性能与业务指标                | Java、Python、基础设施  |
| Execution Event | Agent/Workflow/Tool 执行事件 | Python            |
| Audit Record    | 用户操作、权限和治理审计             | Java              |
| Usage Fact      | 模型调用及资源消耗原始事实            | Python            |

上述数据可以共享关联标识，但不能因为统一展示就混淆数据所有权。

# 3. 总体架构

## 3.1 逻辑架构

```
                         React
                           |
                           v
                  Java Public API
                           |
                +----------+----------+
                |                     |
                v                     v
          Trace / Log             Audit
                |                     |
                v                     v
          Java Observability    Java Audit Service
                |                     |
                v                     v
             platform_db          Audit Records
                |
                v
          Delegation / Run
                |
                v
           Python AI Engine
                |
       +--------+---------+----------------+
       |        |         |                |
       v        v         v                v
     Agent   Workflow    RAG              Tool
       |        |         |                |
       +--------+---------+----------------+
                |
                v
         Execution Events
                |
                +-------------------+
                |                   |
                v                   v
              Trace              Usage Facts
                |                   |
                v                   v
          Python Observability  Python Usage Store
                |                   |
                v                   v
             Logs/Metrics        engine_outbox
                                    |
                                    v
                               Message Broker
                                    |
                                    v
                              Java Consumer
                                    |
                                    v
                              Usage Ledger
                                    |
                                    v
                              Billing / Reports

       Java / Python / Infrastructure
                    |
                    v
           Unified Observability
           Logs / Metrics / Traces
                    |
                    v
           Monitoring / Alerting
```

该图表示逻辑数据流，不代表必须部署成独立物理服务。

## 3.2 三层观测体系

### 第一层：基础设施观测

负责：

- CPU、内存、磁盘。
- 网络流量。
- 容器和进程状态。
- 数据库连接池。
- 数据库慢查询。
- 消息队列积压。
- Worker 数量及运行状态。

### 第二层：应用运行观测

负责：

- HTTP 请求。
- RPC 调用。
- 消息生产和消费。
- 数据库事务。
- 缓存访问。
- 线程池及任务队列。
- 模型服务调用。
- 外部 API 请求。

### 第三层：AI 业务执行观测

负责：

- Agent Run。
- Workflow Run。
- Workflow Node。
- Tool Invocation。
- MCP Invocation。
- Retrieval。
- Embedding。
- Rerank。
- LLM Invocation。
- Checkpoint。
- Resume。
- Approval。
- Usage Fact。

三层观测必须能够通过统一标识进行关联。

# 4. 核心标识体系

## 4.1 标识定义

| 标识                 | 说明                     | 生成或归属方   |
| ------------------ | ---------------------- | -------- |
| tenant_id          | 租户标识                   | Java     |
| user_id            | 用户标识                   | Java     |
| request_id         | 一次入口请求标识               | Java     |
| trace_id           | 分布式追踪标识                | Trace 系统 |
| span_id            | 单个追踪片段标识               | Trace 系统 |
| conversation_id    | 会话标识                   | Java     |
| run_id             | 一次 Agent/Workflow 运行标识 | Java     |
| execution_id       | Python 执行实例标识          | Python   |
| step_id            | 执行步骤标识                 | Python   |
| attempt_id         | 步骤执行尝试标识               | Python   |
| tool_invocation_id | Tool 调用标识              | Python   |
| model_call_id      | 模型调用标识                 | Python   |
| event_id           | 执行事件标识                 | 事件生产方    |
| message_id         | 消息标识                   | 消息生产方    |
| audit_id           | 审计记录标识                 | Java     |
| usage_fact_id      | 原始 Usage 事实标识          | Python   |
| ledger_entry_id    | 正式计量账本记录标识             | Java     |

## 4.2 标识约束

1. `tenant_id` 必须由可信身份上下文提供，不允许直接信任客户端请求参数。
2. `user_id` 必须与 Java 授权上下文一致。
3. `request_id` 用于入口请求关联，不得替代 `trace_id`。
4. `trace_id` 负责技术链路关联，不得作为业务权限凭证。
5. `run_id` 是一次业务执行的稳定标识。
6. `execution_id` 标识 Python 侧实际执行实例。
7. `step_id` 标识逻辑执行步骤。
8. `attempt_id` 标识一次具体执行尝试。
9. 重试时必须生成新的 `attempt_id`。
10. 同一个业务 Run 可以包含多个 Execution、Step 和 Attempt。
11. `event_id` 必须全局唯一或在其定义的唯一性范围内唯一。
12. `usage_fact_id` 必须支持消息重复投递后的幂等处理。

## 4.3 Trace 与 Run 的关系

Trace 和 Run 不是一一对应关系。

例如：

- 一个用户请求可能创建一个 Run。
- 一个 Run 可能跨越多个 HTTP 请求。
- 一个 Run 可能经历多次暂停和恢复。
- 每次恢复都可能产生新的 Trace。
- 一次异步消息消费可能形成独立 Trace。
- 多个 Trace 通过 `run_id` 进行业务关联。

因此：

**Trace 负责技术调用链，Run 负责业务执行生命周期。**

不能通过一个长期运行的 Trace 代替 Run 的完整生命周期记录。

# 5. 分布式追踪架构

## 5.1 追踪范围

至少覆盖以下链路：

```
React
  |
  v
Java API
  |
  v
Authorization
  |
  v
Run Creation
  |
  v
Manifest Resolution
  |
  v
Python Execute API
  |
  v
Agent Runtime
  |
  +---- Workflow
  |       |
  |       +---- Node
  |
  +---- Retrieval
  |       |
  |       +---- Embedding
  |       +---- Vector Search
  |       +---- Rerank
  |
  +---- Tool Dispatcher
  |       |
  |       +---- MCP Adapter
  |
  +---- LLM Invocation
  |
  v
Execution Result
  |
  v
Java State Projection
  |
  v
React
```

## 5.2 Trace 传播

Java 与 Python 之间通过标准化追踪上下文传播。

需要传递：

- `traceparent`。
- `tracestate`（如使用）。
- `request_id`。
- `run_id`。
- 必要的业务关联字段。

禁止：

- 把完整 Delegation Token 写入日志。
- 将用户输入全文放入 Trace Attribute。
- 将模型 API Key 放入 Span。
- 将完整模型输出默认写入 Span。
- 使用 `trace_id` 进行授权决策。

## 5.3 异步消息追踪

消息生产方应在消息头中传播追踪上下文。

消息消费者：

1. 读取消息追踪上下文。
2. 创建 Consumer Span。
3. 关联原始 Producer Span。
4. 记录 `message_id`、`event_id`。
5. 记录消费结果。
6. 记录重试、死信或终态失败。

对于长时间异步处理，应使用消息关联关系，而不是强制要求所有消费者 Span 始终保持同一条父子链。

## 5.4 Trace 采样

建议采用分级采样：

| 链路类型        | 采样策略            |
| ----------- | --------------- |
| 普通成功请求      | 可采用概率采样         |
| 慢请求         | 提高保留概率          |
| 异常请求        | 优先保留            |
| 高风险 Tool 调用 | 重点保留            |
| 权限拒绝        | 保留安全事件及必要 Trace |
| 高费用模型调用     | 按策略保留           |
| 开发和测试环境     | 可提高采样率          |

必须注意：

Trace 采样不能影响审计记录和 Usage Fact 的完整性。

即使某条 Trace 未被采样，也必须保留规定的业务审计和计量事实。

# 6. 日志架构

## 6.1 日志分类

| 日志类型            | 内容            |
| --------------- | ------------- |
| Access Log      | HTTP 请求与响应状态  |
| Application Log | 应用程序运行信息      |
| Security Log    | 权限拒绝、身份校验失败等  |
| Execution Log   | AI 执行阶段状态     |
| Integration Log | 外部服务和模型服务调用结果 |
| Database Log    | 慢查询、连接异常      |
| Message Log     | 消息生产、消费、重试结果  |
| Audit Log       | 业务操作和治理审计     |

Audit Log 与 Application Log 必须逻辑分离。

## 6.2 结构化日志字段

建议统一以下字段：

```
{
  "timestamp": "2026-12-14T10:00:00Z",
  "level": "INFO",
  "service": "python-ai-engine",
  "environment": "production",
  "tenant_id": "tenant_123",
  "request_id": "req_123",
  "trace_id": "trace_123",
  "run_id": "run_123",
  "execution_id": "exec_123",
  "step_id": "step_123",
  "attempt_id": "attempt_123",
  "event_type": "MODEL_CALL_COMPLETED",
  "status": "SUCCESS",
  "duration_ms": 1250,
  "error_code": null
}
```

以上为字段结构示例，不代表真实租户或真实运行数据。

## 6.3 日志级别

| 级别    | 使用范围             |
| ----- | ---------------- |
| TRACE | 极细粒度诊断信息，仅受控环境使用 |
| DEBUG | 调试信息             |
| INFO  | 正常业务运行信息         |
| WARN  | 可恢复异常、降级和风险提示    |
| ERROR | 当前操作失败           |
| FATAL | 进程或核心服务无法继续运行    |

不得通过大量 ERROR 日志掩盖正常业务状态。

例如：

- 用户主动取消：不应自动记为系统 ERROR。
- 权限拒绝：属于安全事件，不等于系统故障。
- Tool 执行结果 UNKNOWN：属于需要重点调查的执行状态。
- 消息重复投递后幂等成功：应记录重复消费指标，不应简单视为业务失败。

## 6.4 敏感数据处理

默认禁止记录：

- 密码。
- API Key。
- Provider Secret。
- Access Token。
- Refresh Token。
- Delegation Token。
- 数据库连接密码。
- 完整身份证件信息。
- 未脱敏的个人敏感信息。
- 未经授权的文档全文。
- 用户上传文件的原始内容。
- 完整 Prompt 和模型响应正文。

确有诊断需要时，必须经过专门的权限控制、脱敏、访问审计和保留策略。

## 6.5 AI 推理内容边界

可观测性系统不以收集模型完整内部推理过程为目标。

应记录：

- 使用的 Prompt Template 版本。
- 使用的模型和模型配置版本。
- 关键执行阶段。
- 结构化决策结果。
- Tool 调用意图类型。
- Tool 调用参数摘要（经过脱敏）。
- Tool 执行结果状态。
- 失败原因代码。
- 最终输出元数据。

不得将模型内部隐藏推理过程、完整私密 Chain-of-Thought 作为常规日志或审计内容。

# 7. 指标监控架构

## 7.1 基础设施指标

| 指标                | 说明            |
| ----------------- | ------------- |
| cpu_usage         | CPU 使用率       |
| memory_usage      | 内存使用率         |
| disk_usage        | 磁盘使用率         |
| network_io        | 网络流量          |
| db_connections    | 数据库连接数        |
| db_pool_wait      | 数据库连接等待       |
| db_slow_queries   | 慢查询数量         |
| mq_backlog        | 消息积压          |
| mq_consumer_lag   | 消费延迟          |
| worker_active     | 活跃 Worker 数量  |
| worker_queue_size | Worker 排队任务数量 |

## 7.2 Java Platform 指标

重点监控：

- API 请求总量。
- API 成功率。
- API P95/P99 延迟。
- 授权检查失败率。
- Delegation 签发失败率。
- Run 创建失败率。
- Run 状态同步延迟。
- Outbox 待发送数量。
- Inbox 重复消费数量。
- Usage 账本入账延迟。
- 审批处理延迟。
- 删除任务处理延迟。

## 7.3 Python AI Engine 指标

重点监控：

- Execution 创建数量。
- Execution 成功率。
- Execution 失败率。
- Execution UNKNOWN 数量。
- Agent Run 延迟。
- Workflow Run 延迟。
- Tool 调用成功率。
- Tool 调用 UNKNOWN 数量。
- MCP 调用失败率。
- Retrieval 延迟。
- Embedding 延迟。
- Rerank 延迟。
- LLM 调用延迟。
- LLM 超时率。
- Model Provider 错误率。
- Checkpoint 创建失败率。
- Resume 成功率。
- Worker Lease 过期数量。
- Fencing 拒绝数量。

## 7.4 AI 业务指标

| 指标                     | 说明              |
| ---------------------- | --------------- |
| ai_run_total           | AI Run 总数       |
| ai_run_success_total   | 成功 Run 数量       |
| ai_run_failed_total    | 失败 Run 数量       |
| ai_run_unknown_total   | UNKNOWN Run 数量  |
| ai_run_duration        | Run 执行时长        |
| llm_request_total      | 模型调用次数          |
| llm_input_tokens       | 输入 Token        |
| llm_output_tokens      | 输出 Token        |
| llm_cost_estimate      | 估算模型费用          |
| tool_invocation_total  | Tool 调用次数       |
| retrieval_result_count | 检索结果数量          |
| retrieval_duration     | 检索耗时            |
| workflow_node_failure  | Workflow 节点失败次数 |
| approval_wait_duration | 审批等待时长          |

上述指标用于观测和分析，不直接替代正式计费账本。

## 7.5 高基数标签控制

禁止直接将以下字段作为常规 Metric Label：

- tenant_id。
- user_id。
- run_id。
- trace_id。
- conversation_id。
- document_id。
- tool_invocation_id。
- model_call_id。

原因：

这些字段数量可能无限增长，容易造成监控系统高基数问题。

处理方式：

- Metric 保留低基数维度。
- Trace 保存详细关联字段。
- 日志保存必要的业务标识。
- 审计记录保存完整业务主体。
- 业务分析通过受控查询完成。

# 8. AI 执行事件架构

## 8.1 事件分类

Python AI Engine 至少需要产生以下事件。

### Run 事件

- RUN_CREATED
- RUN_STARTED
- RUN_PAUSED
- RUN_RESUMED
- RUN_CANCEL_REQUESTED
- RUN_CANCELED
- RUN_SUCCEEDED
- RUN_FAILED
- RUN_UNKNOWN

### Step 事件

- STEP_STARTED
- STEP_COMPLETED
- STEP_FAILED
- STEP_SKIPPED
- STEP_RETRIED

### Tool 事件

- TOOL_INVOCATION_STARTED
- TOOL_INVOCATION_COMPLETED
- TOOL_INVOCATION_FAILED
- TOOL_INVOCATION_UNKNOWN
- TOOL_APPROVAL_REQUIRED
- TOOL_APPROVAL_CONSUMED
- TOOL_APPROVAL_REJECTED

### Model 事件

- MODEL_CALL_STARTED
- MODEL_CALL_COMPLETED
- MODEL_CALL_FAILED
- MODEL_CALL_TIMEOUT

### RAG 事件

- RETRIEVAL_STARTED
- RETRIEVAL_COMPLETED
- EMBEDDING_COMPLETED
- RERANK_COMPLETED
- INDEX_GENERATION_SELECTED

### 恢复事件

- CHECKPOINT_CREATED
- CHECKPOINT_RESTORED
- LEASE_ACQUIRED
- LEASE_EXPIRED
- FENCING_REJECTED

> ⚠️ **状态拼写与 `SPEC-STATE-001` 对齐**：上述事件类型名中的 `RUN_CANCELED` 采用**单 L**，与全平台统一裁定一致（`SPEC-STATE-001` §2.2）；`RUN_SUCCEEDED` 为事件类型名，其 payload 内的 `status` 字段应使用 `SUCCESS`（终态统一拼写，`SPEC-STATE-001` §3.1）。事件类型名与状态值分属两层，不得混用。

## 8.2 事件公共字段

建议结构：

```
{
  "event_id": "evt_123",
  "event_type": "TOOL_INVOCATION_COMPLETED",
  "event_version": 1,
  "tenant_id": "tenant_123",
  "run_id": "run_123",
  "execution_id": "exec_123",
  "step_id": "step_123",
  "attempt_id": "attempt_123",
  "occurred_at": "2026-12-14T10:00:00Z",
  "producer": "python-ai-engine",
  "trace_id": "trace_123",
  "payload": {}
}
```

实际事件必须遵循事件 Schema 管理规范。

## 8.3 事件与日志的区别

| 比较项    | Execution Event | Application Log |
| ------ | --------------- | --------------- |
| 目的     | 描述业务执行事实        | 描述程序运行情况        |
| Schema | 强约束             | 相对灵活            |
| 版本     | 必须版本化           | 可采用日志格式版本       |
| 持久化    | 关键事件需要持久化       | 根据日志策略采集        |
| 幂等     | 必须支持            | 不保证             |
| 消费     | 可驱动状态投影         | 主要用于诊断          |
| 审计     | 部分事件可作为审计证据     | 不能代替审计          |

不能通过解析普通文本日志构建正式 Run 状态。

# 9. 审计架构

## 9.1 审计职责归属

Java Platform 是平台治理审计的唯一权威主体。

Python AI Engine 负责产生 AI 执行事实，并提供可关联的执行事件和证据。

| 审计领域                   | 负责方    |
| ---------------------- | ------ |
| 用户登录与身份变更              | Java   |
| 租户管理                   | Java   |
| RBAC/ACL 变更            | Java   |
| Provider 配置变更          | Java   |
| API Key 管理             | Java   |
| Model 配置变更             | Java   |
| Prompt 发布              | Java   |
| KB/Document 生命周期       | Java   |
| Agent/Tool/Workflow 发布 | Java   |
| 权限审批                   | Java   |
| Run 创建和取消授权            | Java   |
| Python 执行步骤            | Python |
| Tool 执行事实              | Python |
| 模型调用事实                 | Python |
| 原始 Usage 事实            | Python |
| 正式 Usage 账本            | Java   |
| 账单及费用调整                | Java   |
| 数据删除审批与完成确认            | Java   |

注意：

Python 产生的执行事实不能被描述为 Java 已经完成的业务审计操作。

Java 可以引用 Python 的执行事件和证据，但不能直接访问 `ai_engine_db`。

## 9.2 审计记录结构

Java 审计记录建议包含：

| 字段              | 说明       |
| --------------- | -------- |
| audit_id        | 审计记录 ID  |
| tenant_id       | 租户       |
| actor_type      | 操作者类型    |
| actor_id        | 操作者 ID   |
| action          | 操作类型     |
| resource_type   | 资源类型     |
| resource_id     | 资源 ID    |
| result          | 操作结果     |
| reason_code     | 原因代码     |
| request_id      | 请求 ID    |
| trace_id        | Trace ID |
| run_id          | 关联 Run   |
| occurred_at     | 操作发生时间   |
| source_service  | 来源服务     |
| before_snapshot | 必要的变更前摘要 |
| after_snapshot  | 必要的变更后摘要 |
| metadata        | 结构化附加信息  |

`before_snapshot` 和 `after_snapshot` 不应默认保存密钥或敏感内容。

## 9.3 审计事件不可混淆

以下状态必须明确区分：

- 请求已提交。
- 权限已校验。
- 审批已通过。
- 审批已消费。
- Tool 已开始执行。
- Tool 执行已成功。
- Tool 执行结果未知。
- 业务结果已确认。

审批通过不等于 Tool 已成功执行。

Tool 执行成功不等于下游业务已经完成全部处理。

## 9.4 审计完整性

重要审计记录需要满足：

1. 有唯一标识。
2. 有可信主体。
3. 有发生时间。
4. 有明确操作对象。
5. 有操作结果。
6. 有来源服务。
7. 有必要的关联标识。
8. 有受控的读取权限。
9. 有明确的保留策略。
10. 有防篡改或篡改检测机制。

是否采用哈希链、数字签名、WORM 存储等具体实现，列为待决策事项。

## 9.5 审计查询

审计查询至少支持：

- 按租户查询。
- 按操作者查询。
- 按资源查询。
- 按操作类型查询。
- 按时间范围查询。
- 按 Run 查询。
- 按 Trace 查询。
- 按执行结果查询。

所有查询必须执行 Java 侧权限校验。

不能因为用户持有 `trace_id` 或 `run_id` 就允许访问对应审计数据。

# 10. Usage 事实与计费观测

## 10.1 双层数据模型

平台必须明确区分：

**第一层：Python Raw Usage Fact**

记录模型服务实际返回或可确认的原始使用事实。

**第二层：Java Usage Ledger**

记录平台正式确认的计量账本及计费结果。

两者不是同一张表，也不能由同一个服务同时承担全部职责。

## 10.2 Python Raw Usage Fact

建议字段：

| 字段                  | 说明                   |
| ------------------- | -------------------- |
| usage_fact_id       | 原始事实 ID              |
| tenant_id           | 租户                   |
| run_id              | Run                  |
| execution_id        | Execution            |
| attempt_id          | Attempt              |
| model_call_id       | 模型调用                 |
| provider_code       | Provider             |
| model_code          | 模型                   |
| input_tokens        | 输入 Token             |
| output_tokens       | 输出 Token             |
| total_tokens        | 总 Token              |
| cached_tokens       | 缓存 Token             |
| usage_source        | Usage 来源             |
| usage_status        | 事实状态                 |
| occurred_at         | 发生时间                 |
| provider_request_id | Provider 请求 ID（受控保存） |

Usage 来源必须区分：

- `PROVIDER`：Provider 返回。
- `ESTIMATED`：平台估算。
- `UNKNOWN`：Provider 未返回、数据暂不可确认。

> ⚠️ **三态对齐 `PRD-16` §5.3**：用户稿「Provider 未返回」与「数据暂不可确认」是两个来源描述，但 `PRD-16` 已冻结 `usage_source` 为**三态**（`PROVIDER`/`ESTIMATED`/`UNKNOWN`）。「Provider 未返回」若无可估算依据即归 `UNKNOWN`，若有明确估算规则即归 `ESTIMATED`；**不新增第四态**。详见 §26.2。

不得把估算值伪装成 Provider 实际返回值。

## 10.3 Java Usage Ledger

Java 负责：

- 接收 Usage Fact。
- 验证来源和关联关系。
- 幂等处理。
- 执行价格版本匹配。
- 计算正式计费金额。
- 生成账本记录。
- 处理费用调整。
- 形成账单和报表。

## 10.4 UNKNOWN 处理

模型调用出现超时，不代表 Provider 一定没有处理请求。

因此：

- 不能将 UNKNOWN 直接记为零费用。
- 不能直接假定模型调用失败且无 Token 消耗。
- 应保留调用状态和 Usage 可确认程度。
- 后续可以通过 Provider 请求 ID 或可用对账机制补充事实。
- 未确认的计费事实必须保持可识别状态。

## 10.5 幂等约束

同一 `usage_fact_id` 重复投递不能重复生成正式账本。

Java 应使用明确的业务唯一键和数据库约束实现幂等。

不能只依赖消息队列不重复投递。

> 与 `PRD-16` FR-16-007 一致：相同 `eventId` + 相同内容返回已处理结果不重复入账；**相同 `eventId` + 不同内容必须识别为冲突并拒绝**。

## 10.6 计量完整性监控

至少监控：

- Python Usage Fact 产生数量。
- Usage Outbox 待发送数量。
- 消息发送失败数量。
- Java Inbox 消费失败数量。
- 重复消费数量。
- Usage 入账延迟。
- Usage 未关联 Run 数量。
- Usage 事实缺失数量。
- UNKNOWN Usage 数量。
- 对账差异数量。

# 11. Outbox / Inbox 与观测数据一致性

## 11.1 所有权原则

遵循 ARCH-005：

- 业务事实的拥有方负责 Outbox。
- 消费方负责 Inbox。
- 每个服务只在自己的数据库内维护事务一致性。
- MQ 是传输通道，不是业务事实唯一来源。
- 消息至少一次投递，消费者必须幂等。

## 11.2 Python 事件发送

Python 产生需要可靠传递给 Java 的执行事实时：

1. 在 `ai_engine_db` 内完成业务事实持久化。
2. 在同一事务内写入对应 Outbox。
3. Relay 异步投递消息。
4. Java Consumer 接收消息。
5. Java Inbox 执行幂等检查。
6. Java 更新本地状态投影或 Usage Ledger。

禁止 Python 直接写入 `platform_db`。

## 11.3 Java 事件发送

Java 产生需要可靠传递给 Python 的治理或执行指令时：

1. Java 在 `platform_db` 内完成业务事务。
2. 同一事务内写入 Java Outbox。
3. Relay 投递消息或触发服务调用。
4. Python 消费并执行。
5. Python 在本地持久化处理结果。

禁止 Java 直接写入 `ai_engine_db`。

## 11.4 观测系统故障

观测系统不可用时：

- 核心业务不能因为普通日志采集失败而全面中断。
- 关键执行事实必须优先保存在业务数据库。
- 审计写入失败时，受审计保护的高风险操作必须按安全策略拒绝执行或保持未完成状态。
- Usage Fact 不能因为外部监控系统不可用而丢失。
- 指标可以短暂缺失，但必须监控采集异常。
- Trace 丢失不能影响业务授权和执行正确性。

# 12. 运行状态与执行追踪视图

## 12.1 Run 详情视图

管理控制台建议提供 Run 详情：

- Run 基本信息。
- 租户及操作者。
- Agent / Workflow 版本。
- Manifest 版本和 Hash。
- 当前执行状态。
- 开始和结束时间。
- 执行耗时。
- 当前 Step。
- 失败原因。
- Usage 摘要。
- 关联 Trace。
- 关联审计记录。

访问必须经过 Java Public API 和当前授权检查。

## 12.2 执行时间线

建议按时间线展示：

```
Run Created
    |
    v
Authorization Checked
    |
    v
Execution Started
    |
    v
Agent Step Started
    |
    +---- Retrieval Started
    |          |
    |          +---- Embedding
    |          +---- Vector Search
    |          +---- Rerank
    |
    +---- Model Call
    |
    +---- Tool Invocation
    |          |
    |          +---- Approval
    |          +---- Tool Execution
    |
    v
Execution Completed
    |
    v
Usage Fact Produced
    |
    v
Java Ledger Updated
```

时间线中的事件应标记：

- 事件来源。
- 发生时间。
- 状态。
- 耗时。
- 是否重试。
- 是否存在不确定结果。

## 12.3 Trace 查询

管理人员可以从 Run 详情进入 Trace 查询。

但 Trace 查询只提供技术诊断能力，不自动授予查看文档正文、Prompt 正文或用户隐私内容的权限。

## 12.4 前端职责

React 负责：

- 运行状态展示。
- 执行时间线。
- 错误信息展示。
- Usage 摘要展示。
- 审计查询界面。
- Trace 查询入口。

React 不负责：

- 自行拼接 Java/Python 内部数据库。
- 直接读取 Python 内部执行 API。
- 自行计算正式计费账本。
- 自行判断用户是否有权访问某个 Run。

# 13. 告警体系

## 13.1 告警分类

| 分类   | 典型告警                 |
| ---- | -------------------- |
| 可用性  | API 不可用              |
| 性能   | P95/P99 延迟异常         |
| 执行   | Run 失败率升高            |
| 模型   | Provider 超时率升高       |
| Tool | Tool UNKNOWN 数量升高    |
| 消息   | Outbox 积压            |
| 消费   | Inbox 处理延迟           |
| 计费   | Usage 入账延迟           |
| 安全   | 异常授权拒绝、异常访问          |
| 数据   | 删除任务长期未完成            |
| 容量   | Worker 队列持续增长        |
| 可靠性  | Lease 过期或 Fencing 异常 |

## 13.2 告警级别

| 级别 | 说明                |
| -- | ----------------- |
| INFO | 一般异常、容量风险或趋势预警    |
| WARNING | 重要功能异常或明显降级       |
| ERROR | 核心业务能力严重受损        |
| CRITICAL | 核心平台大面积不可用或重大安全风险 |

> ⚠️ **级别命名与 `PRD-12` 对齐**：`PRD-12` OPS-REQ-131 已冻结告警严重程度为 **`INFO`/`WARNING`/`ERROR`/`CRITICAL`** 四档；用户稿用 `P0/P1/P2/P3`（该命名在 PRD-12 中用于**需求优先级**，不是告警严重程度）。本文 §13.2 按真源改用四档命名，语义从「告警严重程度」角度重排。详见 §26.1。

告警级别需要结合影响范围、持续时间和恢复能力判断。

## 13.3 告警治理

每条告警必须具备：

- 唯一告警规则 ID。
- 告警名称。
- 触发条件。
- 持续时间。
- 严重程度。
- 责任服务。
- 处理建议。
- 关联仪表盘。
- 恢复条件。

避免单纯根据单次异常触发大量告警。

> 与 `PRD-12` 一致：**告警通知送达 ≠ 故障已解决**；Alert Instance 的生命周期（触发/恢复/关闭/抑制）与 Incident（人工处理流程）是两个独立状态机（`SPEC-STATE-001` §4.1 第 17/18 项），本文不重复定义。

# 14. SLI / SLO 设计

以下是建议的目标定义，不是已经承诺的生产 SLA。

## 14.1 可用性 SLI

```text
Availability = SuccessfulRequests / EligibleRequests
```

必须明确排除或单独分类：

- 用户主动取消。
- 参数校验拒绝。
- 权限拒绝。
- 受控限流。
- 业务规则拒绝。

不能把所有非 2xx 响应都当作系统故障。

## 14.2 延迟 SLI

建议监控：

- Java API P50/P95/P99。
- Java → Python 调用延迟。
- Python Run 总耗时。
- Retrieval 耗时。
- Tool 执行耗时。
- LLM 首 Token 延迟。
- LLM 总响应延迟。
- Usage 入账延迟。

## 14.3 成功率 SLI

建议区分：

- Run 成功率。
- Tool 成功率。
- Model Call 成功率。
- Retrieval 成功率。
- 消息消费成功率。
- Usage 入账成功率。

UNKNOWN 必须单独统计，不能被合并到成功或失败中隐藏。

## 14.4 SLO 候选值

| 指标                | 初始候选目标         |
| ----------------- | -------------- |
| Java 核心 API 可用性   | 99.9%          |
| Java 核心 API P95   | ≤ 500 ms       |
| Python 执行调度接口 P95 | ≤ 1 s          |
| Usage 事件正常情况下入账延迟 | ≤ 5 min        |
| 普通执行事件正常情况下投影延迟   | ≤ 1 min        |
| 关键审计记录持久化         | 必须满足对应操作的一致性要求 |

这些目标必须经过容量测试、压测和业务 SLA 评审后才能冻结。

模型 Provider 的响应时间不应直接纳入平台自身 API 的同一延迟指标而不做拆分。

# 15. 多租户观测隔离

## 15.1 数据隔离

所有涉及租户业务数据的观测记录必须具有明确的租户归属。

适用对象：

- Run。
- Execution Event。
- Usage Fact。
- Usage Ledger。
- Audit Record。
- 业务日志。
- 执行详情。

## 15.2 查询隔离

必须满足：

1. 租户用户只能访问当前租户授权范围内的观测数据。
2. 管理员只能在其授权范围内跨租户查询。
3. 系统运维人员的访问权限与业务管理员权限分离。
4. Trace ID 不得作为访问控制凭证。
5. 日志检索接口必须执行权限校验。
6. 导出操作必须记录审计。
7. 脱敏和字段展示遵循最小权限原则。

## 15.3 监控指标的特殊处理

聚合型基础设施指标可以在不包含租户敏感信息的情况下跨租户统计。

涉及租户行为、用量和成本的统计必须经过授权控制。

不得通过公共监控仪表盘泄露其他租户的调用量、模型使用情况和业务活动。

# 16. 数据保留、归档与删除

## 16.1 数据生命周期分类

| 数据类型            | 生命周期要求       |
| --------------- | ------------ |
| Trace           | 按技术诊断价值设置保留期 |
| Application Log | 按运行诊断与安全策略保留 |
| Metric          | 按聚合分析需求保留    |
| Execution Event | 按执行追溯要求保留    |
| Audit Record    | 按合规和审计策略保留   |
| Usage Fact      | 按计量和对账要求保留   |
| Usage Ledger    | 按财务及业务要求保留   |

具体保留期限以 PRD-17 和后续数据生命周期设计为准。

## 16.2 删除处理

删除流程必须区分：

- 删除用户可见业务数据。
- 删除执行详情。
- 删除技术日志中的可识别信息。
- 删除或匿名化 Trace 属性。
- 删除或匿名化指标中的关联数据。
- 保留依法或依业务要求必须保留的审计及账务记录。

不能因为删除业务文档就无差别删除财务和审计证据。

## 16.3 删除一致性

遵循 PRD-17 的删除治理要求：

1. Java 先撤销访问权限。
2. Python 清理自身拥有的数据。
3. Python 返回清理结果和 ACK。
4. Java 根据确认结果更新删除状态。
5. 观测系统执行关联数据清理或匿名化。
6. 删除过程保留必要审计记录。

具体删除范围必须与数据分类和保留策略保持一致。

# 17. 故障诊断与恢复

## 17.1 典型故障场景

| 场景              | 诊断入口               | 处理原则                  |
| --------------- | ------------------ | --------------------- |
| Java API 超时     | API Trace、日志       | 检查线程池、数据库及下游依赖        |
| Python 调用超时     | 跨服务 Trace          | 检查网络、Worker 和执行队列     |
| 模型服务超时          | Model Call Trace   | 标记不确定状态，避免错误重试        |
| Tool 执行超时       | Tool Invocation    | 检查外部副作用是否已经发生         |
| 消息积压            | Outbox/MQ/Inbox 指标 | 检查 Relay 和 Consumer   |
| Usage 未入账       | Usage Fact 及消息链路   | 幂等补偿和对账               |
| Trace 缺失        | 采集器及传播配置           | 检查采样、导出和上下文传播         |
| 审计写入失败          | Audit Service      | 高风险操作按安全策略阻断          |
| Worker Lease 过期 | Execution Event    | 检查 Worker 状态及 Fencing |
| 删除任务卡住          | 删除任务和 ACK          | 检查服务间清理进度             |

## 17.2 UNKNOWN 处理

ARCH-008 已明确外部副作用的不确定性处理原则。

在本架构中必须保持一致：

- UNKNOWN 是独立状态。
- 不得将 UNKNOWN 自动映射为 FAILED。
- 不得盲目重试可能产生重复外部副作用的操作。
- 必须记录最后可确认阶段。
- 必须保留关联的 Trace、Attempt 和外部请求标识。
- 需要通过对账、查询或人工处置完成状态确认。

## 17.3 观测系统不可用

观测系统不可用时：

- 不应导致普通业务请求全部失败。
- 不应丢失关键业务事实。
- 不应绕过高风险操作的审计约束。
- 应对采集队列、缓存和磁盘缓冲设置容量上限。
- 应避免日志堆积导致应用进程资源耗尽。
- 恢复后应按策略补传可靠事件。

# 18. 安全要求

## 18.1 访问控制

观测平台必须支持：

- 角色授权。
- 租户隔离。
- 字段级脱敏。
- 敏感日志访问审批。
- 审计查询权限。
- 导出权限。
- 高风险操作审计。

## 18.2 防止日志注入

所有用户输入、模型输出和外部服务响应在写入日志前必须进行安全处理。

至少防范：

- 换行符注入。
- 控制字符注入。
- 超长字段攻击。
- 敏感字段泄露。
- 伪造结构化日志字段。

## 18.3 防止观测系统成为攻击入口

- 观测平台不得默认公开访问。
- 日志检索接口必须鉴权。
- Trace 查询必须鉴权。
- 指标系统管理接口必须受保护。
- 导出数据必须执行权限校验。
- 观测系统凭据必须独立管理。
- 不允许使用生产 Provider Secret 作为日志查询凭据。

# 19. 技术选型边界

本架构暂不冻结具体产品。

候选技术包括：

| 能力            | 候选方案                |
| ------------- | ------------------- |
| 分布式追踪标准       | OpenTelemetry       |
| Metrics       | Prometheus 兼容方案     |
| Dashboard     | Grafana             |
| Trace Backend | Tempo / Jaeger 等    |
| Log Backend   | Loki / ELK 等        |
| Java 指标       | Micrometer 等        |
| Python 指标     | OpenTelemetry SDK 等 |
| 告警            | Alertmanager 兼容方案   |

候选方案不代表已经完成技术选型。

正式选型需要考虑：

1. Java 与 Python SDK 支持。
2. Trace、Log、Metric 关联能力。
3. 数据保留成本。
4. 多租户隔离能力。
5. 部署复杂度。
6. 查询性能。
7. 高基数数据处理能力。
8. 安全和权限体系。
9. 私有化部署能力。
10. 运维团队能力。

# 20. Java / Python / React 职责边界

## 20.1 Java Platform

负责：

- 统一请求关联上下文。
- 平台操作审计。
- 用户和租户操作记录。
- 授权及审批记录。
- Run 创建和状态投影。
- Usage Ledger。
- Usage 计费及报表。
- 审计查询 API。
- 观测数据访问授权。
- 删除治理协调。
- Java 自身运行指标及日志。

## 20.2 Python AI Engine

负责：

- Execution Trace。
- Agent / Workflow 执行事件。
- Tool Invocation 事实。
- MCP 调用事实。
- Model Call 事实。
- Retrieval 执行事实。
- Checkpoint 和恢复事件。
- Raw Usage Fact。
- Python 自身运行指标及日志。
- Python 本地 Outbox。

## 20.3 React

负责：

- Run 运行视图。
- 执行时间线。
- Usage 展示。
- Trace 查询入口。
- 审计查询界面。
- 告警和运行状态展示。

React 只能通过 Java Public API 获取有权访问的数据。

# 21. 数据模型与接口设计约束

本文件只定义架构级数据模型，不代替 DB 详细设计。

后续数据库设计至少需要核对以下实体：

| 逻辑实体                 | 所属服务    | 说明          |
| -------------------- | ------- | ----------- |
| audit_record         | Java    | 平台审计        |
| usage_ledger         | Java    | 正式计量账本      |
| usage_adjustment     | Java    | 计量调整        |
| execution_projection | Java    | 执行状态投影      |
| usage_fact           | Python  | 原始 Usage 事实 |
| execution_event      | Python  | AI 执行事件     |
| execution_log        | Python  | 执行诊断数据      |
| observability_outbox | 对应事实拥有方 | 可靠事件发送      |
| observability_inbox  | 对应消费者   | 幂等消息消费      |

以上为逻辑实体名称，不表示数据库表名已经冻结。

不得在 Java 数据库中复制完整 Python 执行数据库，也不得在 Python 数据库中复制 Java 审计数据库。

## 21.1 API 约束

Java Public API 可以提供：

- Run 观测摘要。
- Run 执行时间线。
- Usage 摘要。
- 审计查询。
- Trace 查询跳转信息。
- 告警状态。

所有 API 必须：

- 经过身份认证。
- 执行租户隔离。
- 执行资源授权。
- 控制返回字段。
- 对导出和敏感查询进行审计。

Python 内部接口不直接暴露给 React。

# 22. 验收标准

以下标准用于后续设计和实现验收。

| 编号      | 验收项         | 验收条件                         |
| ------- | ----------- | ---------------------------- |
| OBS-001 | Trace ID 传播 | Java 与 Python 能关联同一请求链路      |
| OBS-002 | Run 关联      | Run 可以关联多个 Trace             |
| OBS-003 | Step 关联     | 执行步骤具备稳定标识                   |
| OBS-004 | Attempt 区分  | 每次重试拥有独立 Attempt             |
| OBS-005 | 消息追踪        | Producer 与 Consumer 可以关联     |
| OBS-006 | 结构化日志       | Java/Python 统一关键字段           |
| OBS-007 | 敏感数据脱敏      | 日志不泄露密钥和 Token               |
| OBS-008 | 推理内容边界      | 不记录完整私密 Chain-of-Thought     |
| OBS-009 | 执行事件        | 关键 Run/Step/Tool 事件持久化       |
| OBS-010 | 事件版本        | Execution Event 支持 Schema 版本 |
| OBS-011 | 审计归属        | Java 管理平台治理审计                |
| OBS-012 | Usage 归属    | Python 产生 Raw Usage Fact     |
| OBS-013 | Usage 幂等    | 重复消息不产生重复账本                  |
| OBS-014 | UNKNOWN 处理  | UNKNOWN 独立记录和统计              |
| OBS-015 | 高基数控制       | Metric 不使用无限增长业务标识           |
| OBS-016 | 租户隔离        | 不同租户无法越权查询                   |
| OBS-017 | Trace 采样    | 采样不影响审计和 Usage 完整性           |
| OBS-018 | 告警机制        | 关键服务异常能够触发告警                 |
| OBS-019 | 观测故障隔离      | 普通日志采集失败不导致核心业务全面失败          |
| OBS-020 | 审计安全        | 高风险操作满足审计持久化要求               |
| OBS-021 | 删除治理        | 观测数据支持保留、删除或匿名化              |
| OBS-022 | 时间线         | Run 能展示完整的关键执行事件             |
| OBS-023 | 数据边界        | Java/Python 不跨库直接读取          |
| OBS-024 | Usage 对账    | 能够发现 Usage 未入账和重复入账          |
| OBS-025 | 故障诊断        | 能从 Run 追踪到相关 Trace 和执行事件     |

# 23. 待决策事项

以下内容暂不视为已经冻结。

| 决策编号        | 决策主题            | 待确定内容                      |
| ----------- | --------------- | -------------------------- |
| OBS-DEC-001 | Trace 技术标准      | 是否正式采用 OpenTelemetry       |
| OBS-DEC-002 | Trace Backend   | Tempo、Jaeger 或其他方案         |
| OBS-DEC-003 | Log Backend     | Loki、ELK 或其他方案             |
| OBS-DEC-004 | Metrics Backend | Prometheus 兼容方案及部署方式       |
| OBS-DEC-005 | 采样策略            | 成功、异常、慢请求的采样规则             |
| OBS-DEC-006 | 日志保留            | 各类日志的保留期限                  |
| OBS-DEC-007 | Trace 保留        | Trace 保留和归档规则              |
| OBS-DEC-008 | 审计防篡改           | 哈希链、签名或 WORM 方案            |
| OBS-DEC-009 | Usage 对账        | Provider Usage 对账策略        |
| OBS-DEC-010 | 告警平台            | 告警通知和升级机制                  |
| OBS-DEC-011 | SLO             | 正式可用性和延迟目标                 |
| OBS-DEC-012 | 审计查询            | 敏感审计数据的审批和访问方式             |
| OBS-DEC-013 | 事件存储            | Execution Event 的详细存储与归档方案 |
| OBS-DEC-014 | 观测数据删除          | Trace、Log、Metric 的删除实现     |
| OBS-DEC-015 | 高基数分析           | 租户维度业务分析的独立查询方案            |

# 24. 下游文档依赖

ARCH-009 将约束以下后续设计：

| 下游文档              | 必须承接的内容                       |
| ----------------- | ----------------------------- |
| ARCH-010          | 部署、环境、容灾与运维架构                 |
| DB 详细设计           | 审计、Usage、Execution Event 数据模型 |
| API 详细设计          | Run、审计、Usage 查询接口             |
| Event Schema      | 执行事件及 Usage 事件格式              |
| Security Design   | 观测数据访问和敏感信息保护                 |
| Test Design       | Trace、审计、Usage 完整性测试          |
| Operations Design | 指标、告警、SLO、故障恢复                |

## 24.1 下游设计不得违反的约束

1. Java 是平台治理审计的权威主体。
2. Python 是 AI 执行事实的权威生产方。
3. Java 是正式 Usage Ledger 的唯一管理方。
4. Python 不得直接写入 Java 数据库。
5. Java 不得直接读取 Python 数据库。
6. Trace 不等于 Run。
7. 日志不等于审计。
8. Trace 采样不能影响 Usage 和审计完整性。
9. UNKNOWN 不得被自动转换为 FAILED。
10. Outbox 所有权必须遵循业务事实归属。
11. 所有跨服务消息必须支持幂等消费。
12. 所有观测查询必须遵循多租户授权。

# 25. 结论

ARCH-009 建立了企业级 AI Agent / RAG 平台的统一观测架构。

核心职责边界为：

- React：展示运行状态和观测信息。
- Java Platform：负责平台治理审计、权限控制、正式 Usage Ledger 和观测数据访问授权。
- Python AI Engine：负责 AI 执行事件、模型调用事实、Tool 执行事实和 Raw Usage Fact。
- 消息系统：负责跨服务事实传递，不承担业务事实的唯一存储职责。
- 观测平台：负责 Trace、Log、Metric 的采集、查询和告警。

最终原则：

**业务事实必须有明确的拥有者，技术链路必须可以关联，审计记录必须可追溯，计量数据必须可对账，观测数据必须遵循安全和多租户边界。**

本文件为 V1.0-DRAFT，待架构评审、下游数据模型对齐及技术选型后冻结。

---

# 26. 与既有真源的冲突修正记录

> 用户稿在以下三处与既有真源不一致，V1.0 建档时已按真源修正。凡未列入本章的表述，均已与真源核对一致。

## 26.1 告警级别（`P0/P1/P2/P3` → `INFO/WARNING/ERROR/CRITICAL`）

| 项目 | 用户稿 | 真源 |
|---|---|---|
| 告警严重程度命名 | `P0`/`P1`/`P2`/`P3` | **`INFO`/`WARNING`/`ERROR`/`CRITICAL`**（`PRD-12` OPS-REQ-131） |
| `P0`/`P1`/`P2` 在 `PRD-12` 中的真实含义 | 告警严重程度 | **需求优先级**（OPS-REQ 表的 `优先级` 列） |

**后果**：若按用户稿 `P0-P3` 定义告警严重程度，会与 `PRD-12` 中大量 `优先级 P0/P1/P2` 需求编号产生**同名异义**，且 `PRD-12` 已明确告警用四档语义（`INFO` 一般异常→`CRITICAL` 重大安全风险）。✅ §13.2 已按真源改用四档命名。

## 26.2 Usage 来源分类（四态 → 三态）

| 项目 | 用户稿 | 真源 |
|---|---|---|
| Usage 来源 | 隐式四态：「Provider 返回 / 平台估算 / Provider 未返回 / 数据暂不可确认」 | **`PROVIDER`/`ESTIMATED`/`UNKNOWN` 三态**（`PRD-16` §5.3） |

**处置**：`PRD-16` §5.3 已冻结 `usage_source` 为三态。「Provider 未返回」与「数据暂不可确认」统一归入 `UNKNOWN`（无可靠估算依据时），或 `ESTIMATED`（有明确估算规则时）；**不新增第四态**。✅ §10.2 已按真源改写并加说明。

## 26.3 状态值拼写（`SUCCEEDED`/`CANCELED` 与事件类型名）

| 项目 | 用户稿 | 真源 |
|---|---|---|
| 结构化日志示例 `status` | `SUCCEEDED` | **`SUCCESS`**（`SPEC-STATE-001` §3.1 全平台统一） |
| Run 事件类型名 | `RUN_CANCELLED` | **`RUN_CANCELED`**（`SPEC-STATE-001` §2.2 单 L） |

**处置**：日志示例 `status` 字段改 `SUCCESS`；`RUN_CANCELLED` 事件类型名改 `RUN_CANCELED`；其余 `*_SUCCEEDED`/`*_COMPLETED` 事件类型名保留（事件类型名与 payload 内 `status` 值分属两层，见 §8.1 说明）。✅ §6.2、§8.1 已修正。

---

# 27. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0-DRAFT** | 2026-12-14 | 建立可观测性/执行追踪/审计架构；三层观测体系；17 类核心标识；Trace/Run 分离；日志 8 类；指标 4 组；执行事件 5 类；审计归属；Usage 双层模型；Outbox/Inbox 一致性；告警/SLI/SLO；多租户观测隔离；删除治理；故障恢复；25 项验收（OBS-001~025）；15 项待决（OBS-DEC-001~015）；**登记 ARCH 编号第三轮偏离（`DEP-ARCH-031`）并修正 3 处真源冲突（告警级别、Usage 三态、状态拼写）** | **DRAFT** |

---

**文档状态：V1.0-DRAFT。本文档定义的是目标架构，不代表可观测性、追踪、计量或审计能力已经实现。待决技术事项必须通过正式决策记录确认后，才能成为实施基线。**
