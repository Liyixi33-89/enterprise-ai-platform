# DEC-API-005 租户错误码注册裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-API-005** |
| 决策主题 | 新增 `TENANT` 模块与租户管理错误码，补注册 `COMMON_SCHEMA_INVALID`（关闭 `GAP-TC001-004`） |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-16 |
| 关联文件 | `contracts/errors/error-catalog.yaml`、`contracts/errors/modules/tenant.yaml`、`contracts/errors/modules/common.yaml`、`docs/07-接口与事件契约/API契约.md` §9、`CONTRACT-001` §13、`CONTRACT-002` §9.2、`CONTRACT-015` §3.2、`scripts/contracts/validate_contracts.py`、`docs/10-测试与验收/测试用例/TC-001-租户管理.yaml` |
| 阻塞范围 | `GAP-TC001-004`；TC-001-002 / 003 / 008 / 019 / 021 的错误断言 |

---

# 0. 为什么要裁

`TC-001` 编写时（收口 `GAP-TC001-001`~`003` 期间）发现：

| 问题 | 现状 |
|---|---|
| 没有 `TENANT_*` 错误码 | `error-catalog.yaml` 23 个码中无任何租户管理码 |
| 没有 422 通用校验码 | `CONTRACT-015` §9.1 建议的 `COMMON_SCHEMA_INVALID` 未写入 registry |
| 用例只能断言 HTTP 状态 | `TC-001-002/003/008/019` 的 expected 写「409 或 422」「4xx」而非具体错误码 |

**后果**：租户管理接口的失败响应无法被契约测试精确断言，实现方可自由造码（违反 `DEC-API-001` §2.3 注册表为常量真源）。

---

# 1. 事实核查

## 1.1 已存在的前缀与模块

- `CONTRACT-015` §3.2「错误码领域前缀」**已列 `TENANT` | 租户与组织**（`API-015` 建议表），但 `error-catalog.yaml` 的 `modules` 只有 10 个（COMMON/AUTH/MODEL/KB/AGENT/RUN/APPROVAL/FILE/CONFIG/EVAL）。
- `validate_contracts.py` 的 `prefix_of` 表不含 `TENANT` —— 且 `prefix_of.get(module)` 返回 `None` 时**静默跳过前缀检查**，属于校验盲区。
- `error-catalog.yaml` 的 `owner` 字段约定为归属文档编号（`API-003` = 用户、租户与权限 API 契约）。

## 1.2 `CONTRACT-015` §9.1 已有但未注册的通用码

§9.1「公共错误」列出 9 个建议码（仅 `CONFIG_VALIDATION_*` 2 个已注册）：

| 建议码 | HTTP | 是否已注册 |
|---|---|---|
| `COMMON_SCHEMA_INVALID` | 422 | ❌ |
| `COMMON_INVALID_ARGUMENT` | 400 | ❌ |
| `COMMON_RESOURCE_NOT_FOUND` | 404 | ❌ |
| `COMMON_STATE_CONFLICT` | 409 | ❌ |
| `COMMON_VERSION_MISMATCH` | 412 | ❌ |
| `COMMON_IDEMPOTENCY_CONFLICT` | 409 | ❌ |
| `COMMON_PRECONDITION_REQUIRED` | 428 | ❌ |
| `COMMON_REQUEST_TOO_LARGE` | 413 | ❌ |
| `COMMON_METHOD_NOT_ALLOWED` | 405 | ❌ |

**本次只补 `COMMON_SCHEMA_INVALID`（422）**——它是 TC-001-003「缺必填字段 → 422 + `details.errors[].path`」唯一需要的通用码；其余 8 个不属租户域缺口，不在本次范围（见 §4）。

## 1.3 租户管理需要的错误场景（来自 TC-001 与 PRD-01）

| 场景 | 来源 | HTTP |
|---|---|---|
| 租户标识（code）已存在 | PRD-01 §5.1 规则1 / TC-001-002 | 409 |
| 缺少必填字段（code/name/contactEmail） | PRD-01 §5.1 字段表 / TC-001-003 | 422 |
| 租户当前状态不允许该操作（PENDING→SUSPENDED 非法、SUSPENDED 下创建 Run、DELETING 清理未完成推进 DELETED） | PRD-01 §5.2 / TC-001-008 / TC-001-011 | 409 |
| 请求身份与租户上下文不匹配（伪造 tenantId） | PRD-01 §13 / TC-001-019 | 403 |
| 租户不存在或调用方无权查看 | API 惯例（越权资源 404） | 404 |

## 1.4 既有冻结码

