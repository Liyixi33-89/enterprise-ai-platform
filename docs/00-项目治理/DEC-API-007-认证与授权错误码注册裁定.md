# DEC-API-007 认证与授权错误码注册裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-API-007** |
| 决策主题 | 关闭 `AUTH-ERROR-CODES-001`：注册 `AUTH_TOKEN_EXPIRED`；`AUTH_TOKEN_INVALID` / `AUTH_PERMISSION_DENIED` 映射冻结码；`AUTH-SPEC-001` §17 的 16 个分类归位为 reasonCode 词汇 |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-16 |
| 关联文件 | `contracts/errors/error-catalog.yaml`、`contracts/errors/modules/auth.yaml`、`docs/07-接口与事件契约/CONTRACT-015` §5.1/§9.2、`docs/01-产品需求/AUTH-SPEC-001` §17、`contracts/security/authorization-check-response.schema.json`、`DEC-API-001`、`DEC-API-006` §4 |
| 前置 | `DEC-API-005`（TENANT）、`DEC-API-006`（COMMON/SEC） |

---

# 0. 为什么要裁

`DEC-API-006` §4 留了一项：

| 编号 | 内容 |
|---|---|
| `AUTH-ERROR-CODES-001` | `CONTRACT-015` §9.2 的 `AUTH_TOKEN_INVALID` / `AUTH_TOKEN_EXPIRED` / `AUTH_PERMISSION_DENIED` 建议码未注册；`AUTH-SPEC-001` §17 的 16 个错误分类（`AUTHENTICATION_REQUIRED` / `TENANT_MISMATCH` / ...）亦未注册，且与冻结码存在重叠 |

**若不定裁**：

1. `AUTH_*` 3 个建议码停留在「建议」态——实现方可能自造 token 相关错误码。
2. `AUTH-SPEC-001` §17 的 16 个分类被误当 HTTP 错误码登记，其中 3 个（`DELEGATION_INVALID` / `DELEGATION_EXPIRED` / `APPROVAL_EXPIRED`）与冻结 22 码**同名**，会造成命名空间混淆。

---

# 1. 事实核查

## 1.1 `CONTRACT-015` §9.2 的 3 个 `AUTH_*` 建议码

| 建议码 | HTTP | retryClass | 处理 |
|---|---|---|---|
| `AUTH_TOKEN_INVALID` | 401 | NEVER | 重新认证 |
| `AUTH_TOKEN_EXPIRED` | 401 | NEVER | 正式刷新凭据 |
| `AUTH_PERMISSION_DENIED` | 403 | NEVER | 申请权限 |

在 `CONTRACT-015` 中还出现在 §3.1 示例（`AUTH_TOKEN_EXPIRED`）、§5.1 映射表（401→`AUTH_TOKEN_INVALID`、403→`AUTH_PERMISSION_DENIED`）与 §4.1 层级示例（`AUTH_PERMISSION_DENIED`）。

## 1.2 与已冻结 22 码的关系

| 建议码 | 既有冻结码 | 冻结码语义 |
|---|---|---|
| `AUTH_TOKEN_INVALID` | `UNAUTHORIZED` (401) | 「缺少有效凭证或用户身份校验失败」——令牌缺失/伪造/签名无效均属此 |
| `AUTH_PERMISSION_DENIED` | `ACCESS_DENIED` (403) | 「用户当前权限不足」——同义 |
| `AUTH_TOKEN_EXPIRED` | **无** | `UNAUTHORIZED` 是「凭证无效/缺失」；**过期**是「凭证曾有效，需走 Refresh Token 轮换」——客户端动作不同（刷新 vs 重新登录） |

## 1.3 `AUTH-SPEC-001` §17 的 16 个「统一错误分类」——**不是 HTTP 错误码**

证据链：

