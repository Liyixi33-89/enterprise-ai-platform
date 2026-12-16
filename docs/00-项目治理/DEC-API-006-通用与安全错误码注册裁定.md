# DEC-API-006 通用与安全错误码注册裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-API-006** |
| 决策主题 | 关闭 `COMMON-ERROR-CODES-001`（`CONTRACT-015` §9.1 其余 8 个 `COMMON_*` 建议码）与 `SEC-ERROR-CODES-001`（`CONTRACT-003` §14 的 17 个 `SEC_*` 建议码） |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-16 |
| 关联文件 | `contracts/errors/error-catalog.yaml`、`contracts/errors/modules/common.yaml`、`contracts/errors/modules/sec.yaml`、`docs/07-接口与事件契约/API契约.md` §9、`CONTRACT-001` §13、`CONTRACT-002` §9.2、`CONTRACT-003` §14、`CONTRACT-015` §3.2/§9、`DEC-API-001` §2.2、`scripts/contracts/validate_contracts.py` |
| 前置 | `DEC-API-005`（`TENANT` 模块 + `COMMON_SCHEMA_INVALID` 已注册） |

---

# 0. 为什么要裁

`DEC-API-005` 收口时留下两项（`DEC-API-005` §5）：

| 编号 | 内容 |
|---|---|
| `COMMON-ERROR-CODES-001` | `CONTRACT-015` §9.1 其余 8 个 `COMMON_*` 建议码未注册 |
| `SEC-ERROR-CODES-001` | `CONTRACT-003` §14 的 `SEC_*` 建议码（17 个）未注册 |

两者都是「文档给了建议码名，注册表里没有」——实现方可能自造近似字符串，或误以为已冻结常量。

---

# 1. 事实核查

## 1.1 `CONTRACT-015` §9.1 的 8 个未注册 `COMMON_*` 建议码

| 建议码 | HTTP | retryClass | 当前注册状态 |
|---|---|---|---|
| `COMMON_INVALID_ARGUMENT` | 400 | NEVER | ❌ |
| `COMMON_RESOURCE_NOT_FOUND` | 404 | NEVER | ❌ |
| `COMMON_VERSION_MISMATCH` | 412 | NEVER | ❌ |
| `COMMON_STATE_CONFLICT` | 409 | CONDITIONAL | ❌ |
| `COMMON_IDEMPOTENCY_CONFLICT` | 409 | NEVER | ❌ |
| `COMMON_PRECONDITION_REQUIRED` | 428 | NEVER | ❌ |
| `COMMON_REQUEST_TOO_LARGE` | 413 | NEVER | ❌ |
| `COMMON_METHOD_NOT_ALLOWED` | 405 | NEVER | ❌ |

（`COMMON_SCHEMA_INVALID` 已于 `DEC-API-005` 注册，本次不重复。）
当前 `COMMON` 模块已注册 3 个：`COMMON_SCHEMA_INVALID` / `UPSTREAM_UNAVAILABLE` / `UPSTREAM_TIMEOUT`。

## 1.2 `CONTRACT-003` §14 的 17 个 `SEC_*` 建议码

`CONTRACT-003` §14 明言「以下错误码为本契约建议的稳定错误标识，最终注册位置为 `contracts/errors/error-catalog.yaml`」：

