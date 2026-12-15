# CONTRACT-007《Workflow 执行、节点状态与检查点契约》

**文档编号**：CONTRACT-007  
**文档名称**：Workflow 执行、节点状态与检查点契约  
**版本**：V1.0-DRAFT  
**所属项目**：Enterprise AI Agent / RAG Platform  
**所属阶段**：07-接口与事件契约  
**适用服务**：Java Platform、Python AI Engine、React  
**文档状态**：设计草案，待相关技术决策冻结  
**规范级别**：跨服务执行契约

---

## 1. 文档目标

### 1.1 建设目标

定义 Workflow 从发布、创建运行、节点调度、状态流转、检查点持久化，到暂停、恢复、取消和异常处理的统一执行契约。

本契约重点解决：

1. Workflow 定义与运行实例之间的版本绑定。
2. Workflow 图结构、节点类型和边的执行语义。
3. 节点、步骤、Attempt 和 Workflow Instance 的状态定义。
4. 顺序、条件分支、并行与汇合的执行规则。
5. 检查点的持久化、恢复与幂等语义。
6. Tool、Model、RAG 等节点的动态授权边界。
7. 审批等待、外部副作用和 UNKNOWN 状态处理。
8. Java 状态投影与 Python 执行事实之间的职责边界。
9. Workflow 事件、消息和运行追踪的一致性要求。

### 1.2 非目标

本契约不负责：

- 定义 Workflow 管理页面的交互细节。
- 定义完整的 Workflow 编辑器 UI 协议。
- 实现 LangGraph 或其他具体执行框架。
- 规定所有节点的业务实现。
- 定义数据库最终 DDL。
- 定义所有 Tool、Model、RAG API 的详细参数。
- 将 Java Platform 变成第二套 Workflow 执行引擎。

具体节点能力由对应的 API、Tool、Model、RAG 契约补充。

### 1.3 设计原则

| 原则 | 约束 |
|---|---|
| 单一配置真源 | Java Platform 管理 Workflow 定义、版本、发布和权限 |
| 单一执行真源 | Python AI Engine 管理运行实例、节点执行、Attempt 和 Checkpoint |
| 版本不可变 | 已发布 WorkflowVersion 不允许原地修改 |
| 执行确定性 | 相同版本、输入、Manifest 和已提交执行记录必须具有可恢复的执行语义 |
| 授权动态化 | Manifest 不冻结授权；每个受保护执行边界均需检查当前权限 |
| 检查点持久化 | 恢复必须依据已持久化的执行事实，而不是重新猜测运行进度 |
| 外部副作用安全 | 无法确认外部操作结果时必须进入 UNKNOWN，不得盲目重试 |
| 消息至少一次 | 依赖 Outbox/Inbox、幂等和状态 CAS，不宣称端到端 Exactly Once |

---

## 2. 服务职责与数据所有权

### 2.1 Java Platform 职责

Java Platform 是 Workflow 的管理与治理中心，负责：

- Workflow 定义管理。
- Workflow 布局与编辑版本管理。
- WorkflowVersion 发布与废弃。
- 节点类型、资源绑定和管理权限。
- Workflow 所引用的 Agent、Tool、Model、Prompt、Knowledge Base 等资源的管理。
- 发布前的管理权限和资源归属检查。
- 调用 Python 执行无副作用的完整图校验。
- 保存 Python 返回的校验回执。
- 创建 Run/Task 并生成执行 Manifest。
- 对运行创建、取消、恢复等控制操作进行身份和权限校验。
- 将 Python 运行事实投影到 Java 平台任务视图。
- 保存审计、审批、Usage 和业务侧查询记录。

Java 不负责实际节点调度，也不维护第二套可独立推进的 Workflow 状态机。

### 2.2 Python AI Engine 职责

Python AI Engine 是 Workflow 的执行中心，负责：

- Workflow 图的完整执行校验。
- Workflow 执行计划生成。
- 节点调度和节点输入解析。
- 节点执行、Attempt 管理和结果保存。
- 条件分支计算和分支选择记录。
- 并行节点执行和汇合。
- 执行预算和 Deadline 控制。
- 检查点生成、持久化和恢复。
- Tool、Model、RAG 等节点的实际调用。
- 审批等待和恢复执行。
- 取消处理与外部副作用核验。
- 执行事件和节点事件持久化。
- Workflow 执行结果、错误和 Usage 事实回报。

### 2.3 React 职责

React 仅负责：

- Workflow 编辑和展示。
- 节点、边和布局交互。
- 调用 Java Public API。
- 展示运行状态、节点状态和执行日志。
- 展示暂停、失败、审批等待等运行状态。
- 提交取消、恢复等用户控制意图。

React 不得直接访问 Python AI Engine 内部执行 API，也不得自行认定节点执行成功或审批通过。

### 2.4 唯一真源

| 数据 | 唯一真源 | 说明 |
|---|---|---|
| Workflow 定义 | Java Platform | 管理配置 |
| WorkflowVersion | Java Platform | 已发布版本不可变 |
| Workflow 发布状态 | Java Platform | 管理状态 |
| Workflow 校验回执 | Python 生成，Java 保存 | 必须绑定准确版本和 Hash |
| Workflow Manifest | Java 生成，Python 验证并执行 | 固定配置快照 |
| Workflow Execution | Python AI Engine | 执行实例 |
| Node Execution | Python AI Engine | 节点执行事实 |
| Step / Attempt | Python AI Engine | 执行过程 |
| Checkpoint | Python AI Engine | 恢复依据 |
| 执行事件 | Python AI Engine | 事件事实源 |
| Task 状态投影 | Java Platform | 面向管理端查询 |
| 用户授权 | Java Platform | 动态授权真源 |
| 审批记录 | Java Platform | 审批与一次性消费真源 |
| Usage 唯一账本 | Java Platform | Python 上报原始计量事实 |

---

## 3. Workflow 定义与版本契约

### 3.1 定义结构

Workflow 定义至少包含：

| 字段 | 类型 | 说明 |
|---|---|---|
| schemaVersion | string | Workflow 图协议版本 |
| inputSchema | object | Workflow 输入 JSON Schema |
| outputSchema | object | Workflow 输出 JSON Schema |
| nodes | array | 节点定义集合 |
| edges | array | 节点连接关系 |
| uiMetadata | object | 编辑器布局元数据 |

示意结构（**schema 骨架占位，非可执行工作流定义**；`nodes`/`edges` 为空表示不构成完整图）：

```text
{
  "schemaVersion": "1.0",
  "inputSchema": {
    "type": "object"
  },
  "outputSchema": {
    "type": "object"
  },
  "nodes": [],
  "edges": [],
  "uiMetadata": {
    "viewport": {},
    "positions": {}
  }
}
```

以上为结构示意，不代表完整 JSON Schema，也不满足工作流图的连通性要求（须有 START 且至少一个 END）。

### 3.2 节点定义

