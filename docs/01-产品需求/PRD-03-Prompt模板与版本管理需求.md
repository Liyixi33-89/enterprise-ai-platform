# PRD-03：Prompt 模板与版本管理需求

| 属性 | 内容 |
|---|---|
| 文档编号 | PRD-03 |
| 文档版本 | V1.1-DRAFT |
| 所属项目 | Enterprise AI Agent / RAG Platform |
| 需求域 | Prompt Management & Prompt Engine |
| 优先级 | P0 / P1 / P2 |
| 状态 | 需求草案，待产品评审 |
| 主要责任域 | Java Platform（配置权威）、Python AI Engine（执行） |
| 建立日期 | 2026-12-14 |

---

## 1. 文档目的

定义企业级 AI Agent / RAG 平台的统一 Prompt 管理和运行能力。

Prompt 是模型调用的核心配置资源，**不应只是散落在 Agent、RAG、Workflow 代码中的字符串**。

平台必须提供统一的 Prompt 生命周期管理能力，使不同业务模块能够：

1. 创建和管理 Prompt 模板。
2. 定义模板变量及变量约束。
3. 对模板进行安全渲染。
4. 校验模型参数和模型能力。
5. 绑定明确的模型版本。
6. 进行真实模型调用测试。
7. 管理 Prompt 不可变版本。
8. 发布、停用和回滚 Prompt。
9. 对运行配置进行版本冻结。
10. 管理 Prompt 的访问和使用权限。
11. 计算上下文 Token 和运行预算。
12. 向 RAG、Agent、Workflow 提供统一的 Prompt 引用能力。

本 PRD 定义产品功能和业务规则，**不直接定义数据库 DDL、API 请求字段和 Python 内部实现**。

---

## 2. 产品定位与设计原则

### 2.1 Prompt 在平台中的定位

Prompt 是一种独立管理的配置资源。核心组成：基本信息、类型、消息模板、变量 Schema、模型绑定策略、模型调用参数、上下文预算策略、版本信息、发布状态、权限配置。

**主要使用场景**：

| 使用模块 | 使用方式 |
|---|---|
| RAG | 引用 Prompt Version 生成知识问答答案 |
| Agent | 引用 Prompt Version 作为 Agent 系统指令或任务指令 |
| Workflow | 引用 Prompt Version 作为模型节点的输入模板 |
| Playground | 独立测试模板渲染和模型调用 |
| Tool | 为受控工具交互提供参数说明或模型指令模板 |
| Evaluation | 固定 Prompt Version 进行效果评估 |

**不同模块不允许绕过 Prompt 管理体系自行维护生产级模板版本。**

### 2.2 核心设计原则

1. **配置权威唯一**：Java 管理 Prompt 配置、版本和发布状态。
2. **执行职责分离**：Python 负责指定版本的模板渲染和实际模型调用。
3. **版本不可变**：已发布 Prompt Version 不允许原地修改。
4. **运行快照冻结**：Run 必须使用确定的 Prompt Version 和配置 Hash。
5. **模型版本独立**：Prompt Version 与 Model Version 是两个独立版本体系。
6. **安全优先**：模板内容不能授予用户额外权限。
7. **预算可控**：Prompt 必须参与 Token 预算和运行成本控制。
8. **动态授权**：版本冻结不意味着运行期间权限永久有效。
9. **调用可追溯**：每次调用都能追溯 Prompt、模型、变量和运行记录。
10. **统一复用**：RAG、Agent、Workflow 使用同一 Prompt Engine 契约。

---

## 3. Java、Python、React 职责边界

### 3.1 Java Platform

Java 是 Prompt 管理和配置的**唯一权威**。

**负责**：Prompt 创建/编辑/查询/复制/归档、类型管理、模板内容保存、变量 Schema 管理、版本创建、Hash 计算与版本冻结、发布/停用/回滚、模型版本绑定、模型调用参数配置、参数结构校验、Provider/Model/ModelVersion 使用授权、Prompt 资源权限、测试授权、Agent/RAG/Workflow 引用授权、运行预算策略与额度、运行配置快照、审计与调用记录管理。

**Java 不负责实际模板渲染和模型推理。**

### 3.2 Python AI Engine

Python 是 Prompt 的**运行执行引擎**。

**负责**：接收 Java 下发的 Prompt Version 快照、校验快照 Hash、按变量 Schema 验证运行变量、执行受控模板渲染、计算或估算 Token、校验上下文长度、组装模型消息、调用 Model Gateway、执行普通和流式调用、记录耗时、记录 Token Usage 原始事实、返回渲染结果和执行状态、提供授权范围内的调试数据。

**Python 不允许**：

- 修改 Prompt 发布版本。
- 创建或发布 Prompt 配置。
- 将运行时修改写回 Java 配置。
- 自行选择未经授权的模型。
- 自行扩大模型预算。
- **使用模板代码执行任意 Python。**
- 绕过 Java 权限和授权检查。

### 3.3 React Frontend

负责 Prompt 管理和调试工作台：列表、编辑器、变量 Schema 编辑器、模型绑定配置、模型参数配置、版本管理、版本差异比较、发布管理、测试调试工作台、调用记录、权限管理。

**React 只访问 Java 公共 API，不直接访问 Python 内部接口。**
浏览器不保存 Provider Key、Delegation Token 或其他服务端秘密。

---

## 4. Prompt 资源管理

### 4.1 创建 Prompt

| 字段 | 必填 | 说明 |
|---|---|---|
| Prompt Name | 是 | Prompt 名称 |
| Prompt Code | 是 | 唯一业务标识 |
| Description | 否 | 功能说明 |
| Prompt Type | 是 | Prompt 类型 |
| Category | 否 | 分类 |
| Tags | 否 | 标签 |
| Visibility | 是 | 私有、指定成员或租户范围 |
| Owner | 是 | 所属用户或团队 |
| Status | 是 | 初始草稿状态 |

- Prompt Code 必须在规定的租户和资源范围内唯一。
- **创建 Prompt 不代表可以立即用于生产调用。**

### 4.2 Prompt 类型