| 建议码 | 含义 | 建议 HTTP |
|---|---|---|
| `SEC_INVALID_DELEGATION` | Delegation 格式非法 | 401 |
| `SEC_INVALID_SIGNATURE` | 签名验证失败 | 401 |
| `SEC_INVALID_ISSUER` | Issuer 不可信 | 401 |
| `SEC_INVALID_AUDIENCE` | Audience 不匹配 | 401 |
| `SEC_DELEGATION_EXPIRED` | Delegation 已过期 | 401 |
| `SEC_DELEGATION_REVOKED` | Delegation 已撤销 | 403 |
| `SEC_RUN_BINDING_MISMATCH` | Run 绑定不匹配 | 403 |
| `SEC_TENANT_BINDING_MISMATCH` | Tenant 绑定不匹配 | 403 |
| `SEC_MANIFEST_HASH_MISMATCH` | Manifest Hash 不匹配 | 403 |
| `SEC_ACTION_NOT_ALLOWED` | 动作不在委托范围 | 403 |
| `SEC_RESOURCE_SCOPE_DENIED` | 资源不在委托范围 | 403 |
| `SEC_AUTHORIZATION_STALE` | 授权上下文过期 | 403 |
| `SEC_AUTHORIZATION_UNAVAILABLE` | 授权服务不可用 | 503 |
| `SEC_SERVICE_IDENTITY_INVALID` | 服务身份无效 | 401 |
| `SEC_APPROVAL_REQUIRED` | 缺少审批 | 403 |
| `SEC_APPROVAL_INVALID` | 审批票据无效 | 403 |
| `SEC_APPROVAL_CONSUMED` | 审批票据已经消费 | 409 |

## 1.3 与已冻结 22 码的重叠（决定性事实）

`DEC-API-001` §2.1 冻结的 22 码里，已有多个覆盖了上表语义：

| SEC 建议码 | 已冻结的等价/覆盖码 | 冻结码 httpStatus |
|---|---|---|
| `SEC_INVALID_DELEGATION` | `DELEGATION_INVALID`（签名 / issuer / audience / scope 校验失败） | 403 |
| `SEC_INVALID_SIGNATURE` | `DELEGATION_INVALID` | 403 |
| `SEC_INVALID_ISSUER` | `DELEGATION_INVALID` | 403 |
| `SEC_INVALID_AUDIENCE` | `DELEGATION_INVALID` | 403 |
| `SEC_DELEGATION_EXPIRED` | `DELEGATION_EXPIRED`（已过 `exp`，含时钟偏差） | 403 |
| `SEC_ACTION_NOT_ALLOWED` | `DELEGATION_SCOPE_EXCEEDED`（请求操作超出 delegation 允许范围） | 403 |
| `SEC_RESOURCE_SCOPE_DENIED` | `DELEGATION_SCOPE_EXCEEDED` | 403 |
| `SEC_SERVICE_IDENTITY_INVALID` | `SERVICE_IDENTITY_REJECTED`（mTLS 服务身份不在白名单或证书无效） | 403 |
| `SEC_APPROVAL_CONSUMED` | `APPROVAL_ALREADY_CONSUMED` | 409 |

**若直接注册 `SEC_*` 全部 17 个**：同一语义会有两个码（`DELEGATION_EXPIRED` 403 与 `SEC_DELEGATION_EXPIRED` 401），客户端要做二选一映射、HTTP 状态还冲突——违反 `DEC-API-001` §2.3（注册表是唯一常量真源）与「不得用一个码覆盖不同恢复语义」的初衷。

## 1.4 `SEC` 前缀在 `CONTRACT-015` §3.2 已列

`CONTRACT-015` §3.2「错误码领域前缀」已有 `| SEC | 安全与授权上下文 |`，但 `error-catalog.yaml` 的 `modules` 没有 `SEC`（与 `DEC-API-005` 处理 `TENANT` 时同样的缺口）。

---

# 2. 裁定

## 2.1 裁定一（`COMMON-ERROR-CODES-001`）：8 个 `COMMON_*` 按原名注册

module=`COMMON`，owner=`API-015`，`exposure: internal`，`sinceVersion: "1.0"`，`retryCondition: null`，HTTP 与 `CONTRACT-015` §9.1 一致，**全部 `retryable: false`**：

| 错误码 | HTTP | 语义 | 客户端处置 |
|---|---|---|---|
| `COMMON_INVALID_ARGUMENT` | 400 | 请求参数不合法（语法/类型错误） | 修正参数 |
| `COMMON_RESOURCE_NOT_FOUND` | 404 | 资源不存在或按策略隐藏 | 检查资源 |
| `COMMON_VERSION_MISMATCH` | 412 | If-Match / ETag 不匹配 | 拉取最新版本 |
| `COMMON_STATE_CONFLICT` | 409 | 业务状态冲突 | 查询当前状态后再操作 |
| `COMMON_IDEMPOTENCY_CONFLICT` | 409 | 幂等键冲突（同键不同内容） | 更换或修正幂等请求 |
| `COMMON_PRECONDITION_REQUIRED` | 428 | 缺少必需的 If-Match | 补充 If-Match |
| `COMMON_REQUEST_TOO_LARGE` | 413 | 请求体过大 | 缩小请求 |
| `COMMON_METHOD_NOT_ALLOWED` | 405 | HTTP Method 不支持 | 修正 Method |

