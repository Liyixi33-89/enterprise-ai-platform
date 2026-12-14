# PRD-08：Workflow 工作流编排与运行需求

| 属性 | 内容 |
|---|---|
| 文档编号 | PRD-08 |
| 文档版本 | V1.0-DRAFT |
| 所属项目 | Enterprise AI Agent / RAG Platform |
| 技术架构 | React + Java Platform + Python AI Engine |
| 当前状态 | 需求初稿，待评审 |
| 建立日期 | 2026-12-14 |
| 依赖文档 | PRD-01~07、AUTH-SPEC-001、ADR-206、ADR-207、ADR-208、**ADR-211（未建档）** |

> ⚠️ **建档时发现两处与既有设计的实质冲突**，见 §13。**P0 节点范围与状态命名需在评审前裁定。**

---

## 0. 三者的边界（本 PRD 的定位前提）

| 组件 | 职责 |
|---|---|
| **Workflow** | 定义**确定性**业务流程与节点执行顺序 |
| **Agent** | 在受控范围内进行**模型驱动的决策**与工具选择 |
| **Tool** | 封装**具体外部能力** |
| **Python AI Engine** | 实际工作流**执行** |
| **Java Platform** | 工作流**资源管理、版本发布、权限、运行入口、平台状态** |

> **Workflow 不是 Agent 的另一种叫法，也不应把所有流程都交给 LLM 自主决定。**

---

## 1. 产品目标

建设企业级 Workflow 工作流编排与运行能力，使企业开发者能够通过可视化方式定义节点、连接关系、条件分支和执行策略，并将工作流发布为可复用、可授权、可追踪的业务能力。

**Workflow 采用显式流程控制。** 除 Agent 节点内部的模型决策外，流程的节点关系、分支条件、循环边界和错误处理必须由工作流定义明确约束。

### 1.1 核心目标

1. 提供可视化 Workflow 编辑器。
2. 支持节点创建、配置、连接和删除。
3. 支持输入、输出、变量和上下文映射。
4. 支持条件分支、并行执行和受限循环。
5. 支持 Agent、Tool、RAG 等能力作为节点引用。
6. 支持流程静态校验和发布。
7. 支持不可变 Workflow Version。
8. 支持 Python Runtime 执行工作流。
9. 支持失败处理、超时、重试和人工等待。
10. 支持运行事件、节点轨迹和执行恢复。
11. 支持工作流权限、资源授权和租户隔离。
12. 支持工作流调试、测试和运行指标展示。

### 1.2 非目标

| 能力 | 归属 |
|---|---|
| Agent 管理和 Agent Runtime | PRD-06 |
| Tool 管理和 Tool Executor | PRD-07 |
| 模型供应商和模型管理 | PRD-02 |
| Prompt 管理 | PRD-03 |
| Knowledge Base 和 Document | PRD-04 |
| RAG 检索和引用 | PRD-05 |
| 平台级任务调度、消息可靠投递 | **PRD-09（未建档）** |
| 平台级 Usage Ledger、计费 | **PRD-10（未建档）** |
| 平台统一审计基础设施 | 治理需求 |

**本篇只定义 Workflow 如何编排、引用和运行这些能力。**

---

## 2. 核心概念

| 概念 | 定义 |
|---|---|
| **Workflow** | 工作流逻辑资源，具有唯一标识、名称、描述、所属租户、维护人和生命周期状态 |
| **Workflow Version** | 工作流的**不可变发布版本**，含节点定义、连接关系、节点配置、资源版本引用、输入输出定义和运行限制 |
| **Workflow Node** | 工作流中的执行单元。每个节点有唯一节点标识、节点类型、输入输出定义和配置 |
| **Workflow Edge** | 连接两个节点的有向关系，定义节点之间的执行依赖和数据传递关系 |
| **Workflow Run** | 一次由用户或授权系统发起的工作流运行请求，绑定确定的 Workflow Version |
| **Node Execution** | 一次具体节点执行记录，关联 Run、Node ID、尝试次数、输入输出引用和执行状态 |
| **Workflow Manifest** | 运行时使用的不可变配置清单，固定 Workflow Version 及其引用的所有资源版本 |
| **Workflow Context** | 工作流执行期间传递的受控数据集合。**节点只能访问显式声明和授权的数据** |

---

## 3. Workflow 节点类型与首版范围

> ⚠️ **本节与既有设计存在分期冲突，详见 §13.1。P0 范围需裁定。**

| 节点类型 | 说明 | 本 PRD 原定 | 既有设计分期（§13.1） | 差异 |
|---|---|---|---|---|
| `START` | 工作流入口 | P0 | **首版** | ✅ 一致 |
| `END` | 工作流结束 | P0 | **首版** | ✅ 一致 |
| `LLM` | 直接调用模型 | P0 | **首版** | ✅ 一致 |
| `RAG` | 执行知识库检索 | P0 | **首版** | ✅ 一致 |
| `TOOL` | 调用已发布 Tool | P0 | **首版** | ✅ 一致 |
| `CONDITION` | 条件分支 | P0 | **首版** | ✅ 一致 |
| `AGENT` | 调用已发布 Agent | P0 | **扩展阶段** | ⚠️ **冲突** |
| `PARALLEL` | 并行分支 | P0 | **扩展阶段** | ⚠️ **冲突** |
| `MERGE` | 并行结果汇合 | P0 | **扩展阶段** | ⚠️ **冲突** |
| `HUMAN_APPROVAL` | 人工审批或等待 | P0 | **扩展阶段**（Approval） | ⚠️ **冲突** |
| `TRANSFORM` | 数据映射与转换 | P0 | **未提及** | ⚠️ **新增** |
| `LOOP` | 有界循环 | P1 | 扩展阶段 | ✅ 一致 |
| `SUB_WORKFLOW` | 调用子工作流 | P1 | 扩展阶段 | ✅ 一致 |
| `TRIGGER` | 定时或事件触发 | P1 | **未提及** | ⚠️ 新增 |
| `CODE` | 自定义代码执行 | P2 | 未提及 | ✅ 一致（都不开放） |

