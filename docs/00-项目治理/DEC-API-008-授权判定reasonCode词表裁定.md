# DEC-API-008 授权判定 reasonCode 词表裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-API-008** |
| 决策主题 | 关闭 `AUTH-REASONCODE-001`：建立授权判定 `reasonCode` 机器可读真源 `contracts/security/auth-reason-codes.yaml`，并收紧 `SC-004` Schema 枚举约束 |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-16 |
| 关联文件 | `contracts/security/auth-reason-codes.yaml`、`contracts/security/authorization-check-response.schema.json`（SC-004）、`contracts/errors/modules/auth.yaml`、`docs/01-产品需求/AUTH-SPEC-001` §17、`docs/07-接口与事件契约/CONTRACT-003` §9.4/§15.4、`CONTRACT-001` §13.2、`docs/02-系统架构/ARCH-006` §6.3、`contracts/compatibility/fixtures/`、`scripts/contracts/validate_contracts.py`、`DEC-API-007` §5 |
| 前置 | `DEC-API-007`（已将 `AUTH-SPEC-001` §17 的 16 个分类归位为 `reasonCode` 词汇） |

---

# 0. 为什么要裁

`DEC-API-007` §5 登记了一项遗留：

| 编号 | 内容 |
|---|---|
| `AUTH-REASONCODE-001` | 授权判定 `reasonCode` 词表（`AUTH-SPEC-001` §17 的 16 个）尚无机器可读真源；`authorization-check-response.schema.json` 的 `reasonCode` 目前是 `type: string, minLength 1, maxLength 128` 的自由字符串 |

**存在四处具体漂移风险**：

1. **词汇分散**：DENY 词 16 个在 `AUTH-SPEC-001` §17 与 `contracts/errors/modules/auth.yaml`（`reasonCodeVocabulary`），ALLOW 词 `AUTHORIZATION_VALID` 在 `authorization-check-response.schema.json` 与 `CONTRACT-003` §9.4，而 `ARCH-006` §6.3 早期示例写了 `"AUTHORIZED"`——没有唯一机器可读真源。
2. **Schema 零约束**：`SC-004` 的 `reasonCode` 连字符格式都没有限制，任意字符串（包括小写、空格、错拼、甚至未定义词）都能通过 Schema 校验。
3. **跨字段语义缺口**：`SC-004` 未绑定 `decision` × `authorizationStatus` × `reasonCode` 的合法组合（例如 `decision=ALLOW` 时不应配 DENY 原因码，也不应配 `REVOKED`/`EXPIRED`/`STALE`）。
4. **缺门禁与负向 Fixture**：`validate_contracts.py` 没有校验 `auth.yaml`、`SC-004` 和 `AUTH-SPEC-001` §17 三处的一致性；L4 负向 fixture 也没有覆盖非法 `reasonCode`。

---

# 1. 事实核查

1. **ALLOW 侧现存取值**：
   - `authorization-check-response.schema.json`（SC-004）example 与 `CONTRACT-003` §9.4 均使用 **`AUTHORIZATION_VALID`**。
   - `ARCH-006` §6.3（行 489）早期草稿响应示例写了 `"reason_code": "AUTHORIZED"`——且同段自注「最终字段由 `API契约` 定义」。
2. **DENY 侧现存取值**：
   - `AUTH-SPEC-001` §17 与 `contracts/errors/modules/auth.yaml` `reasonCodeVocabulary` 共 **16 个**取值（含 `RESOURCE_ACCESS_REVOKED`，即 `SC-004` 的 DENY example）。
   - 其中 `DELEGATION_INVALID` / `DELEGATION_EXPIRED` / `APPROVAL_EXPIRED` 3 个与 `error-catalog.yaml` 冻结 HTTP 码同名（`DEC-API-007` §2.2 已划界）。
3. **兼容策略约束**：
   - `contracts/compatibility/compatibility-matrix.yaml` 中 `SC-004` 的 `java-platform` / `python-ai-engine` 状态均为 `NOT_STARTED`；
   - `contracts/compatibility/contract-consumers.yaml` 中 `python-ai-engine` 容错级别为 `LENIENT`；
   - `SC-004` 的 `reasonCode` 原注「未知原因码不得改变 `decision` 的处理方式」（运行时防御要求）。
4. **SC 编号占用**：
   - `CONTRACT-001` §13.2 已使用 `SC-001`~`SC-015`（及 `SC-005b`）。下一个可用编号为 **`SC-016`**。

---

# 2. 裁定

## 2.1 裁定一：新建机器可读真源 `contracts/security/auth-reason-codes.yaml`（`SC-016`）

参考 `EV-017`（`event-types.yaml`）与 `ST-001`（`state-projection.yaml`）体例，新建 `contracts/security/auth-reason-codes.yaml`，**收录 17 个标准 `reasonCode`**（1 个 ALLOW + 16 个 DENY）：

### ALLOW 态（1 个）

| `code` | `applicableDecision` | `allowedAuthorizationStatuses` | 说明 |
|---|---|---|---|
| `AUTHORIZATION_VALID` | `ALLOW` | `["AUTHORIZED"]` | 动态授权检查全部通过（`ARCH-006` §6.3 旧稿 `"AUTHORIZED"` 统一收敛为此值） |

