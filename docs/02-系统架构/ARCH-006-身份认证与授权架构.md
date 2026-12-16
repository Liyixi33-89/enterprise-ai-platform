# ARCH-006：身份认证与授权架构设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-006** |
| 文档版本 | **V2.1-DRAFT** |
| 所属阶段 | **第二阶段：系统架构设计** |
| 架构基线 | V2.0-DUAL |
| 文档状态 | 待架构评审 |
| **优先解决依赖** | **`DEP-PRD-110`（Security 依赖方向）** |
| 上游文档 | ARCH-001、ARCH-002、ARCH-003、ARCH-004、ARCH-005 |
| **真源依赖** | **`ADR-206`（Delegation）、`ADR-207`（审批）、`AUTH-SPEC-001`（动作与授权模型）、`ADR-203`（双库隔离）、`ADR-210`（RAG ACL）、`SPEC-STATE-001`（状态机）、`数据字典`（字段）** |
| 关联需求 | PRD-01～PRD-15、PRD-17 |
| 建立日期 | 2026-12-14 |
| 前身 | ARCH-006 V1.0-DRAFT（2026-12-14，23.7KB / 16 章） |

> ### 本文的定位（必读）
>
> **本文不是权限模型的第三次定义。**
>
> 平台已有三份权限相关真源：
> - **`AUTH-SPEC-001`**（22 章 / 124 个动作）：动作命名、授权模型、Policy 判断、Epoch 撤销
> - **`ADR-206`**（22 章）：Delegation 字段与验证规则
> - **`ADR-207`**：审批状态机与一次性消费
>
> **本文职责**：把这三份在架构层面串成可执行校验链，并解决它们之间的接口缺口。
> **凡冲突，以上述文档为准。**

> ### V2.1 核心原则
>
> **身份统一、授权集中、执行分离、权限动态复核、默认拒绝、全程可审计。**

> ### ⚠️ V2.1 修正了 V1.0 与既有真源的 5 处冲突
>
> 用户稿在租户状态、用户状态、Epoch 维度、下游文档编号、Delegation 字段五处与既有真源不一致。
> **本文以真源为准修正，详见 §19。**

---

# 1. 文档目标

## 1.1 建设目标

建立统一的企业级身份认证与授权体系，解决 10 个问题：

1. React、Java Platform、Python AI Engine 三端的身份信任关系。
2. 企业租户、用户、组织、角色、权限之间的授权关系。
3. Java Platform 向 Python AI Engine 委托用户执行权限。
4. Python 执行过程中如何动态复核授权。
5. Agent、Workflow、Tool 执行时如何实施权限约束。
6. 高风险工具操作如何进行人工审批。
7. 权限撤销、用户禁用、租户冻结如何快速生效。
8. 跨服务调用如何防止身份伪造、权限提升和重放攻击。
9. RAG 检索如何防止跨租户和越权访问。
10. 长时间运行任务如何处理授权变化。

## 1.2 核心结论（6 条）

| # | 结论 |
|---|---|
| 1 | **Java 是唯一身份与业务授权权威。Python 不自行创建用户权限。** |
| 2 | **认证通过 ≠ 有权访问**：身份与授权分离。 |
| 3 | **三层校验缺一不可**：mTLS 服务身份 / Delegation 用户委托 / Approval 高风险审批。 |
| 4 | **Manifest 冻结配置 ≠ 权限冻结**：权限必须动态复查。 |
| 5 | **授权服务不可用时 fail-closed**：不是降级放行，是拒绝。 |
| 6 | **Epoch 是撤权的唯一有效机制**：没有 Epoch 校验，撤权就是空话。 |

## 1.3 非目标

不负责：登录页面 UI / OAuth 2.0·OIDC 产品选型 / 完整 DDL / API 字段级定义 / Python Agent 执行引擎内部实现 / 外部 IdP 全部集成细节。

---

# 2. 总体架构

## 2.1 三端身份关系

| 系统 | 身份职责 | 授权职责 |
|---|---|---|
| **React** | 持有用户登录会话，发起业务请求 | **展示**权限允许的操作（非安全边界） |
| **Java Platform** | 用户身份认证与身份管理 | **唯一业务授权权威** |
| **Python AI Engine** | 验证服务身份及授权委托 | 执行**委托范围内**的操作 |

```text
                    用户
                     │
                     ▼
              React Frontend
                     │  用户访问 Token
                     ▼
             Java Platform
          身份认证 / 用户授权
                     │  创建 Delegation
                     ▼
             Python AI Engine
          服务身份验证 / 委托验证
                     │  动态权限复核
                     ▼
             Agent / Workflow
                     │
              Tool / RAG / Model
```

## 2.2 身份权威边界

### Java Platform 负责

用户身份 / 租户身份 / 用户与租户关系 / 用户状态 / 组织与部门关系 / 角色与权限 / 资源 ACL / Agent·Tool·Workflow 使用权限 / 高风险操作审批 / 授权版本与权限撤销。

### Python AI Engine 负责

验证 Java 服务身份 / 验证 Delegation / 校验有效期和目标受众 / 校验任务与 Delegation 的绑定关系 / 根据授权结果执行 / 在关键节点重新请求复核 / 拒绝超出委托范围的操作 / 记录授权检查结果。

### Python 不得

❌ 创建用户 / ❌ 修改用户角色 / ❌ 自行授予业务权限 / ❌ 自行扩大 Delegation 范围 / ❌ 绕过 Java 审批流程 / ❌ **将历史授权结果当作永久授权**。

## 2.3 八道校验链 ⭐ **本文首定义**

> 之前每份文档零散提到某道闸，但没有一处画出完整链条。

```text
① 浏览器 → Java 公网 API
   ├─ 闸 1：用户身份（Session/Token 有效？）
   └─ 闸 2：租户上下文（来自可信会话，非 Header 自报）

② Java 内部授权判定
   ├─ 闸 3：动作权限（action 是否在用户权限集内）
   ├─ 闸 4：资源 ACL（对该 resource_id 的该 action 是否允许）
   └─ 闸 5：Epoch 新鲜度（auth_epoch / permission_epoch 是否过期）

③ Java → Python 内部调用
   ├─ 闸 6：服务身份（mTLS 双向验证）
   └─ 闸 7：Delegation 验证（签名/受众/有效期/范围绑定）

④ Python 执行期间
   └─ 闸 8：动态授权复查（受保护动作前向 Java 复核 + 高风险走审批）
```

| 闸 | 校验内容 | 归属 | 失败结果 | 依据 |
|---|---|---|---|---|
| 1 | 用户身份 | Java Security | `401` | `API契约` L35 |
| 2 | 租户上下文 | Java Security | `401`/`403` | `ADR-206` §4.2 |
| 3 | 动作权限 | Java Security | `403` | `AUTH-SPEC-001` §8 |
| 4 | 资源 ACL | Java Security | **`404`（越权资源隐藏）** | `API契约` L35 |
| 5 | Epoch 新鲜度 | Java Security | `401`（会话失效） | `ADR-206` §8.1.1 |
| 6 | 服务身份 | Python（验证） | 拒绝 | `ADR-206` §6 |
| 7 | Delegation | Python（验证） | 拒绝 | `ADR-206` §11 |
| 8 | 动态复查 | Python → Java | **fail-closed** | `ADR-206` §13.3 |