1. **`authorization-check-response.schema.json` 的 `reasonCode` 示例**是 `AUTHORIZATION_VALID` 与 **`RESOURCE_ACCESS_REVOKED`**——后者正是 §17 列表成员（`RESOURCE_ACCESS_REVOKED` = 资源访问已撤销）。
2. §16.2 审计字段含 `Reason Code`；§16.3「审计内容应记录**拒绝原因分类**」。
3. `ARCH-006` §6.4 的授权复核结果（`ALLOW` / `DENY` / `REVOKED` / `EXPIRED` / `INVALID_CONTEXT` / `UNAVAILABLE`）与 `authorizationStatus` 是决策维度，不是 HTTP 响应码。
4. 按 `error-catalog.yaml` 文件头登记边界：**本表只登记跨进程传输的 HTTP 错误码**；`DEC-API-001` §2.5 同样排除非 HTTP 码（如前端内部状态机取值）。

**结论**：§17 的 16 个是**授权判定 reasonCode / 审计 reason_code 词汇表**，不属于 `error-catalog.yaml`。其中 3 个（`DELEGATION_INVALID` / `DELEGATION_EXPIRED` / `APPROVAL_EXPIRED`）与冻结 HTTP 码同名——**同名 ≠ 同一命名空间**，需在文档中显式标注。

## 1.4 现状统计

`error-catalog.yaml` 44 码（`DEC-API-006` 后）：AUTH 模块 7 码（含 5 个无前缀存量），`AUTH_*` 前缀已注册码 = **0**（`AUTH_TOKEN_*` 未注册）。

---

# 2. 裁定

## 2.1 裁定一（`CONTRACT-015` §9.2 的 3 个码）：1 注册 + 2 映射

沿用 `DEC-API-006` §2.2 的「语义一致则映射、不新建同义码」原则：

| 建议码 | 处置 | 依据 |
|---|---|---|
| `AUTH_TOKEN_INVALID` | **映射** `UNAUTHORIZED`（不注册） | 令牌缺失/格式非法/签名无效 = 「缺少有效凭证或用户身份校验失败」 |
| `AUTH_PERMISSION_DENIED` | **映射** `ACCESS_DENIED`（不注册） | 完全同义「用户当前权限不足」 |
| `AUTH_TOKEN_EXPIRED` | **新注册** `AUTH_TOKEN_EXPIRED`（module=`AUTH`, 401） | 无冻结码覆盖；与 `UNAUTHORIZED` 客户端动作不同（刷新凭据 vs 重新登录） |

### 注册条目：`AUTH_TOKEN_EXPIRED`

| 字段 | 值 |
|---|---|
| code | `AUTH_TOKEN_EXPIRED` |
| module | `AUTH` |
| httpStatus | **401** |
| retryable | **false**（`retryCondition: null`——过期令牌原样重试永远过期；刷新凭据后是新请求，不是重试） |
| message | `"Access token expired."` |
| description | 访问令牌已过期（`exp` 已过，含允许的时钟偏差）。与 `UNAUTHORIZED` 的边界：`UNAUTHORIZED` = 凭证缺失/无效（重新登录）；本码 = 凭证曾有效需走 Refresh Token 轮换（**不必重新登录**）。责任方：客户端。 |
| owner | API-003 |

**为什么 `retryable: false` 而非 true**：`CONTRACT-015` §9.2 给 `AUTH_TOKEN_EXPIRED` 的 retryClass 是 `NEVER`；注册表 `retryable` 回答「**原请求**是否可安全自动重试」——刷新令牌后重发是**新请求**（携带新凭证），不是对原请求的重试。

## 2.2 裁定二（`AUTH-SPEC-001` §17 的 16 个分类）：归位为 reasonCode 词汇，**不进** error-catalog

| 项 | 裁定 |
|---|---|
| 归属 | **授权判定 reasonCode / 审计 reason_code 词汇表**（`AUTH-SPEC-001` §17 自身即为文档真源） |
| 是否登记 error-catalog | ❌ **否**——按 `error-catalog.yaml` 登记边界（只登记跨进程 HTTP 错误码）与 `DEC-API-001` §2.5 |
| 同名冲突 | `DELEGATION_INVALID` / `DELEGATION_EXPIRED` / `APPROVAL_EXPIRED` 3 个与冻结 HTTP 码同名——**命名空间不同**（reasonCode 是字符串枚举字段值，不是 `error.code`）；在 §17 处加注 |
| 与 HTTP 错误码的映射 | 不逐条映射（reasonCode 是判定细节，HTTP `error.code` 是响应级）；`authorization-check-response.schema.json` 的 `decision`/`authorizationStatus` 是桥接层 |

