# CONTRACT-008《Run、Task、Execution 与状态投影契约》

**文档编号**：CONTRACT-008  
**文档名称**：Run、Task、Execution 与状态投影契约  
**版本**：V1.0-DRAFT  
**所属项目**：Enterprise AI Agent / RAG Platform  
**所属阶段**：07-接口与事件契约  
**适用服务**：React、Java Platform、Python AI Engine  
**文档状态**：V1.0-DRAFT  
**规范级别**：跨服务核心运行管理契约

---

## 1. 文档目标

### 1.1 建设目标

统一平台中 Run、Task、Execution 三种对象的定义、生命周期、标识关系、状态管理和跨服务同步规则。

解决以下问题：

1. 用户发起一次 AI 请求，平台究竟创建哪些对象。
2. Run、Task、Execution 分别由哪个服务负责。
3. 一个 Run 是否可以对应多个 Execution。
4. Execution 重试、恢复、取消与重新运行如何区分。
5. Java 如何展示 Python 的真实执行状态。
6. Java 与 Python 状态不一致时以哪一方为准。
7. MQ 重复投递、乱序和服务宕机时如何保证状态一致。
8. 用户取消、恢复和重试操作如何避免重复执行。
9. Usage、审计、审批和执行记录如何关联。
10. 执行结果未知时如何避免重复产生外部副作用。

### 1.2 核心结论

本契约采用以下对象模型：

| 对象 | 定义 | 所属服务 |
|---|---|---|
| Run | 用户或系统发起的一次业务运行请求 | Java Platform |
| Task | 平台对 Run 进行调度、管理和控制的任务对象 | Java Platform |
| Execution | Python AI Engine 中实际发生的一次执行实例 | Python AI Engine |
| Execution Attempt | 一次执行实例内部某个节点或步骤的执行尝试 | Python AI Engine |
| Status Projection | Java 根据 Python 执行事件形成的状态投影 | Java Platform |
| Control Command | 创建、取消、恢复等控制意图 | 发起方负责，执行方确认 |

**Run、Task、Execution 不是同一个对象的三个名称，不得混用。**

### 1.3 非目标

本契约不负责：

- 定义完整对话消息模型。
- 定义 Workflow 图结构和节点状态机。
- 定义所有 Python 内部 Step 和 Checkpoint 字段。
- 定义模型供应商调用细节。
- 定义 Tool Adapter 的执行协议。
- 定义 Usage 计费规则。
- 定义审批业务流程的完整数据结构。
- 定义数据库最终 DDL。

相关细节分别由 API、DB、CONTRACT-003 至 CONTRACT-007 及后续契约规定。

---

## 2. 总体架构与对象关系

### 2.1 服务职责

**Java Platform：**

- 创建 Run。
- 创建和管理 Task。
- 校验用户和租户权限。
- 生成并绑定 Manifest。
- 生成或委托生成 Delegation。
- 向 Python 提交 Execution 创建命令。
- 管理取消、恢复等控制意图。
- 接收 Python 执行事件。
- 维护状态投影。
- 管理用户可见的运行记录。
- 关联审批、Usage、审计和业务对象。

**Python AI Engine：**

- 接收并验证执行命令。
- 创建 Execution。
- 实际执行 Agent、Workflow、RAG 和 Tool。
- 管理执行状态、Attempt、Step 和 Checkpoint。
- 执行动态授权检查。
- 处理取消、恢复和外部副作用核验。
- 持久化执行事实。
- 发布执行事件。
- 回报原始 Usage 事实。

### 2.2 核心对象关系

```text
User / System Trigger
        |
        v
   Java Platform
        |
        +----------------------+
        |                      |
        v                      v
       Run                    Task
        |                      |
        +----------+-----------+
                   |
                   | Execute Command
                   v
            Python AI Engine
                   |
                   v
              Execution
                   |
          +--------+--------+
          |        |        |
          v        v        v
        Step    Checkpoint  Event
          |
          v
       Attempt

Python Execution Events
          |
          v
   Java Event Consumer
          |
          v
   Status Projection
          |
          v
       React UI
```

以上是逻辑关系，不代表 Run 与 Task 必须采用一对一数据库表映射。

### 2.3 核心关联关系

建议采用以下关系：

- 一个 Run 对应一个主要 Task。
- 一个 Task 可以关联一个或多个 Execution。
- 一个 Execution 只归属于一个 Task 和一个 Run。
- 一个 Execution 可以包含多个 Step、Node Execution 和 Attempt。
- 一个 Run 可以因明确的业务重试策略产生新的 Execution。
- 一次 Execution 的内部节点重试不创建新的 Run，也不必创建新的 Execution。
- Java 状态投影可以因事件重放重建，但不能成为 Python 执行事实的替代品。

默认情况下，一个 Run 首次执行只创建一个 Execution。

如果需要创建新的 Execution，必须明确其与原 Execution 的关系和原因。

---

## 3. Run 契约

### 3.1 定义

Run 是一次具有业务语义的运行请求。

它表达：

- 谁发起了运行。
- 为哪个租户发起。
- 运行哪个 Agent、Workflow 或其他 AI 应用。
- 使用什么输入。
- 绑定哪个配置版本和 Manifest。
- 当前业务运行处于什么生命周期。
- 最终业务结果是什么。

Run 是 Java Platform 的业务管理对象。

Python 不负责创建用户可见的 Run 业务记录，也不能自行改变 Run 的业务归属。

### 3.2 Run 类型

建议支持以下 Run 类型：

| 类型 | 标识 | 说明 |
|---|---|---|
| Agent Run | AGENT | 执行 Agent |
| Workflow Run | WORKFLOW | 执行 Workflow |
| RAG Run | RAG | 执行独立检索任务 |
| Evaluation Run | EVALUATION | 执行评估任务 |
| Other Run | OTHER | 经注册的其他执行类型 |

类型必须使用平台注册表管理，不允许客户端随意传入未注册类型。

### 3.3 Run 主要字段

| 字段 | 类型 | 说明 |
|---|---|---|
| runId | string | Run 唯一标识 |
| tenantId | string | 租户标识 |
| userId | string | 发起用户 |
| runType | string | 运行类型 |
| applicationId | string | 关联 AI 应用 |
| resourceId | string | 关联 Agent 或 Workflow |
| resourceVersionId | string | 固定资源版本 |
| taskId | string | 主要 Task 标识 |
| manifestId | string | Manifest 标识 |
| manifestHash | string | Manifest Hash |
| inputRef | string | 输入数据引用 |
| status | string | Run 业务状态 |
| createdAt | datetime | 创建时间 |
| startedAt | datetime | 首次开始时间 |
| finishedAt | datetime/null | 最终结束时间 |
| resultRef | string/null | 最终结果引用 |
| errorCode | string/null | 最终错误码 |
| rowVersion | integer | Java 业务记录版本 |

字段是逻辑契约，最终存储字段以 DB 文档和公共 Schema 为准。

### 3.4 Run 输入

Run 输入必须满足对应资源版本的 Input Schema。

约束：

