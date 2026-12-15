# DEC-API-003 状态枚举与投影映射裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-API-003** |
| 决策主题 | ①Execution 状态枚举真源（DDL 11 态 vs CONTRACT-008 §7.4 七态）②Run/Task 投影状态与 Execution 状态的命名差异 ③状态投影映射的唯一真源位置 |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-15 |
| 关联文件 | `CONTRACT-008` §7、`CONTRACT-007`、`database/ai_engine_db/ddl/01_engine_core.sql`、`02_engine_result.sql`、`contracts/security/manifest.schema.json` |
| 阻塞范围 | CONTRACT-008 状态投影 Schema；CONTRACT-007 节点状态；事件契约的事件类型 |

---

# 0. 为什么要裁

在落地 `CONTRACT-008`（Run/Task/Execution 状态投影）时发现三处冲突：

| # | 冲突 | 证据 |
|---|---|---|
| 1 | **Execution 状态数量不一致** | `CONTRACT-008` §7.4 列 7 个；DDL `ck_engine_execution_status` 实际约束 **11 个** |
| 2 | **"超时"命名不一致** | `CONTRACT-008` §7.4 写 `TIMEOUT`；DDL 写 `TIMED_OUT`；Run/Task 投影也写 `TIMED_OUT` |
| 3 | **"成功"命名不一致** | Execution 用 `SUCCESS`；Run/Task 投影用 `SUCCEEDED` |

**若不定裁，三种后果**：
- Schema 按 §7.4 生成 → 与 DDL 不符 → 执行层写不进去
- Schema 按 DDL 生成 → 与文档不符 → 消费者按文档实现会漏处理 4 个状态
- 两处各按一处 → `TIMEOUT` / `TIMED_OUT` 混用 → 状态机分支永不命中

---

# 1. 事实核查

## 1.1 DDL 真源：`engine_execution` 11 态

来源：`database/ai_engine_db/ddl/01_engine_core.sql:72-87`，约束名 `ck_engine_execution_status`：

```
ACCEPTED, QUEUED, RUNNING, WAITING, WAITING_APPROVAL,
CANCEL_REQUESTED, SUCCESS, FAILED, CANCELED, UNKNOWN, TIMED_OUT
```

## 1.2 文档：`CONTRACT-008` §7.4 列 7 态

```
CREATED, RUNNING, WAITING, SUCCESS, FAILED, CANCELED, TIMEOUT
```

## 1.3 差异明细

| DDL 有 | §7.4 有 | 差异 |
|---|---|---|
| `ACCEPTED` | — | **DDL 多** |
| `QUEUED` | — | **DDL 多** |
| `WAITING_APPROVAL` | — | **DDL 多** |
| `CANCEL_REQUESTED` | — | **DDL 多** |
| `UNKNOWN` | — | **DDL 多** |
| — | `CREATED` | **文档多** |
| `TIMED_OUT` | `TIMEOUT` | **命名冲突** |

## 1.4 `UNKNOWN` 状态的特殊性

`CONTRACT-008` §597 明确要求：

> 如执行内部还存在 UNKNOWN 节点或外部副作用核验，必须在执行级等待或核验信息中体现，**不能未经核验就将整体执行认定为普通失败**。

而 DDL 有 `UNKNOWN`，§7.4 没有。**这说明 §7.4 的七态表是简化版，遗漏了关键的 UNKNOWN。**

## 1.5 其他执行层枚举（同时核实）

| 表 | 字段 | 值 |
|---|---|---|
| `engine_step` | `step_status` | PENDING, RUNNING, WAITING, SUCCESS, FAILED, CANCELED, UNKNOWN, SKIPPED (8) |
| `engine_attempt` | `attempt_status` | RUNNING, SUCCESS, FAILED, CANCELED, UNKNOWN, TIMED_OUT (6) |
| `tool_execution` | `tool_status` | CREATED, RUNNING, WAITING_APPROVAL, SUCCESS, FAILED, UNKNOWN, CANCELED (7) |
| `workflow_node_execution` | `node_status` | PENDING, RUNNING, WAITING, SUCCESS, FAILED, CANCELED, SKIPPED, UNKNOWN (8) |

**共同规律**：执行层统一用 **`SUCCESS`** 与 **`TIMED_OUT`**，且都含 `UNKNOWN`。

---

# 2. 裁定

## 2.1 裁定一：执行层以 DDL 为真源，11 态

| 项 | 裁定 |
|---|---|
| `ExecutionStatus` 枚举 | **以 DDL `ck_engine_execution_status` 为准（11 态）** |
| `CONTRACT-008` §7.4 | 修正为 11 态，并标注 `CREATED` 不属执行状态 |

**理由**：

1. **DDL 是执行层的实际约束**。Python 写库时若状态不在枚举内，数据库直接拒绝——文档写错了不影响运行，但 Schema 按文档生成就会与 DB 冲突。
2. DDL 的 11 态覆盖了 §7.4 遗漏的 `UNKNOWN`，而 §597 又明确要求保留 UNKNOWN 语义——**文档自相矛盾，DDL 才是自洽的**。
3. `ACCEPTED` / `QUEUED` / `CANCEL_REQUESTED` 是投影所需的中间态，缺失会导致「命令已投递但尚未开始」这段无状态可表达。

### 为什么 `CREATED` 不在 Execution 状态里

§7.4 的 `CREATED` 是误植。依据：
- `engine_execution` 记录被创建时即进入 `ACCEPTED`（消息已被接受）
- 若需要「已建记录」语义，由 `createdAt` 时间戳表达，不需要单独状态
- `tool_execution` 有 `CREATED` 是因为 Tool 调用存在「已登记但未开始」的阶段，与 Execution 不同

## 2.2 裁定二：`TIMEOUT` 统一为 `TIMED_OUT`