**同步动作**：
- 在 `AUTH-SPEC-001` §17 表后加注「本表是授权判定 reasonCode / 审计 reason_code 词汇，**非** HTTP 错误码；不登记 `contracts/errors/error-catalog.yaml`」+ 同名提示；
- `CONTRACT-015` §9.2 的 `AUTH_*` 3 行后补注册状态注（1 注册 + 2 映射）；
- `CONTRACT-015` §5.1 的 401/403 典型码由 `AUTH_TOKEN_INVALID` / `AUTH_PERMISSION_DENIED` 改为 `UNAUTHORIZED` / `ACCESS_DENIED`（这两行指向已注销的建议码名，会误导实现）；
- `CONTRACT-015` §4.1 层级示例 `AUTH_PERMISSION_DENIED` → `ACCESS_DENIED`。

## 2.3 裁定三：门禁

`scripts/contracts/validate_contracts.py` 新增 `check_auth_error_codes`：

- `AUTH_TOKEN_EXPIRED` 必须存在，`module == AUTH`、`httpStatus == 401`、`retryable is False`；
- `AUTH_TOKEN_INVALID` / `AUTH_PERMISSION_DENIED` **不得**出现在 catalog（映射码守卫）；
- §17 的 13 个非冻结 reasonCode（`AUTHENTICATION_REQUIRED` / `TENANT_MISMATCH` / `ACTION_NOT_REGISTERED` / `ACTION_DISABLED` / `PERMISSION_DENIED` / `RESOURCE_SCOPE_DENIED` / `RESOURCE_ACCESS_REVOKED` / `POLICY_DENIED` / `APPROVAL_REQUIRED` / `APPROVAL_INVALID` / `APPROVAL_REPLAYED` / `DELEGATION_SCOPE_MISMATCH` / `AUTHORIZATION_UNAVAILABLE`）**不得**出现在 catalog（防 reasonCode 词汇泄漏成 HTTP 码）。

---

# 3. 对既有文件的修改

| 文件 | 改动 |
|---|---|
| `contracts/errors/error-catalog.yaml` | 新增 `AUTH_TOKEN_EXPIRED`（44 → 45） |
| `contracts/errors/modules/auth.yaml` | `codes` 补 `AUTH_TOKEN_EXPIRED`；补 `mappedToFrozen`（`AUTH_TOKEN_INVALID`→`UNAUTHORIZED`、`AUTH_PERMISSION_DENIED`→`ACCESS_DENIED`） |
| `scripts/contracts/validate_contracts.py` | 新增 `check_auth_error_codes` + 映射码/reasonCode 守卫 |
| `docs/07-接口与事件契约/CONTRACT-015` §9.2 | `AUTH_*` 3 行补注册状态注（1 注册 + 2 映射） |
| `docs/07-接口与事件契约/CONTRACT-015` §5.1 | 401/403 典型码改为 `UNAUTHORIZED` / `ACCESS_DENIED` |
| `docs/07-接口与事件契约/CONTRACT-015` §4.1 | 层级示例 `AUTH_PERMISSION_DENIED` → `ACCESS_DENIED` |
| `docs/01-产品需求/AUTH-SPEC-001` §17 | 表后加注（reasonCode 词汇非 HTTP 码；同名提示）；变更记录 V1.2 |
| `docs/07-接口与事件契约/API契约.md` §9 | 「身份与授权」表补 `AUTH_TOKEN_EXPIRED` 行 + 注（2 映射码） |
| `docs/07-接口与事件契约/CONTRACT-001` §13 | 错误码 44→45；合计 89→90 |
| `docs/07-接口与事件契约/Errors/README.md` | 计数 44→45；身份授权 `AUTH_` 行 7→8 |
| `docs/00-项目治理/API契约` 无需改（只引用真源） | — |
| `docs/00-项目治理/DEC-API-006` §4 | `AUTH-ERROR-CODES-001` 标 `RESOLVED` |
| `docs/00-项目治理/DEC-API-007-认证与授权错误码注册裁定.md` | **新建**（本文） |
| `docs/00-项目治理/DOC-001` | 登记 `DEC-API-007` |