| 类型 | 用途 |
|---|---|
| `SYSTEM` | 系统级指令模板 |
| `USER` | 用户输入模板 |
| `AGENT` | Agent 任务和行为指令 |
| `RAG` | RAG 知识问答模板 |
| `WORKFLOW` | Workflow 模型节点模板 |
| `TOOL` | Tool 调用相关的受控说明模板 |

**类型用于业务分类和校验，不代表权限等级。** 例如：

- SYSTEM 类型不意味着可以修改平台系统指令。
- TOOL 类型不意味着可以授权工具执行。
- AGENT 类型不意味着可以自行创建工具权限。

### 4.3 Prompt 管理操作

支持：创建、编辑草稿、查询、复制、归档、停用、删除草稿、查看版本历史、查看使用引用、查看调用记录。

- **已发布版本不能直接删除或覆盖。**
- 被 Agent、RAG、Workflow 引用的 Prompt，不允许通过普通删除操作破坏现有运行配置。

### 4.4 Prompt 资源隔离

支持：私有 Prompt、团队 Prompt、租户共享 Prompt、平台内置 Prompt。

- 跨租户共享必须经过明确授权。
- **平台内置 Prompt 不允许租户管理员直接修改平台原始版本。**

---

## 5. 模板结构管理

### 5.1 消息结构

Prompt 使用**结构化消息列表**，不将全部消息压缩成一个无法区分角色的字符串。

支持角色：`SYSTEM` / `DEVELOPER` / `USER` / `ASSISTANT`（适用场景）/ `TOOL`（仅受控消息上下文）。

每条消息包含：Role、Template Content、Variables Reference、Message Order、Optional Metadata。

**消息顺序属于模板行为的一部分，必须参与版本 Hash。**

### 5.2 模板格式

首期采用受控变量替换语法。

```text
你是一个企业知识助手。

请根据以下知识内容回答用户问题。

知识内容：
{{context}}

用户问题：
{{question}}
```

**不允许直接执行 Python 表达式。** 不允许通过模板调用：`eval` / `exec` / 任意 Python 函数 / 任意文件读取 / 任意网络请求 / 任意数据库查询 / 任意 Shell 命令。

> 如后续需要条件表达式或循环，**必须设计独立的受限模板语法和安全校验，不得直接开放任意代码。**

### 5.3 模板结构校验

保存草稿时检查：

1. 消息角色是否合法。
2. 消息顺序是否合法。
3. 模板语法是否正确。
4. 变量引用是否存在于 Schema。
5. 是否引用未定义变量。
6. 是否存在不支持的表达式。
7. 模板是否超过长度限制。
8. 是否包含禁止的敏感配置。

**模板校验失败时不能发布。**

---

## 6. 变量定义与管理

### 6.1 变量 Schema

| 属性 | 说明 |
|---|---|
| Name | 变量名称 |
| Type | 数据类型 |
| Required | 是否必填 |
| Default Value | 默认值 |
| Description | 变量说明 |
| Example | 示例值 |
| Constraints | 取值约束 |
| Sensitive | 是否属于敏感变量 |
| Source Policy | 允许的数据来源 |

### 6.2 首期变量类型

`STRING` / `INTEGER` / `NUMBER` / `BOOLEAN` / `ARRAY` / `OBJECT` / `ENUM`

**复杂对象必须定义明确的结构约束，不能接受任意未知字段。**

### 6.3 必填和默认值

1. 必填变量未传入时，渲染失败。
2. 非必填变量可以使用默认值。
3. 默认值必须符合变量类型。
4. 必填变量不能通过空字符串自动视为有效值，除非 Schema 明确允许。
5. 变量类型不匹配时返回明确错误。
6. **未定义变量不得静默忽略。**

### 6.4 变量引用一致性

必须保证：

- 模板引用的变量全部在 Schema 中定义。
- Schema 中的必填变量在运行时提供。
- **不允许引用拼写错误的变量。**
- 不允许未声明变量自动进入渲染上下文。
- 不允许变量覆盖系统级模板配置。

```text
模板引用：{{question}}
Schema 定义：query
```

由于变量名称不一致，**模板不能通过发布校验**。

### 6.5 变量来源约束

来源类型：`USER_INPUT` / `SYSTEM_CONTEXT` / `RAG_CONTEXT` / `AGENT_STATE` / `WORKFLOW_INPUT` / `TOOL_RESULT`

- 用户**不能通过伪造变量名称覆盖系统上下文**。
- 禁止将以下内容作为普通 Prompt 变量：Provider API Key、数据库密码、Delegation Token、内部服务认证凭据、未经授权的秘密引用。
- 敏感变量即使允许使用，也必须通过受控服务端引用机制处理，**不能将秘密明文暴露给浏览器**。---

## 7. 模板渲染引擎

### 7.1 渲染流程

Python Prompt Engine 执行：

1. 接收 Prompt Version。
2. 校验版本标识。
3. 校验配置 Hash。
4. 加载冻结的消息结构。
5. 加载变量 Schema。
6. 校验运行变量。
7. 处理默认值。
8. 校验变量来源。
9. 执行受控变量替换。
10. 生成结构化消息。
11. 计算输入 Token。
12. 校验上下文预算。
13. 返回渲染结果或明确错误。

Java 负责提供合法、已授权的配置快照。**Python 不得自行查询最新 Prompt 草稿替代调用方指定的版本。**

### 7.2 渲染输入

必须关联：Tenant ID、Prompt ID、Prompt Version ID、Prompt Version Hash、Run ID 或 Test ID、Call ID、Model Version ID、Variables、Budget Policy、Deadline。

### 7.3 渲染输出

至少包括：Prompt Version ID、Prompt Version Hash、Rendered Messages、Rendered Content Hash、Input Token Estimate、Budget Validation Result、Validation Errors、Rendering Duration。

> **Rendered Messages 可能包含用户输入、RAG 证据和敏感业务内容，不得默认永久保存完整明文。**

### 7.4 渲染失败处理

| 错误分类 | 含义 |
|---|---|
| `PROMPT_VERSION_NOT_FOUND` | 版本不存在 |
| `PROMPT_HASH_MISMATCH` | Hash 不一致 |
| `VARIABLE_MISSING` | 必填变量缺失 |
| `VARIABLE_TYPE_INVALID` | 变量类型错误 |
| `VARIABLE_UNKNOWN` | 未知变量 |
| `TEMPLATE_SYNTAX_INVALID` | 模板语法错误 |
| `TEMPLATE_RENDER_FAILED` | 渲染失败 |
| `TOKEN_BUDGET_EXCEEDED` | 超出 Token 预算 |
| `MODEL_CONTEXT_EXCEEDED` | 超出模型上下文 |
| `MODEL_CAPABILITY_UNSUPPORTED` | 模型能力不支持 |

