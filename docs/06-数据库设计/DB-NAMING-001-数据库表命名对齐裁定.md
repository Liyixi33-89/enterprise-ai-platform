# DB-NAMING-001 数据库表命名对齐裁定（数据字典 ↔ DB-001~012）

| 属性 | 内容 |
|---|---|
| 文档编号 | **DB-NAMING-001** |
| 文档版本 | **V1.0** |
| 文档状态 | **`CONFIRMED`** |
| 建立日期 | 2026-12-15 |
| 触发原因 | DB-001~012 的初稿表名与 `数据字典`（DB-DUAL-1）系统性不一致：**22 张字典表在 12 份文档中缺失，45 张文档表名在字典中不存在** |

---

# 0. 本文档的定位

> **本文是命名裁定 + 迁移映射，不是表结构设计的第二次定义。**
>
> 冲突双方：
> - **`数据字典`（DB-DUAL-1）**：字段级真源，被 `ARCH`、`ADR`、`API契约`、`ER图` 广泛引用
> - **DB-001~012**：第三阶段产出的详细设计（含完整 DDL），初稿使用了一套**独立命名体系**

**裁定原则**：`数据字典` 已建立的表名**不轻易改名**（它是多份文档的引用锚点），但其**缺失的表与结构**由 DB 文档补齐；DB 文档的**新增表**按其语义归入既有前缀体系。

---

# 1. 冲突全量清单

## 1.1 统计

| 项 | 数量 |
|---|---|
| `数据字典` 表数 | 56（platform 36 + engine 20） |
| DB-001~012 表数 | 78 |
| **字典有、文档全无**（漏建） | **22** |
| **文档有、字典无**（新增或改名） | **45** |
| 双方一致的 | 34 |

## 1.2 22 张漏建表（必须补齐）

| 表 | 归属 | 应由哪份文档承接 |
|---|---|---|
| `sys_resource_acl` | platform | **DB-002**（现用 `auth_resource_acl`） |
| `ai_agent_config` | platform | **DB-006**（现用 `ai_agent`） |
| `ai_agent_tool` | platform | **DB-006**（现用 `ai_agent_tool_binding`） |
| `ai_agent_knowledge` | platform | **DB-006**（缺失） |
| `ai_tool_config` | platform | **DB-006**（现用 `ai_tool`） |
| `ai_workflow_config` | platform | **DB-006**（现用 `ai_workflow`） |
| `platform_task` | platform | **DB-007**（现用 `ai_task` + `ai_run`） |
| `ai_approval` | platform | **DB-008**（现用 `ai_approval_request`） |
| `ai_audit_log` | platform | **DB-008**（现用 `ai_audit_event` + `ai_audit_access_log`） |
| `ai_usage_record` | platform | **DB-008**（现用 `ai_usage_ledger` + `ai_usage_charge`） |
| `ai_evaluation_dataset` | platform | **DB-008 或新增 DB-015**（缺失） |
| `ai_evaluation_job` | platform | 同上 |
| `platform_outbox` | platform | **DB-011**（现用 `platform_outbox_event`） |
| `platform_inbox` | platform | **DB-011**（现用 `platform_inbox_message`） |
| `engine_outbox` | engine | **DB-011**（现用 `engine_outbox_event`） |
| `engine_inbox` | engine | **DB-011**（现用 `engine_inbox_message`） |
| `agent_execution_step` | engine | **DB-009**（缺失） |
| `document_processing_task` | engine | **DB-010**（缺失） |
| `document_chunk` | engine | **DB-010**（现用 `rag_chunk`） |
| `embedding_record` | engine | **DB-010**（现用 `rag_embedding`） |
| `retrieval_record` | engine | **DB-010**（缺失） |
| `evaluation_result` | engine | **DB-009 或 DB-010**（缺失） |

## 1.3 45 张文档新表（需裁定归属）

见 §3 映射表。

---

# 2. 命名裁定（6 条）

## 裁定 1：`sys_resource_acl` 必须保留（`auth_resource_acl` 作废）

| 项 | 内容 |
|---|---|
| **冲突** | DB-002 用 `auth_resource_acl`；`数据字典`/`ARCH-006` §8.2 用 `sys_resource_acl` |
| **裁定** | **保留 `sys_resource_acl`**，`auth_resource_acl` 作废 |
| **理由** | `ARCH-006` §8.2 已裁定「多态 ACL，Security 不认业务语义」并明确表名 `sys_resource_acl`，含 `subject_type`（`user`/`role`/`api_client`）与 `resource_type` 多态。这是 **`DEP-PRD-110` 的解决方案**，改表名会使该裁定失去锚点 |
| **动作** | DB-002 需把 `auth_resource_acl` 全文替换为 `sys_resource_acl`，并核对字段是否含 `subject_type`/`resource_type` |

