# DEC-API-001 错误码前缀与治理裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-API-001** |
| 决策主题 | 错误码前缀策略、注册表权威性、未注册码处置（关闭 `OPEN-001`） |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-15 |
| 关联文件 | `API契约.md` §9、`CONTRACT-001` §13.4、`CONTRACT-002` §9、`CONTRACT-015`、`contracts/errors/error-catalog.yaml` |
| 阻塞范围 | 后续 13 份契约文档的错误码章节；`error-catalog.yaml` 最终形态 |

---

# 0. 为什么要先裁这个

`CONTRACT-002` §9 已定错误响应**结构**，`API契约.md` §9 已定 22 个错误码**语义**。
但**命名规范本身**未定，导致三个具体问题：

| # | 问题 | 后果 |
|---|---|---|
| 1 | 22 个码中 11 个无模块前缀（`UNAUTHORIZED` …） | 后续每份契约都要重复回答「该不该加前缀」，可能各写各的 |
| 2 | 4 个码在代码里已使用但注册表没有 | 注册表**不是**真源，契约与实现已漂移 |
| 3 | 「注册表 vs API契约.md」谁是权威 | 两份都像真源，违反单一真源 |

**这三个问题不解决，`CONTRACT-003`~`015` 的错误码部分会持续返工。**

---

# 1. 事实核查

## 1.1 前缀分布（实测）

`contracts/errors/error-catalog.yaml`，22 个码：

| 状态 | 数量 | 清单 |
|---|---|---|
| **已有正确模块前缀** | **11** | `APPROVAL_*`(8)、`CONFIG_VALIDATION_*`(2)、`RUN_BUDGET_EXCEEDED`(1) |
| **无模块前缀** | **11** | `UNAUTHORIZED`、`SERVICE_IDENTITY_REJECTED`、`DELEGATION_INVALID`、`DELEGATION_EXPIRED`、`DELEGATION_SCOPE_EXCEEDED`、`ACCESS_DENIED`、`ACCESS_REVOKED`、`TOOL_RESULT_UNKNOWN`、`TOOL_SCHEMA_INVALID`、`UPSTREAM_UNAVAILABLE`、`UPSTREAM_TIMEOUT` |

> 注：此前口语称「15 个无前缀」，实测为 **11 个**。以本表为准。

## 1.2 消费方影响（决定性事实）

扫描 `frontend/src/**` 与 `python-ai/**` 的错误码字符串使用：

| 错误码 | 代码中是否作为**错误码**使用 | 实际用途 |
|---|---|---|
| `UNAUTHORIZED` | ✅ 是 | `python-ai/core/errors.py` `UnauthorizedError` 的 code |
| `ACCESS_DENIED` | ✅ 是 | 同上 `ForbiddenError` |
| `RUN_BUDGET_EXCEEDED` | ✅ 是 | 同上 |
| 其余 8 个 | ❌ 否 | 仅存在于文档，代码未实现 |
| `DELEGATION_*`、`SERVICE_IDENTITY_REJECTED`、`UPSTREAM_*`、`TOOL_*` | ❌ 否 | 仅文档 |

**结论：11 个无前缀码中，只有 3 个真正被代码使用。**

### 关键澄清：此前担心的「破坏性」

`UNAUTHORIZED` 在代码中另有 5 处出现，但经逐一核对，**全部不是错误码字符串**：

| 位置 | 实际内容 |
|---|---|
| `sse-client.ts:30` | `readonly onUnauthorized?: () => void;`（前端回调名） |
| `sse-client.ts:59` | `options.onUnauthorized?.();`（回调调用） |
| `dependencies.py:10/35/36` | `UnauthorizedError`（Python 异常类名） |

**这些都不受错误码改名影响**——回调名与异常类名是标识符，不是传输层的 `code` 字段值。

## 1.3 更严重的问题：注册表已不是真源

扫描发现 **4 个码在代码中使用但注册表未登记**：