> ⚠️ **闸 4 返回 404 而非 403 是有意的**：返回 403 等于告诉攻击者「这个资源存在但你无权」。404 让「不存在」与「无权」不可区分。

> ⚠️ **闸 8 必须出现两次**（检索前 + 输出前）：`ADR-210` 要求 ANN 前 ACL 过滤 + 输出前复查。**两者不是重复，是纵深防御**——前者防越权召回，后者防检索后权限被撤。

---

# 3. 身份模型

## 3.1 核心身份实体

| 实体 | 说明 | 权威系统 |
|---|---|---|
| **Tenant** | 企业租户 | Java |
| **User** | 平台用户 | Java |
| **Organization** | 企业组织 | Java |
| **Role** | 角色 | Java |
| **Permission** | 权限定义 | Java |
| **Resource** | 受保护资源 | 对应业务域，授权由 Java 管理 |
| **Delegation** | 执行权限委托 | **Java 签发** |
| **ServiceIdentity** | 服务身份 | 平台基础设施 |
| **Approval** | 高风险操作审批 | **Java** |

## 3.2 四种身份必须严格区分

| 身份 | 主体 | 由谁签发/证明 | 能证明什么 | **不能证明什么** |
|---|---|---|---|---|
| **用户身份** | 人类用户 | Java（登录后签发） | 是谁、属于哪个租户 | 不能证明有某个资源权限 |
| **服务身份** | Java/Python 进程 | mTLS 证书 | 哪个服务在调用 | **不能代表任何用户** |
| **Delegation** | 代表用户的服务 | **仅 Java 可签发** | 代表谁、能做什么、在哪个 Run | 不能证明审批已通过 |
| **Approval** | 高风险操作票据 | **仅 Java 可签发并消费** | 该操作已被授权人批准 | 不能证明外部操作已成功 |

## 3.3 租户身份 ⚠️ **已按 PRD-01 修正**

**核心字段**（`数据字典` `sys_tenant`）：`tenant_id` / `status` / `policy_json` / **`authorization_epoch`**（权限变更提升）

**租户状态（唯一真源：`PRD-01` PRD01-006 + `SPEC-STATE-001`）**：

| 状态 | 含义 | 允许操作 |
|---|---|---|
| `PENDING` | 待初始化或待启用 | 初始化、配置 |
| `ACTIVE` | 正常使用 | 按权限使用平台功能 |
| `SUSPENDED` | 已停用 | 查询必要管理信息、恢复 |
| `DELETING` | 删除处理中 | 撤销新访问、执行清理 |
| `DELETED` | 已删除 | 按保留政策查询删除记录 |

**状态转换**：`PENDING→ACTIVE` / `ACTIVE→SUSPENDED` / `SUSPENDED→ACTIVE` / `ACTIVE|SUSPENDED→DELETING` / `DELETING→DELETED`

> ⚠️ **`SUSPENDED` 租户禁止创建新的 AI Run**（`PRD-01` L304）。

> ❌ **用户稿的 `DISABLED` 状态不存在于 PRD-01**。租户停用统一用 `SUSPENDED`。见 §19.1。

## 3.4 用户身份 ⚠️ **已按 PRD-01 修正**

**核心字段**（`数据字典` `sys_user`）：`user_id` / `tenant_id` / `username` / `password_hash` / `status` / **`auth_epoch`**

**用户状态（唯一真源：`PRD-01` PRD01-010）**：

| 状态 | 含义 |
|---|---|
| `ACTIVE` | 正常 |
| `SUSPENDED` | 停用 |
| `REMOVED` | 已移除当前租户成员关系 |

**业务规则**：

1. **用户全局停用与单租户成员移除是不同操作。**
2. 全局停用影响该用户所有租户访问。
3. 单租户移除只影响对应租户。

> ❌ **用户稿的 `DISABLED`/`LOCKED`/`DELETED` 均不在 PRD-01**。见 §19.2。

> **用户禁用、停用、移除后，新的授权委托必须被拒绝。正在执行的任务必须在下一次授权复核时识别状态变化。**

## 3.5 服务身份

Java 与 Python **必须拥有独立的服务身份**。

**用于证明**：调用方属于哪个服务 / 是否有权访问目标服务 / 是否有权调用指定内部 API / 请求是否来自可信服务通道。

> **服务身份不能替代最终用户身份。**

```text
Python AI Engine 调用 Java 授权接口
    Service Identity: python-ai-engine
    Delegated User:   user-1001
    Tenant:           tenant-2001
    Run:              run-3001
```

> **Java 必须同时验证服务身份与委托上下文。**

## 3.6 必须禁止的身份混淆（4 类）

| 禁止 | 原因 |
|---|---|
| ❌ 服务身份替代用户授权 | mTLS 证明「Python 在调用」，不证明「用户有权限」 |
| ❌ 客户端自报 `tenantId`/`role` | 必须来自服务端验证的会话上下文 |
| ❌ LangGraph interrupt 当作审批 | 它只是执行暂停，不是授权 |
| ❌ 前端隐藏按钮当作权限控制 | UI 展示，非安全边界（`ARCH-004` §6.4） |

---

# 4. 授权模型

## 4.1 三层授权模型（RBAC + Resource ACL + ABAC）

| 层 | 解决 | 示例 |
|---|---|---|
| **RBAC** | 用户拥有哪些**基础操作权限** | `kb:read` / `agent:execute` / `tool:approve` / `usage:read` |
| **Resource ACL** | 能否访问**具体资源** | 某个知识库 / Agent / Workflow / 文档 / 会话 |
| **ABAC** | **上下文相关**约束 | tenant 一致 / 用户属组织 / 资源 ACTIVE / 操作时间 / Tool 访问范围 / 风险策略 |

> **动作命名唯一真源：`AUTH-SPEC-001` §4**（124 个动作基线见 §14）。

## 4.2 授权判定公式（唯一真源：`AUTH-SPEC-001` §9.3）

```text
Authorization =
      Tenant Valid
  AND User Active
  AND User Permission
  AND Resource ACL
  AND Resource State
  AND Action Policy
  AND Context Policy
```

**Agent Tool 专用公式**：

```text
Tool Allowed =
      User Current Authorization
  AND AgentVersion Tool Binding
  AND Tool Policy
  AND Resource Scope
  AND Network Scope
```

> **任何一项不满足，操作均应被拒绝。**

## 4.3 默认拒绝（7 条）

1. 未定义权限默认拒绝。
2. 未识别资源默认拒绝。
3. 未知 Tool 默认拒绝。
4. 缺失租户上下文默认拒绝。
5. Delegation 验证失败默认拒绝。
6. **授权服务不可用时，受保护操作不得默认放行。**
7. **权限复核结果不确定时，不得视为授权成功。**

