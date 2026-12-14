# PRD-06：Agent 管理与运行需求

| 属性 | 内容 |
|---|---|
| 文档编号 | PRD-06 |
| 文档版本 | V1.0-DRAFT |
| 所属项目 | Enterprise AI Agent / RAG Platform |
| 技术架构 | React + Java Platform + Python AI Engine |
| 当前状态 | 需求初稿，待评审 |
| 建立日期 | 2026-12-14 |
| 依赖文档 | PRD-01~05、PRD-07、AUTH-SPEC-001、ADR-206、ADR-207、ADR-208 |

---

## 1. 产品目标

建设统一的 Agent 配置、版本、发布与运行体系，使企业能够把模型、Prompt、知识库、工具和记忆策略组合为一个可版本化、可授权、可审计、可观测的智能体。

### 1.1 核心目标

1. Agent 作为**独立可发布资源**存在，不依附于某个应用或会话。
2. Agent 版本**不可变**，运行必须绑定明确版本。
3. 运行由 **Python 执行、Java 治理**，两侧职责清晰不重叠。
4. 授权取**多层交集**，模型不能自行扩大权限。
5. 预算与迭代有**硬上限**，不允许无限循环。
6. 高风险工具调用走**审批闸门**，不可由模型或前端绕过。
7. 支持**中断、恢复、取消**，且不产生重复副作用。
8. 支持**会话与记忆**，并遵守租户与用户隔离。
9. 运行状态与事件**可观测、可追溯、可对账**。
10. 提供面向开发者的 **Playground 调试**能力。

### 1.2 非目标

| 能力 | 归属 |
|---|---|
| Provider / Model 管理 | PRD-02 |
| Prompt 模板与版本 | PRD-03 |
| 知识库与文档 | PRD-04 |
| RAG 检索与引用 | PRD-05 |
| Tool 注册、审批、执行 | PRD-07 |
| Workflow 编排 | PRD-08（未建档） |
| 用户 / 租户 / RBAC | PRD-01 |
| Usage Ledger 与计费 | 计量 PRD（未建档） |

> **Agent 动态 planning / 多 Agent 协作不在首版范围**（见 §3.3）。

---

## 2. Agent 核心概念

| 概念 | 定义 |
|---|---|
| **Agent** | Agent 的逻辑资源，具有唯一标识、名称、类型、所属租户和维护人 |
| **Agent Version** | Agent 的**不可变发布版本**，固化模型、Prompt、Tool、KB、记忆策略与预算 |
| **Agent Run** | 一次 Agent 执行实例，绑定明确 Agent Version |
| **Execution** | 平台统一 AI 执行实例（`engine_execution`），Agent Run 是其中一种 |
| **Step** | 执行中的一个步骤（模型调用 / 工具调用 / 检索） |
| **Conversation** | 用户与 Agent 的会话容器（用户私有） |
| **Context** | 单次推理实际使用的上下文（含 RAG 证据与记忆） |
| **Memory** | 跨轮次保留的上下文信息（窗口 / 摘要 / 长期） |
| **Manifest** | 运行配置快照，冻结版本与 hash |
| **Delegation** | Java 签发给 Python 的受约束短期授权（ADR-206） |

### 2.1 Agent 类型（首版）

| 类型 | 组成 | 优先级 |
|---|---|---|
| **Basic Agent** | 模型 + Prompt | P0 |
| **RAG Agent** | 模型 + Prompt + Knowledge Base | P0 |
| **Tool Agent** | 模型 + Prompt + Tool（可含 KB） | P0 |
| **Multi-Agent** | 多 Agent 协作 / 动态规划 | **P2，不在首版** |

> 三种首版类型是**同一套版本结构的配置差异**，不是三套实现。

---

## 3. 产品范围与优先级

### 3.1 能力矩阵

| 能力 | P0 | P1 | P2 |
|---|---|---|---|
| Agent 配置与版本 | 支持 | 支持 | 支持 |
| 发布与回滚 | 支持 | 支持 | 支持 |
| 单轮 / 多轮对话 | 支持 | 支持 | 支持 |
| 流式输出 | 支持 | 支持 | 支持 |
| 工具调用（含审批） | 支持 | 支持 | 支持 |
| RAG 集成 | 支持 | 支持 | 支持 |
| 预算与迭代上限 | **必须** | 增强 | 动态 |
| 中断 / 恢复 / 取消 | 支持 | 支持 | 支持 |
| 会话与窗口记忆 | 支持 | 支持 | 支持 |
| 摘要记忆 | — | 支持 | 支持 |
| 长期语义记忆 | — | 显式 | 自动 |
| Playground 调试 | 支持 | 支持 | 支持 |
| 多 Agent 协作 | **不支持** | 不支持 | 规划 |
| 动态 planning | **不支持** | 不支持 | 规划 |