### 3.1 P0 首版边界（本 PRD 原定）

首版必须支持：显式开始和结束节点、LLM/Agent/Tool/RAG 节点、条件分支、数据转换、并行执行与汇合、人工审批等待、输入输出映射、节点失败处理、运行轨迹和调试。

**P0 不开放**无限循环、任意代码执行、不受控动态节点创建。

### 3.2 待裁定的三种 P0 方案

> ## ✅ 已裁定（2026-12-14）：采用方案 A —— P0 支持 11 型
>
> **裁定来源**：用户决策；记录于 `00-项目治理/DEC-TECH-001` §一。
>
> **11 型**：`START` / `END` / `LLM` / `RAG` / `TOOL` / `CONDITION` / `AGENT` / `PARALLEL` / `MERGE` / `HUMAN_APPROVAL` / `TRANSFORM`
>
> **必须同步**：`总 PRD §4` L50「六型」、`Workflow与异步任务设计.md` L9、`ADR-211` 均需更新为 11 型。
>
> **必须补齐**：新增 5 型各自的「协议 + 预算」（`AGENT` 调用协议 / `PARALLEL` fan-out / `MERGE` 汇合 / `HUMAN_APPROVAL` 与 ADR-207 一次性消费绑定 / `TRANSFORM` 映射）。
> ⚠️ **`HUMAN_APPROVAL` 风险最高**：它是会阻塞的持久化等待态，未完成协议前高风险 Tool 在 Workflow 内仍须禁用。
>
> **待确认**：设计文档 L11 已含「变量 literal/ref、JSON Schema、支配关系」，若变量引用足以跨节点传值，则 `TRANSFORM` 可能冗余（实际 10 型）。
>
> `DEC-WF-002` 可关闭。

| 方案 | P0 节点范围 | 优点 | 风险 |
|---|---|---|---|
| **A（本 PRD 原定）** | 11 型（含 AGENT/PARALLEL/MERGE/APPROVAL/TRANSFORM） | 功能完整，一步到位 | 首版工作量最大；AGENT 节点依赖 PRD-06 稳定 |
| **B（既有设计）** | **6 型**（START/END/LLM/RAG/TOOL/CONDITION） | 交付最快，风险最低 | 首版无法编排并行与审批，业务表达力受限 |
| **C（折中，建议）** | **9 型** = 6 型 + `AGENT` + `HUMAN_APPROVAL` + `TRANSFORM`；`PARALLEL`/`MERGE` 推 P1 | 覆盖「审批闸门」这个安全必需项与「Agent 复用」；并行可后补 | 需明确并行推 P1 的业务可接受性 |

> **建议 C**，理由：`HUMAN_APPROVAL` 是 PRD-07 §6.4 高风险工具的安全前置，不能推后；`AGENT` 节点让 Workflow 能复用 PRD-06 成果；`PARALLEL`/`MERGE` 主要是性能与编排体验，不影响安全闭环。
>
> 登记 `DEC-WF-002` 待裁定。

---

## 4. 功能需求

### 4.1 Workflow 基础管理

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| WF-REQ-001 | P0 | 创建 Workflow | 授权用户可创建工作流资源（`workflow:create`） |
| WF-REQ-002 | P0 | 基础信息 | 支持名称、描述、标签和维护人 |
| WF-REQ-003 | P0 | 唯一标识 | 创建后生成稳定唯一标识（UK `tenant, code`） |
| WF-REQ-004 | P0 | Workflow 列表 | 支持按名称、状态、维护人查询 |
| WF-REQ-005 | P0 | Workflow 详情 | 展示基本信息、当前版本和引用资源 |
| WF-REQ-006 | P0 | Workflow 编辑 | 支持编辑未发布草稿（`workflow:update`） |
| WF-REQ-007 | P0 | Workflow 复制 | 复制形成独立草稿，**不复制运行记录和凭证** |
| WF-REQ-008 | P0 | Workflow 停用 | 停用后阻止新的普通运行（`workflow:disable`） |
| WF-REQ-009 | P0 | Workflow 删除 | 删除前检查版本、运行和资源引用 |
| WF-REQ-010 | P0 | 租户隔离 | 工作流仅能在所属租户授权范围内管理和运行 |

### 4.2 可视化编辑器

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| WF-REQ-011 | P0 | 可视化画布 | 提供节点画布和流程连线编辑能力 |
| WF-REQ-012 | P0 | 节点添加 | 支持从节点面板添加可用节点 |
| WF-REQ-013 | P0 | 节点删除 | 删除节点时处理相关连接关系 |
| WF-REQ-014 | P0 | 节点移动 | 支持拖动调整节点布局 |
| WF-REQ-015 | P0 | 节点连接 | 支持建立合法的有向连接 |
| WF-REQ-016 | P0 | 节点配置面板 | 支持编辑节点参数和资源引用 |
| WF-REQ-017 | P0 | 画布缩放 | 支持缩放、平移和适配画布 |
| WF-REQ-018 | P0 | 自动布局 | 支持基础自动布局 |
| WF-REQ-019 | P0 | 撤销与重做 | 支持编辑操作撤销和重做 |
| WF-REQ-020 | P0 | 草稿保存 | 支持保存当前画布和节点配置 |
| WF-REQ-021 | P0 | 未保存提示 | 页面离开前提示尚未保存的修改 |
| WF-REQ-022 | P1 | 画布分组 | 支持将复杂流程按逻辑区域分组 |
| WF-REQ-023 | P1 | 版本差异 | 支持比较两个版本的节点和连线变化 |

### 4.3 节点定义与配置