## 4.4 Scope 不允许自动扩大

> `AUTH-SPEC-001` §7.2：授权范围只能**显式授予**，不能通过「拥有父资源权限」推断出「拥有子资源全部权限」。

## 4.5 跨租户访问返回 404

> 见 §2.3 闸 4。「不存在」与「无权」不可区分。

---

# 5. Delegation 授权委托机制

## 5.1 设计目的

Python **不直接持有用户登录凭证**，也**不自行决定**用户可以执行哪些业务操作。

Java 在用户请求通过授权后，为指定 AI 执行任务签发**短期 Delegation**。

> **Delegation 表示**：Java 允许指定用户，在指定租户、指定执行任务、指定资源和指定操作范围内，由 Python 代为执行。
>
> **Delegation 不是永久授权，也不是用户登录 Token。**

## 5.2 Delegation 字段 ⚠️ **以 ADR-206 §8.1 为准**

> **唯一真源：`ADR-206` §8.1**。本文不重复完整列表，仅列关键项与差异说明。

**核心字段（`snake_case`，`DEC-AUTH-002`）**：

`iss` / `aud` / `sub` / `jti` / `iat` / `nbf` / `exp` / `tenant_id` / `actor_service` / **`resources[]`** / `actions` / `run_id` / `platform_task_id` / `manifest_hash` / `approval_ref` / `scope` / `trace_id` / **`auth_epoch`** / **`permission_epoch`** / `delegation_depth` / `parent_jti`

**必须记住的三点**：

1. **命名风格**：Token 内部统一 `snake_case`；API 契约的 camelCase（`tenantId`/`runId`/`allowedActions`/`resourceScopes`/`authEpoch`）**必须在传输层显式映射**（`DEC-AUTH-002`）——否则 Java ↔ Python 跨语言解析会静默丢字段。
2. **`resources` 是数组**，不是单资源——检索需要「KB + 文档集合」多资源授权。
3. **两个 epoch 都是必须项**，不是可选项。

> ❌ **用户稿的 `authorization_epoch` + `tenant_policy_version` 与 `ADR-206` 的 `auth_epoch` + `permission_epoch` 维度不同，且丢失了资源 ACL 变更的对应字段。详见 §19.3——这是会重现越权窗口的实质缺陷。**

## 5.3 Delegation 示例

```json
{
  "iss": "java-platform",
  "aud": "python-ai-engine",
  "sub": "user-1001",
  "tenant_id": "tenant-2001",
  "actor_service": "python-ai-engine",
  "run_id": "run-3001",
  "manifest_hash": "<64-hex>",
  "actions": ["agent:execute", "kb:retrieve"],
  "resources": [
    {"resource_type": "agent", "resource_id": "agent-100", "actions": ["execute"]},
    {"resource_type": "knowledge_base", "resource_id": "kb-200", "actions": ["retrieve"]}
  ],
  "auth_epoch": 18,
  "permission_epoch": 7,
  "iat": 1800000000,
  "nbf": 1800000000,
  "exp": 1800000300,
  "jti": "unique-token-id"
}
```

> ⚠️ **时间为展示字段关系，不构成生产配置。Token 格式与签名算法待冻结（`BLOCK-ADR206-001..005`）。**

## 5.4 签发流程（12 步）

```text
React
  │ 1. 提交 Agent 执行请求
  ▼
Java Platform
  │ 2. 验证用户身份
  │ 3. 验证租户状态
  │ 4. 验证 Agent 权限
  │ 5. 验证资源 ACL
  │ 6. 生成 Run
  │ 7. 固化 Manifest
  │ 8. 签发 Delegation
  ▼
Python AI Engine
  │ 9. 验证 Delegation
  │ 10. 验证服务身份
  │ 11. 验证 Run / Manifest 绑定
  │ 12. 开始执行
  ▼
Agent Runtime
```

> **签发 Delegation 之前，Java 必须完成必要的业务授权检查。**

## 5.5 Delegation 约束（14 条）

1. 具有明确的 `audience`。
2. 具有**短期**有效期。
3. 绑定 `tenant_id`。
4. 绑定 `sub`（用户）。
5. 绑定 `run_id`。
6. 绑定 `manifest_hash`。
7. 具有明确的 `actions`。
8. 具有明确的 `resources`。
9. 具有唯一 `jti`。
10. **不得扩大原始用户权限。**
11. **不得跨租户使用。**
12. **不得用于其他 Run。**
13. **不得用于其他 AI Engine 服务。**
14. **不得被用于高风险审批的替代凭证。**

## 5.6 长任务处理 ⚠️

> `ADR-206` §9.3：**短期 Delegation 不能覆盖长任务全生命周期。**

**处理方式：分段获取，而非延长有效期。**

```text
Run 创建 → Delegation#1（短期，仅覆盖"创建执行"）
执行中   → 每次受保护动作前重新校验（不是只验一次）
超时     → Delegation 过期 → 重新签发或拒绝
```

> ⚠️ **不能用「延长有效期」解决长任务问题**——那等于把短期凭证变成长期凭证，`ADR-206` §9.2 明确禁止。

## 5.7 Delegation 与 Manifest 的关系

| 对象 | 解决的问题 |
|---|---|
| **Manifest** | 本次执行**使用什么配置** |
| **Delegation** | 本次执行**允许做什么** |
| **Authorization Check** | **当前**是否仍然允许执行 |

**Manifest 固化**：AgentVersion / WorkflowVersion / PromptVersion / Model 配置版本 / Tool 绑定版本 / Knowledge Base 版本 / Generation 标识 / 其他非敏感配置版本及哈希。

> **Manifest 不冻结授权，Delegation 不替代动态授权复核。**

---

# 6. 动态授权复核

## 6.1 设计原则

> AI 执行可能持续数分钟甚至数小时。执行期间，用户可能被停用、角色可能被撤销、知识库 ACL 可能变化。
>
> **因此不能只在任务创建时授权一次。**

## 6.2 必须复核的 10 个节点

| 执行节点 | 复核 | 原因 |
|---|---|---|
| Run 创建 | ✅ | 建立初始授权 |
| Agent 启动 | ✅ | 验证委托有效性 |
| Workflow 启动 | ✅ | 验证执行权限 |
| **知识库检索** | ✅ | **防止 ACL 变化** |
| **Tool 执行** | ✅ | **防止权限扩大** |
| 高风险操作审批前 | ✅ | 确认审批主体与权限 |
| **外部副作用提交前** | ✅ | **防止撤权后继续执行** |
| **敏感结果输出前** | ✅ | **防止越权数据泄露** |
| **Checkpoint 恢复** | ✅ | **恢复时重新验证** |
| **Run 恢复执行** | ✅ | **防止长期任务绕过撤权** |

> ✅ 与 `ARCH-003` §17.3「必须在 7 个时点核验当前授权」一致（本文扩展为 10 个）。

## 6.3 授权复核接口

```http
POST /internal/v1/authorization/check
```

**请求**：

