# SPEC-STATE-001 统一状态机与终态命名规范

| 属性 | 内容 |
|---|---|
| 文档编号 | SPEC-STATE-001 |
| 版本 | V1.0 |
| 状态 | `CONFIRMED`（命名裁定部分） |
| 建立日期 | 2026-12-14 |
| 解决的问题 | 术语表 §13 待决策项「`CANCELLED` / `FAILED` 等终态：Run/Execution/Task/Node 是否使用相同终态集合」指向的**「状态机总表」此前不存在** |
| 关联冲突 | `DEP-PRD-039`（Delegation 大小写）、`DEP-PRD-044`（Workflow 状态）、`DEP-PRD-054`（Task 状态）、`DEP-PRD-045`/`057`（`run:*`/`task:*` 动作缺失） |
| 关联规范 | `AUTH-SPEC-001`、`ADR-206`、`ADR-207`、`ADR-208` |

> **本文件是「状态机总表」的落地产物。** 它只裁定**命名与拼写**，不改变任何状态机的**语义**与**流转规则**（那些仍以各 Owner 文档为准）。

---

## 0. 问题现状（2026-12-14 扫描结果）

### 0.1 `CANCELED` 拼写分裂

| 文件 | 单 L | 双 L |
|---|---|---|
| PRD-06 Agent | **5** | 0 |
| PRD-08 Workflow | **8** | 3 |
| PRD-09 Conversation | **4** | 0 |
| PRD-10 Task | **8** | 4 |
| PRD-05 RAG | **1** | 0 |
| `Agent工具与记忆设计.md` | **3** | 1 |
| `Workflow与异步任务设计.md` | **2** | 0 |
| `PRD.md` | 1 | 0 |
| ADR-207 Approval | 0 | **4** |
| ADR-208 Task | 0 | **4** |
| `术语表.md` | 0 | 1 |
| `API契约.md` | 0 | 1 |
| `文档状态与变更规范.md` | 0 | 1 |
| DOC-002 | 2 | 3 |

**同一系统两种拼写**，前端按字符串匹配必然出错。

### 0.2 `SUCCESS` vs `SUCCEEDED`

| 状态机 | 使用的词 |
|---|---|
| Agent Run（`Agent工具与记忆设计.md` L23） | `SUCCESS` |
| Workflow Instance / Node（`Workflow与异步任务设计.md` L15） | `SUCCESS` |
| **ADR-208 Platform Task** | **`SUCCEEDED`** |
| **ADR-208 Python Execution** | **`SUCCEEDED`** |
| PRD-10 §7.1 | `SUCCESS` |
| PRD-06 §4.4 | `SUCCESS` |
| PRD-08 §4.7 | `SUCCESS` |

### 0.3 根因

**术语表 §13 已把「终态集合是否统一」登记为待决策项，并指向「状态机总表」——但该总表从未建立。**

所以每个文档在写作时只能各自发挥，导致 5 处同类问题反复出现。

---

## 1. 裁定原则

### 原则一：先定语义分层，再定拼写

不同状态机**不要求共用同一集合**，但必须：

1. 明确各自的终态集合。
2. **同一语义在全平台使用同一拼写**。

### 原则二：拼写以「多数 + 权威 ADR」为准

- 语义相同的状态，全平台只能用一种写法。
- 冲突时：正式 ADR > 设计文档 > PRD（PRD 是展开，不是源头）。

### 原则三：状态码即契约

状态字符串会出现在 **DB 枚举值、API 响应、事件 payload、前端匹配逻辑**中。因此：

> **状态码一经冻结，变更必须走 schemaVersion 破坏性升级流程**（与 PRD-03 双 Hash 一致的要求）。

---

## 2. 裁定一：`CANCELLED` 还是 `CANCELED`

### 2.1 事实统计

