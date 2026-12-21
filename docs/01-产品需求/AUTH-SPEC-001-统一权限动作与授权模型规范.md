# AUTH-SPEC-001 统一权限动作与授权模型规范

| 属性 | 内容 |
|---|---|
| 文档编号 | AUTH-SPEC-001 |
| 版本 | V1.0-DRAFT |
| 适用项目 | Enterprise AI Agent / RAG Platform |
| 适用范围 | **PRD-01 至后续全部业务 PRD** |
| 状态 | 规范草案，待产品与安全评审 |
| 建立日期 | 2026-12-14 |
| 主要责任域 | Java Platform（授权权威）、Python AI Engine（执行前校验） |

> **本规范是所有业务 PRD 的共同基础契约，不替代具体业务的功能需求。**
> 后续 PRD **必须引用本规范，不得自行创建独立权限命名体系**。

---

## 1. 文档目的

建立全平台统一的权限动作、授权和策略执行规范，解决各业务 PRD 独立定义权限动作造成的**命名不统一、授权粒度不一致和跨模块权限校验冲突**问题。

本规范统一：

1. 权限动作命名规则。
2. Action 注册机制。
3. Permission 授权模型。
4. Policy 策略判断模型。
5. 资源类型和资源范围。
6. 用户、角色、服务身份的授权关系。
7. Java 与 Python 的授权职责。
8. Delegation 授权上下文。
9. 审批与高风险操作控制。
10. 权限撤销和授权版本机制。
11. 审计要求。
12. 各业务 PRD 的权限声明方式。

---

## 2. 设计原则

### 2.1 统一注册

全平台所有可授权操作**必须**在统一 Action Registry 中注册。**业务 PRD 不得自行发明一套权限动作命名体系。**

### 2.2 资源与动作分离

权限必须同时表达：对什么资源操作、执行什么动作、在什么范围内操作、由谁发起、是否满足额外策略条件。

### 2.3 最小权限

默认拒绝，没有明确授权的操作不能执行。角色不能自动获得超出授权范围的资源访问能力。

### 2.4 Java 授权权威

**Java Platform 负责**：用户身份验证、租户识别、RBAC、资源 ACL、权限授予与撤销、授权版本和 Permission Epoch、审批和一次性消费、审计记录。

**Python AI Engine 不得自行创建权限、修改授权关系或仅凭自身服务身份放行操作。**

### 2.5 执行前校验

权限必须在实际资源读取、写入、检索、工具调用、恢复和敏感输出**之前**校验。不能只在页面加载或任务创建时检查一次权限。

### 2.6 冻结与授权分离

Run Manifest 冻结的是配置和版本。**Permission、Policy、资源删除状态和安全撤权仍然动态生效。**

---

## 3. 核心术语

| 术语 | 定义 |
|---|---|
| Action | 平台注册的可授权操作 |
| Permission | 主体在指定资源范围内被授予的动作 |
| Policy | 判断当前操作是否允许的策略规则 |
| Subject | 发起操作的用户或服务主体 |
| Resource | 被操作的业务资源 |
| Resource Scope | 授权覆盖的资源范围 |
| Role | 一组 Permission 的可复用集合 |
| Action Registry | 全平台统一动作注册表 |
| Authorization Context | 本次授权判断所需的身份、租户和资源上下文 |
| Delegation | Java 签发给 Python 的受约束短期授权上下文 |
| Permission Epoch | 授权变化版本，用于识别权限是否已经更新 |
| Auth Decision | 某次授权判断的结果 |
| Approval Ticket | 高风险操作经过审批后生成的一次性授权票据 |

**必须区分**：

- **Action** 是可执行操作定义。
- **Permission** 是主体被授予的操作能力及其范围。
- **Policy** 是判断当前操作是否满足条件的规则。

**三者不能合并成一个角色名称。**

---

## 4. 统一 Action 命名规范

### 4.1 命名格式

```text
resource_type:operation
```

示例：

```text
prompt:view
prompt:create
prompt:update
prompt:publish

document:view
document:upload
document:delete

generation:build
generation:publish
generation:rollback

retrieval:execute
retrieval:test
```

### 4.2 命名规则

1. 全部使用**小写英文**。
2. 使用**冒号**分隔资源类型和操作。
3. 使用 `snake_case` 表示多单词资源类型或操作。
4. **一个 Action 只表达一种明确操作。**
5. 不允许通过一个笼统动作隐含多个高风险操作。
6. **不允许使用没有明确语义的 `manage` 代替具体操作。**
7. 不允许同一业务操作在不同模块使用不同 Action Code。
8. Action Code 一经正式发布，**不得随意改变语义**。

### 4.3 不推荐的命名

```text
PROMPT_VIEW
KB_MANAGE
DOC_OPERATE
INDEX_ALL
RAG_ADMIN
AGENT_FULL_ACCESS
```

**问题**：混用大写下划线、资源边界不清、操作粒度过大、难以判断是否包含删除/发布/授权、不利于统一策略检查。

### 4.4 Action 与 API 分离

Action Code **不等于** API 路径。

```text
Action:  document:delete
API:     DELETE /api/v1/knowledge-bases/{kbId}/documents/{documentId}
```

一个 API 可以要求**多个** Action 和 Policy 条件。**不能仅通过 HTTP Method 推断授权结果。**

---

## 5. Action Registry 统一注册机制

### 5.1 注册要求

每个 Action **必须先注册**，再被业务 PRD、RBAC 和 Delegation 使用。

