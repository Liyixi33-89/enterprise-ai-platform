# ADR-206：mTLS 服务身份与短期 Delegation 授权上下文设计

| 属性 | 内容 |
|---|---|
| ADR 编号 | ADR-206 |
| 项目 | 企业级 AI Agent / RAG 平台 |
| 架构基线 | V2.0-DUAL |
| 文档治理版本 | V3.0 |
| 决策主题 | 服务身份认证、mTLS、Delegation |
| 决策状态 | `CONFIRMED` |
| 文档状态 | `DRAFT` |
| 实现状态 | `NOT_VERIFIED` |
| 验收状态 | `NOT_ACCEPTED` |
| ADR 生命周期 | `OPEN` |
| 关联 ADR | ADR-201、ADR-202、ADR-204、ADR-205、ADR-207～ADR-212 |

## 1. 背景与问题

平台采用 Java Platform + Python AI Engine 双后端架构。

两个后端分别承担不同的权威职责：

- Java Platform：用户身份、租户、RBAC、资源授权、审批、Task、审计和计量治理。
- Python AI Engine：模型调用、RAG、Agent Runtime、Tool Runtime、Workflow Runtime 和 Execution。

浏览器只能访问 Java Platform 公网 API，Python API 只允许受信任的后端服务访问。

但是，Java 将任务委托给 Python 执行时，会产生一个重要问题：

**Python 如何确认请求来自可信 Java 服务，同时知道这次执行代表哪个用户、属于哪个租户、允许执行哪些操作？**

仅验证服务身份是不够的，例如：

```text
Java Platform
    |
    | mTLS 认证成功
    v
Python AI Engine
    |
    | 执行某个 Tool
    v
外部系统
```

mTLS 只能证明对端持有合法服务证书，不能自动证明：

- 当前请求代表哪个用户。
- 用户属于哪个租户。
- 用户是否有权使用这个 Agent。
- 当前 Run 是否允许调用这个 Tool。
- 当前请求是否经过必要审批。
- 当前操作是否超出了用户原始授权范围。

如果 Python 仅凭 Java 服务身份就执行所有操作，会产生服务身份权限过大的问题。

因此必须将以下两个概念分开：

1. **Service Identity：服务身份**，证明调用者是谁。
2. **Delegation：委托授权上下文**，说明服务代表谁执行、允许做什么。

## 2. 决策目标

本 ADR 需要建立统一的内部服务信任与委托授权机制。

具体目标：

1. Java 与 Python 内部服务调用必须进行双向身份认证。
2. 内部服务身份必须与用户身份分离。
3. Java 必须签发短期 Delegation。
4. Delegation 必须明确租户、主体、资源、操作范围和有效期。
5. Python 必须验证 Delegation，不能信任客户端自行传入的用户信息。
6. Delegation 不得扩大用户原有权限。
7. 不同 Run、Task、Execution 之间不得随意复用授权上下文。
8. 支持过期、撤销、重放防护和权限动态复查。
9. 支持完整审计与调用链追踪。
10. 不允许将长期服务凭据或 Provider Key 暴露给浏览器。

## 3. 决策摘要

```text
Java Platform
  ├── 用户认证、租户识别、资源授权、操作范围判定
  ├── 签发短期 Delegation
  └── mTLS + Delegation
            ↓
Python AI Engine
  ├── 验证 Java 服务身份
  ├── 验证 Delegation
  ├── 执行授权检查
  └── 按受限权限执行 AI Runtime 操作
```

正式决策：

1. 内部服务之间采用 mTLS 双向认证。
2. 服务身份由受信任的证书颁发体系提供。
3. Java Platform 是 Delegation 的签发权威。
4. Delegation 是短期、受限、可审计的委托授权上下文。
5. Python 必须同时验证服务身份与 Delegation。
6. 服务身份不能替代用户授权。
7. Delegation 不得超出用户当前权限和业务操作范围。
8. 高风险操作必须执行额外的运行期授权与 Approval 检查。
9. Delegation 不得被浏览器直接获取或持有。
10. 证书、Delegation、密钥及撤销信息必须纳入生命周期管理。

## 4. 核心概念与职责边界

### 4.1 Service Identity

Service Identity 表示一个后端服务的技术身份，例如：

```text
java-platform
python-ai-engine
python-worker
```

服务身份用于：

- 识别内部调用方。
- 建立可信服务连接。
- 限制允许调用的服务。
- 记录服务级审计。
- 约束内部 API 访问范围。