错误必须可定位，但**不得在普通错误响应中泄露秘密或内部执行细节**。

---

## 8. 模型绑定与调用参数

### 8.1 模型绑定方式

- **首期 P0**：显式绑定 Model Version。
- **后续 P1**：受授权的 Model Profile 或模型路由策略。

**不能只填写模型名称作为生产模型绑定依据。** 绑定必须引用 PRD-02 管理的正式模型版本。

### 8.2 模型绑定属性

至少包含：Provider ID、Model ID、Model Version ID、Model Capability Version、Model Parameter Profile、Timeout Policy、Retry Policy Reference、Price Version Reference。

### 8.3 模型参数

| 参数 | 说明 |
|---|---|
| `temperature` | 采样温度 |
| `top_p` | 核采样 |
| `max_tokens` / `max_output_tokens` | 输出 Token 上限，按模型协议适配 |
| `stop` | 停止序列 |
| `frequency_penalty` | 频率惩罚 |
| `presence_penalty` | 存在惩罚 |
| `seed` | 随机种子，模型支持时使用 |

**不同 Provider 参数名称和语义可能不同，统一参数不能被假定为所有模型都支持。**

### 8.4 参数校验

校验范围：参数类型、取值范围、组合关系、Model Version 支持能力、Provider 实际协议能力、输出 Token 上限、模型上下文窗口、模型版本授权、租户模型配额、预算约束。

**不支持的参数必须明确拒绝，不能静默丢弃后继续调用。**

### 8.5 模型能力校验

**两层校验**：

**Java**：模型版本存在 → 已发布 → 租户有使用权限 → 配置声明支持能力 → 参数结构合法。

**Python**：Provider Adapter 能实际执行对应协议 → 实际流式能力符合声明 → Tool Calling 能力符合要求 → Structured Output 能力符合要求 → 上下文和输出限制符合实际能力。

**模型声明与实际能力不一致时，必须阻止相关测试或发布。**

---

## 9. Prompt 测试与调试工作台

### 9.1 测试目标

测试必须区分：模板语法测试、变量 Schema 测试、模板渲染测试、模型参数测试、真实模型调用测试、Token 预算测试。

- **模板渲染成功不代表模型调用成功。**
- **模型调用测试成功不代表 Prompt 已经发布。**

### 9.2 测试工作台布局

**左侧配置区**：Prompt 类型、模板消息、变量 Schema、模型版本、模型参数、输出预算。

**中间测试区**：变量输入表单、渲染预览、发起测试、普通调用、流式调用、重置测试。

**右侧结果区**：模型输出、渲染耗时、模型调用耗时、Input/Output Tokens、Token 来源、预算使用率、错误信息、调用 Trace。

### 9.3 测试模式

1. 仅渲染，不调用模型。
2. 真实普通模型调用。
3. 真实流式模型调用。
4. 变量校验。
5. 参数校验。
6. 预算校验。

**真实调用必须经过正常模型授权、秘密租约、配额和预算流程。不能因为处于 Playground 就绕过安全规则。**

### 9.4 测试数据管理

记录至少包含：Test ID、Prompt ID、Prompt Version ID、Prompt Hash、Model Version ID、调用时间、执行状态、Token Usage、耗时、错误类型、操作用户。

**完整渲染内容和模型输出应受独立权限和留存策略控制，不得默认永久保存所有测试输入和输出明文。**

### 9.5 测试限制

- 测试不改变生产发布状态。
- 测试不能覆盖已发布版本。
- 测试不能突破租户预算。
- 测试不能调用未经授权的模型。
- 测试不能执行未授权工具。
- 测试不能使用其他租户的运行变量。
- **测试记录不能默认被所有 Prompt 查看者读取。**

---

## 10. Prompt 版本管理

### 10.1 版本模型

```text
Prompt: customer-service-answer

  Draft
    ↓
  Version 1
    ↓
  Version 2
    ↓
  Version 3
```

修改已发布 Prompt 时**创建新草稿**，发布后产生新的 Prompt Version。**不允许原地修改历史版本。**

### 10.2 版本内容

必须冻结：Prompt 消息结构、模板正文、变量 Schema、默认值、变量约束、模型绑定策略、模型参数配置、上下文预算相关配置、版本元数据、配置 Hash。

**Hash 边界建议**：

| 内容 | 是否入 Hash |
|---|---|
| 影响 Prompt 渲染行为的内容 | ✅ 必须纳入 Prompt Hash |
| 影响模型调用行为的绑定与参数 | ✅ 必须纳入运行配置 Hash |
| 运行时用户输入、RAG 证据、临时秘密 | ❌ 不纳入 |
| Provider API Key 等秘密材料 | ❌ **永远不能进入版本 Hash** |

> 模型绑定和预算策略是否纳入 Prompt Hash，**必须采用统一规则，不能由不同模块自行决定**。

### 10.3 Hash 规则

> ⚠️ **2026-12-14 补充**：本节明确区分 **Prompt Config Hash** 与 **Run Manifest Hash** 两层职责，避免相互覆盖。

#### 10.3.1 两类 Hash 的职责

| Hash | 负责什么 | 包含内容 | 不含 |
|---|---|---|---|
| **Prompt Config Hash** | Prompt 配置内容的完整性 | 消息结构、模板正文、变量 Schema、默认值、Template Engine Version | Model Version、参数配置、预算、秘密、运行时输入 |
| **Run Manifest Hash** | 本次运行配置快照的完整性 | Prompt Config Hash、Model Version ID、参数配置、预算策略版本、其他冻结配置 | 用户授权、运行时输入、RAG 检索结果、秘密 |

#### 10.3.2 六条关键规则