| 属性 | 必填 | 说明 |
|---|---|---|
| `action_code` | 是 | 全局唯一动作编码 |
| `resource_type` | 是 | 资源类型 |
| `operation` | 是 | 操作名称 |
| `description` | 是 | 动作业务说明 |
| `category` | 是 | 业务分类 |
| `scope_types` | 是 | 支持的授权范围 |
| `risk_level` | 是 | 风险等级 |
| `requires_audit` | 是 | 是否必须审计 |
| `requires_approval` | 是 | 是否需要审批 |
| `delegation_allowed` | 是 | 是否允许委托执行 |
| `status` | 是 | 注册状态 |
| `introduced_version` | 是 | 首次引入版本 |

### 5.2 注册状态

| 状态 | 含义 |
|---|---|
| `DRAFT` | 草案 |
| `ACTIVE` | 可授权和使用 |
| `DEPRECATED` | 已废弃，不建议新增授权 |
| `DISABLED` | 禁止使用 |
| `RETIRED` | 已退出平台 |

> 已经授予的 Permission 引用了废弃 Action 时，必须有**明确迁移策略**。
> **禁止在删除旧 Action 的同时让历史授权静默失效或扩大权限。**

### 5.3 注册规则

- Action Code 全局唯一。
- 一个 Action Code 只能对应一种明确语义。
- Action 变更必须经过评审。
- **高风险 Action 必须配置审计要求。**
- 涉及外部副作用的 Action 必须评估审批和 UNKNOWN 处理。
- **新业务 PRD 必须引用已注册 Action。**
- 新增 Action 必须说明为什么现有 Action 无法表达该操作。

### 5.4 不允许的做法

业务模块**不得**：

- 自己定义独立权限前缀体系。
- 直接在前端硬编码授权规则。
- 将角色名称作为 Delegation Action。
- 使用 `admin`、`owner` 等字符串代替明确 Action。
- 通过模糊的 `manage` 动作授予全部资源操作。

---

## 6. 资源类型注册

| `resource_type` | 中文名称 | 所属领域 |
|---|---|---|
| `platform` | 平台 | 平台治理 |
| `tenant` | 租户 | 租户管理 |
| `user` | 用户 | 身份管理 |
| `role` | 角色 | RBAC |
| `provider` | 模型供应商 | 模型管理 |
| `model` | 模型 | 模型管理 |
| `model_version` | 模型版本 | 模型管理 |
| `prompt` | Prompt | Prompt 管理 |
| `knowledge_base` | 知识库 | 知识管理 |
| `document` | 文档 | 文档管理 |
| `document_version` | 文档版本 | 文档管理 |
| `generation` | **知识数据代次** | RAG/知识管理 |
| `retrieval` | 检索操作 | RAG |
| `agent` | Agent | Agent 管理 |
| `agent_version` | Agent 版本 | Agent 管理 |
| `tool` | Tool | 工具管理 |
| `tool_version` | Tool 版本 | 工具管理 |
| `workflow` | Workflow | Workflow 管理 |
| `workflow_version` | Workflow 版本 | Workflow 管理 |
| `run` | 运行实例 | 执行管理 |
| `task` | 平台任务 | 任务管理 |
| `conversation` | 会话 | 会话管理 |
| `memory` | 记忆 | Memory |
| `evaluation` | 评估任务 | 评估 |
| `audit` | 审计记录 | 安全治理 |
| `alert` | 告警规则与实例 | 运营监控 |
| `incident` | 故障事件 | 运营监控 |
| `slo` | 服务质量目标 | 运营监控 |
| `retention` | 数据保留策略 | 数据治理 |
| `notification` | 通知渠道与策略 | 运营监控 |
| `monitor` | 监控查询入口 | 运营监控 |
| `usage` | Usage 账本与用量 | 计费 |
| `price` | 价格版本 | 计费 |
| `budget` | 预算账户/预留/结算 | 计费 |
| `bill` | 供应商账单导入与核对 | 计费 |

**说明**：

- `generation` 是知识数据代次的统一资源类型，**不再使用 `index_version`**。
- `retrieval` 表示检索操作资源，**不代表可以绕过 Knowledge Base 和 Document ACL**。
- 后续业务需要新资源类型时**必须注册**。
- 不允许使用同一个资源类型表达不同生命周期和授权边界的资源。

---

## 7. 资源授权范围

### 7.1 Scope 类型

| Scope | 含义 |
|---|---|
| `PLATFORM` | 平台级 |
| `TENANT` | 指定租户 |
| `ORGANIZATION` | 指定组织 |
| `TEAM` | 指定团队 |
| `RESOURCE` | 指定资源 |
| `RESOURCE_SUBTREE` | 指定资源及允许继承的下级资源 |
| `SELF` | 主体本人拥有的资源 |

**是否支持某个 Scope，必须由对应 Action 注册信息声明。**

### 7.2 Scope 不允许自动扩大

```text
用户拥有：
  document:view
  scope = RESOURCE
  resource_id = doc-001
```

**只能查看指定文档**，不能因为该文档属于某个知识库就自动获得整个知识库的访问权限。

### 7.3 资源继承

如果产品允许资源授权继承，**必须明确**：

1. 哪些资源支持继承。
2. 继承方向。
3. 继承是否允许覆盖。
4. **显式拒绝是否优先**。
5. 资源转移后授权如何处理。
6. 删除父资源后子资源权限如何处理。

**禁止依靠未定义的隐式继承规则扩大授权。**

### 7.4 租户边界

任何资源授权都必须受到 Tenant 边界约束。

**即使用户具有平台管理角色，也不能通过普通租户 API 任意修改当前租户身份。** 跨租户管理必须使用独立的受控能力和审计流程。

---

## 8. Permission 授权模型

### 8.1 Permission 组成

Subject、Action Code、Resource Type、Resource Scope、Tenant Scope、授权来源、有效期、状态。

### 8.2 授权来源

直接授予用户 / 通过 Role 继承 / 资源 ACL 授予 / 平台受控授权 / 临时委托授权。

**授权来源必须可追溯。**

### 8.3 Role 与 Permission

