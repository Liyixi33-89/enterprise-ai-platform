# Security 契约索引

> **机器可读真源在** `contracts/security/`。本目录只放说明与索引。
>
> 真源设计：`docs/07-接口与事件契约/CONTRACT-003-Delegation与授权上下文安全契约.md`

## 七个安全结构（**不得合并成一个大 JSON**）

| 编号 | 文件 | 签发/产生方 | 生命周期 | 可重放 | 失效方式 | 状态 |
|---|---|---|---|---|---|---|
| SC-001 | `delegation.schema.json` | Java | 短期（分钟级） | ✅ | 过期 / 撤权 / Epoch 变化 | ✅ `VALIDATED` |
| SC-002 | `authorization-context.schema.json` | Python 组合得出 | 即时（每次评估） | ✅ | 版本过期（`STALE`） | ✅ `VALIDATED` |
| SC-003 | `authorization-check-request.schema.json` | Python | 单次请求 | — | — | ✅ `VALIDATED` |
| SC-004 | `authorization-check-response.schema.json` | Java | 单次响应 | — | — | ✅ `VALIDATED` |
| SC-005 | `service-identity.schema.json` | mTLS 证书 / 工作负载身份 | 连接期 | ✅ | 证书失效 | ✅ `VALIDATED` |
| SC-006 | `approval-ticket.schema.json` | Java | **一次性** | ❌ **否** | CAS 消费 | ✅ `VALIDATED`（待 CONTRACT-010 细化） |
| SC-007 | `validation-receipt.schema.json` | Python Engine | 短期 | ✅ | 过期 / contentHash 不符 | ✅ `VALIDATED`（待 CONTRACT-004 细化） |
| SC-008 | `manifest.schema.json` | Java | **不可变** | ✅（只读） | 版本被替换（旧版可审计） | ✅ `VALIDATED` |

> **SC-008 Manifest** 是 `delegation.manifestHash` 指向的对象——补齐它才使
> 「Delegation 绑定配置快照」这条链闭合。真源：`CONTRACT-004`。

### 为什么不能合并

| 维度 | Delegation | Approval Ticket | Validation Receipt |
|---|---|---|---|
| 签发方 | Java | Java | **Python** |
| 生命周期 | 短期 | **一次性** | 短期 |
| 核心作用 | 传递用户授权上下文 | 授权高风险动作 | 证明配置校验结论 |
| 失效方式 | 过期 / 撤权 | CAS 消费即废 | 过期 / Hash 不匹配 |
| 可重放 | 是 | **否** | 是 |
| 与配置的关系 | 绑定 manifestHash | 绑定 argsHash | 就是配置的校验结论 |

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

Delegation **不得扩大**用户权限。AgentVersion 的 Tool Binding、Tool Policy **都不能扩大** Delegation 权限。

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

### 正确判断式（CONTRACT-003 §7.2）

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

`scripts/contracts/validate_contracts.py` 已内置断言，实测：

### ✅ Schema 层可拦截（7 项）

| 场景 | 拦截手段 |
|---|---|
| `allowedActions: ["*"]` | `enum` 白名单 |
| `resourceScopes` 缺 `resourceId` | `required` |
| 未声明字段（如 `isAdmin`） | `additionalProperties: false` |
| `manifestHash` 格式错误 | `pattern: ^sha256:[0-9a-f]{64}$` |
| 未登记动作（如 `admin.sudo`） | `enum` 白名单 |
| 缺 `jti` | `required` |
| 未知 `resourceType` | `enum` 白名单 |

### ⚠️ Schema **无法**拦截（须服务端强制）

| 场景 | 原因 | 强制位置 |
|---|---|---|
| `sub != userId` | 跨字段比较，标准 JSON Schema 无 `$data` | Java 签发时 + Python 验证时 |
| `exp <= iat` | 同上 | 签发时拒绝构造 |
| `aud = "*"` | 字符串格式合法，语义需拒绝 | Python 验证 audience |

> 这三项在 `delegation.schema.json` 的 `allOf.description` 中显式标注，
> 校验脚本以 `! [L3/security-sem]` 提示形式输出，**避免误以为已覆盖**。