## 裁定 2：`auth_*` 前缀仅用于纯认证域

| 项 | 内容 |
|---|---|
| **裁定** | 新增 `auth_` 前缀，仅限**认证会话与凭据**：`auth_session`、`auth_refresh_token` |
| **理由** | 这两个是 `数据字典` 的真实缺口（`ARCH-006` 有会话需求、`API契约` 有 Refresh 语义，但无表）。用 `auth_` 前缀可明确「非业务授权」 |
| **例外** | `auth_delegation_issuance` / `auth_delegation_revocation` **保留**（Delegation 是 Java 签发事实，属认证域），但需在字典登记 |
| **禁止** | `auth_resource_acl`（见裁定 1）；不得再新增其他 `auth_*` 业务表 |

## 裁定 3：配置主表统一用 `*_config`，去掉裸名

| DB 文档现名 | 裁定后 | 理由 |
|---|---|---|
| `ai_agent` | **`ai_agent_config`** | `数据字典` + `ARCH-013` §4.1 均用 `_config`；父表/版本表配对清晰（`_config` ↔ `_version`） |
| `ai_tool` | **`ai_tool_config`** | 同上 |
| `ai_workflow` | **`ai_workflow_config`** | 同上 |
| `ai_agent_tool_binding` | **`ai_agent_tool`** | 服从字典（`ARCH-013` §6.1 依赖图以此为准） |

> **原则**：`数据字典` 的 `{x}_config` + `{x}_version` 配对模式是**全平台一致的命名结构**，不得因单份文档简化而破坏。

## 裁定 4：`platform_task` 保留为 Run 实例表；Task 聚合与状态投影**分别独立**

> ⚠️ **2026-12-15 修正**：初版裁定「三表合并为一张 `platform_task`」经核对 DB-007 字段后**推翻**——三者语义不同，合并会丢失关键字段与聚合逻辑。

| 项 | 内容 |
|---|---|
| **冲突** | DB-007 用 `ai_task` + `ai_run` + `ai_run_status_projection`；字典仅 `platform_task` 一表 |
| **实际语义** | ① **Task**（聚合体，含 `task_code`/`priority`/`progress_percent`/`result_summary`，一个 Task 可含多个 Run）② **Run**（实例，含 `run_code`/`manifest_hash`/`deadline_at`/`request_id`）③ **状态投影**（投影，含 `last_event_sequence`/`projected_at`/`source_updated_at`） |
| **裁定** | **三张表都保留**，命名如下：<br>① `platform_task`（**Task 聚合体**，对齐字典既有名）<br>② `platform_run`（**Run 实例**，由 `ai_run` 改名）<br>③ `platform_run_projection`（**状态投影**，由 `ai_run_status_projection` 改名） |
| **理由 1** | `ADR-208` §5.1 定义的是 **Platform Task**（13 态）；DB-007 的 Task 聚合体与之对应，故 `platform_task` 应作 Task 而非 Run |
| **理由 2** | Run 的 `manifest_hash`/`deadline_at`/`request_id` 是 `ARCH-013` 决策 4 与 `ADR-208` 的核心字段，**Task 聚合体不需要这些**；合并会造成大量 NULL 列 |
| **理由 3** | 状态投影的 `last_event_sequence`/`projected_at` 是 `ARCH-005` §11.2「投影只加速不替代复查」的载体，**必须与 Run 本体分离**以便重建 |
| **理由 4** | 字典 `platform_task` 已含 `run_id` 全局 UK + `status_projection`——**这实际是三者合并的早期简化版**，DB-007 的拆分更准确，应据此**补登字典** |
| **动作** | ① DB-007 恢复三表并改用 `platform_*` 前缀；② 字典 `platform_task` 拆分描述需在 DB-013 修订时同步（登记 `DBN-DEC-006`） |

> **统一原则**：`platform_task` 单表无法同时承载「Task 聚合状态」与「Run 执行控制」而不产生大量 NULL。**按语义拆表优于按名称合并。**

## 裁定 5：账本与审计**各拆两表**，不强制合并