**Role 只是 Permission 的集合。**

```text
Knowledge Administrator
  ├── knowledge_base:view
  ├── knowledge_base:update
  ├── document:view
  ├── document:upload
  ├── document:update
  └── generation:build
```

**角色名称本身不具备执行权限。** 每个 Role 都必须关联明确的 Action 和资源范围。

### 8.4 默认拒绝

- 没有明确 Permission → 拒绝
- Action 未注册或已禁用 → 拒绝
- Tenant 不匹配 → 拒绝
- Resource Scope 不匹配 → 拒绝
- Permission 已过期 → 拒绝
- 必要 Policy 不满足 → 拒绝
- **Java 授权服务不可用且无法可靠确认授权 → 受保护操作拒绝**

---

## 9. Policy 策略判断模型

### 9.1 Policy 定义

Policy 用于判断 **Permission 是否足以允许当前操作**。

例如 `document:delete` 已被授予，但文档可能处于不可删除状态，或删除操作需要审批。因此仍然需要 Policy。

### 9.2 Policy 类型

`Identity Policy` / `Tenant Policy` / `Resource Policy` / `ACL Policy` / `Risk Policy` / `Approval Policy` / `Budget Policy` / `Lifecycle Policy` / `Delegation Policy`

### 9.3 授权判断

```text
Authorize(subject, action, resource, context)

1. 验证 Subject
2. 验证 Tenant
3. 验证 Action 是否 ACTIVE
4. 验证 Permission
5. 验证 Resource Scope
6. 验证 ACL
7. 验证 Resource State
8. 验证 Risk Policy
9. 验证 Approval Policy
10. 验证 Budget Policy
11. 返回 Auth Decision
```

具体策略可以根据 Action 风险等级裁剪，**但不能跳过必要的租户、资源和身份校验**。

### 9.4 决策结果

| 结果 | 含义 |
|---|---|
| `ALLOW` | 允许 |
| `DENY` | 拒绝 |
| `REQUIRE_APPROVAL` | 需要审批 |
| `INDETERMINATE` | 无法可靠判断 |

**`INDETERMINATE` 不能默认转换成 `ALLOW`。**

---

## 10. 风险等级与审批

### 10.1 风险等级

`LOW` / `MEDIUM` / `HIGH` / `CRITICAL`

### 10.2 操作示例

| Action | 建议风险 | 默认审批 |
|---|---|---|
| `prompt:view` | LOW | 否 |
| `prompt:test` | MEDIUM | 否，受预算约束 |
| `prompt:publish` | HIGH | 按发布策略 |
| `document:view` | LOW | 否 |
| `document:delete` | HIGH | 按删除策略 |
| `generation:build` | MEDIUM | 否 |
| `generation:publish` | HIGH | 按发布策略 |
| `tool:execute` | 依工具风险 | 依策略 |
| `role:grant` | CRITICAL | 必须严格控制 |
| `tenant:delete` | CRITICAL | 必须严格控制 |

**风险等级不代表 Action 自身授予了审批能力。**

### 10.3 Approval Ticket

高风险操作需要审批时，由 **Java 管理审批票据**。

票据至少绑定：Tenant ID、User ID、Run ID（适用时）、Action Code、Resource Type、Resource ID、Tool Version（适用时）、Args Hash（适用时）、Approval ID、Expiry、Nonce、使用状态。

**审批必须**：

1. 在 Java 中创建。
2. 绑定具体动作和参数。
3. 具有明确过期时间。
4. 一次性消费。
5. 通过原子状态更新防止重放。
6. **审批参数变化后拒绝继续执行。**

> **LangGraph interrupt、前端确认按钮和任意审批字符串都不能代替 Java 审批票据。**

---

## 11. Java 与 Python 授权职责

### 11.1 Java Platform

用户认证、Tenant 确定、RBAC、Resource ACL、Permission 授予和撤销、Action Registry 管理、Policy 权威配置、Approval Ticket、Permission Epoch、授权决策和审计。

### 11.2 Python AI Engine

**执行前的二次验证**：验证 Delegation 签名 / issuer / audience / tenant / subject / runId / manifestHash / actions / resources / 有效期 / jti，必要时向 Java 查询最新授权状态。

**Python 不得**：

- 直接读取 `platform_db`。
- 自行解析客户端传来的 role 字符串作为授权依据。
- 使用服务身份替代最终用户授权。
- 通过 LangGraph State 自行生成审批结果。
- 将已经过期的 Delegation 当作有效授权。

### 11.3 授权不可用

- 新的受保护操作**默认拒绝**。
- 高风险操作**不得使用短缓存绕过授权**。
- 已经返回给用户的数据无法追回。
- 正在执行的操作必须在**下一受保护边界重新验证**。
- **不允许因为任务已经创建就默认继续所有后续动作。**

---

## 12. Delegation 统一规范

### 12.1 作用

Delegation 是 Java 向 Python 签发的**短期、受约束**执行授权上下文。它不是用户身份的替代品，也不是永久权限凭据。

### 12.2 必要声明

> ✅ **2026-12-14 收敛（`DEC-AUTH-001`）**：Delegation 字段**唯一真源 = ADR-206 §8.1**。
> 本节为**产品视角的最小必填集**，命名与 ADR-206 完全一致；完整字段表与必要性分级见 ADR-206。

`iss` / `aud` / `sub` / `tenant_id` / `resources[]` / `actions` / **`auth_epoch`** / **`permission_epoch`** / `iat` / `exp` / `jti`

按场景可增加：`run_id` / `platform_task_id` / `manifest_hash` / `approval_ref` / `scope` / `trace_id` / `delegation_depth` / `parent_jti` / `actor_service`

**两个 epoch 是必填而非可选**：