1. 输入数据必须绑定 tenantId。
2. 输入内容必须经过大小和格式限制。
3. 敏感数据应使用受控存储引用。
4. 不允许通过输入字段传递长期 Provider Key。
5. 不允许通过客户端输入伪造 Delegation。
6. 输入规范化后应计算稳定的请求 Hash。
7. 输入 Hash 必须与幂等创建请求关联。

### 3.5 Run 创建

创建 Run 的流程：

1. React 调用 Java Public API。
2. Java 验证登录身份。
3. Java 校验租户和资源访问权限。
4. Java 校验 Agent/Workflow 版本和发布状态。
5. Java 校验输入 Schema。
6. Java 生成 Manifest。
7. Java 建立 Run。
8. Java 建立主要 Task。
9. Java 持久化执行命令 Outbox。
10. Outbox Relay 向 Python 投递命令。
11. Python 验证命令、Delegation 和 Manifest。
12. Python 创建 Execution。
13. Python 发布 ExecutionCreated 事件。
14. Java 更新状态投影。

Run 和 Task 的创建必须在 Java 本地事务内保证一致性。

Python 创建 Execution 的过程通过可靠消息和幂等处理完成。

### 3.6 Run 不等于一次执行尝试

必须区分：

- 同一个 Run 内的节点重试。
- 同一个 Run 的 Execution 恢复。
- 同一个 Run 创建新的 Execution。
- 用户主动创建一个新的 Run。

这四种操作具有不同的业务含义。

不得将所有失败重试都解释为创建新 Run。

---

## 4. Task 契约

### 4.1 定义

Task 是 Java Platform 用于管理运行调度和控制生命周期的业务任务对象。

Task 主要服务于：

- 任务列表。
- 任务查询。
- 任务控制。
- 任务优先级。
- 调度和排队信息。
- 用户可见任务状态。
- 管理端任务统计。

Task 不负责执行 Agent、Workflow 或 Tool 节点。

### 4.2 Task 类型

建议支持：

| 类型 | 说明 |
|---|---|
| AI_EXECUTION | AI 运行任务 |
| DOCUMENT_PROCESSING | 文档处理任务 |
| INDEX_BUILD | Generation 构建任务 |
| EVALUATION | 评估任务 |
| MAINTENANCE | 维护任务 |

具体类型必须与 PRD、DB 和 API 文档保持一致。

### 4.3 Task 主要字段

| 字段 | 类型 | 说明 |
|---|---|---|
| taskId | string | Task 唯一标识 |
| tenantId | string | 租户 |
| taskType | string | 任务类型 |
| runId | string/null | 关联 Run |
| status | string | Java 任务状态投影 |
| priority | integer | 业务优先级 |
| queueName | string/null | 逻辑队列 |
| scheduledAt | datetime/null | 计划调度时间 |
| dispatchedAt | datetime/null | 命令投递时间 |
| startedAt | datetime/null | 首次开始时间 |
| finishedAt | datetime/null | 结束时间 |
| attemptSummary | object | 执行尝试摘要 |
| errorCode | string/null | 错误码 |
| cancelRequestedAt | datetime/null | 取消请求时间 |
| rowVersion | integer | Java 记录版本 |

### 4.4 Task 状态所有权

Task 状态由 Java 维护，但其执行进度来源于 Python Execution 事件。

Java 可以维护：

- 任务创建。
- 等待调度。
- 命令投递。
- 取消请求。
- 执行状态投影。
- 业务结束状态。

Java 不得凭自己的定时器或页面操作将 Python 尚未确认的 Execution 标记为 SUCCESS、FAILED 或 CANCELED。

### 4.5 Task 与 Run 关系

默认：

```text
Run 1 ---- 1 Primary Task
```

如果未来需要一个 Run 对应多个 Task，例如拆分为多个独立子任务，必须明确：

- 子 Task 的业务语义。
- 父子 Task 关系。
- 状态聚合规则。
- 取消传播规则。
- 失败传播规则。
- 结果聚合规则。

不得通过简单增加多条 Task 记录来隐式改变 Run 的业务含义。

### 4.6 Task 排队

Task 可以在 Java 侧处于排队状态。

但排队状态必须与 Python Execution 状态区分。

建议区分：

- 尚未投递。
- 已投递待接收。
- Python 已接受。
- Python 已开始执行。

不能仅凭 Java 成功发送 MQ 消息就认为 Python 已经接受任务。

---

## 5. Execution 契约

### 5.1 定义

Execution 是 Python AI Engine 实际创建并执行的一次运行实例。

它是执行事实的唯一真源。

Execution 负责记录：

- 实际执行版本。
- 实际 Manifest。
- 当前执行状态。
- 执行开始和结束时间。
- 执行步骤。
- 节点执行。
- Attempt。
- Checkpoint。
- 执行事件。
- 错误与执行结果。

### 5.2 Execution 主要字段

| 字段 | 类型 | 说明 |
|---|---|---|
| executionId | string | Execution 唯一标识 |
| tenantId | string | 租户 |
| runId | string | 关联 Run |
| taskId | string | 关联 Task |
| executionNo | integer | 同一 Task 内执行序号 |
| executionType | string | 执行类型 |
| resourceVersionId | string | 固定执行资源版本 |
| manifestHash | string | Manifest Hash |
| status | string | Python 执行状态 |
| eventSeq | integer | 最新事件序号 |
| checkpointSeq | integer | 最新检查点序号 |
| leaseOwner | string/null | 当前 Worker |
| fencingToken | integer | Fencing Token |
| startedAt | datetime/null | 开始时间 |
| finishedAt | datetime/null | 结束时间 |
| resultRef | string/null | 结果引用 |
| errorCode | string/null | 错误码 |

### 5.3 Execution 创建

Python 收到创建命令后，必须完成：

1. 验证服务身份。
2. 验证 Delegation。
3. 验证 tenantId、runId、taskId 绑定关系。
4. 获取并验证 Manifest。
5. 校验 Manifest Hash。
6. 校验资源版本引用。
7. 检查命令幂等性。
8. 持久化 Execution。
9. 生成 ExecutionCreated 事件。
10. 按执行调度策略进入后续执行阶段。

Python 必须先持久化 Execution，再对外确认创建成功。

如果创建事务失败，不得发送 ExecutionCreated 成功事件。

### 5.4 Execution 与 Attempt 的区别

Execution 是完整执行实例。

Execution 内部可以有：

- 多个节点。
- 多个 Step。
- 多个 Attempt。
- 多个 Checkpoint。

节点重试通常只增加 Attempt，不创建新的 Execution。

如果创建新的 Execution，必须使用新的 executionId，并明确记录它与原 Execution 的关系。

### 5.5 Execution 结果

Execution 最终结果应包含：

- 终态。
- Result Ref。
- Error Code（如有）。
- 完成时间。
- 计量关联信息。
- 最终事件序号。
- 必要的外部副作用核验摘要。

不得通过覆盖 Execution 结果记录来丢失之前的执行历史。

---

## 6. ID 与关联契约

### 6.1 标识格式

所有跨服务 ID：