```json
{
  "tenant_id": "tenant-2001",
  "user_id": "user-1001",
  "run_id": "run-3001",
  "delegation_id": "delegation-4001",
  "action": "tool:execute",
  "resource": { "resource_type": "tool", "resource_id": "tool-5001" }
}
```

**响应**：

```json
{
  "allowed": true,
  "decision_id": "decision-6001",
  "auth_epoch": 18,
  "permission_epoch": 7,
  "reason_code": "AUTHORIZATION_VALID"
}
```

> ⚠️ **最终字段由 `API契约` / `SC-004` 定义**（`reasonCode` 统一词表见 `SC-016` `auth-reason-codes.yaml`，`DEC-API-008`）。
> ⚠️ **`/internal/v1/**` 前端不可访问**（`ARCH-004` §2.3）。

## 6.4 复核结果（6 种）

| 结果 | Python 处理 |
|---|---|
| `ALLOW` | 允许继续 |
| `DENY` | 拒绝操作 |
| `REVOKED` | 撤销当前委托 |
| `EXPIRED` | 委托过期 |
| `INVALID_CONTEXT` | 上下文不合法 |
| **`UNAVAILABLE`** | **授权服务不可用** |

**对于 `UNAVAILABLE`**：

- ❌ **不得自动转为 `ALLOW`。**
- ❌ 不得执行新的受保护操作。
- ❌ 不得提交新的外部副作用。
- ✅ 根据任务类型进入等待、失败或安全暂停状态。
- ✅ 记录授权服务不可用事件。

## 6.5 授权缓存（7 条约束）

1. 缓存具有明确 TTL。
2. 缓存键必须包含**租户、用户、动作、资源**上下文。
3. **不得跨租户复用缓存。**
4. **高风险操作不得仅凭长期缓存放行。**
5. 用户撤权后必须支持缓存失效。
6. **权限版本（Epoch）变化必须使旧缓存失效。**
7. 缓存不可用时采用安全失败策略。

> ⚠️ **「投影只加速，不替代复查」** —— `数据字典` §4 原话。这一句是整套缓存机制的关键。

---

# 7. Epoch 机制 ⭐ **撤权的唯一有效手段**

## 7.1 两个 Epoch 必须分开（`ADR-206` §8.1.1）

| Epoch | 何时递增 | 不校验的后果 |
|---|---|---|
| **`auth_epoch`** | **资源 ACL 变更、文档权限撤销** | **旧 Delegation 继续返回已撤权文档的检索结果** |
| **`permission_epoch`** | **主体权限变更（移出角色、降权）** | **旧 Delegation 继续放行该用户的操作** |

> ⚠️ **`ADR-206` 原话**：「**`auth_epoch` / `permission_epoch` 缺失时，任何签名有效的 Delegation 都会在撤权后继续通过校验——这是越权窗口，不是性能问题。**」

**场景对照**：

| 场景 | 哪个变 | 不校验的后果 |
|---|---|---|
| 用户被移出角色 | `permission_epoch` | 旧 Delegation 继续放行该用户操作 |
| 文档 ACL 被撤销 | `auth_epoch` | 旧 Delegation 继续返回已撤权文档 |
| 租户级策略收紧 | **两者皆变** | 收紧策略对在途任务不生效 |

## 7.2 Epoch 生命周期

```text
存储：sys_tenant.authorization_epoch（租户级）
      sys_user.auth_epoch（用户级）
      （数据字典 §2 已有字段）

签发：Java 签 Delegation 时写入当前值
验证：Python 每次受保护动作前，向 Java 比对当前值
失效：epoch 变化 → 旧 Delegation 全部失效 → 必须重新签发
```

## 7.3 Epoch vs 缓存：必须区分

| 对象 | 能否缓存 | 失效条件 |
|---|---|---|
| 用户身份（userId/tenantId） | ✅ 可缓存 | 会话失效 |
| **权限判定结果** | ⚠️ **可短缓存，但必须受 Epoch 约束** | **epoch 变化立即失效** |
| **Delegation** | ❌ **不缓存为长期凭据** | — |
| 业务数据 | ✅ 可缓存 | 资源变更 |

---

# 8. Security 模块的依赖方向 ⭐ **解决 `DEP-PRD-110`**

## 8.1 问题

> `sys_resource_acl` 表在 Security 模块名下。若所有资源 ACL 都存这一张表，Security 就需要知道「agent 是什么」「document 是什么」——**产生 Security → 业务模块的反向依赖**。
>
> `ARCH-002` §6.2 明确禁止：「Security 依赖每个业务模块的 Repository」。

## 8.2 裁定：多态 ACL，Security 不认业务语义

```sql
sys_resource_acl(
  resource_type,   -- 字符串：'agent' / 'document' / 'knowledge_base' ...
  resource_id,     -- BIGINT
  subject_type,    -- 'user' / 'role' / 'api_client'
  subject_id,
  action,
  tenant_id
)
```

**Security 回答的问题永远是**：

> 「subject S 对 `(resource_type=T, resource_id=R)` 的 action A 是否允许？」

**它不需要知道**：`T='agent'` 意味着什么 / `R` 对应哪张表 / 该资源有哪些业务字段。

## 8.3 为什么这样就够

| 职责 | 归属 |
|---|---|
| `resource_type` 合法取值清单 | **`AUTH-SPEC-001` §6**（资源类型注册） |
| 执行 ACL 判定算法 | **Security**（只认字符串 + ID） |
| 保证 `resource_id` 存在且属该租户 | **业务模块**（调用 Security 前自校验） |
| 资源删除时清理 ACL | **业务模块**（发事件 → Security 消费） |

> **关键分工：Security 提供「判定算法」，业务模块提供「资源事实」。判定不需要理解事实的含义。**

## 8.4 与 `API契约` 的一致性

> ✅ `API契约` L69：「**resource 只允许白名单 `prompts/agents/tools/workflows/models`，动态路径不允许任意表名。**」

**这正是多态 ACL 的 API 层体现**：`{type}` 是白名单值，不是任意字符串。

---

# 9. RAG 数据访问授权

## 9.1 授权边界

> RAG 检索必须遵守 Java 的知识库与文档授权结果。**Python 负责执行检索，但不能自行授予知识库访问权限。**

## 9.2 检索过滤链 ⭐

```text
RAG Retrieval
    ▼
Tenant Filter              ← tenant_id
    ▼
ACL Filter                 ← Knowledge Base ACL
    ▼
Active Generation Filter   ← Active Generation
    ▼
Document Version Filter    ← Document Version
    ▼
Lifecycle Filter           ← Document Lifecycle 状态
    ▼
Vector Search              ← ANN
    ▼
Result Authorization Recheck
    ▼
Context Assembly
```

> ⚠️ **不得先执行无约束 ANN 检索，再仅依靠应用层过滤结果。**
> 唯一真源：`ADR-210`。
> ✅ `数据字典` §4.1：「**可检索判定（两条件同时成立）**：`Java.active_generation_id == G` **AND** Python 投影状态(G) == `APPLIED`」。