| 层 | 统一值 |
|---|---|
| Execution | **`TIMED_OUT`** |
| Attempt | **`TIMED_OUT`** |
| Run 投影 | **`TIMED_OUT`** |
| Task 投影 | **`TIMED_OUT`** |

`TIMEOUT` 在 `CONTRACT-008` §7.4 属笔误，**全库统一为 `TIMED_OUT`**（DDL 与其余三处均已如此）。

## 2.3 裁定三：`SUCCESS` 与 `SUCCEEDED` 是**故意不同**，不是笔误

这是本裁定最需要说清的一点。

| 层 | 值 | 含义 |
|---|---|---|
| **执行层**（Execution/Step/Attempt/ToolExecution） | `SUCCESS` | **执行器报告的事实**：这次执行完成了 |
| **业务投影层**（Run/Task） | `SUCCEEDED` | **Java 计算的业务结论**：这次业务运行成功了 |

**为什么不统一**：

1. 二者是**不同的权威主体**。`SUCCESS` 由 Python 上报，`SUCCEEDED` 由 Java 根据业务规则计算（§7.2：「Run 状态由 Java 根据业务规则和 Python 执行事实计算」）。
2. **同名会诱发误用**：若都叫 `SUCCESS`，开发者容易直接把 Execution 的 `SUCCESS` 拷进 Run 的 `status` 字段，跳过了 Java 的业务判断——而这正是 §4.4 禁止的：
   > Java 不得凭自己的定时器或页面操作将 Python 尚未确认的 Execution 标记为 SUCCESS、FAILED 或 CANCELED。
3. 命名差异是**天然的边界提示**：看到 `SUCCEEDED` 就知道它在投影层。

> ⚠️ 但这也带来成本：跨层比对时必须显式映射，不能用 `==` 直接比较。
> 该成本由 §7.5 映射表承担，且映射表必须成为唯一真源（见裁定四）。

## 2.4 裁定四：状态投影映射表放进机器可读契约

`CONTRACT-008` §7.5 的映射表目前只在文档里，**无法被代码消费**。

| 项 | 裁定 |
|---|---|
| 映射表位置 | `contracts/state/state-projection.yaml`（新建） |
| 谁消费 | Java 投影逻辑、测试断言、文档生成 |
| 文档角色 | `CONTRACT-008` §7.5 只引用，不重复定义 |

**理由**：映射关系是**可执行的业务规则**（Java 用它算投影、测试用它断言），不是说明文字。放在文档里必然出现「文档改了代码没改」。

## 2.5 裁定五：`UNKNOWN` 不得折叠为 `FAILED`

DDL 有 `UNKNOWN`，`CONTRACT-005` §13.4 明确：

> 外部系统调用超时，不代表外部操作没有发生。

| 规则 | 强制方式 |
|---|---|
| `UNKNOWN` 不得映射为 `FAILED` | 映射表中 `UNKNOWN` → `WAITING`（需核验），**不是** `FAILED` |
| 未经核验不得认定失败 | Schema 用 `if/then`：`status=UNKNOWN` 时必须带 `reconciliationRequired: true` |

---

# 3. 对既有文件的修改

| 文件 | 改动 |
|---|---|
| `CONTRACT-008` §7.4 | 7 态 → 11 态；删 `CREATED`；`TIMEOUT` → `TIMED_OUT`；标注执行层真源为 DDL |
| `CONTRACT-008` §7.5 | 映射表补充 11 态映射，并声明真源迁至 `contracts/state/state-projection.yaml` |
| `contracts/state/state-projection.yaml` | **新建** |
| `contracts/security/execution-state.schema.json` | **新建** |

---

# 4. 后果

## 4.1 正面

- Schema 与 DDL 一致，Python 写入不会被约束拒绝。
- `UNKNOWN` 语义被保住，外部副作用核验不会被误判为失败。
- 映射表可被代码与测试共同消费。

## 4.2 接受的代价

- `SUCCESS` / `SUCCEEDED` 并存，跨层比较必须走映射表，不能直接 `==`。
  - 缓解：映射表入契约，且校验脚本禁止在投影层出现 `SUCCESS`。
- 11 态比 7 态复杂，前端状态机分支更多。
  - 缓解：前端只消费投影层（Run/Task），不直接消费 Execution 11 态。

## 4.3 明确不承诺

- **不承诺**执行层与业务层状态可以合一。这是**故意保留的双层设计**。
- **不承诺** `UNKNOWN` 会自动收敛。它需要人工或核验任务介入。

---

# 5. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DAPI3-001 | 执行层枚举一致 | Schema 与 DDL `ck_engine_execution_status` 完全一致（11 态） |
| DAPI3-002 | TIMEOUT 已清除 | 全库无 `TIMEOUT` 单独出现（除 `TIMED_OUT`） |
| DAPI3-003 | 投影层命名隔离 | Run/Task Schema 中不出现 `SUCCESS` |
| DAPI3-004 | 映射表为真源 | `state-projection.yaml` 存在且覆盖 11 态 |
| DAPI3-005 | UNKNOWN 不折叠 | 映射表中 `UNKNOWN` 不指向 `FAILED` |
| DAPI3-006 | 文档同步 | `CONTRACT-008` §7.4 已改为 11 态 |

---

# 6. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-15 | ①执行层以 DDL 为真源（11 态），§7.4 的 7 态遗漏了 UNKNOWN 等关键的 4 态 ②`TIMEOUT` 统一为 `TIMED_OUT` ③`SUCCESS`/`SUCCEEDED` 是故意不同（执行事实 vs 业务结论），不统一 ④映射表迁入机器可读契约 ⑤`UNKNOWN` 不得折叠为 `FAILED` | `CONFIRMED` |