### 3.2 P0 边界

**P0 必须实现**：Basic/RAG/Tool 三类 Agent、配置与版本、发布回滚、运行与流式、工具调用含审批、RAG 集成、预算硬上限、中断恢复取消、窗口记忆、Playground。

**P0 明确不做**：

- 多 Agent 协作。
- 动态 planning / 自主任务分解。
- 无限循环（默认 `maxIterations ≤ 8`）。
- 自动对外发送（邮件/消息）——必须经审批。
- 跨用户共享的记忆池。
- 运行时更换已发布版本。

### 3.3 关于「Agent 自主性」的明确立场

> **首版 Agent 是「受约束的工具调用循环」，不是「自主智能体」。**
>
> 具体限制：迭代上限硬约束、工具必须预绑定且经授权、写操作需审批、预算超限即终止、不允许自我修改配置或权限。

---

## 4. 功能需求

### 4.1 Agent 基础管理

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| AGENT-REQ-001 | P0 | 创建 Agent | 授权用户可创建 Agent 资源（`agent:create`） |
| AGENT-REQ-002 | P0 | Agent 基础信息 | 支持名称、描述、类型、标签、维护人 |
| AGENT-REQ-003 | P0 | Agent 唯一标识 | 租户内唯一业务编码（UK `tenant, code`） |
| AGENT-REQ-004 | P0 | Agent 列表 | 支持按名称、类型、状态、维护人查询 |
| AGENT-REQ-005 | P0 | Agent 详情 | 展示基础信息、版本、绑定资源、使用引用 |
| AGENT-REQ-006 | P0 | Agent 编辑 | 仅允许修改草稿（`agent:update`） |
| AGENT-REQ-007 | P0 | Agent 复制 | 复制配置形成新草稿，**不复制凭证与授权** |
| AGENT-REQ-008 | P0 | Agent 停用 | 停用后禁止创建新 Run（`agent:disable`） |
| AGENT-REQ-009 | P0 | Agent 删除 | 删除前检查已发布版本与运行引用 |
| AGENT-REQ-010 | P0 | 租户隔离 | Agent 仅在所属租户内可见可用 |

### 4.2 Agent 版本与配置

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| AGENT-REQ-011 | P0 | 版本创建 | 发布时生成**不可变** Agent Version |
| AGENT-REQ-012 | P0 | 版本快照 | 快照包含模型、Prompt、Tool、KB、记忆策略、预算 |
| AGENT-REQ-013 | P0 | 模型绑定 | 必须绑定**明确的 Model Version**（非「最新」） |
| AGENT-REQ-014 | P0 | Prompt 绑定 | 必须绑定**已发布** Prompt Version |
| AGENT-REQ-015 | P0 | Tool 绑定 | 只能绑定**已发布且当前主体有权使用**的 Tool Version |
| AGENT-REQ-016 | P0 | KB 绑定 | RAG Agent 绑定明确的 Knowledge Base |
| AGENT-REQ-017 | P0 | 记忆策略配置 | 支持配置窗口大小、是否启用摘要 |
| AGENT-REQ-018 | P0 | 预算配置 | 支持配置迭代、工具次数、Token、时长上限 |
| AGENT-REQ-019 | P0 | 配置 Hash | 对规范化配置计算 **Agent Config Hash** |
| AGENT-REQ-020 | P0 | 版本不可变 | **已发布版本不允许原地修改** |
| AGENT-REQ-021 | P0 | 版本列表 | 展示历史版本、发布时间、发布人 |
| AGENT-REQ-022 | P1 | 版本差异 | 比较不同版本的模型、Prompt、Tool、KB 变化 |

### 4.3 发布与回滚

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| AGENT-REQ-023 | P0 | 发布权限 | 仅 `agent:publish` 可发布 |
| AGENT-REQ-024 | P0 | 发布前校验 | 校验绑定资源存在、已发布、当前租户可用 |
| AGENT-REQ-025 | P0 | Python 校验回执 | **Python 先 validate 并返回同 hash 回执**，Java 再 CAS 发布 |
| AGENT-REQ-026 | P0 | 发布原子性 | 发布采用 CAS，`published_version_id` 原子更新 |
| AGENT-REQ-027 | P0 | 回滚 | 可切回历史版本，**必须重新校验授权与资源有效性**（`agent:rollback`） |
| AGENT-REQ-028 | P0 | 回滚不改变历史 | 回滚只改发布指针，**不修改历史版本内容** |
| AGENT-REQ-029 | P0 | 发布记录 | 记录发布人、时间、版本、hash、校验回执 |