| 字段 | 缺失后果 |
|---|---|
| `auth_epoch` | 文档/资源 ACL 撤销后，旧 Delegation 继续召回已撤权内容 |
| `permission_epoch` | 用户被移出角色后，旧 Delegation 继续放行其操作 |

**校验规则**：Python 在**每个受保护动作前**比对 epoch 与 Java 当前值；不一致即拒绝并重新签发。**不能只依赖 `exp` 过期。**

### 12.3 Action 约束

Delegation 中只能包含 **Action Registry 中已注册、当前有效且允许委托**的 Action。

**不能使用 `*` / `admin` / `all` / `manage` 作为无范围限制的通配授权。**

### 12.4 Resource 约束

Delegation 中的资源必须明确：Resource Type、Resource ID 或受控范围、Tenant、允许的操作。

**不能只授权一个 tenant 就自动获得该租户所有资源的访问权。**

### 12.5 运行期间复查

以下场景**必须复查授权**：检索文档、读取敏感上下文、调用 Tool、执行外部副作用、恢复 Run、输出受权限控制的结果、执行删除或生命周期操作。

**Delegation 通过签名验证，不代表后续授权永远有效。**

---

## 13. 权限撤销与 Epoch

### 13.1 Epoch 作用

Permission Epoch 用于识别授权状态变化。当用户权限、角色绑定、资源 ACL 或相关授权策略发生影响时，应推进对应的授权版本。

### 13.2 撤销规则

1. Java 更新权威授权状态。
2. 更新对应 Epoch。
3. 使旧授权上下文失效或要求重新验证。
4. 通知相关执行实例。
5. Python 在下一受保护动作前检查授权。
6. 拒绝后续未授权动作。
7. 记录拒绝和撤权事件。

**通知消息只是加速机制，不能作为唯一的撤权防线。**

### 13.3 缓存规则

授权缓存必须：有明确有效期、与 Epoch 绑定、在高风险操作前复查、不允许使用过期缓存放行、支持撤权后失效。

---

## 14. 统一 Action Registry 初始动作基线

> 以下为 PRD-01 至 PRD-04 当前可识别的动作基线。此表是**统一注册建议**，不表示全部动作已经实现。

### 14.1 平台与身份管理

| Action Code | 说明 | 风险 |
|---|---|---|
| `platform:view` | 查看平台信息 | LOW |
| `tenant:view` | 查看租户 | LOW |
| `tenant:create` | 创建租户 | HIGH |
| `tenant:update` | 修改租户 | HIGH |
| `tenant:disable` | 停用租户 | HIGH |
| `tenant:delete` | 删除租户 | CRITICAL |
| `user:view` | 查看用户 | LOW |
| `user:create` | 创建用户 | MEDIUM |
| `user:update` | 修改用户 | MEDIUM |
| `user:disable` | 停用用户 | HIGH |
| `member:view` | 查看租户成员 | LOW |
| `member:invite` | 邀请租户成员 | HIGH |
| `member:disable` | 停用租户成员 | HIGH |
| `member:remove` | 移除租户成员 | HIGH |
| `role:view` | 查看角色 | LOW |
| `role:create` | 创建角色 | HIGH |
| `role:update` | 修改角色 | HIGH |
| `role:grant` | 授予角色 | CRITICAL |
| `role:revoke` | 撤销角色 | HIGH |
| `permission:grant` | 授予权限 | CRITICAL |
| `permission:revoke` | 撤销权限 | HIGH |
| `audit:view` | 查看审计 | MEDIUM |

### 14.2 模型管理

| Action Code | 说明 | 风险 |
|---|---|---|
| `provider:view` | 查看 Provider | LOW |
| `provider:create` | 创建 Provider | HIGH |
| `provider:update` | 修改 Provider | HIGH |
| `provider:disable` | 停用 Provider | HIGH |
| `provider:manage_secret` | 管理 Provider 凭据 | CRITICAL |
| `model:view` | 查看模型 | LOW |
| `model:create` | 创建模型 | MEDIUM |
| `model:update` | 修改模型 | MEDIUM |
| `model_version:publish` | 发布模型版本 | HIGH |
| `model_version:disable` | 停用模型版本 | HIGH |
| `model:use` | 使用模型 | MEDIUM |

### 14.3 Prompt 管理

| Action Code | 说明 | 风险 |
|---|---|---|
| `prompt:view` | 查看 Prompt 元数据 | LOW |
| `prompt:view_content` | 查看模板正文 | MEDIUM |
| `prompt:create` | 创建 Prompt | LOW |
| `prompt:update` | 修改草稿 | MEDIUM |
| `prompt:copy` | 复制 Prompt | LOW |
| `prompt:test` | 测试 Prompt | MEDIUM |
| `prompt:publish` | 发布 Prompt Version | HIGH |
| `prompt:disable` | 停用 Prompt | HIGH |
| `prompt:rollback` | 回滚发布引用 | HIGH |
| `prompt:use` | 生产运行使用 | MEDIUM |
| `prompt:archive` | 归档 Prompt | LOW |
| `prompt:delete` | 删除允许删除的草稿 | HIGH |
| `prompt:view_trace` | 查看 Prompt 调用 Trace | MEDIUM |

### 14.4 知识库与文档管理

