# Security 契约索引

> **机器可读真源在** `contracts/security/`。本目录只放说明与索引。
>
> 真源设计：`CONTRACT-003`（Delegation/授权上下文）、`CONTRACT-004`（Manifest）、`CONTRACT-005`（Tool 策略）

## 九个安全结构（**不得合并成一个大 JSON**）

| 编号 | 文件 | 签发/产生方 | 生命周期 | 可重放 | 失效方式 | 状态 |
|---|---|---|---|---|---|---|
| SC-001 | `delegation.schema.json` | Java | 短期（分钟级） | ✅ | 过期 / 撤权 / Epoch 变化 | ✅ `VALIDATED` |
| SC-002 | `authorization-context.schema.json` | Python 组合得出 | 即时（每次评估） | ✅ | 版本过期（`STALE`） | ✅ `VALIDATED` |
| SC-003 | `authorization-check-request.schema.json` | Python | 单次请求 | — | — | ✅ `VALIDATED` |
| SC-004 | `authorization-check-response.schema.json` | Java | 单次响应 | — | — | ✅ `VALIDATED` |
| SC-005 | `service-identity.schema.json` | mTLS 证书 / 工作负载身份 | 连接期 | ✅ | 证书失效 | ✅ `VALIDATED` |
| SC-006 | `approval-ticket.schema.json` | Java | **一次性** | ❌ **否** | CAS 消费 | ✅ `VALIDATED`（待 CONTRACT-010 细化） |
| SC-007 | `validation-receipt.schema.json` | Python Engine | 短期 | ✅ | 过期 / contentHash 不符 | ✅ `VALIDATED` |
| SC-008 | `manifest.schema.json` | Java | **不可变** | ✅（只读） | 版本被替换（旧版可审计） | ✅ `VALIDATED` |
| SC-009 | `tool-policy.schema.json` | Java | 版本化（不可原地改） | ✅（只读） | PolicyVersion 被新版本替换 | ✅ `VALIDATED` |
| SC-016 | `auth-reason-codes.yaml` | 契约词表 | 受控枚举词表（1 ALLOW + 16 DENY） | ✅ | `DEC-API-008` 与 `SC-004` 同步 | ✅ `VALIDATED` |

### 三者之间的关系

```
Delegation.manifestHash
        ↓ 指向
Manifest（SC-008）—— 冻结配置，不冻结授权
        ↓ 引用
ToolPolicy（SC-009）—— 决定某个 Action 能否执行
        ↓ 高风险时
ApprovalTicket（SC-006）—— 一次性消费，绑定 argsHash
```

| 结构 | 核心职责 | 关键约束 |
|---|---|---|
| **Manifest** | 单次 Run 的配置快照 | **不可原地修改**；只证明配置身份，不证明授权 |
| **ToolPolicy** | 某 Action 的判定输入 | 风险等级**不得由模型降低**；R3 强制审批 |
| **ApprovalTicket** | 高风险动作的人工批准 | **一次性**，绑定 `argsHash` / `resourceScopeHash` |

### 为什么不能合并

| 维度 | Delegation | Approval Ticket | Manifest | ToolPolicy |
|---|---|---|---|---|
| 签发方 | Java | Java | Java | Java |
| 生命周期 | 短期 | **一次性** | **不可变** | 版本化 |
| 可重放 | 是 | **否** | 是（只读） | 是（只读） |
| 版本策略 | 每次执行新签 | 每次审批新签 | 一 Run 一快照 | 一发布一版本 |

合并会导致：无法独立演进、无法单独审计、一个字段变更牵连全部。

## 核心安全原则（CONTRACT-003 §2）

### 四个概念必须分离

| 概念 | 回答的问题 | 不能替代谁 |
|---|---|---|
| **Service Identity** | 谁在调用 | 不能替代用户授权 |
| **Delegation** | 代表哪个用户、针对哪个 Run、允许做什么 | 不能替代当前授权 |
| **Authorization Context** | 此刻这个动作允不允许 | 不是 Delegation 的替代品 |
| **Approval Ticket** | 这个高风险动作是否已被人工批准 | 不能替代授权检查 |