### 4.4 运行与执行

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| AGENT-REQ-030 | P0 | 创建 Run | `POST /api/v1/ai/runs`，指定 agentVersionId，返回 202 + runId + eventsUrl |
| AGENT-REQ-031 | P0 | 版本固定 | **Run 创建时固定 Agent Version，运行中不得更换** |
| AGENT-REQ-032 | P0 | Manifest 冻结 | 运行使用 Manifest 冻结版本与 hash |
| AGENT-REQ-033 | P0 | 统一执行入口 | Python 通过 `/internal/v1/executions` 幂等创建执行 |
| AGENT-REQ-034 | P0 | 流式输出 | 支持 SSE，事件含 message_start/delta/tool_call/tool_result/citation/usage/message_end |
| AGENT-REQ-035 | P0 | 事件序号 | `eventSeq` 在检查点事务内分配，**先落库后推送** |
| AGENT-REQ-036 | P0 | 断线续传 | 支持 `Last-Event-ID`，按 runId+eventSeq 去重 |
| AGENT-REQ-037 | P0 | 状态查询 | `GET /api/v1/ai/runs/{runId}` 由 Java 代理并核验 |
| AGENT-REQ-038 | P0 | Run 状态机 | `CREATED/RUNNING/WAITING/SUCCESS/FAILED/CANCELED/TIMEOUT` |
| AGENT-REQ-039 | P0 | 幂等创建 | 同 `commandId` 重复创建返回既有 execution，不重复执行 |
| AGENT-REQ-040 | P0 | 平台 runId 与 threadId 分离 | **平台 runId ≠ 用户可任意指定的 threadId**；映射由服务端建立 |

### 4.5 预算与循环控制

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| AGENT-REQ-041 | P0 | 迭代上限 | 默认 `maxIterations ≤ 8`，**超限即终止** |
| AGENT-REQ-042 | P0 | 工具次数上限 | 默认 `toolCalls ≤ 10` |
| AGENT-REQ-043 | P0 | Token 上限 | 默认 `tokens ≤ 20000` |
| AGENT-REQ-044 | P0 | 时长上限 | 默认 `duration ≤ 120s` |
| AGENT-REQ-045 | P0 | 租户配额收紧 | 租户可设更严格配额，**不能放宽平台上限** |
| AGENT-REQ-046 | P0 | 预算超限错误 | 返回 `RUN_BUDGET_EXCEEDED`（429） |
| AGENT-REQ-047 | P0 | 重试与等待共享 deadline | 重试 / WAITING / 排队**不续租、不重置**时间 |
| AGENT-REQ-048 | P0 | 每轮复查 | **每轮推理前、工具前、输出前复查授权与 deadline** |
| AGENT-REQ-049 | P0 | 计费口径 | **实际 attempt 计费 ≠ iteration 计数** |

### 4.6 工具调用与审批闸门

> 详细 Tool 定义见 PRD-07；本节定义 **Agent 侧如何调用**。

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| AGENT-REQ-050 | P0 | 工具目录为授权交集 | 传给模型的工具列表 = 当前主体有效授权 ∩ Agent 绑定，**不是全部工具** |
| AGENT-REQ-051 | P0 | 模型只能请求已授权工具 | 模型请求未在交集内的工具必须拒绝 |
| AGENT-REQ-052 | P0 | 独立校验 `tool:execute` | **`agent:execute` 不自动含工具权限**，需独立校验 |
| AGENT-REQ-053 | P0 | 原生 tool call 解析 | 增量 arguments 累积为完整 JSON，**不把「看起来像 JSON 的文本」当命令** |
| AGENT-REQ-054 | P0 | Schema 校验 | 执行前经 ToolVersion Input Schema 校验 |
| AGENT-REQ-055 | P0 | 审批闸门 | `APPROVAL_REQUIRED` 工具进入 WAITING，**等待 Java 审批消费回执** |
| AGENT-REQ-056 | P0 | 审批证据合法性 | **非空 token / 「模型同意」/ checkpoint 内 approval_status 均不构成审批证据** |
| AGENT-REQ-057 | P0 | 副作用防重复 | 消费后宕机**复用原 logicalCall 结果**，不重新扣款/外发 |
| AGENT-REQ-058 | P0 | UNKNOWN 处理 | 外部结果未知时进入核验，**不再次消费也不盲目重发** |
| AGENT-REQ-059 | P0 | READ 也需授权 | READ 工具同样需要有效 Delegation 与实时授权，**工具目录 ≠ 授权清单** |