> ⚠️ **2026-12-15 修正**：初版裁定「`ai_usage_ledger`+`ai_usage_charge` → `ai_usage_record`；`ai_audit_event`+`ai_audit_access_log` → `ai_audit_log`」经核对 DB-008 字段后**修正为拆分保留**——它们语义不同，合并会丢失关键字段。

| 原 DB-008 现名 | 裁定后 | 语义 | 理由 |
|---|---|---|---|
| `ai_usage_ledger` | **`ai_usage_record`** | **用量账本**（Token 数、`usage_source`、`pricing_snapshot`、`amount`、`currency`） | 字典既有名，`ARCH-009` §10.3「Java 是唯一账本」的载体 |
| `ai_usage_charge` | **`ai_billing_charge`** | **费用明细**（按计费项拆分的费用行） | 账本是「一次调用的用量与金额」，charge 是「按价格项拆分的明细」。`ADR-205`/`ARCH-009` 只禁止**第二套账本**，不禁止账本→明细的一对多 |
| `ai_audit_event` | **`ai_audit_log`** | **审计事件**（操作者、动作、资源、决策、before/after） | 字典既有名，`ARCH-009` §9.2 审计记录结构 |
| `ai_audit_access_log` | **`ai_audit_access_record`** | **审计访问日志**（谁查了审计数据） | `ARCH-009` §19「审计查询必须鉴权」+ §18.3「导出必须审计」的载体。**审计查询本身也要被审计**，合并进 `ai_audit_log` 会造成自引用递归 |

> **统一原则**：**同一业务实体的不同抽象层级（账本 / 计费明细；事件 / 访问记录）应分表**，用外键关联，不得为了减少表数而合并。`ARCH-009` 禁止的是「两套账本」，不是「账本 + 明细」。

## 裁定 6：`rag_*` 前缀收敛

| DB 文档现名 | 裁定后 | 理由 |
|---|---|---|
| `rag_chunk` | **`document_chunk`** | 字典 + `ARCH-012` §11.3 + `ARCH-003` §15.2 均用 `document_chunk` |
| `rag_embedding` | **`embedding_record`** | 同上 |
| `rag_generation` | **保留**（登记为新增，对齐 `PRD-04` §9.4 九态） | Generation 在字典中只是 `ai_knowledge_base.active_generation_id` 弱引用，**缺实体表**——这是真实缺口 |
| `rag_index_profile` | **保留**（登记为新增） | Embedding Profile 实体化（`DEC-RAG-001` ① 裁定 P0 不建 `retrieval_profile*`，但**未禁止 `index_profile`**） |
| `rag_index_build` / `rag_generation_document` | **保留**（登记为新增） | 构建过程与文档关联 |

> **原则**：`rag_` 前缀原本不存在于任何既有文档，属 DB-010 自创。但它承载的**实体**是真实的，故改名为字典既有名（chunk/embedding），**新实体**（generation/profile/build）按 `rag_` 前缀保留并登记。

---

# 3A. 新增域命名裁定（DB-014/015/016，2026-12-15 追加）

> 三份新增文档引入 21 张表，全部无既有字典锚点。按以下前缀规则：

## 裁定 7：集成域统一 `api_*` / `integration_*` / `mcp_*`

| 前缀 | 语义 | 表 |
|---|---|---|
| `api_` | **外部调用主体**（不是平台 API） | `api_client` / `api_client_credential` / `api_permission_scope` |
| `integration_` | **外部系统连接** | `integration_connection` / `integration_connection_version` |
| `mcp_` | **MCP 生态** | `mcp_server_connection` / `mcp_discovered_tool` |
| `external_` | **外部调用记录** | `external_call_record` |

**为什么不用 `sys_`**：`sys_` 是平台身份/授权域（`sys_tenant`/`sys_user`/`sys_resource_acl`）。集成主体是**第四类身份**（`ARCH-014` §3.2），用独立前缀避免与平台内身份混淆。

**为什么 `api_permission_scope` 不用 `sys_`**：它是**映射层**，不是授权真源。若用 `sys_` 前缀会误导为平台授权表。

## 裁定 8：运营域统一 `ops_*`

| 表 | 说明 |
|---|---|
| `ops_service_metadata` | 服务元数据 |
| `ops_sli_definition` / `ops_slo_definition` | SLI/SLO |
| `ops_alert_rule` / `ops_alert_rule_version` | 告警规则 |
| `ops_alert_instance` / `ops_alert_event` | 告警实例与事件 |
| `ops_incident` / `ops_incident_alert_link` | Incident 与关联 |
| `ops_notification_policy` / `ops_notification_delivery` | 通知 |

