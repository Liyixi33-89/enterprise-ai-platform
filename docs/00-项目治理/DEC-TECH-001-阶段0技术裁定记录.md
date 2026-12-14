# 阶段 0 裁定记录：关系基数、生命周期状态、Outbox 租约、Workflow 节点

| 文档属性 | 内容 |
|---|---|
| 记录编号 | `DEC-TECH-001` |
| 记录日期 | 2026-12-14 |
| 关联 | `AUDIT-GAP-001` §3.1 / §3.5 / §3.6 / §3.7 |
| 状态 | **3.1 / 3.6 已裁定（用户）**；3.5 / 3.7 **已落地数据字典** |
| 目的 | 关闭 DB 设计前置阻塞 |

---

## 一、3.6 Workflow 节点 P0 范围 —— ✅ 已裁定

### 裁定内容

> **采用方案 A：P0 支持 11 型节点。**
>
> `START` / `END` / `LLM` / `RAG` / `TOOL` / `CONDITION` / `AGENT` / `PARALLEL` / `MERGE` / `HUMAN_APPROVAL` / `TRANSFORM`

### 与既有设计的关系

| 文档 | 当前记载 | 裁定后 |
|---|---|---|
| `总 PRD §4` L50 | 「六型单 token DAG」 | ⚠️ **需更新为 11 型** |
| `05-Python-AI架构/Workflow与异步任务设计.md` L9 | 「首版 START/END/LLM/RAG/TOOL/CONDITION，单 token DAG；扩展阶段 Agent/HTTP/Parallel/Loop/Approval/SubWorkflow」 | ⚠️ **需更新** |
| `ADR-211` | 首版六型 | ⚠️ **需更新** |
| `PRD-08` §3 | 原定 11 型 P0，已登记三方案并建议 C | ✅ **与裁定一致，可关闭 `DEC-WF-002`** |

### 必须同步的后果（不可遗漏）

**裁定 A 意味着 5 个新增节点必须各自补齐「协议 + 预算」**，这是设计文档 L9 对扩展阶段的既有要求：

| 节点 | 需要补齐的内容 |
|---|---|
| `AGENT` | 调用已发布 AgentVersion 的协议（入参映射、结果引用、失败处理、预算传递） |
| `PARALLEL` | 并行分支协议（fan-out 语义、分支 ID、并发上限、失败聚合策略） |
| `MERGE` | 汇合协议（与 `PARALLEL` 配对、汇合模式、部分失败处理） |
| `HUMAN_APPROVAL` | **审批协议（与 `ADR-207` 一次性消费绑定、超时/撤销、payloadHash 绑定）** |
| `TRANSFORM` | 映射协议（输入输出映射、类型校验、是否可替代变量引用） |

> ⚠️ **其中 `HUMAN_APPROVAL` 风险最高**：它不是普通节点，而是一个「会阻塞的持久化等待态」，必须与 `ADR-207` 审批状态机（`PENDING/APPROVED/REJECTED/EXPIRED/REVOKED/CONSUMED/CANCELED`）和一次性消费机制严格对齐。**若协议未完成，高风险 Tool 在 Workflow 内仍须禁用。**

### 关于 `TRANSFORM` 的一个待确认点

设计文档 L11 的校验规则已含「变量 `literal`/`ref` 类型、JSON Schema、**支配关系**」。

**若 6 型的变量引用机制已足以跨节点传值，则 `TRANSFORM` 节点可能冗余。**

**建议**：在补 `TRANSFORM` 协议前先确认这一点。若确认冗余，可降为「不单独设节点」，实际为 **10 型**。

---

## 二、3.1 三实体关系基数 —— 技术建议

### 结论

| 关系 | 建议 | 依据 |
|---|---|---|
| **Run → Task** | **1 : N** | 一个 Run 可产生多个 Task（如重建索引、补派发、独立重试派发） |
| **Task → Execution** | **1 : 1** ⚠️ **修正 ADR-208 的表述** | 见下方冲突分析 |
| **Execution → Task** | **1 : 1（必须唯一）** | 与 ADR-208「建议确认」一致；`engine_execution.run_id` 为 **UK** |
| **Execution → Run** | **1 : 1** | `engine_execution.run_id` **UK** 唯一约束直接决定 |

