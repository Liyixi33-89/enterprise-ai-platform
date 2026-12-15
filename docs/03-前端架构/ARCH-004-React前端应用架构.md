# ARCH-004：React 前端应用架构设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-004** |
| 文档版本 | **V2.2-DRAFT** |
| 所属阶段 | **第二阶段：系统架构设计** |
| 架构基线 | V2.0-DUAL |
| 技术方向 | **React + TypeScript** |
| 后端依赖 | Java Platform（唯一公网入口） |
| AI 执行后端 | Python AI Engine（由 Java 间接协调） |
| 文档状态 | 待架构评审 |
| 建立日期 | 2026-12-14 |
| 前置文档 | ARCH-001、ARCH-002、ARCH-003、**ARCH-005** |
| 关联文档 | PRD-01～PRD-17 |
| 前身 | V2.0 版本文档（约 4.1KB / 48 行），按 `文档索引` #9 计划升级并改名至此 |

> ### 三端交互边界（本篇的核心）
>
> **React 只调用 Java 公共 API，不直接访问 Python 内部执行接口；Java 是唯一身份与权限权威。**
>
> 以下五条来自 `ARCH-005` §10.3 的**硬约束**（不是建议）：
> 1. 前端**不直接订阅 MQ 主题**
> 2. 前端**不经由 MQ 感知运行状态**，只通过 Java SSE / 查询 API
> 3. 前端**不持有 MQ 凭据**，也不感知 Topic 名
> 4. 事件续传由 **Java 代理**，前端只见 `eventSeq`/`Last-Event-ID`，不见 `aggregateVersion` 等内部字段
> 5. 前端**不得直接访问** `/internal/v1/**`

> ### ⚠️ 一处需按既有决定修正（用户稿 vs 已冻结选型）
>
> 用户稿 §3.2 把 **UI 组件库**列为「待确认技术决策」（`FE-DEC-001`）。
> 但 `02-系统架构/技术选型.md` L7 **已冻结为 AntD**，L8 已冻结 **ReactFlow / Monaco / ECharts / react-markdown**。
> **本文按既有选型执行**，见 §24.1。

---

## 1. 文档目标

### 1.1 设计目标

定义平台的 **React 前端应用架构**：工程结构、应用模块、状态管理、API 通信、身份认证、权限展示、实时事件、工作流编辑器、安全和测试规范。

**前端承担**：平台管理、AI 应用交互、可视化调试。

**前端不承担**：后端业务权威职责、不直接访问 Python 内部 API、不负责执行权限最终判定、不负责 AI 执行状态的最终裁决。

### 1.2 核心架构原则（10 条）

1. **React 是用户交互层，不是业务规则权威层。**
2. **Java Platform 是唯一身份、租户、权限和业务治理权威。**
3. Python AI Engine 是 AI 执行中心。
4. **浏览器只调用 Java Public API。**
5. **前端权限控制仅用于界面体验，不构成安全边界。**
6. 服务端数据和客户端临时状态必须分离。
7. **发布版本不可变，草稿和已发布版本必须区分。**
8. 所有敏感操作必须由后端验证并授权。
9. **前端不能自行批准高风险 Tool。**
10. **前端不能自行决定 Document、KB 或 Generation 的访问权限。**

### 1.3 非目标

不负责：Java 领域模型设计 / Python 内部执行实现 / 模型推理与向量检索实现 / 数据库表结构与 DDL / Tool 执行权限最终判断 / 高风险审批业务实现 / Usage 账本计算 / 对象存储底层实现 / 后端 API 完整字段定义。

---

## 2. 总体架构

### 2.1 系统架构

```text
用户 → Browser
        │
        ▼
┌──────────────────────── React Frontend ────────────────────────┐
│ Application Shell                                              │
│ ├── Platform Admin（管理工作台）                                │
│ ├── AI Workspace（应用工作区）                                  │
│ ├── Agent Playground（调试工作区）                              │
│ └── Workflow Editor（可视化编排）                               │
│                                                                │
│ API Client ◄── TanStack Query（服务端状态）                     │
│            ◄── Zustand（本地 UI 状态）                          │
│ SSE Client（仅连 Java）                                         │
└────────────────────────────┬───────────────────────────────────┘
                             │ 仅 Java Public API
                             ▼
                ┌────────────────────────┐
                │  Java Platform         │
                │  Identity / Authz      │
                │  Config / Governance   │
                │  Task / Run 管理        │
                └───────────┬────────────┘
                            │ API / MQ（前端不可见）
                            ▼
                ┌────────────────────────┐
                │  Python AI Engine      │
                │  Runtime / RAG / Agent │
                │  Model Gateway         │
                └────────────────────────┘
```

### 2.2 前后端职责

| 功能 | React | Java Platform | Python AI Engine |
|---|---|---|---|
| 用户登录 | 登录交互 | **身份认证** | 不负责 |
| 用户管理 | 管理界面 | **唯一管理权威** | 不负责 |
| 租户管理 | 管理界面 | **唯一管理权威** | 执行时验证上下文 |
| RBAC | **权限展示** | **唯一授权权威** | 验证 Delegation |
| Provider 配置 | 配置界面 | 配置管理 | Provider Adapter 执行 |
| Prompt 管理 | 编辑和发布界面 | **版本管理** | 按指定版本执行 |
| KB 管理 | 管理界面 | 元数据和 ACL 管理 | 索引和检索执行 |
| Document 上传 | 上传交互 | 上传授权和生命周期 | 解析和索引 |
| Agent 管理 | 定义编辑 | 版本和发布治理 | Agent 执行 |
| Tool 管理 | 配置和展示 | **权限策略和审批** | Tool 执行 |
| Workflow | 可视化编辑 | 发布治理 | 流程执行 |
| Conversation | 对话界面 | 元数据和权限治理 | 上下文和执行 |
| Run 管理 | 状态展示 | **创建、取消授权、状态投影** | 执行事实 |
| Usage | 展示和查询 | **唯一账本** | 原始 Usage Fact |
| Audit | 查询展示 | 审计权威 | 提供执行相关事实 |

### 2.3 禁止的调用方式

```text
❌ Browser → Python AI Engine Internal API
❌ React   → ai_engine_db
❌ React   → platform_db
❌ React   → Redis
❌ React   → MQ（任何主题）
❌ React   → Model Provider
```

```text
✅ Browser → React → Java Public API → Java Platform → Python AI Engine
```

> **浏览器不能保存 Python 内网 API 地址，也不能直接调用 Python 内部执行端点。**

---

## 3. 技术选型 ✅ **按既有冻结选型**

### 3.1 核心技术栈

| 技术 | 选型 | 职责 | 状态 |
|---|---|---|---|
| UI 框架 | **React 19** | 用户界面 | ✅ 已选 |
| 语言 | **TypeScript（strict）** | 类型安全 | ✅ 已选 |
| 构建 | **Vite** | 本地开发和构建 | ✅ 已选 |
| 路由 | **React Router** | 页面路由 | ✅ 已选 |
| 服务端状态 | **TanStack Query** | API 数据管理 | ✅ 已选 |
| 本地状态 | **Zustand** | UI 临时状态 | ✅ 已选 |
| HTTP | Fetch 封装或 Axios | HTTP 通信 | ⚠️ `FE-DEC-002` |
| 表单 | **React Hook Form** | 表单状态 | ✅ 已选 |
| Schema 校验 | **Zod** | 前端数据校验 | ✅ 已选 |
| 国际化 | **i18next** | 多语言 | ✅ 已选 |
| 单元测试 | **Vitest** | 单元测试 | ✅ 已选 |
| 组件测试 | **React Testing Library** | 组件行为 | ✅ 已选 |
| E2E | **Playwright** | 端到端 | ✅ 已选 |