## 9.3 检索结果复核

**在检索结果进入模型上下文之前，必须确认**：

- 文档仍然可访问。
- 文档没有被删除。
- 文档没有被撤销授权。
- Generation 仍然有效。
- 结果仍然属于当前租户。

> **对于已撤销访问权限的文档，不得进入模型上下文。**

## 9.4 删除与权限撤销

```text
1. Java 首先撤销访问权限
2. Python 执行数据清理
3. Python 返回清理 ACK
4. Java 更新最终删除状态
```

> **在清理 ACK 返回之前，已撤销的资源也不得继续被正常检索。**

---

# 10. Agent 与 Tool 授权

## 10.1 Agent 执行授权（6 项前置）

- 用户是否有 Agent 执行权限。
- Agent 是否允许当前租户使用。
- AgentVersion 是否**已发布**。
- Agent 是否允许当前资源范围。
- Delegation 是否包含 `agent:execute`。
- **Manifest 是否与本次 Run 一致。**

## 10.2 Tool 权限交集 ⭐

```text
Tool Allowed =
      User Current Authorization
  ∩   AgentVersion Binding
  ∩   Tool Policy
  ∩   Resource Scope
  ∩   Network Scope
```

> **任何一项不满足均应拒绝。**
> **Python 不得因为 Agent 配置了某个 Tool，就认定当前用户有权执行该 Tool。**

## 10.3 Tool 网络权限

**必须由 Tool Policy 明确约束**：

- 允许的域名 / 协议 / 端口 / HTTP 方法。
- 允许访问的资源范围。
- **禁止访问的内网地址范围**（防 SSRF）。
- 凭证使用范围。

> **不能允许模型自由构造任意网络请求。**

---

# 11. 高风险操作审批

## 11.1 设计原则

> **高风险 Tool 操作必须由 Java 完成真实审批。**
> **LangGraph interrupt/resume 只负责暂停和恢复执行，不等于业务审批。**

## 11.2 审批流程

```text
Python Agent（发现高风险操作）
    ▼
Python 创建 Approval Request
    ▼
Java Platform（验证审批权限 → 创建审批记录）
    ▼
等待人工审批
    ├── 拒绝 ──→ Python 拒绝执行
    └── 通过
          ▼
    Java 签发一次性批准凭证
          ▼
    Python 请求消费批准凭证
          ▼
    Java CAS 原子消费
          ▼
    返回消费结果
          ▼
    Python 执行对应操作
```

## 11.3 审批绑定（10 项）

`tenant_id` / `user_id` / `run_id` / `Tool ID` / `Tool Version` / `Action` / `Resource` / **参数摘要或参数哈希** / `Approval ID` / 有效期。

> **审批通过不能被用于另一项操作。**
> **`args_hash` 是关键**：参数变了，原审批必须失效。否则「批准查订单」可以变成「批准删订单」。

## 11.4 审批状态机（唯一真源：`ADR-207` + `SPEC-STATE-001`）

`PENDING` / `APPROVED` / `REJECTED` / `EXPIRED` / `REVOKED` / **`CONSUMED`** / `CANCELED`

**两条必须记住的语义**：

```text
APPROVED  ≠  已执行
CONSUMED  ≠  外部操作成功
```

## 11.5 一次性消费（双 UK）

| UK | 作用 |
|---|---|
| `tenant, approval_id` | **一次性**（防重复消费） |
| `tenant, idempotency_key` | **重试幂等**（防网络重试导致重复） |

> ⚠️ **两个 UK 必须同时存在**：只有前者，网络重试会失败；只有后者，可能重复消费。

**Java 使用原子条件更新或等价机制实现 CAS 消费。只有首次成功消费才允许执行。重复消费、过期消费、上下文不一致均必须拒绝。**

## 11.6 审批失败与未知结果

> 如果外部操作已经提交，但 Python 没有收到确定结果：**Run 或对应操作进入 `UNKNOWN`。**

**`UNKNOWN` 不等于失败，也不等于成功。**

> **不得盲目重新执行可能造成重复副作用的操作。** 必须通过外部系统查询、业务幂等键或人工核对确定最终结果。

---

# 12. 权限撤销机制

## 12.1 撤销触发条件（10 类）

用户被停用 / 用户被移除租户 / 用户角色被移除 / 用户权限被修改 / 用户退出租户 / **租户被停用（`SUSPENDED`）/ 租户进入 `DELETING`** / 资源 ACL 被修改 / Agent·Tool 权限被撤销 / 管理员主动取消 Delegation。

## 12.2 撤销实现（`ADR-206` §13）

| 方式 | 说明 |
|---|---|
| **Epoch 递增（主路径）** | **O(1) 生效**，不需要遍历撤销列表 |
| `jti` 黑名单 | 补充手段，用于单点撤销 |
| 授权服务不可用 | **fail-closed** |

> **Epoch 是主路径，黑名单是补充**——因为 epoch 是 O(1)，黑名单是 O(n)。

## 12.3 撤销后的任务处理（7 场景）

| 场景 | 处理方式 |
|---|---|
| 新 Run | **拒绝创建** |
| `QUEUED` Run | 拒绝启动或取消 |
| `RUNNING` Run | **停止后续受保护操作** |
| `WAITING` Run | **恢复前重新授权** |
| Tool 执行前 | 拒绝执行 |
| 外部副作用进行中 | **进入安全核实流程** |
| 结果输出前 | **重新检查访问权限** |

> **撤销权限不能保证已经发送到外部系统的请求能够被撤回。**
> **对于无法确定外部操作是否完成的情况，必须使用 `UNKNOWN` 处理。**

## 12.4 撤销通知不可依赖

> ⚠️ **不能只依靠 MQ 通知完成权限撤销。**
>
> **关键操作必须通过授权复核确认当前权限。**
> **消息通知可以用于加速缓存失效，但不能成为唯一安全保障。**

---

# 13. Token 安全设计

## 13.1 Token 分类（4 类，必须分离）

| Token | 用途 | 使用范围 |
|---|---|---|
| **User Access Token** | 用户访问业务 API | React → Java |
| **Service Credential** | 服务身份认证 | 服务间通信 |
| **Delegation Token** | 用户执行权限委托 | Java → Python |
| **Approval Credential** | 一次性审批消费 | Python → Java |

**禁止**：

- ❌ **不得将用户 Access Token 直接传递给 Agent Tool。**
- ❌ **不得将 Service Credential 当作用户权限。**
- ❌ **不得将 Delegation Token 当作高风险审批凭证。**

## 13.2 签名与密钥

Delegation 必须具备：可验证签名 / 明确签发方 / 明确目标受众 / **密钥版本标识** / 有效期 / 唯一标识。

> ⚠️ **签名算法、密钥托管系统、轮换周期和吊销列表实现方式待冻结（`BLOCK-ADR206-001..005`）。** **本文不虚构具体算法。**

## 13.3 密钥轮换（5 项要求）