节点定义至少包含：

| 字段 | 说明 |
|---|---|
| nodeId | Workflow 内唯一节点标识 |
| nodeType | 节点类型 |
| nodeVersion | 节点协议或能力版本 |
| name | 节点名称 |
| config | 节点配置 |
| inputMapping | 输入映射 |
| outputSchema | 输出结构 |
| timeout | 节点执行超时配置 |
| retryPolicy | 节点重试策略 |
| resourceBindings | 外部资源绑定 |

约束：

1. `nodeId` 在同一 WorkflowVersion 内唯一。
2. `nodeType` 必须来自已注册节点类型。
3. `nodeVersion` 必须是受支持的节点协议版本。
4. 节点配置必须通过对应 JSON Schema 校验。
5. 节点不得通过任意 Python 类名或模块名加载执行代码。
6. 节点不得自行扩大 Manifest 中的资源范围。
7. 节点配置中不得包含 Provider Key、长期 Token 或其他秘密。
8. 节点引用的外部资源必须属于当前租户允许的资源范围。

### 3.3 边定义

边至少包含：

| 字段 | 说明 |
|---|---|
| edgeId | 边唯一标识 |
| sourceNodeId | 来源节点 |
| targetNodeId | 目标节点 |
| sourcePort | 来源端口 |
| targetPort | 目标端口 |
| condition | 条件表达式或分支标识 |
| priority | 条件分支优先级 |

边的语义由节点类型决定。

普通节点的输出边不能被解释为任意条件分支；条件节点必须显式声明分支规则。

### 3.4 UI Metadata

`uiMetadata` 用于保存编辑器布局信息，例如：

- 节点坐标。
- 画布缩放。
- 视口位置。
- 节点折叠状态。
- 连线显示信息。

`uiMetadata`：

1. 不参与 Workflow 执行语义。
2. 不得包含脚本或可执行代码。
3. 不得包含运行输出或敏感信息。
4. 不得改变节点调度顺序。
5. 不参与 `definitionHash` 的计算。

### 3.5 WorkflowVersion 不可变

Workflow 发布后，以下内容必须绑定到准确版本：

- Workflow 定义。
- 节点配置。
- 节点类型及协议版本。
- 节点资源绑定。
- 输入输出 Schema。
- 边和分支规则。
- 执行策略。
- `definitionHash`。

已发布版本不得通过修改原记录实现升级。

需要修改时，创建新的 WorkflowVersion。

运行实例必须使用创建时确定的 WorkflowVersion，不得在恢复时自动切换到最新版本。

---

## 4. 节点类型与执行能力

### 4.1 首版节点类型

首版支持以下基础节点：

| 节点类型 | 标识 | 主要职责 | 首版要求 |
|---|---|---|---|
| 开始节点 | START | Workflow 入口 | 必须且只能一个 |
| 结束节点 | END | Workflow 出口 | 至少一个 |
| 模型节点 | LLM | 调用模型 | 支持版本绑定和 Usage |
| 检索节点 | RAG | 知识检索 | 必须执行 ACL 和 Generation 过滤 |
| 工具节点 | TOOL | 调用 Tool | 必须执行动态授权 |
| 条件节点 | CONDITION | 根据结果选择分支 | 必须记录分支结果 |

### 4.2 扩展节点类型

以下节点属于扩展能力，必须单独完成节点协议、状态语义、预算、授权和恢复设计后才能启用：

- AGENT
- HTTP
- PARALLEL
- LOOP
- APPROVAL
- SUB_WORKFLOW

不得因为底层执行框架支持某种节点类型，就直接将其视为平台已支持能力。

### 4.3 节点能力注册

Python AI Engine 必须维护受信任的节点类型注册表。

每种节点类型至少声明：

- 节点类型标识。
- 支持的协议版本。
- 输入 Schema。
- 输出 Schema。
- 执行器标识。
- 是否有外部副作用。
- 是否支持取消。
- 是否支持安全重试。
- 是否需要动态授权。
- 是否可能产生 Usage。
- 是否允许并行执行。
- 是否支持检查点恢复。

节点注册表必须由可信部署配置或受控扩展机制管理。

禁止：

- 从模型输出直接加载 Python 模块。
- 从用户输入动态执行任意代码。
- 通过修改节点配置绕过注册表。
- 将未知节点类型自动降级成普通节点。

---

## 5. Workflow 图校验契约

### 5.1 校验职责

Java Platform 负责管理层预校验：

- Workflow 所有者是否有编辑权限。
- 引用资源是否存在。
- 引用资源是否属于当前租户。
- 节点配置是否满足管理层约束。
- 引用资源是否处于允许绑定的生命周期状态。

Python AI Engine 负责执行层完整校验：

- 图结构是否合法。
- 节点类型是否支持。
- 边和端口是否合法。
- 输入输出类型是否兼容。
- 变量引用是否有效。
- 节点依赖关系是否满足支配规则。
- 是否存在无法到达的节点。
- 是否存在无法到达 END 的执行路径。
- 模型、Tool、RAG 等节点能力是否满足执行要求。
- 执行预算是否满足约束。

### 5.2 必须通过的图校验

发布校验至少包括：

| 校验项 | 规则 |
|---|---|
| START | 恰好一个 START |
| END | 至少一个 END |
| 节点 ID | 不得重复 |
| 边 ID | 不得重复 |
| 边引用 | source 和 target 必须存在 |
| 端口引用 | 必须匹配节点定义 |
| 无环 | 首版 DAG 不允许环 |
| 孤立节点 | 不允许无意义孤立节点 |
| 可达性 | 所有有效节点必须可从 START 到达 |
| 终止性 | 每条有效执行路径必须能够到达 END |
| 条件分支 | 必须声明有序 cases 和 default |
| 类型兼容 | 输出类型必须满足目标输入类型 |
| 变量引用 | 引用必须存在且类型匹配 |
| 变量支配 | 引用变量必须在所有到达路径上已产生 |
| 资源归属 | 引用资源必须满足同租户约束 |
| 节点能力 | 必须存在受支持的节点执行器 |
| 预算 | 执行预算必须符合平台限制 |

### 5.3 条件分支

CONDITION 节点必须定义：

- 有序条件列表。
- 每个条件对应的输出分支。
- default 分支。
- 条件表达式协议版本。

执行时：

1. 只允许执行一次分支判定。
2. 判定结果必须持久化。
3. 未选中的分支标记为 `SKIPPED`。
4. 恢复时不得重新计算已提交的分支条件。
5. 分支表达式执行失败必须形成明确错误，不能默认为 default。

### 5.4 变量引用与支配关系

节点输入映射支持：

- 字面量。
- Workflow 输入变量。
- 上游节点输出引用。
- 受控系统上下文引用。

禁止引用：

- 不存在的节点输出。
- 尚未完成的上游节点输出。
- 不在当前执行路径上的条件分支输出。
- 未授权访问的资源字段。
- 未声明的系统内部变量。