服务身份不能自动获得用户权限。

### 4.2 User Identity

User Identity 表示真实用户身份，例如 `user_id`、`tenant_id`，其身份由 Java Platform 的认证体系确认。

Python 不得将以下请求头直接视为可信用户身份：

```text
X-User-Id: user-001
X-Tenant-Id: tenant-001
X-Role: ADMIN
```

即使这些字段由 Java 转发，也必须由可信 Delegation 或其他受控授权机制证明其来源。

### 4.3 Delegation

Delegation 是 Java Platform 签发给内部服务的短期授权上下文。

它表达：

> 某个受信任服务，在指定租户、用户、资源、Run 和操作范围内，可以代表该用户执行经过授权的操作。

Delegation 不是：

- 用户登录 Token 的简单转发。
- Java 服务的长期 API Key。
- 永久授权凭证。
- 任意资源访问许可证。
- Approval 的替代物。
- Provider Key。
- Manifest Hash。

### 4.4 三种身份关系

| 身份 | 示例 | 证明内容 |
|---|---|---|
| 用户身份 | `user-001` | 谁发起业务请求 |
| 服务身份 | `java-platform` | 哪个服务正在调用 |
| 委托身份 | `delegation-001` | 服务代表用户执行哪些操作 |

必须保持三者独立。

## 5. 候选方案

| 方案 | 描述 | 问题 |
|---|---|---|
| A | 只使用内网网络隔离 | 无法证明调用方身份 |
| B | 只使用共享 API Key | 密钥泄露后难以精细控制 |
| C | 只使用 mTLS | 只能证明服务身份，无法表达用户授权 |
| D | mTLS + 短期 Delegation | 同时约束服务身份与用户授权 |

**采用方案 D**，理由：

- 服务身份与用户授权分离。
- 支持资源级授权。
- 支持短期授权。
- 支持按操作范围限制权限。
- 支持完整的审计关联。
- 能够满足 Java Platform 与 Python AI Engine 的职责边界。

## 6. mTLS 服务身份认证

### 6.1 决策要求

Java Platform 与 Python AI Engine 的内部服务调用必须采用双向 TLS。要求：

1. 客户端验证服务端证书。
2. 服务端验证客户端证书。
3. 证书必须由受信任的内部 CA 或等效证书体系签发。
4. 必须验证证书有效期。
5. 必须验证证书用途和身份。
6. 必须验证证书吊销或失效状态。
7. 不允许通过关闭证书校验绕过身份认证。
8. 不允许使用自签名但未经信任体系登记的临时证书作为生产身份凭证。

### 6.2 服务身份标识

建议采用统一的服务身份命名，例如：

```text
spiffe://enterprise-ai/platform/java-platform
spiffe://enterprise-ai/engine/python-api
spiffe://enterprise-ai/engine/python-worker
```

这里采用 SPIFFE 风格标识作为身份表达示例，不代表当前已经选定 SPIRE 或其他具体身份基础设施。正式的证书 SAN、身份 URI、CA 层级和证书轮换机制，需要在部署安全设计中冻结。

### 6.3 服务访问白名单

Python 内部 API 必须明确允许调用的服务身份。

| 调用方 | 允许访问范围 |
|---|---|
| Java Platform | 受控的内部业务 API |
| Python Worker | Worker 专用内部 API |
| React Browser | 不允许直接访问 |
| 未登记服务 | 拒绝 |
| 外部未知服务 | 拒绝 |

不能因为请求来自内网就默认信任。

### 6.4 证书生命周期

证书必须支持：

- 自动签发或受控签发。
- 到期前轮换。
- 证书吊销。
- 服务身份变更。
- 紧急失效处理。
- 证书轮换期间的安全过渡。

旧证书失效后，不能继续接受使用旧身份发起的新连接。现有长连接的关闭与重新建立策略需要在部署层进一步明确。

## 7. Delegation 授权模型

### 7.1 签发权威

Java Platform 是 Delegation 的唯一签发权威。Python 不得自行生成代表用户的 Delegation。

Delegation 签发前，Java 必须确认：

1. 用户身份已经验证。
2. 用户所属租户有效。
3. 用户对目标资源具有必要权限。
4. 当前操作属于允许的业务操作。
5. 目标资源未被禁用或删除。
6. 所需 Approval 已满足。
7. 相关安全策略允许该次委托。

