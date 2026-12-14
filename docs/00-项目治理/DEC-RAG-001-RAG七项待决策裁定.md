# DEC-RAG-001 RAG 七项待决策裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | DEC-RAG-001（含 `DEC-RAG-015`~`021` 七项） |
| 决策主题 | Retrieval Profile 归属、Retrieval Record 边界、Evidence/Context 持久化、激活协议、调试 API、留存分档 |
| 文档状态 | `CONFIRMED` |
| 决策日期 | 2026-12-14 |
| 关联文档 | `PRD-05-RAG检索与问答需求.md` V1.1 §15.1 / §20.5 |
| 依据 | 数据字典、API 契约、RAG 与文档处理设计、Java-Python 职责边界、PRD-01 留存原则 |

---

## 0. 裁定前的关键事实核验

| 事实 | 来源 | 对决策的影响 |
|---|---|---|
| `ai_knowledge_base` 已有 `profile_version` 字段 | 数据字典 §2 第 33 行 | **Embedding Profile 的版本锚点已存在**，无需新建 embedding profile 表 |
| `retrieval_record` 已有 `profile` 字段 | 数据字典 第 66 行 | **Retrieval Profile 的参数快照已有落点**，无需新建 retrieval_profile 表 |
| `retrieval_record.execution_id` 可空 | 数据字典第 66 行「ref engine_execution 可空」 | 独立检索合法，无需创建 Platform Task |
| `retrieval_record` 已有 `evidence_ids` / `context_ref` / `timings` / `filter_summary` | 同上 | Evidence Map 与 Context 的**引用式**落点已存在 |
| API 契约仅 2 个检索接口 | API契约.md 第 30 / 54 行 | 另外 8 个须作为新增提案收敛 |
| PRD-01 留存「由平台和租户策略共同约束」 | PRD-01 第 903 行 | 留存**不设固定天数**，按数据分级 + 策略驱动 |

> **核心结论：七项决策全部可以在「不新增任何数据库表」的前提下落地。** 这是本轮最重要的判断。

---

## 1. 七项决策

### 决策①（`DEC-RAG-015`）Retrieval Profile 管理归属：P0 不建版本化实体，采用「KB 级默认 + 运行快照」

**裁定**：P0 **不新增** `retrieval_profile` / `retrieval_profile_version` / `retrieval_profile_history` 任何表。采用两级机制：

| 级别 | 载体 | 说明 |
|---|---|---|
| 默认参数 | **知识库配置**（Java 侧，随 KB 保存） | 该 KB 的默认 TopK / 阈值 / 策略 |
| 运行快照 | **`retrieval_record.profile`**（已存在字段） | 每次检索实际使用的完整参数快照（JSON） |

**理由**：

1. RAG-006 只要求「绑定实际使用的 Retrieval Profile」+ Trace 可还原；RAG-085/086 只要求「保存实际版本」+「修改不改历史」。**参数快照即可满足，无需独立版本化资源**。
2. `ai_knowledge_base.profile_version` 已存在，但它锚定的是 **Embedding Profile**（索引构建），**不是** Retrieval Profile。两者不可复用同一字段。
3. 新建版本化实体需配套迁移、权限、审计、UI，**P0 收益不足**。

**必须满足的五条**（承接 PRD-05 §10.3.1）：

1. 检索参数必须可追踪。
2. 历史执行必须能还原实际参数。
3. 已执行的检索不因配置更新而改变历史记录。
4. 调试参数不能覆盖 Mandatory Filter。
5. 参数修改不能改变已激活 Generation。

**演进路径**：P1 若需「多策略并存 / 策略对比实验 / 参数灰度」，再引入 Java 版本化实体（届时新建表并登记依赖）。

---

### 决策②（`DEC-RAG-016`）独立 Retrieval Record：写入但不建通用任务状态机

**裁定**：

| 场景 | `retrieval_record` | `execution_id` | 是否创建 Platform Task |
|---|---|---|---|
| 独立检索 | ✅ 写入 | **NULL** | ❌ **否** |
| Agent 内检索 | ✅ 写入 | 关联所属 Execution | ❌ 否（复用已有 Execution） |
| Workflow 内检索 | ✅ 写入 | 关联所属 Execution | ❌ 否（复用已有 Execution） |