### DENY 态（16 个，来源 `AUTH-SPEC-001` §17）

| `code` | `applicableDecision` | `allowedAuthorizationStatuses` | `sameNameHttpCode` | 对应 HTTP 参考（不同命名空间） |
|---|---|---|---|---|
| `AUTHENTICATION_REQUIRED` | `DENY` | `["DENIED"]` | `false` | `UNAUTHORIZED` |
| `TENANT_MISMATCH` | `DENY` | `["DENIED"]` | `false` | `TENANT_CONTEXT_MISMATCH` / `SEC_TENANT_BINDING_MISMATCH` |
| `ACTION_NOT_REGISTERED` | `DENY` | `["DENIED"]` | `false` | — |
| `ACTION_DISABLED` | `DENY` | `["DENIED"]` | `false` | — |
| `PERMISSION_DENIED` | `DENY` | `["DENIED", "STALE"]` | `false` | `ACCESS_DENIED` |
| `RESOURCE_SCOPE_DENIED` | `DENY` | `["DENIED"]` | `false` | `DELEGATION_SCOPE_EXCEEDED` |
| `RESOURCE_ACCESS_REVOKED` | `DENY` | `["REVOKED"]` | `false` | `ACCESS_REVOKED` |
| `POLICY_DENIED` | `DENY` | `["DENIED"]` | `false` | — |
| `APPROVAL_REQUIRED` | `DENY` | `["DENIED"]` | `false` | `SEC_APPROVAL_REQUIRED` |
| `APPROVAL_INVALID` | `DENY` | `["DENIED"]` | `false` | `SEC_APPROVAL_INVALID` |
| `APPROVAL_EXPIRED` | `DENY` | `["EXPIRED", "DENIED"]` | **`true`** | `APPROVAL_EXPIRED`（同名不同命名空间） |
| `APPROVAL_REPLAYED` | `DENY` | `["DENIED"]` | `false` | `APPROVAL_ALREADY_CONSUMED` |
| `DELEGATION_INVALID` | `DENY` | `["DENIED", "STALE"]` | **`true`** | `DELEGATION_INVALID`（同名不同命名空间） |
| `DELEGATION_EXPIRED` | `DENY` | `["EXPIRED"]` | **`true`** | `DELEGATION_EXPIRED`（同名不同命名空间） |
| `DELEGATION_SCOPE_MISMATCH` | `DENY` | `["DENIED"]` | `false` | `DELEGATION_SCOPE_EXCEEDED` |
| `AUTHORIZATION_UNAVAILABLE` | `DENY` | `["DENIED", "STALE"]` | `false` | `SEC_AUTHORIZATION_UNAVAILABLE` |

## 2.2 裁定二：`SC-004` Schema 收紧 `enum` + `pattern`，并保留运行时未知码防御原则

在 `contracts/security/authorization-check-response.schema.json`：

1. `reasonCode` 增加 `"pattern": "^[A-Z][A-Z0-9_]*$"` 与 `"enum"`（上述 17 个标准值，顺序与 `auth-reason-codes.yaml` 一致）。
2. `description` 明确两层语义：
   - **契约校验层**：枚举唯一真源为 `contracts/security/auth-reason-codes.yaml`（`SC-016`）；新增 `reasonCode` 须先改 `auth-reason-codes.yaml` 并同步更新本 Schema `enum`；
   - **运行时防御层**：Python 消费方在运行期（包括灰度/滚动升级遇到未识别值时）仍不得因未知 `reasonCode` 改变 `decision` 与 `authorizationStatus` 的处理方式（`LENIENT`）。
3. `allOf` 说明补充跨字段语义约束（`ALLOW` 必配 `AUTHORIZED` + `AUTHORIZATION_VALID`；`DENY` 不得配 `AUTHORIZED` 或 `AUTHORIZATION_VALID`）。

**为什么选择 `enum` 而不是只加 `pattern`**：
- 全仓库所有安全契约（`delegation.schema.json` / `tool-policy.schema.json` / `run-events.schema.json`）对受控分类全部采用 `enum` 白名单防拼写漂移；
- 当前 `SC-004` 实现均处于 `NOT_STARTED`，现有两个 example（`AUTHORIZATION_VALID` / `RESOURCE_ACCESS_REVOKED`）已完全被 17 值覆盖；按 `breaking-change-policy.yaml` BC-005 判定不构成对既有消费方的破坏。

## 2.3 裁定三：L3/L4 门禁闭环

1. `scripts/contracts/validate_contracts.py` 新增 `check_auth_reason_codes()`：
   - 校验 `contracts/security/auth-reason-codes.yaml` 存在、结构完整、17 个 `code` 唯一且格式合规；
   - 断言 `auth-reason-codes.yaml` 的 17 个 `code` **精确等于** `SC-004` `properties.reasonCode.enum`；
   - 断言 16 个 `DENY` 词 **精确等于** `contracts/errors/modules/auth.yaml` 的 `reasonCodeVocabulary`；
   - 动态对齐 `error-catalog.yaml`：`sameNameHttpCode: true` 的 3 项必须在 catalog 存在，其余 14 项（含 `AUTHORIZATION_VALID`）不得出现在 catalog；
   - 在 `check_security_semantics()` 增加 `SC-004` 跨字段语义校验：`ALLOW` 配 `DENIED` / `DENY` 配 `AUTHORIZED` / `ALLOW` 配 DENY 原因码 / `DENY` 配 `AUTHORIZATION_VALID` 均校验 FAIL；未登记 `reasonCode` 被 Schema `enum` 拒绝。