### 4.7 中断、恢复与取消

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| AGENT-REQ-060 | P0 | 取消请求 | `POST /runs/{runId}/cancel` → Java 发 `cancelRequested` → 202 |
| AGENT-REQ-061 | P0 | 取消需确认 | **Java 只发请求，Python 确认终态**；Java 不直接改写状态 |
| AGENT-REQ-062 | P0 | 已发写操作不抹除 | 取消时已发出的写操作可能变 UNKNOWN，**不能以 CANCELED 抹去副作用审计** |
| AGENT-REQ-063 | P0 | 恢复指令 | `POST /runs/{runId}/resume`，同 commandId 重复**不重复恢复** |
| AGENT-REQ-064 | P0 | UNKNOWN 先裁决 | **UNKNOWN 必须先裁决，才能 resume** |
| AGENT-REQ-065 | P0 | 可取消性边界 | 异步 IO 可取消；**同步危险代码需独立进程隔离**，不靠模型自觉停止 |
| AGENT-REQ-066 | P0 | 租约与 fencing | Worker 租约 / fencing token 拒绝旧提交 |
| AGENT-REQ-067 | P0 | 有界重试 | 仅纯推理未输出且无副作用可重试；成功 Tool 复用结果；UNKNOWN 先核验 |

### 4.8 会话与记忆

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| AGENT-REQ-068 | P0 | 会话归属 | **Java 拥有 conversation 元数据/ACL/保留/删除**；Python 存 message/context |
| AGENT-REQ-069 | P0 | 用户私有 | 用户私有会话，**不能靠企业管理员菜单读他人私聊** |
| AGENT-REQ-070 | P0 | 消息类型正确 | SYSTEM/USER/ASSISTANT/TOOL 真实类型，**toolCallId 必须配对** |
| AGENT-REQ-071 | P0 | 裁剪不拆散配对 | 最近 N 条裁剪**不得拆散 tool call / result 配对** |
| AGENT-REQ-072 | P0 | 窗口记忆 | P0 支持当前上下文 + 窗口 |
| AGENT-REQ-073 | P1 | 摘要记忆 | P1 支持摘要 + 显式长期记忆 |
| AGENT-REQ-074 | P2 | 自动语义记忆 | P2 规划 |
| AGENT-REQ-075 | P0 | 记忆隔离 | 按 `tenant + user/会话` 隔离，**不用跨用户公共向量池混上下文** |
| AGENT-REQ-076 | P0 | 删除与撤权 | 删除命令即时拒读再物理清理并 ACK；**撤权后恢复不能取旧记忆** |
| AGENT-REQ-077 | P0 | 会话删除 | `DELETE /conversations/{id}` 撤访问 + Python 正文/记忆清理 ACK |

### 4.9 Playground 与调试

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| AGENT-REQ-078 | P0 | Playground 入口 | 授权开发者可调试 Agent |
| AGENT-REQ-079 | P0 | 三栏布局 | 左配置 / 中对话 / 右 Trace |
| AGENT-REQ-080 | P0 | 显示配置版本 | 明确展示本次使用的 Agent Version 与 hash |
| AGENT-REQ-081 | P0 | 显示阶段耗时 | 模型 / 检索 / Tool 各阶段独立耗时 |
| AGENT-REQ-082 | P0 | 显示参数 hash 与脱敏结果 | **不要求展示思维链**，但需可核验的调用事实 |
| AGENT-REQ-083 | P0 | 状态可见 | 状态、UNKNOWN、取消意图明确展示 |
| AGENT-REQ-084 | P0 | 调试授权 | 先保存草稿版本再创建**授权 debug Run**，**不从浏览器传执行 Key 或临时权限** |
| AGENT-REQ-085 | P0 | 不伪造 | **未执行的阶段不得显示虚假结果**（同 PRD-05 RAG-082） |

### 4.10 可观测性与对账

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| AGENT-REQ-086 | P0 | 执行记录 | 记录 runId、agentVersionId、迭代数、工具数、Token 预算 |
| AGENT-REQ-087 | P0 | Step 记录 | 记录 stepId、modelCallId、toolExecutionId |
| AGENT-REQ-088 | P0 | 事件持久化 | 事件先落库后推送，`eventSeq` 单调递增 |
| AGENT-REQ-089 | P0 | 事实上报 | `POST /internal/v1/runtime-events` 幂等登记投影/审计/usage |
| AGENT-REQ-090 | P0 | 对账接口 | `GET /internal/v1/reconciliation` 返回 event/usage/删除 ACK 事实 |
| AGENT-REQ-091 | P0 | 撤权即断流 | 撤权后 SSE 返回 `ACCESS_REVOKED` 并关闭连接 |
| AGENT-REQ-092 | P0 | 游标语义 | 过期游标 410，未来游标 422，不跳游标 |
| AGENT-REQ-093 | P1 | 成功率与延迟 | 支持展示成功率、P50/P95/P99 耗时 |
| AGENT-REQ-094 | P1 | 保留策略 | 按平台数据保留策略管理运行记录 |