> **P0 节点范围待裁定（§3.2）。** 下表标注「P0*」者为方案 A 的 P0，方案 C 下 PARALLEL/MERGE 降为 P1。

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| WF-REQ-024 | P0 | `START` 节点 | 每个可发布工作流必须**有且仅有一个**入口节点 |
| WF-REQ-025 | P0 | `END` 节点 | 工作流必须存在**至少一个**合法结束节点 |
| WF-REQ-026 | P0 | `LLM` 节点 | 支持绑定有效模型版本和 Prompt 配置 |
| WF-REQ-027 | P0* | `AGENT` 节点 | 支持引用**已发布且授权**的 Agent Version |
| WF-REQ-028 | P0 | `TOOL` 节点 | 支持引用**已发布且授权**的 Tool Version |
| WF-REQ-029 | P0 | `RAG` 节点 | 支持引用授权知识库和检索能力 |
| WF-REQ-030 | P0 | `CONDITION` 节点 | 支持基于**受控表达式**进行条件判断 |
| WF-REQ-031 | P0* | `TRANSFORM` 节点 | 支持结构化数据映射和转换 |
| WF-REQ-032 | P0* | `PARALLEL` 节点 | 支持多个分支并行执行 |
| WF-REQ-033 | P0* | `MERGE` 节点 | 支持定义并行结果汇合策略 |
| WF-REQ-034 | P0* | `HUMAN_APPROVAL` 节点 | 支持进入人工审批或等待状态 |
| WF-REQ-035 | P0 | 节点配置校验 | 节点保存和发布前校验必需配置 |
| WF-REQ-036 | P0 | 节点版本绑定 | 节点必须绑定**确定的资源版本**或受控引用策略 |
| WF-REQ-037 | P0 | 节点输入输出 | 每类节点必须声明输入和输出结构 |
| WF-REQ-038 | P0 | 节点错误策略 | 支持节点级失败策略配置 |
| WF-REQ-039 | P1 | `LOOP` 节点 | 支持具有**最大次数**和**退出条件**的有限循环 |
| WF-REQ-040 | P1 | `SUB_WORKFLOW` 节点 | 支持引用已发布的子工作流版本 |

### 4.4 输入、输出与变量映射

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| WF-REQ-041 | P0 | 工作流输入定义 | 支持定义工作流入口参数 |
| WF-REQ-042 | P0 | 输入类型 | 支持字符串、数字、布尔、对象和数组 |
| WF-REQ-043 | P0 | 输入校验 | 运行前校验必填字段和类型 |
| WF-REQ-044 | P0 | 输入 Schema | 支持使用 **JSON Schema** 定义输入结构 |
| WF-REQ-045 | P0 | 节点变量引用 | 后续节点可引用**前置节点的已声明输出** |
| WF-REQ-046 | P0 | 显式映射 | 节点之间**必须通过显式映射**传递数据 |
| WF-REQ-047 | P0 | 类型兼容 | 保存和发布时检查映射两端的数据类型 |
| WF-REQ-048 | P0 | 输出定义 | 支持定义工作流最终输出结构 |
| WF-REQ-049 | P0 | 输出校验 | 工作流结束时校验输出结构 |
| WF-REQ-050 | P0 | 变量作用域 | 支持区分工作流级、节点级和分支级变量 |
| WF-REQ-051 | P0 | 敏感变量 | 支持标记敏感字段，限制日志和调试展示 |
| WF-REQ-052 | P1 | 表达式能力 | 支持受控表达式完成复杂映射和计算 |

### 4.5 流程控制

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| WF-REQ-053 | P0 | 顺序执行 | 按有向连接关系执行依赖节点 |
| WF-REQ-054 | P0 | 条件分支 | 根据 `CONDITION` 结果选择合法后继路径 |
| WF-REQ-055 | P0 | 分支默认路径 | 支持定义无条件匹配时的默认分支或明确失败策略 |
| WF-REQ-056 | P0* | 并行执行 | 支持并发执行互不依赖的分支 |
| WF-REQ-057 | P0* | 并行汇合 | 支持 `ALL_REQUIRED` 等明确汇合策略 |
| WF-REQ-058 | P0* | 分支隔离 | 并行分支拥有**独立执行状态和变量作用域** |
| WF-REQ-059 | P0 | 并发上限 | 支持限制工作流及分支级并发数量 |
| WF-REQ-060 | P0 | 流程终止 | 支持正常结束和受控失败结束 |
| WF-REQ-061 | P0 | **环路检测** | 发布前检测非法环路和不可达节点 |
| WF-REQ-062 | P0 | 不可达节点 | 不允许无明确设计依据的孤立节点发布 |
| WF-REQ-063 | P1 | 有界循环 | 支持配置最大循环次数和退出条件 |
| WF-REQ-064 | P1 | 循环预算 | 循环消耗计入整体运行预算 |

### 4.6 工作流版本与发布

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| WF-REQ-065 | P0 | 草稿配置 | 草稿修改**不影响已发布版本** |
| WF-REQ-066 | P0 | 版本创建 | 发布时创建**不可变** Workflow Version |
| WF-REQ-067 | P0 | 版本快照 | 保存节点、连接、变量映射和资源引用 |
| WF-REQ-068 | P0 | 配置 Hash | 对规范化工作流配置计算 Hash（`definition_hash`） |
| WF-REQ-069 | P0 | 发布前校验 | 检查节点、边、资源、权限和运行限制 |
| WF-REQ-070 | P0 | 发布权限 | 只有具备 `workflow:publish` 的主体可以发布 |
| WF-REQ-071 | P0 | 版本不可变 | **已发布版本不得原地修改** |
| WF-REQ-072 | P0 | 运行版本绑定 | 每次运行**固定 Workflow Version** |
| WF-REQ-073 | P0 | 资源版本冻结 | 运行 Manifest 固定节点引用的 Agent/Tool/Prompt 等资源版本 |
| WF-REQ-074 | P0 | 发布并发控制 | 防止并发发布导致当前版本指针错误（CAS） |
| WF-REQ-075 | P0 | 版本回滚 | 可恢复历史有效版本，**必须重新校验资源有效性和授权** |
| WF-REQ-076 | P1 | 版本差异比较 | 展示节点、配置、资源引用的版本变化 |