其中具体 Approval 规则由 ADR-207 定义。

### 7.2 授权最小化

Delegation 必须遵循最小权限原则。例如用户允许 `Run Agent A`，不能自动推导出：

```text
Read all Agents
Update all Agents
Delete all Knowledge Bases
Execute arbitrary Tools
```

委托权限必须被限制在当前业务操作范围内。

### 7.3 权限收缩

Delegation 可以比用户当前权限更小，但不能比用户当前权限更大。逻辑关系：

```text
P_delegation ⊆ P_user ∩ P_resource ∩ P_operation
```

其中：

- `P_delegation`：委托权限。
- `P_user`：用户当前权限。
- `P_resource`：目标资源授权范围。
- `P_operation`：本次业务操作允许范围。

最终授权还需要考虑 Approval、策略约束和运行期状态。

## 8. Delegation 数据结构

### 8.1 逻辑字段

以下是建议的 Delegation 逻辑字段，不是最终 JWT Claim Schema。

> ⚠️ **2026-12-14 修订（DEC-AUTH-001 / DEC-AUTH-002）**：本节为**全平台 Delegation 字段唯一真源**。
>
> **命名风格裁定（`DEC-AUTH-002`）**：Delegation Token 内部**统一使用 `snake_case`**。
> API 契约 §79 使用的 camelCase（`tenantId`/`runId`/`allowedActions`/`resourceScopes`/`authEpoch`）**必须在传输层显式声明映射**，不能靠约定俗成——否则 Java ↔ Python 跨语言解析会失败或静默丢字段。
>
> 原表缺少 **`auth_epoch` / `permission_epoch`** —— 缺失将导致撤权后旧 Delegation 仍可用（越权窗口）。已补入。
> `resource_type` + `resource_id` 单资源模型**无法表达检索类多资源授权**（一次检索需 KB + 文档集合），已扩展为 `resources` 数组。原单资源字段保留为兼容说明。

| 字段 | 含义 | 必要性 | 本次修订 |
|---|---|---|---|
| `iss` | 签发方 | 必须 | — |
| `sub` | 用户主体 | 必须 | — |
| `aud` | 目标服务 | 必须 | — |
| `jti` | 唯一凭证 ID | 必须 | — |
| `iat` | 签发时间 | 必须 | — |
| `nbf` | 生效时间 | 建议 | — |
| `exp` | 过期时间 | 必须 | — |
| `tenant_id` | 租户 ID | 必须 | — |
| `actor_service` | 代表用户执行的服务 | 必须 | — |
| `resources` | **资源授权数组**（`[{resource_type, resource_id, actions?}]`） | 必须 | ✅ **新增**，取代单资源模型 |
| `actions` | 全局允许的操作集合 | 必须 | — |
| `run_id` | 关联 Run | 按场景 | — |
| `platform_task_id` | 关联 Platform Task | 按场景 | — |
| `manifest_hash` | 绑定 Manifest Hash | 按场景 | — |
| `approval_ref` | 审批引用 | 按场景 | — |
| `scope` | 更细粒度操作范围 | 按场景 | — |
| `trace_id` | 链路追踪 ID | 建议 | — |
| `auth_epoch` | **授权版本**（RBAC/ACL 变更时递增） | **必须** | ✅ **新增（关键）** |
| `permission_epoch` | **权限版本**（主体权限变更时递增） | **必须** | ✅ **新增（关键）** |
| `delegation_depth` | 委托深度（防无限链式委托） | 按场景 | ✅ 新增 |
| `parent_jti` | 父委托 `jti` | 按场景 | ✅ 新增 |

**兼容说明**：原 `resource_type` + `resource_id` 单资源字段，等义于 `resources` 长度为 1 的情形。**新实现必须使用 `resources` 数组**。

注意：

- 字段命名是逻辑定义。
- 是否使用 JWT、PASETO 或其他 Token 格式尚待正式技术选型。
- Token 的签名算法、密钥管理、编码和序列化规则不得在没有安全评审的情况下直接冻结。
- `manifest_hash` 用于绑定配置快照，不代表配置本身具有授权。
- `approval_ref` 只表示关联审批记录，不代表 Approval 可以绕过 Java 的权威校验。
- **`auth_epoch` / `permission_epoch` 缺失时，任何签名有效的 Delegation 都会在撤权后继续通过校验——这是越权窗口，不是性能问题。**

### 8.1.1 为什么必须有两个 Epoch