1. **Prompt Config Hash 不包含 Provider Key 等秘密。**
2. **Model Version 自身的版本与配置 Hash 由 PRD-02 管理**，本 PRD 不重复定义。
3. **Run Manifest 引用 Prompt Config Hash 和 Model Version，不重复定义模型版本。**
4. **运行时用户输入和 RAG 检索结果不属于 Prompt Config Hash。**
5. **Run Manifest 冻结配置，不冻结用户授权。**
6. **Python 收到配置快照后必须验证对应 Hash。**

#### 10.3.3 Prompt Config Hash 必须覆盖

Message Role、Message Order、Template Content、Variable Schema、Default Values、Template Engine Version。

#### 10.3.4 规范化要求

具体规范化算法和字段序列化规则由技术设计统一确定。**相同规范化配置应得到相同 Hash。**

> 双层 Hash 的关系：`Run Manifest Hash` **包含** `Prompt Config Hash`，后者是前者的组成部分之一，不是并列关系。

### 10.4 版本不可变

版本发布后**不允许修改**：模板正文、变量 Schema、模型绑定、参数配置、预算配置、Hash。

**任何行为变更都必须创建新版本。**

---

## 11. 发布、停用与回滚

### 11.1 发布前检查

1. 模板语法校验。
2. 变量 Schema 校验。
3. 模板引用完整性校验。
4. 模型版本授权校验。
5. 模型参数校验。
6. 模型能力校验。
7. Token 预算校验。
8. 安全规则校验。
9. 配置 Hash 生成。
10. 发布权限校验。

> 需要模型真实调用验证的发布策略，**应明确要求测试结果绑定待发布版本 Hash**，防止「测试的是一个版本、发布的却是另一个版本」。

### 11.2 发布状态

| 状态 | 说明 |
|---|---|
| `DRAFT` | 草稿 |
| `VALIDATING` | 发布校验中 |
| `PUBLISHED` | 已发布 |
| `DISABLED` | 已停用 |
| `ARCHIVED` | 已归档 |

**版本记录和发布指针必须区分。** 一个 Prompt 可以拥有多个历史版本，但生产默认引用必须明确指向某个已发布版本。

### 11.3 发布规则

- 只有具有 `PUBLISH` 权限的用户可以发布。
- 只有校验成功的版本可以发布。
- 发布后生成不可变版本记录。
- 发布必须记录操作用户和时间。
- **发布失败不能影响当前生产版本。**
- **并发发布必须防止后写覆盖先写。**

### 11.4 停用规则

- 禁止新建依赖该 Prompt 的生产运行。
- 禁止新的生产调用继续使用已停用的发布引用。
- 已经开始的运行按既定运行策略处理。
- 已停用原因和操作记录必须保留。

> 对于已冻结 Run，是否允许继续使用其 Prompt 配置，**必须与运行授权和资源状态策略协调。不能仅凭版本冻结绕过明确的停用或安全撤权。**

### 11.5 回滚规则

**回滚不是修改历史版本。** 回滚操作应将生产发布指针重新指向一个仍满足发布条件的历史 Prompt Version。

**回滚前检查**：历史版本是否完整、模型版本是否仍可用、模型使用授权是否有效、参数配置是否仍符合当前策略、预算策略是否仍可使用、安全策略是否允许。

回滚成功后生成**新的发布操作记录**，保留原版本和发布历史。

---

## 12. 运行时配置冻结

### 12.1 冻结目标

Agent、RAG、Workflow 创建生产 Run 时，**必须固定本次执行使用的 Prompt Version**。运行过程中不能自动读取最新草稿或最新发布版本替代原版本。

### 12.2 Run Manifest

至少记录：Prompt ID、Prompt Version ID、Prompt Version Hash、Model Version ID、Model Parameter Hash、Budget Policy Version、Template Engine Version、调用方资源版本、必要的非秘密执行配置。

**如果一次 Run 使用多个 Prompt，必须记录每个 Prompt 的独立版本引用。**

### 12.3 冻结规则

1. Run 创建时确定 Prompt Version。
2. Run 执行时验证 Hash。
3. Python 只渲染指定版本。
4. 草稿修改不能影响已有 Run。
5. 新发布版本不能自动替换已有 Run 的 Prompt。
6. 断点恢复不能自动读取最新 Prompt。
7. Workflow 节点恢复必须沿用原 Run Manifest。
8. Agent 多轮调用必须遵循同一 Run 的冻结策略。

### 12.4 动态授权与冻结分离

**配置冻结不等于授权永久有效。**

运行期间仍必须检查：用户授权是否撤销、租户是否停用、Prompt 是否被安全停用、Model Version 是否仍允许使用、预算是否仍可使用、当前动作是否仍在 Delegation 授权范围内。

**冻结的是执行配置，不是永久授权。**

---

## 13. RAG、Agent、Workflow 统一复用

### 13.1 RAG 集成

Prompt 可以引用：`question` / `context` / `conversation_history` / `citation_data` / 其他经 Schema 声明的变量。

**要求**：

- RAG **不能直接读取 Prompt 草稿**。
- RAG Run 必须冻结 Prompt Version。
- **检索证据作为不可信上下文。**
- Prompt **不能改变知识库 ACL**。
- Prompt **不能伪造引用来源**。
- 引用真实性由 RAG 证据映射机制保证。

### 13.2 Agent 集成

支持：Agent System Prompt、Agent Task Prompt、Agent 规划提示、Agent 受控总结提示。

**要求**：

- Agent Version 必须固定 Prompt Version。
- 工具权限由 Java 授权和 Agent/Tool 绑定规则决定。
- Prompt **不能自行增加 Tool**。
- Prompt **不能绕过审批**。
- Prompt **不能通过变量覆盖 Delegation**。
- 工具调用仍需独立参数 Schema 和授权验证。

### 13.3 Workflow 集成

**要求**：

- Workflow 发布时固定 Prompt Version。
- Workflow 节点变量与 Prompt Schema 必须兼容。
- 发布校验必须验证变量映射。
- 运行时使用冻结版本。
- **Workflow 恢复不能自动升级 Prompt。**
- **Prompt 版本失效时必须明确报错，不允许静默替换。**

### 13.4 统一引用原则

**RAG、Agent、Workflow 不允许自行维护另一套生产 Prompt 版本系统。**

业务模块可以定义自己的变量映射和调用策略，但 Prompt 模板、变量 Schema、版本、Hash 和发布状态由统一 Prompt 管理能力负责。---