### ⚠️ 发现一处隐含冲突

**ADR-208 §4 表述**：

> Task → Execution：一个 Task 可以有**多个执行尝试**，但必须经过明确重试策略 —— 待确认

**数据字典 `engine_execution`**（L60）：

```text
run_id/user_id/type/config_version/manifest_json/hash/status/deadline
/lease_owner/lease_until/fencing_token
```

关键：**`run_id UK`**（唯一约束）+ 注释「run_id UK，Java task 弱引用」。

**冲突点**：若 Task → Execution 为 1:N（多条 execution 行），则每个 Execution 绑定的 `run_id` 必然不同，与「Run → Task 1:N」叠加后会产生 **Run : Task : Execution = 1 : N : N** 的链式膨胀；而 `run_id UK` 又强制 **Execution : Run = 1:1**。

### 推荐解释（与数据字典一致）

**「多个执行尝试」指的是 `execution` 内部的 `attempt` 递增，不是多条 execution 行。**

证据：

| 证据 | 内容 |
|---|---|
| `engine_step` | 含 `attempt` 字段，注释「不覆盖旧失败」 |
| `engine_usage_event` | 含 `attempt`，`UK tenant,call,attempt` |
| `ai_usage_record` | 含 `attempt_no`，`UK tenant,call,attempt` |
| `engine_execution.run_id` | **UK**（一 Run 一 Execution） |
| ADR-208 §12/§13 | 恢复沿 `checkpoint`，**不新建 Execution** |

**因此**：

```text
Run 1 ──── N Task          （新任务才会新建 Task）
Task 1 ──── 1 Execution    （与 run_id UK 一致）
Execution 1 ── N Attempt   （attempt 是 execution 内字段，非独立行）
```

### 需要你确认的一句话

> **「Task 重试不产生新的 Execution，而是在同一 Execution 内递增 `attempt`。」**

若同意，ADR-208 §4 的「多个执行尝试」应改述为「**同一 Execution 内的多次 attempt**」，并在 §4 表内把 `Task → Execution` 标为 **1:1（确认）**。

**若不同意**（即重试要新建 Execution 行），则必须**去掉 `engine_execution.run_id` 的 UK 约束**，并在 `engine_execution` 增加 `attempt_no` 参与唯一键 —— 这是一次更大的 DDL 变更。

---

## 三、3.5 生命周期状态存哪一份 —— 技术建议

### 结论

> **各资源自身的 `status` 是唯一真源；`ResourceLifecycleRecord` 不存 `lifecycle_status`。**

### 依据

| 依据 | 内容 |
|---|---|
| 数据字典 L34 `ai_document` | 已有 `status` + `deleted_at`，注释「删除先撤权」 |
| 数据字典 L44 `ai_conversation` | 已有 `status` + `retention_policy` |
| 数据字典 L85 | 「Java 文档 **DELETING 立即撤授权**」—— DELETING 是资源自身状态 |
| PRD-04 L224-225 | Generation 9 态含 `DELETING`/`DELETED`，是**具体资源状态机** |
| PRD-17 §7.2 自身警告 | 「不能重复维护两个互相冲突的状态真源」 |

### 推荐 `ResourceLifecycleRecord` 的定位

**治理扩展表**（仅对需要生命周期治理的资源建 1:1 行），**只存跨资源通用治理字段**：

| 字段 | 说明 |
|---|---|
| `resource_type` + `resource_id` + `tenant_id` | 定位资源（联合唯一） |
| `retention_policy_id` | 保留策略绑定 |
| `expires_at` | 到期时间 |
| `deletion_command_id` | 当前删除命令 |
| `deletion_requested_at` | 删除请求时间 |
| `deletion_completed_at` | 删除完成时间 |
| `row_version` | 乐观锁 |
| ~~`lifecycle_status`~~ | **❌ 不存** |

### 为什么不存 `lifecycle_status`