> 具体依赖版本应在工程初始化时统一锁定，通过依赖升级流程管理。**不得凭记忆填写版本号**（`版本基线.md` 为真源）。

### 3.2 组件库与可视化 ✅ **已冻结**

**`技术选型.md` L7-8 已明确**：

| 领域 | 冻结选型 |
|---|---|
| **基础组件库** | **Ant Design（AntD）** |
| **可视化编排** | **ReactFlow** |
| **代码/JSON 编辑** | **Monaco** |
| **图表统计** | **ECharts** |
| **Markdown 渲染** | **react-markdown** |

> ⚠️ **不得在不同业务模块中随意引入多个完整组件库。**
>
> `技术选型.md` L8 补充约束：「编排/编辑/图表**按页面加载**，本地 worker/CSP；**依赖存在不等于页面完成**」。

### 3.3 TypeScript 规范

```json
{
  "compilerOptions": {
    "strict": true,
    "noImplicitAny": true,
    "strictNullChecks": true,
    "noUncheckedIndexedAccess": true,
    "noFallthroughCasesInSwitch": true,
    "noImplicitReturns": true,
    "useUnknownInCatchVariables": true
  }
}
```

**规范**：

- **禁止滥用 `any`。**
- API 响应必须有明确类型。
- 错误响应必须统一建模。
- **不允许通过类型断言绕过必要的校验。**
- **外部输入必须经过运行时校验。**
- **不允许前端 DTO 与 Java API 契约长期独立维护。**

---

## 4. 前端工程结构

### 4.1 目录结构（Feature-based）

```text
frontend/
├── public/
├── src/
│   ├── app/               # App.tsx / router / providers / layouts / bootstrap
│   ├── api/               # client / generated / errors / pagination / upload / download
│   ├── auth/              # auth-context / session / permissions / tenant-context
│   ├── features/          # dashboard tenants users organizations roles
│   │                      # providers models prompts knowledge-bases documents
│   │                      # agents tools workflows conversations executions
│   │                      # evaluations usage audit operations
│   ├── workspace/         # chat / rag / agent / history
│   ├── playground/        # model / prompt / retrieval / agent / tool / workflow
│   ├── components/        # ui / data-display / forms / feedback / access-control
│   ├── stores/ hooks/ schemas/ types/ utils/ styles/ i18n/
│   └── main.tsx
├── tests/{integration, e2e}/
├── package.json / tsconfig.json / vite.config.ts
```

> ⚠️ 目标结构为 `frontend/admin`、`frontend/workspace`、`frontend/packages`（见 `模块划分.md`）。
> **当前可保留单 SPA 两 Layout 渐进迁移**（`模块划分.md` L47：M0.2 冻结打包分离方式，**不以拆目录代替功能交付**）。

### 4.2 模块依赖规范

```text
app
 ↓
features / workspace / playground
 ↓
components / hooks / api
 ↓
shared utilities
```

**要求**：

1. **Feature 不允许直接访问其他 Feature 的内部实现。**
2. 跨模块复用通过公开导出接口。
3. API Client 统一管理。
4. **页面不能直接拼接 API URL。**
5. **页面不能自行实现重复的鉴权逻辑。**
6. **通用组件不能依赖具体业务模块。**
7. **不因为模块数量较多就直接采用微前端。**

### 4.3 微前端策略

**当前采用单一 React 应用，暂不引入微前端。**

理由：业务模块间存在大量共享身份/租户/权限上下文；单一应用更易统一设计系统和 API 契约；微前端会增加构建/部署/路由/跨应用状态成本。

> **只有在组织独立交付、独立部署和独立团队边界明确后，才重新评估。**

---

## 5. 应用信息架构

### 5.1 三大应用区域

**平台管理工作台** / **AI 应用工作区** / **Playground 调试工作区**

### 5.2 平台管理工作台

| 模块 | 页面职责 |
|---|---|
| Dashboard | 平台运行概览 |
| Tenant / User / Organization / RBAC | 租户·用户·组织·角色权限 |
| Provider / Model | 模型供应商配置与能力管理 |
| Prompt | Prompt 模板和版本管理 |
| Knowledge Base / Document | 知识库与文档管理 |
| Agent / Tool / Workflow | 定义、版本、发布管理 |
| Evaluation | 评估任务和结果 |
| Usage / Audit / Operations | 用量费用·审计·运维 |

> **管理工作台只提供操作界面。最终业务状态以 Java Public API 返回为准。**

### 5.3 AI 应用工作区

Conversation / RAG 问答 / Agent 对话 / Workflow 执行 / 历史执行记录 / 执行详情 / 运行结果展示。

```text
React → Java 创建 Run → Java 验证权限 → Java 生成执行上下文
→ Python 执行 → Java 获取或投影执行状态 → React 查询或订阅事件
```

> **React 不直接创建 Python Execution。**

### 5.4 Playground 调试工作区

Model / Prompt / Retrieval / Agent / Tool / Workflow Playground。

> **所有调试操作必须经过 Java 的身份、权限和资源校验。**

---

## 6. 身份认证和授权

### 6.1 身份权威

> **Java Platform 是唯一身份权威。React 不得创建第二套用户身份体系。**

前端可持有当前会话所需的展示信息，但**不能成为用户身份或权限的最终判断来源**。

### 6.2 Token 管理 ⭐ **安全关键**

**访问 Token 优先采用内存持有策略。**

**禁止**：

- ❌ `localStorage` 保存访问 Token
- ❌ `sessionStorage` 保存访问 Token
- ❌ URL 携带 Token
- ❌ 日志记录 Token
- ❌ 浏览器持久化保存长期凭据

**优先考虑 BFF / HttpOnly Secure Cookie 会话方案**（`FE-DEC-003`）。

> 若采用 Cookie 会话，**必须同时设计 CSRF 防护**。
> 若采用内存 Token，刷新后的会话恢复必须通过安全流程实现，**不能将长期凭据退回浏览器持久化存储**。

> ✅ 与 `API契约` L37 一致：「**浏览器 Bearer 只内存**；CORS 精确白名单，敏感响应 no-store；若改 Cookie 另评 CSRF」。

### 6.3 租户上下文

**当前租户由 Java 返回的有效会话上下文确定。**

前端可提供租户切换界面，但**租户切换请求必须由 Java 验证**。

> **不得仅通过修改 React Store 就认为租户已经切换成功。**

**租户切换成功后必须（6 步）**：

```text
1. 更新当前会话上下文
2. 清理旧租户 Query Cache
3. 清理旧租户临时 UI 状态
4. 停止旧租户 SSE 订阅
5. 清理编辑器中的敏感临时数据
6. 重新加载当前租户允许访问的数据
```

### 6.4 权限展示

```tsx
<PermissionGate permission="agent:publish">
  <PublishButton />
</PermissionGate>
```

> **该组件只用于 UI 展示。**
> **即使用户通过浏览器开发工具强制显示按钮，也不能绕过 Java 的授权检查。**

> ✅ 与 `API契约`「debug 先保存草稿版本再创建授权 debug Run，**不直接从浏览器传执行 Key 或临时权限**」一致。

### 6.5 权限上下文失效（6 步清理）

**触发条件**：用户身份变化 / 租户变化 / **权限 epoch 变化** / 会话失效 / 用户被禁用 / 权限被撤销。

```text
1. 停止敏感 SSE 订阅
2. 清理 TanStack Query Cache
3. 清理 Zustand 中的敏感临时状态
4. 清理编辑器草稿缓存
5. 清理未完成的敏感展示数据
6. 重新获取有效会话上下文
```