### Manifest Schema 拦截能力（实测 14 项）

**✅ 拦截（12 项）**

| 场景 | 拦截手段 |
|---|---|
`knowledge` 缺 `generationId` | `required`（禁 `latest` 式引用） |
`models[0]` 带 `apiKey` 明文 | `additionalProperties: false` |
`integrity` 多出 `signature` 字段 | `additionalProperties: false` + 白名单 |
`canonicalization` 非 `RFC8785` | `enum` |
`configurationReferences` 为空 | `minItems: 1` |
缺 `integrity` | `required` |
`manifestSchemaVersion: "v1"` | `pattern: ^\d+\.\d+# Security 契约索引

> **机器可读真源在** `contracts/security/`。本目录只放说明与索引。
>
> 真源设计：`docs/07-接口与事件契约/CONTRACT-003-Delegation与授权上下文安全契约.md`

## 七个安全结构（**不得合并成一个大 JSON**）

| 编号 | 文件 | 签发/产生方 | 生命周期 | 可重放 | 失效方式 | 状态 |
|---|---|---|---|---|---|---|
| SC-001 | `delegation.schema.json` | Java | 短期（分钟级） | ✅ | 过期 / 撤权 / Epoch 变化 | ✅ `VALIDATED` |
| SC-002 | `authorization-context.schema.json` | Python 组合得出 | 即时（每次评估） | ✅ | 版本过期（`STALE`） | ✅ `VALIDATED` |
| SC-003 | `authorization-check-request.schema.json` | Python | 单次请求 | — | — | ✅ `VALIDATED` |
| SC-004 | `authorization-check-response.schema.json` | Java | 单次响应 | — | — | ✅ `VALIDATED` |
| SC-005 | `service-identity.schema.json` | mTLS 证书 / 工作负载身份 | 连接期 | ✅ | 证书失效 | ✅ `VALIDATED` |
| SC-006 | `approval-ticket.schema.json` | Java | **一次性** | ❌ **否** | CAS 消费 | ✅ `VALIDATED`（待 CONTRACT-010 细化） |
| SC-007 | `validation-receipt.schema.json` | Python Engine | 短期 | ✅ | 过期 / contentHash 不符 | ✅ `VALIDATED`（待 CONTRACT-004 细化） |
| SC-008 | `manifest.schema.json` | Java | **不可变** | ✅（只读） | 版本被替换（旧版可审计） | ✅ `VALIDATED` |

> **SC-008 Manifest** 是 `delegation.manifestHash` 指向的对象——补齐它才使
> 「Delegation 绑定配置快照」这条链闭合。真源：`CONTRACT-004`。

### 为什么不能合并

| 维度 | Delegation | Approval Ticket | Validation Receipt |
|---|---|---|---|
| 签发方 | Java | Java | **Python** |
| 生命周期 | 短期 | **一次性** | 短期 |
| 核心作用 | 传递用户授权上下文 | 授权高风险动作 | 证明配置校验结论 |
| 失效方式 | 过期 / 撤权 | CAS 消费即废 | 过期 / Hash 不匹配 |
| 可重放 | 是 | **否** | 是 |
| 与配置的关系 | 绑定 manifestHash | 绑定 argsHash | 就是配置的校验结论 |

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

Delegation **不得扩大**用户权限。AgentVersion 的 Tool Binding、Tool Policy **都不能扩大** Delegation 权限。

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

### 正确判断式（CONTRACT-003 §7.2）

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

`scripts/contracts/validate_contracts.py` 已内置断言，实测：

### ✅ Schema 层可拦截（7 项）

| 场景 | 拦截手段 |
|---|---|
| `allowedActions: ["*"]` | `enum` 白名单 |
| `resourceScopes` 缺 `resourceId` | `required` |
| 未声明字段（如 `isAdmin`） | `additionalProperties: false` |
| `manifestHash` 格式错误 | `pattern: ^sha256:[0-9a-f]{64}$` |
| 未登记动作（如 `admin.sudo`） | `enum` 白名单 |
| 缺 `jti` | `required` |
| 未知 `resourceType` | `enum` 白名单 |

### ⚠️ Schema **无法**拦截（须服务端强制）

| 场景 | 原因 | 强制位置 |
|---|---|---|
| `sub != userId` | 跨字段比较，标准 JSON Schema 无 `$data` | Java 签发时 + Python 验证时 |
| `exp <= iat` | 同上 | 签发时拒绝构造 |
| `aud = "*"` | 字符串格式合法，语义需拒绝 | Python 验证 audience |

 |
`models` 为空数组 | `minItems: 1` |
`timeoutSeconds: 999999` | `maximum: 86400` |
`contentHash: "abc"` | `pattern: ^sha256:[0-9a-f]{64}# Security 契约索引

