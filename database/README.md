# database/ —— 数据库权威 DDL 与迁移目录

> **规范真源**：`docs/06-数据库设计/DB-013-数据库初始化Migration管理与部署规范.md`
>
> 本目录是**可执行权威源**。字段语义真源是 `docs/06-数据库设计/数据字典.md`。

## 当前状态

| 项 | 状态 |
|---|---|
| `ddl/` | ✅ **已完成**：106 表（platform 80 + engine 26），19 个 SQL 文件 |
| `migrations/` | ⏳ 待生成（`DEC-DB-001` 已裁定工具 = Flyway，精确版本待 M0.1） |
| `seeds/` | 🚧 占位（字典待 M1/M2 补齐） |
| `scripts/check_ddl.py` | ✅ 可运行的静态校验（C3/C4 + 结构完整性） |

## 目录约定

- **`ddl/`** = 工具无关纯 SQL，可对空库全量反复执行（用 `IF NOT EXISTS`）。
- **`migrations/`** = Flyway 产物（`V###__` / `R__`），**不得用 `IF NOT EXISTS`**。
- **`seeds/`** = 字典与系统默认，必须幂等，**禁止包含 `ai_*_version` 业务配置记录**（违反 `ADR-205` 版本不可变）。

## 权威性

`ddl/*.sql` 与 16 份 DB 文档的「完整 DDL」章节**逐字一致**（已通过 C3 校验）。
不一致时**以本目录为准**，DB 文档须修正。

---

## DDL 文件清单（106 表）

### platform_db（80 表 / 14 文件）

| 文件 | 表数 | 来源 | 覆盖内容 |
|---|---|---|---|
| `00_extensions.sql` | 0 | — | 扩展（当前无需） |
| `01_sys_identity.sql` | 8 | DB-001 | 租户/用户/组织/角色/权限 |
| `02_sys_authorization.sql` | 5 | DB-002 | 会话/RefreshToken/ACL/Delegation 签发撤销 |
| `03_sys_config_model.sql` | 5 | DB-003 | Provider/Model/Route/API Key |
| `04_sys_config_prompt.sql` | 2 | DB-004 | Prompt 与版本 |
| `05_sys_knowledge.sql` | 3 | DB-005 | KB/Document/DocumentVersion |
| `06_sys_agent_tool_workflow.sql` | 10 | DB-006 | Agent/Tool/Workflow 配置与版本 |
| `07_sys_conversation_task.sql` | 5 | DB-007 | 会话/Task/Run/投影 |
| `08_sys_approval_usage_audit.sql` | 13 | DB-008 | 审批/Usage/计费/审计/评估 |
| `09_sys_integration.sql` | 8 | DB-014 | 集成主体/凭据/连接/MCP/外部调用 |
| `10_sys_operations.sql` | 11 | DB-015 | 服务/SLI/SLO/告警/Incident/通知 |
| `12_sys_manifest.sql` | 2 | DB-016 | Manifest + Validate 回执 |
| `13_sys_outbox_inbox.sql` | 2 | DB-011 | Outbox/Inbox |
| `14_sys_file_object.sql` | 5 | DB-012 | 文件/版本/上传会话/存储对象/策略 |
| `15_sys_lifecycle.sql` | 1 | DB-012 | 文件删除任务 |

### ai_engine_db（26 表 / 7 文件）

| 文件 | 表数 | 来源 | 覆盖内容 |
|---|---|---|---|
| `00_extensions.sql` | 0 | — | **pgvector** |
| `01_engine_core.sql` | 5 | DB-009 | Execution/Step/Attempt/Checkpoint/Event |
| `02_engine_result.sql` | 6 | DB-009 | Agent/Tool/Workflow 执行结果 + Evaluation |
| `03_engine_rag.sql` | 8 | DB-010 | Generation/Chunk/Embedding/Retrieval |
| `04_engine_memory.sql` | 3 | DB-009 | Context/Message/Memory |
| `05_engine_fact_message.sql` | 3 | DB-009 + DB-011 | Usage 事实 + Outbox/Inbox |
| `06_engine_artifact.sql` | 1 | DB-012 | 处理产物引用 |

### 汇总

| | 表数 |
|---|---|
| `数据字典` 登记 | **106** |
| `ddl/*.sql` 实际 | **106** |
| **`platform_db`** | **81**（含 sys_tenant 不计 tenant_id 惯例）→ 实际 80 表 |
| **`ai_engine_db`** | **26** |

---

## 执行顺序（DB-013 §5.2）

```bash
# platform_db
psql -d platform_db -f ddl/00_extensions.sql
for f in ddl/0[1-9]*.sql ddl/1*.sql; do psql -d platform_db -f "$f"; done
psql -d platform_db -f seeds/01_dictionary.sql

# ai_engine_db
psql -d ai_engine_db -f ddl/00_extensions.sql   # 需 pgvector
for f in ddl/0[1-9]*.sql; do psql -d ai_engine_db -f "$f"; done
psql -d ai_engine_db -f seeds/01_dictionary.sql
```

> ⚠️ 文件序号已按**依赖拓扑排序**（被引用表在前），按字典序执行即可。

---

## CI 检查（对齐 DB-013 §9）

```bash
python database/scripts/check_ddl.py
```

已实现的检查：

| 检查 | 内容 |
|---|---|
| **结构** | 重复建表、PRIMARY KEY 缺失、括号平衡、分号完整 |
| **依赖** | `REFERENCES` 目标必须在同库内已定义 |
| **C4 跨库红线** | `platform_db` 无 `engine_*`/`agent_execution` 等；`ai_engine_db` 无 `sys_*`/`ai_*`/`platform_*` 等；无跨库限定名 |
| **C3 文档一致** | 106 表表名集合一致 + 语句内容逐字一致 |

**尚未实现（需真实数据库）**：

| 检查 | 阻塞 |
|---|---|
| **C1 空库全量执行** | 需 PostgreSQL 17 + pgvector 环境 |
| **C2 迁移链等价** | 需 `migrations/` 生成（Flyway 版本锁定后） |

### C1 手动验证 SQL

```sql
-- 表数量
SELECT count(*) FROM information_schema.tables
 WHERE table_schema='public' AND table_type='BASE TABLE';
-- 期望：platform_db=80, ai_engine_db=26

-- 索引数量
SELECT count(*) FROM pg_indexes WHERE schemaname='public';

-- 约束分布
SELECT contype, count(*) FROM pg_constraint
 WHERE connamespace='public'::regnamespace GROUP BY contype;

-- 扩展（engine 库应有 vector）
SELECT extname, extversion FROM pg_extension;
```

---

## 已知未完成项

| 项 | 说明 | 阻塞 |
|---|---|---|
| `migrations/` | Flyway 脚本 | `DB13-DEC-002`（精确版本待 M0.1） |
| `seeds/01_dictionary.sql` 数据 | 动作码 124 条等 | 需从 `AUTH-SPEC-001` §14 机械生成 |
| `rollback/` | 反向 SQL（Community 版无 `U__`） | 按需补充 |
| C1/C2 实机验证 | 需 PostgreSQL 环境 | 本机无 Docker/PG |