**为什么不用 `ai_`**：运营域是**平台运维治理**，不涉及 AI 业务。`ai_` 前缀应保留给「AI 业务配置与账本」（`ai_model_version`/`ai_usage_record`）。

**为什么不用 `platform_`**：`platform_` 已用于「基础设施实体」（`platform_task`/`platform_outbox`/`platform_file`）。运营域是**业务治理**不是基础设施。

## 裁定 9：Manifest 与回执归 `ai_*`

| 表 | 理由 |
|---|---|
| `ai_manifest` | Manifest 是**配置快照**，与 `ai_*_version` 同域（`ADR-205` 决策 2 双 Hash 包含关系） |
| `ai_validation_receipt` | 回执是**配置发布校验**的产物，与 `ai_*_version` 同域 |

**为什么不用 `platform_`**：虽然由 `platform_run` 引用，但语义上属于「配置域」而非「任务域」。且 `ADR-205` 的双 Hash 关系（`Manifest Hash` 包含 `Config Hash`）要求两者在同一命名空间便于理解。

## 裁定 10：`ops_alert_instance` / `ops_incident` 在字典中**不加粗**

> ⚠️ **实现约束**（2026-12-15 门禁发现）：`数据字典` 的表行格式为 `| 表名 | 字段 | 约束 |`，**表名不能加 `**` 粗体**——否则 `verify_docs.py` 的正则 `^\| ([a-z_]+) \|` 无法匹配，导致「字典表在 ER 图中未定义」误报。

**已在 §2.4 修正**。后续新增表一律不加粗。

---

# 3. 归属裁定：45 张新表的处置

## 3.1 保留（真实缺口，需登记入字典）

| 表 | 归属 | 依据 |
|---|---|---|
| `auth_session` | platform | `ARCH-006` 会话需求；`PRD-01` |
| `auth_refresh_token` | platform | Token 轮换需求 |
| `auth_delegation_issuance` | platform | `ADR-206` Delegation 签发需落库 |
| `auth_delegation_revocation` | platform | `ADR-206` 撤销记录 |
| `sys_organization` | platform | `PRD-01`「组织管理 **P1**」 |
| `sys_user_organization` | platform | 同上 |
| `ai_price_version` | platform | `AUDIT-GAP-001` ModelPriceVersion |
| `ai_billing_plan` | platform | `AUDIT-GAP-001` 预算 |
| `ai_billing_adjustment` | platform | `AUDIT-GAP-001` 调整 |
| `ai_approval_policy` | platform | 审批策略（`ADR-207` 隐含） |
| `ai_audit_event` / `ai_audit_access_log` | platform | 见 §3.2（需合并到 `ai_audit_log`） |
| `ai_workflow_edge` / `ai_workflow_node` | platform | Workflow 图结构（`DEC-TECH-001` 11 型节点需落库） |
| `rag_generation` | engine | `PRD-04` §9.4 九态、`ARCH-012` §11.4 |
| `rag_index_profile` | engine | Embedding Profile 实体化 |
| `rag_index_build` | engine | 构建过程 |
| `rag_generation_document` | engine | Generation ↔ DocumentVersion 多对多 |
| `engine_attempt` | engine | `ADR-208` Attempt；但**字典用 `engine_execution.attempt_no`**，见 §3.3 |
| `engine_artifact` | engine | 处理产物引用（`ARCH-012` §5.2） |
| `platform_file` / `platform_file_version` / `platform_file_upload_session` / `platform_file_deletion_job` / `platform_storage_object` / `platform_storage_policy` | platform | `ARCH-012` 对象存储（上传会话 12 态、删除 6 步） |

## 3.2 必须合并（避免第二真源）

| DB 文档现名 | 合并为 | 理由 |
|---|---|---|
| `ai_audit_event` + `ai_audit_access_log` | **`ai_audit_log`** | `ARCH-009` §9.2 只定义**一张**审计表（append-only）。拆两张会产生「审计事件在 A 表、访问记录在 B 表」的查询分裂 |
| `ai_usage_ledger` + `ai_usage_charge` | **`ai_usage_record`** | 见裁定 5 |
| `ai_run` + `ai_task` + `ai_run_status_projection` | **`platform_task`** | 见裁定 4 |
| `ai_message` | **`engine_message`**（迁到 Python 侧） | 消息正文归 Python（`ARCH-003` §13.1「Java 拥所有权，Python 拥内容」）。DB-007 若在 Java 侧建 `ai_message` 则违反该边界 |