> **权限撤销后，前端不能继续展示已经失去授权的数据。**
> **缓存清理只是减少数据暴露的措施，不替代服务端的访问控制。**

---

## 7. API 通信架构

### 7.1 API 调用原则

```text
✅ Feature Component → Feature Hook → API Service → Shared HTTP Client → Java Public API
❌ 页面组件内直接 fetch() 拼接业务接口
```

### 7.2 API Client 统一封装

Base URL / 会话认证 / 请求超时 / 错误转换 / 请求取消 / **幂等 Key** / Trace ID / 分页参数 / 文件上传 / 文件下载 / 统一响应处理。

### 7.3 API 错误模型

| 错误类别 | 处理方式 |
|---|---|
| 400 | 参数错误 |
| 401 | 会话失效或未认证 |
| 403 | 无权限 |
| 404 | 资源不存在或不可访问 |
| 409 | 状态冲突（含幂等同键异内容） |
| **412** | **版本冲突（`If-Match` 不匹配）** |
| 422 | 业务校验失败 |
| **428** | **缺少并发条件** |
| 429 | 请求限流（预算） |
| 5xx | 服务端错误 |
| 网络错误 / 超时 | 提示 + 查询状态入口 |

> ✅ 与 `API契约` L35 九种状态码一致：401/403/**越权资源 404**/409/412/428/422/429/503/504。
> **前端不得自行创造与后端不一致的业务错误码体系。**

### 7.4 API 契约生成

```text
Java Controller → OpenAPI Specification → TypeScript Client/DTO → React API Service
```

**要求**：

1. **Java OpenAPI 是接口契约来源。**
2. **生成代码不得手工修改。**
3. 生成代码通过统一命令更新。
4. **CI 检查生成结果是否与 OpenAPI 一致。**
5. API 变更必须执行兼容性检查。

> **禁止 React 团队独立维护另一套 DTO 定义作为长期真源。**
> ✅ `API契约` L109：「Java Springdoc 与 Python FastAPI 各产 OpenAPI，共享 Error/SSE/manifest Schema 真源后**生成前端 TS**；Python 内部契约**不让浏览器随意调用**」。

> ⚠️ **当前 `API契约` 只定义了路径与要点，未定义完整响应结构。** 类型生成需待阶段四契约冻结。**这不阻塞本文其他章节。**

### 7.5 幂等请求 ⭐

**适用**：创建 Run、发布、审批申请等可能产生副作用的请求。

```text
✅ 按契约生成或传入 Idempotency Key
✅ 重复提交时复用同一幂等标识
✅ 请求超时后先查询业务状态
❌ 将超时直接理解为服务端执行失败
```

> **特别是 Run 创建请求，不能因为浏览器没有收到响应就盲目重新创建一个 Run。**

> ✅ `API契约` L36：「创建运行/任务/删除/审批消费用 `Idempotency-Key` 绑定 tenant/user/action/key+规范化请求 hash，**同键不同内容 409**」。

### 7.6 分页

统一支持 `page/size` 或 `cursor` 分页（**由对应 API 契约决定**）。

> **前端不允许针对不同页面自行发明互不兼容的分页格式。**
> ✅ `API契约` L33：「分页 `{data:{items,total,page,size},traceId}`，**page≥1/size≤100**」。

### 7.7 并发版本控制 `If-Match`

> ✅ `API契约` L36：「管理 PUT/PATCH/发布用 `If-Match` 父对象 `rowVersion`；详情 `ETag` 同值」。

**前端处理**：

```text
412 → 保留本地草稿 + 提示"已被他人修改" + 人工重载/合并
428 → 补发 If-Match 后重试
❌ 不得以浏览器本地最后一次保存结果覆盖服务端更新
```

---

## 8. 服务端状态与本地状态

### 8.1 状态管理边界

| 状态类型 | 管理方式 |
|---|---|
| 用户信息 / 租户列表 / 权限上下文 | **TanStack Query** |
| Provider 配置 / Prompt 版本 / KB 元数据 | **TanStack Query** |
| Document 状态 / Agent 版本 / Workflow 版本 | **TanStack Query** |
| Run 状态 / Usage 数据 | **TanStack Query** |
| 当前侧边栏 / 弹窗 / 编辑器选中节点 / 视口 | **Zustand** |
| 临时筛选器 / 临时对话输入 | Zustand 或本地组件状态 |

### 8.2 TanStack Query 职责

服务端数据缓存 / 查询生命周期 / 请求去重 / 缓存失效 / 重新获取 / 加载和错误状态 / 请求取消 / 分页和无限滚动。

> **不得把服务端业务事实复制到 Zustand 后，再把 Zustand 当成权威数据源。**

### 8.3 Zustand 职责（仅 UI 临时状态）

**禁止将以下作为独立权威保存在 Zustand**：

- ❌ 用户真实权限
- ❌ Usage 账本
- ❌ Document 最终状态
- ❌ Agent 发布状态
- ❌ Tool 审批结果
- ❌ Run 最终执行结果

### 8.4 缓存隔离 ⭐

**Query Key 必须包含必要的身份和租户隔离维度。**

```ts
const queryKeys = {
  currentUser: ["session", "current-user"] as const,
  tenants: ["tenants"] as const,
  documents: (tenantId: string, kbId: string) =>
    ["tenant", tenantId, "knowledge-base", kbId, "documents"] as const,
  agentVersions: (tenantId: string, agentId: string) =>
    ["tenant", tenantId, "agent", agentId, "versions"] as const,
  execution: (tenantId: string, runId: string) =>
    ["tenant", tenantId, "execution", runId] as const,
};
```

> **身份或权限上下文变化时，必须清理相关缓存。**
> **即使 Query Key 已包含 `tenantId`，也不能省略权限变化后的缓存失效处理。**
> ✅ 旧稿补充：key 含 `tenant/user/sessionGeneration/version`；**`dirty` 稿不被 background refetch 覆盖**。

---

## 9. SSE 实时事件架构

### 9.1 基本原则 ⭐

> **浏览器只通过 Java Public API 订阅执行事件。**

```text
Python AI Engine → Java 事件接收和状态投影 → Java SSE Public API
→ Browser EventSource/SSE Client → React UI
```

> **React 不直接订阅 Python 内部事件通道或 MQ。**

### 9.2 事件结构（示例，非冻结 Schema）

```json
{
  "eventId": "evt_xxx",
  "eventSeq": 102,
  "runId": "run_xxx",
  "eventType": "RUN_STATUS_CHANGED",
  "occurredAt": "2026-12-14T08:00:00Z",
  "payload": {}
}
```

> ✅ `API契约` L95 事件类型：`message_start/text_delta/tool_call/tool_result/citation/usage/message_end/error`；Workflow 另 `node_start`/`node_end`/`run_status`。**`eventSeq` 在 engine 检查点事务分配，先落库后传；Java 代理完整透传并逐批复查授权，不自行重新编号。**

### 9.3 断线续传

```text
1. 建立 SSE 连接 → 2. 接收事件 → 3. 保存最后处理的事件 ID
→ 4. 网络断开 → 5. 重新连接 → 6. 发送 Last-Event-ID
→ 7. Java 按事件保留策略续传 → 8. React 去重并更新 UI
```

> **若服务端已无法提供指定位置之后的历史事件，应通过 API 明确告知客户端执行全量状态刷新**，而不是假设事件完整。

> ✅ `API契约` L97：「重放至少一次，客户端按 `runId+eventSeq` 去重；**空洞补拉，不跳游标**；**过期 410、未来游标 422、撤权 404/ACCESS_REVOKED 后关闭**」。