- 使用字符串传输。
- 不依赖 JSON 数字精度。
- 不在客户端自行生成可信执行 ID。
- 不通过 ID 本身表达权限。
- 必须保证租户上下文和对象归属校验。

具体 ID 生成算法由平台统一 ID 策略确定。

### 6.2 核心 ID

| ID | 所属对象 | 生成方 |
|---|---|---|
| runId | Run | Java |
| taskId | Task | Java |
| executionId | Execution | Python |
| commandId | 控制命令 | 命令发起方 |
| eventId | 事件 | 事件生产方 |
| checkpointId | Checkpoint | Python |
| approvalId | 审批 | Java |
| manifestId | Manifest | Java |
| delegationId / jti | Delegation | 按安全契约生成 |

### 6.3 必须保持的关联

Execution 创建后，以下关联必须不可变：

```text
tenantId
  |
  +-- runId
        |
        +-- taskId
              |
              +-- executionId
                    |
                    +-- manifestHash
                    +-- resourceVersionId
```

同一 Execution 不得在运行期间更换 runId、taskId 或 Manifest。

### 6.4 多 Execution 关系

同一 Task 如果允许创建多个 Execution，必须保存：

- executionNo
- parentExecutionId（如适用）
- retryOfExecutionId（如适用）
- creationReason
- idempotencyKey
- createdBy
- createdAt

`retryOfExecutionId` 只表示业务关系，不代表旧 Execution 的外部副作用已经回滚。

### 6.5 禁止跨租户关联

任何 Run、Task、Execution 关联都必须验证 tenantId 一致。

不得只依赖 runId 或 taskId 作为租户隔离依据。

---

## 7. 状态模型与状态所有权

### 7.1 三类状态

本契约明确区分：

1. Run 业务状态。
2. Task 管理状态。
3. Execution 执行状态。

三者可以相关，但不能直接使用同一套字段语义。

### 7.2 Run 状态

建议状态：

| 状态 | 含义 |
|---|---|
| ACCEPTED | Run 已被平台接受 |
| QUEUED | 等待调度 |
| RUNNING | 关联执行正在运行 |
| WAITING | 等待审批、回调或核验 |
| SUCCEEDED | 业务运行成功 |
| FAILED | 业务运行失败 |
| CANCEL_REQUESTED | 已请求取消，尚未确认 |
| CANCELED | 执行已确认取消 |
| TIMED_OUT | 业务运行超时 |
| REJECTED | 创建或启动前被拒绝 |

Run 状态由 Java 根据业务规则和 Python 执行事实计算。

### 7.3 Task 状态

建议状态：

| 状态 | 含义 |
|---|---|
| CREATED | 已创建 |
| QUEUED | 排队中 |
| DISPATCHING | 命令正在投递 |
| ACCEPTED | Python 已接受 |
| RUNNING | 执行中 |
| WAITING | 等待恢复条件 |
| CANCEL_REQUESTED | 取消请求中 |
| SUCCEEDED | 执行成功 |
| FAILED | 执行失败 |
| CANCELED | 已确认取消 |
| TIMED_OUT | 已确认超时 |
| REJECTED | 任务被拒绝 |

### 7.4 Execution 状态

> ⚠️ **真源声明**：本节枚举以 `database/ai_engine_db/ddl/01_engine_core.sql`
> 的 `ck_engine_execution_status` 约束为唯一真源（11 态）。
> 机器可读 Schema：`contracts/state/execution-state.schema.json`。
> 裁定依据：`DEC-API-003` §2.1。

Execution 状态必须遵循 CONTRACT-007 的定义，共 **11 态**：

| 状态 | 含义 | 终态 |
|---|---|---|
| `ACCEPTED` | 执行请求已被接受（消息已消费，执行未开始） | 否 |
| `QUEUED` | 等待调度 | 否 |
| `RUNNING` | 执行中 | 否 |
| `WAITING` | 等待外部条件（回调 / 核验） | 否 |
| `WAITING_APPROVAL` | 等待人工审批 | 否 |
| `CANCEL_REQUESTED` | 已记录取消意图，**尚未确认停止** | 否 |
| `SUCCESS` | 执行器报告执行成功 | 是 |
| `FAILED` | 执行器报告执行失败 | 是 |
| `CANCELED` | 已确认停止 | 是 |
| `UNKNOWN` | 结果不确定，须核验 | 否 |
| `TIMED_OUT` | 已确认超时 | 是 |

关于状态的几点说明：

1. **`CREATED` 不属于 Execution 状态。** 执行记录创建后即进入 `ACCEPTED`（消息已被消费）。若需要「已建记录」语义，由 `createdAt` 时间戳表达。
2. **`CANCEL_REQUESTED` 是控制意图，不是终态。** 见 §7.6。
3. **`UNKNOWN` 不可折叠为 `FAILED`。** 外部调用超时不代表外部操作没有发生——副作用可能已经产生。若存在 UNKNOWN 节点或外部副作用核验需求，必须在执行级的等待或核验信息中体现，**不能未经核验就将整体执行认定为普通失败**（`CONTRACT-005` §13.4）。
4. **命名统一为 `TIMED_OUT`**，不是 `TIMEOUT`（`DEC-API-003` §2.2）。

### 7.5 状态映射

> ⚠️ **真源声明**：映射关系的唯一真源是
> `contracts/state/state-projection.yaml`。本表仅作说明，如有差异以该文件为准
> （`DEC-API-003` §2.4）。

单个主要 Execution 的基础映射：

| Python Execution 状态 | Java Task 投影 | Java Run 投影 | 说明 |
|---|---|---|---|
| `ACCEPTED` | `ACCEPTED` | `ACCEPTED` | 执行已接受但未开始 |
| `QUEUED` | `QUEUED` | `QUEUED` | 排队中 |
| `RUNNING` | `RUNNING` | `RUNNING` | |
| `WAITING` | `WAITING` | `WAITING` | |
| `WAITING_APPROVAL` | `WAITING` | `WAITING` | 审批等待折叠为 `WAITING`；具体原因由 `waitingReason` 字段表达 |
| `CANCEL_REQUESTED` | `CANCEL_REQUESTED` | `CANCEL_REQUESTED` | 仅表取消意图，不得投影为 `CANCELED`（§7.6） |
| `SUCCESS` | **`SUCCEEDED`** | **`SUCCEEDED`** | ⚠️ **执行层 `SUCCESS` → 投影层 `SUCCEEDED`，非同名** |
| `FAILED` | `FAILED` | `FAILED` | |
| `CANCELED` | `CANCELED` | `CANCELED` | |
| `UNKNOWN` | `WAITING` | `WAITING` | ⚠️ **不得映射为 `FAILED`**，须进入核验流程 |
| `TIMED_OUT` | `TIMED_OUT` | `TIMED_OUT` | |

关于映射的几点说明：

