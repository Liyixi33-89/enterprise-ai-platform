# 05-database —— 数据库约束规则（DB）

| 属性 | 内容 |
|---|---|
| 规则域 | `DB`（数据库） |
| 规则数量 | **12 条**（`AI-RULE-DB-001` ~ `AI-RULE-DB-012`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |
| 架构基线 | **ADR-203：同一 PostgreSQL 实例内两个独立数据库（`platform_db` / `ai_engine_db`）与独立账号**；Python Engine 用 `pgvector` |

> ⚠️ **本域是当前自动化门禁覆盖最好的领域**（`database/scripts/check_ddl.py`）。
> 但**真实数据库账号权限测试**（PostgreSQL 角色隔离）尚未建立——`check_ddl.py` 是**静态文本**校验，不等于运行期权限证明。

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| 表与字段 | `docs/06-数据库设计/数据字典.md` |
| ER 关系 | `docs/06-数据库设计/ER图.md` |
| 详细设计 + DDL | `docs/06-数据库设计/DB-001` ~ `DB-016` |
| 迁移与回滚规范 | `docs/06-数据库设计/DB-013-数据库初始化Migration管理与部署规范.md` |
| 双库隔离 | `ADR-203`；`docs/02-系统架构/ARCH-007` §4「数据与检索」 |
| 可执行权威源 | `database/platform_db/ddl/`、`database/platform_db/migrations/`、`database/platform_db/rollback/`、`database/ai_engine_db/` |
| 静态校验 | `database/scripts/check_ddl.py` |

---

### AI-RULE-DB-001（MUST / BLOCKER）— Java 业务数据只存储在 platform_db

**设计依据**：`ADR-203` §4.1「platform_db：Java Platform 权威数据库」；`数据字典.md`「2. platform_db：Java 唯一管理权」；`ARCH-007` §2.1。

**检查方法**：DB 权限测试（运行期账号授权）+ DDL 静态检查（`check_ddl.py` 的跨库红线 C4：platform 侧不得出现 engine 前缀表）。

**当前检查状态**：`PARTIAL`（`check_ddl.py` C4 + `verify_database.py` 表前缀隔离 + 反例 DV-001；**运行期 DB 账号权限测试已建**：`backend-java` `RoleIsolationIT`（`platform_app_role` 不能连 engine 库、无 DDL）；`FlywayMigrationIT`（空库 82 表））。

---

### AI-RULE-DB-002（MUST / BLOCKER）— Python 执行数据只存储在 ai_engine_db

**设计依据**：`ADR-203` §4.2「ai_engine_db：Python AI Engine 权威数据库」；`数据字典.md`「ai_engine_db」；`ARCH-003` §15。

**检查方法**：DB 权限测试 + DDL 静态检查（`check_ddl.py` C4：engine 侧不得出现 `sys_`/`ai_`/`platform_`/`api_`/`integration_`/`mcp_`/`external_`/`ops_` 前缀表）。

**当前检查状态**：`PARTIAL`（`check_ddl.py` C4 + `verify_database.py` 表前缀隔离 + 反例 DV-002；运行期 DB 账号权限测试未建立）。

---

### AI-RULE-DB-003（MUST NOT / BLOCKER）— 禁止跨数据库 JOIN

**设计依据**：`ADR-203` §3「不共享表或跨库 FK」；`数据字典.md` §1「跨库 ID/多态资源弱引用通过 API/manifest/hash 校验，不跨库 join/外键」；`ARCH-007` §2.3。

**检查方法**：SQL 检查 + DB 权限（两库独立账号，跨库 JOIN 在权限上不可达）。

**当前检查状态**：`PARTIAL`（`verify_database.py` 扫描 DDL 跨库限定名 + 反例 DV-003；无 SQL 静态扫描、无运行期权限测试）。

---

### AI-RULE-DB-004（MUST NOT / BLOCKER）— 禁止跨数据库外键

**设计依据**：`数据字典.md` §1；`ADR-203`；`ARCH-007` §3.3。

**检查方法**：DDL 检查（`database/scripts/check_ddl.py`：跨库限定名 `platform_db.` / `ai_engine_db.` 与对方库表名均判 FAIL）。

**当前检查状态**：`IMPLEMENTED`（`check_ddl.py` 的 C4 跨库红线条目；但正例/反例验证记录需在 `.ai/reports/` 建立后归档）。

---

### AI-RULE-DB-005（MUST NOT / BLOCKER）— 禁止通过共享数据库账号绕过服务边界

**设计依据**：`ADR-203` §4「独立账号」；`ARCH-007` §4.2「数据库账号分级」；`Java-Python职责边界.md` §6。

**检查方法**：DB 权限检查（运行期账号角色、连接串配置）。

**当前检查状态**：`PARTIAL`（`RoleIsolationIT` 真实 PostgreSQL 负向测试：`platform_app_role` 连 engine 库被拒、`platform_readonly_role` 只读；`V016__create_roles_and_grants.sql` 落地 ADR-203 §5.1 三角色；engine 侧角色已建：Alembic `7c1d9e4a2b30`（`engine_owner_role`/`ai_engine_app_role`/`engine_readonly_role`）+ `verify_engine_roles_pg.py` 真实 PG 验证跨库拒绝/无 DDL/只读）。

---

### AI-RULE-DB-006（MUST / BLOCKER）— 业务表必须具备正确的租户隔离设计

**设计依据**：`ARCH-007` §3.2「`tenant_id` 约束（8 条）」；根 `AGENTS.md` §4「每张企业表直接 tenant_id」；`DB-001` §9。

**检查方法**：DDL 检查（`check_ddl.py`：除 `sys_tenant`、`sys_user`（全局身份，`DEC-DB-003`）外，平台表必须有 `tenant_id`；`tenant_id` 缺失记 warning 并需人工确认）+ 集成测试。