1. 新旧密钥短期并存。
2. 新 Token 使用新密钥签发。
3. 旧 Token 在有效期内按策略验证。
4. **密钥泄露时紧急吊销。**
5. **密钥轮换不依赖重新部署所有业务模块。**

## 13.4 防重放（7 层）

`jti` 唯一标识 / 有效期 / `audience` / `run_id` 绑定 / 服务身份验证 / 请求上下文绑定 / **高风险操作一次性消费**。

> **对于可能产生外部副作用的操作，还必须设计业务幂等键。**

---

# 14. 审计与安全事件

## 14.1 审计责任分工

| 侧 | 负责 |
|---|---|
| **Java** | 业务身份与授权审计（**含所有拒绝**） |
| **Python** | 执行过程中的授权检查记录和执行事实 |

> **两边通过稳定的业务关联标识（`run_id` / `correlation_id`）建立追踪关系。**

## 14.2 审计字段

`tenant_id` / `user_id` / `service_identity` / `run_id` / `delegation_id` / `decision_id` / `action` / `resource_type` / `resource_id` / `decision` / `reason_code` / `auth_epoch` / `permission_epoch` / `timestamp` / `correlation_id`

**禁止记录**：明文密码 / 永久 API Key / **完整 Delegation Token** / **完整 Approval Credential** / 其他不必要敏感凭证。

> 审计记录 **append-only**（`数据字典` `ai_audit_log`）。

## 14.3 安全事件（10 类）

Delegation 签名验证失败 / Delegation 过期 / Delegation audience 不匹配 / **跨租户访问尝试** / 用户授权被撤销 / **非法 Tool 调用** / **Approval 重放** / 未授权资源访问 / 授权服务不可用 / **异常高频授权失败**。

---

# 15. 故障处理

## 15.1 Java 授权服务不可用 ⭐ **本文首定义：两种情况区分**

| 情况 | 含义 | 处理 |
|---|---|---|
| **Java 整体不可用** | Python 无法调用任何 Java API | **全部受保护操作 fail-closed** |
| **仅授权子服务不可用**（Java 在但授权接口故障） | 部分能力降级 | **受保护操作 fail-closed；只读且已有有效 Delegation 的可短时继续** |

> ⚠️ **第二种情况需要谨慎**：即使有有效 Delegation，**输出前仍必须复查**。若无法复查，则**不能输出敏感数据**。
>
> **这是 `ARCH-001` §9.3「Java 授权不可用时 Python 受保护操作 fail-closed」的精确含义。**

**通用处理**：

- ✅ 暂停新的受保护操作。
- ✅ 不执行新的高风险操作。
- ✅ 不提交无法完成授权复核的外部副作用。
- ✅ 根据任务类型进入 `WAITING`、`FAILED` 或安全暂停状态。
- ✅ 记录故障原因。

## 15.2 Delegation 无效（7 类）

签名无效 / Token 过期 / `audience` 不匹配 / `tenant_id` 不匹配 / `user_id` 不匹配 / `run_id` 不匹配 / `manifest_hash` 不匹配。

> **统一拒绝执行，并记录安全审计事件。**

## 15.3 Python Worker 崩溃恢复（6 步）

```text
1. 读取原 Run
2. 读取原 Manifest
3. 验证 Delegation 是否仍然有效
4. 请求 Java 重新复核授权
5. 验证租户、用户、资源状态
6. 确认可以恢复后继续执行
```

> ⚠️ **不得因为 Checkpoint 存在就跳过授权验证。**
> ✅ `ADR-208` §7.3：「**去重不等于业务校验**」。

## 15.4 Inbox 三重区分

```text
消息已经被接收  ≠  执行已经被创建
执行已经被创建  ≠  执行已经成功
执行已经成功    ≠  外部副作用已经产生
```

---

# 16. 安全测试要求

## 16.1 身份认证测试（4 项）

无效用户 Token 拒绝 / 过期用户 Token 拒绝 / 无效 Service Credential 拒绝 / 未授权服务访问拒绝。

## 16.2 Delegation 测试（10 项）

无效签名拒绝 / 过期 Delegation 拒绝 / `audience` 不匹配拒绝 / `tenant_id` 不匹配拒绝 / `user_id` 不匹配拒绝 / `run_id` 不匹配拒绝 / `manifest_hash` 不匹配拒绝 / **`actions` 越权拒绝** / **`resources` 越权拒绝** / **重放请求拒绝**。

## 16.3 动态授权测试（7 项）

Run 创建后用户被停用 / Run 执行期间用户角色被撤销 / 执行期间租户被停用 / 执行期间知识库 ACL 变化 / Tool 执行前权限被撤销 / **Checkpoint 恢复时 Delegation 已过期** / 授权服务不可用。

## 16.4 RAG 安全测试（6 项）

跨租户检索拒绝 / 未授权知识库检索拒绝 / **删除文档不可检索** / **非 Active Generation 不可检索** / ACL 变化后旧权限不可继续使用 / **未授权检索结果不得进入模型上下文**。

## 16.5 高风险审批测试（8 项）

未审批执行拒绝 / 审批主体不匹配拒绝 / **参数摘要不匹配拒绝** / Tool Version 不匹配拒绝 / Approval 过期拒绝 / **Approval 重放拒绝** / **并发消费只能成功一次** / **外部操作结果未知时不得盲目重试**。

## 16.6 测试环境要求

> **Mock 可用于单元测试，但不能代替以下集成验证**：mTLS 实际握手 / Token 签名验签 / 跨服务真实调用 / 撤权传播时效 / 并发 CAS 消费 / 授权服务故障注入。

---

# 17. 技术实现边界

## 17.1 Java Platform 负责实现

身份认证模块 / 用户与租户管理 / RBAC 授权 / Resource ACL / ABAC 策略判定 / **Delegation 签发** / Delegation 生命周期管理 / **授权复核 API** / Approval 管理 / **一次性批准凭证消费** / 授权审计 / 权限撤销传播。

## 17.2 Python AI Engine 负责实现

Service Identity 验证 / **Delegation 验证** / Run 与 Manifest 绑定验证 / **执行节点授权复核** / Tool 权限交集校验 / **RAG ACL 过滤** / Approval 消费接口调用 / 权限拒绝与暂停处理 / 执行授权审计。

> ✅ `ARCH-003` §17.3 已列 7 个核验时点，与本文 §6.2 一致。

## 17.3 React 负责

用户登录状态展示 / 权限控制的 **UI 展示** / 无权限操作提示 / 审批任务展示 / 授权失败提示 / 用户会话过期处理。

> ⚠️ **React 的权限展示只用于用户体验，不能替代 Java 服务端授权。**
> ✅ `ARCH-004` §6.4：「**即使用户通过浏览器开发工具强制显示按钮，也不能绕过 Java 的授权检查。**」

---

# 18. 架构验收标准（15 项）