| Action Code | 说明 | 风险 |
|---|---|---|
| `knowledge_base:view` | 查看知识库 | LOW |
| `knowledge_base:create` | 创建知识库 | LOW |
| `knowledge_base:update` | 修改知识库 | MEDIUM |
| `knowledge_base:disable` | 停用知识库 | HIGH |
| `knowledge_base:delete` | 删除知识库 | CRITICAL |
| `knowledge_base:manage_acl` | 管理知识库 ACL | HIGH |
| `document:view` | 查看文档元数据和允许展示的内容 | LOW |
| `document:upload` | 上传文档 | LOW |
| `document:update` | 创建文档新版本 | MEDIUM |
| `document:delete` | 删除文档 | HIGH |
| `document:download` | 下载原始文件 | MEDIUM |
| `document:reprocess` | 重新处理文档 | MEDIUM |
| `document:view_content` | 查看完整文档内容 | MEDIUM |
| `generation:view` | 查看 Generation | LOW |
| `generation:build` | 构建 Generation | MEDIUM |
| `generation:validate` | 验证 Generation | MEDIUM |
| `generation:publish` | 发布 Generation | HIGH |
| `generation:rollback` | 回滚 Generation | HIGH |
| `generation:delete` | 清理 Generation | HIGH |
| `retrieval:test` | 测试检索 | MEDIUM |
| `retrieval:execute` | 执行生产检索 | MEDIUM |
| `retrieval:view_trace` | 查看检索 Trace | MEDIUM |

### 14.5 运行与任务（2026-12-14 补充）

> ✅ **本表补齐 `run:*` 与 `task:*` 缺口**（`DEC-STATE-001` / `DEP-PRD-045` / `DEP-PRD-057`）。
> 此前资源类型表已注册 `run` 与 `task`，但动作基线缺失，导致 PRD-08 §13.3 与 PRD-10 §20.6 无动作可引用。

**`run:*`（跨域运行资源：Agent Run / Workflow Run 共用）**

| Action Code | 说明 | 风险 | 备注 |
|---|---|---|---|
| `run:view` | 查看运行元数据 | LOW | |
| `run:create` | 发起运行 | MEDIUM | 与 `agent:execute` / `workflow:execute` 的关系见下 |
| `run:cancel` | 请求取消运行 | MEDIUM | **只代表发出取消意图**，不代表执行已停止 |
| `run:resume` | 恢复运行 | HIGH | 必须重新校验 Checkpoint 与当前授权 |
| `run:view_trace` | 查看运行 Trace | MEDIUM | **分层裁剪**，不含正文 |
| `run:replay` | **死信重放** | **CRITICAL** | 对应权限矩阵 §7.2「死信重放」条目；必须审计 + 审批 |

**`task:*`（平台任务资源）**

| Action Code | 说明 | 风险 | 备注 |
|---|---|---|---|
| `task:view` | 查看平台任务 | LOW | |
| `task:create` | 创建平台任务 | MEDIUM | 一般由业务动作触发，而非直接授予 |
| `task:cancel` | 请求取消任务 | MEDIUM | 同 `run:cancel` 语义 |
| `task:retry` | 人工重试任务 | HIGH | **不得绕过 `UNKNOWN` 核验**（PRD-10 §12-14） |
| `task:resume` | 恢复任务 | HIGH | |
| `task:view_trace` | 查看任务事件与链路 | MEDIUM | |

**关键边界**：

1. **`run:create` ≠ `agent:execute`**：前者是"发起一次运行"的操作权，后者是"使用某个 Agent"的资源权。**两者必须同时满足**。
2. **`run:cancel` 只表达意图**：执行端确认前，状态为 `CANCEL_REQUESTED`；确认后才变 `CANCELED`（PRD-06 §4.7、PRD-10 §8.4）。
3. **`run:replay` 是最高风险动作**：重放死信可能重复外部副作用，必须审批 + 审计 + `UNKNOWN` 核验。
4. **`task:retry` 不得用于绕过核验**：对外部副作用 `UNKNOWN` 的任务，管理员不能用重试按钮跳过核验（PRD-10 §12 第 14 条）。

### 14.6 评估与质量管理（2026-12-14 补充）

> ✅ **补齐 `evaluation:*` 缺口**（`DEP-PRD-061`）。此前 §6 资源类型表已注册 `evaluation`，但动作基线缺失，导致 PRD-11 §29.3 无动作可引用。

| Action Code | 说明 | 风险 | 备注 |
|---|---|---|---|
| `evaluation:view` | 查看评估运行与结果 | LOW | |
| `evaluation:create` | 创建评估运行 | MEDIUM | |
| `evaluation:cancel` | 取消评估运行 | MEDIUM | 同 `run:cancel` 语义：意图 ≠ 已停止 |
| `evaluation:manage_dataset` | 管理数据集与版本 | HIGH | **版本不可变**，误操作破坏历史可比性 |
| `evaluation:manage_evaluator` | 管理评估器与版本 | HIGH | 评估器变更影响结果可复现性 |
| `evaluation:annotate` | 执行人工标注 | MEDIUM | |
| `evaluation:review` | 复核标注与仲裁 | HIGH | |
| **`evaluation:gate`** | **配置与豁免质量门禁** | **CRITICAL** | **决定版本能否发布，风险等同 `role:grant`** |

**关键边界**：

1. **`evaluation:gate` 必须 CRITICAL**——门禁豁免可直接放行不安全版本，是发布链路的最终闸门。
2. **`evaluation:manage_dataset` 是 HIGH 而非 MEDIUM**——数据集版本不可变是评估可复现性的基础，误改会让历史结果失去可比性。
3. **评估权限不自动继承生产资源管理权限**（PRD-11 §4-7）。

### 14.7 运营、监控与审计（2026-12-14 补充）

> ✅ **补齐运营域动作缺口**（`DEP-PRD-066`）。此前 `audit` 仅 `audit:view`，`alert`/`incident`/`slo`/`retention`/`notification` **资源类型与动作均无**——这是本项目迄今最大的单一动作缺口。

**新增资源类型**（补入 §6）：