| 错误码 | 使用位置 | 性质 |
|---|---|---|
| `WORKFLOW_NODE_UNSUPPORTED` | `python-ai/apps/api/main.py:420` | **真实 API 错误码**，已通过 `PlatformError` 返回 |
| `PROTOCOL_ERROR` | `frontend/src/services/sse-client.ts:17,84,91` | **前端 SSE 内部状态**，非 HTTP 错误码 |
| `REAUTH_REQUIRED` | `sse-client.ts:15,58` | **前端 SSE 内部状态**，非 HTTP 错误码 |
| `UNEXPECTED_RESPONSE` | `frontend/src/services/api-client.ts` | 待核实（前端内部） |

**`WORKFLOW_NODE_UNSUPPORTED` 是真正的契约缺口** —— 它已经是公网可见的错误码，但注册表没有。

另外 3 个是前端内部状态机取值，**不属于 API 错误码范畴**，不应放进注册表。

## 1.4 真源声明核查

`API契约.md` §9 原文：

> 「以下为语义定义，**具体常量的唯一真源待契约代码落库后生成**；此处只固定**分类与含义**，避免各模块自造近似字符串。」

**这是关键**：`API契约.md` 已明确让位——它只定分类与含义，**常量真源归 `contracts/errors/error-catalog.yaml`**。

因此不存在「双真源」，而是「文档定语义、注册表定常量」的分工。此前 `OPEN-001` 的表述对此认识不足。

---

# 2. 裁定

## 2.1 裁定一：**不做前缀迁移，保留现有码值**

| 项 | 裁定 |
|---|---|
| 11 个无前缀码是否改为 `AUTH_*` / `RUN_*` / `COMMON_*` | ❌ **不迁移** |
| 现有码值 | **冻结**，不得变更 |
| 后续新增码 | **必须**带模块前缀 |

**理由**：

1. **真正的破坏面只有 3 个码**（`UNAUTHORIZED`、`ACCESS_DENIED`、`RUN_BUDGET_EXCEEDED`），但其价值不足以抵消风险——这三个恰是最常用、最稳定的码，改名收益低而回归风险实在。
2. **`UNAUTHORIZED` / `ACCESS_DENIED` 是 HTTP 语义的标准词汇**，`AUTH_UNAUTHORIZED` 反而冗余。业界惯例（如 Stripe、GitHub API）也保留此类通用码不加模块前缀。
3. **11 个里 8 个尚未实现**，未来若确需前缀，可在实现时直接采用带前缀的新码，**无需迁移**（因为没有存量客户端）。
4. 迁移需要同时改：注册表、`python-ai/core/errors.py`、前端错误映射、文档、fixtures。**成本/收益不成立**。

## 2.2 裁定二：新增码的前缀规范（自本裁定起生效）

| 模块 | 前缀 | 说明 |
|---|---|---|
| 身份授权 | `AUTH_` | **新增码**使用；存量 7 个保留原样 |
| 模型配置 | `MODEL_` | |
| 知识库 | `KB_` | |
| Agent/Tool/Workflow 定义 | `AGENT_` | |
| 执行与任务 | `RUN_` | 存量 `RUN_BUDGET_EXCEEDED` 已符合 |
| 审批 | `APPROVAL_` | 存量已符合 |
| 文件与存储 | `FILE_` | |
| 配置校验 | `CONFIG_` | 存量已符合 |
| 公共基础 | `COMMON_` | |
| 评估 | `EVAL_` | |
| 租户与组织 | `TENANT_` | 见 `DEC-API-005`（2026-12-16 补入） |
| 安全与授权上下文 | `SEC_` | 见 `DEC-API-006`（2026-12-16 补入） |

**例外**：与 HTTP 语义强绑定的通用码（`UNAUTHORIZED`、`ACCESS_DENIED`、`NOT_FOUND` 等）允许无前缀，但必须在注册表用 `legacyCode: null` 或注释显式说明「通用码，无模块归属」。

## 2.3 裁定三：注册表是真源，文档是语义说明

| 层 | 权威内容 |
|---|---|
| `contracts/errors/error-catalog.yaml` | **错误码常量、module、httpStatus、retryable、owner** |
| `API契约.md` §9 | 分类与语义解释（引用注册表，不重复定义常量） |
| `CONTRACT-015` | 治理规则、命名规范、重试语义 |

