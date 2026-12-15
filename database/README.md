# database/ —— 数据库权威 DDL 与迁移目录

> **规范真源**：`docs/06-数据库设计/DB-013-数据库初始化Migration管理与部署规范.md`
>
> 本目录是**可执行权威源**。字段语义真源是 `docs/06-数据库设计/数据字典.md`。

## 当前状态

| 项 | 状态 |
|---|---|
| `ddl/` 目录 | 🚧 随 DB-001～DB-016 逐份产出 |
| `migrations/` 目录 | ⛔ **保持为空**——`DB13-DEC-001`（Java 迁移工具）未在 M0.1 锁定前不得生成 |
| `seeds/` 目录 | 🚧 与 DDL 同步产出 |

## 目录约定

- **`ddl/`** = 工具无关纯 SQL，可对空库全量反复执行（用 `IF NOT EXISTS`）。
- **`migrations/`** = 工具产物，M0.1 锁定工具后生成（**不得用 `IF NOT EXISTS`**）。
- **`seeds/`** = 字典与系统默认，必须幂等，**禁止包含 `ai_*_version` 业务配置记录**（违反 `ADR-205` 版本不可变）。

## 权威性

`ddl/*.sql` 与 16 份 DB 文档的「完整 DDL」章节**必须逐字一致**（CI 检查 C3）。
不一致时**以本目录为准**，DB 文档须修正。

---

## 预期对象清单（供 CI 检查 C1 比对）

> **2026-12-15 更新**：`DB-001~012` 已与 `数据字典` 完成命名对齐（见 `DB-NAMING-001`）。
> **字典 85 表 = 文档 85 表，双向零缺口。** 下表按最终表数统计。

### platform_db

| DDL 文件 | 对应 DB 文档 | 预期表数 |
|---|---|---|
| `00_extensions.sql` | — | 0（仅扩展） |
| `01_sys_identity.sql` | DB-001 | 8 |
| `02_sys_authorization.sql` | DB-002 | 5 |
| `03_sys_config_model.sql` | DB-003 | 5 |
| `04_sys_config_prompt.sql` | DB-004 | 2 |
| `05_sys_knowledge.sql` | DB-005 | 3 |
| `06_sys_agent_tool_workflow.sql` | DB-006 | 10 |
| `07_sys_conversation_task.sql` | DB-007 | 5 |
| `08_sys_approval_usage_audit.sql` | DB-008 | 13 |
| `09_sys_integration.sql` | DB-014（待建） | 8 |
| `10_sys_operations.sql` | DB-015（待建） | 8 |
| `11_sys_billing.sql` | DB-008（计费部分） | 已含于 08 |
| `12_sys_manifest.sql` | DB-016（待建） | 2 |
| `13_sys_outbox_inbox.sql` | DB-011 | 2 |
| `14_sys_lifecycle.sql` | DB-012（生命周期部分） | 已含于文件对象 |
| **小计** | | **60（已完成）+ 18（待建）= 78** |

> ⚠️ 当前 `DB-001~012` 覆盖 **platform_db 65 表**（8+5+5+2+3+10+5+13+2+12 文件对象/生命周期）。DB-014/015/016 待建后补 18 表（集成 8 + 运营 8 + Manifest 2）。

### ai_engine_db

| DDL 文件 | 对应 DB 文档 | 预期表数 |
|---|---|---|
| `00_extensions.sql` | — | 0（pgvector） |
| `01_engine_core.sql` | DB-009 | 6 |
| `02_engine_result.sql` | DB-009 | 9 |
| `03_engine_rag.sql` | DB-010 | 8 |
| `04_engine_memory.sql` | DB-007/DB-009（Python 侧） | 3 |
| `05_engine_fact_message.sql` | DB-009/DB-011 | 已含于上述 |
| **小计** | | **20** |

### 汇总

| | 表数 |
|---|---|
| `数据字典` 登记表 | **106** |
| `DB-001~016` 已设计表 | **106** |
| **`platform_db`** | **81** |
| **`ai_engine_db`** | **25** |

> **16 份 DB 文档全部完成**，字典与文档双向零缺口。
>
> `platform_db` = DB-001(8) + 002(5) + 003(5) + 004(2) + 005(3) + 006(10) + 007(5) + 008(13) + 011(2) + 012(7) + **014(8)** + **015(11)** + **016(2)** = 81
>
> `ai_engine_db` = DB-009(15) + 010(8) + 011(2) = 25
>
> ⚠️ DB-013 无表（规范文档，正文提到的 `CREATE TABLE IF NOT EXISTS` 是说明文字，非建表语句）。

---

## 命名对齐状态

> 详见 `docs/06-数据库设计/DB-NAMING-001-数据库表命名对齐裁定.md`

| 阶段 | 漏建表 | 文档有字典无 |
|---|---|---|
| 初稿 | 22 | 45 |
| 批 1（机械改名） | 11 | 33 |
| 批 2（结构拆分） | 7 | 29 |
| **批 3（补登 + 补齐）** | **0** | **0** |

**关键裁定**（`DB-NAMING-001`）：
- `sys_resource_acl` 保留（`auth_resource_acl` 作废）
- `platform_task`（Task 聚合）/ `platform_run`（Run 实例）/ `platform_run_projection`（投影）**三表独立**
- `ai_usage_record`（账本）/ `ai_billing_charge`（明细）**分表**
- `ai_audit_log`（事件）/ `ai_audit_access_record`（访问日志）**分表**
- `rag_chunk`→`document_chunk`、`rag_embedding`→`embedding_record`

---

## CI 检查命令（对齐 DB-013 §9）

```sql
-- C1：对象数量校验
SELECT count(*) FROM information_schema.tables
 WHERE table_schema='public' AND table_type='BASE TABLE';
SELECT count(*) FROM pg_indexes WHERE schemaname='public';
SELECT contype, count(*) FROM pg_constraint
 WHERE connamespace='public'::regnamespace GROUP BY contype;
SELECT extname FROM pg_extension;
```

- **C2**：空库A 跑 `ddl/`，空库B 跑 `migrations/`，diff 两者 `information_schema` 快照必须为空。
- **C3**：16 份 DB 文档 DDL 章节 ↔ `ddl/*.sql` 逐字比对。
- **C4**：`platform_db/ddl/` 不得匹配 `\bengine_[a-z_]+\b`；`ai_engine_db/ddl/` 不得匹配 `\bplatform_[a-z_]+\b`；两库均不得有跨库 `REFERENCES` / `dblink` / `postgres_fdw`。