---

# 4. 后果

## 4.1 正面

- `AUTH-ERROR-CODES-001` 关闭：3 个 `AUTH_*` 建议码有明确处置（1 注册 / 2 映射）。
- `AUTH-SPEC-001` §17 的 16 个分类归位为 reasonCode 词汇，不再被误当 HTTP 码登记；3 个同名冲突有显式标注。
- `CONTRACT-015` §5.1 的 401/403 典型码不再指向「已注销」的 `AUTH_TOKEN_INVALID` / `AUTH_PERMISSION_DENIED`（改为冻结码）。

## 4.2 接受的代价

- `CONTRACT-015` §5.1 表 401/403 典型码不再是「建议码名」，实现方须改用 `UNAUTHORIZED` / `ACCESS_DENIED`。
- `AUTH_TOKEN_EXPIRED` 与 `UNAUTHORIZED` 都返回 401——客户端须按 `error.code` 区分「刷新令牌」vs「重新登录」。

## 4.3 明确不承诺

- 不承诺 `AUTH_TOKEN_INVALID` / `AUTH_PERMISSION_DENIED` 以 `AUTH_*` 名存在（它们是冻结码的别称，**不注册**）。
- 不承诺 `AUTH-SPEC-001` §17 的 reasonCode 有机器可读 schema（见 §5 遗留）。

---

# 5. 遗留登记

| 编号 | 内容 | 建议 |
|---|---|---|
| `AUTH-REASONCODE-001` | 授权判定 `reasonCode` 词表（`AUTH-SPEC-001` §17 的 16 个）尚无机器可读真源；`authorization-check-response.schema.json` 的 `reasonCode` 目前是 `type: string, minLength 1, maxLength 128` 的自由字符串 | 后续单独评估是否建 `contracts/security/auth-reason-codes.yaml` 或在 schema 中加 enum（非本轮范围） |

---

# 6. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DAPI7-001 | `AUTH_TOKEN_EXPIRED` 已注册 | catalog 含该码、`module: AUTH`、`httpStatus: 401`、`retryable: false` |
| DAPI7-002 | 映射码未注册 | `AUTH_TOKEN_INVALID` / `AUTH_PERMISSION_DENIED` 不在 catalog |
| DAPI7-003 | reasonCode 词汇未泄漏 | §17 的 13 个非冻结 reasonCode 不在 catalog |
| DAPI7-004 | 模块视图覆盖 | `modules/auth.yaml` 含 `AUTH_TOKEN_EXPIRED`（视图覆盖度校验通过） |
| DAPI7-005 | 文档已归位 | `AUTH-SPEC-001` §17 加注；`CONTRACT-015` §9.2 注册状态注 + §5.1 典型码改冻结码 |
| DAPI7-006 | 计数同步 | `CONTRACT-001` 45 码 / 合计 90；`Errors/README.md` 45 / `AUTH_` 8 |

---

# 7. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-16 | 建立；注册 `AUTH_TOKEN_EXPIRED`（401）；`AUTH_TOKEN_INVALID`→`UNAUTHORIZED`、`AUTH_PERMISSION_DENIED`→`ACCESS_DENIED` 映射不注册；`AUTH-SPEC-001` §17 的 16 个分类归位为 reasonCode 词汇（不进 catalog，3 个同名已标注）；`validate_contracts.py` 新增 `check_auth_error_codes`；关闭 `AUTH-ERROR-CODES-001` | `CONFIRMED` |