对于条件分支汇合后的节点，引用变量必须保证在所有可能到达路径上均已定义，或者显式提供默认值。

### 5.5 发布校验流程

建议流程：

1. Java 获取准确 WorkflowVersion。
2. Java 执行管理层权限和资源检查。
3. Java 计算并提交定义 Hash。
4. Java 调用 Python 无副作用 Validate API。
5. Python 加载对应版本定义并执行完整图校验。
6. Python 返回校验结果和校验回执。
7. Java 校验回执中的租户、Workflow、Version 和 Hash。
8. Java 使用 CAS 完成发布状态更新。

校验回执至少绑定：

- tenantId
- workflowId
- workflowVersionId
- schemaVersion
- definitionHash
- validatorVersion
- validationStatus
- validatedAt
- validationReportHash

校验回执只证明指定定义通过指定版本校验器，不代表运行时授权已经通过。

运行创建时仍必须检查 Manifest 和当前授权。

---

## 6. Workflow 发布与运行版本绑定

### 6.1 发布约束

只有满足以下条件的 WorkflowVersion 才能发布：

- 图校验通过。
- 所有节点类型均已注册。
- 资源引用合法。
- 资源版本明确。
- 节点配置符合 Schema。
- 预算与超时策略合法。
- 校验回执与定义 Hash 一致。
- 发布者具备发布权限。

### 6.2 运行绑定

每次 Workflow 运行必须绑定：

- `workflowId`
- `workflowVersionId`
- `definitionHash`
- `manifestHash`
- `schemaVersion`
- `validatorVersion`

Python 不得仅凭 `workflowId` 获取最新版本并执行。

### 6.3 Manifest 关系

Workflow 执行必须使用 CONTRACT-004 定义的 Manifest 契约。

Manifest 用于固定运行所依赖的非秘密配置快照，例如：

- WorkflowVersion。
- AgentVersion。
- ToolVersion。
- ModelVersion。
- PromptVersion。
- Knowledge Base 和 Generation 引用。
- 节点能力版本。
- 执行策略和预算配置。
- 相关资源配置 Hash。

Manifest 不得包含：

- Provider Key 明文。
- 用户长期 Token。
- 长期授权凭证。
- 审批通过状态。
- 可替代当前授权检查的静态权限快照。

### 6.4 版本变化处理

运行期间：

- Workflow 新版本发布，不影响旧运行。
- Tool 新版本发布，不自动替换旧运行绑定。
- Prompt 新版本发布，不自动替换旧运行绑定。
- Model 路由策略变更，不得违反 Manifest 约束。
- 资源被撤权、禁用或删除时，必须动态执行授权和生命周期检查。

Manifest 固定配置，不意味着固定授权。

---

## 7. Workflow Execution 状态机

### 7.1 Instance 状态

Workflow Execution 状态建议如下：

| 状态 | 含义 | 是否终态 |
|---|---|---|
| CREATED | 已创建，尚未开始执行 | 否 |
| RUNNING | 正在执行 | 否 |
| WAITING | 等待审批、外部条件或可恢复的不确定结果核验 | 否 |
| SUCCESS | 全部有效执行路径成功完成 | 是 |
| FAILED | 执行失败且不可继续恢复 | 是 |
| CANCELED | 已确认取消 | 是 |
| TIMEOUT | 超过执行 Deadline 且已完成必要终止处理 | 是 |

### 7.2 状态流转

允许的主要状态流转：

```text
CREATED
   |
   v
RUNNING
   |------> SUCCESS
   |------> FAILED
   |------> WAITING
   |------> CANCELED
   |------> TIMEOUT

WAITING
   |------> RUNNING
   |------> FAILED
   |------> CANCELED
   |------> TIMEOUT
```

约束：

1. 状态变更必须由 Python 执行状态机产生。
2. Java 只能投影 Python 的执行事实。
3. Java 的取消操作是控制意图，不是立即修改执行终态。
4. Python 必须在确认执行停止后报告 `CANCELED`。
5. WAITING 必须记录等待原因和恢复条件。
6. FAILED 不得仅因为收到重复消息而恢复为 RUNNING。
7. TIMEOUT 不代表所有外部副作用都已成功终止，必要时仍须保留核验信息。

### 7.3 状态版本

每次 Execution 状态变更必须产生单调递增的事件序号或状态版本。

建议字段：

- `eventSeq`
- `statusVersion`
- `previousStatus`
- `currentStatus`
- `occurredAt`

Java 投影只接受比当前投影序号更新的事件。

重复事件必须幂等处理；乱序旧事件不得覆盖新状态。

---

## 8. 节点执行状态机

### 8.1 Node 状态

| 状态 | 含义 | 是否终态 |
|---|---|---|
| PENDING | 等待调度 | 否 |
| RUNNING | 正在执行 | 否 |
| SUCCESS | 执行成功 | 是 |
| FAILED | 执行失败 | 是 |
| SKIPPED | 当前执行路径未选中 | 是 |
| UNKNOWN | 外部操作结果无法确认 | 否，需核验 |
| CANCELED | 节点已确认取消 | 是 |
| TIMEOUT | 节点执行超时 | 视副作用核验情况 |

### 8.2 节点状态约束

- PENDING 只能在满足调度条件后进入 RUNNING。
- RUNNING 成功完成后进入 SUCCESS。
- 未选中条件分支的节点进入 SKIPPED。
- SKIPPED 不得被统计为 SUCCESS。
- 外部副作用结果不明确时进入 UNKNOWN。
- UNKNOWN 不得直接作为普通失败重试。
- CANCELED 必须有执行终止依据。
- TIMEOUT 不能掩盖已经发出的外部请求结果未知这一事实。

### 8.3 Attempt

一次节点执行尝试必须有独立 Attempt 记录。

Attempt 至少关联：

- executionId
- nodeId
- attemptNo
- stepId
- startedAt
- finishedAt
- status
- inputRef
- outputRef
- errorCode
- traceId

失败 Attempt 不得被后续成功 Attempt 覆盖。

例如：

```text
Node: llm-summary

Attempt 1: FAILED
Attempt 2: SUCCESS

Node Status: SUCCESS
```

节点最终状态与单次 Attempt 状态必须分开记录。

### 8.4 重试约束

允许重试的典型场景：

- 明确可重试的临时网络错误。
- 服务暂时不可用。
- 明确未发生外部副作用的失败。
- 节点执行器明确声明支持安全重试。

禁止自动重试的典型场景：

- Schema 校验失败。
- 权限拒绝。
- 资源不存在。
- 审批未通过。
- 参数不合法。
- 外部副作用结果未知。
- 已超过执行 Deadline。
- 节点不支持安全重试。

重试策略必须受到：

- 最大 Attempt 次数。
- 节点 Deadline。
- Workflow 总 Deadline。
- 租户预算。
- 模型和 Tool 调用预算。