2. `contracts/compatibility/fixtures/` 补全 `SC-004` 正向用例（ALLOW + DENY）与负向用例（非法 `reasonCode` + 矛盾组合）。

---

# 3. 对既有文件的修改

| 文件 | 改动 |
|---|---|
| `contracts/security/auth-reason-codes.yaml` | **新建**（`SC-016`，17 个 `reasonCode` 唯一机器可读真源） |
| `contracts/security/authorization-check-response.schema.json` | `reasonCode` 加 `pattern` + 17 值 `enum`；补充 `allOf` 跨字段语义说明 |
| `contracts/errors/modules/auth.yaml` | `reasonCodeVocabulary` 加注真源已升级指向 `contracts/security/auth-reason-codes.yaml` |
| `contracts/compatibility/fixtures/positive/cases.yaml` | 新增 `PF-SEC-007`、`PF-SEC-008`（`SC-004` ALLOW/DENY 正向样本） |
| `contracts/compatibility/fixtures/negative/cases.yaml` | 新增 `NF-017`（未登记 `reasonCode` 被 `enum` 拒绝） |
| `scripts/contracts/validate_contracts.py` | 新增 `check_auth_reason_codes()` 与 `SC-004` 语义断言 |
| `docs/07-接口与事件契约/CONTRACT-001` | §13.2 补 `SC-016` 行；可复用定义 90→91（安全契约 9→10，含 `SC-016`） |
| `docs/07-接口与事件契约/CONTRACT-003` §15.4 | 同步 `reasonCode` 的 `enum` 指向 `SC-016` 与跨字段合法组合说明 |
| `docs/07-接口与事件契约/Security/README.md` | 补 `SC-016` 词表说明与校验项 |
| `docs/02-系统架构/ARCH-006` §6.3 | 示例 `"reason_code": "AUTHORIZED"` 修正为 `"AUTHORIZATION_VALID"` |
| `docs/00-项目治理/DEC-API-007` §5 | `AUTH-REASONCODE-001` 标 `RESOLVED`（指向本裁定） |
| `docs/00-项目治理/DEC-API-008-授权判定reasonCode词表裁定.md` | **新建**（本文） |
| `docs/00-项目治理/DOC-001` | 登记 `DEC-API-008` |

---

# 4. 后果

## 4.1 正面

- `AUTH-SPEC-001` §17、`auth.yaml`、`SC-004` 与 `auth-reason-codes.yaml` 四处词表完全由机器门禁绑定，杜绝拼写或范围漂移。
- `ARCH-006` §6.3 历史草稿字段值 `"AUTHORIZED"` 与契约真源 `AUTHORIZATION_VALID` 对齐。
- 关闭 `DEC-API-007` 遗留 `AUTH-REASONCODE-001`，至此错误码与授权原因码链条全部完成机器契约落地。

## 4.2 接受的代价

- 未来新增授权判定 `reasonCode` 须同步更新 `auth-reason-codes.yaml` 与 `SC-004` 的 `enum`（与 `event-types.yaml` ↔ `run-events.schema.json` 相同流程）。

## 4.3 明确不承诺

- 不承诺运行时审计表 `ai_audit_log` 的 `reason_code` 列在数据库层建 `CHECK` 枚举（`ai_audit_log` 或审批调整表的 `reason_code` 也包含非授权类业务原因，由各域业务定义）。

---

# 5. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DAPI8-001 | 机器可读真源存在 | `contracts/security/auth-reason-codes.yaml` 含 1 ALLOW + 16 DENY 共 17 个定义 |
| DAPI8-002 | Schema 与真源一致 | `SC-004` `properties.reasonCode.enum` 与 `auth-reason-codes.yaml` 精确一致 |
| DAPI8-003 | 视图一致性 | `auth.yaml` `reasonCodeVocabulary` 与 16 个 DENY 词精确一致 |
| DAPI8-004 | 跨命名空间不泄漏 | 非同名 14 词均不在 `error-catalog.yaml`；同名 3 词在 catalog 存在 |
| DAPI8-005 | 负向拦截生效 | 非法/未登记 `reasonCode`（`NF-017`）被 `SC-004` 拒绝；跨字段矛盾被语义门禁拒绝 |

---

# 6. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-16 | 建立；新建 `contracts/security/auth-reason-codes.yaml`（`SC-016`，1 ALLOW + 16 DENY）；`SC-004` 收紧 `enum` + `pattern`；新增 L3 交叉门禁与 L4 fixture；修正 `ARCH-006` §6.3 示例值；关闭 `AUTH-REASONCODE-001` | `CONFIRMED` |