**合计：94 条需求（P0 89 / P1 4 / P2 1）**---

## 5. 核心业务流程

### 5.1 发布流程

```text
1.  开发者编辑草稿配置（模型/Prompt/Tool/KB/记忆/预算）
2.  Java 校验 agent:update
3.  保存草稿
4.  发起发布
5.  Java 校验 agent:publish
6.  Java 校验绑定资源存在、已发布、租户可用
7.  Python validate → 返回同 hash 回执
8.  Java CAS 更新 published_version_id
9.  生成不可变 Agent Version
10. 记录 Publish Record（人/时间/版本/hash/回执）
```

> **步骤 6-8 是原子性关键**：Python 回执 hash 与 Java 侧 hash 不一致即拒绝发布，防止「Java 以为发布的是 A，Python 实际加载的是 B」。

### 5.2 运行流程

```text
1.  用户提交 input（POST /api/v1/ai/runs）
2.  Java 校验 agent:execute + 租户 + 资源
3.  Java 解析 published_version_id → 生成 manifest（含 hash）
4.  Java 签发 Delegation（含 auth_epoch / permission_epoch）
5.  Java 调 /internal/v1/executions（幂等 commandId）
6.  Python 返回 202 accepted
7.  Java 返回 202 + runId + eventsUrl
8.  Python 执行图：
    authorize/budget → context(RAG+Memory) → infer(ModelGateway)
      ├─ final → verify citations → persist output → finish
      └─ toolCall → schema/auth/risk gate
           ├─ needs approval → interrupt(WAITING)
           └─ allowed → intent/logicalCallId → execute → persist → infer
9.  事件经 SSE 推给 Java → 代理给前端
10. 终态落库 + 事实上报
```

### 5.3 审批中断与恢复流程

```text
1.  Python 判定工具需审批 → 发 interrupt → Run 状态 WAITING
2.  Java 创建审批记录（PENDING），绑定 tenant/user/run/toolVersion/
    action/manifest_hash/payload_hash/expiry
3.  审批人决策（APPROVE/REJECT）→ 校验审批人权限，禁止自审批
4.  APPROVED 后，Python resume 时携带
5.  Java 原子 CAS 消费（APPROVED → CONSUMED），返回消费回执
6.  Python 验证回执有效（含 payload_hash 匹配当前参数）
7.  执行工具
8.  消费后宕机 → 复用原 logicalCall 结果，不重新执行
```

**关键约束**：

- `LangGraph interrupt` / `resume`、前端确认按钮、聊天里说「同意」**均不构成审批证据**。
- 审批后参数变化（`payload_hash` 不符）→ 拒绝执行，需重新审批。

### 5.4 取消流程

```text
1.  用户点取消 → POST /runs/{runId}/cancel
2.  Java 校验 run 归属与 agent:execute
3.  Java 发 cancelRequested → Python（202）
4.  Python 在下一检查点响应：
    - 纯推理中 → 可立即终止
    - 工具调用中 → 可能已发出，标记 UNKNOWN
5.  Python 确认终态：CANCELED 或 WAITING(UNKNOWN)
6.  Java 更新投影
```

> **已发出写操作不能因取消而抹去副作用审计**。`CANCELED` 表示「不再继续」，不表示「外部操作未发生」。

---

## 6. 关键业务规则

### 6.1 权限交集原则

运行时的实际权限 = 以下全部的交集：

1. 当前用户有效授权。
2. 租户边界。
3. Agent Version 绑定的资源范围。
4. Tool 自身的策略与网络范围（PRD-07 §6.1）。
5. Delegation 的 `actions` 与 `resources[]`。
6. 数据权限与安全策略。

**任一不满足即拒绝。**

### 6.2 模型边界

- 模型负责**提出**工具调用请求。
- 模型**不能**决定自己的权限。
- 模型**不能**访问凭证。
- 模型**不能**修改 Agent 配置。
- 模型**不能**跳过 Schema 校验。
- **执行权属于受控 Runtime，不属于模型。**

### 6.3 版本与 Manifest

- 运行**必须**绑定明确的 `agentVersionId`。
- Manifest 冻结版本号与 hash，运行时**不能获取「最新」替换**。
- `/internal/v1/runs/{runId}/manifest` 只返回固定快照。
- 发布新版本**不影响**在途 Run。

### 6.4 状态与副作用

| 状态 | 含义 | 可否重试 |
|---|---|---|
| `FAILED` | 已确认失败 | 按策略 |
| `TIMEOUT` | 超时 | 按策略 |
| `CANCELED` | 主动取消 | 否（需新建 Run） |
| `WAITING` | 等待审批或核验 | 是（恢复） |
| **UNKNOWN** | **结果不可知** | **否，必须先核验** |