`DEC-API-001` §2.1 冻结 22 个存量码（`FROZEN_CODES`）。`ACCESS_DENIED`/`UNAUTHORIZED` 已覆盖「未认证 / 无动作权限」，但**不能**替代租户状态冲突与租户上下文不匹配（语义不同、职责不同）。

---

# 2. 裁定

## 2.1 裁定一：新增 `TENANT` 模块（module 与前缀）

| 项 | 值 |
|---|---|
| `modules.TENANT` | **`租户与组织`**（与 `CONTRACT-015` §3.2 措辞一致） |
| 前缀 | `TENANT_` |
| `validate_contracts.py` | `prefix_of` 补 `"TENANT": "TENANT_"`，并补「module 无前缀登记即 FAIL」守卫（消除 §1.1 的静默盲区） |

## 2.2 裁定二：注册 4 个租户管理错误码

| 错误码 | HTTP | 含义 | 客户端处置 | owner |
|---|---|---|---|---|
| `TENANT_ALREADY_EXISTS` | **409** | 租户标识（code）全局唯一冲突 | 更换租户标识，或查询既有租户 | API-003 |
| `TENANT_NOT_FOUND` | **404** | 租户不存在或调用方无权查看（不区分，防探测） | 确认租户 ID | API-003 |
| `TENANT_STATE_CONFLICT` | **409** | 租户当前状态不允许该操作 | 查询当前状态后再操作 | API-003 |
| `TENANT_CONTEXT_MISMATCH` | **403** | 请求身份与租户上下文不匹配（含伪造 tenantId） | 重新登录并选择正确租户上下文 | API-003 |

**为什么 `TENANT_STATE_CONFLICT` 用 409 不用 403**：
- 403 表示「身份/权限不足」；租户状态冲突是「已认证且有权限，但当前状态不允许」——与 `APPROVAL_STATE_INVALID`（409）同理。
- `API契约.md` §1 已冻结「409 状态冲突」。

**为什么 `TENANT_CONTEXT_MISMATCH` 用 403 不用 401**：
- 401 = 认证缺失或无效（`UNAUTHORIZED` 覆盖）；403 = 身份有效但被拒。
- `ARCH-006`：「伪造 tenantId → 服务端拒绝」。

**与 `CONTRACT-003` §14 建议码 `SEC_TENANT_BINDING_MISMATCH` 的边界**：
- `SEC_*` 是 **Delegation 绑定**（服务间授权令牌）层的校验，仍为「建议码」未注册；
- `TENANT_CONTEXT_MISMATCH` 是**请求级**租户上下文（token 的 tenantId vs 请求声明）——两层不合并。

## 2.3 裁定三：补注册 `COMMON_SCHEMA_INVALID`（422）

按 `CONTRACT-015` §9.1 已建议的**原码名**注册（不新造 `VALIDATION_ERROR`）：

| 字段 | 值 |
|---|---|
| code | `COMMON_SCHEMA_INVALID` |
| module | `COMMON` |
| httpStatus | **422** |
| retryable | false |
| owner | API-015 |
| 语义 | 请求结构/字段校验失败；`details.errors[]` 含 `path`（JSON Pointer）/ `code` / `message` |

**为什么不沿用 `VALIDATION_ERROR`**：`CONTRACT-015` §9.1 已冻结建议名为 `COMMON_SCHEMA_INVALID`；且 `DEC-API-001` §2.2 要求新增码带模块前缀，`VALIDATION_ERROR` 无前缀。

**其余 8 个 `COMMON_*` 建议码**：本次**不**注册（见 §4 遗留）。

## 2.4 裁定四：模块视图与文档同步

| 文件 | 改动 |
|---|---|
| `contracts/errors/modules/tenant.yaml` | **新建**视图（4 个码，role/clientAction/notes） |
| `contracts/errors/modules/common.yaml` | `codes` 补 `COMMON_SCHEMA_INVALID`（视图覆盖度校验要求） |
| `docs/07-接口与事件契约/API契约.md` §9 | 新增「租户管理（`DEC-API-005`）」表；标题补「租户」 |
| `CONTRACT-002` §9.2 | 前缀清单补 `TENANT_` |
| `CONTRACT-001` §13 | 错误码计数 23→28；模块视图 9→11（原 9 已漂移，实际 10）；合计 68→73 |
| `docs/07-接口与事件契约/Errors/README.md` | 更新错误码计数、模块表（补 TENANT / EVAL / AGENT） |
| `DEC-API-001` §2.2 | 前缀表补 `TENANT`（指向本裁定） |