| 场景 | 哪个 epoch 变化 | 若不校验的后果 |
|---|---|---|
| 用户被移出角色 | `permission_epoch` | 旧 Delegation 继续放行该用户的操作 |
| 文档 ACL 被撤销 | `auth_epoch` | 旧 Delegation 继续返回已撤权文档的检索结果 |
| 租户级策略收紧 | 两者皆变 | 收紧策略对在途任务不生效 |

**校验规则**：Python 在**每个受保护动作前**比对 Delegation 中的 epoch 与 Java 当前 epoch；不一致即拒绝并要求重新签发。**不能只依赖 `exp` 过期**。

### 8.2 示例

以下仅用于解释授权上下文的含义，不代表最终 Token 格式。

```json
{
  "iss": "java-platform",
  "sub": "user-001",
  "aud": "python-ai-engine",
  "jti": "delegation-001",
  "iat": 1797200000,
  "exp": 1797200300,
  "tenant_id": "tenant-001",
  "actor_service": "java-platform",
  "resources": [
    { "resource_type": "AGENT", "resource_id": "agent-001" }
  ],
  "actions": ["run:create", "run:execute"],
  "auth_epoch": 42,
  "permission_epoch": 17,
  "run_id": "run-001",
  "platform_task_id": "task-001",
  "manifest_hash": "sha256:..."
}
```

该示例表达：

- 用户 `user-001`。
- 租户 `tenant-001`。
- Java Platform 代表用户发起调用。
- 目标服务为 Python AI Engine。
- 仅允许执行指定 Agent 的指定操作。
- 授权与具体 Run、Task 和 Manifest 关联。
- 授权具有明确有效期。
- **授权绑定 `auth_epoch=42` / `permission_epoch=17`，任一 epoch 变化即失效。**

**多资源示例（RAG 检索场景）**：

```json
{
  "resources": [
    { "resource_type": "knowledge_base", "resource_id": "kb-001" },
    { "resource_type": "generation", "resource_id": "gen-007" }
  ],
  "actions": ["retrieval:execute"],
  "auth_epoch": 42,
  "permission_epoch": 17
}
```

> 检索场景需要的资源授权**天然是多条的**（KB + Generation + 可达文档集合）。单资源模型表达不了，这正是引入 `resources` 数组的原因。

## 9. Delegation 有效期与生命周期

### 9.1 短期有效

| 参数 | 建议值 | 说明 |
|---|---|---|
| 常规 Delegation TTL | 5 分钟 | 初始设计值 |
| 最大有效期 | 10 分钟 | 上限建议 |
| 时间偏差容忍 | 30 秒 | 初始设计值 |
| 长任务续期 | 重新授权 | 不无限延长旧 Token |

以上数值是建议基线，尚未经过负载、安全和长任务场景验证，不能直接标记为最终生产参数。

### 9.2 为什么不能使用长期 Token

长期 Delegation 一旦泄露，攻击者可能在较长时间内持续利用其权限。短期 Token 可以降低：

- 泄露影响范围。
- 重放攻击窗口。
- 权限撤销延迟。
- 服务异常导致的授权持续时间。

### 9.3 长任务处理

AI Agent 或 Workflow 可能持续运行较长时间。不能为了支持长任务而签发一个数小时甚至数天有效的 Delegation。

```text
Run 创建
    ↓
短期 Delegation
    ↓
Python Execution
    ↓
授权上下文即将过期
    ↓
向 Java 请求续期或重新授权
    ↓
Java 重新核验当前权限
    ↓
签发新的短期 Delegation
```

重新签发时必须重新评估：用户当前权限、租户状态、资源状态、Run 状态、当前操作范围、Approval 状态与相关安全策略。不得仅凭旧 Delegation 自动续期。

## 10. Java → Python 调用流程

### 10.1 普通内部调用

```text
Browser
   │ 用户请求
   v
Java Platform
   │ 认证用户 / 校验租户 / 校验资源权限 / 确定操作范围
   │ 签发 Delegation
   │ mTLS + Delegation
   v
Python AI Engine
   │ 验证 Java 服务证书 / 验证 Delegation / 验证目标服务
   │ 验证有效期 / 验证操作范围
   v
执行业务操作
```

### 10.2 Run 创建调用