### 9.4 事件顺序

必须考虑：**重复投递 / 乱序 / 延迟到达 / 连接中断 / 历史事件回放**。

> **优先依据服务端提供的 `eventSeq` 判断事件是否已经处理。**
> **不得仅依据浏览器接收时间推断业务状态顺序。**
> ✅ 旧稿：增量 parser 支持 UTF8/CRLF/多 data/拆帧，**`eventSeq` 成功应用才前进**。

### 9.5 SSE 与执行生命周期 ⭐

| 事实 | 正确定性 |
|---|---|
| **SSE 连接断开** | **不代表 Run 取消** |
| **页面关闭** | **不代表 Run 取消** |
| **GET/SSE** | **不允许触发新的 Run** |
| **重新连接** | **不允许创建新的 Execution** |
| 用户取消 Run | **必须调用 Java 取消 API** |
| 权限撤销 | **必须停止敏感数据输出** |
| **SSE 中断** | **不能直接显示为执行失败** |

> ✅ `API契约` L35：「SSE 观察原 run，`Last-Event-ID`；**不创建/取消运行**」。
> ✅ 旧稿：「SSE 连接状态与业务状态分开，断线不取消，重连不能 POST 重跑」。

---

## 10. Document 上传与生命周期界面

### 10.1 上传流程

```text
选择文件 → 请求 Java 上传授权 → 获取上传目标和必要凭据
→ 按后端提供的方案上传 → 通知 Java 上传完成
→ Java 管理 Document 生命周期 → Python 解析和索引
→ Generation 构建 → Java 根据治理结果管理激活状态 → React 展示最终状态
```

> 上传方式可能包括 **Java 受控上传端点** 或 **Java 生成授权后直传对象存储**（`FE-DEC-004`）。
> **本文不提前冻结上传实现方式。**

> ✅ `API契约` L51：「multipart 上传→**对象隔离**→202documentVersionId/taskId」。

### 10.2 上传状态（前端展示层）

| 状态 | 说明 |
|---|---|
| `SELECTED` | 已选择文件 |
| `UPLOADING` / `UPLOADED` | 上传中 / 上传完成 |
| `PROCESSING` / `PARSING` / `CHUNKING` / `EMBEDDING` | 处理中 |
| `GENERATION_BUILDING` | Generation 构建中 |
| `READY` | 处理完成并**满足可用条件** |
| `FAILED` / `DELETING` / `DELETED` | 失败 / 删除中 / 已删除 |

> ⚠️ **以上是前端展示状态建议，必须映射到正式 API 状态，不得要求后端照搬前端枚举。**

### 10.3 重要限制 ⭐

```text
上传完成  ≠  Document READY
Embedding 完成  ≠  Generation 已激活
Generation 构建成功  ≠  Java 已批准其成为当前有效版本
```

> **前端必须分别展示**：上传进度 / 文档处理状态 / Generation 构建状态 / 激活状态 / 错误原因。

> ✅ `数据字典` §4.1 检索投影 5 态 + 「**可检索判定（两条件同时成立）**：`Java.active_generation_id == G` **AND** Python 投影状态(G) == `APPLIED`」。

---

## 11. Agent Playground 架构

### 11.1 页面结构

```text
Agent Playground
├── Configuration Panel（Agent Version / Model / Prompt Version / KB / Tool Bindings）
├── Input Panel（User Input / Context Variables）
├── Execution Panel（Run Status / Step Timeline / User Visible Output）
└── Inspection Panel（Retrieval Results / Tool Call Status / Usage Summary /
                       Trace Reference / Error Details）
```

### 11.2 版本约束

**调试执行必须绑定明确版本**：Agent Version / Prompt Version / Model Configuration Version / Tool Binding Version / 其他受 Manifest 管理的非秘密配置版本。

> **前端不能在一次 Run 执行期间擅自切换版本。配置变化后应创建新的调试请求。**
> ✅ 旧稿：「调试先保存版本，Java 创建冻结 debug run，**修改配置只下次生效**」。

### 11.3 输出安全

**可展示**：用户可见回答 / 执行步骤状态 / 检索文档引用 / Tool 调用摘要 / 脱敏错误 / Usage 摘要 / Trace ID。

**不得展示或请求**：

- ❌ **模型隐藏思维链**
- ❌ Provider API Key
- ❌ 永久访问 Token
- ❌ 内部服务凭据
- ❌ 不应向用户公开的系统提示词
- ❌ 未经授权的原始文档内容

> **调试信息必须经过后端脱敏和授权处理。**

### 11.4 Tool 审批 ⭐

```text
React 展示待审批请求 → 用户确认 → React 调用 Java 审批 API
→ Java 验证身份/权限/资源/审批上下文 → Java 执行一次性 CAS 消费
→ Python 根据有效授权继续执行
```

**禁止**：

- ❌ React 自行将审批状态改为 `APPROVED`
- ❌ 仅凭按钮点击就认为审批成功
- ❌ **通过 LangGraph interrupt/resume 代替 Java 审批**
- ❌ 通过修改浏览器请求绕过审批权限

> ✅ `API契约` L65：「审批人决策（`APPROVE`/`REJECT`），**不接受模型自行批准**；校验审批人权限，**禁止重复决策**」。

---

## 12. Workflow 可视化编辑器

### 12.1 编辑器目标

节点展示 / 节点配置 / 连线管理 / 视口管理 / 基础参数编辑 / 基础结构校验 / 草稿保存 / 发布状态展示 / 执行调试。

### 12.2 数据结构分离 ⭐

**必须区分**：`Workflow Definition` / `UI Metadata` / `Definition Hash` / `Published Version`

```json
{
  "definition": { "nodes": [], "edges": [] },
  "uiMetadata": { "viewport": { "x": 0, "y": 0, "zoom": 1 }, "layout": {} },
  "definitionHash": "sha256:example"
}
```

> 该结构为示例，不构成最终 API 契约。

### 12.3 UI Metadata 边界

**用于保存**：节点位置 / 画布缩放 / 滚动位置 / 折叠状态 / 布局偏好。

> **不得将 UI Metadata 混入影响执行语义的 `Workflow Definition Hash`。**
> ✅ `数据字典` `ai_workflow_version` 分开存 `definition_json` 与 `ui_metadata_json`；**旧稿明确「`uiMetadata` 白名单与同版本保存，不参与定义 hash」**。

### 12.4 校验职责分层

| 层 | 负责 |
|---|---|
| **React** | 必填字段 / 节点连接 / 明显类型不匹配提示 / 输入格式 |
| **Python** | **完整执行图验证** / 节点能力 / 依赖关系 / 执行约束 / 运行时参数 |
| **Java** | 用户权限 / 发布权限 / 版本管理 / 发布流程治理 |

> **前端验证通过不等于后端验证通过。**
> ✅ `API契约` L50：「Agent/Workflow 先 **Python validate 同 hash 回执**，再 **CAS 发布**」。
> ✅ 旧稿：422 按 **JSON Pointer/`nodeId`/`edgeId`** 定位，**发布回执绑定 hash**。

### 12.5 版本管理

**必须区分**：`Draft` / `Validating` / `Published` / `Archived`

> **已发布版本不可直接修改。修改已发布 Workflow 时，应基于现有版本创建新的草稿版本。**
> **执行中的 Run 必须使用创建时绑定的版本，不能自动切换到最新版本。**

> ⚠️ 节点类型 P0 已裁定为 **11 型**（`DEC-TECH-001` §一）。旧稿写的「六型 DAG 首版」需更新。
> ⚠️ 发布状态枚举以 `数据字典` 为准（`PRD-15` §CFG-015 已登记差异）。