### 4.7 Workflow Runtime

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| WF-REQ-077 | P0 | 统一运行入口 | 通过 Java 公共 API 创建 Workflow Run（`POST /api/v1/ai/runs`） |
| WF-REQ-078 | P0 | Runtime 执行 | **Python AI Engine** 负责实际节点执行 |
| WF-REQ-079 | P0 | Manifest 校验 | 执行前校验 Workflow Manifest 和配置 Hash |
| WF-REQ-080 | P0 | Delegation 校验 | 校验 Java 签发的**主体、租户、动作、范围、受众、有效期、`auth_epoch`、`permission_epoch`** |
| WF-REQ-081 | P0 | 运行状态 | 支持 `CREATED`/`RUNNING`/`WAITING`/`SUCCESS`/`FAILED`/`CANCELED`/`TIMEOUT`（见 §13.2） |
| WF-REQ-082 | P0 | 节点状态 | 支持 `PENDING`/`RUNNING`/`SUCCESS`/`FAILED`/`SKIPPED`/`UNKNOWN`/`CANCELED`/`TIMEOUT` |
| WF-REQ-083 | P0 | Deadline | 支持工作流级运行 Deadline |
| WF-REQ-084 | P0 | 执行预算 | 支持节点数量、模型调用、工具调用和 Token 预算 |
| WF-REQ-085 | P0 | 并发限制 | 支持租户和工作流级并发约束 |
| WF-REQ-086 | P0 | 运行取消 | 支持取消请求及执行侧安全停止（`workflow:cancel`） |
| WF-REQ-087 | P0 | 运行隔离 | 不同租户和不同 Run 的状态及数据必须隔离 |
| WF-REQ-088 | P0 | 运行幂等 | 重复提交相同幂等请求**不得创建重复逻辑运行** |

### 4.8 失败处理与恢复

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| WF-REQ-089 | P0 | 节点失败策略 | 支持 `FAIL_FAST` 等明确失败策略 |
| WF-REQ-090 | P0 | 受控重试 | **仅对确认可安全重试**的节点执行重试 |
| WF-REQ-091 | P0 | 最大尝试次数 | 每个节点可配置最大尝试次数上限 |
| WF-REQ-092 | P0 | 超时处理 | 节点超时后进入明确的失败或待核验状态 |
| WF-REQ-093 | P0 | **UNKNOWN 处理** | 外部副作用结果未知时**不得盲目重放** |
| WF-REQ-094 | P0 | Checkpoint | 对支持恢复的节点和流程阶段保存持久化检查点 |
| WF-REQ-095 | P0 | WAITING | 支持审批和人工处理期间持久化等待状态 |
| WF-REQ-096 | P0 | Resume 校验 | 恢复前校验 Run、Execution、Checkpoint 和授权上下文 |
| WF-REQ-097 | P0 | 防重复副作用 | 恢复时**不得重复执行已确认成功的外部副作用** |
| WF-REQ-098 | P0 | 恢复失败处理 | Checkpoint 过期、缺失或不一致时**禁止猜测状态继续执行** |
| WF-REQ-099 | P1 | 补偿节点 | 支持显式配置补偿动作，**但不得假定所有外部副作用都可回滚** |

### 4.9 调试与测试

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| WF-REQ-100 | P0 | 工作流调试 | 支持使用草稿配置发起调试运行 |
| WF-REQ-101 | P0 | 测试输入 | 支持输入工作流测试参数 |
| WF-REQ-102 | P0 | 节点轨迹 | 展示每个节点的执行状态和耗时 |
| WF-REQ-103 | P0 | 输入输出检查 | 在**权限允许范围内**查看节点输入输出摘要 |
| WF-REQ-104 | P0 | 失败定位 | 展示失败节点、错误类别和错误原因 |
| WF-REQ-105 | P0 | 调试隔离 | 调试运行与正式运行明确区分 |
| WF-REQ-106 | P0 | 真实授权 | **调试运行仍执行真实授权检查** |
| WF-REQ-107 | P1 | 单节点测试 | 支持对符合条件的节点进行隔离测试 |
| WF-REQ-108 | P1 | 测试用例 | 支持保存、复用工作流测试输入和预期结果 |

### 4.10 运行记录与前端体验

| 编号 | 优先级 | 需求 | 验收标准 |
|---|---|---|---|
| WF-REQ-109 | P0 | 运行列表 | 展示运行标识、版本、状态、发起人和时间 |
| WF-REQ-110 | P0 | 运行详情 | 展示运行输入摘要、节点状态和最终结果 |
| WF-REQ-111 | P0 | 事件展示 | 支持运行事件流式展示（`node_start`/`node_end`/`run_status`） |
| WF-REQ-112 | P0 | 断线重连 | SSE 断开后支持续传或查询补齐（`Last-Event-ID`） |
| WF-REQ-113 | P0 | Trace 权限 | 查看运行轨迹必须经过授权（`workflow:view_trace`） |
| WF-REQ-114 | P0 | 敏感数据保护 | **不在普通 Trace 中展示凭证和敏感字段** |
| WF-REQ-115 | P0 | 运行指标 | 展示耗时、节点数、模型调用数和工具调用数 |
| WF-REQ-116 | P1 | 运行对比 | 支持对比不同运行的节点耗时和结果差异 |
| WF-REQ-117 | P1 | 轨迹导出 | 支持授权范围内的脱敏运行轨迹导出 |

**合计：117 条需求（P0 104 / P1 13 / P2 0）**---

## 5. 核心业务流程

### 5.1 创建与编辑

```text
1. 用户进入 Workflow 工作台
2. Java 校验 workflow:create
3. 用户创建工作流并填写基本信息
4. React 初始化画布
5. 用户添加节点并建立连接
6. 用户配置各节点资源引用和输入输出映射
7. 前端执行基础编辑校验
8. Java 保存草稿配置
9. 服务端执行完整结构校验并返回问题列表
```

### 5.2 发布流程

```text
1.  用户发起发布
2.  Java 校验 workflow:publish
3.  检查节点、连接、变量映射和资源引用
4.  检查引用的 Agent、Tool、KB 和其他资源是否有效
5.  生成规范化 Workflow Version 快照
6.  生成 Manifest 和配置 Hash
7.  Python 执行**无副作用**的执行配置校验
8.  Java 校验校验结果与 Hash 一致
9.  Java **CAS** 原子更新当前发布版本
10. 后续运行使用固定 Workflow Version
```