| 编号 | 验收项目 | 通过标准 |
|---|---|---|
| `AUTH-001` | 身份权威 | **Java 是唯一用户身份权威** |
| `AUTH-002` | 租户隔离 | 所有业务授权绑定租户 |
| `AUTH-003` | 服务身份 | Java 与 Python 服务身份独立 |
| `AUTH-004` | Delegation | 具有明确范围与有效期 |
| `AUTH-005` | Run 绑定 | Delegation 绑定 Run 和 Manifest |
| `AUTH-006` | 动态授权 | 关键执行节点能够重新复核 |
| `AUTH-007` | 默认拒绝 | 未授权操作全部拒绝 |
| `AUTH-008` | RAG 隔离 | **ANN 前完成租户与 ACL 过滤** |
| `AUTH-009` | Tool 授权 | 执行权限采用多重约束交集 |
| `AUTH-010` | 高风险审批 | **Java 审批且一次性 CAS 消费** |
| `AUTH-011` | 权限撤销 | 用户与资源权限变化能够生效 |
| `AUTH-012` | 故障安全 | **授权服务故障不得默认放行** |
| `AUTH-013` | 审计 | 授权决策能够关联到 Run |
| `AUTH-014` | Worker 恢复 | **恢复前重新验证授权** |
| `AUTH-015` | 未知副作用 | **`UNKNOWN` 不允许盲目重试** |

**补充（本文新增 4 项）**：

| 编号 | 验收项目 | 通过标准 |
|---|---|---|
| `AUTH-016` | **Security 依赖方向** | **Security 不依赖任何业务模块的 Repository** |
| `AUTH-017` | **Epoch 双字段** | **`auth_epoch` 与 `permission_epoch` 均校验** |
| `AUTH-018` | **跨租户返回 404** | 越权资源不泄露存在性 |
| `AUTH-019` | **状态集一致性** | 租户/用户状态与 `PRD-01` 一致 |

---

# 19. V2.1 修正的 5 处真源冲突 ⭐ **必读**

> 用户稿与既有真源存在 5 处不一致。**本文以真源为准修正。**

## 19.1 租户状态集

| 来源 | 状态集 |
|---|---|
| **`PRD-01` PRD01-006（真源）** | `PENDING` / `ACTIVE` / `SUSPENDED` / `DELETING` / `DELETED` |
| 用户稿 | `ACTIVE` / `SUSPENDED` / **`DISABLED`** |

**差异**：用户稿缺 `PENDING`/`DELETING`/`DELETED`，**多出 `DISABLED`（PRD-01 无此状态）**。

**后果**：`PRD-01` 有 5 态转换规则，缺 3 态意味着**租户初始化与删除流程无状态可表达**；`DISABLED` 会让「停用」出现两种叫法。

**处理**：✅ **以 `PRD-01` 为准**（§3.3）。

## 19.2 用户状态集

| 来源 | 状态集 |
|---|---|
| **`PRD-01` PRD01-010（真源）** | `ACTIVE` / `SUSPENDED` / `REMOVED` |
| 用户稿 | `ACTIVE` / **`DISABLED`** / **`LOCKED`** / **`DELETED`** |

**差异**：**三个状态全不同**。`LOCKED`（锁定）与 `DELETED`（删除）不在 `PRD-01`；`DISABLED` ≠ `SUSPENDED`。

**关键业务差异**：`PRD-01` 强调「**全局停用** vs **单租户移除**」是**两个不同操作**，因此需要 `SUSPENDED`（全局停用）+ `REMOVED`（移除本租户）两个状态。用户稿的 `DISABLED` 无法区分这两种语义。

**处理**：✅ **以 `PRD-01` 为准**（§3.4）。

## 19.3 Epoch 字段划分 ⚠️ **最严重**

| 来源 | 字段 | 划分维度 |
|---|---|---|
| **`ADR-206` §8.1.1（真源）** | `auth_epoch` + `permission_epoch` | **资源 ACL vs 主体权限** |
| 用户稿 | `authorization_epoch` + `tenant_policy_version` | **用户 vs 租户** |

**这是两套完全不同的切分维度。**

**致命后果**：按用户稿设计，**「文档 ACL 被撤销」时没有任何 epoch 会变化**：

| 场景 | 用户稿下哪个变？ | 结果 |
|---|---|---|
| 用户被移出角色 | `authorization_epoch` ✅ | 可检出 |
| **文档 ACL 被撤销** | **无**（`tenant_policy_version` 是租户策略，不是资源 ACL） | **❌ 旧 Delegation 继续返回已撤权文档** |
| 租户策略收紧 | `tenant_policy_version` ✅ | 可检出 |

> ⚠️ **这正是 `ADR-206` §8.1.1 已经修复的越权窗口，用户稿把它重新引入了。**

**处理**：✅ **以 `ADR-206` 为准**（§5.2、§7.1）。`数据字典` 的 `sys_tenant.authorization_epoch` 与 `sys_user.auth_epoch` 需在阶段三与 `auth_epoch`/`permission_epoch` 命名对齐。

## 19.4 下游文档编号

| 来源 | ARCH-007 | ARCH-008 |
|---|---|---|
| **`总体架构` §14（真源）** | **配置版本与运行 Manifest** | **文件与对象存储** |
| 用户稿 §17.2 | 数据安全与租户隔离 | Agent/Tool/Workflow 安全执行 |

**差异**：完全不同的文档规划。

**后果**：若按用户稿，**ARCH-007 会变成第二份 Manifest 文档**，而 `ADR-205`（Manifest）本身还未建档——真源冲突会扩散。

**处理**：✅ **以 `总体架构` §14 为准**（§20）。

## 19.5 Delegation 字段细化

| 来源 | 字段 |
|---|---|
| **`ADR-206` §8.1（真源）** | `manifest_hash` / `jti` / `auth_epoch` / `permission_epoch` / **`resources[{...,actions?}]`** / `delegation_depth` / `parent_jti` |
| 用户稿 | `manifest_id` / `delegation_id` / `authorization_epoch` / `tenant_policy_version` / `confirmation` / `resources[{type,id}]`（**无内层 actions**） |

**差异**：

- `manifest_id`（ID）vs `manifest_hash`（Hash）——**Hash 才是不可篡改的**
- `delegation_id` vs `jti`——语义重复
- **`resources` 缺内层 `actions`** —— 无法表达「同一资源只允许部分操作」
- `confirmation` 字段 `ADR-206` 无对应

**处理**：✅ **以 `ADR-206` 为准**（§5.2）。`confirmation` 若确需，须在 `ADR-206` 补充而非本文独创。

---

# 20. 依赖与待决事项

## 20.1 上游依赖

| 文档 | 依赖内容 |
|---|---|
| `ARCH-001` | 总体架构与系统职责边界 |
| `ARCH-002` | Java 身份、授权、审批模块 |
| `ARCH-003` | Python Delegation 验证与动态复核 |
| `ARCH-004` | React 权限展示边界 |
| `ARCH-005` | 双后端通信与事件传递机制 |

## 20.2 下游依赖（以 `总体架构` §14 为准）

- **ARCH-007：配置版本与运行 Manifest 架构**
- **ARCH-008：文件与对象存储架构**
- **ARCH-009：可观测性与故障恢复架构**
- **ARCH-010：部署拓扑与容量架构**
- `数据字典` / ER 图 / `API契约` / Java 数据库设计 / Python 数据库设计 / 安全测试规范