> **机器可读真源在** `contracts/security/`。本目录只放说明与索引。
>
> 真源设计：`docs/07-接口与事件契约/CONTRACT-003-Delegation与授权上下文安全契约.md`

## 七个安全结构（**不得合并成一个大 JSON**）

| 编号 | 文件 | 签发/产生方 | 生命周期 | 可重放 | 失效方式 | 状态 |
|---|---|---|---|---|---|---|
| SC-001 | `delegation.schema.json` | Java | 短期（分钟级） | ✅ | 过期 / 撤权 / Epoch 变化 | ✅ `VALIDATED` |
| SC-002 | `authorization-context.schema.json` | Python 组合得出 | 即时（每次评估） | ✅ | 版本过期（`STALE`） | ✅ `VALIDATED` |
| SC-003 | `authorization-check-request.schema.json` | Python | 单次请求 | — | — | ✅ `VALIDATED` |
| SC-004 | `authorization-check-response.schema.json` | Java | 单次响应 | — | — | ✅ `VALIDATED` |
| SC-005 | `service-identity.schema.json` | mTLS 证书 / 工作负载身份 | 连接期 | ✅ | 证书失效 | ✅ `VALIDATED` |
| SC-006 | `approval-ticket.schema.json` | Java | **一次性** | ❌ **否** | CAS 消费 | ✅ `VALIDATED`（待 CONTRACT-010 细化） |
| SC-007 | `validation-receipt.schema.json` | Python Engine | 短期 | ✅ | 过期 / contentHash 不符 | ✅ `VALIDATED`（待 CONTRACT-004 细化） |
| SC-008 | `manifest.schema.json` | Java | **不可变** | ✅（只读） | 版本被替换（旧版可审计） | ✅ `VALIDATED` |

> **SC-008 Manifest** 是 `delegation.manifestHash` 指向的对象——补齐它才使
> 「Delegation 绑定配置快照」这条链闭合。真源：`CONTRACT-004`。

### 为什么不能合并

| 维度 | Delegation | Approval Ticket | Validation Receipt |
|---|---|---|---|
| 签发方 | Java | Java | **Python** |
| 生命周期 | 短期 | **一次性** | 短期 |
| 核心作用 | 传递用户授权上下文 | 授权高风险动作 | 证明配置校验结论 |
| 失效方式 | 过期 / 撤权 | CAS 消费即废 | 过期 / Hash 不匹配 |
| 可重放 | 是 | **否** | 是 |
| 与配置的关系 | 绑定 manifestHash | 绑定 argsHash | 就是配置的校验结论 |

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

Delegation **不得扩大**用户权限。AgentVersion 的 Tool Binding、Tool Policy **都不能扩大** Delegation 权限。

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

### 正确判断式（CONTRACT-003 §7.2）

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

`scripts/contracts/validate_contracts.py` 已内置断言，实测：

### ✅ Schema 层可拦截（7 项）

| 场景 | 拦截手段 |
|---|---|
| `allowedActions: ["*"]` | `enum` 白名单 |
| `resourceScopes` 缺 `resourceId` | `required` |
| 未声明字段（如 `isAdmin`） | `additionalProperties: false` |
| `manifestHash` 格式错误 | `pattern: ^sha256:[0-9a-f]{64}$` |
| 未登记动作（如 `admin.sudo`） | `enum` 白名单 |
| 缺 `jti` | `required` |
| 未知 `resourceType` | `enum` 白名单 |

### ⚠️ Schema **无法**拦截（须服务端强制）