> **步骤 7-8 是防漂移关键**：Python 回执 hash 与 Java 侧 hash 不一致即拒绝发布。

### 5.3 工作流运行

```text
1.  用户通过 Java 公共 API 发起运行（POST /api/v1/ai/runs）
2.  Java 校验租户、用户、工作流和版本
3.  Java 创建 Workflow Run 管理记录 + Task + Outbox（单事务）
4.  Java 签发受约束 Delegation
5.  Python 校验 Manifest 和 Delegation
6.  Python 根据流程图建立运行状态
7.  根据节点依赖执行对应节点
8.  执行模型、Agent、RAG 或 Tool 能力
9.  保存节点状态、事件和必要 Checkpoint
10. 工作流结束后提交执行结果和运行事实
11. Java 更新平台侧运行管理状态
```

### 5.4 人工审批等待

```text
1. 工作流到达 HUMAN_APPROVAL 节点
2. Python 保存当前执行状态和 Checkpoint
3. Python 通知 Java 需要人工审批
4. Java 创建审批记录并执行审批流程（ADR-207 七态）
5. 审批完成后，Java 生成与具体动作绑定的**一次性授权票据**
6. Java **原子 CAS 消费**票据
7. Python 验证消费回执（含 payload_hash 匹配）和原运行上下文
8. Python 从**有效 Checkpoint** 恢复
9. 后续节点继续执行
```

**不可逾越的边界（承接 `Workflow与异步任务设计.md` §5）**：

| # | 边界 |
|---|---|
| 1 | `interrupt` 本身不是批准，Checkpoint 里的审批状态也不是证据 |
| 2 | 审批已消费但外部写结果未知 → 进入核验，**不再次消费、不盲目重发** |
| 3 | 审批已消费但 Worker 崩溃 → Approval **不回滚为 APPROVED**，凭消费记录与执行幂等键判定 |
| 4 | 审批过期或撤销后，历史 Checkpoint **不能用于绕过检查**恢复执行，须重新申请 |

### 5.5 失败恢复

```text
1. 节点执行失败或超时
2. Runtime 判断错误类别和节点策略
3. 对安全可重试的错误执行有限重试
4. 对未知外部副作用进入 UNKNOWN
5. 对需要人工处理的情况进入 WAITING
6. 恢复前校验 Checkpoint、Manifest 和授权
7. 恢复时**跳过已确认完成的副作用节点**
```

**恢复原则（承接 §5）**：

- 已 `SUCCESS` 节点**复用结果**，未完成纯节点按预算新 attempt。
- Tool 使用**原 `logicalCall` / 业务 key**，不确定结果 `UNKNOWN` 使实例 `WAITING`。
- **恢复不重新求值已提交条件**，**不使用最新 WorkflowVersion**。
- 整体重跑产生**新 Run**，含写 Tool 的业务 key / 再授权须明确，**首版禁止盲重跑**。

---

## 6. 核心业务规则

### 6.1 流程图规则

- 每个 Workflow Version **必须具有唯一 START**。
- **必须至少存在一个合法 END**。
- 节点 ID 在一个版本内唯一。
- Edge 必须引用存在的节点。
- 节点输入输出映射必须满足**类型约束**。
- 不允许存在**无法到达的必需节点**。
- **不允许存在未经声明的无限环路**。
- 分支和汇合语义必须明确。
- 发布时执行服务端完整校验。

### 6.2 数据传递规则

- 节点**只允许访问声明的输入**。
- 节点输出必须符合定义的结构。
- 变量引用必须能够解析。
- **不允许通过隐式全局上下文传递敏感数据。**
- 敏感字段必须执行访问控制和脱敏。
- **并行分支之间不得共享可变状态。**
- 汇合节点必须明确冲突解决规则。

### 6.3 资源版本规则

- 工作流运行**固定 Workflow Version**。
- Agent、Tool、Prompt 等资源引用**必须固定版本**。
- **已发布工作流不得因依赖资源草稿变化而改变。**
- **资源撤权时仍需执行当前授权复核。**
- 历史版本重新发布或回滚时**必须重新校验资源有效性**。

### 6.4 执行可靠性规则

- **Workflow Run ≠ Platform Task。**
- **Workflow Run ≠ Python Execution。**
- 节点执行记录必须能够关联所属 Run 和 Execution。
- **SSE 断开不取消 Workflow Run。**
- **取消请求不代表外部副作用已经撤销。**
- **UNKNOWN ≠ FAILED。**
- **未知副作用不得盲目重试。**
- Checkpoint 恢复必须经过状态和授权校验。

### 6.5 并行规则

- 并行分支具有独立执行状态。
- 并行度受租户和工作流预算限制。
- 汇合节点明确等待哪些分支。
- 分支失败策略必须明确。
- **不允许因单个分支失败而丢失其他分支的执行事实。**
- **并行执行不承诺跨外部系统 exactly-once。**

---

## 7. 系统职责边界

| 能力 | Java Platform | Python AI Engine | React |
|---|---|---|---|
| Workflow CRUD | **权威管理** | 不负责 | 编辑页面 |
| Workflow Version | **生成和发布** | 执行快照校验 | 版本展示 |
| 画布配置 | 保存草稿和发布内容 | 读取执行定义 | 可视化编辑 |
| 节点结构校验 | 管理侧校验 | **执行前再次校验** | 基础即时校验 |
| Workflow Run | **创建入口和管理状态** | 实际执行 | 发起和展示 |
| Node Execution | 管理侧查询 | **执行事实** | 节点轨迹 |
| Agent 节点 | 资源授权 | 调用 Agent Runtime | 配置界面 |
| Tool 节点 | 资源授权 | 调用 Tool Executor | 配置界面 |
| RAG 节点 | KB 授权 | 执行检索 | 配置界面 |
| Checkpoint | 管理和查询 | **保存与恢复** | 状态展示 |
| Approval | **审批权威和票据消费** | 暂停和恢复 | 审批交互 |
| Trace | 授权查询 | 生成执行事实 | 运行详情 |

---