---

## 13. 表单与编辑器校验

### 13.1 校验分层

```text
用户输入 → React 表单校验 → Java API 参数校验
→ Java 领域规则校验 → 必要时由 Python 执行能力校验
```

> **前端校验的目标是减少无效请求和改善交互体验。前端校验不是安全边界。**

### 13.2 Schema 校验

使用 Zod 处理：表单输入 / URL 参数 / 本地导入文件 / **Workflow 草稿结构** / **API 非可信输入的运行时解析**。

> **API 响应也不能因为 TypeScript 类型声明存在就被视为运行时绝对可信。**
> ✅ 旧稿：「生成类型**不代替不可信 JSON 运行时验证**」。

### 13.3 草稿保存

支持：显式保存 / 自动保存（经评审后启用）/ 保存状态提示 / **冲突检测** / **版本冲突处理** / 离开页面前未保存提醒。

> 涉及服务端并发修改时，应采用 API 契约中的**版本号、ETag 或其他并发控制机制**。
> **不得以浏览器本地最后一次保存结果覆盖服务端更新。**

---

## 14. 安全架构

### 14.1 XSS

- 默认使用 React 安全渲染机制。
- **避免不必要的 `dangerouslySetInnerHTML`。**
- **Markdown 和富文本使用安全渲染方案**（`react-markdown`，**禁 raw HTML**）。
- 外部 HTML 严格清洗。
- 禁止直接执行用户提供的脚本。

> ✅ 旧稿：「Markdown **禁 rawHTML/执行代码/危险链接**」。

### 14.2 CSRF

**若使用 Cookie 会话**：配置 SameSite / 状态变更请求执行 CSRF 防护 / 验证 Origin·Referer / 使用 CSRF Token。

> **不能因为使用 React 就认为 CSRF 不存在。**

### 14.3 CSP

至少评估：`default-src` / `script-src` / `style-src` / `connect-src` / `img-src` / `font-src` / `frame-ancestors`

> **不应为了方便直接配置宽松的 `unsafe-eval` 或任意外部脚本源。**
> ✅ 旧稿：「Monaco **本地 worker/CSP**」。

### 14.4 敏感数据（7 个禁止位置）

**禁止在以下位置记录**：URL / 浏览器持久化存储 / Console / 前端日志 / 埋点 / 错误上报 / 第三方分析平台

**敏感数据包括**：Token / Provider Key / 密码 / 永久凭据 / 未脱敏的敏感文档正文 / 不应公开的系统提示词

> ✅ 旧稿：「**Query 不放 URL 或遥测**」。

### 14.5 URL 与外链

校验协议 / 限制允许的目标来源 / **避免开放重定向** / 新窗口链接使用适当安全属性。

> **前端 URL 校验不能替代后端 SSRF 防护。**

### 14.6 文件上传

前端可限制大小/扩展名/选择范围，但**真实文件类型、内容、恶意文件和权限必须由后端重新验证**。

### 14.7 SSRF

> **前端不得直接控制服务端抓取目标并认为安全。**
> 涉及 URL 抓取、网页导入、外部资源访问时，**必须由后端执行目标地址验证、网络范围限制和访问策略**。

---

## 15. 错误处理与用户体验

### 15.1 统一错误展示

页面级 / 组件级 / 表单字段级 / 网络 / 权限 / 执行 / 业务状态冲突。

> **错误信息应尽可能使用后端提供的安全、可公开信息。**

### 15.2 加载状态（9 种，不可混为一谈）

初次加载 / 局部加载 / 后台刷新 / 提交中 / 执行中 / **等待审批** / **断线重连** / **状态未知**

> **不能将所有情况统一显示成一个 Loading。**
> ✅ 旧稿补充区分：`Loading`/`Empty`/`Error`/`Forbidden`/`NotFound`/`Offline`/`Stale`。

### 15.3 `UNKNOWN` 状态 ⭐

```text
✅ 明确展示结果未知
✅ 提供查询执行状态入口
❌ 不得直接显示为失败
❌ 不得自动触发新的执行请求
```

> **这与 Python 执行架构中 `UNKNOWN` 状态的语义保持一致**（`ARCH-003` §5.4）。

### 15.4 空状态

没有数据 / 没有搜索结果 / 无权限访问 / 暂无执行记录 / 尚未配置模型 / 尚未创建 KB / 尚未发布 Agent / 尚未发布 Workflow。

> **空状态需要区分「尚未创建」和「无权查看」。**

> ✅ 旧稿：「**`UNKNOWN` 费用不填零，`cancelRequested` 不显示已取消**」。
> —— 这两条对应 `PRD-16`（`UNKNOWN` 不记零）与 Task 13 态（`CANCEL_REQUESTED` ≠ `CANCELED`）。

---

## 16. 可访问性、国际化与响应式

### 16.1 可访问性

键盘导航 / 合理焦点顺序 / 表单标签 / 错误提示关联 / 对话框焦点管理 / **颜色之外的状态表达** / 适当 ARIA 语义。

> Workflow 编辑器等复杂交互**也应提供可访问的替代操作路径**。

### 16.2 国际化

界面文案不得散落硬编码。统一管理：页面文案 / 表单校验信息 / 错误信息 / 日期时间格式 / 数字货币格式 / **时区展示**。

> **服务端时间统一使用明确时区语义的时间格式传输**（`API契约` L32：UTC ISO 时间）。

### 16.3 响应式

优先适配：桌面端管理工作台 / 笔记本工作区 / 平板基础查看和操作。

> **复杂 Workflow 编辑器优先保证桌面端完整体验。**
> **移动端不应承诺所有复杂编辑能力都与桌面端一致。**

---

## 17. 可观测性

### 17.1 前端监控

页面加载耗时 / API 请求耗时 / API 错误率 / 页面运行异常 / **SSE 连接状态** / 用户操作失败率 / 关键页面性能指标。

### 17.2 Trace 关联

可使用：Trace ID / Request ID / Run ID / Event ID。

> **这些标识用于排查问题，不得用来替代身份和权限验证。**

### 17.3 日志限制

**禁止**：Token / Provider Key / 密码 / 完整敏感 Prompt / 未授权文档正文 / 敏感 Tool 参数。

---

## 18. 测试架构

### 18.1 单元测试（Vitest）

工具函数 / 状态转换 / **Query Key** / Schema 校验 / 权限展示组件 / **SSE 事件去重** / Workflow 数据转换。

> ✅ 旧稿：「Vitest **parser/reducer/codec**」。

### 18.2 组件测试（RTL）

表单交互 / 权限隐藏 / 加载状态 / 错误状态 / 空状态 / 对话组件 / **Tool 审批界面** / Workflow 节点编辑。

### 18.3 E2E 测试（Playwright）15 个关键场景

登录退出 / **租户切换** / **权限变化** / 创建 KB / 上传 Document / 查看处理状态 / 创建 Agent / 调试 Agent / **Tool 审批** / 创建 Workflow / Workflow 发布 / 执行 Run / **SSE 断线续传** / Usage 查询 / **用户权限撤销**。

### 18.4 架构专项测试（12 项）

| 测试项 | 验收目标 |
|---|---|
| OpenAPI 一致性 | 生成 DTO 与 Java 契约一致 |
| **Token 存储** | **不写入 `localStorage`/`sessionStorage`** |
| 权限变化 | 清理旧权限上下文缓存 |
| 租户切换 | 不展示旧租户敏感数据 |
| **SSE 续传** | **不重复创建 Run** |
| **SSE 乱序** | **不回退到旧状态** |
| Tool 审批 | 必须经过 Java API |
| Workflow 发布 | 不允许修改已发布版本 |
| **`UNKNOWN`** | **不自动盲目重试** |
| Document | **上传完成不直接显示 READY** |
| XSS | 恶意输入不能执行脚本 |
| CSRF | Cookie 会话具备有效防护 |