1. **`SUCCESS` 与 `SUCCEEDED` 是故意不同名。** `SUCCESS` 是 Python 上报的**执行事实**，`SUCCEEDED` 是 Java 计算的**业务结论**。命名差异是边界提示——防止开发者直接把 Execution 状态拷进 `Run.status`，绕过 Java 业务判断（§4.4）。代价是跨层比较必须走映射表，不能用 `==` 直比。
2. **`UNKNOWN` 必须映射为 `WAITING`，不是 `FAILED`。** 折叠为 `FAILED` 会掩盖可能已经发生的外部副作用。
3. **被禁止的映射**：`UNKNOWN → FAILED`、`CANCEL_REQUESTED → CANCELED`、投影层出现 `SUCCESS`、出现 `TIMEOUT`。校验脚本会检查这些。

该表是单个主要 Execution 的基础映射。

当一个 Task 有多个 Execution 时，必须使用聚合规则，不能直接套用单 Execution 映射。聚合规则的优先级与判定条件见 `contracts/state/state-projection.yaml` 的 `aggregateRules` 段 —— 核心原则是：

- 任一 Execution 为 `UNKNOWN` → 整体 `WAITING`（存在未核验副作用，不得宣告终态）
- 任一 Execution 为 `CANCEL_REQUESTED` → 整体 `CANCEL_REQUESTED`
- 仍有活跃执行（`RUNNING` / `WAITING_APPROVAL`）→ 整体 `RUNNING`
- 全部成功 → `SUCCEEDED`
- 任一失败且无活跃执行 → `FAILED`

### 7.6 取消请求是控制意图

Java 将状态变为 CANCEL_REQUESTED，只代表取消意图已经记录。

只有 Python 确认 Execution 已停止并发布终态事件后，Java 才能投影为 CANCELED。

### 7.7 拒绝与失败的区别

REJECTED 表示任务或运行在实际执行前被拒绝，例如：

- 无权执行。
- 资源不存在。
- Manifest 非法。
- 版本不匹配。
- 输入 Schema 不通过。

FAILED 表示实际执行已经开始或被执行器接受后发生不可恢复错误。

错误分类必须统一，避免相同错误在不同服务被分别标记为 REJECTED 和 FAILED。

---

## 8. 状态投影契约

### 8.1 定义

Status Projection 是 Java Platform 根据 Python Execution 事件形成的业务查询视图。

它不是 Python 执行状态的副本数据库，也不是新的执行真源。

它主要服务于：

- React 页面。
- 任务列表。
- Run 详情。
- 管理后台。
- 业务报表。
- 审计查询。

### 8.2 投影字段

建议 Run 和 Task 投影保存：

| 字段 | 说明 |
|---|---|
| sourceExecutionId | 当前主要 Execution |
| sourceEventSeq | 最近应用的执行事件序号 |
| projectedStatus | 投影状态 |
| projectedAt | 投影更新时间 |
| lastEventId | 最近处理事件 |
| lastEventAt | 事件时间 |
| progressSummary | 进度摘要 |
| errorSummary | 脱敏错误摘要 |
| resultRef | 最终结果引用 |
| projectionVersion | 投影结构版本 |

### 8.3 投影更新规则

Java 消费 Python 事件时：

1. 验证事件生产方身份。
2. 验证事件 Schema。
3. 验证 tenantId、runId、taskId 和 executionId 关联。
4. 验证 Manifest Hash。
5. 根据 eventId 去重。
6. 比较 eventSeq。
7. 验证状态转换是否合法。
8. 更新 Execution 投影。
9. 更新 Task 投影。
10. 按业务规则更新 Run 投影。
11. 保存消费进度。

投影更新和 Inbox 去重记录必须通过本地事务或等效可靠机制保证一致性。

### 8.4 事件序号

同一 Execution 的 eventSeq 必须单调递增。

投影规则：

- `incoming.eventSeq <= current.sourceEventSeq`：重复或旧事件，不覆盖当前投影。
- `incoming.eventSeq == current.sourceEventSeq + 1`：正常推进。
- `incoming.eventSeq > current.sourceEventSeq + 1`：发现事件缺口，需要补偿查询。

不能因为收到一个较大的 eventSeq，就直接跳过缺失事件并盲目更新状态。

对于可安全聚合的纯快照事件，可以按明确的快照协议处理；普通增量事件必须补齐缺失序号。

### 8.5 事件补偿

发现事件缺口时，Java 可以：

1. 暂停该 Execution 的增量投影推进。
2. 调用 Python Query Execution 或 Query Events。
3. 获取缺失事件或权威状态快照。
4. 验证快照的 eventSeq。
5. 通过事务重建投影。
6. 恢复后续事件消费。

Python 查询结果必须标明对应状态序号，不能只返回无版本的当前状态。

### 8.6 投影失败

投影更新失败：

- 不得提交 Inbox 成功消费标记。
- 必须支持消息重试。
- 必须防止重复事件造成重复副作用。
- 不得影响 Python 已经持久化的执行事实。
- 必须产生可观测的投影延迟或失败指标。

---

## 9. 多 Execution 聚合规则

### 9.1 默认约束

V1.0 默认一个 Run 对应一个主要 Task 和一个主要 Execution。

允许同一个 Task 关联多个 Execution，但必须由明确的业务操作创建。

### 9.2 新 Execution 的创建原因

建议区分：

| 原因 | 标识 | 说明 |
|---|---|---|
| FIRST_EXECUTION | 首次执行 | Run 第一次执行 |
| USER_RETRY | 用户重试 | 用户明确要求重新执行 |
| SYSTEM_RETRY | 系统重试 | 业务策略创建新执行 |
| REPLAY | 重放 | 受控执行重放 |
| RECOVERY_REEXECUTION | 恢复重建 | 经核验后创建新的执行实例 |

注意：普通节点 Attempt 重试不属于上述新 Execution 创建原因。

### 9.3 多 Execution 的主执行选择

Task 必须明确主要 Execution 的选择规则。

建议：

- 首次创建的 Execution 为初始主执行。
- 用户重试创建新 Execution 后，Java 明确更新 `currentExecutionId`。
- 历史 Execution 保留。
- 历史 Execution 的结果不被覆盖。
- 新 Execution 不得继承旧 Execution 的成功状态。
- 新旧 Execution 的 Usage、审计和副作用记录分别保留。

### 9.4 Run 最终状态

如果 Run 只包含一个主要 Execution，按状态映射表投影。

如果 Run 包含多个 Execution，建议：

- 当前主要 Execution 成功：Run SUCCEEDED。
- 当前主要 Execution 失败：Run FAILED。
- 当前主要 Execution 等待：Run WAITING。
- 当前主要 Execution 取消：Run CANCELED。
- 新 Execution 创建前：Run 保持原业务状态或进入明确的重试调度状态。
- 新 Execution 创建后：Run 以当前主要 Execution 的状态为准。

历史 Execution 不得直接决定 Run 当前状态。

### 9.5 重试与新 Run

用户点击“重试”时，必须由业务语义决定：

- 继续原 Execution：调用恢复。
- 对原 Execution 的失败节点进行内部重试：由 Python 执行器管理。
- 创建新的 Execution：保留原 Run，记录新旧 Execution 关系。
- 创建全新的 Run：创建新的 Run 和 Task。

不能将上述行为合并成一个含义不清的 `/retry` 操作。

---