共同约束。

重试次数和退避算法属于运行策略，不允许节点配置绕过平台最大限制。

---

## 9. Step 与执行记录契约

### 9.1 Step 定义

Step 是 Python 执行引擎中一次可持久化的执行单元。

一个 Node Execution 可以对应一个或多个 Step。

例如：

```text
Workflow Execution
  |
  +-- Node: RAG
  |     |
  |     +-- Step: authorization_check
  |     +-- Step: query_embedding
  |     +-- Step: vector_retrieval
  |     +-- Step: rerank
  |
  +-- Node: LLM
        |
        +-- Step: prompt_render
        +-- Step: model_invocation
        +-- Step: usage_capture
```

以上为执行结构示意，具体 Step 划分由节点执行器定义。

### 9.2 Step 最低字段

- `stepId`
- `executionId`
- `nodeId`
- `stepSeq`
- `attemptNo`
- `kind`
- `status`
- `inputRef`
- `outputRef`
- `errorCode`
- `startedAt`
- `finishedAt`

### 9.3 执行记录原则

1. Step 序号在同一 Execution 内保持稳定。
2. 不覆盖已经提交的历史 Step。
3. 输入和输出优先保存受控引用，不在事件中复制大对象。
4. 敏感信息不得写入普通日志。
5. Step 的执行结果必须能关联到 Trace。
6. 对外部调用必须保存稳定的逻辑调用标识。
7. 失败重试必须产生新的 Attempt 记录。

---

## 10. 顺序、分支与并行执行语义

### 10.1 顺序执行

普通节点按图依赖关系执行。

只有当所有必需的前置节点成功，并且输入映射可以解析时，节点才可以进入 RUNNING。

不能通过节点数组的存储顺序推断执行顺序。

### 10.2 条件分支

条件节点必须在前置输入完整后执行。

条件节点提交的分支选择结果必须持久化，至少包括：

- conditionNodeId
- selectedBranchId
- evaluatedAt
- evaluationVersion
- inputHash
- resultHash

恢复时读取已提交的分支结果，不重新求值。

### 10.3 并行节点

首版 Workflow 图协议为单 Token DAG，不承诺完整并行节点语义。

后续引入 PARALLEL 时，必须明确：

- 并行分支标识。
- 分支数量上限。
- 并行度上限。
- 分支预算分配。
- 分支独立状态。
- 汇合策略。
- 部分分支失败策略。
- 取消传播。
- 检查点一致性。

不得仅通过同时启动多个 Python Task 就宣称支持完整并行 Workflow。

### 10.4 汇合节点

扩展并行语义时，汇合节点必须声明：

- ALL：等待所有分支。
- ANY：任一分支成功即可继续。
- QUORUM：达到指定成功数量继续。

这些策略只有在对应版本协议明确支持后才能使用。

未完成汇合的分支不能被忽略后直接认定整体成功。

### 10.5 循环节点

首版 DAG 禁止环。

未来支持 LOOP 时，必须明确：

- 最大循环次数。
- 单次循环预算。
- 总 Deadline。
- 循环变量 Schema。
- 每轮检查点。
- 退出条件。
- 失败与取消语义。

禁止无界循环。

---

## 11. Checkpoint 检查点契约

### 11.1 检查点目标

Checkpoint 用于在 Worker 宕机、进程重启、等待审批或外部条件变化后恢复原执行实例。

Checkpoint 必须描述已经持久化的执行进度，而不是仅记录一个当前节点 ID。

### 11.2 检查点内容

Checkpoint 至少包含：

| 字段 | 说明 |
|---|---|
| executionId | 执行实例 |
| checkpointSeq | 检查点递增序号 |
| workflowVersionId | 固定 WorkflowVersion |
| definitionHash | Workflow 定义 Hash |
| manifestHash | Manifest Hash |
| nextAction | 下一步执行动作 |
| completedNodeRefs | 已完成节点结果引用 |
| selectedBranches | 已提交分支选择 |
| pendingNodes | 尚未完成的节点 |
| waitingState | 等待状态 |
| budgetState | 剩余预算 |
| eventSeq | 对应事件游标 |
| createdAt | 检查点时间 |

### 11.3 检查点安全约束

Checkpoint 不得保存：

- Provider Key 明文。
- 用户长期 Token。
- 永久 Delegation。
- 可绕过动态授权的授权快照。
- 未脱敏的秘密。
- 不受控的外部连接凭证。

Checkpoint 可以保存受控资源引用，但读取引用时仍必须检查当前访问权限。

### 11.4 检查点提交原子性

以下内容应在同一数据库事务中提交，或通过等效的可靠持久化协议保证一致性：

- 节点执行结果。
- 节点状态变化。
- Step/Attempt 状态。
- Checkpoint。
- 对应执行事件。
- 必要的 Outbox 事件。

不能出现已经向外部报告节点成功，但本地没有可恢复执行记录的状态。

### 11.5 检查点序号

`checkpointSeq` 在同一 Execution 内单调递增。

恢复时必须选择有效的最新检查点，并验证：

- Execution ID 一致。
- WorkflowVersion 一致。
- Definition Hash 一致。
- Manifest Hash 一致。
- 检查点数据结构版本受支持。
- 对应执行记录未被更新的终止事实覆盖。

### 11.6 恢复规则

恢复时：

1. 获取 Execution 当前状态。
2. 校验租户和执行主体。
3. 校验当前 Delegation。
4. 校验 Manifest Hash。
5. 读取最新有效 Checkpoint。
6. 核验已完成节点结果。
7. 复用已经 SUCCESS 的节点结果。
8. 读取已持久化的条件分支选择。
9. 对未完成且允许恢复的节点创建新 Attempt。
10. 对 UNKNOWN 节点先执行外部结果核验。
11. 重新执行当前授权检查。
12. 继续执行剩余节点。

禁止：

- 使用最新 WorkflowVersion 替换旧版本。
- 重新执行已经成功且可复用的 Tool 副作用。
- 重新计算已提交的条件分支。
- 因 Worker 重启而重置预算。
- 使用已过期 Delegation 继续受保护操作。

---

## 12. 暂停、等待与审批语义

### 12.1 WAITING 类型

WAITING 必须记录具体等待原因。

建议等待类型：

| 类型 | 说明 |
|---|---|
| APPROVAL_REQUIRED | 等待 Java 审批 |
| EXTERNAL_CALLBACK | 等待外部回调 |
| RESOURCE_READY | 等待资源就绪 |
| UNKNOWN_RECONCILIATION | 等待外部副作用核验 |
| MANUAL_RESUME | 等待具有权限的用户恢复 |

未定义的等待类型不得由执行器自行解释。

### 12.2 审批职责

高风险操作的审批权归 Java Platform。

Python 负责：

- 检测节点是否需要审批。
- 暂停当前执行。
- 保存检查点。
- 请求 Java 审批状态或消费审批票据。
- 在审批完成后继续执行。

