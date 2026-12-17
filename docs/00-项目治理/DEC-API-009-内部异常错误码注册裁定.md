# DEC-API-009 内部异常错误码注册裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-API-009** |
| 决策主题 | 关闭 `INTERNAL-ERROR-CODES-001`：`CONTRACT-015` §5.1 的 500 建议码 `INTERNAL_UNEXPECTED_ERROR` 未在 `error-catalog.yaml` 注册；新增 `INTERNAL` 模块并注册该码，502/503/504 建议码映射既有冻结码 |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-17 |
| 关联文件 | `contracts/errors/error-catalog.yaml`、`contracts/errors/modules/internal.yaml`、`docs/07-接口与事件契约/CONTRACT-015` §5.1/§9、`CONTRACT-001` §13、`docs/07-接口与事件契约/Errors/README.md`、`scripts/contracts/validate_contracts.py`、`DEC-API-001` §2.2、`DEC-API-006` |
| 前置 | `DEC-API-006`（COMMON/SEC 注册）、`DEC-API-007`（AUTH） |

---

# 0. 为什么要裁

在 Java 工程 `platform-bootstrap` 实现统一异常处理（`GlobalExceptionHandler`）时发现：

| 编号 | 内容 |
|---|---|
| `INTERNAL-ERROR-CODES-001` | `CONTRACT-015` §5.1「HTTP 状态码规范」列出 4 个 `INTERNAL_*` 典型错误码（500/502/503/504），但 `contracts/errors/error-catalog.yaml` **一个也没有注册** |

**若不定裁**：

1. 500 分支没有可用码，实现只能借用 `UPSTREAM_UNAVAILABLE`（503 语义）——语义错配，违反 `DEC-API-001` §2.3「注册表是唯一常量真源」；
2. 实现方可能自造 `INTERNAL_ERROR` / `SERVER_ERROR` 等未注册码，与契约漂移；
3. `CONTRACT-015` §5.1 表格成为「文档给了码名、注册表里没有」的悬空引用。

---

# 1. 事实核查

## 1.1 `CONTRACT-015` §5.1 的 4 个 `INTERNAL_*` 建议码

| 建议码 | HTTP | 含义 | 当前注册状态 |
|---|---:|---|---|
| `INTERNAL_UNEXPECTED_ERROR` | 500 | 未预期的内部异常 | ❌ 未注册 |
| `INTERNAL_UPSTREAM_INVALID_RESPONSE` | 502 | 上游依赖返回无效响应 | ❌ 未注册 |
| `INTERNAL_DEPENDENCY_UNAVAILABLE` | 503 | 依赖暂时不可用 | ❌ 未注册 |
| `INTERNAL_UPSTREAM_TIMEOUT` | 504 | 调用等待超过 Deadline | ❌ 未注册 |

## 1.2 与已冻结 22 码的重叠（决定性事实）

| INTERNAL 建议码 | 已冻结的等价/覆盖码 | 冻结码 httpStatus |
|---|---|---:|
| `INTERNAL_DEPENDENCY_UNAVAILABLE` | `UPSTREAM_UNAVAILABLE`（依赖服务 / 供应商不可用） | 503 |
| `INTERNAL_UPSTREAM_TIMEOUT` | `UPSTREAM_TIMEOUT`（依赖调用超时） | 504 |
| `INTERNAL_UPSTREAM_INVALID_RESPONSE` | **无**（502 无冻结码覆盖；本次不注册，登记为后续缺口） | — |
| `INTERNAL_UNEXPECTED_ERROR` | **无**（500 无冻结码覆盖） | — |

按 `DEC-API-006` §2.2 的分类原则：**与冻结码语义一致的**不新建第二个码（以冻结码为准）；**无冻结码覆盖**的才新注册。

## 1.3 `INTERNAL` 前缀在 `CONTRACT-015` §3.2 已列