```text
用户发起 Run
    ↓
Java Platform
    ├── 验证用户身份
    ├── 验证租户与资源权限
    ├── 检查 Manifest Hash
    ├── 检查 Approval 要求
    ├── 创建 Platform Task
    ├── 签发短期 Delegation
    └── 生成受控执行命令
             ↓
       Python AI Engine
             ├── 验证 mTLS
             ├── 验证 Delegation
             ├── 核验 Run / Task 关联
             ├── 核验 Manifest Hash
             ├── 检查运行期权限
             └── 创建 Python Execution
```

注意：

- Java Platform Task 与 Python Execution 是不同实体。
- Delegation 只用于证明此次委托授权。
- Outbox/Inbox、消息投递、幂等和任务抢占规则由 ADR-208 定义。

### 10.3 Python → Java 调用

Python 在需要向 Java 查询授权、上报运行事实或申请新的执行上下文时，也必须通过 mTLS 验证服务身份。

但必须区分：**Python 服务身份不代表用户拥有 Java 管理权限。**

例如，Python 可以按照受控接口上报 Execution 状态，但不能因为拥有合法服务证书就任意：

- 修改用户角色。
- 修改 Agent 配置。
- 修改租户权限。
- 创建管理员。
- 发布 Agent。
- 直接消费 Approval。

具体接口仍需由 Java 端进行调用方身份、接口权限和业务状态校验。

## 11. Python Delegation 验证规则

### 11.1 服务身份检查

- mTLS 客户端证书有效。
- 证书签发者可信。
- 服务身份在调用白名单内。
- 证书未过期或吊销。
- 当前接口允许该服务身份访问。

### 11.2 Delegation 检查

- 签发方是可信 Java Platform。
- Token 完整性验证通过。
- `aud` 与当前服务匹配。
- `iat`、`nbf`、`exp` 合法。
- Token 未过期。
- `tenant_id` 与目标资源归属一致。
- `resource_id` 与当前操作目标一致。
- `actions` 包含当前操作。
- `actor_service` 与经过 mTLS 验证的服务身份匹配。
- `jti` 满足重放防护要求。
- Run、Task、Manifest 关联信息一致。

### 11.3 运行期检查

对于高风险或动态权限敏感操作，还必须检查：

- 当前资源是否仍然有效。
- 当前租户是否仍然有效。
- 当前用户是否仍具有所需权限。
- Approval 是否仍然满足要求。
- 当前 Tool 是否仍然允许执行。
- Key Lease 是否有效。
- RAG ACL 是否允许访问。
- 是否触发资源、预算或速率限制。

如果关键授权信息无法验证，应采取 fail-closed 策略。

## 12. 防止伪造、重放与权限扩大

### 12.1 Token 伪造

必须验证 Token 的完整性和签发来源，不能只解码 JWT 就认定其可信。

如果最终采用 JWT，需要严格限制：允许的签名算法、签发密钥来源、`iss`、`aud`、`exp`、`nbf`、`kid`、密钥轮换策略。具体实现由后续安全技术规范冻结。

### 12.2 重放攻击

每个 Delegation 必须具有唯一 `jti`。对于一次性命令或高风险操作，应设计消费记录或等效防重放机制。

必须区分：

- HTTP 请求重试。
- 消息重复投递。
- 同一 Delegation 重复使用。
- 同一 Run 的合法多阶段执行。

不能简单地将所有重复请求都视为攻击，否则会破坏正常重试和幂等机制。

### 12.3 权限扩大

Python 不得自行增加 Delegation 中的操作范围。例如 Delegation 允许 `run:create` 与 `tool:execute:tool-001`，不能自动推导出：

```text
tool:execute:*
knowledge:read:*
tenant:admin
```

### 12.4 混淆代理身份

必须防止 Python 将服务身份误当作用户身份。例如：

```text
mTLS 身份 = java-platform
Delegation 主体 = user-001
```

两者必须同时成立：

- 服务身份合法但 Delegation 无效 → 拒绝执行。
- Delegation 看起来合法但 mTLS 服务身份不符合要求 → 拒绝执行。

## 13. Delegation 撤销与权限变化

短期 Token 不代表完全不需要撤销机制。以下情况需要考虑立即或尽快阻止相关操作：

- 用户被禁用。
- 租户被停用。
- 资源权限被撤销。
- Agent 被禁用。
- Tool 被禁用。
- Approval 被撤销或失效。
- Run 被取消。
- 发现 Token 泄露。
- 服务证书被吊销。

### 13.1 撤销策略