Java 负责：

- 创建审批请求。
- 审批人权限检查。
- 审批记录。
- 审批状态变更。
- 一次性审批票据消费。
- 审批过期和撤销。

### 12.3 LangGraph Interrupt 约束

LangGraph interrupt 或其他执行框架的暂停机制只代表执行等待。

它不代表：

- 用户已批准。
- 审批权限已通过。
- 高风险操作可以执行。
- 原授权仍然有效。

执行恢复前必须调用 Java 真实审批接口，校验审批状态并按契约消费审批票据。

### 12.4 审批恢复

恢复审批节点时必须绑定：

- tenantId
- executionId
- workflowVersionId
- nodeId
- approvalId
- approvalTicketId
- actionHash
- resourceScope
- 当前 Delegation

审批票据必须满足一次性 CAS 消费要求。

审批结果与当前待执行动作的参数 Hash 不一致时，必须拒绝执行。

---

## 13. Tool、Model 与 RAG 节点授权契约

### 13.1 动态授权

每个受保护节点在执行前必须根据 CONTRACT-003 检查当前授权。

有效权限必须取以下约束的交集：

```text
当前用户授权
∩ AgentVersion / WorkflowVersion 绑定
∩ Tool Policy
∩ Delegation.allowedActions
∩ Delegation.resourceScopes
∩ 当前资源 ACL
∩ 审批要求
```

任何一项拒绝，都不能执行受保护操作。

### 13.2 授权检查时机

至少在以下边界执行授权检查：

- Workflow 启动。
- Agent 节点执行。
- Model 节点调用。
- RAG 检索。
- Tool 调用。
- 外部连接器调用。
- 审批恢复。
- 长时间 WAITING 后恢复。
- Worker 重新领取执行任务。
- 读取受保护的历史输出。

### 13.3 授权缓存

可以使用短期授权缓存降低调用成本，但必须遵守 CONTRACT-003 的缓存和撤权策略。

缓存不得成为新的授权真源。

Java 授权服务不可用时，对受保护操作必须 Fail Closed。

### 13.4 RAG 节点

RAG 节点必须遵守：

- Tenant 过滤。
- ACL 过滤。
- 当前有效 Generation 过滤。
- Document Version 过滤。
- 检索前授权。
- 输出前授权复查。

不得先检索跨租户数据，再依赖前端隐藏结果。

---

## 14. UNKNOWN 与外部副作用处理

### 14.1 UNKNOWN 定义

当执行器无法确定外部操作是否已经产生副作用时，必须进入 UNKNOWN。

典型场景：

1. Python 已向外部系统发送写请求。
2. 外部系统可能已经完成操作。
3. Python 在接收响应前崩溃或网络中断。
4. 本地无法证明操作成功或失败。

### 14.2 UNKNOWN 处理原则

UNKNOWN 不等于 FAILED。

UNKNOWN 不等于 SUCCESS。

UNKNOWN 不等于零成本或零 Usage。

UNKNOWN 不允许被普通重试策略直接处理。

### 14.3 核验流程

优先使用：

1. 外部系统提供的查询接口。
2. 稳定的业务幂等键。
3. 外部请求 ID。
4. Tool Adapter 的 reconcile 能力。
5. 经 Java 授权的人工核验流程。

核验结果：

| 结果 | 处理 |
|---|---|
| 已确认成功 | 持久化成功事实，继续执行 |
| 已确认失败且无副作用 | 根据策略创建新 Attempt |
| 仍无法确认 | 保持 UNKNOWN 或 WAITING |
| 已确认部分副作用 | 按业务补偿策略处理 |
| 需要人工判断 | 转入受控人工核验 |

### 14.4 禁止盲目重跑

Workflow 整体重跑必须创建新的 Run。

但创建新 Run 不意味着可以忽略旧 Run 的外部副作用。

对于含有写操作的 Tool 节点，必须有明确的业务幂等键、核验或补偿策略。

没有可靠策略时，不得自动重新执行。

---

## 15. 取消与 Deadline

### 15.1 取消语义

Java 收到用户取消请求后：

1. 校验用户是否有权取消该 Run。
2. 记录取消控制意图。
3. 通过受控命令通道发送取消命令。
4. Python 接收命令并执行取消协调。
5. Python 停止尚未开始的节点。
6. 对正在运行的节点执行支持范围内的取消。
7. 核验已发出的外部副作用。
8. 保存最终执行事实和检查点。
9. Python 回报最终状态。

Java 在收到确认之前不得将任务直接标记为 CANCELED。

### 15.2 取消传播

取消必须覆盖：

- 尚未调度的节点。
- 正在执行的节点。
- 子任务。
- 可取消的 Tool 调用。
- 可取消的模型请求。
- 并行分支（扩展能力启用后）。

无法取消的外部操作必须进入核验流程。

### 15.3 Deadline

必须区分：

- Workflow 总 Deadline。
- 节点 Deadline。
- 单次 Attempt Deadline。
- Worker Lease。
- 外部连接超时。

Worker Lease 失效不代表 Workflow Deadline 已到期。

执行超时后仍需核验可能已发生的外部副作用。

---

## 16. Worker Lease 与 Fencing

### 16.1 Lease

Python Worker 使用数据库持久化的 Lease 管理执行所有权。

建议字段：

- leaseOwner
- leaseUntil
- heartbeatAt
- fencingToken

### 16.2 Fencing Token

每次成功领取执行实例时，必须获得单调递增的 Fencing Token。

执行状态提交必须校验：

- tenantId
- executionId
- leaseOwner
- fencingToken
- Lease 有效性

旧 Worker 即使恢复运行，也不能使用旧 Token 提交新状态。

### 16.3 Fencing 的边界

Fencing Token 只能保护本地执行状态写入。

它不能自动阻止已经发送到外部系统的 HTTP 请求、数据库写入或 SaaS 操作。

因此外部副作用仍然必须使用业务幂等键、外部请求核验和 UNKNOWN 处理。

---

## 17. API 契约边界

本节定义 API 职责和逻辑操作，不代替 API-010、API-011 的完整 OpenAPI 定义。

### 17.1 Java Public API

Java Public API 提供：

| 操作 | 说明 |
|---|---|
| 创建 Workflow Run | 创建运行任务 |
| 查询 Workflow Run | 查询运行投影 |
| 查询节点执行状态 | 查看节点执行投影 |
| 查询执行事件 | 获取受权事件 |
| 取消 Workflow Run | 提交取消控制意图 |
| 恢复 Workflow Run | 提交恢复控制意图 |
| 查询 Workflow 版本 | 获取准确版本信息 |
| 查询校验报告 | 获取指定版本校验结果 |

所有 Public API 必须经过 Java 身份认证和授权。

### 17.2 Java → Python 内部 API

至少包括：