## 3.3 必须核对（术语差异，非简单改名）

| 项 | 说明 |
|---|---|
| `engine_attempt` vs `engine_execution.attempt_no` | `数据字典` §4.6 有 `attempt_no` 字段。若需独立 Attempt 表，须先裁定是「字段」还是「表」——**不得两者并存** |
| `platform_outbox_event` vs `platform_outbox` | 只是命名 `_event` 后缀差异，统一去后缀 |
| `platform_file` vs `ai_document_version.object_key` | `ARCH-012` 裁定原始文件归属 Java 但元数据在 `ai_document_version`。若新增 `platform_file` 需说明与 `ai_document_version` 的关系（**不得双写**） |

---

# 4. 执行计划（分 3 批）

## 批 1：机械改名（无歧义，可立即做）

| 文档 | 改名 |
|---|---|
| DB-002 | `auth_resource_acl` → `sys_resource_acl` |
| DB-006 | `ai_agent` → `ai_agent_config`；`ai_tool` → `ai_tool_config`；`ai_workflow` → `ai_workflow_config`；`ai_agent_tool_binding` → `ai_agent_tool` |
| DB-010 | `rag_chunk` → `document_chunk`；`rag_embedding` → `embedding_record` |
| DB-011 | `platform_outbox_event` → `platform_outbox`；`platform_inbox_message` → `platform_inbox`；`engine_outbox_event` → `engine_outbox`；`engine_inbox_message` → `engine_inbox` |

## 批 2：结构合并（需重写章节）

| 文档 | 动作 |
|---|---|
| DB-007 | `ai_run`+`ai_task`+`ai_run_status_projection` → `platform_task`；`ai_message` 移除（归 Python 侧 DB-009） |
| DB-008 | `ai_usage_ledger`+`ai_usage_charge` → `ai_usage_record`；`ai_audit_event`+`ai_audit_access_log` → `ai_audit_log`；`ai_approval_request` → `ai_approval` |

## 批 3：补建 22 张漏表 + 登记 45 张新表

| 动作 |
|---|
| 补 `ai_agent_knowledge`、`platform_task`、`agent_execution_step`、`document_processing_task`、`retrieval_record`、`evaluation_result`、`ai_evaluation_dataset`、`ai_evaluation_job` |
| 把 45 张保留的新表**登记入 `数据字典`**（§2/§3 表格），使其成为正式真源 |

---

# 5. 冲突根因分析（避免复发）

| 根因 | 说明 | 防复发 |
|---|---|---|
| **DB 文档与字典并行编写** | 12 份文档在未对照字典的情况下独立命名 | DB-013 §3.4 的文档↔DDL 映射 + CI 检查 C3 |
| **未先定命名规范** | 我先出了 16 份方案但未先冻结命名，导致 DB-001~012 各自发挥 | 本文即是补做的规范 |
| **字典缺表未被识别** | 22 张表字典本来就没有，DB 文档「补上」但用了新名 | 本文 §3.1 统一登记 |

---

# 6. 待确认事项

| 编号 | 事项 | 影响 |
|---|---|---|
| `DBN-DEC-001` | `sys_organization` 是否进 P0（`PRD-01` 标 P1） | DB-001 表数 6 或 8 |
| `DBN-DEC-002` | `engine_attempt` 是表还是 `attempt_no` 字段 | DB-009 表数 |
| `DBN-DEC-003` | `platform_file` 与 `ai_document_version` 的关系（是否双写） | DB-012/DB-005 边界 |
| `DBN-DEC-004` | `ai_evaluation_dataset`/`job`/`evaluation_result` 归 DB-008 还是新增 DB-015 | 文档划分 |
| `DBN-DEC-005` | `rag_` 前缀是否统一为 `engine_`（当前 engine 库已有无前缀表） | 库内前缀一致性 |

---

# 7. 变更记录

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0** | 2026-12-15 | 建立命名对齐裁定：22 张漏建表 + 45 张新表全量清单；6 条命名裁定（`sys_resource_acl` 保留、`auth_` 前缀限用、`*_config` 配对、`platform_task` 合并、账本不拆、`rag_` 前缀收敛）；45 张新表归属裁定（保留/合并/核对三类）；3 批执行计划；根因分析与防复发措施；5 项待确认 | **`CONFIRMED`** |

---

**文档状态：`CONFIRMED`。本文为命名裁定，不定义字段。字段真源为 `数据字典`；执行后 `数据字典` 需按 §3.1 补登 45 张新表。**