| 场景 | 处理方式 |
|---|---|
| 用户被禁用 | 拒绝后续授权与续期 |
| 租户被停用 | 拒绝租户相关执行 |
| Run 取消 | 阻止后续受保护操作 |
| Approval 撤销 | 阻止尚未授权的高风险操作 |
| Token 泄露 | 撤销或拒绝相关 Delegation |
| 服务证书泄露 | 吊销证书并阻止服务访问 |
| Tool 权限变化 | 执行前动态复查 |

### 13.2 撤销实现方式

可以组合使用：

1. 短期 Token 自然过期。
2. `jti` 撤销列表。
3. 运行期授权查询。
4. Run 状态检查。
5. 服务证书吊销。
6. 受控事件通知。

最终采用哪种组合，需要结合运行时延迟、系统可用性和安全等级确定。

### 13.3 授权服务不可用

当关键授权信息不可获取时：

- 不得默认授权成功。
- 不得将缓存中的旧授权无限期延长。
- 不得通过服务身份绕过用户授权。
- 不得将权限查询失败解释为权限仍然有效。

应拒绝新的高风险操作，并按运行状态执行受控暂停、拒绝或中止。

## 14. 与 ADR-205 Manifest 的关系

ADR-205 负责配置快照一致性；ADR-206 负责服务身份与运行期委托授权。两者不能混为一谈。

| 项目 | ADR-205 | ADR-206 |
|---|---|---|
| 核心对象 | Manifest | Delegation |
| 解决问题 | 配置是否一致 | 调用是否可信、操作是否被授权 |
| 生命周期 | 随发布版本冻结 | 短期有效 |
| 是否不可变 | 已发布快照不可变 | Token 本身不可篡改，但授权会过期或撤销 |
| 是否证明来源 | 不单独证明 | 通过可信签发和服务认证建立 |
| 是否代表用户 | 否 | 是 |
| 是否包含权限 | 策略引用或摘要 | 本次委托的具体权限范围 |

Run 执行时必须同时满足：

```text
Manifest Hash 正确
        AND
mTLS 服务身份可信
        AND
Delegation 有效
        AND
运行期授权允许
        AND
Approval 条件满足
```

以上条件缺一不可。

## 15. 密钥管理与安全边界

### 15.1 mTLS 证书私钥

- 私钥不得进入浏览器。
- 私钥不得提交到 Git。
- 私钥不得写入普通日志。
- 应使用受控 Secret Store 或等效密钥管理设施。
- 生产环境应限制私钥读取权限。
- 证书必须支持轮换和吊销。

### 15.2 Delegation 签名密钥

Java Platform 负责 Delegation 签发，因此签名密钥必须由受控安全设施管理。要求：

- 私钥不能写入普通配置文件。
- 私钥不能进入前端。
- Python 只持有验证所需的公钥或受控验证能力。
- 支持密钥轮换。
- 支持密钥 ID。
- 支持旧密钥过渡验证。
- 发生泄露时能够停止信任旧密钥。

具体 KMS、HSM、密钥轮换周期和算法参数需要安全专项设计确认。

### 15.3 Provider Key

Provider Key 不属于 Delegation，Delegation 不得包含 Provider Key 明文。Provider Key 的存储、解密、租约和使用规则由 ADR-209 定义。

### 15.4 浏览器边界

浏览器不得持有：

- mTLS 私钥。
- Java 服务身份凭证。
- Python 内部 API Token。
- Delegation Token。
- Delegation 签名私钥。
- Provider Key。
- 数据库凭据。

React 只通过 Java Platform 公网 API 发起业务请求。

## 16. 审计与可观测性

所有 Delegation 签发、验证、拒绝和撤销事件必须可以审计。

| 字段 | 说明 |
|---|---|
| `trace_id` | 全链路追踪 ID |
| `request_id` | 请求 ID |
| `tenant_id` | 租户 ID |
| `user_id` | 用户主体 |
| `actor_service` | 调用服务 |
| `target_service` | 目标服务 |
| `delegation_jti` | Delegation 唯一 ID |
| `resource_type` | 资源类型 |
| `resource_id` | 资源 ID |
| `action` | 请求操作 |
| `run_id` | Run ID |
| `platform_task_id` | Java Task ID |
| `execution_id` | Python Execution ID |
| `manifest_hash` | 配置快照 Hash |
| `auth_decision` | 授权结果 |
| `deny_reason` | 拒绝原因 |
| `certificate_identity` | mTLS 服务身份 |
| `timestamp` | 事件时间 |