| 场景 | 原因 | 强制位置 |
|---|---|---|
| `sub != userId` | 跨字段比较，标准 JSON Schema 无 `$data` | Java 签发时 + Python 验证时 |
| `exp <= iat` | 同上 | 签发时拒绝构造 |
| `aud = "*"` | 字符串格式合法，语义需拒绝 | Python 验证 audience |

 |
未声明顶层字段 | `additionalProperties: false` |
`identity` 缺 `tenantId` | `required` |

**⚠️ 无法拦截（1 项）**

| 场景 | 原因 | 强制位置 |
|---|---|---|
`agent.version: "latest"` | 字符串格式合法 | Java 生成 Manifest 时禁止浮动版本标识 |

> 这一项之所以重要：`latest` 会让「不可变快照」失效——索引/配置更新后，
> 同一 Manifest 指向的内容就变了。已在 `CONTRACT-004` §11.3 明确禁止。

## ⚠️ Token 技术方案未冻结

`CONTRACT-003` §4.2 明确：

- 建议采用**非对称签名的 JWS Compact Serialization**
- `alg` 必须经安全决策批准，**不得接受 `alg: none`**
- **不得**从 Token 自带的任意 URL 加载验证公钥，必须用可信密钥注册表
- 算法、密钥长度、曲线参数**待安全决策冻结**
- **原型中的 HMAC 方案不满足正式目标契约**

因此本目录的 Schema 只定义**逻辑 Claims 结构**，不绑定 Token 编码。

## Manifest Hash 的规范化问题（已给出候选方案）

`manifestHash` 与 `argsHash` 都要求 `sha256:<hex>`。但：

> **不能直接对不同语言默认 JSON 序列化结果求 Hash** —— 字段顺序、数字表达（`1` vs `1.0`）、Unicode 编码（NFC/NFD）可能不同。

### 候选方案：RFC 8785 (JCS)

`CONTRACT-004` §14.3 建议采用 **RFC 8785 JSON Canonicalization Scheme** 作为规范化方案。
`manifest.schema.json` 的 `integrity.canonicalization` 已用 `enum: ["RFC8785"]` 锁定——

**不是**自由字符串，写别的值会被 Schema 拒绝。

规范化必须保证：

| 要求 | 说明 |
|---|---|
对象属性顺序确定 | 键按 UTF-16 码点排序 |
字符串编码一致 | 统一 UTF-8，转义规则固定 |
数字序列化规则一致 | ECMAScript 数字格式，禁 NaN/Infinity |
不允许重复属性名 | |
时间统一 UTC ISO 8601 | |
ID 统一字符串 | |
数组顺序不得擅改 | 有序数组保留业务顺序；无序集合须按稳定键排序后再 Hash |

### Hash 计算范围

**Hash 输入 = Manifest 全部业务字段，排除 `integrity` 本身。**

```
1. 取 Manifest 全部业务字段
2. 排除 integrity
3. 按 RFC8785 生成 Canonical JSON
4. 对 Canonical JSON 的 UTF-8 字节计算 SHA-256
5. 写入 integrity.manifestHash
```

> ⚠️ **禁止**把 `manifestHash` 纳入自身 Hash 输入（自指悖论）。

### 尚未冻结的部分

| 项 | 状态 |
|---|---|
规范化方案（RFC8785） | ✅ 已有候选并锁定 enum |
**该规则的实现库选型** | ⏳ 未定（Java / Python 需同一实现，否则仍可能不一致） |
`argsHash` 是否复用同一规则 | ⏳ 待 `CONTRACT-005`（Tool 策略）确认 |
是否对 Manifest 单独数字签名 | ⏳ 待安全决策（`CONTRACT-004` §14.5） |

> ⚠️ **SHA-256 只能证明内容摘要一致，不能单独证明来源可信。**
> 来源可信还依赖：Java 服务身份、服务间安全通信、Delegation 签名验证、
> Tenant / Run / Manifest Hash 绑定验证。

## 验证

```bash
python scripts/contracts/validate_contracts.py
```

校验项：文件存在、必填字段完整、`required` 字段均在 `properties` 中定义、
`additionalProperties: false`、每个 `example` 通过自身 Schema、6 项跨字段语义断言。