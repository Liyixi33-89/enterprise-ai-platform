# DB-013：数据库初始化、Migration 管理与部署规范

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **DB-013** |
| 文档版本 | **V1.0-DRAFT** |
| 所属阶段 | **第三阶段：数据库详细设计** |
| 文档类型 | 横切规范（适用于 DB-001～DB-016 全部） |
| 文档状态 | 待评审 |
| 上游文档 | `ARCH-010`（部署/CI-CD/Migration 验证）、`ARCH-013`/`ADR-205`（配置版本）、`ADR-203`（双库隔离）、`数据字典`（DB-DUAL-1）、`技术选型`、`版本基线` |
| 关联需求 | PRD-14（环境管理）、PRD-17（数据生命周期） |
| 建立日期 | 2026-12-15 |

> ### ⚠️ 本文档的三条不可越权红线
>
> 1. **Java 迁移工具已定为 Flyway**（`技术选型.md`/`ARCH-010` §5.3/`数据字典` 三份真源一致，`DEC-DB-001` 裁定一）。**仅精确版本待 M0.1 兼容验证**。`migrations/` 可**按 Flyway 规范生成**，但每个迁移文件头须标注「Flyway 版本待 M0.1 锁定」。
> 2. **不承诺所有变更可回滚**。PostgreSQL DDL 事务性只能保证「迁移失败自动回滚」，**不能恢复已 DROP 的数据**。且**按 Flyway Community 版设计——不支持 `U__` undo 脚本**（`DEC-DB-001` §1.5），回滚走手工脚本。本文按三档区分，见 §7。
> 3. **不替代 `数据字典`**。字段真源仍是 `数据字典`（DB-DUAL-1）；本文只定义「如何落库、如何演进、如何验证」。

---

# 1. 设计目标与适用范围

## 1.1 目标

本文定义两个数据库的**初始化、DDL 组织、迁移演进、回滚、多环境升级、CI 校验与生产安全控制**规范，解决：

1. 16 份 DB 文档的 DDL 如何汇聚为**唯一可执行权威源**（而非 16 份互相矛盾的示例）。
2. Java（`platform_db`）与 Python（`ai_engine_db`）的迁移如何**彻底分离**且互不干扰。
3. 空库初始化、版本升级、失败恢复在**开发/测试/预生产/生产**四环境下的标准流程。
4. 迁移脚本如何被 CI 验证（`ARCH-010` §13.2 要求 Migration Integration Test）。

## 1.2 适用与不适用范围

| 适用 | 不适用 |
|---|---|
| 全部 `platform_db` / `ai_engine_db` 的表结构演进 | 业务数据本身（由业务服务管理） |
| DDL 文件组织与映射 | 具体工具版本的兼容性结论（M0.1 验证） |
| 迁移命名、校验、回滚策略 | 生产部署拓扑（`ARCH-010`） |
| 种子数据加载 | 备份产品选型（`ARCH-010` `DEP-DEC-009`） |

## 1.3 与既有真源的关系

| 真源 | 覆盖内容 | 本文角色 |
|---|---|---|
| **`数据字典`（DB-DUAL-1）** | **字段、约束、UK/IX 命名原则、共性列** | **引用，不重复** |
| **`ER图.md`** | 实体关系 | 引用 |
| **`ARCH-010` §5.3 / §13** | 迁移工具方向、CI 门禁、发布顺序 | 引用，细化为可执行规范 |
| **`ADR-203`** | 双库隔离、账号权限 | 引用 |
| **`ARCH-013` / `ADR-205`** | 配置版本不可变（影响 seed 与版本表） | 引用 |

---

# 2. 双库分离的六条硬约束

> 与 `ADR-203` / `ARCH-010` §5 一致，本节为**迁移视角的落地方案**。

| # | 约束 | 落地方式 |
|---|---|---|
| **M1** | 两套库**独立维护迁移版本** | 各自独立的 `migrations/` 与版本表（`schema_version` / `alembic_version`） |
| **M2** | Java **不得**修改 `ai_engine_db` | 网络隔离 + 账号无权限（`ADR-203` §5.2 `REVOKE CONNECT`） |
| **M3** | Python **不得**修改 `platform_db` | 同上 |
| **M4** | **不建跨库外键** | 跨库引用只用 ID 弱引用 + Manifest/Hash 校验 |
| **M5** | **不做跨库 JOIN** | 关联通过 API / MQ / 事件契约 |
| **M6** | 一个迁移工具**不得同时管两库** | `ARCH-010` §5.3 原文 |