**当前检查状态**：`PARTIAL`（`check_ddl.py` + `verify_database.py` 检查业务表 tenant_id + 反例 DV-004；`sys_user` 豁免经 `DEC-DB-003` 登记）。

---

### AI-RULE-DB-007（MUST / BLOCKER）— 跨租户关联必须校验 tenant_id 一致性

**设计依据**：`ARCH-007` §3.3「跨租户关联约束」；`DB-001` §9.1「复合外键约束」；`数据字典.md` §1「本库内 ref 关系均 `(tenant_id,父ID)→(tenant_id,id)`」。

**检查方法**：复合外键/集成测试 + `check_ddl.py`（唯一约束支撑 + `sys_tenant_member` 复合 FK 计数 10 个门禁）。

**当前检查状态**：`PARTIAL`（`check_ddl.py` §3.7 校验指向 `sys_tenant_member` 的复合 FK 数量与 `sys_user` 无 `tenant_id`；跨租户关联的**运行期**反例（Tenant A 关联 Tenant B 资源）未建立）。

---

### AI-RULE-DB-008（MUST / ERROR）— 所有数据库结构变更必须有迁移文件

**设计依据**：`DB-013`；`ADR-203`；根 `AGENTS.md` §4「Java 数据库迁移与 Python Alembic 分别管理，只新增迁移版本」；`AGENTS.md` §5。

**检查方法**：Migration Check（`check_ddl.py`：migrations 与 ddl 表集合一致、rollback 成对、命规范；M6 工具归属）。

**当前检查状态**：`IMPLEMENTED`（`check_ddl.py`：migrations / rollback / 命名 / 无 IF NOT EXISTS）。

---

### AI-RULE-DB-009（MUST NOT / BLOCKER）— 不得擅自删除或重命名已被消费者使用的字段

**设计依据**：`架构决策记录.md`（ADR-213 文档先行、按任务卡增量迁移）；`GOV-DOC-STATUS-001` §8.5「数据库变更门禁」；`DB-013` §7（回滚三档）。

**检查方法**：Schema Diff（对比 `database/*/ddl/` 与历史；字段删除/改名需 ADR 或 DEC 记录）。

**当前检查状态**：`MANUAL`（无 schema 基线快照；`contracts/compatibility/baseline/` 未建立——见此前已知缺陷）。

---

### AI-RULE-DB-010（MUST / ERROR）— 唯一索引、幂等键和状态约束必须与正式契约一致

**设计依据**：`DB-001` §8 索引设计汇总；`DB-013`；各 DB 文档的唯一约束章节。

**检查方法**：DDL 测试（`check_ddl.py`：约束存在性 / 状态枚举门禁：`sys_tenant.status` 5 态、`sys_tenant_member.status` 3 态、`sys_member_invitation` 5 态；hash 列 64-hex CHECK 覆盖）。

**当前检查状态**：`PARTIAL`（`check_ddl.py` §3.5~§3.9 门禁已覆盖多处；覆盖度未达全表）。

---

### AI-RULE-DB-011（MUST / ERROR）— 金额使用 Decimal/Numeric，禁止浮点金额计算

**设计依据**：`数据字典.md` §1「金额用 NUMERIC(20,8)+currency」；`API契约.md` §1「金额 Decimal 字符串 + currency」；`ARCH-002`、`ARCH-003`。

**检查方法**：静态检查（DDL 中金额列类型、代码中金额运算类型）+ 代码审查。

**当前检查状态**：`MANUAL`（无静态检查脚本）。

---

### AI-RULE-DB-012（MUST / BLOCKER）— 未知 Usage 数据必须保留 NULL/UNKNOWN 语义

**设计依据**：`数据字典.md` §1「usage 未知字段 NULL，不以 0 代表未知」；`Java-Python职责边界.md` §1（Billing 行）；`ARCH-009`（Usage 双层模型）；`docs/10-测试与验收/评估与治理设计.md`。

**检查方法**：数据测试（未知 token/cost 必须为 NULL，不得写 0）。

**当前检查状态**：`MANUAL`。

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| DB-004 | `IMPLEMENTED`（`check_ddl.py` C4 跨库红线 + `verify_database.py` 跨库限定名 + 反例 DV-003） |
| DB-008 | `IMPLEMENTED`（`check_ddl.py` migrations/rollback 门禁） |
| DB-001、DB-002、DB-003、DB-006、DB-007、DB-010 | `PARTIAL`（`check_ddl.py` + `verify_database.py` 静态覆盖 + 反例 DV-001 / DV-002 / DV-003 / DV-004；`RoleIsolationIT` 真实 PG 权限测试） |
| DB-005 | `PARTIAL`（`RoleIsolationIT`：`platform_app_role` 连 engine 库被拒 / 无 DDL；`V016` + `7c1d9e4a2b30` 六角色已建；`verify_engine_roles_pg.py` 验证 engine 侧跨库拒绝/无 DDL/只读） |
| DB-009、DB-011、DB-012 | `MANUAL` |

**可复跑命令**：`python database/scripts/check_ddl.py`（当前 platform 82 表 / docs 108 表，C3/C4/M6 全过）。
**真实 PG IT**：`cd backend-java && mvn -o test -Dtest=FlywayMigrationIT,RoleIsolationIT -Dsurefire.failIfNoSpecifiedTests=false -pl platform-bootstrap -am`（需 127.0.0.1:15437 的 PG 16.16 空库 `platform_it_db`）。

> ⚠️ 即便某条规则 `IMPLEMENTED`，也**尚未**用「正例 PASS + 违规反例 FAIL」的配对记录归档到 `.ai/reports/`——按 `AI-GOV-001` §2.3 不得标 `VERIFIED`。