## 8. 数据边界

### 8.1 Java Platform

Workflow / Workflow Draft / Workflow Version / Workflow Node Definition / Workflow Edge Definition / Workflow Resource Binding / Workflow Publish Record / Workflow Permission / Workflow Run Management Record

> 对应数据字典：`ai_workflow_config`（`code/name/published_version_id/status`，UK `tenant,code`）、`ai_workflow_version`（`workflow_id/version/definition_json/ui_metadata_json/hash/validation_receipt`，UK `tenant,workflow,version`）

### 8.2 Python AI Engine

Workflow Execution / Node Execution / Node Execution Attempt / Workflow Runtime State / Workflow Context Reference / Workflow Checkpoint / Workflow Runtime Event / Workflow Execution Error

> 对应数据字典：`workflow_execution`（`execution_id/workflow_version_id/definition_hash/current_node`，**原版本固定**）、`workflow_node_execution`（`workflow_execution_id/step_id/node_id/attempt/branch_id/status`，UK `tenant,workflow,node`）

### 8.3 数据隔离约束

- `platform_db` 与 `ai_engine_db` **独立 PostgreSQL**。
- **独立数据库账号。**
- **不使用跨库 JOIN、跨库外键、共享表。**
- Python 不直接读取 Java 平台业务表；Java 不直接读取 Python 执行库。
- 跨服务信息通过 API、Command/Event 和幂等协议传递。

> **本节为逻辑数据归属，不代表具体表名和 DDL 已经冻结。**

---

## 9. 首版验收标准

### 9.1 功能验收

- 能够创建、编辑和发布 Workflow。
- 能够使用 `START`/`END`/`LLM`/`AGENT`/`TOOL`/`RAG` 节点。
- 能够配置条件分支和数据转换。
- 能够完成并行执行与汇合（若纳入 P0）。
- 能够执行人工审批等待和恢复。
- 能够定义工作流输入输出。
- 能够执行节点数据映射。
- 能够校验节点连接、变量引用和类型兼容。
- 能够发布不可变 Workflow Version。
- 能够运行指定 Workflow Version。
- 能够查看节点执行轨迹和错误。
- 能够处理超时、失败和 `UNKNOWN`。
- 能够保存和恢复受支持的 Checkpoint。
- 能够在 SSE 断开后查询原运行状态。

### 9.2 安全验收

| # | 场景 | 期望 |
|---|---|---|
| 1 | 未授权用户创建/编辑/发布/运行 | 拒绝 |
| 2 | 引用未授权 Agent/Tool/KB | 拒绝 |
| 3 | Manifest Hash 不匹配 | 拒绝执行 |
| 4 | Delegation 过期或范围不匹配 | 拒绝执行 |
| 5 | Delegation `auth_epoch` / `permission_epoch` 失效 | 拒绝执行 |
| 6 | 并行分支跨租户泄漏 | 拒绝 |
| 7 | 审批票据重复消费 | 拒绝 |
| 8 | 未知副作用被自动重放 | 拒绝 |
| 9 | Trace 无权限查看 | 拒绝（分层授权） |
| 10 | 敏感上下文无权限查看 | 拒绝 |
| 11 | 通过条件表达式注入修改权限 | 拒绝 |
| 12 | 子工作流递归深度超限 | 拒绝 |

### 9.3 真实运行验收（承接 `Workflow与异步任务设计.md` §7）

首版验收必须覆盖实际 Python Runtime 执行链路。

> **仅能绘制流程图、保存 JSON、模拟节点状态或展示静态运行轨迹，不得视为 Workflow Runtime 已完成。**

**必须覆盖的场景**：

- 真实六（或九）节点图**两条路径**。
- 无环 / 类型 / 支配关系**负例**。
- **成功节点不重放**。
- **外部成功提交前宕机**恢复。
- **旧 token 提交被拒**（fencing）。
- **重复 command / 乱序结果 / 取消 / 审批重放**。
- **原版本恢复 / SSE 续传**。

> **现有 `START/END` 演示与空 executors 不能当作完整 Workflow 已实现。**

---

## 10. 待决策事项

| 编号 | 决策主题 | 状态 | 备注 |
|---|---|---|---|
| `DEC-WF-001` | Workflow 图定义的规范格式 | `OPEN` | 数据字典已有 `definition_json` + `ui_metadata_json` 分列，方向已定 |
| `DEC-WF-002` | **首版节点类型最终范围** | **`CLOSED`（2026-12-14 裁定）** | **采用方案 A：11 型 P0**（见 §3.2） |
| `DEC-WF-003` | 条件表达式语言和安全沙箱 | `OPEN` | 需与 PRD-06 预算控制对齐 |
| `DEC-WF-004` | 节点输入输出 Schema 统一规范 | `OPEN` | |
| `DEC-WF-005` | 并行节点汇合策略 | `OPEN` | 若并行推 P1 则随之后延 |
| `DEC-WF-006` | 节点失败与分支失败传播规则 | `OPEN` | |
| `DEC-WF-007` | Workflow Manifest 结构及 Hash 规范 | `OPEN` | 与 `ADR-205`（未建档）关联 |
| `DEC-WF-008` | Workflow Run 与 Python Execution 关联协议 | `OPEN` | 数据字典 `workflow_execution.execution_id` 已指向 `engine_execution` |
| `DEC-WF-009` | Checkpoint 存储和恢复机制 | `OPEN` | `engine_checkpoint` 已存在 |
| `DEC-WF-010` | 人工审批节点与 Java Approval 协议 | `OPEN` | ADR-207 已定七态，节点侧映射待定 |
| `DEC-WF-011` | Workflow 运行预算默认值和上限 | `OPEN` | 可参考 PRD-06 的 8/10/120s/20000 |
| `DEC-WF-012` | `LOOP` 和 `SUB_WORKFLOW` 是否进入首版 | `OPEN` | 当前均 P1 |
| `DEC-WF-013` | 子工作流递归深度和调用限制 | `OPEN` | |
| `DEC-WF-014` | 节点输入输出和上下文保留期限 | `OPEN` | 与 PRD-11（数据生命周期）关联 |
| `DEC-WF-015` | 工作流版本兼容与回滚规则 | `OPEN` | |