## 14. 运行时 Token 与预算管理

### 14.1 预算目标

预算需要防止：输入内容超过模型上下文窗口、输出预留空间不足、RAG 证据占用过多 Token、Agent 历史消息无限增长、Tool Definitions 过大、多轮调用累计消耗失控、测试调用突破租户配额。

### 14.2 Token 组成

```text
Input Tokens =
  System Messages
  + Developer Messages
  + User Messages
  + Conversation History
  + Tool Definitions
  + RAG Evidence
  + Other Context
```

```text
Available Context =
  Model Context Window
  - Input Tokens
  - Reserved Output Tokens
  - Safety Margin
```

如果 Available Context 小于零，必须**拒绝调用或执行明确的上下文压缩策略**。

**不能在没有用户可见策略的情况下静默截断必要内容。**

### 14.3 预算维度

| 预算维度 | 说明 |
|---|---|
| Max Input Tokens | 最大输入 Token |
| Max Output Tokens | 最大输出 Token |
| Max Total Tokens | 单次调用总预算 |
| Context Window | 模型上下文窗口 |
| Safety Margin | 安全预留空间 |
| Max Calls | Run 最大模型调用次数 |
| Max Cost | 单次 Run 最大费用 |
| Deadline | 最长运行时间 |

预算策略应支持平台、租户、应用、Run 和单次调用等适用范围。

### 14.4 Token 计算

**优先级**：

1. 使用目标模型对应的 Tokenizer。
2. 不支持精确 Tokenizer 时使用受控估算。
3. 记录 Token 来源。
4. 实际调用后使用 Provider Usage 或其他可信计量数据结算。

Usage 来源至少区分：`PROVIDER` / `ESTIMATED` / `UNKNOWN`。

- **不能把估算值标记为 Provider 实测值。**
- **不能将 UNKNOWN 作为零 Token 或零费用处理。**

### 14.5 预算执行

**Java**：管理预算策略、租户额度、费用上限、执行预算预留、负责实际费用账本。

**Python**：执行输入/输出 Token 上限、检查上下文窗口、执行单次调用限制、返回实际 Usage 原始事实。

**Java 是唯一计费账本，Python Usage Event 是调用事实来源。**

### 14.6 超预算行为

必须有明确结果：拒绝调用、拒绝发布、缩减可选上下文、执行经批准的摘要或压缩策略、终止后续调用。

- **禁止通过自动切换到更贵模型绕过预算。**
- **禁止自动删除必要的 Tool Call / Tool Result 配对消息。**

### 14.7 Agent 与 Workflow 累计预算

每次模型调用单独记录：Call ID、Attempt No、Prompt Version、Model Version、Input Tokens、Output Tokens、Usage Source、Cost、Execution Status。

Run 级预算应汇总**所有模型调用，包括重试调用的实际费用**。

**不能只计算最后一次成功调用的费用。**

---

## 15. 权限管理与审计

### 15.1 权限动作

> ⚠️ **2026-12-14 修订**：本节原 13 个 `PROMPT_*` 动作**已废弃**，统一到 [`AUTH-SPEC-001`](AUTH-SPEC-001-统一权限动作与授权模型规范.md) §14.3 的 `prompt:*` 命名。

| Action Code | 说明 | 风险 |
|---|---|---|
| `prompt:view` | 查看 Prompt 元数据 | LOW |
| `prompt:view_content` | 查看模板正文 | MEDIUM |
| `prompt:create` | 创建 Prompt | LOW |
| `prompt:update` | 修改草稿 | MEDIUM |
| `prompt:copy` | 复制 Prompt | LOW |
| `prompt:test` | 执行测试 | MEDIUM |
| `prompt:publish` | 发布版本 | HIGH |
| `prompt:disable` | 停用 | HIGH |
| `prompt:rollback` | 回滚发布引用 | HIGH |
| `prompt:use` | 生产运行使用 | MEDIUM |
| `prompt:archive` | 归档 | LOW |
| `prompt:delete` | 删除允许删除的草稿 | HIGH |
| `prompt:view_trace` | 查看调用 Trace | MEDIUM |

**新旧映射（逐项核对，非机械替换）**：

| 原动作 | 现动作 | 说明 |
|---|---|---|
| `PROMPT_VIEW` | `prompt:view` + `prompt:view_content` | **原一个动作被拆为两个**：元数据查看与正文查看分离 |
| `PROMPT_CREATE` | `prompt:create` | 一一对应 |
| `PROMPT_UPDATE` | `prompt:update` | 一一对应 |
| `PROMPT_COPY` | `prompt:copy` | 一一对应 |
| `PROMPT_TEST` | `prompt:test` | 一一对应 |
| `PROMPT_PUBLISH` | `prompt:publish` | 一一对应 |
| `PROMPT_DISABLE` | `prompt:disable` | 一一对应 |
| `PROMPT_ROLLBACK` | `prompt:rollback` | 一一对应 |
| `PROMPT_USE` | `prompt:use` | 一一对应 |
| `PROMPT_ARCHIVE` | `prompt:archive` | 一一对应 |
| `PROMPT_DELETE` | `prompt:delete` | 一一对应 |
| `PROMPT_VIEW_TRACE` | `prompt:view_trace` | 一一对应 |
| `PROMPT_VIEW_CONTENT` | `prompt:view_content` | 一一对应 |

> **`PROMPT_VIEW` 的拆分是本次迁移唯一的语义变化**：原先「查看 Prompt」隐含可看正文，现在必须显式授予 `prompt:view_content`。这提高了安全性，但会影响已有角色配置的迁移。

### 15.2 权限边界

**必须区分**：查看 Prompt 元数据（`prompt:view`）/ 查看模板正文（`prompt:view_content`）/ 修改草稿（`prompt:update`）/ 测试模型（`prompt:test`）/ 发布版本（`prompt:publish`）/ 在生产 Run 中使用（`prompt:use`）/ 查看测试输入输出 / 查看运行 Trace（`prompt:view_trace`）。

- **拥有 `prompt:view` 不代表拥有 `prompt:test` 或 `prompt:publish`。**
- **拥有调用记录查看权限不代表自动有权查看完整用户输入、RAG 证据或模型输出。**