## 10. 创建、取消、恢复和重试操作

### 10.1 Create Run

Java Public API 逻辑：

`POST /api/v1/runs`

要求：

- 用户身份认证。
- 租户权限检查。
- 资源版本校验。
- 输入 Schema 校验。
- Manifest 生成。
- Idempotency-Key。
- 请求 Hash。
- Run 和 Task 原子创建。
- 执行命令 Outbox 持久化。

相同幂等键：

- 相同规范化请求 Hash：返回原 Run。
- 不同请求 Hash：返回幂等冲突。
- 不得创建第二个 Run。

### 10.2 Create Execution

Java → Python 内部操作：

`POST /internal/v1/executions`

必须绑定：

- commandId
- tenantId
- runId
- taskId
- executionId 或由 Python 生成的执行创建关联标识
- manifestId
- manifestHash
- Delegation
- traceparent

具体接口字段以 API-010 和 API-012 为准。

如果 Execution ID 由 Python 生成，Java 必须通过命令 ID 和后续事件可靠地建立关联，不得猜测或自行拼接 Execution ID。

### 10.3 Cancel Run

Java Public API 逻辑：

`POST /api/v1/runs/{runId}/cancel`

处理流程：

1. 校验用户取消权限。
2. 检查 Run 当前状态。
3. 使用 Idempotency-Key 防止重复取消请求。
4. 持久化取消意图。
5. 更新 Run/Task 控制状态为 CANCEL_REQUESTED。
6. 发送 CancelExecution 命令。
7. Python 校验当前 Delegation 和执行状态。
8. Python 执行取消协调。
9. Python 发布取消结果事件。
10. Java 投影最终状态。

如果执行已经进入终态，重复取消不得改变终态。

### 10.4 Resume Run

Java Public API 逻辑：

`POST /api/v1/runs/{runId}/resume`

恢复操作必须：

- 验证当前用户权限。
- 验证 Run 关联 Execution。
- 验证 Execution 当前可恢复。
- 验证 Checkpoint。
- 重新检查当前 Delegation。
- 验证 Manifest Hash。
- 检查是否存在未核验 UNKNOWN。
- 使用幂等命令。
- 避免同时产生多个恢复执行者。

WAITING 不代表可以无条件恢复。

### 10.5 Retry

重试必须明确目标：

- 节点 Attempt 重试：Python 内部处理。
- 原 Execution 恢复：调用 Resume。
- 新 Execution：通过受控的新执行创建操作。
- 新 Run：调用 Create Run。

不得将 Retry 设计为没有明确语义的通用状态回退接口。

---

## 11. 幂等与命令契约

### 11.1 命令类型

建议至少支持：

| 命令 | 说明 |
|---|---|
| CreateExecution | 创建执行实例 |
| CancelExecution | 取消执行 |
| ResumeExecution | 恢复执行 |
| ReconcileExecution | 核验执行结果 |
| QueryExecution | 查询执行事实 |

命令信封使用 CONTRACT-002 和 CONTRACT-012 约定的公共消息结构。

### 11.2 命令幂等

每个控制命令必须具备稳定 commandId。

Python Inbox 应记录：

- commandId
- commandType
- tenantId
- runId
- taskId
- executionId（适用时）
- requestHash
- receivedAt
- processedAt
- processingStatus
- responseRef

相同 commandId、相同 requestHash：返回已处理结果。

相同 commandId、不同 requestHash：拒绝并记录安全事件。

### 11.3 控制命令版本

控制命令应包含：

- expectedStatus。
- expectedStatusVersion 或 expectedEventSeq。
- commandIssuedAt。
- commandDeadline。
- requestHash。

Python 必须验证执行状态是否仍满足命令前置条件。

### 11.4 创建幂等与业务幂等的区别

必须区分：

1. HTTP Idempotency-Key。
2. MQ commandId。
3. Execution ID。
4. Tool 外部业务幂等键。

它们解决不同层面的问题，不能互相替代。

---

## 12. Java 与 Python 状态一致性

### 12.1 一致性目标

采用最终一致性。

Python 执行事实提交成功后，Java 状态投影可能短暂延迟，但必须能够通过事件重试和权威查询最终收敛。

### 12.2 禁止双写真源

禁止：

- Java 和 Python 同时更新 Execution 状态。
- Java 直接写入 Python 执行数据库。
- Python 直接写入 Java `platform_db`。
- 通过共享数据库表实现状态同步。
- 以 Redis 状态覆盖数据库执行事实。

### 12.3 允许的控制写入

Java 可以写入：

- 用户取消意图。
- 用户恢复意图。
- 调度意图。
- Task 优先级。
- Run 业务管理字段。
- 状态投影。

Python 可以写入：

- Execution 状态。
- Step 和 Attempt。
- Checkpoint。
- 执行事件。
- 实际开始和结束时间。
- 执行结果。
- 错误事实。

### 12.4 状态不一致处理

如果 Java 显示 RUNNING，但 Python 查询为 SUCCESS：

- Java 不得坚持旧状态。
- 必须核验 Python 的 eventSeq。
- 通过事件补偿或权威快照更新投影。

如果 Java 显示 CANCELED，但 Python 仍为 RUNNING：

- 必须检查是否为错误投影或历史数据。
- 不能通过修改 Java 字段掩盖实际执行。
- 应触发状态对账和异常告警。

如果 Python 查询暂时不可用：

- Java 保留最后一次有效投影。
- 标记投影可能延迟。
- 不得伪造最新执行状态。

---

## 13. Usage、审批与审计关联

### 13.1 Usage

所有执行 Usage 事实必须关联：

- tenantId
- runId
- taskId
- executionId
- nodeId（适用时）
- stepId（适用时）
- attemptId（适用时）
- provider/model 信息
- usageSource
- occurredAt

Python 上报原始 Usage 事实。

Java 负责唯一 Usage 账本、去重、计价和业务报表。

### 13.2 重试 Usage

必须保留每次实际发生的模型调用 Usage。

失败 Attempt 产生的真实 Usage 不得因为后续重试成功而删除。

UNKNOWN 也不代表 Usage 为零。

### 13.3 审批

审批对象必须关联准确的 Run、Execution 和受控操作。

Java 保存审批记录和审批票据。

Python 不得自行生成“审批通过”状态。

### 13.4 审计

以下操作必须可以关联到 Run：

- 创建 Run。
- 创建 Task。
- 创建 Execution。
- 用户取消。
- 用户恢复。
- 创建新 Execution。
- 审批消费。
- Tool 外部副作用。
- UNKNOWN 核验。
- 最终结果访问。

---

## 14. 事件契约

### 14.1 Python → Java 执行事件

建议至少包含：

| 事件 | 说明 |
|---|---|
| ExecutionCreated | Execution 已持久化创建 |
| ExecutionStarted | Execution 开始执行 |
| ExecutionWaiting | Execution 进入等待 |
| ExecutionResumed | Execution 恢复 |
| ExecutionSucceeded | Execution 成功 |
| ExecutionFailed | Execution 失败 |
| ExecutionCanceled | Execution 取消完成 |
| ExecutionTimedOut | Execution 超时 |
| ExecutionProgressUpdated | 执行进度更新 |
| ExecutionResultAvailable | 执行结果可读取 |
| ExecutionReconciliationRequired | 需要外部核验 |