**状态机**：独立检索复用 PRD-05 §6.1 的 **11 态**（`CREATED` → … → `COMPLETED`），**状态仅存于 `retrieval_record` 自身，不进入平台通用任务状态机**。

**理由**：

1. 数据字典已明确 `execution_id` **可空**，即设计上已允许独立检索。
2. 若独立检索也建 Platform Task，会让「所有检索」都产生通用任务记录，与「检索是轻量同步/半同步操作」的产品定位冲突，且会造成任务列表噪音。
3. Agent/Workflow 场景下检索是执行的一部分，**必须**可关联到所属 Execution 以便统一 Trace。

**禁止**：独立检索不得伪造 `execution_id`；不得为独立检索创建空壳 Execution。

---

### 决策③（`DEC-RAG-017`）Evidence Map：P0 只持久化「引用指针」，不持久化映射表

**裁定**：P0 **不新增** `evidence_map` 表，**不持久化完整映射**。持久化内容分为两类：

| 内容 | 是否持久化 | 落点 |
|---|---|---|
| Evidence ID 列表 | ✅ 是 | `retrieval_record.evidence_ids`（已存在） |
| 引用指针（`document_id` / `document_version_id` / `chunk_id` / `locator` / `embedding_profile_hash`） | ✅ 是（随 Citation 元数据） | Citation 元数据存储 |
| Evidence **正文副本** | ❌ **否** | 不存 |
| Evidence **授权状态快照** | ⚠️ 仅当前值 | 展示时实时复查，不存历史 |

**关键区分**：

> **「映射」不是「副本」。** Evidence Map 的本质是「Evidence ID → 来源指针」的解析关系。存指针是合法的可回溯；存正文是制造第二份受保护数据。

**理由**：

1. 若持久化完整映射（含正文），则删除文档时必须清理**两份**数据，漏删即越权。
2. 正文副本会绕过原文 ACL 与生命周期控制（PRD-05 RAG-059 明确禁止）。
3. `evidence_ids` + Citation 元数据已满足「可回溯到原文位置」的验收要求。

**运行时有效范围**：Evidence Map 在单次执行内有效；执行结束后，可由 `evidence_ids` + Citation 元数据重建「指针视图」，但**不保证正文可重建**——若原文已删除，不可重建正文正是**正确行为**。

---

### 决策④（`DEC-RAG-018`）Context 持久化：P0 不存全文，只存引用与 Hash

**裁定**：P0 **不持久化完整 Context**。持久化字段：

| 字段 | 是否持久化 | 落点 |
|---|---|---|
| `context_ref`（受控引用） | ✅ 是 | `retrieval_record.context_ref`（已存在） |
| `context_hash` | ✅ 是 | 运行记录 |
| Token 数 | ✅ 是 | `timings` 或运行记录扩展 |
| 被排除证据 ID + 原因 | ✅ 是 | 运行记录（用于解释「为什么没覆盖某文档」） |
| Context **全文** | ❌ **否** | 不存 |

**理由**：

1. Context 是 Evidence 正文的**拼接产物**。持久化全文 = 第二次存正文副本，风险与决策③相同。
2. `context_ref` 已存在，说明设计意图就是「引用而非明文」。
3. 需要排查时，可基于 `evidence_ids` + 组装配置**重建**（证据未删则成功，已删则如实失败）。

**脱敏摘要例外**：若审计确需「本次上下文包含哪些文档」，存**文档 ID + 段落定位 + Token 数**的摘要即可，**不存正文**。

---

### 决策⑤（`DEC-RAG-019`）Generation 激活与投影一致性：引入投影状态机 + fail-closed

**裁定**：定义 Generation 的**执行侧投影状态**（Python `ai_engine_db`）：

| 投影状态 | 含义 | 是否可检索 |
|---|---|---|
| `NOT_APPLIED` | 尚未应用激活 | ❌ |
| `APPLYING` | 应用中 | ❌ |
| `APPLIED` | 已确认应用 | ✅（且需 Java 指针匹配） |
| `APPLY_FAILED` | 应用失败 | ❌ |
| `STALE` | 曾应用但已失效（被新代次取代） | ❌ |