### 18.5 测试环境

需要：Java Public API 测试环境 / 可控身份权限测试数据 / 可模拟 SSE 事件源 / Document 生命周期数据 / Agent·Workflow 测试数据。

> **关键端到端测试不能仅依赖 Mock API 证明整个系统已通过验收。**
> ✅ 旧稿：「Playwright **双 tenant/撤权/版本冲突/三复杂工作台**；`typecheck`/`lint`/`build` **单独门禁**；**100 节点/消息性能记录而非凭截图宣称可用**」。

---

## 19. 部署架构

### 19.1 构建产物

```text
Source Code → TypeScript Check → Unit Tests → Build
→ Static Assets → CDN / Web Server → Browser
```

### 19.2 环境配置

区分：Development / Test / Staging / Production。

环境配置区分：Java Public API 地址 / 静态资源地址 / 功能开关 / 环境标识 / 可公开监控配置。

> ### ⚠️ 硬约束
> **禁止把服务端秘密写入前端构建产物。**
> **浏览器能够读取的环境变量一律视为公开信息。**
> ✅ 与 `ARCH-002` §CFG-024「**VITE 变量全部视为公开配置**」一致。

### 19.3 发布策略

构建产物版本化 / 静态资源缓存 / **HTML 入口合理控制缓存** / 回滚 / 灰度（按部署平台能力）。

> **前端发布不能绕过后端 API 兼容性要求。**

---

## 20. 实施阶段

> ⚠️ **本节的 Phase 1～6 属 `PLAN-001` 的【第九阶段：正式开发与交付】。** 当前处于**第二阶段【系统架构设计】**，本节尚未进入执行。

| Phase | 工作内容 | 验收 |
|---|---|---|
| 1 | 前端基础工程（React+TS+Vite、目录、严格类型、Layout、路由、组件规范、API Client、测试框架） | 可构建 / TS 通过 / 测试可运行 / 通过统一 Client 调 Java 测试接口 |
| 2 | 身份和平台管理（登录会话、租户、用户、RBAC、Provider·Model、Prompt） | 身份正确 / 租户切换正确 / **权限变化清理缓存** / **敏感 Token 不进持久化** |
| 3 | 知识库与文档（KB、上传、生命周期、Generation 状态、检索测试） | **上传与处理状态区分** / **READY 以服务端为准** / 不能绕过后端限制 |
| 4 | Agent 与 Playground（Agent 管理、版本、Tool 展示、Playground、执行状态、Trace·Usage） | **Run 创建通过 Java** / 版本绑定明确 / **Tool 审批通过 Java** / 不展示隐藏思维链 |
| 5 | Workflow 编辑器（节点边编辑、参数表单、UI Metadata、草稿、校验接入、发布、调试） | **Definition 与 UI Metadata 分离** / **发布版本不可变** / 后端图验证有效 / 冲突可识别 |
| 6 | 实时事件与运营（SSE、Last-Event-ID、时间线、Usage、Audit、Operations） | **SSE 断线可恢复** / 重复乱序可处理 / **页面关闭不取消 Run** / **Usage 来自 Java 权威账本** / 敏感数据不进日志 |

---

## 21. 架构验收标准（18 项）

| 编号 | 验收内容 | 通过条件 | 本文对应 |
|---|---|---|---|
| `FE-ARCH-001` | 前端工程结构 | Feature-based 结构明确 | §4.1 |
| `FE-ARCH-002` | 技术栈 | 选型和版本管理机制明确 | §3 |
| `FE-ARCH-003` | **后端边界** | **浏览器只调用 Java Public API** | §2.3 |
| `FE-ARCH-004` | 身份权威 | Java 是唯一身份权威 | §6.1 |
| `FE-ARCH-005` | 权限控制 | 前端权限仅用于展示 | §6.4 |
| `FE-ARCH-006` | Token 安全 | **不使用浏览器持久化存储** | §6.2 |
| `FE-ARCH-007` | API 契约 | DTO 来源于 Java OpenAPI | §7.4 |
| `FE-ARCH-008` | 状态管理 | Query 与 Zustand 职责明确 | §8 |
| `FE-ARCH-009` | 租户隔离 | **租户切换清理旧上下文** | §6.3 |
| `FE-ARCH-010` | SSE | **续传、去重、乱序处理** | §9 |
| `FE-ARCH-011` | Document | **上传状态与 READY 分离** | §10.3 |
| `FE-ARCH-012` | Agent | 版本和执行上下文明确 | §11.2 |
| `FE-ARCH-013` | **Tool 审批** | **必须经过 Java** | §11.4 |
| `FE-ARCH-014` | Workflow | **Definition 与 UI Metadata 分离** | §12.2 |
| `FE-ARCH-015` | 安全 | XSS、CSRF、CSP 设计明确 | §14 |
| `FE-ARCH-016` | 测试 | 单元、组件、E2E 体系明确 | §18 |
| `FE-ARCH-017` | 可观测性 | 前后端 Trace 关联明确 | §17 |
| `FE-ARCH-018` | 部署 | 环境配置与静态资源策略明确 | §19 |

---

## 22. 当前实现状态与目标差距

**本文定义目标架构，不代表当前前端已达到目标。**

依据 `现状与迁移.md`，当前仍为 **`frontend` 单 SPA 的 chat/rag/prompts/tools/monitoring 五原型页**。

**不能仅凭本文确认以下能力已实现**：

- React 完整工程结构
- Java OpenAPI 自动生成客户端
- TanStack Query 与 Zustand 完整分层
- 身份和权限 epoch 变化后的缓存清理
- SSE `Last-Event-ID` 续传
- Agent Playground 完整调试能力
- Workflow 可视化编辑器
- Tool 审批闭环
- 完整 XSS / CSRF / CSP 防护
- 端到端架构测试

> **这些必须通过实际代码、测试结果和部署配置验证。不得把设计完成等同于实现完成。**

---

## 23. 关联文档

| 文档 | 关系 |
|---|---|
| **ARCH-001** | 系统总体架构 |
| **ARCH-002** | Java Platform 详细架构（公共 API 提供方） |
| **ARCH-003** | Python AI Engine 详细架构 |
| **ARCH-005** | 双后端通信与事件架构（**§10.3 前端五条硬约束来源**） |
| **ARCH-013** | **配置版本与运行 Manifest**（配置版本差异、Validate 结果、发布历史展示的契约来源） |
| **ARCH-014** | **集成接入与外部生态治理**（集成主体管理界面、凭据一次性展示的契约来源） |
| PRD-01～PRD-17 | 产品需求来源 |
| **`07-接口与事件契约/API契约.md`** | **Java Public API 接口唯一真源** |
| `ADR-201`～`ADR-208` | 架构决策依据 |
| **`ADR-205`** | **配置冻结决策**（前端不生成可信 Manifest、不重读最新配置的依据） |
| **`SPEC-CONC-001`** | **并发控制索引**（`If-Match`/412 冲突、428 缺条件头的前端处理依据） |
| **`SPEC-STATE-001`** | **状态机总表**（22 项状态的前端展示依据） |
| `06-数据库设计/数据字典.md` | 前后端数据术语依据 |
| `09-安全设计/安全设计.md` | 身份、授权和安全规范 |
| `02-系统架构/技术选型.md` | **组件库与可视化选型唯一真源** |
| `10-测试与验收/测试验收矩阵.md` | 测试分层与验收规范 |
| `02-系统架构/现状与迁移.md` | 实施状态唯一真源 |