---

## 11. 文档依赖

| 依赖 | 提供能力 | 状态 |
|---|---|---|
| PRD-01 | 平台基础、租户和权限 | ✅ V1.2 |
| PRD-02 | 模型供应商与模型管理 | ✅ V1.0 |
| PRD-03 | Prompt 模板与版本管理 | ✅ V1.1 |
| PRD-04 | 知识库与文档管理 | ✅ V1.1 |
| PRD-05 | RAG 检索与问答 | ✅ V1.2 |
| PRD-06 | Agent 管理与运行 | ✅ V1.0 |
| PRD-07 | Tool 管理与执行 | ✅ V1.0 |
| **PRD-09** | **任务调度和消息处理** | ⚠️ **未建档** |
| **PRD-10** | **Usage / 计费** | ⚠️ **未建档** |
| **PRD-11** | **数据生命周期** | ⚠️ **未建档** |
| AUTH-SPEC-001 | 权限动作 | ✅ V1.0 |
| ADR-207 | 审批状态机 | ✅ |
| **ADR-203** | **双库隔离（TR-018）**：Workflow 定义与版本在 `platform_db`，节点执行与 Checkpoint 在 `ai_engine_db` | ✅ `CONFIRMED` |
| ADR-208 | PlatformTask 与 Outbox | ✅ |
| **ADR-211** | **Workflow DAG 执行设计** | ⚠️ **未建档**（架构决策记录列有主题，无独立文档） |

---

## 12. 与既有技术文档的核对（2026-12-14 建档时）

### 12.1 与 `Workflow与异步任务设计.md` 的一致性

| 既有设计 | PRD-08 对应 | 一致性 |
|---|---|---|
| Java 管理定义/布局/版本/发布/任务权限，Python 负责图验证与节点执行 | §7 职责边界 | ✅ 完全一致 |
| `definition` 含 schemaVersion/inputSchema/outputSchema/nodes/edges；`uiMetadata` 独立不参与 definitionHash | WF-REQ-067/068、§8.1 | ✅ **数据字典 `ui_metadata_json` 与 `hash` 分列印证** |
| 首版六型 START/END/LLM/RAG/TOOL/CONDITION，单 token DAG | §3 分期表 | ⚠️ **PRD 原定 11 型 P0，冲突见 §13.1** |
| 扩展阶段 Agent/HTTP/Parallel/Loop/Approval/SubWorkflow | §3 分期表 | ⚠️ 同上 |
| 发布校验：单 START、至少一 END、ID/边唯一、无环/孤立、每路径到 END | §6.1 | ✅ 完全一致 |
| condition 有序 cases/default 每分支一边 | WF-REQ-030/055 | ✅ |
| 变量 literal/ref 类型/JSON Schema/支配关系 | WF-REQ-044~047 | ✅ |
| Java 管理校验 → Python 无副作用 validate → hash 绑定回执 → Java CAS 发布 | §5.2 步骤 5-9 | ✅ 完全一致 |
| Instance 7 态 `CREATED/RUNNING/WAITING/SUCCESS/FAILED/CANCELED/TIMEOUT` | WF-REQ-081 | ⚠️ **PRD 原写 `SUCCEEDED`/`CANCELED`，已改为设计原文，见 §13.2** |
| Node 8 态 `PENDING/RUNNING/SUCCESS/FAILED/SKIPPED/UNKNOWN/CANCELED/TIMEOUT` | WF-REQ-082 | ⚠️ 同上 |
| 未选分支 `SKIPPED` 不算成功 | WF-REQ-082 | ✅ |
| 每节点保存 nodeId/attempt/input/output/branch/step/event/起止/error/ToolExecutionId | WF-REQ-082、§8.2 | ✅ **`workflow_node_execution` 字段直接印证** |
| checkpoint 保存 nextNode/已完成输出引用/已选 branch/剩余预算 | WF-REQ-094 | ✅ |
| **恢复不重新求值已提交条件，不使用最新 WorkflowVersion** | §5.5、WF-REQ-072 | ✅ **关键约束已完整保留** |
| 已 SUCCESS 节点复用结果；Tool 用原 logicalCall；不确定 → UNKNOWN → WAITING | WF-REQ-093/097、§5.5 | ✅ |
| 审批：Python 提交申请 → checkpoint → 停止；Java 决策后**必须成功消费**才可恢复 | §5.4 | ✅ 完全一致 |
| 四条审批边界（消费后未知/崩溃/过期撤销/不重放） | §5.4 边界表 | ✅ **逐条保留** |
| 恢复原 run 沿 checkpoint，整体重跑产生新 run，**首版禁止盲重跑** | §5.5 | ✅ |
| SSE：断线不取消，Last-Event-ID 重放，超期 410、撤权停止输出 | WF-REQ-111/112 | ✅ |
| 租约 30s / 心跳 10s / fencing token | （属 PRD-09） | ⏭️ 本 PRD 不展开 |

> **核对结论**：PRD-08 与 `Workflow与异步任务设计.md` 在**校验规则、发布协议、审批边界、恢复语义、SSE 行为**上高度一致（约 15 项完全对应），**仅节点类型分期与状态命名两处有实质差异**。

### 12.2 与 API 契约的一致性

| 契约 | PRD-08 对应 | 一致性 |
|---|---|---|
| `/api/v1/workflows` 管理主对象 | WF-REQ-001~010 | ✅ |
| `/api/v1/{resource}/{id}/publish`（Agent/Workflow 先 Python validate 同 hash 回执，再 CAS） | §5.2、WF-REQ-069/074 | ✅ **完全一致** |
| `POST /api/v1/ai/runs`（`agentVersionId`/`workflowVersionId` **二选一**） | WF-REQ-077 | ✅ Run 统一入口 |
| resource 白名单 `prompts/agents/tools/workflows/models` | WF-REQ-010 | ✅ |
| debug 先保存草稿版本再创建授权 debug Run | WF-REQ-100/105 | ✅ **完全一致** |
| 事件 `node_start`/`node_end`/`run_status`（Workflow 专有） | WF-REQ-111 | ✅ **契约已列出** |
| eventSeq 在检查点事务分配，先落库后传 | WF-REQ-112 | ✅ |