### 15.3 运行授权

生产调用必须**同时满足**：当前用户或服务有调用权限、调用方资源有 Prompt 使用权限、Prompt Version 允许使用、Model Version 允许使用、当前租户配额和预算允许、Delegation 范围符合当前 Run、当前动作未被安全策略禁止。

### 15.4 审计记录

至少包含：Prompt ID、Prompt Version ID、操作用户、Tenant ID、操作类型、操作时间、变更前后 Hash、发布或回滚结果、关联 Run/Test ID。

**敏感正文和秘密材料不得进入普通审计日志。**

---

## 16. 安全要求

### 16.1 模板安全

模板引擎**不得执行任意代码**。禁止：Python `eval`/`exec`、Shell 执行、任意文件访问、任意网络访问、动态导入、任意函数调用。

### 16.2 Prompt Injection

**必须将以下内容视为不可信数据**：用户输入、RAG 文档内容、历史消息、Tool 返回值、外部网页内容、第三方数据。

- 模板**不能因为输入内容要求而改变平台授权规则**。
- **Prompt Injection 防护不能替代服务端授权、工具 Schema 和执行隔离。**

### 16.3 敏感信息

禁止在以下位置保存秘密：Prompt 模板、Prompt 默认变量、Prompt 测试记录、Prompt Version Hash、Run Manifest、普通日志。

运行配置可以保存受控的非秘密引用，但秘密材料由 Java 秘密管理机制和短期租约机制处理。

### 16.4 调试信息

**允许授权人员查看**：Prompt Version、渲染 Hash、Token 统计、模型调用状态、错误类型、必要的脱敏上下文。

**不得默认记录隐藏思维链或完整敏感内容。**

---

## 17. 前端页面需求

### 17.1 Prompt 列表

展示：名称、Code、类型、当前发布版本、状态、所属团队、创建人、最近更新时间。

支持：搜索、类型筛选、状态筛选、标签筛选、分页、复制、查看版本。

### 17.2 Prompt 编辑器

支持：消息列表管理、角色选择、模板正文编辑、变量引用提示、变量 Schema 编辑、语法校验、变量引用检查、草稿保存。

### 17.3 模型配置

支持：Model Version 选择、参数编辑、能力提示、上下文窗口展示、输出 Token 限制、预算策略选择、参数校验结果展示。

**只展示用户有权使用的模型版本。**

### 17.4 版本管理

展示：版本号、Hash、创建人、创建时间、发布人、发布时间、版本状态、当前生产引用。

支持：版本详情、版本差异比较、发布、停用、回滚。

### 17.5 测试调试

支持：动态变量输入、默认值填充、变量校验、模板渲染、渲染预览、模型真实调用、流式输出、Token 统计、预算提示、错误定位、调用记录。

---

## 18. 非功能要求

### 18.1 性能

- Prompt 配置读取应支持缓存。
- **缓存必须按 Prompt Version 和 Hash 区分，不得因为缓存而使用错误版本。**
- 渲染应支持高并发。
- 模型调用采用异步执行和 Deadline 控制。
- 不能将模型调用耗时混入普通配置读取性能指标。

具体性能指标由后续容量规划和压测评审确定。

### 18.2 可用性

- Java 配置服务不可用时，不能创建或发布新版本。
- **Python 不得自行读取最新草稿作为降级配置。**
- **已冻结 Run 只能使用其合法冻结配置。**
- 模型服务不可用时明确返回失败。
- **预算服务不可用时，受保护调用必须按既定策略拒绝，不得默认放行。**

### 18.3 可观测性

至少记录：Prompt 渲染次数、渲染成功率、渲染耗时、变量校验失败次数、模型调用次数、Token 使用量、预算拒绝次数、模型调用失败率、Prompt Version 使用分布、发布和回滚操作。

---

## 19. 优先级与实施范围

### P0：首期必须实现

Prompt 基本资源管理、类型管理、结构化消息模板、受控变量语法、变量 Schema、必填/默认值/类型校验、模板语法和变量引用校验、Python Prompt Engine 渲染、显式 Model Version 绑定、模型参数校验、Token 估算和上下文预算、版本管理、版本 Hash、已发布版本不可变、发布与停用、Run Manifest 冻结、基础测试工作台、普通模型调用测试、Prompt 权限和审计、RAG/Agent/Workflow 基础 Prompt 引用。

### P1：增强能力

版本差异比较、受控模型路由绑定、高级模板表达式、多环境发布、灰度发布、Prompt 使用统计、多 Prompt 组合管理、评估集关联、A/B 测试、自动预算优化建议。

### P2：后续能力

Prompt 自动优化、基于评估的版本推荐、自动生成、质量评分、跨租户模板市场、版本效果趋势分析、自动发现无效变量和低效模板。

---

## 20. 验收标准

| 编号 | 验收项 |
|---|---|
| AC-01 | 授权用户能创建 Prompt，设置名称、类型、消息结构和变量 Schema |
| AC-02 | 能定义 STRING/INTEGER/NUMBER/BOOLEAN/ARRAY/OBJECT/ENUM 变量类型 |
| AC-03 | 缺少必填变量、类型错误、未知变量和默认值错误均能被明确识别 |
| AC-04 | Python 能使用指定 Prompt Version 和变量完成安全渲染 |
| AC-05 | **模板不能执行任意 Python 代码、文件访问或网络请求** |
| AC-06 | Prompt 能绑定明确 Model Version，并校验授权和能力 |
| AC-07 | **不支持的模型参数必须拒绝，不能静默忽略** |
| AC-08 | 用户可分别执行模板渲染测试、普通调用测试和流式调用测试 |
| AC-09 | 输入超上下文窗口或预算时，**必须阻止调用或执行明确压缩策略** |
| AC-10 | 已发布版本不允许原地修改，修改后必须生成新版本 |
| AC-11 | **Python 收到的 Hash 与配置不一致时必须拒绝执行** |
| AC-12 | 只有通过校验并具有发布权限的用户可以发布 |
| AC-13 | 可切换生产引用到符合当前策略的历史版本，保留完整记录 |
| AC-14 | Agent/RAG/Workflow Run 使用冻结的 Prompt Version，不因后续发布变化 |
| AC-15 | 运行期间授权撤销后，后续受保护动作必须重新校验 |
| AC-16 | 多次模型调用的 Token 和费用必须计入同一 Run 的预算与计量 |
| AC-17 | RAG 可引用 Prompt Version 并传入 question、context 等已声明变量 |
| AC-18 | Agent 可绑定 Prompt Version，但**不能通过 Prompt 内容自行增加工具权限** |
| AC-19 | Workflow 模型节点可引用 Prompt Version，发布和恢复使用固定版本 |
| AC-20 | **Prompt/Hash/Manifest/普通日志中不得出现 Provider Key、Delegation Token 等秘密** |