> **UNKNOWN ≠ FAILED**。把 UNKNOWN 当 FAILED 重试 = 重复副作用。

---

## 7. 系统职责边界

| 能力 | Java Platform | Python AI Engine | React |
|---|---|---|---|
| Agent / Version | **权威管理** | 不负责 | 配置界面 |
| 发布 | **CAS 发布权威** | validate 返回 hash 回执 | 发布操作 |
| Manifest | 生成与签发 | 只读消费 | — |
| Delegation | **唯一签发方** | 校验 | 不接触 |
| 运行执行 | 代理/核验/治理 | **实际执行** | 观察 |
| 状态机 | 权威状态 + 投影 | 执行事实上报 | 展示 |
| 审批 | **权威 + 票据消费** | 暂停/恢复 | 审批交互 |
| 会话 | **元数据/ACL/保留/删除** | 正文/上下文存储 | 会话界面 |
| 记忆 | 策略与保留 | 存储与检索 | — |
| 取消 | 发 `cancelRequested` | 确认终态 | 触发 |
| 预算 | 配额上限 | 执行期裁剪 | 展示 |

---

## 8. 数据边界

### 8.1 Java Platform

`ai_agent_config` / `ai_agent_version` / `ai_agent_tool` / `ai_agent_knowledge` / `ai_conversation`（元数据）/ Publish Record / 配额与预算上限

### 8.2 Python AI Engine

`engine_execution` / `agent_execution` / `agent_execution_step` / `engine_step` / `engine_message` / `conversation_context` / checkpoint / Memory / RuntimeEvent

### 8.3 隔离铁律

- `platform_db` 与 `ai_engine_db` **独立**，独立账号。
- **禁止跨库 JOIN、外键、共享可写表。**
- Python 不读 Java 平台业务表；Java 不读 Python 执行库。
- **服务身份 ≠ 用户授权**（ADR-206）。

---

## 9. 验收标准

### 9.1 功能验收

- 可创建 Basic / RAG / Tool 三类 Agent 并发布。
- 运行绑定明确 Agent Version，运行中不换版本。
- 工具目录为授权交集，未授权工具不在候选集。
- 参数 Schema 不合法时**不执行外部请求**。
- 高风险工具调用进入审批，**票据不能重复消费**。
- **审批后篡改参数被拒绝**。
- 迭代/工具/Token/时长任一超限即终止。
- 支持中断、恢复、取消，**不产生重复副作用**。
- 断线后可按 `Last-Event-ID` 续传，不丢事件。
- 会话为**用户私有**，企业管理员不能读他人私聊。
- 窗口裁剪**不拆散 tool call/result 配对**。
- **撤权后 SSE 断开**且后续不再输出受保护内容。

### 9.2 安全验收

| # | 场景 | 期望 |
|---|---|---|
| 1 | 客户端伪造 tenantId | 拒绝 |
| 2 | 用其他 runId 的 Delegation | 拒绝 |
| 3 | Delegation 的 `permission_epoch` 过期 | 拒绝 |
| 4 | 模型请求未授权工具 | 拒绝并记录 |
| 5 | 跳过审批直接调用 | 拒绝 |
| 6 | 审批票据重放 | 拒绝（不同幂等键） |
| 7 | 审批后修改 `payload_hash` | 拒绝 |
| 8 | Resume 已消费的审批 | 复用原结果，不重新执行 |
| 9 | 通过 Playground 传执行 Key | 拒绝 |
| 10 | 通过 trace 读无权正文 | 拒绝（分层授权） |
| 11 | 跨用户读会话 | 拒绝 |
| 12 | 撤回权限后继续运行 | 下一检查点终止 |

### 9.3 故障注入

必须覆盖：Model Gateway 超时、Python 进程崩溃、checkpoint 写入失败、审批服务不可用、Delegation 签发失败、事件推送失败、SSE 中断、Redis 通知丢失、租约过期、fencing token 冲突。

> **Redis 通知可丢，DB 游标不可丢。**

---

## 10. 待决策事项

| 编号 | 决策主题 | 状态 |
|---|---|---|
| `DEC-AGENT-001` | 首版是否需要「Agent 模板 / 预设」 | `OPEN` |
| `DEC-AGENT-002` | Playground 是否允许选非生产版本运行 | `OPEN` |
| `DEC-AGENT-003` | 会话保留期限默认值 | `OPEN` |
| `DEC-AGENT-004` | 记忆摘要的触发阈值与模型 | `OPEN` |
| `DEC-AGENT-005` | 多轮上下文的最大轮数 | `OPEN` |
| `DEC-AGENT-006` | Agent 级配额与租户级配额的优先级细则 | `OPEN` |
| `DEC-AGENT-007` | 是否需要 Agent 级别的速率限制 | `OPEN` |
| `DEC-AGENT-008` | 长期记忆的存储形态（pgvector / 独立） | `OPEN` |
| `DEC-AGENT-009` | 是否支持 Agent 导入/导出（跨租户迁移） | `OPEN` |
| `DEC-AGENT-010` | 运行记录的保留期限与脱敏级别 | `OPEN` |