| 用法 | 词形 | 出现文件数 |
|---|---|---|
| 运行/执行状态 | **`CANCELED`（单 L）** | 7 份（含 2 份设计真源） |
| 审批状态 | **`CANCELLED`（双 L）** | 2 份 ADR（207/208） |
| 文档/实现状态 | `CANCELLED`（双 L） | 1 份规范 |

### 2.2 裁定：全平台统一为 **`CANCELED`（单 L）**

**理由**：

1. **运行状态是主战场**——Run/Execution/Task/Node/Turn 五个状态机都用它，涉及最多的代码与前端匹配。
2. **设计真源用单 L**——`Agent工具与记忆设计.md` 与 `Workflow与异步任务设计.md` 这两份 Python 侧设计文档均为单 L。
3. **与前端生态一致**——JS/TS 生态中 `canceled` 是更常见的拼写（`AbortController` 相关库多用单 L）。

### 2.3 例外：审批状态保留 `CANCELLED`？——不保留

**裁定：审批状态也统一为 `CANCELED`。**

虽然 ADR-207/208 用双 L，但**"同一系统两种拼写"的维护成本远高于改一份 ADR 的成本**。而且：

- 审批状态 `CANCELLED` 与运行状态 `CANCELED` 语义完全一致（都是"已取消"）。
- 前端如果同时展示"运行已取消"与"审批已取消"，两种拼写会让匹配逻辑分裂成两套。

### 2.4 变更影响清单

| 文件 | 改动 |
|---|---|
| `ADR-207` | `CANCELLED` → `CANCELED`（4 处） |
| `ADR-208` | `CANCELLED` → `CANCELED`（4 处） |
| `术语表.md` | 1 处 |
| `API契约.md` | 1 处 |
| `PRD-08` | 3 处双 L → 单 L |
| `PRD-10` | 4 处双 L → 单 L |
| `Agent工具与记忆设计.md` | 1 处 |
| `Java-Python职责边界.md` | 1 处 |
| `文档状态与变更规范.md` | `CANCELLED` 保留（**这是文档实现状态，不是运行状态**，见 §5） |

> **注意**：`文档状态与变更规范.md` 的 `CANCELLED` 属于「实现状态」枚举（`NOT_STARTED/IN_PROGRESS/IMPLEMENTED/BLOCKED/CANCELLED`），与运行状态机无关，**不改**。

---

## 3. 裁定二：`SUCCESS` 还是 `SUCCEEDED`

### 3.1 裁定：全平台统一为 **`SUCCESS`**

**理由**：

1. **设计真源用 `SUCCESS`**——Agent Run、Workflow Instance、Node 三处均为 `SUCCESS`。
2. **PRD 全部用 `SUCCESS`**——PRD-06/08/09/10 一致。
3. **ADR-208 是唯一用 `SUCCEEDED` 的**（Task + Execution 两处），改动面最小。

### 3.2 变更影响清单

| 文件 | 改动 |
|---|---|
| `ADR-208` §5.1 | `SUCCEEDED` → `SUCCESS`（Task 状态） |
| `ADR-208` §5.2 | `SUCCEEDED` → `SUCCESS`（Execution 状态） |
| `ADR-208` 其他 | 3 处 |
| `DOC-002` | 2 处（引用 ADR-208 的内容） |
| `PRD-04` / `PRD-07` | 各 1 处（应为描述性文字，需核对） |

---

## 4. 裁定三：各状态机终态集合总表

> **这是术语表 §13 承诺但缺失的「状态机总表」。**

### 4.1 全平台状态机清单