| 操作 | 说明 |
|---|---|
| Validate Workflow | 无副作用图校验 |
| Create Execution | 创建执行实例 |
| Query Execution | 查询执行事实 |
| Query Execution Events | 查询执行事件 |
| Cancel Execution | 取消执行 |
| Resume Execution | 恢复执行 |

创建和控制类操作必须使用幂等机制。

### 17.3 Python → Java 内部 API

至少包括：

| 操作 | 说明 |
|---|---|
| Check Authorization | 动态授权 |
| Get Manifest | 获取执行 Manifest |
| Consume Approval | 一次性审批消费 |
| Acquire Secret Lease | 获取受控秘密租约 |
| Report Runtime Event | 上报执行事件 |
| Report Usage | 上报原始 Usage 事实 |

### 17.4 API 一致性

所有内部接口必须：

- 使用可信服务身份。
- 绑定 tenantId 和 executionId。
- 校验 Manifest Hash。
- 校验 Delegation。
- 使用统一错误契约。
- 传播 Trace Context。
- 对重复请求提供幂等语义。

不得将 MQ 消息中的 tenantId 或 role 字段直接当作授权凭证。

---

## 18. 执行事件契约

### 18.1 事件类型

建议至少支持：

| 事件类型 | 说明 |
|---|---|
| WorkflowExecutionCreated | 执行实例创建 |
| WorkflowExecutionStarted | 执行开始 |
| WorkflowExecutionWaiting | 执行等待 |
| WorkflowExecutionResumed | 执行恢复 |
| WorkflowExecutionSucceeded | 执行成功 |
| WorkflowExecutionFailed | 执行失败 |
| WorkflowExecutionCanceled | 执行取消 |
| WorkflowExecutionTimedOut | 执行超时 |
| WorkflowNodeStarted | 节点开始 |
| WorkflowNodeSucceeded | 节点成功 |
| WorkflowNodeFailed | 节点失败 |
| WorkflowNodeSkipped | 节点跳过 |
| WorkflowNodeUnknown | 节点结果未知 |
| WorkflowCheckpointCreated | 检查点创建 |
| WorkflowBranchSelected | 分支选择 |
| WorkflowApprovalRequired | 等待审批 |
| WorkflowReconciliationRequired | 需要外部核验 |

### 18.2 事件信封

事件使用 CONTRACT-002 和 CONTRACT-006 的公共基础契约。

Workflow 事件至少需要关联：

- schemaVersion
- eventId
- producer
- eventType
- tenantId
- executionId
- workflowId
- workflowVersionId
- manifestHash
- eventSeq
- occurredAt
- traceparent
- payload

具体信封字段名称必须与公共 Event Envelope Schema 保持一致，避免建立第二套事件信封。

### 18.3 事件顺序

同一 Execution 的 `eventSeq` 必须单调递增。

消费者：

- 依据 eventId 去重。
- 依据 eventSeq 识别旧事件。
- 不得用旧事件覆盖新状态。
- 不得假设 MQ 到达顺序就是实际发生顺序。

### 18.4 事件与 Outbox

执行事实和对应 Outbox 事件必须通过本地事务或等效可靠机制保持一致。

事件投递采用至少一次语义。

消费者必须幂等处理。

本契约不宣称跨 Java、MQ、Python 和外部 Tool 的端到端 Exactly Once。

---

## 19. SSE 与前端运行展示

### 19.1 SSE 责任

Python 持久化执行事件。

Java 对外提供经过身份和权限校验的 SSE 代理。

React 只连接 Java Public API。

### 19.2 SSE 事件要求

- 使用持久化事件序号作为事件游标。
- 断线重连使用 `Last-Event-ID`。
- 重放和实时订阅必须处理交界处重复或遗漏问题。
- 前端按事件 ID 或序号去重。
- Redis 通知只能作为唤醒机制，不能成为唯一事件存储。
- 超过保留期限的游标返回 API-001 规定的过期语义。
- 权限撤销后停止继续输出受保护事件。

### 19.3 前端展示规则

前端必须区分：

- Workflow 执行状态。
- 节点执行状态。
- 当前 Attempt。
- 审批等待。
- UNKNOWN 核验。
- 取消请求中。
- 已确认取消。
- 超时。

不得把：

- SKIPPED 显示为成功。
- UNKNOWN 显示为失败或成功。
- cancelRequested 显示为已取消。
- WAITING 显示为执行完成。

---

## 20. 数据持久化映射

本节只定义契约所需的逻辑数据关系，不表示最终数据库 DDL 已完成或已执行。

### 20.1 现有逻辑实体

依据当前数据字典，Workflow 执行涉及：

| 逻辑实体 | 数据库 | 职责 |
|---|---|---|
| ai_workflow_config | platform_db | Workflow 管理配置 |
| ai_workflow_version | platform_db | WorkflowVersion |
| platform_task | platform_db | 任务与状态投影 |
| engine_execution | ai_engine_db | 执行实例 |
| engine_step | ai_engine_db | 执行 Step 和 Attempt |
| engine_checkpoint | ai_engine_db | 检查点 |
| workflow_execution | ai_engine_db | Workflow 执行扩展信息 |
| workflow_node_execution | ai_engine_db | 节点执行事实 |
| engine_event | ai_engine_db | 执行事件 |
| engine_outbox | ai_engine_db | 执行事件投递 |
| engine_inbox | ai_engine_db | 命令去重 |

### 20.2 关键约束

1. `platform_db` 和 `ai_engine_db` 不建立跨库外键。
2. Python 只连接 `ai_engine_db`。
3. Java 不直接查询 Python 执行表。
4. Java 通过 API 和事件获取执行事实。
5. `workflow_execution` 必须引用固定 WorkflowVersion。
6. `workflow_node_execution` 必须保留节点和 Attempt 历史。
7. `engine_checkpoint` 不得保存长期秘密和长期授权 Token。
8. `engine_event` 是运行事件事实源，不等同于 DB-011 的 Outbox。
9. Outbox/Inbox 负责跨服务消息可靠投递，不替代执行状态表。
10. Java `platform_task` 只保存状态投影和控制意图。

### 20.3 不允许的设计

禁止：

- Java 与 Python 共用一套执行状态表。
- Java 通过跨库 JOIN 获取节点状态。
- 通过 Redis 作为唯一 Checkpoint 存储。
- 用单个 JSON 字段覆盖所有历史 Attempt。
- 通过更新 WorkflowVersion 原记录改变运行定义。
- 把授权结果作为永久 Checkpoint 内容复用。

---

## 21. 错误处理契约

错误码使用统一错误码注册表，以下为建议命名，最终编码以 CONTRACT-002 和 API-015 为准。