| `resource_type` | 中文名称 | 所属领域 |
|---|---|---|
| `alert` | 告警规则与实例 | 运营监控 |
| `incident` | 故障事件 | 运营监控 |
| `slo` | 服务质量目标 | 运营监控 |
| `retention` | 数据保留策略 | 数据治理 |
| `notification` | 通知渠道与策略 | 运营监控 |
| `monitor` | 监控查询入口 | 运营监控 |
| `usage` | Usage 账本与用量 | 计费 |
| `price` | 价格版本 | 计费 |
| `budget` | 预算账户/预留/结算 | 计费 |
| `bill` | 供应商账单导入与核对 | 计费 |

**动作基线**：

| Action Code | 说明 | 风险 | 备注 |
|---|---|---|---|
| `audit:view` | 查看审计记录 | MEDIUM | 已有 |
| **`audit:export`** | **导出审计数据** | **HIGH** | **导出行为本身须二次审计**（PRD-12 OPS-REQ-199/208） |
| `alert:view` | 查看告警 | LOW | |
| `alert:manage_rule` | 管理告警规则 | HIGH | 错误规则导致漏报/误报 |
| `alert:acknowledge` | 确认/关闭告警 | MEDIUM | |
| **`alert:silence`** | **告警静默** | **HIGH** | **静默可掩盖真实故障**，运营域最易滥用 |
| `incident:view` | 查看故障事件 | LOW | |
| `incident:manage` | 创建/分派/关闭 Incident | MEDIUM | |
| `slo:view` | 查看 SLO | LOW | |
| `slo:manage` | 管理 SLO 与错误预算 | HIGH | 错误预算影响发布决策 |
| `retention:view` | 查看保留策略 | LOW | |
| **`retention:manage`** | **管理数据保留与清理** | **CRITICAL** | **误删审计数据不可逆**，须审批 + 审计 |
| `monitor:query` | 查询监控数据 | MEDIUM | 受租户隔离约束；**不得直接读业务库** |
| `notification:manage` | 管理通知渠道与策略 | HIGH | 含凭证；Webhook 须防 SSRF |

**关键边界**：

1. **`retention:manage` 必须 CRITICAL**——错误配置导致审计记录被清理，**不可恢复**；且 Legal Hold 期间必须拒绝清理（PRD-12 OPS-REQ-228）。
2. **`alert:silence` 必须 HIGH**——静默是「合法掩盖」，若为 LOW 则任何开发者都能让真实故障静默。
3. **`audit:export` 必须 HIGH**——泄露审计记录等于泄露全部操作历史。
4. **`monitor:query` 不自动授予正文访问权**——SRE 能定位 Run，不代表能读其中 Prompt/文档/Conversation（PRD-12 §4-8）。
5. **`notification:manage` 须防 SSRF**——Webhook 目标地址校验，与 `tool` 的 SSRF 防护同源（PRD-07 TOOL-REQ-033）。

### 14.9 计费与用量（2026-12-21 补充）

> 补齐 PRD-16 §19.3 的计费域动作缺口（`DEP-PRD-083`）。2026-12-21 V019 落地预算三表、账单导入/核对三表与账本更正表后，
> 补登 `budget:*` / `bill:*` / `usage:correct`（种子 130→136，资源类型 29→31）。

| Action Code | 说明 | 风险 | 备注 |
|---|---|---|---|
| `usage:view` | 查看 Usage 账本与用量汇总 | LOW | `GET /api/v1/usage/summary`、`GET /api/v1/usage/records` |
| `price:view` | 查看模型价格版本 | LOW | `GET /api/v1/usage/prices` |
| `price:manage` | 管理模型价格版本（创建/发布） | **CRITICAL** | 改价即改全部后续账单；历史账本已绑定价格快照不受影响（PRD-16 FR-16-004 约束 6） |
| `budget:view` | 查看预算账户与预留 | LOW | `GET /api/v1/budgets` |
| `budget:manage` | 管理预算账户/预留/结算 | HIGH | 预留失败不得继续启动受预算控制的运行 |
| `bill:view` | 查看供应商账单与核对结果 | LOW | `GET /api/v1/bills/imports` |
| `bill:import` | 导入供应商账单 | HIGH | 导入批次保留原始引用+摘要，同批不重复导入 |
| `bill:reconcile` | 处理账单差异 | HIGH | 只更新核对状态，**不覆盖正式 Usage Ledger** |
| `usage:correct` | 人工修正 Usage 账本 | **CRITICAL** | append-only + 审计；不改写历史账本（PRD-16 FR-16-013） |

**关键边界**：

1. `price:manage` 必须 CRITICAL——错误价格会污染所有后续账单，只能新增版本+更正记录补救（PRD-16 FR-16-013）。
2. `usage:view` 不自动授予跨租户统计（`usage:view_all_tenants` 未登记，跨租户须独立授权）。
3. 价格版本发布后不可原地修改；新价格 = 新版本（DB-008 §13.3）。

### 14.8 统一动作的边界

1. `prompt:view` **不自动包含** `prompt:view_content`。
2. `document:view` **不自动包含** `document:download`。
3. `generation:build` **不自动包含** `generation:publish`。
4. `generation:publish` **不自动包含** `generation:rollback`。
5. `retrieval:test` **不自动包含**生产 `retrieval:execute`。
6. `provider:view` **不自动包含**秘密读取。
7. `permission:grant` **不自动允许**授予比操作者自身更高的权限。

---

## 15. 后续业务模块的动作注册规则

### 15.1 Agent

建议动作：`agent:view` / `agent:create` / `agent:update` / `agent:publish` / `agent:disable` / `agent:rollback` / `agent:execute` / `agent:view_trace`

> Tool 调用必须**另外**检查 `tool:execute` 和对应 Tool 资源范围。
> **不能因为用户拥有 `agent:execute` 就自动拥有 Agent 绑定的所有工具权限。**

### 15.2 Tool

建议动作：`tool:view` / `tool:create` / `tool:update` / `tool:publish` / `tool:disable` / `tool:execute` / `tool:approve` / `tool:view_trace`