**为什么 `COMMON_STATE_CONFLICT` 的 `retryable` 取 `false`**（`CONTRACT-015` §9.1 标 `CONDITIONAL`）：
- 注册表 `retryable` 是布尔值，`CONTRACT-015` §7.2 的 `CONDITIONAL` 含义是「必须先判断状态和幂等能力」；
- 布尔值要回答「**是否可安全自动重试**」——状态冲突不是安全自动重试（先查当前状态再决定）；
- 与既有 409 码（`APPROVAL_STATE_INVALID` / `APPROVAL_ALREADY_CONSUMED`）一致取 `false`。
- 描述中注明「`CONTRACT-015` §9.1 标 CONDITIONAL：须先查询当前状态再决定是否重试」。

**`COMMON_INVALID_ARGUMENT` 与 `COMMON_SCHEMA_INVALID` 的边界**：
- 400 = 请求语法/参数本身不合法（解析失败、类型错、缺参数）
- 422 = 请求可解析但 Schema/语义校验失败（字段值不合规、结构不符）
- 与 `API-001` §X「400 请求格式或参数错误 / 422 Schema 或业务参数校验失败」一致。

## 2.2 裁定二（`SEC-ERROR-CODES-001`）：新增 `SEC` 模块，17 个建议码**分两类处置**

**新增 `SEC` 模块**（与 `CONTRACT-015` §3.2 一致）：`modules.SEC = 安全与授权上下文（Delegation 与授权上下文校验）`，前缀 `SEC_`。

**分类原则**：若某建议码与已冻结 22 码**语义一致**，则不新建第二个码——**以冻结码为准**，建议码只作映射备注；只有**无冻结码覆盖**的才新注册为 `SEC_*`。

### 2.2.1 映射到已冻结码（9 个，**不新注册**）

| SEC 建议码 | 归属冻结码 | 说明 |
|---|---|---|
| `SEC_INVALID_DELEGATION` | `DELEGATION_INVALID` | 格式非法属「校验失败」 |
| `SEC_INVALID_SIGNATURE` | `DELEGATION_INVALID` | 签名校验冻结码描述已明列 |
| `SEC_INVALID_ISSUER` | `DELEGATION_INVALID` | issuer 已明列 |
| `SEC_INVALID_AUDIENCE` | `DELEGATION_INVALID` | audience 已明列 |
| `SEC_DELEGATION_EXPIRED` | `DELEGATION_EXPIRED` | 同名语义，冻结码 403（建议表写 401，以冻结码为准） |
| `SEC_ACTION_NOT_ALLOWED` | `DELEGATION_SCOPE_EXCEEDED` | 动作超出委托范围 |
| `SEC_RESOURCE_SCOPE_DENIED` | `DELEGATION_SCOPE_EXCEEDED` | 资源范围超出委托 |
| `SEC_SERVICE_IDENTITY_INVALID` | `SERVICE_IDENTITY_REJECTED` | 服务身份/mTLS 校验失败 |
| `SEC_APPROVAL_CONSUMED` | `APPROVAL_ALREADY_CONSUMED` | 审批票据已消费 |

> ⚠️ 映射项 HTTP 状态**以冻结码为准**（`DELEGATION_EXPIRED` 403 而非建议的 401）——`DEC-API-001` §2.1 冻结不可改。

### 2.2.2 新注册 `SEC_*`（8 个，module=`SEC`，owner=`API-003`）