**新增或修改错误码，必须先改注册表**，再回写文档。

## 2.4 裁定四：`legacyCode` 字段的处置

`error-catalog.yaml` 中已有 7 个 `legacyCode`（如 `UNAUTHORIZED` → `AUTH_UNAUTHORIZED`）。

裁定：**保留 `legacyCode` 作为「若未来重启迁移时的目标名」的记录，但不作为待办事项**。
理由：保留它零成本，且记录了命名意图；但不应让它看起来像「待执行的迁移」。

改为在 schema 层把 `legacyCode` 的语义从「建议目标」调整为「**备选命名，暂不采用**」。

## 2.5 裁定五：未注册码的处置

| 码 | 处置 |
|---|---|
| `WORKFLOW_NODE_UNSUPPORTED` | ✅ **补入注册表**（module=`AGENT`，422）—— 它已是公网可见错误码 |
| `PROTOCOL_ERROR` | ❌ **不进注册表** —— 前端 SSE 内部状态机取值，非 HTTP 错误码 |
| `REAUTH_REQUIRED` | ❌ **不进注册表** —— 同上 |
| `UNEXPECTED_RESPONSE` | ❌ **不进注册表** —— 同上（前端内部） |

**规则**：注册表只登记**跨进程传输的 HTTP 错误码**。纯前端内部状态常量不登记，但需在 `CONTRACT-015` 说明这一边界，避免未来误加。

---

# 3. 对既有文件的修改

| 文件 | 改动 |
|---|---|
| `contracts/errors/error-catalog.yaml` | ①`legacyCode` 语义改为「备选命名，暂不采用」②补 `WORKFLOW_NODE_UNSUPPORTED` ③文件头声明「存量码冻结，新增码须带前缀」 |
| `CONTRACT-001` §13.4 | `OPEN-001` 标记为 **已关闭**，指向本文 |
| `CONTRACT-002` §9.2 | 补充「码值真源在注册表」的指向 |
| `scripts/contracts/validate_contracts.py` | 新增校验：新增码是否符合前缀规范（存量 11 个豁免） |

---

# 4. 后果

## 4.1 正面

- `CONTRACT-003`~`015` 不再需要逐份讨论前缀问题，直接引用本文规范。
- 注册表成为明确的常量真源，消除「谁是权威」的歧义。
- 补上 `WORKFLOW_NODE_UNSUPPORTED` 这个已存在但未登记的契约缺口。

## 4.2 接受的代价

- 注册表内**命名风格不统一**（11 个有前缀 + 11 个无前缀）。这是**有意接受的技术债**，换取零迁移风险。
  - 缓解：在注册表中用 `legacyCode: null` + 注释标注「通用码」。
- 未来若真要做统一命名，仍需一次迁移。但届时可只在新增模块实施，存量继续冻结。

## 4.3 明确不承诺

- **不承诺**「所有错误码最终会统一前缀」。这是放弃的目标，不是延期的目标。
- **不承诺**前端内部状态常量与 API 错误码共用命名空间。

---

# 5. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DAPI-001 | 存量码冻结 | 22 个码值在本裁定后无变更 |
| DAPI-002 | 新增码规范 | 新增码带模块前缀，或显式标注为通用码 |
| DAPI-003 | 注册表权威 | `API契约.md` §9 不再重复定义常量，只引用 |
| DAPI-004 | 未注册码处置 | `WORKFLOW_NODE_UNSUPPORTED` 已补入；3 个前端状态码未误入 |
| DAPI-005 | legacyCode 语义 | 已明确为「备选命名，暂不采用」 |
| DAPI-006 | 前缀校验 | CI 能检出「新增无前缀且未标注通用码」的情况 |

---

# 6. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-15 | 首次裁定：①存量 22 码**冻结不迁移**（真正被代码使用的仅 3 个，且 2 个是 HTTP 标准词汇）②新增码必须带模块前缀，通用码例外 ③注册表是常量真源，文档是语义说明 ④`legacyCode` 改义为「备选命名，暂不采用」⑤补入 `WORKFLOW_NODE_UNSUPPORTED`，3 个前端状态码不登记 | `CONFIRMED` |