---

## 24. 与既有决定的差异

### 24.1 ⚠️ UI 组件库：用户稿标"待确认" vs 已冻结

| 项 | 用户稿 | **既有冻结（`技术选型.md` L7-8）** |
|---|---|---|
| 基础组件库 | **`FE-DEC-001` 待确认**（AntD / shadcn / Radix 三选一） | **Ant Design（AntD）** |
| 可视化编排 | 未提及 | **ReactFlow** |
| 代码/JSON 编辑 | 未提及 | **Monaco** |
| 图表 | 未提及 | **ECharts** |
| Markdown | 未提及 | **react-markdown** |

**处理**：**本文按 `技术选型.md` 冻结选型执行。**

**理由**：

1. `技术选型.md` 是**技术选型唯一真源**，其「目标方案」列已明确 AntD。
2. 该文件区分「目标选择 vs 当前原型依赖」，AntD 属目标选择。
3. **若改为 shadcn/Radix，须走 ADR 变更流程**，不能由 ARCH-004 单方面重新打开决策。

> **登记 `DEP-PRD-115`。** `FE-DEC-001` 应从「待确认」改为「已冻结 AntD」。

### 24.2 ⚠️ Workflow 节点数：旧稿「六型」已过时

旧稿（V2.0）§3 写「**六型 DAG 首版**，P1 并行/循环/审批/Agent 节点未交付则不开放」。

**已在 `DEC-TECH-001` §一裁定为 11 型**（用户 2026-12-14 裁定方案 A）。

**处理**：本文 §12.5 已标注 11 型，并提示旧稿需更新。**PRD-08 / 总 PRD §4 / ADR-211 的同步更新仍为待办。**

> **登记 `DEP-PRD-116`**（与 `DEP-PRD-091`/`DEP-PRD-103` 同源，此处为前端侧受影响点）。

### 24.3 发布状态枚举：三套并存