### 14.2 事件关联字段

事件必须包含或能通过受控引用获得：

- eventId
- eventType
- schemaVersion
- producer
- tenantId
- runId
- taskId
- executionId
- manifestHash
- eventSeq
- occurredAt
- traceparent
- payload

具体命名必须复用公共 Event Envelope，不能建立第二套不兼容字段定义。

### 14.3 事件投影规则

Java 处理事件必须：

- 验证来源身份。
- 验证租户归属。
- 验证 Run/Task/Execution 关联。
- 校验 Manifest Hash。
- 校验事件序号。
- 执行 Inbox 去重。
- 校验状态转换。
- 事务更新投影。

### 14.4 事件丢失

如果发现 eventSeq 缺口：

- 不得直接认定缺失事件无意义。
- 必须查询 Python 补齐事件或获取权威快照。
- 必须保留补偿操作审计。
- 必须产生可观测指标。

### 14.5 事件与命令不能混用

CancelExecution 是命令，不是 ExecutionCanceled 事件。

ResumeExecution 是命令，不是 ExecutionResumed 事件。

命令表达希望发生的事情。

事件表达已经持久化发生的事实。

---

## 15. 查询 API 契约

### 15.1 Java Public API

建议公开以下逻辑接口：

| 操作 | API | 说明 |
|---|---|---|
| 创建 Run | POST /api/v1/runs | 创建业务运行 |
| 查询 Run | GET /api/v1/runs/{runId} | 查询 Run 详情 |
| 查询 Run 列表 | GET /api/v1/runs | 分页查询 |
| 取消 Run | POST /api/v1/runs/{runId}/cancel | 提交取消意图 |
| 恢复 Run | POST /api/v1/runs/{runId}/resume | 提交恢复意图 |
| 查询 Task | GET /api/v1/tasks/{taskId} | 查询任务 |
| 查询 Execution | GET /api/v1/runs/{runId}/executions/{executionId} | 查询执行投影 |
| 查询事件 | GET /api/v1/runs/{runId}/events | 查询可访问事件 |
| 查询结果 | GET /api/v1/runs/{runId}/result | 获取运行结果 |

具体路径和版本以 API-008 为准，本表不替代正式 OpenAPI。

### 15.2 Python Internal API

建议支持：

| 操作 | 方向 | 说明 |
|---|---|---|
| Create Execution | Java → Python | 创建执行 |
| Query Execution | Java → Python | 获取执行事实 |
| Query Events | Java → Python | 获取事件历史 |
| Cancel Execution | Java → Python | 取消执行 |
| Resume Execution | Java → Python | 恢复执行 |
| Reconcile Execution | Java → Python | 核验外部操作 |

### 15.3 查询权限

查询 Run、Task、Execution、结果和事件时，必须执行当前用户授权。

拥有 Run ID 不代表拥有访问权限。

对无权访问的资源，应遵守 API-001 的资源隐藏和统一错误响应策略。

---

## 16. 分页与列表查询

### 16.1 列表过滤

Run 和 Task 列表建议支持：

- status
- runType / taskType
- resourceId
- userId（受权限约束）
- createdAt 时间范围
- finishedAt 时间范围
- keyword（仅允许检索已授权字段）

### 16.2 排序

默认按创建时间倒序。

排序必须使用稳定的次级排序键，例如：

```text
createdAt DESC, runId DESC
```

禁止依赖数据库无序返回结果。

### 16.3 分页

遵守 API-001 公共分页协议。

当数据量较大时优先采用游标分页。

### 16.4 列表性能

列表接口不得同步查询每个 Python Execution 的详细节点状态。

应使用 Java 状态投影。

需要精确执行详情时，再调用受控详情查询接口。

---

## 17. 数据持久化映射

本节只描述逻辑实体和职责边界，不代表数据库 DDL 已实现。

### 17.1 Java Platform

建议涉及：

| 逻辑实体 | 数据库 | 职责 |
|---|---|---|
| platform_run | platform_db | Run 业务记录 |
| platform_task | platform_db | Task 管理记录 |
| platform_run_execution_ref | platform_db | Run/Task 与 Execution 关联 |
| platform_run_projection | platform_db | Run 状态投影（如需独立表） |
| platform_execution_projection | platform_db | Execution 状态投影 |
| platform_outbox_event | platform_db | 创建和控制命令投递 |
| platform_inbox_message | platform_db | Python 事件去重 |
| platform_usage_ledger | platform_db | 唯一 Usage 账本 |
| platform_audit_log | platform_db | 操作审计 |

以上名称属于逻辑建议，必须与 DB-001、DB-007、DB-008、DB-011 的既有设计核对，不能直接当作已存在表名。

### 17.2 Python AI Engine

建议涉及：

| 逻辑实体 | 数据库 | 职责 |
|---|---|---|
| engine_execution | ai_engine_db | Execution |
| engine_step | ai_engine_db | Step |
| engine_checkpoint | ai_engine_db | Checkpoint |
| engine_event | ai_engine_db | 执行事件 |
| engine_outbox_event | ai_engine_db | 执行事件可靠投递 |
| engine_inbox_message | ai_engine_db | 命令去重 |

### 17.3 数据库隔离

必须遵守：

1. `platform_db` 仅由 Java Platform 访问。
2. `ai_engine_db` 仅由 Python AI Engine 访问。
3. 不允许跨库 JOIN。
4. 不允许跨库外键。
5. 不允许共享执行状态表。
6. 跨服务关联使用字符串 ID。
7. 跨服务数据同步使用 API 和 MQ。
8. Redis 不作为 Run、Task 或 Execution 的唯一事实存储。

---

## 18. 对账与恢复机制

### 18.1 对账目标

解决以下异常：

- Java 已创建 Run，但 Python 未创建 Execution。
- Python 已创建 Execution，但 Java 未收到事件。
- Java 投影状态落后。
- 命令重复投递。
- 事件重复投递。
- Worker 宕机。
- Outbox Relay 宕机。
- Execution 长时间没有心跳。
- Task 与 Execution 关联丢失。

### 18.2 对账机制

建议由 Java 定期检查：

- 已投递但长时间没有 ExecutionCreated 的命令。
- 状态投影长时间未更新的 Execution。
- 长时间处于 RUNNING 的任务。
- 超过 Deadline 的任务。
- 有 eventSeq 缺口的执行记录。

通过受控 Python 查询 API 获取权威执行事实。

### 18.3 创建命令未确认

如果 Java 已经提交 CreateExecution 命令，但没有收到确认：

1. 不得直接生成新的 commandId 并再次创建。
2. 优先使用原 commandId 查询处理结果。
3. 查询 Python 是否已经创建对应 Execution。
4. 如果原命令未处理，可以在幂等约束下重新投递。
5. 如果已创建，恢复关联和事件投影。
6. 如果无法确认，保持待核验状态。

### 18.4 Execution 存在但投影缺失