| 错误码 | 含义 | 默认处理 |
|---|---|---|
| WF_INVALID_DEFINITION | Workflow 定义非法 | 拒绝发布 |
| WF_INVALID_GRAPH | 图结构非法 | 拒绝发布 |
| WF_UNSUPPORTED_NODE_TYPE | 节点类型不支持 | 拒绝发布 |
| WF_INVALID_EDGE | 边引用非法 | 拒绝发布 |
| WF_INVALID_VARIABLE_REF | 变量引用非法 | 拒绝发布 |
| WF_VARIABLE_NOT_DOMINATED | 变量不满足支配关系 | 拒绝发布 |
| WF_RESOURCE_BINDING_INVALID | 资源绑定非法 | 拒绝发布 |
| WF_VERSION_MISMATCH | Workflow 版本不匹配 | 拒绝执行 |
| WF_DEFINITION_HASH_MISMATCH | 定义 Hash 不一致 | 拒绝执行 |
| WF_MANIFEST_HASH_MISMATCH | Manifest Hash 不一致 | 拒绝执行 |
| WF_NODE_EXECUTOR_UNAVAILABLE | 节点执行器不可用 | 按策略等待或失败 |
| WF_NODE_INPUT_INVALID | 节点输入非法 | 节点失败 |
| WF_NODE_OUTPUT_INVALID | 节点输出非法 | 节点失败 |
| WF_CHECKPOINT_INVALID | 检查点非法 | 拒绝恢复 |
| WF_CHECKPOINT_VERSION_UNSUPPORTED | 检查点协议不支持 | 拒绝恢复 |
| WF_RESUME_STATE_CONFLICT | 恢复状态冲突 | 返回冲突 |
| WF_EXECUTION_DEADLINE_EXCEEDED | 执行 Deadline 超时 | 进入超时处理 |
| WF_NODE_DEADLINE_EXCEEDED | 节点 Deadline 超时 | 节点超时处理 |
| WF_EXECUTION_CANCELED | 执行已取消 | 停止调度 |
| WF_EXTERNAL_RESULT_UNKNOWN | 外部结果未知 | 等待核验 |
| WF_RECONCILIATION_REQUIRED | 需要外部核验 | 不得盲目重试 |
| WF_BUDGET_EXCEEDED | 执行预算超限 | 停止后续执行 |
| WF_AUTHORIZATION_DENIED | 授权拒绝 | Fail Closed |
| WF_APPROVAL_REQUIRED | 需要审批 | 进入 WAITING |
| WF_APPROVAL_INVALID | 审批无效 | 拒绝执行 |
| WF_APPROVAL_ALREADY_CONSUMED | 审批票据已消费 | 拒绝重复执行 |
| WF_LEASE_LOST | Worker Lease 丢失 | 停止提交 |
| WF_FENCING_TOKEN_STALE | Fencing Token 过期 | 拒绝提交 |

错误响应必须遵守公共错误响应契约，不得返回 Provider Key、内部 SQL、秘密配置或完整第三方响应正文。

---

## 22. 安全与数据保护

### 22.1 租户隔离

每个 Execution、Node、Step、Checkpoint 和 Event 都必须绑定 tenantId。

租户上下文必须来自可信服务身份和 Delegation 验证结果，不能来自模型输出或客户端任意参数。

### 22.2 敏感数据

以下内容禁止进入普通事件、日志和错误详情：

- Provider Key。
- 长期 Token。
- Secret Lease 明文。
- 完整授权凭证。
- 数据库密码。
- 不必要的完整用户输入。
- 未脱敏的第三方请求和响应正文。

### 22.3 执行输出访问

历史节点输出不代表当前用户仍有访问权限。

读取输出、Checkpoint、Trace 和运行详情时，必须执行当前授权检查。

### 22.4 审计

需要审计的操作包括：

- Workflow 发布。
- Workflow 运行创建。
- Workflow 取消。
- Workflow 恢复。
- 审批消费。
- Tool 外部副作用。
- UNKNOWN 核验。
- 人工介入和裁决。
- 运行结果查询与导出。

---

## 23. 与其他契约的依赖关系

| 契约 | 依赖内容 |
|---|---|
| CONTRACT-001 | 契约目录、命名和版本治理 |
| CONTRACT-002 | 公共 Schema、统一响应和事件基础结构 |
| CONTRACT-003 | Delegation、动态授权和审批安全边界 |
| CONTRACT-004 | Manifest 与执行配置快照 |
| CONTRACT-005 | Tool 执行策略、资源范围与安全约束 |
| CONTRACT-006 | Tool Adapter、MCP 和外部连接器执行语义 |
| API-001 | 接口总体规范 |
| API-007 | Agent、Tool 与 Workflow API |
| API-008 | 对话、Run 与任务管理 API |
| API-010 | Python AI Engine 内部 API |
| API-011 | Python 回调与事件 |
| API-012 | Outbox、Inbox 与消息事件 |
| API-015 | 错误码、异常处理与重试规范 |
| DB-006 | Agent、Tool 与 Workflow 数据库设计 |
| DB-007 | 对话、任务与运行管理数据库设计 |
| DB-009 | Python AI Engine 执行数据库设计 |
| DB-011 | Outbox、Inbox 与事件持久化数据库设计 |

如果依赖契约中的字段、状态或语义发生变化，应同步更新本契约，不得私自创建冲突定义。

---

## 24. 待决策事项

以下事项不能仅凭本契约草案视为已冻结。

| 编号 | 决策事项 | 需要确定的内容 |
|---|---|---|
| WF-DEC-001 | Workflow 图 Schema 版本 | schemaVersion 命名与兼容策略 |
| WF-DEC-002 | 节点类型注册机制 | 内置节点与扩展节点的注册边界 |
| WF-DEC-003 | 节点执行协议 | 节点输入、输出和执行器接口 |
| WF-DEC-004 | 条件表达式引擎 | 表达式语法、沙箱与资源限制 |
| WF-DEC-005 | Checkpoint 序列化 | 状态结构、版本迁移和兼容策略 |
| WF-DEC-006 | Checkpoint 保留 | 保留时间、容量和清理策略 |
| WF-DEC-007 | 并行节点 | 首版是否完全禁用及未来并行模型 |
| WF-DEC-008 | 汇合策略 | ALL、ANY、QUORUM 的支持版本 |
| WF-DEC-009 | 循环节点 | 最大迭代次数和退出语义 |
| WF-DEC-010 | Workflow 子流程 | 子流程版本绑定和状态传播 |
| WF-DEC-011 | 节点重试 | 全局上限、默认退避和节点覆盖规则 |
| WF-DEC-012 | 外部副作用核验 | reconcile 接口和人工处理流程 |
| WF-DEC-013 | 取消语义 | 不可取消节点和超时后的核验策略 |
| WF-DEC-014 | 执行事件保留 | eventSeq 保留窗口与历史查询 |
| WF-DEC-015 | Checkpoint 加密 | 敏感运行上下文的加密和密钥管理 |
| WF-DEC-016 | Worker Lease | Lease、Heartbeat 和 Fencing 参数 |
| WF-DEC-017 | 节点级预算 | Token、调用次数、时间和并发预算 |
| WF-DEC-018 | 执行恢复权限 | 用户恢复、系统恢复和自动恢复的授权规则 |