**违反检测**：CI 必须扫描 DDL 中是否出现对另一库对象的引用（见 §9.3）。

---

# 3. 目录结构与权威源

## 3.1 目标目录（工具无关）

```
database/
├── README.md                        ← 权威说明与当前迁移版本索引
├── scripts/
│   └── check_ddl.py                 ← 静态校验（C3/C4/唯一约束支撑/migrations 规范）
├── platform_db/                     ← Java 唯一管理（Flyway）
│   ├── ddl/                         ← 【权威源】工具无关纯 SQL（15 文件 / 80 表）
│   │   ├── 00_extensions.sql
│   │   ├── 01_sys_identity.sql
│   │   ├── 02_sys_authorization.sql
│   │   ├── 03_sys_config_model.sql
│   │   ├── 04_sys_config_prompt.sql
│   │   ├── 05_sys_knowledge.sql
│   │   ├── 06_sys_agent_tool_workflow.sql
│   │   ├── 07_sys_conversation_task.sql
│   │   ├── 08_sys_approval_usage_audit.sql
│   │   ├── 09_sys_integration.sql
│   │   ├── 10_sys_operations.sql
│   │   ├── 12_sys_manifest.sql
│   │   ├── 13_sys_outbox_inbox.sql
│   │   ├── 14_sys_file_object.sql
│   │   └── 15_sys_lifecycle.sql
│   ├── migrations/                  ← 【工具产物】Flyway V###__ + R__（15+1 文件）
│   ├── rollback/                    ← 【手工执行】R###__ 反向 SQL（15+1 文件）
│   └── seeds/
│       └── 01_dictionary.sql        ← 系统租户 + 97 条动作码
└── ai_engine_db/                    ← Python 唯一管理（Alembic）
    ├── ddl/                         ← 【权威源】（7 文件 / 26 表）
    │   ├── 00_extensions.sql        ← pgvector
    │   ├── 01_engine_core.sql
    │   ├── 02_engine_result.sql
    │   ├── 03_engine_rag.sql
    │   ├── 04_engine_memory.sql
    │   ├── 05_engine_fact_message.sql
    │   └── 06_engine_artifact.sql
    ├── migrations/                  ← ⚠️ 刻意留空：Alembic revision 在 python-ai/migrations/versions/
    ├── rollback/                    ← 【手工执行】R###__ 反向 SQL（7+1 文件）
    └── seeds/
        └── 01_dictionary.sql        ← 占位（状态枚举由 CHECK 承载）
```

> **为什么 `ai_engine_db/migrations/` 留空**：`§2 M6` 规定一个迁移工具不得同时管理两库。
> Python 侧由 `python-ai/migrations/versions/` 下的 Alembic revision 承载（`技术选型.md`）。
> 该目录保留 `.gitkeep` 与说明，避免被误认为「漏做」。

> **`rollback/` 的工具无关性**：反向 SQL 是纯 SQL 产物，两个库都保留（`§7.2`）。
> 即使 `ai_engine_db` 的迁移工具是 Alembic，回滚脚本仍放在此处供手工执行。

## 3.2 为什么 `ddl/` 与 `migrations/` 必须分开

| 目录 | 性质 | 谁维护 | 能否直接执行 |
|---|---|---|---|
| **`ddl/`** | **权威源**，表达「目标结构应是什么」 | DB 文档作者 | ✅ 可对空库全量执行 |
| **`migrations/`** | **演进记录**，表达「从旧到新怎么变」 | M0.1 后由工具生成 | ✅ 由工具按序执行 |

**理由**：

1. **空库验证**：`ddl/` 可在 CI 中新起一个空库直接跑通，证明「结构完整」；`migrations/` 需要从版本 0 累积，同样能验证但更慢。
2. **工具可替换**：M0.1 若 Flyway → Liquibase，**`ddl/` 不用动**，只需重新生成 `migrations/`。
3. **文档对齐**：16 份 DB 文档的「完整 DDL」章节**逐字对应** `ddl/*.sql`，可用脚本机械校验一致性。

> ⚠️ **命名必须工具无关**：`01_sys_identity.sql` 而非 `V001__create_tenant.sql`。后者是 Flyway 专有前缀，会提前锁死工具选型。

## 3.3 `ddl/` 文件切分原则