---

## 11. 文档依赖

| 依赖 | 提供能力 | 状态 |
|---|---|---|
| PRD-01 | 用户/租户/RBAC/ACL | ✅ V1.2 |
| PRD-02 | Model / Model Version | ✅ V1.0 |
| PRD-03 | Prompt Version | ✅ V1.1 |
| PRD-04 | KB / Generation | ✅ V1.1 |
| PRD-05 | RAG 检索与引用 | ✅ V1.2 |
| PRD-07 | Tool 与审批 | ✅ V1.0 |
| PRD-08 | Workflow | ⚠️ 未建档 |
| AUTH-SPEC-001 | 权限动作 | ✅ V1.0 |
| ADR-206 | Delegation | ✅ |
| ADR-207 | 审批状态机 | ✅ |
| **ADR-203** | **双库隔离（TR-018）**：Agent 配置与版本在 `platform_db`，Agent 执行事实在 `ai_engine_db` | ✅ `CONFIRMED` |
| ADR-208 | PlatformTask 与 Outbox | ✅ |

---

## 12. 与既有技术文档的核对（2026-12-14 建档时）

### 12.1 与 `Agent工具与记忆设计.md` 的一致性

该文档是 Python 侧 Agent Runtime 的设计真源，PRD-06 与其**逐条对应**：

| 既有设计 | PRD-06 对应 | 一致性 |
|---|---|---|
| Java 保存 Basic/RAG/Tool 三类版本，manifest 冻结 hash | AGENT-REQ-011~020 / 032 | ✅ |
| 动态 planning / 多 Agent 后续阶段，不在首版 | §3.3 / AGENT-REQ-030 边界 | ✅ 明确 P2 |
| LangGraph 执行图（authorize→context→infer→toolCall） | §5.2 | ✅ 流程一致 |
| Run 7 态 + Tool 6 态 | AGENT-REQ-038 | ✅ 一致 |
| checkpoint 提交与 step/event/outbox 一致事务 | AGENT-REQ-089 | ✅ |
| 权限 = 用户 ∩ AgentVersion ∩ Tool 策略 | §6.1 | ✅ |
| READ/WRITE/APPROVAL_REQUIRED 是效果标签非授权 | AGENT-REQ-052 | ✅ 与 AUTH-SPEC-001 §15.2 三方一致 |
| 先登记 intent 再发请求，超时→UNKNOWN | AGENT-REQ-057/058 | ✅ |
| 审批七态 + CAS + payloadHash | AGENT-REQ-055~058 | ✅ 引用 ADR-207 |
| 初值 iteration≤8 / toolCalls≤10 / duration≤120s / tokens≤20000 | AGENT-REQ-041~044 | ✅ **数字完全一致** |
| 重试/WAITING/排队共享 deadline，不续租 | AGENT-REQ-047 | ✅ |
| 每轮/工具/输出前复查授权与 deadline | AGENT-REQ-048 | ✅ |
| Worker 租约/fencing 拒绝旧提交 | AGENT-REQ-066 | ✅ |
| 取消：Java 发请求，Python 确认终态 | AGENT-REQ-060/061 | ✅ |
| 记忆 P0 窗口 / P1 摘要 / P2 自动 | AGENT-REQ-072~074 | ✅ 优先级一致 |
| 裁剪不拆散 call/result | AGENT-REQ-071 | ✅ |
| Playground 三栏，不要求隐藏思维链 | AGENT-REQ-078~083 | ✅ |

> **这是本次核对最有价值的发现**：PRD-06 的 94 条需求中，**17 项核心设计在既有文档中已有明确对应，且预算数字（8/10/120s/20000）完全一致**。说明 PRD-06 是对既有设计的展开，不是另起一套。

### 12.2 与 API 契约的一致性