1. **避免双写**：删除时既要改 `ai_document.status` 又要改本表，任一处失败即不一致。
2. **避免双读歧义**：查询「所有 DELETING 资源」时，两个字段都可能答，但答案可能不同。
3. **跨资源视图可用视图/查询解决**：需要「全局 DELETING 列表」时，`UNION` 各资源表 + 本表治理字段即可，无需冗余状态列。

---

## 四、3.7 Outbox 租约字段 —— 技术建议

### 结论

> **以 `engine_execution` 为模板，把单 `lease` 拆为 `lease_owner` + `lease_until` + `fencing_token`，并补 `retry_count` + `last_error`。**
> 适用于 **`engine_outbox`** 与 **`platform_outbox`** 两张表。

### 依据

**`ADR-208 §6.4`（`PROPOSED`）已明确要求**：

> 现有《数据字典》的 `engine_outbox.lease` 是单字段，**无法同时表达「持有者」与「到期时间」**。若要落地本节的抢占与 Fencing，须把该字段拆为 `lease_owner` + `lease_until`，属 **DDL 变更**。

**对比现状**：

| 表 | 租约字段 | 是否达标 |
|---|---|---|
| **`engine_execution`**（L60） | `lease_owner` / `lease_until` / `fencing_token` | ✅ **完整模板** |
| `engine_outbox`（L78） | `lease`（单字段） | ❌ |
| `platform_outbox`（L53） | `lease`（单字段） | ❌ |

> **同一系统中两种租约建模不一致** —— 这是 ADR-208 已登记的 `BLOCK-ADR208-003`。

### 推荐字段定义

| 字段 | 类型建议 | 说明 |
|---|---|---|
| `lease_owner` | `VARCHAR(64)` | Relay 实例标识 |
| `lease_until` | `TIMESTAMPTZ` | 租约到期（扫描条件） |
| `fencing_token` | `BIGINT` | 防陈旧写入，每次抢占递增 |
| `retry_count` | `INT NOT NULL DEFAULT 0` | 重试计数 |
| `last_error` | `TEXT`（或 `VARCHAR(512)`） | 最近失败原因，脱敏 |

### 为什么必须补 `retry_count` 与 `last_error`

ADR-208 §6.4 要求 Relay 具备「**发送失败重试、指数退避与随机抖动、最大重试次数、死信处理**」——**这些都需要计数与原因持久化**；无 `retry_count` 则无法判定「达到最大重试次数」，无 `last_error` 则 DEAD 队列无法排障。

### 索引建议

| 索引 | 用途 |
|---|---|
| `(status, available_at)` | 已有（L53 注释提到） |
| `(lease_until)` | 租约过期扫描 |
| `(status, retry_count)` | 死信筛选 |

---

## 五、采纳后需同步的文档

| 文档 | 需改动 | 触发 |
|---|---|---|
| `总 PRD §4` L50 | 「六型」→ 11 型 | 3.6 = A |
| `Workflow与异步任务设计.md` L9 | 首版节点清单 | 3.6 = A |
| `ADR-211` | 首版六型 → 11 型 | 3.6 = A |
| `PRD-08` §3.2 / `DEC-WF-002` | 关闭，标 A | 3.6 = A |
| `ADR-208` §4 | `Task → Execution` 改 1:1（若采纳） | 3.1 |
| `ADR-208` §6.4 / `BLOCK-ADR208-003` | 关闭，标已定 DDL 方案 | 3.7 |
| `数据字典` `engine_outbox` / `platform_outbox` | 拆分 lease + 补两字段 | 3.7 |
| `PRD-17` §7.2 | 明确不存 `lifecycle_status` | 3.5 |

---

## 六、修订历史

| 版本 | 日期 | 内容 |
|---|---|---|
| V1.0 | 2026-12-14 | 3.6 裁定 A（11 型）；3.1 发现 `run_id UK` 与 ADR-208 「多执行尝试」的隐含冲突并给出解释；3.5 建议各资源 `status` 为唯一真源；3.7 以 `engine_execution` 为模板补 5 字段 |