| 错误码 | HTTP | 语义 | retryable |
|---|---|---|---|
| `SEC_DELEGATION_REVOKED` | 403 | Delegation 已撤销（令牌撤销记录命中） | false |
| `SEC_RUN_BINDING_MISMATCH` | 403 | Delegation 的 `run_id` 与实际请求的 Run 不匹配 | false |
| `SEC_TENANT_BINDING_MISMATCH` | 403 | Delegation 的 `tenant_id` 不匹配（服务间委托层） | false |
| `SEC_MANIFEST_HASH_MISMATCH` | 403 | Delegation 的 `manifest_hash` 不匹配 | false |
| `SEC_AUTHORIZATION_STALE` | 403 | 授权上下文过期（authEpoch / permissionEpoch 已变更） | false |
| `SEC_AUTHORIZATION_UNAVAILABLE` | 503 | 授权服务不可用（fail-closed） | **true**（`retryCondition`: 授权服务恢复后重试；不得默认 ALLOW） |
| `SEC_APPROVAL_REQUIRED` | 403 | 高风险操作缺少必需审批 | false |
| `SEC_APPROVAL_INVALID` | 403 | 审批票据无效（签名/格式/非平台签发） | false |

**为什么这 8 个不映射到冻结码**：
- `SEC_DELEGATION_REVOKED` ≠ `ACCESS_REVOKED`：前者是**委托凭证撤销**（服务间令牌），后者是**执行中用户权限被撤销**（用户侧）；
- `SEC_*_BINDING_MISMATCH` / `SEC_MANIFEST_HASH_MISMATCH`：冻结码无对应（`APPROVAL_BINDING_MISMATCH` 是审批票据绑定，不是 delegation 绑定）；
- `SEC_AUTHORIZATION_STALE` / `SEC_APPROVAL_REQUIRED` / `SEC_APPROVAL_INVALID`：冻结码无对应；
- `SEC_AUTHORIZATION_UNAVAILABLE`：`UPSTREAM_UNAVAILABLE` 是通用依赖不可用，**授权 fail-closed 是安全语义**，单独成码更准确（503 且明确「不得默认 ALLOW」）。

**与 `TENANT_CONTEXT_MISMATCH`（`DEC-API-005`）的边界**：`SEC_TENANT_BINDING_MISMATCH` 是 **Delegation 令牌**的 `tenant_id` 绑定校验（服务间）；`TENANT_CONTEXT_MISMATCH` 是**请求级**租户上下文校验（客户端 token vs 请求声明）。两层不合并。

**`SEC_AUTHORIZATION_UNAVAILABLE` 的 `retryable: true`**：503 授权服务恢复后可重试（与 `UPSTREAM_UNAVAILABLE` 同理），但 `retryCondition` 写明「仅在授权服务恢复后重试；授权不可用期间一律 fail-closed，不得默认放行」。

## 2.3 裁定三：注册表/文档同步

| 文件 | 改动 |
|---|---|
| `contracts/errors/error-catalog.yaml` | `modules` 补 `SEC`；新增 8 个 `COMMON_*` + 8 个 `SEC_*`（28 → 44） |
| `contracts/errors/modules/common.yaml` | `codes` 补 8 个（视图覆盖度校验要求） |
| `contracts/errors/modules/sec.yaml` | **新建**视图（8 个 SEC 码；另记 9 个建议码的映射备注） |
| `scripts/contracts/validate_contracts.py` | `prefix_of` 补 `"SEC": "SEC_"`；新增 `check_common_sec_error_codes` 固化 16 码的 module/httpStatus |
| `docs/07-接口与事件契约/API契约.md` §9 | 新增「公共基础（`DEC-API-006`）」「安全与授权上下文（`DEC-API-006`）」两小节 |
| `docs/07-接口与事件契约/CONTRACT-003` §14 | 表后补「注册结果」说明：9 映射冻结码 / 8 注册 `SEC_*` |
| `docs/07-接口与事件契约/CONTRACT-015` §9.1/§9.2 | 表后补「注册状态」注 |
| `CONTRACT-001` §13 | 错误码 28→44；模块视图 11→12；合计 73→89 |
| `CONTRACT-002` §9.2 | 前缀清单补 `SEC_` |
| `docs/07-接口与事件契约/Errors/README.md` | 计数刷新（COMMON_ 11 / AGENT_ 1 / SEC_ 8） |
| `docs/00-项目治理/DEC-API-001` §2.2 | 前缀表补 `SEC` |
| `docs/00-项目治理/DEC-API-005` §5 | 两项遗留标 `RESOLVED`（指向本裁定） |
| `docs/00-项目治理/DOC-001` | 登记 `DEC-API-006` |