## 2.5 裁定五：TC-001 用例收紧错误断言

`GAP-TC001-004` 标 `RESOLVED`；移除 TC-001-002/003/019 的 gap 引用；并把 4 条用例的 expected 从「409 或 422」收紧到具名码：

| 用例 | 断言 |
|---|---|
| TC-001-002 | 409 `TENANT_ALREADY_EXISTS` |
| TC-001-003 | 422 `COMMON_SCHEMA_INVALID`（`details.errors[].path` 为 JSON Pointer） |
| TC-001-008 | 409 `TENANT_STATE_CONFLICT`（403 仅用于无动作权限） |
| TC-001-019 | 403 `TENANT_CONTEXT_MISMATCH`（未认证凭证 401 `UNAUTHORIZED`） |

---

# 3. 对既有文件的修改

见 §2.4 与 §2.5。

---

# 4. 后果

## 4.1 正面

- 关闭 `GAP-TC001-004`：租户管理有专属 `TENANT_*` 码 + 422 通用校验码，TC-001 可断言具名错误码。
- `validate_contracts.py` 补 `TENANT` 前缀登记 + 「module 无前缀登记即 FAIL」守卫，消除静默盲区。
- `CONTRACT-015` §3.2 已列的 `TENANT` 领域前缀正式落到 registry。

## 4.2 接受的代价

- 新增 5 个码后 catalog 由 23 → 28，文档计数（CONTRACT-001 / Errors README）同步刷新。
- `TENANT_NOT_FOUND` / `TENANT_ALREADY_EXISTS` 与部分 404/409 语义在其它模块也有近似码（如 `APPROVAL_NOT_FOUND`）——属于按模块划分的既定风格，不做全局统一。

## 4.3 明确不承诺

- 不承诺 `CONTRACT-015` §9.1 其余 8 个 `COMMON_*` 建议码在本轮注册（见 §5）。
- 不承诺 `CONTRACT-003` §14 的 `SEC_*` 建议码已注册（仍为建议，另案）。

---

# 5. 遗留登记（不在本次范围）

| 编号 | 内容 | 建议 |
|---|---|---|
| `COMMON-ERROR-CODES-001` | `CONTRACT-015` §9.1 其余 8 个建议码未注册（`COMMON_INVALID_ARGUMENT` / `COMMON_RESOURCE_NOT_FOUND` / `COMMON_STATE_CONFLICT` / `COMMON_VERSION_MISMATCH` / `COMMON_IDEMPOTENCY_CONFLICT` / `COMMON_PRECONDITION_REQUIRED` / `COMMON_REQUEST_TOO_LARGE` / `COMMON_METHOD_NOT_ALLOWED`） | 单独裁定统一补注册（同本裁定流程） |
| `SEC-ERROR-CODES-001` | `CONTRACT-003` §14 的 `SEC_*` 建议码（17 个）未注册 | 单独裁定 |

---

# 6. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DAPI5-001 | `TENANT` 模块已注册 | `error-catalog.yaml` 的 `modules` 含 `TENANT` |
| DAPI5-002 | 4 个 `TENANT_*` 码已注册 | 4 码存在、`module: TENANT`、httpStatus 与 §2.2 一致 |
| DAPI5-003 | `COMMON_SCHEMA_INVALID` 已注册 | `module: COMMON`、`httpStatus: 422` |
| DAPI5-004 | 模块视图覆盖 | `contracts/errors/modules/tenant.yaml` 存在；`common.yaml` 含 `COMMON_SCHEMA_INVALID` |
| DAPI5-005 | 前缀校验生效 | `validate_contracts.py` 的 `prefix_of` 含 `TENANT`；无前缀登记的 module 即 FAIL |
| DAPI5-006 | 用例解除阻塞 | TC-001 中 `GAP-TC001-004` 标 `RESOLVED`；4 条用例断言具名码 |
| DAPI5-007 | 回归门禁 | `validate_contracts.py` 对 4 个 `TENANT_*` 码 + `COMMON_SCHEMA_INVALID` 做存在性/属性断言（删码即 FAIL） |

---

# 7. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-16 | 建立；新增 `TENANT` 模块与 4 个租户管理错误码（`TENANT_ALREADY_EXISTS`/`TENANT_NOT_FOUND`/`TENANT_STATE_CONFLICT`/`TENANT_CONTEXT_MISMATCH`）；补注册 `COMMON_SCHEMA_INVALID`（422）；`validate_contracts.py` 补前缀登记与守卫；TC-001 收紧断言并关闭 `GAP-TC001-004` | `CONFIRMED` |