| 原则 | 说明 |
|---|---|
| **按 DB 文档一一对应** | 一个 `ddl/*.sql` ↔ 一份 DB 文档（见 §3.4 映射表） |
| **按依赖顺序编号** | `00_extensions` 必须最先（pgvector） |
| **单文件内按建表顺序排列** | 被引用表在前，引用表在后（避免 FK 创建失败） |
| **不包含 seed 数据** | 种子在 `seeds/`，与结构分离 |
| **幂等性** | 统一用 `CREATE TABLE IF NOT EXISTS`（**仅限 ddl/**，migrations 不用 IF NOT EXISTS，见 §6.4） |

## 3.4 DB 文档 ↔ DDL 文件映射

| DB 文档 | `ddl/` 文件 |
|---|---|
| DB-001 平台基础与租户管理 | `platform_db/ddl/01_sys_identity.sql` |
| DB-002 身份认证与授权 + Epoch + LegalHold | `platform_db/ddl/02_sys_authorization.sql` |
| DB-003 模型供应商与模型配置 | `platform_db/ddl/03_sys_config_model.sql` |
| DB-004 Prompt 模板与版本 | `platform_db/ddl/04_sys_config_prompt.sql` |
| DB-005 知识库与文档元数据 + 上传会话 | `platform_db/ddl/05_sys_knowledge.sql` |
| DB-006 Agent/Tool/Workflow 配置 | `platform_db/ddl/06_sys_agent_tool_workflow.sql` |
| DB-007 对话、记忆与运行管理 | `platform_db/ddl/07_sys_conversation_task.sql` |
| DB-008 审批、Usage、计费预算、审计、评估 | `platform_db/ddl/08_sys_approval_usage_audit.sql` + `11_sys_billing.sql` |
| DB-009 Python 执行核心 + 执行结果 | `ai_engine_db/ddl/01_engine_core.sql` + `02_engine_result.sql` |
| DB-010 RAG、Chunk、Embedding、Generation | `ai_engine_db/ddl/03_engine_rag.sql` |
| DB-011 Outbox/Inbox 与事件持久化 | `platform_db/ddl/13_sys_outbox_inbox.sql` + `ai_engine_db/ddl/05_engine_fact_message.sql` |
| DB-012 文件对象 + 数据生命周期 | `platform_db/ddl/14_sys_lifecycle.sql` |
| DB-014 集成与企业连接 | `platform_db/ddl/09_sys_integration.sql` |
| DB-015 运营监控、告警与通知 | `platform_db/ddl/10_sys_operations.sql` |
| DB-016 Manifest 与 Validate 回执 | `platform_db/ddl/12_sys_manifest.sql` |

> **本文档（DB-013）无对应 DDL**——它是规范，不产生表。

---

# 4. 命名规范（工具无关部分）

> ⚠️ 本节只定义**与工具无关**的约束。工具的专有命名（Flyway `V###__`、Liquibase `changeset id`）在 M0.1 锁定后于 §4.4 补全。

## 4.1 表命名

真源：`数据字典` §2/§3 的既有表名，**不得改名**。

| 前缀 | 归属 | 示例 |
|---|---|---|
| `sys_` | 平台身份/授权 | `sys_tenant` / `sys_user` / `sys_resource_acl` |
| `ai_` | Java 业务配置与账本 | `ai_model_version` / `ai_usage_record` |
| `platform_` | Java 基础设施 | `platform_task` / `platform_outbox` |
| `engine_` | Python 基础设施与执行 | `engine_execution` / `engine_checkpoint` |
| 无前缀 | Python 业务执行 | `document_chunk` / `tool_execution` / `memory_record` |

**硬约束**：
- **`platform_db` 中不得出现 `engine_` 前缀表**。
- **`ai_engine_db` 中不得出现 `platform_` 前缀表**。
- CI 必须扫描（§9.3）。

## 4.2 DDL 文件命名

`{两位序号}_{域英文简称}.sql`

- 序号决定执行顺序（`00_extensions` 必须最先）。
- 同库内序号唯一。
- 文件名只用小写字母、数字、下划线。

## 4.3 索引与约束命名

真源：`数据字典` §1「表中 UK/IX 省略公共 tenant 前缀时仍强制以 `tenant_id` 为首」。

建议统一模式：

| 类型 | 模式 | 示例 |
|---|---|---|
| 主键 | `pk_{表名}` | `pk_sys_user` |
| 唯一约束 | `uk_{表名}_{列缩写}` | `uk_sys_user_tenant_username` |
| 外键 | `fk_{表名}_{引用表}_{列}` | `fk_ai_agent_version_prompt_version` |
| 普通索引 | `ix_{表名}_{列缩写}` | `ix_ai_document_version_status` |
| 检查约束 | `ck_{表名}_{语义}` | `ck_ai_usage_record_amount_nonneg` |
| 部分索引 | `ix_{表名}_{列}_partial` | `ix_platform_outbox_pending_partial` |

> 索引名长度上限 63 字节（PostgreSQL 标识符限制）。超长时用列缩写。

## 4.4 迁移工具命名规范（**Flyway 已定**，`DEC-DB-001` 裁定一）

> **工具 = Flyway**（`CONFIRMED`）。精确版本待 M0.1 兼容验证（`DB13-DEC-001` 部分关闭）。

### 4.4.1 文件命名

```
database/platform_db/migrations/
  V001__create_sys_tenant.sql
  V002__create_sys_user.sql
  V003__create_sys_organization.sql
  ...
  R__seed_dictionary.sql          -- Repeatable（字典种子，内容变则重跑）
```

| 前缀 | 含义 | 幂等要求 |
|---|---|---|
| `V{三位数字}__{描述}.sql` | Versioned（结构变更） | **不允许 `IF NOT EXISTS`**（见 §6.4） |
| `R__{描述}.sql` | Repeatable（字典/视图） | **必须幂等** |
| ~~`U{数字}__`~~ | ~~Undo~~ | ❌ **Community 版不支持**（见 §4.4.3） |

### 4.4.2 版本号规则

| 规则 | 说明 |
|---|---|
| 三位数字起始 | `V001`、`V002`…（与 DB 文档的 DDL 文件序号对齐更易追溯） |
| **已执行不可修改** | 校验和（checksum）由 Flyway 记录，改动会报错 |
| **分支冲突禁止** | 两个分支不得用同一 `V###` 提交不同内容 |
| 跳号允许 | 允许 `V001` → `V003`（预留号） |

### 4.4.3 ⚠️ Community 版不支持 `U__` undo

| Flyway 版本 | `U__` 支持 | 本项目采用 |
|---|---|---|
| **Community** | ❌ **不支持** | ✅ **按此设计**（成本最低） |
| Teams / Enterprise | ✅ 支持 | ⏳ 若 M0.1 采购则后续补 |

**裁定**（`DEC-DB-001` §1.5）：

- **不产出 `U__` 脚本**。
- 反向 SQL 放 `database/{db}/rollback/`，供**手工执行**。
- 回滚能力按 §7 三档执行。
- **两个库各自独立**：`platform_db/rollback/` 与 `ai_engine_db/rollback/` 互不混用（§2 M6）。

### 4.4.4 Alembic（Python 侧）

| 项 | 状态 |
|---|---|
| 工具 | **Alembic**（`数据字典` 已定） |
| revision 命名 | `{rev}_{slug}.py`（`DB13-DEC-003` 待定细节） |
| 版本表 | `alembic_version` |

> **两库工具不得混用**（§2 M6）：Flyway 只管 `platform_db`，Alembic 只管 `ai_engine_db`。

---

# 5. 初始化流程（空库 → 可用）

## 5.1 四种初始化场景

| 场景 | 输入 | 做法 |
|---|---|---|
| **S1 全新开发环境** | 空库 | 按序执行 `ddl/*.sql` → `seeds/*.sql` |
| **S2 CI 空库验证** | 空库 | 同 S1，但**必须逐文件记录耗时与结果** |
| **S3 测试环境重置** | 可丢弃数据 | DROP DATABASE → 重建 → S1 |
| **S4 生产首次上线** | 空库 | 执行 `ddl/` 全量 + `seeds/` 最小集（见 §5.3） |

## 5.2 标准初始化顺序

```
1. 创建数据库与角色（ADR-203 §5.1 的角色分层）
   platform_owner_role / platform_app_role / platform_readonly_role
   engine_owner_role   / ai_engine_app_role   / engine_readonly_role
2. 授予 CONNECT / USAGE / SELECT-INSERT-UPDATE-DELETE（最小权限）
3. 执行 00_extensions.sql（ai_engine_db 需 CREATE EXTENSION vector）
4. 按序执行 ddl/*.sql（序号升序）
5. 执行 seeds/*.sql（字典 → 系统默认）
6. 校验：表数量、索引数量、约束数量与预期清单一致
```

## 5.3 种子数据分层

> ⚠️ **配置版本不可变（`ADR-205` 决策 1）** 对 seed 有直接影响：**不得把「业务配置版本」作为 seed 插入**，否则违反「版本内容不可变 + 发布指针可变」。

| 层 | 内容 | 是否进 seed | 理由 |
|---|---|---|---|
| **L1 字典/枚举** | 动作码、资源类型、状态枚举、错误码分类 | ✅ **必须** | 系统运行前提 |
| **L2 平台默认** | 默认租户策略、默认限额、默认定价版本 | ✅ 必须（最小集） | 无则无法建租户 |
| **L3 演示数据** | 示例 Agent / 示例 KB | ❌ **不进生产** | 仅开发环境可选用 |
| **L4 业务配置版本** | `ai_*_version` 初始记录 | ❌ **禁止 seed** | 违反版本不可变；须走正常发布流程 |

**seed 脚本要求**：
- 幂等（`INSERT ... ON CONFLICT DO NOTHING`）。
- 不含明文秘密。
- 不含时间戳硬编码（用 `NOW()`）。
- 不含 `ai_*_version` 记录。

---

# 6. 演进与版本管理

## 6.1 三类变更

| 类型 | 定义 | 处理 |
|---|---|---|
| **扩展型（Expand）** | 新增表/列/索引，不破坏旧结构 | ✅ 可直接迁移 |
| **迁移型（Migrate）** | 数据回填、字段拆分/合并 | ⚠️ 需保留原值快照才可回滚 |
| **收缩型（Contract）** | 删除列/表、收窄类型、加 NOT NULL | ⚠️ **高风险**，需独立评审 + 备份确认 |

> 这是 `ARCH-010` §13.5 的 Expand-Migrate-Contract 策略，本节细化为可执行判定。

## 6.2 向前兼容优先原则

**发布顺序决定的硬约束**（`ARCH-010` §13.4）：Migration 在应用部署**之前**执行。因此：

| 规则 | 说明 |
|---|---|
| **R1** | 新增列**必须**可空或有默认值（否则旧版本应用插入失败） |
| **R2** | 删除列**必须**分两次发布：先停用（应用不再读写）→ 下次发布才 DROP |
| **R3** | 重命名列**必须**用「新增 + 双写 + 切读 + 删旧」四步，不得 `ALTER ... RENAME` 一次完成 |
| **R4** | 加 NOT NULL **必须**先回填并验证无 NULL |
| **R5** | 索引创建用 `CREATE INDEX CONCURRENTLY`（大表），需在事务外执行 |

## 6.3 破坏性变更的额外门禁

| 门禁 | 要求 |
|---|---|
| 独立评审 | 必须由非作者评审 |
| 备份确认 | 迁移前**必须有可恢复备份**（`ARCH-010` §13.5） |
| 干跑验证 | 在预生产用**生产数据副本**演练 |
| 回滚预案 | 明确「不可逆时如何向前修复」 |
| 窗口公告 | 停机窗口需提前通知 |

## 6.4 `ddl/` 与 `migrations/` 的幂等性差异

| 目录 | 幂等写法 | 理由 |
|---|---|---|
| **`ddl/`** | `CREATE TABLE IF NOT EXISTS` | 供空库反复全量执行、CI 验证 |
| **`migrations/`** | ❌ **不得用 `IF NOT EXISTS`** | 迁移必须**失败即暴露**；用 IF NOT EXISTS 会掩盖序错与状态漂移 |

> ⚠️ 这条区别很重要：把 `IF NOT EXISTS` 写进 migrations 会导致「迁移明明没生效却报成功」。

---

# 7. 回滚策略（三档，非全部可回滚）

> **本文最重要的现实约束**：PostgreSQL DDL 事务性只能保证「迁移失败自动回滚」，**不能恢复已删除的数据**。

## 7.1 三档分类

| 档 | 变更类型 | 回滚方式 | 可逆性 |
|---|---|---|---|
| **R-可逆** | 新增表/列/索引、放宽约束（去 NOT NULL、加大类型） | ✅ 提供 `DROP`/反向 `ALTER` 脚本 | **完全可逆** |
| **R-半可逆** | 数据回填、字段拆分/合并、加 NOT NULL（已有回填） | ⚠️ 需**保留原值快照表**才可回滚 | **有条件可逆** |
| **R-不可逆** | **DROP TABLE / DROP COLUMN / 类型收窄 / 数据清洗** | ❌ **无法通过脚本恢复**，只能：①从备份恢复 ②向前修复 | **不可逆** |

## 7.2 回滚能力的实现选择（`DEC-DB-001` 裁定一：按 Community 版设计）

| 方案 | 能力 | 本项目 |
|---|---|---|
| Flyway **Community** | 仅「迁移失败自动回滚」（PostgreSQL 事务性） | ✅ **采用** |
| Flyway **Teams/Enterprise** | 支持 `U__` 回滚脚本 | ⏳ 若 M0.1 采购则补 |
| **Liquibase** | 支持 `<rollback>` 标签 | ❌ 未采用（工具已定 Flyway） |
| **纯 SQL 手工脚本** | 完全可控 | ✅ **R-可逆变更的补充手段** |

> **不采用 Liquibase 的理由**：`技术选型.md`/`ARCH-010`/`数据字典` 三份真源一致指向 Flyway（`DEC-DB-001` §1.1）。改选会造成三份文档同时失效。

## 7.3 本文的裁定

1. **R-可逆变更**：**必须**提供回滚 SQL，存放于 `database/{db}/rollback/`（与 `ddl/`、`migrations/` 同级）。
   > ⚠️ 路径以 `DEC-DB-001` §1.5 为准：`database/platform_db/rollback/`。早期草案写 `ddl/rollback/` 是笔误，已统一。
2. **R-半可逆变更**：**必须**在迁移脚本中同时创建快照表（`*_bak_{迁移ID}`），回滚时从快照恢复。
3. **R-不可逆变更**：**不承诺回滚**，只承诺：
   - 迁移前备份验证通过（`pg_dump` 或 PITR 检查点）；
   - 明确记录「向前修复方案」。
4. **绝不**把「回滚脚本存在」等同于「数据可恢复」。

> ⚠️ 若 M0.1 选用 Flyway Community，则 §7.3-1 的「回滚 SQL」只能作为**文档产物 + 手工执行**，不能通过工具自动执行——必须在 DB-013 修订时明确记录这一限制。

---

# 8. 多环境升级流程

## 8.1 四环境策略

| 环境 | 迁移执行者 | 审批 | 数据 |
|---|---|---|---|
| Development | 开发者本地 | 无 | 模拟 |
| Test | CI 自动 | 无 | 可重置 |
| Staging | 运维执行 | 需审批 | 接近生产 |
| **Production** | **运维执行 + 双人复核** | **必须** | 真实 |

## 8.2 生产迁移执行清单

迁移前：
- [ ] 迁移脚本已通过 Test 与 Staging 执行
- [ ] 备份完成且**做过恢复抽测**
- [ ] 破坏性变更已完成独立评审
- [ ] 回滚/向前修复方案已确认
- [ ] 停机窗口已公告（如需）
- [ ] 应用与迁移版本兼容性已确认（R1-R5）

迁移中：
- [ ] 逐脚本执行，每步校验
- [ ] 记录耗时与影响行数
- [ ] 失败立即停止，不继续后续脚本

迁移后：
- [ ] 表/索引/约束数量与预期一致
- [ ] 关键查询 `EXPLAIN` 未退化
- [ ] 应用健康检查通过
- [ ] 记录迁移版本到发布清单（`ARCH-010` §13.3）

## 8.3 迁移执行权限

| 角色 | 权限 | 约束 |
|---|---|---|
| `platform_owner_role` / `engine_owner_role` | 建表/改表 | **不得作为应用运行账号**（`ADR-203` §5.2） |
| `platform_app_role` / `ai_engine_app_role` | DML | **无 DDL 权限** |
| `*_readonly_role` | SELECT | 运维分析 |

> ⚠️ **迁移必须用 owner 身份，绝不能给 app 账号 DDL 权限**——否则应用可绕过迁移流程改结构。

---

# 9. CI 校验（对齐 `ARCH-010` §13.2）

## 9.1 四类必跑检查

| # | 检查 | 内容 | 失败即阻断 |
|---|---|---|---|
| **C1** | **空库全量执行** | 起空库 → 跑全部 `ddl/*.sql` → 校验对象数量 | ✅ |
| **C2** | **迁移链执行** | 从 version 0 跑全部 `migrations/` → 校验最终结构与 `ddl/` 一致 | ✅ |
| **C3** | **文档-DDL 一致性** | 16 份 DB 文档的 DDL 章节 ↔ `ddl/*.sql` 逐字比对 | ✅ |
| **C4** | **跨库红线扫描** | DDL 中不得出现另一库表名/跨库引用 | ✅ |

## 9.2 C1 空库验证的具体校验项

```sql
-- 表数量
SELECT count(*) FROM information_schema.tables
 WHERE table_schema = 'public' AND table_type = 'BASE TABLE';
-- 索引数量
SELECT count(*) FROM pg_indexes WHERE schemaname = 'public';
-- 约束数量（按类型）
SELECT contype, count(*) FROM pg_constraint
 WHERE connamespace = 'public'::regnamespace GROUP BY contype;
-- 扩展
SELECT extname FROM pg_extension;
-- 与预期清单比对（预期清单存于 database/README.md）
```

## 9.3 C4 跨库红线扫描规则

| 扫描目标 | 规则 |
|---|---|
| `platform_db/ddl/*.sql` | 不得匹配 `\bengine_[a-z_]+\b` |
| `ai_engine_db/ddl/*.sql` | 不得匹配 `\bplatform_[a-z_]+\b` |
| 两库 `ddl/` | **不得出现跨库 `REFERENCES`**（`ADR-203`） |
| 两库 `ddl/` | 不得出现 `dblink` / `postgres_fdw` / `host()` 等跨库访问 |

## 9.4 C2 迁移链与 DDL 的等价性验证

最可靠的做法：**分别对两个空库执行 `ddl/` 与 `migrations/`，然后 diff 两库的 `information_schema` 快照**。若两者结构快照不同 → 说明文档 DDL 与真实迁移漂移。

```
空库A → 跑 ddl/*.sql      → 导出结构快照 A
空库B → 跑 migrations/     → 导出结构快照 B
diff A B 必须为空
```

---

# 10. 失败恢复与漂移处理

## 10.1 迁移失败

| 场景 | 处理 |
|---|---|
| 单脚本语法/约束错误 | PostgreSQL 事务性自动回滚该脚本；**修复后重跑**（不得跳过） |
| 中途失败（多脚本） | 已成功的脚本不回滚；从失败脚本继续，**不得重跑已成功脚本**（除非工具版本表已记录） |
| 数据回填超时 | 分批执行；记录已处理水位 |
| 锁等待超时 | 调整 `lock_timeout`；避免在高峰期执行 |

## 10.2 状态漂移（结构被手工改动）

**症状**：`migrations/` 显示已到 V10，但实际库结构与 V10 不符。

**检测**：C2 等价性验证（§9.4）。

**处理**：
1. **禁止**用手工 SQL 修补生产库后不记录。
2. 发现漂移后：导出真实结构 → 反推缺失迁移 → 新建「repair」迁移 → 评审后执行。
3. **不得**直接修改迁移工具的版本表（`flyway_schema_history` / `alembic_version`）。

## 10.3 版本表损坏

| 工具 | 恢复方式 |
|---|---|
| Flyway | `flyway repair`（重新对齐 checksum） |
| Alembic | `alembic stamp <rev>`（**慎用**，仅在确认结构正确时） |

> ⚠️ `alembic stamp` 会让工具「以为」已迁移但**实际不改结构**，必须配合人工核对。

---

# 11. 备份与迁移前检查

真源：`ARCH-010` §10（备份范围）、§13.5（破坏性迁移需备份确认）。

## 11.1 迁移前必备检查

| 检查 | 要求 |
|---|---|
| 备份完整性 | `pg_dump` 退出码 0 且文件可读 |
| 备份可恢复性 | **定期抽测**恢复到临时库（不可只验证存在） |
| PITR 可用性 | WAL 归档正常（若启用） |
| 磁盘余量 | 迁移 + 索引创建所需空间 ≥ 2 倍表大小 |
| 连接数 | 迁移期间预留连接（`CREATE INDEX CONCURRENTLY` 需独占锁） |

## 11.2 迁移与备份的顺序

```
1. 备份完成并验证可恢复
        ↓
2. 执行 Migration（向前兼容）
        ↓
3. 应用部署
        ↓
4. 健康检查 → 通过则完成；失败则回滚应用（不回滚数据）
```

> **关键**：应用回滚**不等于**数据回滚。`ARCH-010` §13.5 原文：「**应用回滚不能自动恢复已产生的业务副作用**」。

---

# 12. 验收标准

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DB013-001 | 双库分离 | 两库迁移版本独立，互不可访问 |
| DB013-002 | 目录结构 | `database/{platform_db,ai_engine_db}/{ddl,migrations,seeds}` 存在 |
| DB013-003 | 工具无关命名 | `ddl/` 文件名不含 `V###__` 等工具专有前缀 |
| DB013-004 | 空库全量执行 | C1 通过，对象数量与预期清单一致 |
| DB013-005 | 迁移链等价 | C2 通过，`ddl/` 与 `migrations/` 结构快照 diff 为空 |
| DB013-006 | 文档-DDL 一致 | C3 通过，16 份文档 DDL 与 `ddl/*.sql` 逐字一致 |
| DB013-007 | 跨库红线 | C4 通过，无另一库表名/跨库引用 |
| DB013-008 | 表名前缀 | `platform_db` 无 `engine_`；`ai_engine_db` 无 `platform_` |
| DB013-009 | 迁移不用 IF NOT EXISTS | `migrations/` 中不出现 |
| DB013-010 | 种子分层 | seed 不含 `ai_*_version` 业务配置记录 |
| DB013-011 | 种子幂等 | seed 可重复执行无副作用 |
| DB013-012 | 回滚分档 | 每份迁移标注 R-可逆/半可逆/不可逆 |
| DB013-013 | 不可逆变更门禁 | 破坏性变更均有独立评审 + 备份确认记录 |
| DB013-014 | 权限分离 | 迁移用 owner；app 账号无 DDL 权限 |
| DB013-015 | 生产双人复核 | 生产迁移有双人复核记录 |
| DB013-016 | 版本记录 | 发布清单含迁移版本（`ARCH-010` §13.3） |
| DB013-017 | 漂移可检测 | 手工改库后 C2 能发现 |
| DB013-018 | 失败不跳过 | 迁移失败后修复重跑，不跳过失败脚本 |

---

# 13. 待确认决策

| 编号 | 事项 | 状态 | 阻塞 |
|---|---|---|---|
| `DB13-DEC-001` | Java 迁移工具 | ✅ **已裁定 Flyway**（`DEC-DB-001`），**仅版本待 M0.1** | `migrations/` **可生成** |
| `DB13-DEC-002` | Flyway 精确版本（Community） | ⏳ **M0.1 锁定** | 需兼容验证 Boot3/Java21/PG17 |
| `DB13-DEC-003` | Alembic revision 命名与分支策略 | ⏳ M0.1 | Python 迁移 |
| `DB13-DEC-004` | 迁移版本表命名与审计集成 | ⏳ M0.1 | 运维可追溯 |
| `DB13-DEC-005` | `CREATE INDEX CONCURRENTLY` 的事务外执行方式 | ⏳ M0.1 | 大表索引 |
| `DB13-DEC-006` | 快照表命名与清理策略（R-半可逆） | ⏳ 待定 | 回滚可行性 |
| `DB13-DEC-007` | 生产迁移是否暂停应用写入 | ⏳ 待定 | 停机窗口 |
| `DB13-DEC-008` | CI 中 PostgreSQL 版本与扩展版本 | ⏳ 关联 `版本基线` | C1/C2 环境一致性 |

> **M0.1 需验证的四项**（`DEC-DB-001` §1.6）：Flyway↔Boot3/Java21 兼容、Flyway↔MyBatis-Plus 共存、PG17/pgvector 扩展迁移、`baseline-on-migrate` 策略。

---

# 14. 与既有文档的边界

| 事项 | 归属 |
|---|---|
| 字段、类型、约束、UK/IX 命名原则 | **`数据字典`**（本文引用） |
| 各业务域实体与表结构 | **DB-001～DB-016**（本文定义其 DDL 落库规范） |
| 部署拓扑、备份产品、RPO/RTO | **`ARCH-010`** |
| 双库隔离与账号权限 | **`ADR-203`** |
| 配置版本不可变（影响 seed） | **`ADR-205` / `ARCH-013`** |
| **迁移工具选型** | **M0.1 决策**（本文不冻结） |

---

# 15. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0-DRAFT** | 2026-12-15 | 建立数据库初始化/Migration/部署规范：双库分离 6 条硬约束；`ddl/`（工具无关权威源）与 `migrations/`（工具产物）分离及 16 份文档映射；命名规范（工具无关部分 + 工具专有留待 M0.1）；四场景初始化与种子四层分层（**禁 seed `ai_*_version`**）；Expand-Migrate-Contract 与前向兼容 R1-R5；**回滚三档分类（不完全可逆）**；四环境升级与生产检查清单；**CI 四类检查 C1-C4**（含跨库红线扫描与 `ddl`↔`migrations` 结构 diff）；失败恢复与漂移处理；备份前置检查；18 项验收；8 项待决（含 `DB13-DEC-001` 工具锁定阻塞） | **DRAFT** |

---

**文档状态：V1.0-DRAFT。本文定义规范与流程，不代表迁移工具已选定、`migrations/` 已生成或任何表已建。`DB13-DEC-001`（Java 迁移工具）未锁定前，`migrations/` 必须保持为空。**