### 权限取交集

```
P_delegation ⊆ P_user ∩ P_resource ∩ P_operation
```

Tool 可执行权限（`CONTRACT-005` §4.1）：

```
EffectivePermission =
    CurrentUserAuthorization ∩ AgentVersionToolBinding ∩ ToolPolicy
  ∩ DelegationAllowedActions ∩ DelegationResourceScopes
  ∩ CurrentResourceACL ∩ TenantToolPolicy ∩ EnvironmentSecurityPolicy
```

**任何一项不满足都拒绝执行。** 特别地：

- 仅因为 Tool 已绑定 Agent → **不足以**允许执行
- 仅因为 Delegation 含 `tool.execute` → **不足以**访问所有 Tool
- 仅因为历史 Manifest 引用了某 Tool → **不足以**执行

### 冲突优先级

```
Explicit DENY > Explicit ALLOW > Default DENY
```

不允许通过低优先级策略覆盖高优先级拒绝规则（`CONTRACT-005` §6.6）。

## Delegation 校验链（不可跳步）

```
Java 签发 Delegation
        ↓
Python 验证签名与服务身份（mTLS）
        ↓
校验 tenant / user / run / manifestHash
        ↓
动态检查当前授权（authEpoch）
        ↓
执行受保护动作
```

### 正确判断式（`CONTRACT-003` §7.2）

```
Token 有效
  AND Service Identity 有效
  AND Run 状态允许
  AND Manifest Hash 匹配
  AND Authorization Epoch 有效
  AND 当前资源 ACL 允许
  AND 当前动作允许
```

> ⚠️ **`Token 未过期 ≠ 用户授权仍然有效`**。这是最容易被简化的地方。

## Schema 能拦什么、不能拦什么（**实测结果**）

### Delegation（10 项实测：7 拦截 / 3 交服务端）

**✅ 拦截**

| 场景 | 手段 |
|---|---|
| `allowedActions: ["*"]` | `enum` 白名单 |
| `resourceScopes` 缺 `resourceId` | `required` |
| 未声明字段（如 `isAdmin`） | `additionalProperties: false` |
| `manifestHash` 格式错 | `pattern: ^[0-9a-f]{64}$` |
| 未登记动作（如 `admin.sudo`） | `enum` 白名单 |
| 缺 `jti` | `required` |
| 未知 `resourceType` | `enum` 白名单 |

**⚠️ 无法拦截（须服务端强制）**

| 场景 | 原因 |
|---|---|
| `sub != userId` | 跨字段比较，标准 JSON Schema 无 `$data` |
| `exp <= iat` | 同上 |
| `aud = "*"` | 字符串格式合法，语义需拒绝 |

### Manifest（14 项实测：12 拦截 / 1 交服务端）

**✅ 拦截**

| 场景 | 手段 |
|---|---|
| `knowledge` 缺 `generationId` | `required`（禁 `latest` 式引用） |
| `models[0]` 带 `apiKey` 明文 | `additionalProperties: false` |
| `integrity` 多出 `signature` | 白名单 |
| `canonicalization` 非 `RFC8785` | `enum` |
| `configurationReferences: []` | `minItems: 1` |
| 缺 `integrity` / 缺 `identity.tenantId` | `required` |
| `manifestSchemaVersion: "v1"` | `pattern` |
| `models: []` | `minItems: 1` |
| `timeoutSeconds: 999999` | `maximum: 86400` |
| `contentHash: "abc"` | `pattern` |
| 未声明顶层字段 | `additionalProperties: false` |

**⚠️ 无法拦截**

| 场景 | 原因 |
|---|---|
| `agent.version: "latest"` | 字符串格式合法，须由 Java 生成时禁止 |

> `latest` 会让「不可变快照」失效——配置更新后同一 Manifest 指向的内容就变了。