## 20.3 待决事项（8 项）

| 编号 | 待决事项 | 后续处理 |
|---|---|---|
| `AUTH-DEC-001` | 外部 OIDC 身份提供商选型 | 身份集成设计 |
| `AUTH-DEC-002` | Delegation 具体 Token 格式 | **安全技术设计（`BLOCK-ADR206-001`）** |
| `AUTH-DEC-003` | 签名算法与密钥托管 | **安全技术设计（`BLOCK-ADR206-002/005`）** |
| `AUTH-DEC-004` | 授权缓存 TTL | 性能与一致性评估 |
| `AUTH-DEC-005` | 权限撤销传播时限 | 安全 SLA 设计 |
| `AUTH-DEC-006` | 授权策略引擎选型 | Java 详细设计 |
| `AUTH-DEC-007` | 服务间 mTLS 实施方式 | **基础设施安全设计（`BLOCK-ADR206-003`）** |
| `AUTH-DEC-008` | 高风险 Tool 风险分级 | Tool 安全策略设计 |

> ⚠️ **`BLOCK-ADR206-001..005` 是最硬的阻塞**：`ADR-206` 明确「**当前 HMAC 原型不满足该协议**」。**没有冻结这些，Delegation 无法真正实现。**

## 20.4 新增待决（本文发现）

| 编号 | 事项 | 说明 |
|---|---|---|
| `AUTH-DEC-009` | `sys_tenant.authorization_epoch` / `sys_user.auth_epoch` 与 `auth_epoch`/`permission_epoch` 的命名映射 | 见 §19.3，阶段三须统一 |
| `AUTH-DEC-010` | `sys_resource_acl` 多态方案评审确认 | §8 裁定方案 A |
| `AUTH-DEC-011` | 资源类型注册表与业务表的同步机制 | 资源删除时 ACL 清理 |
| `AUTH-DEC-012` | 权限判定结果本地缓存策略 | Python 侧高频复查的性能 |

---

# 21. 与既有文档的真源对照

| 内容 | **唯一真源** | 本文角色 |
|---|---|---|
| 动作命名规范 | **`AUTH-SPEC-001` §4** | 不重复 |
| 124 个动作基线 | **`AUTH-SPEC-001` §14** | 不重复 |
| 资源类型注册 | **`AUTH-SPEC-001` §6** | 引用 |
| 授权判定公式 | **`AUTH-SPEC-001` §9.3** | 摘要（§4.2） |
| Epoch 撤销规则 | **`AUTH-SPEC-001` §13** + `ADR-206` §8.1.1 | 摘要（§7） |
| **Delegation 字段** | **`ADR-206` §8.1** | 不重复，仅指三点须注意 |
| Delegation 验证规则 | **`ADR-206` §11** | 摘要 |
| 防伪造/重放/扩权 | **`ADR-206` §12** | 摘要（§13.4） |
| 审批状态机 | **`ADR-207`** + `SPEC-STATE-001` | 摘要（§11.4） |
| 一次性消费 | **`ADR-207`** + `数据字典` `ai_approval_consumption` | 摘要（§11.5） |
| RAG ACL 过滤 | **`ADR-210`** | 摘要（§9.2） |
| 跨库隔离 | **`ADR-203`** | 引用 |
| **租户/用户状态集** | **`PRD-01`** + `SPEC-STATE-001` | 引用（§3.3/§3.4） |
| 表字段 | **`数据字典`** | 引用 |
| **八道校验链** | **本文 §2.3（首定义）** | **本文即真源** |
| **Security 依赖方向** | **本文 §8（首定义）** | **本文即真源** |
| **授权不可用两种情况** | **本文 §15.1（首定义）** | **本文即真源** |

> ⚠️ **本文仅三处为首定义**：§2.3 校验链、§8 依赖方向、§15.1 降级边界。**其余全部为摘要与引用。**

---

# 22. 当前实现状态

依据 `现状与迁移.md`：

- ❌ Java Security 工程**尚不存在**。
- ❌ mTLS 证书体系**未建立**。
- ❌ Delegation **尚无生产实现**（当前为旧 HMAC 原型，`ADR-206` 明确不满足协议）。
- ❌ Epoch 机制**未实现**。
- ❌ 审批一次性消费**未实现**。
- ❌ RAG ACL 过滤**未验证**。
- ❌ **`BLOCK-ADR206-001..005` 全部 `OPEN`**。

> **本文描述目标架构，不代表任何授权能力已具备。**
> **实施证据须以可执行代码、负向测试与故障演练为准。**

---

# 23. 本文档结论

1. **Java Platform 是唯一用户身份与业务授权权威。**
2. React 只通过 Java Public API 访问业务能力。
3. Python AI Engine 不拥有独立的用户授权权威。
4. Java 通过**短期 Delegation** 委托 AI 执行权限。
5. Delegation 必须绑定租户、用户、Run、Manifest、操作和资源范围。
6. **Manifest 固化执行配置，但不冻结授权。**
7. Python 在**10 个关键执行节点**动态复核权限。
8. RAG 在 **ANN 检索前**实施租户与 ACL 过滤。
9. Tool 权限必须满足**多重约束交集**。
10. 高风险操作必须经过 Java 真实审批和**一次性 CAS 消费**。
11. **权限撤销必须能够影响长时间运行的任务。**
12. **授权服务故障时采用默认拒绝策略。**

> **核心架构原则：身份统一、授权集中、执行分离、权限动态复核、默认拒绝、全程可审计。**

---

# 24. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0** | 2026-12-14 | 首版；定义**8 道校验链**（§2.3）、**Security 依赖方向裁定**（§8）、**授权不可用两种情况**（§15.1）；摘要 `AUTH-SPEC-001`/`ADR-206`/`ADR-207` | 历史基线 |
| **V2.1** | **2026-12-14** | 以用户稿为主体重构，保留 V1.0 三处首定义；**新增**：三端身份关系（§2.1）、身份权威边界（§2.2）、四身份严格区分（§3.2）、RBAC+ACL+ABAC 三层模型（§4.1）、Delegation 14 条约束（§5.5）、长任务处理（§5.6）、10 个复核节点（§6.2）、复核接口（§6.3）、6 种复核结果（§6.4）、缓存 7 约束（§6.5）、RAG 过滤链（§9.2）、Agent/Tool 授权交集（§10）、Token 四分类（§13.1）、密钥轮换（§13.3）、审计字段与安全事件（§14）、撤销后任务处理（§12.3）、Worker 恢复 6 步（§15.3）、5 组测试要求（§16）、实现边界（§17）、验收 15+4 项（§18）；**新增 §19 修正 5 处真源冲突**；新增 `AUTH-016~019` 验收项与 `AUTH-DEC-009~012` | **DRAFT** |

---

**文档状态：V2.1-DRAFT。本文完成不代表相关功能已经实现，也不代表所有待决技术选型已经冻结。**