| # | 状态机 | Owner 文档 | 状态数 |
|---|---|---|---|
| 1 | Approval | `ADR-207` | 7 |
| 2 | Platform Task | `ADR-208` §5.1 | 13 |
| 3 | Python Execution | `ADR-208` §5.2 | 9 |
| 4 | Agent Run | `Agent工具与记忆设计.md` §2 | 7 |
| 5 | Agent Tool 执行 | 同上 | 6 |
| 6 | Workflow Instance | `Workflow与异步任务设计.md` §2 | 7 |
| 7 | Workflow Node | 同上 | 8 |
| 8 | Turn | `PRD-09` §10.2 | 8 |
| 9 | Message | `PRD-09` §10.3 | 6 |
| 10 | Conversation | `PRD-09` §10.1 | 4 |
| 11 | Generation | `PRD-04` §9.4 | 9 |
| 12 | Tool Call | `PRD-07` §4.7 | 5 |
| 13 | Outbox（Java/Engine） | `ADR-208` §6 | 5 |
| 14 | Retrieval Run | `PRD-05` §6.1 | 11 |
| 15 | Evaluation Run | `PRD-11` §12.2 | 12 |
| 16 | **Service 健康** | `PRD-12` §7.1 | 4 |
| 17 | **Alert Instance** | `PRD-12` §13.2 | 6 |
| 18 | **Incident** | `PRD-12` §14 | 6 |
| 19 | **配置版本（Config Version）** | **`ARCH-013` §2.2** | **7** |
| 20 | **上传会话（Upload Session）** | **`ARCH-012` §7.4** | **12** |
| 21 | **Document** | **`PRD-04` §5.2 + `数据字典` `ai_document.status`** | **5** |
| 22 | **集成主体（ApiClient）** | **`ARCH-014` §4.4** | **4** |

> **2026-12-14 补登（`DEP-PRD-067`）**：原表 14 项遗漏了 PRD-11 的 Evaluation Run 与 PRD-12 的三个状态机，现补齐为 **18 项**。
>
> **2026-12-15 补登（`DEP-ARCH-045` / `DEP-ARCH-049`）**：补齐 4 项遗漏——#19 配置版本（`ARCH-013` 首定义）、#20 上传会话（`ARCH-012` 首定义）、#21 Document（`PRD-04`/`数据字典` 已有 `DELETING`/`DELETED` 但未入总表）、#22 集成主体（`ARCH-014` 首定义）。现共 **22 项**。

### 4.2 终态集合对照（统一拼写后）

| 状态机 | 终态集合 | 是否含 `UNKNOWN` |
|---|---|---|
| **Approval** | `CONSUMED` / `REJECTED` / `EXPIRED` / `REVOKED` / `CANCELED` | ❌ |
| **Platform Task** | `SUCCESS` / `FAILED` / `CANCELED` / `TIMEOUT` / `UNKNOWN` / `REJECTED` / `EXPIRED` | ✅ |
| **Python Execution** | `SUCCESS` / `FAILED` / `CANCELED` / `UNKNOWN` | ✅ |
| **Agent Run** | `SUCCESS` / `FAILED` / `CANCELED` / `TIMEOUT` | ❌ |
| **Agent Tool** | `SUCCESS` / `FAILED` / `CANCELED` / `UNKNOWN` | ✅ |
| **Workflow Instance** | `SUCCESS` / `FAILED` / `CANCELED` / `TIMEOUT` | ❌ |
| **Workflow Node** | `SUCCESS` / `FAILED` / `CANCELED` / `TIMEOUT` / `UNKNOWN` | ✅ |
| **Turn** | `SUCCESS` / `FAILED` / `CANCELED` / `TIMEOUT` / `UNKNOWN` | ✅ |
| **Message** | `COMPLETED` / `FAILED` / `INTERRUPTED` | ❌ |
| **Conversation** | `DELETED` | ❌ |
| **Generation** | `READY`(非终态) / `FAILED` / `RETIRED` / `DELETED` | ❌ |
| **Tool Call** | `SUCCESS` / `FAILED` / `UNKNOWN` | ✅ |
| **Outbox** | `PUBLISHED` / `FAILED` / `SKIPPED` | ❌ |
| **Retrieval Run** | `COMPLETED` / `INSUFFICIENT_EVIDENCE` / `PARTIAL` / `FAILED` / `CANCELED` | ❌ |
| **Evaluation Run** | `COMPLETED` / `PARTIAL_COMPLETED` / `FAILED` / `CANCELED` / `EXPIRED` | ✅ |
| **Service 健康** | `HEALTHY` / `UNHEALTHY`（`DEGRADED`/`UNKNOWN` 为中间或未知态） | ✅（`UNKNOWN`） |
| **Alert Instance** | `RESOLVED` / `CLOSED` / `SUPPRESSED` | ❌ |
| **Incident** | `RESOLVED` / `CLOSED` | ❌ |
| **配置版本** | `REVOKED` / `DEPRECATED`（**均为可继续存在态，非删除**）；`VALIDATION_FAILED` 可重试，**非终态** | ❌ |
| **上传会话** | `COMMITTED`（成功进入处理）/ `REJECTED` / `EXPIRED` / `ABORTED` / `FAILED` | ❌ |
| **Document** | `DELETED`（终态）；`DELETING` 为非终态（清理失败**保持 `DELETING`**，不设 `DELETE_FAILED`） | ❌ |
| **集成主体** | `DISABLED` / `DELETED`（终态） | ❌ |