| 来源 | 枚举 |
|---|---|
| `PRD-02` L591 | `DRAFT`/`VALIDATING`/`PUBLISHED`/`DISABLED`/**`RETIRED`** |
| `PRD-15` §CFG-015 | `DRAFT`/`VALIDATING`/`VALIDATION_FAILED`/`PUBLISHED`/**`SUPERSEDED`**/`DISABLED` |
| 本文 §12.5（用户稿） | `Draft`/`Validating`/`Published`/**`Archived`** |

**处理**：本文 §12.5 **只列前端展示层需要的 4 个概念，并明确「枚举以 `数据字典` 为准」**。

> **不在前端文档中重新定义发布状态真源。**
> **登记 `DEP-PRD-117`**（发布状态枚举需在阶段三统一，前端展示映射随之后置）。

### 24.4 API 响应结构未冻结（已知，不阻塞）

`API契约` 目前定义了**路径与要点**，但**未定义完整响应结构**。

**影响**：`FE-ARCH-007`（DTO 来源于 OpenAPI）无法立即验证。

**处理**：本文 §7.4 已标注「**类型生成需待阶段四契约冻结**」。**这不阻塞本文其他章节**。

> 阶段四门禁要求「契约冻结 + 契约测试可生成」，届时自动解决。

---

## 25. 待确认事项

| 编号 | 事项 | 状态 | 备注 |
|---|---|---|---|
| ~~`FE-DEC-001`~~ | ~~UI 组件库最终选型~~ | **✅ 已冻结 AntD** | 见 §24.1 |
| `FE-DEC-002` | HTTP Client 最终选型（Fetch 封装 vs Axios） | `OPEN` | 工程初始化时定 |
| `FE-DEC-003` | Cookie BFF 或内存 Token 会话模式 | `OPEN` | **安全评审必过项** |
| `FE-DEC-004` | Document 上传方式（受控端点 vs 直传对象存储） | `OPEN` | 与 ARCH-008 协同 |
| ~~`FE-DEC-005`~~ | ~~Workflow 可视化编辑器组件~~ | **✅ 已冻结 ReactFlow** | 见 §3.2 |
| `FE-DEC-006` | SSE 事件重放和保留策略 | `OPEN` | **依赖 Java API 设计**（`API契约` 已定 410/422 语义） |
| `FE-DEC-007` | 前端监控和错误上报方案 | `OPEN` | — |
| `FE-DEC-008` | 国际化语言范围 | `OPEN` | — |

---

## 25B. 配置版本域与集成域的前端契约归属（2026-12-15 新增）

> **背景**：`ARCH-013`（配置版本与 Manifest）与 `ARCH-014`（集成接入）建立后，前端出现两片新的 UI 契约，此前在本文无归属。本节补齐，**不重复**后端契约细节。

### 25B.1 配置版本管理界面（源自 `ARCH-013` / `ADR-205`）

| UI 能力 | 契约要求 | 依据 |
|---|---|---|
| 版本列表 | 展示 `DRAFT`/`VALIDATING`/`VALIDATION_FAILED`/`VALIDATED`/`PUBLISHED`/`DEPRECATED`/`REVOKED` 七态 | `SPEC-STATE-001` #19 |
| 版本差异对比 | 两个不可变版本的字段级差异 | `ARCH-013` §4.3 |
| Validate 结果展示 | 展示 `valid`/`errors`/`warnings`/`expires_at` | `ARCH-013` §7.3 |
| 发布操作 | 必须携带 `If-Match`；缺头后端返回 **428**，版本冲突返回 **412** | `SPEC-CONC-001` C2 / `API契约` §1 |
| 发布历史 | 发布人、时间、版本、回执摘要 | `ARCH-013` §8.2 |
| 回滚操作 | **只能回切发布指针**，UI 不得提供「编辑历史版本」入口 | `ADR-205` 决策 1 |
| Manifest 查看 | 只读展示 Run 使用的 Manifest 与依赖版本 | `ARCH-013` §9.5 |

**前端禁止**：

- ❌ 自行生成或拼装 Manifest。
- ❌ 在发布请求中省略 `If-Match`。
- ❌ 提供「编辑已发布版本正文」的入口（后端会拒绝，但 UI 不应暴露）。
- ❌ 把 Validate 成功展示为「已发布」（`VALIDATED` ≠ `PUBLISHED`）。

### 25B.2 集成管理界面（源自 `ARCH-014`）

| UI 能力 | 契约要求 | 依据 |
|---|---|---|
| 集成主体列表/表单 | 展示 4 态 `ACTIVE`/`DISABLED`/`DELETED`；禁用需填原因 | `SPEC-STATE-001` #22 / `ARCH-014` §4.5 |
| 凭据创建 | **明文只显示一次**，关闭后不可再查看 | `ARCH-014` §5.2 |
| 凭据轮换 | 展示新旧并存过渡窗口，不提供「延长旧凭据」入口 | `ARCH-014` §5.2 |
| 权限范围 | **仅做主体→资源映射选择**，UI 不得自定义权限语义 | `ARCH-014` §5.4 |
| 连接配置 | 展示 7 态；`ACTIVE` 但 `UNHEALTHY` 时须区分「配置有效/调用失败」 | `ARCH-014` §6.4/§6.6 |
| 连接审核 | 未审核连接不得出现在可选 Tool 列表 | `ARCH-014` §6.5 |
| MCP 发现工具 | 展示为「待审核」，**不得展示为可用工具** | `ARCH-014` §7.2 |

**前端禁止**：

- ❌ 缓存或展示凭据明文（关闭后不得再取）。
- ❌ 把 MCP 发现结果渲染为可用工具。
- ❌ 在 UI 层扩展权限语义（权限判定必须在 Java）。

### 25B.3 前端仍不负责的事（重申）

- 不生成可信 Manifest（`ARCH-013` §21.3）。
- 不决定权限判定（`ARCH-014` §10.3）。
- 不持有长期对象存储凭证（`ARCH-012` §21.3）。
- 不自行判断 Run 是否有权访问（`ARCH-011` §21.3）。

### 25B.4 前端不建表，但依赖以下后端字段语义

> **前端没有自己的数据库**。本节只说明：前端展示所依赖的**后端字段语义**，DB 设计时这些字段必须存在且语义不可变。

| 前端展示需求 | 依赖字段 | 归属 |
|---|---|---|
| 配置版本七态徽标 | `ai_*_version.status` | Java |
| 发布/编辑分支 | `ai_*_config.published_version_id`（可变指针） | Java |
| 版本冲突提示（412） | `row_version` / ETag | Java |
| Manifest 与依赖版本 | `manifest_id` / `manifest_hash` / `dependencies[]` | Java |
| Validate 结果 | `valid` / `errors` / `warnings` / `expiry` | Java（回执） |
| 集成主体四态 | `api_client.status` | Java |
| 连接七态 + 健康 | `integration_connection.status` / `health_status` | Java |
| Run 实时状态 | `platform_task.status_projection` + SSE `eventSeq` | Java |
| 文档处理阶段 | `ai_document_version.status` / `stage` | Java（投影） |
| 凭据创建一次性明文 | 仅创建响应返回，**不落表** | Java |

**关键约束**：前端**不得**基于后端未承诺的字段做逻辑分支。若某字段不在 `数据字典` 中，前端不得依赖。

---

## 25A. 与 ARCH-005 的一致性同步凭证（2026-12-14）

> 与 `ARCH-002` §24A、`ARCH-003` §24A 对称。按用户要求的五项记录格式。

### 25A.1 前端事件订阅边界

| 项 | 内容 |
|---|---|
| **原文依据** | `ARCH-005` §10.3（五条前端硬约束）/ §8.5（MQ ACL 硬隔离）/ §2.1（前端不可见 MQ） |
| **冲突位置** | 无冲突。V2.0 旧稿已写「不直连 Python」「SSE 经 Java」，方向正确 |
| **修订内容** | **无修改**。§2.3 禁止清单、§9.1 基本原则、附录五条硬约束**已完整覆盖** |
| **影响引用** | 无 |
| **关闭条件** | ✅ 已覆盖（正文 + 附录双向） |

### 25A.2 执行状态更新

| 项 | 内容 |
|---|---|
| **原文依据** | `ARCH-005` §11.2：「**Java 的 Run 状态投影不能假设 Python 已经开始执行**」「前端必须允许短暂的 `QUEUED` 或等待状态」 |
| **冲突位置** | §9.5 已含「SSE 中断不能直接显示为执行失败」；§15.2 已含「等待审批/断线重连/状态未知」区分 |
| **修订内容** | **无修改**。§15.2 的 9 种加载状态 + §15.3 `UNKNOWN` 处理已覆盖「不能假设已完成」的要求 |
| **影响引用** | 无 |
| **关闭条件** | ✅ 已覆盖 |

### 25A.3 SSE 经 Java 代理

| 项 | 内容 |
|---|---|
| **原文依据** | `ARCH-005` §10.3 第 4 条：「**事件续传由 Java 代理**，前端只见 `eventSeq`/`Last-Event-ID`，不见 `aggregateVersion` 等内部字段」 |
| **冲突位置** | 无冲突。§9.2 事件示例含 `eventSeq`，未暴露 `aggregateVersion` ✅ |
| **修订内容** | **无修改**。§9.3 断线续传 8 步 + §9.4 事件顺序均以 `eventSeq` 为判据 |
| **影响引用** | 无 |
| **关闭条件** | ✅ 已覆盖 |

### 25A.4 一致性核对结论

| 核对项 | ARCH-005 要求 | ARCH-004 落点 | 状态 |
|---|---|---|---|
| 不订阅 MQ | §10.3-1 | §2.3、§9.1 | ✅ |
| 不经 MQ 感知状态 | §10.3-2 | §9.1 | ✅ |
| 不持 MQ 凭据 | §10.3-3 | §2.3 | ✅ |
| 事件续传 Java 代理 | §10.3-4 | §9.2、§9.3 | ✅ |
| 不访问 `/internal/v1` | §10.3-5 | §2.3 | ✅ |
| SSE 断开不取消 Run | §11.3 | §9.5 | ✅ |
| 不能假设 Python 已开始 | §11.2 | §15.2、§15.3 | ✅ |
| 不直建 Python Execution | §3.7 | §5.3 | ✅ |

> **结论：ARCH-004 无需修订，8 项全部已覆盖。**

---

## 26. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V2.0 | 2026-12-10 | 初版（约 4.1KB / 48 行，原文件名已废弃） | 历史基线 |
| **V2.1** | **2026-12-14** | **按 `文档索引` #9 计划升级为 `ARCH-004` 并改名**；新增技术选型表/工程结构/信息架构/认证授权/API 通信/状态管理/SSE/Document/Playground/Workflow 编辑器/校验/安全/错误处理/可访问性/可观测/测试/部署/验收；**原 V2.0 五节核心内容全部保留并入各章**；**修正用户稿两处与既有决定不一致**（组件库已冻结 AntD、Workflow 六型已改 11 型）；登记发布状态枚举三套并存 | **DRAFT** |
| **V2.2** | **2026-12-15** | ① **§23 补 5 项引用**：`ARCH-013`、`ARCH-014`、`ADR-205`、`SPEC-CONC-001`（`If-Match`/412/428 前端处理）、`SPEC-STATE-001`（22 项状态展示）。② **新增 §25B「配置版本域与集成域的前端契约归属」**：配置版本管理界面 7 项契约 + 4 条前端禁止；集成管理界面 7 项契约 + 3 条前端禁止；重申前端四项不负责。补齐 `ARCH-013`/`ARCH-014` 建立后出现的 UI 契约空白 | **DRAFT** |

> **V2.0 保留内容核对**：原 §1 工作空间与路由 → §5；原 §2 技术与工程 → §3/§4/§8；原 §3 三复杂工作台 → §11/§12/§9.2（RAG 调试并入 Playground）；原 §4 API 与 SSE → §7/§9；原 §5 体验与验收 → §15/§18。

---

## 27. 文档状态声明

**当前版本：V2.2-DRAFT**

本文明确 React 前端的目标架构、职责边界、模块结构、状态管理、API 通信、安全要求和实施验收条件。

**本文不代表**：前端工程已初始化完成 / 所有 API 已实现 / 所有技术选型已冻结 / 前端安全测试已通过 / 所有功能已交付。

> 后续需通过**架构评审、ADR 决策、API 契约、工程实现和测试验收**逐步关闭相关事项。

---

## 附录：前端五条硬约束复述（来自 `ARCH-005` §10.3）

> 这五条**违反任一条即等于把内部通信面暴露给浏览器**。

| # | 约束 | 本文落点 |
|---|---|---|
| 1 | 前端**不直接订阅 MQ 主题** | §2.3、§9.1 |
| 2 | 前端**不经由 MQ 感知运行状态**，只通过 Java SSE / 查询 | §9.1 |
| 3 | 前端**不持有 MQ 凭据**，不感知 Topic 名 | §2.3 |
| 4 | **事件续传由 Java 代理**，前端只见 `eventSeq`/`Last-Event-ID` | §9.2、§9.3 |
| 5 | 前端**不得直接访问** `/internal/v1/**` | §2.3 |