> **READ、WRITE、APPROVAL_REQUIRED 是 Tool 的风险或副作用标签，不是 Action。**
> 实际执行还必须满足用户权限、Agent 版本绑定、Tool 策略和数据范围的交集。

### 15.3 Workflow

建议动作：`workflow:view` / `workflow:create` / `workflow:update` / `workflow:validate` / `workflow:publish` / `workflow:disable` / `workflow:execute` / `workflow:cancel` / `workflow:resume` / `workflow:view_trace`

> **Workflow 的发布权限不等于运行权限。** 恢复 Run 必须验证原始 Run 和当前授权状态。

### 15.4 RAG

**RAG 不建立独立的 `rag:*` 权限命名体系。** 使用已有资源 Action：

- `retrieval:execute`
- `retrieval:test`
- `retrieval:view_trace`
- `knowledge_base:view`
- `document:view_content`

RAG 对话生成还需要相应 Prompt、Model Version 和调用方资源权限。

### 15.5 后续新增动作

新增 Action 必须说明：

1. 对应 Resource Type。
2. 业务操作定义。
3. **为什么现有 Action 不适用。**
4. 是否有副作用。
5. 风险等级。
6. 支持的 Scope。
7. 是否允许 Delegation。
8. 是否需要审批。
9. 是否必须审计。
10. 对旧权限和角色的迁移影响。

---

## 16. 审计规范

### 16.1 必须审计的操作

权限授予和撤销、角色创建和修改、Provider 秘密管理、Prompt 发布和回滚、Knowledge Base ACL 修改、Document 删除、Generation 发布和回滚、Agent/Tool/Workflow 发布、高风险工具执行、Approval 创建和消费、跨租户管理、**受保护操作的权限拒绝**。

### 16.2 审计字段

Audit ID / Tenant ID / Subject ID / Action Code / Resource Type / Resource ID / Decision / Policy Result / Risk Level / Approval ID（适用时）/ Run ID（适用时）/ Trace ID / Timestamp / Reason Code。

**不得在普通审计记录中存储 Provider Key、Delegation Token 或完整敏感正文。**

### 16.3 拒绝审计

对于关键安全操作，**DENY 结果必须留下可追溯记录**。审计内容应记录拒绝原因分类，而不是把敏感策略细节暴露给普通用户。

---

## 17. 统一错误分类

| 错误码 | 含义 |
|---|---|
| `AUTHENTICATION_REQUIRED` | 缺少有效身份 |
| `TENANT_MISMATCH` | 租户不匹配 |
| `ACTION_NOT_REGISTERED` | Action 未注册 |
| `ACTION_DISABLED` | Action 已停用 |
| `PERMISSION_DENIED` | 没有相应 Permission |
| `RESOURCE_SCOPE_DENIED` | 资源范围不匹配 |
| `RESOURCE_ACCESS_REVOKED` | 资源访问已撤销 |
| `POLICY_DENIED` | Policy 不允许 |
| `APPROVAL_REQUIRED` | 需要审批 |
| `APPROVAL_INVALID` | 审批票据无效 |
| `APPROVAL_EXPIRED` | 审批票据过期 |
| `APPROVAL_REPLAYED` | 审批票据已使用 |
| `DELEGATION_INVALID` | Delegation 无效 |
| `DELEGATION_EXPIRED` | Delegation 已过期 |
| `DELEGATION_SCOPE_MISMATCH` | Delegation 范围不匹配 |
| `AUTHORIZATION_UNAVAILABLE` | 授权服务不可用 |

> ⚠️ **本表是授权判定 `reasonCode` / 审计 `reason_code` 词汇表，不是 HTTP 错误码**
> （`DEC-API-007` §2.2）。`authorization-check-response.schema.json` 的 `reasonCode` 字段
> 即取此词汇（示例 `RESOURCE_ACCESS_REVOKED`）。按 `error-catalog.yaml` 登记边界
> （只登记跨进程传输的 HTTP 错误码），本表 16 个**不**登记 `contracts/errors/error-catalog.yaml`。
> `DELEGATION_INVALID` / `DELEGATION_EXPIRED` / `APPROVAL_EXPIRED` 3 个与冻结 HTTP 码**同名**
> ——两套命名空间不同（本表值用于 `reasonCode` 字段，不是 `error.code`）。

**错误响应不得泄露其他租户资源是否存在。**

---

## 18. 验收标准

| 编号 | 验收项 |
|---|---|
| AC-01 | 平台不存在同一个 Action Code 对应多个不同业务语义的情况 |
| AC-02 | **新业务 PRD 不得使用独立的 `PROMPT_*`、`KB_*`、`DOC_*` 等新命名体系** |
| AC-03 | 未注册或已停用 Action 不能被授予或执行 |
| AC-04 | 用户只能在被授予的 Tenant 和 Resource Scope 范围内执行操作 |
| AC-05 | Role 只提供 Permission 集合，**不允许角色名称直接作为授权凭据** |
| AC-06 | 未授权、无法判断和租户不匹配均不能放行 |
| AC-07 | 已授予 Permission 但未满足业务 Policy 的操作必须拒绝或要求审批 |
| AC-08 | Python 能验证 Delegation 的签名、有效期、主体、租户、动作和资源范围 |
| AC-09 | Permission Epoch 变化后，旧授权上下文不能继续放行需重新校验的操作 |
| AC-10 | **Python 服务身份不能替代用户 Permission** |
| AC-11 | Approval Ticket 不能被重复消费或参数篡改后继续执行 |
| AC-12 | 高风险操作必须记录操作主体、Action、资源、决策和关联 Trace |
| AC-13 | 日志和 Delegation 中不出现 Provider Key 等秘密明文 |
| AC-14 | 通过资源 ID 猜测、缓存、检索或内部服务调用不能跨 Tenant 访问资源 |
| AC-15 | Prompt/Knowledge Base/Document/Generation/Retrieval 使用同一套 Action 和 Permission 判断规范 |