严禁记录：

- 完整 Delegation Token。
- 私钥。
- Provider Key 明文。
- 用户敏感输入全文（除非有明确的数据治理依据）。

审计记录必须能够区分：认证失败、Delegation 无效、权限不足、Approval 不满足、资源状态异常、运行期策略拒绝。

## 17. 异常场景与处理

| 异常场景 | 处理方式 |
|---|---|
| mTLS 握手失败 | 拒绝连接 |
| 客户端证书过期 | 拒绝访问 |
| 服务身份不在白名单 | 拒绝访问 |
| Delegation 签名错误 | 拒绝请求 |
| Delegation 过期 | 拒绝请求，重新授权 |
| `aud` 不匹配 | 拒绝请求 |
| `tenant_id` 不匹配 | 拒绝请求并审计 |
| `resource_id` 不匹配 | 拒绝请求 |
| 操作不在授权范围 | 拒绝请求 |
| `jti` 重放风险 | 按操作幂等及防重放策略拒绝或核验 |
| 用户权限已撤销 | 拒绝新的受保护操作 |
| Approval 不满足 | 拒绝对应高风险操作 |
| 授权查询不可用 | 关键操作 fail-closed |
| 签名密钥轮换 | 按受控公钥版本策略验证 |
| 证书吊销 | 拒绝后续连接或调用 |

## 18. 验收标准

以下为后续工程实施验收要求。

### 18.1 mTLS 验收

- [ ] Java → Python 双向证书认证成功。
- [ ] Python → Java 双向证书认证成功。
- [ ] 未登记服务证书无法访问内部 API。
- [ ] 过期证书被拒绝。
- [ ] 吊销证书被拒绝。
- [ ] 证书轮换期间不出现未经授权的访问。
- [ ] 浏览器无法直接访问 Python 内部 API。

### 18.2 Delegation 验收

- [ ] 只有 Java Platform 可以签发 Delegation。
- [ ] Token 伪造无法通过验证。
- [ ] Token 过期后无法继续使用。
- [ ] `aud` 不匹配时拒绝。
- [ ] `tenant_id` 不匹配时拒绝。
- [ ] `resource_id` 不匹配时拒绝。
- [ ] 操作超出授权范围时拒绝。
- [ ] 服务身份与 Delegation 不匹配时拒绝。
- [ ] Delegation 无法扩大用户原始权限。
- [ ] 不同 Run 之间不能随意复用授权上下文。

### 18.3 动态授权验收

- [ ] 用户权限撤销后，后续受保护操作被拒绝。
- [ ] 租户停用后，相关操作被拒绝。
- [ ] Run 取消后，不允许继续执行受保护操作。
- [ ] Approval 未满足时，高风险操作被阻止。
- [ ] Key Lease 失效时，不得绕过密钥授权。
- [ ] RAG ACL 拒绝时，不得通过 Delegation 绕过过滤。

### 18.4 审计验收

- [ ] 能查询 Delegation 签发记录。
- [ ] 能查询 Delegation 验证记录。
- [ ] 能查询授权拒绝原因。
- [ ] 能关联 Run、Task、Execution。
- [ ] 不记录完整 Token 或密钥。
- [ ] 审计事件能够跨 Java 与 Python 关联。

## 19. 待解决问题与阻塞项

以下是建议临时编号，尚未证明已经进入正式问题台账。

| 编号 | 问题 | 优先级 | 关闭条件 |
|---|---|---|---|
| BLOCK-ADR206-001 | mTLS 身份体系尚未正式选型 | P0 | 完成 CA / SPIFFE 等方案评审 |
| BLOCK-ADR206-002 | 服务证书 SAN 与身份映射规则未冻结 | P0 | 完成证书身份规范 |
| BLOCK-ADR206-003 | Delegation Token 格式未冻结 | P0 | 完成 Token 技术选型 |
| BLOCK-ADR206-004 | Delegation Claim Schema 未冻结 | P0 | 完成字段级 Schema 评审 |
| BLOCK-ADR206-005 | Delegation 签名算法和密钥管理方案未冻结 | P0 | 完成安全专项设计 |
| BLOCK-ADR206-006 | TTL 和续期参数未经过测试 | P1 | 完成安全与长任务测试 |
| BLOCK-ADR206-007 | `jti` 防重放及消费策略未冻结 | P0 | 完成幂等与重放协议 |
| BLOCK-ADR206-008 | Token 撤销和权限变化传播机制未冻结 | P0 | 完成撤销方案及延迟指标 |
| BLOCK-ADR206-009 | Java 授权查询不可用时的降级策略待细化 | P0 | 完成 fail-closed 设计 |
| BLOCK-ADR206-010 | Python Worker 多阶段执行的 Delegation 续期机制待确认 | P1 | 完成长任务状态机设计 |
| BLOCK-ADR206-011 | Delegation 与 Approval 的字段关联待 ADR-207 确认 | P0 | 完成审批关联契约 |
| BLOCK-ADR206-012 | Delegation 与 Task / Execution 的关联待 ADR-208 确认 | P0 | 完成消息与任务契约 |