**可检索判定（两个条件必须同时成立）**：

```
可检索(G) = (Java.active_generation_id == G) AND (Python.projection_state(G) == APPLIED)
```

**激活协议（10 步，细化 PRD-05 §12.4）**：

```text
1. Python 构建 G，核验 Chunk 数 / Manifest Hash / Embedding Profile / 向量完整性
2. Python 置 projection_state(G) = NOT_APPLIED
3. Python 报告 READY（含 G 与核验摘要）
4. Java 校验 KB 归属、版本、激活条件
5. Java 原子更新 active_generation_id = G，签发激活命令（带 activation_epoch）
6. Python 校验 epoch（丢弃乱序/过期命令），置 APPLYING
7. Python 应用投影，成功后置 APPLIED，返回确认（含 G + epoch）
8. Java 收到确认后更新「可检索状态投影」
9. 新请求只绑定满足【可检索(G)】的代次
10. 对账任务扫描：未确认 / 乱序 / 重复 / 丢失事件，修正两侧状态
```

**九条必须满足（承接 PRD-05 §12.4）** → 见该节。补充三条协议级约束：

| # | 约束 |
|---|---|
| A | **激活命令幂等**：同 `activation_epoch` 重复投递不重复应用 |
| B | **乱序丢弃**：`epoch` 小于当前已知值的命令必须丢弃 |
| C | **超时 fail-closed**：确认超时**不回退旧 Generation**，而是拒绝新检索 + 告警 |

> **为什么超时不回退？** 旧 Generation 可能绑定已撤销的授权范围。回退等于「用过期授权继续服务」，比拒绝服务更危险。**宁可短暂不可用，不可越权可用。**

**禁止**：不得因 `APPLY_FAILED` 自动回退到上一个 `STALE` 代次；必须人工/自动修复后重新应用。

---

### 决策⑥（`DEC-RAG-020`）新增调试 API：8 个提案收敛为 4 个

**裁定**：公网与内部新增接口各收敛为「详情 + 分层裁剪」模式，避免接口爆炸与授权口子扩散。

**公网（Java）**：

| Method | Path | 状态 | 说明 |
|---|---|---|---|
| POST | `/api/v1/knowledge-bases/{kbId}/search` | ✅ 已有 | 执行检索（含 test 模式由 body 区分） |
| ~~POST~~ | ~~`/api/v1/knowledge-bases/{kbId}/search/test`~~ | ❌ **取消** | **合并进 `/search`**，用 `mode: "test"` 区分，动作校验为 `retrieval:test` |
| GET | `/api/v1/retrievals/{retrievalRunId}` | ⏳ 新增 | 检索记录详情（元数据） |
| GET | `/api/v1/retrievals/{retrievalRunId}/trace` | ⏳ 新增 | **分层裁剪响应**（见下） |
| ~~GET~~ | ~~`/retrievals/{id}/evidence`~~ | ❌ **取消** | 合并进 `/trace` |
| ~~GET~~ | ~~`/retrievals/{id}/context`~~ | ❌ **取消** | 合并进 `/trace`，按权限填充 |

**内部（Python）**：

| Method | Path | 状态 | 说明 |
|---|---|---|---|
| POST | `/internal/v1/retrievals` | ✅ 已有 | 执行 Pipeline |
| GET | `/internal/v1/retrievals/{retrievalRunId}` | ⏳ 新增 | 内部执行状态 + Trace（**合并**） |
| ~~GET~~ | ~~`/internal/v1/retrievals/{id}/trace`~~ | ❌ **取消** | 合并进上一条 |
| POST | `/internal/v1/retrievals/{retrievalRunId}/verify` | ⏳ 新增 | 引用补充核验 |

**净结果**：公网新增 **2 个**（详情、trace）+ 内部新增 **2 个**（详情、verify）= **4 个**，原 8 个提案撤销 4 个。

**`/trace` 的分层裁剪响应**（对应 PRD-05 §4.4 三层权限）：

```jsonc
{
  "traceMetadata": { /* L1：retrieval:view_trace 即可 */ },
  "context":       { /* L2：需 Context 访问授权，否则字段省略 */ },
  "documents":     [ /* L3：需 document:view_content + ACL，否则仅 ID */ ]
}
```