| 契约 | PRD-06 对应 | 一致性 |
|---|---|---|
| `POST /api/v1/ai/runs` | AGENT-REQ-030 | ✅ 202 + runId + eventsUrl |
| `GET /api/v1/ai/runs/{runId}` | AGENT-REQ-037 | ✅ Java 代理核验 |
| `GET /runs/{runId}/events`（SSE） | AGENT-REQ-034/036 | ✅ Last-Event-ID，不创建/取消运行 |
| `POST /runs/{runId}/cancel、/resume` | AGENT-REQ-060/063 | ✅ **契约明确「UNKNOWN 必须先裁决」** |
| `POST /internal/v1/executions` | AGENT-REQ-033/039 | ✅ commandId 幂等 |
| `POST /internal/v1/runtime-events` | AGENT-REQ-089 | ✅ 幂等登记 |
| `GET /internal/v1/reconciliation` | AGENT-REQ-090 | ✅ 有界 cursor |
| `GET /internal/v1/runs/{runId}/manifest` | AGENT-REQ-032 | ✅ **契约明确「不能获取最新替换」** |
| `POST /internal/v1/authorizations/check` | §6.1 | ✅ 返回 allow/epoch/短期 capability，不接受裸 role |
| `RUN_BUDGET_EXCEEDED` 429 | AGENT-REQ-046 | ✅ |
| 事件类型 message_start/delta/tool_call/... | AGENT-REQ-034 | ✅ |

### 12.3 与数据字典的一致性

| PRD-06 概念 | 数据字典表 | 一致性 |
|---|---|---|
| Agent | `ai_agent_config`（`code/name/published_version_id/status`，UK `tenant,code`） | ✅ 对应 AGENT-REQ-003 |
| Agent Version | `ai_agent_version`（`agent_id/version/model_version_id/prompt_version_id/config_json/hash`） | ✅ **字段直接印证 AGENT-REQ-013/014/019** |
| Tool 绑定 | `ai_agent_tool`（UK `tenant,agentversion,toolversion`） | ✅ 对应 AGENT-REQ-015 |
| KB 绑定 | `ai_agent_knowledge`（UK `tenant,agentversion,kb`） | ✅ 对应 AGENT-REQ-016 |
| 会话 | `ai_conversation`（`retention_policy`，**所有权 Java**） | ✅ **直接印证 AGENT-REQ-068/077** |
| 执行 | `agent_execution`（`iteration_count/tool_count/token_budget`） | ✅ 对应 AGENT-REQ-041~044/086 |
| 执行步骤 | `agent_execution_step`（`model_call_id/tool_execution_id`） | ✅ 对应 AGENT-REQ-087 |

### 12.4 需要处理的一致性问题

| # | 问题 | 处置 |
|---|---|---|
| 1 | **API 契约用 `argsHash`，ADR-207 用 `payload_hash`** | 与 PRD-07 同一问题，已在 `DEP-PRD-034` 登记，需统一 |
| 2 | **Delegation 字段在 API 契约 §79 为 camelCase**（`tenantId`/`runId`/`allowedActions`/`resourceScopes`/`authEpoch`），**ADR-206 §8.1 为 snake_case** | ⚠️ **新发现的第四处命名不一致**，见下 |
| 3 | API 契约 §79 有 `userId`，ADR-206 只有 `sub` | 同上 |

#### 12.4.1 新发现：Delegation 大小写风格不一致

`DEC-AUTH-001` 收敛时只比对了**字段名**，未比对**命名风格**：

| 来源 | 风格 | 示例 |
|---|---|---|
| ADR-206 §8.1 | `snake_case` | `tenant_id` / `run_id` / `resources` / `auth_epoch` |
| API 契约 §79 | `camelCase` | `tenantId` / `runId` / `resourceScopes` / `authEpoch` |

**这不是小事**：Delegation 是跨语言（Java ↔ Python）传输的 Token，字段名不一致会导致解析失败或字段静默丢失。

**建议**：Token 内部用 `snake_case`（与 JWT 惯例一致），API 传输层若需 camelCase 必须显式声明映射，**不能靠约定俗成**。已登记 `DEP-PRD-039`，待 `DEC-AUTH-002` 一并裁定。

### 12.5 本文件未覆盖、属其他域的内容

| 内容 | 归属 |
|---|---|
| LangGraph StateGraph 具体实现 | `Agent工具与记忆设计.md` §2 |
| Workflow 节点中的 Agent 调用 | PRD-08（未建档） |
| 模型调用计费 | 计量 PRD（未建档） |
| 长期记忆存储选型 | `DEC-AGENT-008` |
| Prompt 渲染细节 | PRD-03 |

---

## 13. 修订历史

| 版本 | 日期 | 修改说明 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-14 | 建立；**94 条需求**（P0 89 / P1 4 / P2 1）、10 个分类、10 项待决策；新增 §12 与既有文档核对（**17 项核心设计与 `Agent工具与记忆设计.md` 逐条对应，预算数字 8/10/120s/20000 完全一致**）；发现 Delegation 大小写风格不一致（`DEP-PRD-039`） | `DRAFT` |

**当前状态：PRD-06 V1.0-DRAFT，尚未冻结。**