参数应由 ADR/DEC 或相关架构决策记录冻结，不在本草案中伪装成既定事实。

---

## 25. 契约产物映射

本契约后续应形成以下机器可读产物。

| 建议路径 | 产物 | 用途 |
|---|---|---|
| contracts/workflow/workflow-definition.schema.json | Workflow 定义 Schema | 图定义校验 |
| contracts/workflow/workflow-node.schema.json | 节点定义 Schema | 节点配置校验 |
| contracts/workflow/workflow-edge.schema.json | 边定义 Schema | 边结构校验 |
| contracts/workflow/workflow-validation-request.schema.json | 校验请求 Schema | Java → Python |
| contracts/workflow/workflow-validation-response.schema.json | 校验响应 Schema | Python → Java |
| contracts/workflow/workflow-execution.schema.json | 执行实例 Schema | 执行事实 |
| contracts/workflow/workflow-node-execution.schema.json | 节点执行 Schema | 节点状态 |
| contracts/workflow/workflow-checkpoint.schema.json | 检查点 Schema | 执行恢复 |
| contracts/workflow/workflow-event.schema.json | Workflow 事件 Schema | MQ/SSE 事件 |
| contracts/workflow/workflow-status.schema.json | 状态 Schema | 状态流转校验 |
| contracts/workflow/README.md | Workflow 契约索引 | 产物说明和版本治理 |

这些路径是目标目录规划，不代表文件已经写入仓库。

### 25.1 文档与机器产物关系

- 本文档解释 Workflow 执行语义。
- JSON Schema 定义结构约束。
- OpenAPI 定义服务接口。
- Event Schema 定义跨服务事件。
- Compatibility Fixtures 定义兼容性测试样例。

同一字段不得在多个文件中分别维护互相冲突的定义。

---

## 26. 验收标准

### 26.1 定义与发布验收

- [ ] 单 START 校验。
- [ ] 至少一个 END 校验。
- [ ] 重复节点 ID 被拒绝。
- [ ] 重复边 ID 被拒绝。
- [ ] 不存在的节点引用被拒绝。
- [ ] 环路被拒绝。
- [ ] 孤立节点被拒绝。
- [ ] 无法到达 END 的路径被拒绝。
- [ ] 条件分支缺少 default 被拒绝。
- [ ] 变量类型不匹配被拒绝。
- [ ] 不满足变量支配关系被拒绝。
- [ ] 未注册节点类型被拒绝。
- [ ] 不同租户资源引用被拒绝。
- [ ] 校验回执 Hash 不匹配时禁止发布。

### 26.2 执行验收

- [ ] 六节点 DAG 可以按依赖顺序执行。
- [ ] CONDITION 可以正确选择分支。
- [ ] 未选中分支被标记为 SKIPPED。
- [ ] SKIPPED 不计为 SUCCESS。
- [ ] 节点失败产生独立 Attempt。
- [ ] 重试不会覆盖历史失败记录。
- [ ] 节点输入输出满足 Schema。
- [ ] Workflow 使用固定 WorkflowVersion。
- [ ] 新版本发布不改变旧 Run。

### 26.3 Checkpoint 验收

- [ ] 成功节点恢复后不重复执行。
- [ ] 已提交分支选择恢复后不重新计算。
- [ ] Worker 宕机后可以从有效 Checkpoint 恢复。
- [ ] Checkpoint 与 Manifest Hash 不一致时拒绝恢复。
- [ ] Checkpoint 协议不兼容时拒绝恢复。
- [ ] 恢复时重新检查当前授权。
- [ ] 旧 Worker 的 Fencing Token 无法提交状态。
- [ ] Checkpoint 不包含长期秘密和授权 Token。

### 26.4 UNKNOWN 验收

- [ ] 外部写请求发出后进程崩溃，结果未知时进入 UNKNOWN。
- [ ] UNKNOWN 不被自动当成 FAILED。
- [ ] UNKNOWN 不被自动当成 SUCCESS。
- [ ] 未核验 UNKNOWN 不允许盲目重试。
- [ ] reconcile 成功后正确恢复执行状态。
- [ ] 外部业务幂等键在恢复过程中保持一致。

### 26.5 安全验收

- [ ] Delegation 过期后禁止继续执行受保护节点。
- [ ] 用户权限撤销后禁止恢复受保护操作。
- [ ] RAG 节点执行租户与 ACL 过滤。
- [ ] Tool 节点执行动态授权。
- [ ] 高风险 Tool 必须消费 Java 审批票据。
- [ ] 重复消费审批票据被拒绝。
- [ ] Python 授权服务不可用时受保护操作 Fail Closed。
- [ ] React 无法直接调用 Python 内部执行接口。

### 26.6 消息和事件验收

- [ ] 重复 ExecuteRun 命令不会创建重复执行实例。
- [ ] 相同 commandId 不同 Manifest Hash 被拒绝。
- [ ] 重复事件不会重复更新 Java 投影。
- [ ] 乱序旧事件不会覆盖新状态。
- [ ] SSE 断线后可按 Last-Event-ID 恢复。
- [ ] 事件持久化失败时不会对外宣称事件已可靠提交。
- [ ] Outbox/Inbox 支持至少一次投递和幂等消费。

---

## 27. 最终约束总结

本契约冻结以下设计原则，但不代表所有待决策参数已经冻结：

1. Java Platform 管理 Workflow 定义、版本、发布和权限。
2. Python AI Engine 负责完整图校验、节点执行和恢复。
3. React 只调用 Java Public API。
4. 已发布 WorkflowVersion 不可变。
5. 每次运行绑定准确 WorkflowVersion、Definition Hash 和 Manifest Hash。
6. 首版图协议采用单 Token DAG。
7. 首版节点类型为 START、END、LLM、RAG、TOOL、CONDITION。
8. 节点状态、Step、Attempt 和 Checkpoint 以 Python 执行事实为准。
9. Java Task 仅保存状态投影和控制意图。
10. 恢复必须复用成功节点结果和已提交分支选择。
11. 恢复不能绕过当前授权检查。
12. LangGraph interrupt 不等于审批通过。
13. 高风险 Tool 必须通过 Java 真实审批服务。
14. 外部副作用不确定时必须进入 UNKNOWN。
15. UNKNOWN 未核验前不得盲目重试。
16. Worker Lease 与 Fencing 只能保护本地状态提交，不能替代外部副作用核验。
17. Outbox/Inbox 使用至少一次投递和幂等消费。
18. 不允许跨库 JOIN、跨库外键或共享执行状态表。
19. Manifest 固定配置，不固定授权。
20. 本契约不代表 API、Schema、数据库 DDL 或执行器已经实现。

**文档状态：V1.0-DRAFT。**

**实现状态：未因本文件生成而自动创建 API、Schema、数据库表或代码。**