### ToolPolicy（14 项实测：14 拦截）

| 场景 | 手段 |
|---|---|
| **R3 但 `approvalRequired=false`** | **`if/then` 条件约束** |
| **EXACT 但 `resourceScopes=[]`** | **`if/then` 条件约束** |
| 缺 `allowPrivateNetworks` / `allowRedirects` | `required`（安全默认值必须显式声明） |
| `allowedSchemes` 含 `http` | `enum: ["https"]` |
| `allowedHosts` 用 `*` 或 `*.example.com` | `pattern` 拒绝通配 |
| `resourceIds: []` | `minItems: 1` |
| `action` 命名不合规（如 `"Cancel Order"`） | `pattern: domain.resource.operation` |
| `actionCategory` 非法 | `enum` |
| `secretReferences` 带明文 | `additionalProperties: false` |

> ⚠️ `allowPrivateNetworks: true` **Schema 允许**——是否准用由平台策略层决定，
> 不是 Schema 的职责。这属于「格式合法但业务需审批」的情形。

## 关键未冻结前提

### ① Token 编码与签名算法（`CONTRACT-003` §4.2）

| 要求 | 状态 |
|---|---|
非对称签名 | ✅ 已明确要求 |
禁止 `alg: none` | ✅ 已明确 |
禁止从 Token 自带 URL 加载公钥 | ✅ 已明确 |
**具体算法 / 密钥长度 / 曲线** | ⏳ **待安全决策** |

> **原型中的 HMAC 方案不满足正式目标契约。**

### ② JSON 规范化标准（已定版）

`DEC-API-002` §2.2 已冻结为 **RFC 8785 (JCS)**，适用于 `manifestHash`、`argsHash`、
`resourceScopeHash`、`contentHash` —— 全部需要跨端比对的 Hash。

**三段顺序不可颠倒**：

| 阶段 | 做什么 | 由谁定 |
|---|---|---|
| **归一化** normalize | 剔除不允许字段、脱敏、时间统一 UTC、空值 vs 缺省 | 各业务契约 |
| **规范化** canonicalize | 字段顺序、数值表示、字符串转义、Unicode、数组顺序 | **RFC 8785** |
| **摘要** hash | 对 Canonical JSON 的 UTF-8 字节算 SHA-256 | — |

**仍未解决**：

| 项 | 影响 |
|---|---|
| RFC 8785 的**实现库选型** | Java 与 Python 若用语义不同的库，摘要仍会不一致 |
| 归一化具体规则（哪些字段剔除、如何脱敏） | 各 Tool 的 `argsHash` 可能不可比 |
| 是否对 Manifest / 审批票据单独数字签名 | 影响来源可信性 |

> ⚠️ **SHA-256 只能证明内容摘要一致，不能单独证明来源可信。**
> 来源可信还依赖：Java 服务身份、服务间安全通信、Delegation 签名验证、
> Tenant / Run / Manifest Hash 绑定验证。

### ③ 字段命名（已裁定）

`DEC-API-002` §2.1：统一为 **`argsHash`**（camelCase）/ **`args_hash`**（snake_case）。
早期笔误的复数形式已废弃（详见 `DEC-API-002`），CI 会扫描拦截其残留。

## 验证

```bash
python scripts/contracts/validate_contracts.py
```

校验项：

- 文件存在、必填字段完整、`required` 字段均在 `properties` 中定义
- `additionalProperties: false`（安全结构不得接受未声明字段）
- 每个 `example` 通过自身 Schema
- 6 项 Delegation 语义断言 + 8 项 Manifest 断言 + 10 项 ToolPolicy 断言
- 17 个授权 `reasonCode` 词表一致性（`SC-016` ↔ `SC-004` `enum` ↔ `auth.yaml`）与 `SC-004` 跨字段断言（`DEC-API-008`）
- 命名一致性（已废弃的复数形式残留扫描，见 `DEC-API-002` §2.1）