### 4.3 统一规则

1. **`UNKNOWN` 只在「有外部副作用可能」的状态机出现**（Task / Execution / Tool / Node / Turn / Retrieval）。
2. **`UNKNOWN` 永远不是自动可重试终态**（全平台一致）。
3. **`TIMEOUT` 只在「有执行时长约束」的状态机出现**（Task / Run / Instance / Node / Turn）。
4. **`APPROVAL` 不设 `UNKNOWN`**——审批是纯 Java 内部状态，无外部副作用。
5. **`Message` 用 `COMPLETED` 而非 `SUCCESS`**——消息是内容产出，不是操作执行，语义不同。
6. **`Outbox` 用 `PUBLISHED` 而非 `SUCCESS`**——投递是消息动作，不是业务执行。
7. **`Evaluation Run` 用 `COMPLETED` / `PARTIAL_COMPLETED`**——评估是「批量完成度」而非「单次操作成功」，与 Message 同理。
8. **`Service 健康` 不设 `SUCCESS` / `FAILED`**——健康是**持续状态**（Gauge），不是**一次性操作结果**；用 `HEALTHY` / `DEGRADED` / `UNHEALTHY` / `UNKNOWN`。
9. **`Alert Instance` 不设 `FAILED`**——告警是**观测事实**，不存在「失败」；其终态是 `RESOLVED`（条件恢复）/ `CLOSED`（人工关闭）/ `SUPPRESSED`（抑制）。**通知投递失败不是 Alert 失败**。
10. **`Incident` 不设 `SUCCESS` / `FAILED`，也不设 `UNKNOWN`**——Incident 是人工处理流程；终态为 `RESOLVED` / `CLOSED`，无外部副作用故不设 `UNKNOWN`。
11. **`Alert` 恢复 ≠ `Incident` 关闭**——两个状态机独立演进，`RESOLVED` 在两者中含义不同（前者指条件恢复，后者指故障已处理）。
12. **配置版本用 `REVOKED` / `DEPRECATED` 而非 `DELETED`**——配置版本是**审计证据**，撤销后仍需可追溯；删除版本内容会破坏历史 Run 的可复现性（`ARCH-013` §16.1）。
13. **上传会话用 `COMMITTED` 而非 `SUCCESS`**——它是**阶段推进**（已提交为 DocumentVersion），不是操作执行结果，与 `Message`/`Outbox` 同理。
14. **Document 不设 `DELETE_FAILED`**——清理失败时**保持 `DELETING`（不可访问）**，以失败任务与重试次数表达，避免「删除失败」被误读为可恢复态（`ARCH-012` §14.3）。
15. **集成主体 `DISABLED` 是临时态、`DELETED` 是终态**——禁用可恢复，删除不可恢复；禁用主体不得继续发起受保护调用（`PRD-14` INT-004）。