---

## 19. 与现有 PRD 的统一要求

| 文档 | 必须调整的内容 | 状态 |
|---|---|---|
| PRD-01 | 统一身份、租户、角色、通用 Action 和资源授权模型 | ⏳ 待修订 |
| PRD-02 | Provider/Model/ModelVersion 的 Action 引用统一 | ⏳ 待修订 |
| PRD-03 | `PROMPT_*` → `prompt:*`，区分模板正文与元数据权限 | ⏳ 待修订 |
| PRD-04 | `KB_*`/`DOC_*`/`INDEX_*`/`RETRIEVAL_*` → 统一资源动作；Index Version → `generation` | ⏳ 待修订 |
| PRD-05 | 复用 `retrieval:*`/`knowledge_base:*`/`document:*`，**不创建 `rag:*`** | 未建档 |
| PRD-06 | 使用 `agent:*`，并独立校验 `tool:execute` | ✅ V1.0 |
| PRD-07 | 使用 `tool:*`，副作用标签不作为授权动作 | ✅ V1.0 |
| PRD-08 | 使用 `workflow:*` 和 `run:*`，区分发布/执行/取消/恢复 | ✅ V1.0（`run:*` 于 §14.5 补齐） |
| PRD-09 | 使用 `conversation:*` 与 `run:*`，区分会话元数据与运行 | ✅ V1.0 |
| PRD-10 | 使用 `task:*`，区分创建/取消/重试/恢复 | ✅ V1.0（`task:*` 于 §14.5 补齐） |
| PRD-11 | 使用 `evaluation:*`，区分数据集/评估器/门禁 | ✅ V1.0（`evaluation:*` 于 §14.6 补齐） |
| PRD-12 | 使用 `audit:*`/`alert:*`/`incident:*`/`slo:*`/`retention:*`/`monitor:*` | ✅ V1.0（运营域于 §14.7 补齐） |
| PRD-08 | 使用 `workflow:*` 和 `run:*`，区分发布/执行/取消/恢复 | 未建档 |

> **旧 Action 的映射必须逐项核对，不允许仅依靠字符串替换完成迁移。**

---

## 20. 待评审事项

| # | 事项 | 当前取向 |
|---|---|---|
| 1 | 平台超级管理员是否采用独立的受控 Action 集合 | 待定 |
| 2 | `PLATFORM` Scope 是否允许普通 RBAC 角色使用 | 建议不允许 |
| 3 | `ORGANIZATION`、`TEAM` 是否需要首期实现 | 建议 P1 |
| 4 | 资源 ACL 的显式拒绝规则是否优先于继承授权 | 建议优先 |
| 5 | 是否支持临时 Permission 和自动过期 | 建议支持（对应 Break-glass） |
| 6 | Permission Epoch 是否分为 Tenant/User/Resource 多级版本 | 待定 |
| 7 | Delegation 是否需要支持父子委托和委托深度 | 建议 P1 |
| 8 | 哪些 HIGH 操作必须强制审批 | 待定 |
| 9 | CRITICAL 操作是否必须双人审批 | 待定 |
| 10 | 审计数据的留存周期和查询权限 | 待定（见 PRD-01） |
| 11 | **旧 16 个通用 Action 的精确清单和映射关系** | 待核对 PRD-01 |
| 12 | 当前业务动作是否需要进一步拆分为元数据/正文/敏感内容 | 已部分体现（`view` vs `view_content`） |

---

## 21. 当前状态声明

- 本规范为 **AUTH-SPEC-001 V1.0-DRAFT**。
- 统一命名规则和授权模型为后续 PRD 的**建议基线**。
- 初始 Action Registry 为**待评审清单**，不代表已经完成数据库注册。
- **旧 PRD 的历史 Action 尚未完成逐条迁移。**
- 本文**不代表** Java 授权服务或 Python Delegation 校验已经实现。
- **后续 PRD 必须引用本规范，不得自行创建独立权限命名体系。**
- 本规范正式冻结前，新增业务 Action 应先登记并评审。

> **最终目标：全平台只有一套 Action Registry、一套 Permission 模型、一套 Policy 判断规范和一套 Delegation 契约。**

---

## 22. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| V1.0 | 2026-12-14 | 建立；统一 `resource_type:operation` 命名、Action Registry 注册机制、Permission/Policy/Approval 三分离、Delegation 契约、Permission Epoch、初始动作基线（平台 18 / 模型 11 / Prompt 13 / 知识库 22） |
| V1.1 | 2026-12-14 | 补齐三类规范缺口：§14.5 `run:*`(6) + `task:*`(6)；§14.6 `evaluation:*`(8)；§14.7 运营域 14 动作 + 6 个新资源类型（`alert`/`incident`/`slo`/`retention`/`notification`/`monitor`）。关键风险定级：`evaluation:gate`/`retention:manage` = CRITICAL，`alert:silence`/`audit:export` = HIGH 
| V1.2 | 2026-12-16 | §17 加注：本表为授权判定 `reasonCode` / 审计 `reason_code` 词汇，**非 HTTP 错误码**、不登记 `error-catalog.yaml`；3 个与冻结码同名已标注（`DEC-API-007` §2.2） |
| V1.3 | 2026-12-17 | §14.1 新增 `member:*` 4 动作（`member:view`/`member:invite`/`member:disable`/`member:remove`），补 PRD01-008/009/010 成员管理动作（`DEC-DB-006`） |
| V1.4 | 2026-12-21 | §6 增 `usage`/`price` 资源类型；§14.9 补 3 个计费动作（`usage:view`/`price:view`/`price:manage`），对齐 PRD-16 §19.3 与已实现能力；种子 127→130 ||