---

# 3. 后果

## 3.1 正面

- `COMMON-ERROR-CODES-001` / `SEC-ERROR-CODES-001` 关闭。
- `SEC` 领域前缀正式落到注册表，`CONTRACT-003` §14 的建议码有了明确归属。
- 不与冻结码冲突（9 个建议码映射到既有冻结码，不新建同义码）。

## 3.2 接受的代价

- `SEC` 模块的 8 个新码需要实现侧按注册表使用（此前文档里是「建议」）。
- `CONTRACT-003` §14 的 17 行建议表有一半不再作为新常量（需实现方看映射列）。
- `CONTRACT-015` §9.2 的 5 个 `SEC_*` 行中 `SEC_INVALID_DELEGATION` / `SEC_DELEGATION_EXPIRED` / `SEC_RESOURCE_SCOPE_DENIED` / `SEC_AUTHORIZATION_UNAVAILABLE` 映射/注册结论已更新（其中 `SEC_AUTHORIZATION_UNAVAILABLE` 新注册）。

## 3.3 明确不承诺

- 不承诺 `CONTRACT-003` §14 的 9 个映射码以 `SEC_*` 名存在（它们是冻结码的别称，**不注册**）。
- 不承诺 `CONTRACT-015` §9.2 的 `AUTH_TOKEN_INVALID` / `AUTH_TOKEN_EXPIRED` / `AUTH_PERMISSION_DENIED` 在本轮注册（不在本次两项遗留范围，见 §4）。

---

# 4. 遗留登记（不在本次范围）

| 编号 | 内容 | 建议 |
|---|---|---|
| `AUTH-ERROR-CODES-001` | `CONTRACT-015` §9.2 的 `AUTH_TOKEN_INVALID` / `AUTH_TOKEN_EXPIRED` / `AUTH_PERMISSION_DENIED` 建议码未注册；`AUTH-SPEC-001` §17 的 16 个错误分类（`AUTHENTICATION_REQUIRED` / `TENANT_MISMATCH` / ...）亦未注册，且与冻结码存在重叠 | 单独裁定 |

---

# 5. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DAPI6-001 | `SEC` 模块已注册 | `error-catalog.yaml` 的 `modules` 含 `SEC` |
| DAPI6-002 | 8 个 `COMMON_*` 已注册 | 8 码存在、`module: COMMON`、httpStatus 与 §2.1 一致 |
| DAPI6-003 | 8 个 `SEC_*` 已注册 | 8 码存在、`module: SEC`、httpStatus 与 §2.2.2 一致 |
| DAPI6-004 | 9 个映射码未注册 | `SEC_INVALID_DELEGATION` 等在 catalog 中不存在（不新建同义码） |
| DAPI6-005 | 模块视图覆盖 | `modules/sec.yaml` 存在含 8 码；`modules/common.yaml` 含 11 码 |
| DAPI6-006 | 前缀校验生效 | `prefix_of` 含 `SEC`；无前缀登记 module 即 FAIL |
| DAPI6-007 | 回归门禁 | `validate_contracts.py` 对 16 个新码做存在性/属性断言（删码即 FAIL） |

---

# 6. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-16 | 建立；① 注册 8 个 `COMMON_*`（`COMMON_STATE_CONFLICT` retryable=false）② 新增 `SEC` 模块，17 个建议码中 9 个映射到冻结码（不新注册）、8 个新注册为 `SEC_*`；③ `validate_contracts.py` 补 `SEC` 前缀与 16 码门禁；④ 关闭 `COMMON-ERROR-CODES-001` / `SEC-ERROR-CODES-001` | `CONFIRMED` |