### 12.3 与数据字典的一致性

| PRD-08 概念 | 数据字典表 | 一致性 |
|---|---|---|
| Workflow | `ai_workflow_config`（`code/name/published_version_id/status`） | ✅ 对应 WF-REQ-003 |
| Workflow Version | `ai_workflow_version`（`definition_json/ui_metadata_json/hash/validation_receipt`） | ✅ **`validation_receipt` 直接印证 WF-REQ-069 的 Python 回执** |
| Workflow Execution | `workflow_execution`（`definition_hash/current_node`，**原版本固定**） | ✅ **直接印证 WF-REQ-072/073** |
| Node Execution | `workflow_node_execution`（`node_id/attempt/branch_id/status`，UK `tenant,workflow,node`） | ✅ **`attempt`+`branch_id` 印证 WF-REQ-091/082** |

### 12.4 与 AUTH-SPEC-001 的一致性

| 项 | AUTH-SPEC-001 §15.3 | PRD-08 | 一致性 |
|---|---|---|---|
| 动作 | `workflow:view`/`create`/`update`/`validate`/`publish`/`disable`/`execute`/`cancel`/`resume`/`view_trace` | 全文引用，**未新增 `WF_*`** | ✅ |
| 发布权限 ≠ 运行权限 | §15.3 | WF-REQ-070 vs WF-REQ-077 | ✅ |
| `run:*` 系列 | §15.3（提及待 PRD-08 定义） | WF-REQ-086 用 `workflow:cancel` | ⚠️ **`run:*` 仍未定义**，见 §13.3 |

---

## 13. 建档时发现的三处问题

### 13.1 节点类型 P0 范围冲突（最重要）

| 来源 | 首版节点 |
|---|---|
| `Workflow与异步任务设计.md` §1 | **6 型**：START/END/LLM/RAG/TOOL/CONDITION |
| `ADR-211`（架构决策记录）标题 | 「首版**六型** DAG」 |
| **PRD-08 正文 §3** | **11 型 P0**（+ AGENT/PARALLEL/MERGE/HUMAN_APPROVAL/TRANSFORM） |

**这不只是数量差异，而是交付节奏与风险的差异。**

三方案见 §3.2，**建议方案 C（9 型）**：

- 保留 `AGENT`（复用 PRD-06 成果）
- 保留 `HUMAN_APPROVAL`（PRD-07 高风险工具的安全前置，不能推后）
- 保留 `TRANSFORM`（数据映射是编排刚需）
- `PARALLEL`/`MERGE` 推 P1（主要是性能与体验，不影响安全闭环）

已登记 `DEC-WF-002`。

### 13.2 状态命名不一致

| 来源 | Run 状态 | Node 状态 |
|---|---|---|
| `Workflow与异步任务设计.md` §2 | `CREATED`/`RUNNING`/`WAITING`/**`SUCCESS`**/`FAILED`/**`CANCELED`**/`TIMEOUT` | `PENDING`/`RUNNING`/**`SUCCESS`**/`FAILED`/`SKIPPED`/`UNKNOWN`/**`CANCELED**`/`TIMEOUT` |
| 原 PRD-08 | `PENDING`/`RUNNING`/`WAITING`/**`SUCCESS`**/`FAILED`/**`CANCELED`** | 等待/运行/成功/失败/跳过（**拼写已按 `SPEC-STATE-001` 统一**） |

**已按设计原文统一为 `SUCCESS` / `CANCELED`**（WF-REQ-081/082），并补入 `CREATED`（Run）与 `UNKNOWN`（Node）。

> 注意：这与 PRD-06 的 Agent Run 状态（`SUCCESS`/`CANCELED`）一致，也与 ADR-207 审批状态用 `CANCELED` **不同**——**审批用双 L，Run 用单 L**，需在契约层明确区分，避免混用。

### 13.3 `run:*` 动作仍未定义

AUTH-SPEC-001 §15.3 写「使用 `workflow:*` 和 `run:*`，区分发布/执行/取消/恢复」，但**资源类型表中 `run` 已注册，动作基线中却没有 `run:*` 的具体列表**。

权限矩阵 §7.2 也提到「死信重放 → `run:*` 系列（待 PRD-08 定义）」。

**本 PRD 未擅自定义 `run:*`**，因为 Run 是**跨域资源**（Agent Run / Workflow Run 共用），应由 AUTH-SPEC-001 统一补入，而非 PRD-08 单方面定义。

**建议**（登记 `DEC-WF-016`）：

```text
run:view / run:create / run:cancel / run:resume / run:view_trace / run:replay
```

最后一项 `run:replay` 对应「死信重放」，是高风险动作（HIGH/CRITICAL），需审计。

### 13.4 本文件未覆盖、属其他域的内容

| 内容 | 归属 |
|---|---|
| 租约机制、fencing token、Outbox relay | **PRD-09（未建档）** |
| Checkpoint 存储细节 | PRD-09 + ADR-208 |
| Usage 计量口径 | **PRD-10（未建档）** |
| 节点输入输出数据保留期限 | **PRD-11（未建档）** |
| Workflow DAG 执行算法 | **ADR-211（未建档）** |
| 前端画布组件实现 | `ARCH-004-React前端应用架构.md` |
| 条件表达式沙箱实现 | `DEC-WF-003` |

---

## 14. 修订历史

| 版本 | 日期 | 修改说明 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-14 | 建立；**117 条需求**（P0 104 / P1 13）、10 个分类、16 项待决策；新增 §0 三者边界、§12 核对（约 15 项与 `Workflow与异步任务设计.md` 完全对应）、§13 三处问题（**节点 P0 范围冲突**、状态命名不一致已修正、`run:*` 动作缺失） | `DRAFT` |

**当前状态：PRD-08 V1.0-DRAFT，尚未完成需求评审，不得标记为 FROZEN。**