### 4.4 禁止事项

- ❌ 不允许同一语义在不同状态机使用不同拼写。
- ❌ 不允许新增状态机时不登记到本表。
- ❌ 不允许使用 `DONE` / `OK` / `FINISHED` 等其他同义词。
- ❌ 不允许把 `UNKNOWN` 简化为 `FAILED`。

---

## 5. 裁定四：状态码变更流程

> 状态码是**跨语言契约**（Java ↔ Python ↔ React ↔ DB 枚举），变更成本高。

### 5.1 变更等级

| 等级 | 变更类型 | 处理 |
|---|---|---|
| **破坏性** | 修改已有状态码字符串（如 `SUCCEEDED`→`SUCCESS`） | 必须走 schemaVersion 升级 + 双端同步 + DB 迁移 |
| **兼容** | 新增状态码 | 需登记到本表 + 更新契约 |
| **兼容** | 新增状态机 | 需登记到 §4.1 |
| **禁止** | 删除已发布状态码 | 只能标记 `DEPRECATED` |

### 5.2 本次变更是破坏性的

`CANCELLED`→`CANCELED`、`SUCCEEDED`→`SUCCESS` **都是破坏性变更**。

**但当前阶段成本最低**：

- 代码尚未实现（任务清单全为 `TODO`）
- 无生产数据
- 无历史事件需要迁移

> **这正是现在改的最佳时机。** 一旦实现落地，同样的变更需要 DB 迁移 + 事件重放 + 前端兼容期。

---

## 6. 已完成 / 待完成的文档同步

| 文件 | 内容 | 状态 |
|---|---|---|
| `ADR-207` | 4 处 `CANCELLED`→`CANCELED` | ⏳ 待改 |
| `ADR-208` | 4 处 `CANCELLED`→`CANCELED` + 5 处 `SUCCEEDED`→`SUCCESS` | ⏳ 待改 |
| `术语表.md` | §13 待决策项标记为已解决 | ⏳ 待改 |
| `API契约.md` | 1 处 | ⏳ 待改 |
| `PRD-08` | 3 处 | ⏳ 待改 |
| `PRD-10` | 4 处 + §20.1 冲突说明改为「已裁定」 | ⏳ 待改 |
| `Agent工具与记忆设计.md` | 1 处 | ⏳ 待改 |
| `Java-Python职责边界.md` | 1 处 | ⏳ 待改 |
| `DOC-002` | 状态更新 | ⏳ 待改 |

---

## 7. 与 Delegation 大小写风格的关系（`DEP-PRD-039`）

本规范**不顺带裁定** Delegation 字段的 snake_case vs camelCase，因为：

| 问题 | 性质 |
|---|---|
| 状态码拼写 | **值**的一致性（`"CANCELED"` 是字符串值） |
| Delegation 字段名 | **键**的一致性（`tenant_id` vs `tenantId`） |

两者影响面不同，但**都属"跨语言契约一致性"**。

**建议**：Delegation 字段统一为 **`snake_case`**（ADR-206 已定），API 传输层如需 camelCase 必须**显式声明映射**，不能靠约定。此项留给 `DEC-AUTH-002` 一并裁定。

---

## 8. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| V1.0 | 2026-12-14 | 建立；裁定 `CANCELED`（单 L）/ `SUCCESS` 全平台统一；建成「状态机总表」（14 个状态机 + 终态集合对照 + 6 条统一规则）；明确状态码变更走 schemaVersion 破坏性升级；记录本次变更在实现前的最佳时机 |
| V1.1 | 2026-12-14 | 补登 4 个状态机至 18 项（Evaluation Run / Service 健康 / Alert Instance / Incident），解决 `DEP-PRD-067`；统一规则由 6 条扩至 11 条，新增「健康是持续状态非操作结果」「告警无失败态」「Alert 恢复 ≠ Incident 关闭」等语义区分 |