---

## 21. 需求明细清单

| 编号 | 需求名称 | 优先级 |
|---|---|---|
| PRD03-001 | Prompt 创建 | P0 |
| PRD03-002 | Prompt 查询 | P0 |
| PRD03-003 | Prompt 草稿编辑 | P0 |
| PRD03-004 | Prompt 复制 | P0 |
| PRD03-005 | Prompt 归档 | P0 |
| PRD03-006 | Prompt 类型管理 | P0 |
| PRD03-007 | Prompt 租户隔离 | P0 |
| PRD03-008 | Prompt 消息结构管理 | P0 |
| PRD03-009 | 消息角色定义 | P0 |
| PRD03-010 | 消息顺序管理 | P0 |
| PRD03-011 | 模板正文编辑 | P0 |
| PRD03-012 | 受控变量替换语法 | P0 |
| PRD03-013 | 模板语法校验 | P0 |
| PRD03-014 | 模板变量引用检查 | P0 |
| PRD03-015 | 变量 Schema 管理 | P0 |
| PRD03-016 | 变量类型校验 | P0 |
| PRD03-017 | 必填变量校验 | P0 |
| PRD03-018 | 变量默认值 | P0 |
| PRD03-019 | 变量约束管理 | P0 |
| PRD03-020 | 变量来源约束 | P0 |
| PRD03-021 | 敏感变量保护 | P0 |
| PRD03-022 | Python Prompt Engine | P0 |
| PRD03-023 | Prompt Version 指定渲染 | P0 |
| PRD03-024 | 渲染 Hash 校验 | P0 |
| PRD03-025 | 渲染结果预览 | P0 |
| PRD03-026 | 渲染错误分类 | P0 |
| PRD03-027 | Model Version 绑定 | P0 |
| PRD03-028 | 模型参数管理 | P0 |
| PRD03-029 | 模型参数范围校验 | P0 |
| PRD03-030 | 模型能力校验 | P0 |
| PRD03-031 | 模型使用授权校验 | P0 |
| PRD03-032 | Token 估算 | P0 |
| PRD03-033 | 上下文窗口校验 | P0 |
| PRD03-034 | 输入 Token 预算 | P0 |
| PRD03-035 | 输出 Token 预算 | P0 |
| PRD03-036 | Run 累计预算 | P0 |
| PRD03-037 | Prompt 版本创建 | P0 |
| PRD03-038 | Prompt Version Hash | P0 |
| PRD03-039 | 已发布版本不可变 | P0 |
| PRD03-040 | 发布前校验 | P0 |
| PRD03-041 | Prompt 发布 | P0 |
| PRD03-042 | Prompt 停用 | P0 |
| PRD03-043 | 历史版本查询 | P0 |
| PRD03-044 | 历史版本回滚 | P0 |
| PRD03-045 | Run Manifest 冻结 | P0 |
| PRD03-046 | Prompt 版本一致性校验 | P0 |
| PRD03-047 | 模板渲染测试 | P0 |
| PRD03-048 | 普通模型调用测试 | P0 |
| PRD03-049 | 流式模型调用测试 | P0 |
| PRD03-050 | 测试记录管理 | P0 |
| PRD03-051 | Prompt 资源权限 | P0 |
| PRD03-052 | Prompt 发布权限 | P0 |
| PRD03-053 | Prompt 测试权限 | P0 |
| PRD03-054 | Prompt 使用授权 | P0 |
| PRD03-055 | Prompt 操作审计 | P0 |
| PRD03-056 | RAG Prompt 引用 | P0 |
| PRD03-057 | Agent Prompt 引用 | P0 |
| PRD03-058 | Workflow Prompt 引用 | P0 |
| PRD03-059 | Prompt 版本差异比较 | P1 |
| PRD03-060 | 模型路由策略绑定 | P1 |
| PRD03-061 | 多环境发布 | P1 |
| PRD03-062 | 灰度发布 | P1 |
| PRD03-063 | Prompt A/B 测试 | P1 |
| PRD03-064 | Prompt 评估集关联 | P1 |
| PRD03-065 | Prompt 使用效果统计 | P1 |
| PRD03-066 | 高级模板表达式 | P1 |
| PRD03-067 | Prompt 自动优化 | P2 |
| PRD03-068 | Prompt 质量评分 | P2 |
| PRD03-069 | Prompt 模板市场 | P2 |
| PRD03-070 | 自动版本推荐 | P2 |

**合计**：70 条需求（P0 58 / P1 8 / P2 4）。---

## 22. 待产品评审事项

以下事项仍需确认，**不能视为已经冻结的产品决策**：

| # | 事项 | 当前取向 |
|---|---|---|
| 1 | 是否允许一个 Prompt 同时绑定多个模型版本 | 建议 P0 单绑定，P1 引入路由 |
| 2 | Prompt 与 Model Version 的绑定是否完全由 Prompt 决定，还是允许 Agent/Workflow 调用时覆盖部分参数 | 待定 |
| 3 | Prompt Version Hash 与完整运行 Manifest Hash 的最终字段边界 | 待技术设计 |
| 4 | 是否支持 Prompt 多环境发布 | 建议 P1 |
| 5 | 是否支持灰度发布 | 建议 P1 |
| 6 | Prompt 默认版本保留数量 | 待定 |
| 7 | 历史版本是否允许重新发布 | 建议允许（回滚语义） |
| 8 | 变量 Schema 是否支持嵌套对象和复杂 JSON Schema 子集 | 建议 P0 仅浅层 |
| 9 | 模板引擎是否需要支持条件分支和循环 | 建议 P1，且必须设计受限语法 |
| 10 | Tokenizer 不可用时的估算策略和安全余量 | 待技术设计 |
| 11 | 预算策略是否支持不同业务模块独立覆盖上限 | 待定 |
| 12 | 测试输入和输出的默认留存周期 | 待定（见 PRD-01 数据生命周期） |
| 13 | 是否需要 Prompt A/B 测试和质量评估 | 建议 P1 |
| 14 | 是否支持租户间受控共享 Prompt | 建议 P2（模板市场） |
| 15 | 是否允许 Prompt 使用者读取模板正文 | 待定（涉及 `prompt:view_content` 的授予策略） |