`CONTRACT-015` §3.2「错误码领域前缀」已有 `| INTERNAL | 内部服务通信 |`，但 `error-catalog.yaml` 的 `modules` 没有 `INTERNAL`（与 `DEC-API-005` 处理 `TENANT`、`DEC-API-006` 处理 `SEC` 时同样的缺口）。

---

# 2. 裁定

## 2.1 裁定一：新增 `INTERNAL` 模块

`modules.INTERNAL = 内部服务通信`；前缀 `INTERNAL_`（`scripts/contracts/validate_contracts.py` 的 `prefix_of` 同步登记）。

## 2.2 裁定二：注册 1 个 `INTERNAL_*` 码

module=`INTERNAL`，owner=`API-015`，`exposure: internal`，`sinceVersion: "1.0"`，`retryCondition: null`：

| 错误码 | HTTP | retryable | 语义 | 客户端处置 |
|---|---:|---|---|---|
| `INTERNAL_UNEXPECTED_ERROR` | 500 | false | 未预期的内部异常（非业务校验、非依赖不可用） | 记录 traceId 后重试/联系运维；**不得**自动重试**

**为什么 `retryable: false`**：未预期异常意味着代码缺陷或状态损坏，自动重试无意义且可能放大副作用；与既有 500 语义（不可重试）一致。

## 2.3 裁定三：502/503/504 建议码映射到冻结码（不新注册）

| INTERNAL 建议码 | 归属冻结码 | 说明 |
|---|---|---|
| `INTERNAL_DEPENDENCY_UNAVAILABLE` | `UPSTREAM_UNAVAILABLE` | 503 同义，`DEC-API-001` §2.1 冻结码优先 |
| `INTERNAL_UPSTREAM_TIMEOUT` | `UPSTREAM_TIMEOUT` | 504 同义，冻结码优先 |
| `INTERNAL_UPSTREAM_INVALID_RESPONSE` | **仍开放** | 502 无冻结码覆盖；登记为后续缺口（不阻塞 500 注册） |

## 2.4 裁定四：注册表/文档/门禁同步

| 文件 | 改动 |
|---|---|
| `contracts/errors/error-catalog.yaml` | modules 补 `INTERNAL`；新增 `INTERNAL_UNEXPECTED_ERROR`（49→50 码） |
| `contracts/errors/modules/internal.yaml` | **新建**模块视图（1 码） |
| `scripts/contracts/validate_contracts.py` | `prefix_of` 补 `INTERNAL`；新增 `check_internal_error_codes`（删/改即 FAIL） |
| `docs/07-接口与事件契约/CONTRACT-015` §5.1 | 补「注册状态」注记 |
| `docs/07-接口与事件契约/CONTRACT-001` | 错误码 49→50；模块视图 13→14；合计 95→96 |
| `docs/07-接口与事件契约/Errors/README.md` | 计数刷新（50 / 14 模块视图 / `INTERNAL_` 1） |
| `.ai/rules/06-api-contracts.md` | 可复跑命令统计同步（错误码 50 / 模块视图 14） |
| `docs/00-项目治理/DOC-001` | 登记本裁定 |

---

# 3. 后果

- Java `GlobalExceptionHandler` 的 500 分支改回登记码 `INTERNAL_UNEXPECTED_ERROR`（不再误用 503 语义的 `UPSTREAM_UNAVAILABLE`）；
- `CONTRACT-015` §5.1 与 `error-catalog.yaml` 不再漂移；
- 502 建议码仍缺注册（`INTERNAL-UPSTREAM-502` 缺口，后续裁定）。

# 4. 修订历史

| 版本 | 日期 | 内容 |
|---|---|---|
| V1.0 | 2026-12-17 | 初始：新增 INTERNAL 模块与 `INTERNAL_UNEXPECTED_ERROR`（500）；502/503/504 映射冻结码；关闭 `INTERNAL-ERROR-CODES-001` |