如果 Python 已创建 Execution，而 Java 未收到事件：

- Java 根据原始命令关联 Execution。
- 通过 Python 查询接口获取权威状态。
- 补齐缺失事件或使用带 eventSeq 的状态快照。
- 重建 Java 投影。
- 不得创建新的 Run 或重复 Execution。

### 18.5 对账权限

对账操作必须使用服务身份。

对账不能绕过租户隔离、Delegation 和当前授权规则。

---

## 19. 安全约束

### 19.1 身份与授权

- Java 是唯一用户身份和授权权威。
- Python 验证服务身份和 Delegation。
- 所有受保护执行操作动态检查授权。
- Run ID、Task ID、Execution ID 都不是授权凭证。
- MQ 中的 tenantId 不能单独证明租户归属。

### 19.2 Manifest

Run 创建时固定 Manifest。

Execution 必须验证 Manifest Hash。

运行恢复和对账不能自动获取最新配置替换原 Manifest。

### 19.3 结果访问

历史 Run 的结果、日志、Step 输出和文件引用都必须执行当前授权检查。

即使 Run 曾经成功，当前用户也可能已经失去资源访问权限。

### 19.4 控制权限

取消、恢复、重试、新 Execution 创建必须分别检查权限。

不能只检查“用户是否有权查看 Run”。

---

## 20. 可观测性与运行指标

### 20.1 Trace 关联

跨服务必须传播 Trace Context。

Trace 至少关联：

- tenantId（使用受控标签，避免高基数）
- runId
- taskId
- executionId
- commandId
- eventId
- traceId

不得将 Delegation Token、Secret Lease 或 Provider Key 写入 Trace。

### 20.2 指标

建议至少采集：

| 指标 | 说明 |
|---|---|
| run_created_total | Run 创建总数 |
| task_queued_total | Task 排队数量 |
| execution_created_total | Execution 创建总数 |
| execution_duration_seconds | 执行耗时 |
| execution_waiting_total | 等待执行数量 |
| execution_failed_total | 失败数量 |
| execution_unknown_total | UNKNOWN 数量 |
| execution_cancel_latency_seconds | 取消确认耗时 |
| command_delivery_lag_seconds | 命令投递延迟 |
| event_projection_lag_seconds | 事件投影延迟 |
| projection_gap_total | 事件序号缺口 |
| execution_reconciliation_total | 执行对账次数 |
| idempotency_conflict_total | 幂等冲突次数 |

### 20.3 告警

建议重点关注：

- Execution 创建命令长期未确认。
- RUNNING 长时间无进度。
- Java 投影持续落后。
- 事件序号缺口持续存在。
- UNKNOWN 数量异常增加。
- 取消请求长期未确认。
- Outbox/Inbox 积压。
- 对账持续失败。

---

## 21. 错误码

以下为建议错误码，最终以 CONTRACT-002 和 API-015 的统一注册表为准。

| 错误码 | 含义 | 处理 |
|---|---|---|
| RUN_NOT_FOUND | Run 不存在 | 返回资源错误 |
| RUN_STATE_CONFLICT | Run 状态冲突 | 拒绝控制操作 |
| RUN_IDEMPOTENCY_CONFLICT | Run 幂等冲突 | 返回 409 |
| RUN_VERSION_MISMATCH | Run 版本不匹配 | 拒绝操作 |
| TASK_NOT_FOUND | Task 不存在 | 返回资源错误 |
| TASK_STATE_CONFLICT | Task 状态冲突 | 拒绝操作 |
| EXECUTION_NOT_FOUND | Execution 不存在 | 返回资源错误 |
| EXECUTION_ALREADY_EXISTS | Execution 已存在 | 返回原结果或冲突 |
| EXECUTION_STATE_CONFLICT | Execution 状态冲突 | 拒绝操作 |
| EXECUTION_MANIFEST_MISMATCH | Manifest 不匹配 | 拒绝执行 |
| EXECUTION_BINDING_MISMATCH | Run/Task/Execution 关联不匹配 | 拒绝执行 |
| EXECUTION_NOT_RESUMABLE | Execution 不可恢复 | 拒绝恢复 |
| EXECUTION_NOT_CANCELABLE | Execution 不可取消 | 返回当前状态 |
| EXECUTION_UNKNOWN_REQUIRES_RECONCILIATION | 外部结果未知 | 必须核验 |
| COMMAND_DUPLICATE | 命令重复 | 幂等返回 |
| COMMAND_HASH_MISMATCH | 命令 Hash 不一致 | 拒绝并审计 |
| EVENT_SEQUENCE_GAP | 事件序号缺口 | 触发补偿 |
| EVENT_DUPLICATE | 重复事件 | 幂等忽略 |
| PROJECTION_UPDATE_FAILED | 投影更新失败 | 重试 |
| PROJECTION_STALE | 状态投影落后 | 查询补偿 |
| TENANT_BINDING_MISMATCH | 租户绑定不一致 | 拒绝并审计 |
| RUN_AUTHORIZATION_DENIED | Run 授权拒绝 | Fail Closed |

错误响应必须符合统一错误契约，不得返回内部数据库结构和敏感执行内容。

---

## 22. 与其他契约的依赖关系

| 契约 | 依赖内容 |
|---|---|
| CONTRACT-001 | 契约产物目录与治理 |
| CONTRACT-002 | 公共 Schema、统一响应和消息基础结构 |
| CONTRACT-003 | Delegation 与动态授权 |
| CONTRACT-004 | Manifest 与执行配置快照 |
| CONTRACT-005 | Tool 策略和资源范围 |
| CONTRACT-006 | Tool Adapter 与外部连接器 |
| CONTRACT-007 | Workflow Execution、节点状态和 Checkpoint |
| API-001 | 接口总体规范 |
| API-008 | 对话、Run 与任务管理 API |
| API-010 | Python 内部执行 API |
| API-011 | Python 回调与事件 |
| API-012 | Outbox、Inbox 与消息事件 |
| API-015 | 错误码和重试规范 |
| DB-001 | Java 平台基础数据库 |
| DB-007 | 对话、任务与运行管理数据库 |
| DB-008 | 审批、Usage 与审计数据库 |
| DB-009 | Python AI Engine 执行数据库 |
| DB-011 | Outbox、Inbox 与事件持久化数据库 |

字段和状态必须复用对应上游契约，不得在本文件中形成冲突定义。

---

## 23. 待决策事项