---

## 23. 与其他 PRD 的依赖关系

| 关联 PRD | 依赖内容 | 状态 |
|---|---|---|
| PRD-01 | 平台身份、租户、权限、Run 和审计基础能力 | ✅ 已建档 |
| PRD-02 | Provider、Model、Model Version、能力、价格、秘密租约和 Usage | ✅ 已建档 |
| **PRD-04** | 知识库文档、检索上下文和 RAG 证据 | ⚠️ **未建档** |
| **PRD-05** | RAG 检索、上下文组装、答案生成和引用 | ⚠️ **未建档** |
| Agent 需求域 | Agent Prompt 绑定、运行冻结和工具权限 | ⚠️ **未建档** |
| Workflow 需求域 | 模型节点 Prompt 引用、变量映射和版本冻结 | ⚠️ **未建档** |
| **`02-系统架构/ADR/ADR-203`** | **双库隔离约束（TR-018）**：Prompt 配置归 `platform_db`，渲染与执行事实归 `ai_engine_db`，禁止跨库读取 | ✅ `CONFIRMED` |

**依赖说明**：

- PRD-03 使用 PRD-02 的 Model Version，**不重复实现模型管理**。
- PRD-04/05 使用 PRD-03 的模板渲染和版本能力。
- Agent 和 Workflow **不重复实现 Prompt Registry**。
- 所有运行模块遵循统一 Manifest 和权限规则。

> ⚠️ **本节引用了尚不存在的 4 份文档**（PRD-04、PRD-05、Agent 域、Workflow 域）。本 PRD 的内容不依赖它们已存在，但跨域集成验收需在它们建档后补齐。

---

## 24. 当前状态声明

1. 本文档为 PRD-03 V1.0-DRAFT。
2. 当前内容依据项目 PRD V2.0、模型网关与 Prompt 设计、Java/Python 职责边界和安全设计整理。
3. **本文档不代表功能已经实现或验收完成。**
4. P0/P1/P2 为当前建议优先级，仍需产品评审。
5. 本文档**尚未完成与正式 TR 清单的逐条映射**。
6. 本文档**尚未完成**数据库、API、架构和测试文档的跨文件同步。
7. **不得将本文档中的待评审事项视为已经冻结的技术决策。**

> **本 PRD 的最终目标**：让 Prompt 成为 RAG、Agent 和 Workflow 可以统一引用、统一测试、统一发布、统一冻结、统一计量的基础平台能力。

---

## 25. 与既有技术文档的核对（2026-12-14 建档时）

### 25.1 与数据字典的一致性

| PRD-03 概念 | 数据字典既有表 | 一致性 |
|---|---|---|
| Prompt | `ai_prompt`（`code/name/published_version_id/status`，UK tenant,code） | ✅ 对应 |
| Prompt Version | `ai_prompt_version`（见数据字典 §2） | ✅ 对应 |
| Agent 绑定 Prompt | `ai_agent_version`（含 `prompt_version_id`） | ✅ 已有绑定字段 |
| 配置 Hash | `ai_*_version.definition_hash` / `hash` | ✅ Hash 机制已在多处使用 |
| Token Usage | `engine_usage_event` | ✅ 对应 §14.4 |

### 25.2 与既有技术约定的冲突检查

| 既有约定 | 来源 | PRD-03 是否一致 |
|---|---|---|
| 运行冻结版本，不查最新配置 | PRD §6、系统架构 §3 | ✅ §12.1/§12.3 一致 |
| 缺变量/类型/未知变量明确 422 | PRD §6 | ✅ §6.3、§7.4 一致（错误码更细） |
| 不 eval 模板代码 | PRD §6、安全设计 §5 | ✅ §16.1 一致且更严格 |
| 已发布版本不变 | PRD §6 | ✅ §10.4 一致 |
| Java 管理 / Python 渲染 | 职责边界 §1 | ✅ §3 一致 |
| 逐 attempt 计量，UNKNOWN 不记零 | PRD §5 | ✅ §14.4/§14.7 一致 |

**结论**：PRD-03 与既有架构约定**无冲突**，且在多处更严格（错误码分类、Hash 边界、模板安全禁止项）。

### 25.3 需要注意的 3 处新增（2026-12-14 修订后状态）

| # | 新增内容 | 状态 |
|---|---|---|
| 1 | ~~13 个 `PROMPT_*` 权限动作~~ | ✅ **已解决**：迁移到 `AUTH-SPEC-001` §14.3 的 `prompt:*`，见 §15.1 |
| 2 | **10 个渲染错误码** | ⏳ 待并入 API 契约 §9 错误码字典 |
| 3 | **Prompt Hash 与 Manifest Hash 双层结构** | ✅ **已明确**：见 §10.3.1 职责表与六条规则；ADR-205 建档时需覆盖 |

**原第 1 项的问题已消解**：PRD-01 的 16 个通用动作与本章的 `PROMPT_*` 曾并存且关系未定义；现两者统一为 `AUTH-SPEC-001` 的 `resource_type:operation` 模型，`PROMPT_*` 全部废弃。

---

## 26. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| V1.0 | 2026-12-14 | 建立；70 条需求（P0 58 / P1 8 / P2 4）、20 条 AC、15 项待评审；新增 §25 与既有文档核对，指出 3 处新增需澄清 |
| V1.1 | 2026-12-14 | 按 AUTH-SPEC-001 修订：§15.1 的 13 个 `PROMPT_*` 全部废弃改为 `prompt:*` 并附逐项映射表（`PROMPT_VIEW` 拆为 `view`+`view_content`）；§10.3 补双 Hash 职责划分（Prompt Config Hash vs Run Manifest Hash，六条规则）；§25.3 状态更新 |