**服务端按权限决定填充哪些字段**，而非用不同接口区分——这样**单一授权检查点**，避免多处授权逻辑不一致。

**禁止**：客户端用 query 参数「请求更高权限的字段」；字段填充必须由服务端根据授权结果决定。

---

### 决策⑦（`DEC-RAG-021`）留存期限：按数据分级 + 策略驱动，不设固定天数

**裁定**：不硬编码留存天数（与 PRD-01「平台和租户策略共同约束」一致）。按七级分类：

| 级别 | 数据 | 留存策略 | 删除方式 |
|---|---|---|---|
| L1 | Retrieval 元数据（ID / 状态 / 耗时 / 计数） | 跟随平台运行记录策略 | 定期清理 |
| L2 | Query Hash | 同 L1 | 同 L1 |
| L3 | **Query 原文** | **敏感数据策略，默认短保留，可配置为不存储** | 覆盖或物理删除 |
| L4 | Evidence 引用指针 | **跟随 Document 生命周期**（文档删则指针失效） | 随文档删除级联 |
| L5 | **Context 全文** | **不持久化**（决策④） | — |
| L6 | Trace 脱敏元数据 | 跟随运行记录策略 | 定期清理 |
| L7 | Citation 元数据 | 跟随运行记录策略 | 定期清理 |

**三条硬约束**：

1. **L3 与 L7 解耦**：可保留 Citation 元数据用于审计，但**不得因此保留可读取的文档正文**。
2. **L4 随文档失效**：文档删除后，Evidence 指针必须标记失效，不得继续解析。
3. **审计留存不等于正文留存**（承接 PRD-05 §11.4）。

**可配置项**（交由平台/租户策略）：L1/L2/L6/L7 的保留窗口、L3 是否存储原文及保留窗口。

---

## 2. 决策汇总表

| 编号 | 决策 | 是否新增表 |
|---|---|---|
| `DEC-RAG-015` | Retrieval Profile：KB 默认 + 运行快照，不建版本化实体 | **否** |
| `DEC-RAG-016` | 独立检索写 Retrieval Record，`execution_id` 为 NULL，不建通用任务状态机 | **否** |
| `DEC-RAG-017` | Evidence Map 只存引用指针，不存正文副本 | **否** |
| `DEC-RAG-018` | Context 只存 `context_ref` + Hash，不存全文 | **否** |
| `DEC-RAG-019` | 投影五态 + 双条件可检索判定 + 超时 fail-closed | **否**（状态存 engine DB 已有表或扩展字段） |
| `DEC-RAG-020` | 调试 API 8 → 4，`/trace` 分层裁剪 | **否** |
| `DEC-RAG-021` | 留存按七级分类 + 策略驱动，不设固定天数 | **否** |

> **七项决策合计新增数据库表数 = 0。**

---

## 3. 需同步的下游文件

| 文件 | 需同步内容 | 状态 |
|---|---|---|
| `PRD-05` §15.1 / §20.5 | 七项 `OPEN` → `CONFIRMED` | ⏳ 待改 |
| `PRD-05` §9 | 接口收敛：撤销 4 个提案，`/search/test` 合并 | ⏳ 待改 |
| `07-接口与事件契约/API契约.md` | 新增 4 个接口；`/search` 增加 `mode` 字段 | ⏳ 待改 |
| `06-数据库设计/数据字典.md` | `retrieval_record` 补投影状态说明；明确 `profile` 语义 | ⏳ 待改 |
| `DOC-002` | 依赖状态更新 | ⏳ 待改 |

---

## 4. 本轮未做

- ❌ 未修改 API 契约（下一轮）
- ❌ 未修改数据字典（下一轮）
- ❌ 未定义 `activation_epoch` 的具体数值方案
- ❌ 未定 L3 Query 原文的默认保留窗口具体数值
- ❌ 未处理 `DEC-PRD-002` §6 的 Delegation 字段命名冲突（独立问题）

---

## 5. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| V1.0 | 2026-12-14 | 建立；裁定 `DEC-RAG-015`~`021` 七项，**全部不新增表**；核验 6 项现有字段作为裁定依据；收敛调试 API 8→4；定义投影五态与 fail-closed 原则 |