| 编号 | 决策事项 | 待明确内容 |
|---|---|---|
| RUN-DEC-001 | Run 与 Task 关系 | 是否永久保持一对一主关系 |
| RUN-DEC-002 | 多 Execution 策略 | 同一 Task 是否允许多个 Execution |
| RUN-DEC-003 | 新 Execution 创建权限 | 用户、系统和管理员的权限边界 |
| RUN-DEC-004 | Execution ID 生成方 | Python 生成或由 Java 预分配 |
| RUN-DEC-005 | Run 状态聚合 | 多 Execution 的最终状态计算 |
| RUN-DEC-006 | Task 排队模型 | Java 调度与 Python 调度的边界 |
| RUN-DEC-007 | 命令超时 | 创建、取消、恢复命令的确认期限 |
| RUN-DEC-008 | 状态投影刷新 | 事件驱动和定期对账策略 |
| RUN-DEC-009 | 投影快照 | 是否提供权威状态快照 API |
| RUN-DEC-010 | Run 结果保留 | 结果、事件和历史状态保留周期 |
| RUN-DEC-011 | 用户重试语义 | 新 Execution 或新 Run 的产品交互定义 |
| RUN-DEC-012 | 长任务心跳 | Execution 心跳和无进度告警阈值 |
| RUN-DEC-013 | 任务优先级 | 租户、公平调度和优先级规则 |
| RUN-DEC-014 | Run 并发限制 | 用户、租户和资源级并发限制 |
| RUN-DEC-015 | 对账策略 | 对账频率、批量大小和异常处理 |
| RUN-DEC-016 | 终态修改 | 是否允许任何受控终态修正及审计要求 |

上述事项应通过 ADR/DEC 或对应治理记录冻结。

---

## 24. 契约产物映射

建议机器可读产物：

| 路径 | 文件 | 用途 |
|---|---|---|
| contracts/run/run.schema.json | Run Schema | Run 对象 |
| contracts/run/run-status.schema.json | Run 状态 Schema | Run 状态 |
| contracts/task/task.schema.json | Task Schema | Task 对象 |
| contracts/task/task-status.schema.json | Task 状态 Schema | Task 状态 |
| contracts/execution/execution.schema.json | Execution Schema | Execution 对象 |
| contracts/execution/execution-status.schema.json | Execution 状态 Schema | 执行状态 |
| contracts/execution/execution-reference.schema.json | Execution 关联 Schema | Run/Task 关联 |
| contracts/execution/execution-command.schema.json | 执行命令 Schema | 创建与控制命令 |
| contracts/execution/execution-event.schema.json | 执行事件 Schema | Python → Java |
| contracts/projection/status-projection.schema.json | 状态投影 Schema | Java 查询视图 |
| contracts/projection/projection-snapshot.schema.json | 投影快照 Schema | 对账与重建 |
| contracts/run/README.md | Run 契约索引 | 产物说明 |

这些路径为目标目录规划，不表示文件已经写入仓库。

### 24.1 机器产物治理

- 公共字段复用 CONTRACT-002。
- 安全字段复用 CONTRACT-003。
- Manifest 字段复用 CONTRACT-004。
- Tool 字段复用 CONTRACT-005、CONTRACT-006。
- Workflow 字段复用 CONTRACT-007。
- 事件信封复用 CONTRACT-002 和 CONTRACT-012。
- OpenAPI 负责接口字段。
- JSON Schema 负责结构校验。
- Compatibility Fixtures 负责兼容性测试。

不得为相同字段重复维护多个互相独立的定义。

---

## 25. 验收标准

### 25.1 对象关系

- [ ] 创建 Run 时能够在 Java 本地事务中建立 Run 和主要 Task。
- [ ] Run、Task、Execution 使用不同 ID。
- [ ] Python Execution 能够关联准确的 Run 和 Task。
- [ ] Execution 创建后不能更换 Manifest。
- [ ] 同一个 Run 创建新 Execution 时保留历史关系。
- [ ] 节点 Attempt 重试不会错误创建新 Run。

### 25.2 幂等性

- [ ] 相同 HTTP 幂等键和相同请求 Hash 返回原 Run。
- [ ] 相同 HTTP 幂等键和不同请求 Hash 返回冲突。
- [ ] 相同 commandId 重复投递不会创建重复 Execution。
- [ ] 相同 commandId 不同请求 Hash 被拒绝。
- [ ] 重复取消命令不会产生重复控制副作用。
- [ ] 重复恢复命令不会产生并发恢复执行者。

### 25.3 状态投影

- [ ] Python Execution 状态是唯一执行真源。
- [ ] Java 只能根据事件或权威查询更新投影。
- [ ] 旧 eventSeq 不覆盖新状态。
- [ ] 重复 eventId 不产生重复投影副作用。
- [ ] eventSeq 缺口触发补偿。
- [ ] Python 不可用时保留最后有效投影。
- [ ] Java 不会在未收到确认时自行将任务标记为 CANCELED。

### 25.4 多 Execution

- [ ] 新 Execution 有明确创建原因。
- [ ] 新 Execution 使用新的 executionId。
- [ ] 历史 Execution 保留。
- [ ] 新旧 Execution 的 Usage 独立关联。
- [ ] 新 Execution 不会继承旧 Execution 的 SUCCESS。
- [ ] 外部副作用未知时不得直接创建自动重执行。

### 25.5 安全

- [ ] Run、Task 和 Execution 查询执行当前授权。
- [ ] 不允许跨租户关联。
- [ ] 不允许仅凭 ID 访问执行数据。
- [ ] 恢复时重新检查 Delegation。
- [ ] Manifest Hash 不匹配时拒绝执行。
- [ ] 历史结果读取执行当前 ACL 检查。

### 25.6 故障恢复

- [ ] Java 创建命令未确认时能使用原 commandId 对账。
- [ ] Python 已创建 Execution、Java 未收到事件时能够补建投影。
- [ ] Outbox Relay 重启后可以继续投递。
- [ ] Inbox 消费失败后能够安全重试。
- [ ] Java 投影能够通过 Python 权威状态重建。
- [ ] 对账过程不会创建重复 Run 或 Execution。

---

## 26. 最终约束总结

本契约确定以下核心设计原则：

1. Run 是业务运行请求，由 Java Platform 管理。
2. Task 是平台任务管理对象，由 Java Platform 管理。
3. Execution 是实际执行实例，由 Python AI Engine 管理。
4. Execution 的状态、Step、Attempt 和 Checkpoint 以 Python 为唯一真源。
5. Java 维护 Run、Task 和 Execution 的业务状态投影。
6. Run、Task、Execution 使用独立标识。
7. 默认一个 Run 对应一个主要 Task 和一个主要 Execution。
8. 节点内部重试不等于创建新 Execution。
9. 恢复原 Execution 不等于创建新 Run。
10. 新 Execution 必须保留与原 Execution 的关系。
11. 创建、取消、恢复均采用幂等命令。
12. 命令表达控制意图，事件表达已经发生的事实。
13. Java 不得将未经 Python 确认的取消请求标记为最终取消。
14. Python Execution 事件通过 Inbox、Outbox 可靠同步。
15. Java 状态投影必须根据 eventSeq 处理重复、乱序和缺口。
16. Java 和 Python 不共享执行状态表。
17. Usage、审批和审计必须能够追溯到 Run、Task 和 Execution。
18. 外部副作用 UNKNOWN 未核验前不得盲目重执行。
19. Manifest 固定配置，授权保持动态。
20. 本契约不代表 API、Schema、数据库 DDL 或代码已经实现。

**文档状态：V1.0-DRAFT。**

**实现状态：本文件仅定义跨服务契约，不代表已创建机器可读 Schema、OpenAPI、数据库表或执行代码。**