特别注意：TTL 的建议数值、Token 示例字段和身份标识格式都不能直接当作生产实现结论。

## 20. 对其他架构文档的影响

| 文档 / ADR | 影响内容 |
|---|---|
| ADR-201 | Java 与 Python 权威职责边界 |
| ADR-202 | 服务部署、网络与身份隔离 |
| ADR-203 | 双数据库账号和权限隔离 |
| ADR-204 | 公网入口与内部 API 边界 |
| ADR-205 | Manifest 来源可信及 Hash 一致性 |
| ADR-207 | Approval 与 Delegation 的关联 |
| ADR-208 | Task、Outbox、Execution 与授权上下文传递 |
| ADR-209 | Key Lease 与 Delegation 的边界 |
| ADR-210 | RAG ACL 的运行期授权 |
| ADR-211 | Workflow 多节点执行的授权范围 |
| ADR-212 | Run API、SSE 与运行期权限变化 |

必须同步更新：

1. 系统架构设计：增加服务身份与 Delegation 信任链。
2. Java-Python 职责边界：明确 Java 是 Delegation 唯一签发方。
3. 安全架构文档：增加证书、签名密钥、Token 生命周期。
4. API 契约：增加 Delegation 传递和验证规则。
5. Task / Execution 文档：增加授权上下文关联。
6. Approval 文档：区分审批记录和委托授权。
7. Tool 文档：增加操作范围和动态授权检查。
8. Workflow 文档：增加多阶段执行授权续期规则。
9. 运维文档：增加证书轮换、吊销、密钥轮换与应急处置。
10. 测试规范：增加伪造、重放、越权、撤销和跨租户测试。

## 21. 决策状态与生命周期

| 状态维度 | 当前状态 | 说明 |
|---|---|---|
| 架构决策 | `CONFIRMED` | 沿用 mTLS + 短期 Delegation 原则 |
| ADR 文档 | `DRAFT` | 本次形成初稿 |
| 技术方案评审 | `PENDING` | 证书、Token、撤销方案待评审 |
| 实现状态 | `NOT_VERIFIED` | 没有实现证据 |
| 测试状态 | `NOT_VERIFIED` | 没有测试报告 |
| 业务验收 | `NOT_ACCEPTED` | 没有验收证据 |
| 阻塞项 | `OPEN` | 等待登记和处理 |
| ADR 生命周期 | `OPEN` | 尚未关闭 |

### 决策历史

| 时间 | 变更 |
|---|---|
| V2.0-DUAL 阶段 | 确认 mTLS + 短期 Delegation 原则 |
| 2026-12-14 | 形成 ADR-206 初稿，补充身份分离、最小权限、有效期、撤销与防重放规则 |
| 2026-12-14 | 文档入库建档；整理渲染残留（粗体转标题、LaTeX 公式转等宽文本），内容未增删 |

## 22. 最终决策结论

ADR-206 正式明确：

1. Java 与 Python 内部服务调用采用 mTLS 双向认证。
2. 服务身份与用户身份必须分离。
3. Java Platform 是 Delegation 唯一签发权威。
4. Delegation 必须短期、受限、可审计。
5. Python 必须同时验证 mTLS 服务身份和 Delegation。
6. Delegation 不能扩大用户当前权限。
7. 长任务必须重新进行授权，不能无限延长旧 Token。
8. 高风险操作必须执行动态授权和 Approval 检查。
9. Token、证书和签名密钥必须具备完整生命周期管理。
10. 服务身份认证不能替代用户授权。

**本 ADR 形成的是架构决策与设计初稿，不代表证书体系、Token 协议或生产授权链路已经实现。**