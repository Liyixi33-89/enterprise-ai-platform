# database/ —— 数据库权威 DDL 与迁移目录

> **规范真源**：`docs/06-数据库设计/DB-013-数据库初始化Migration管理与部署规范.md`
>
> 本目录是**可执行权威源**。字段语义真源是 `docs/06-数据库设计/数据字典.md`。

## 当前状态

| 项 | 状态 |
|---|---|
| `ddl/` | ✅ **已完成**：108 表（platform 82 + engine 26），22 个工具无关 SQL 文件 |
| `migrations/` | ✅ **platform_db 完成**（Flyway）；⚠️ **ai_engine_db 刻意留空**（Alembic，见 M6） |
| `rollback/` | ✅ **已完成**：两库共 24 个反向 SQL（platform 16 + engine 8），实机验证可回滚至空库 |
| `seeds/` | ✅ **已完成**：L1 字典（101 动作）+ L2 系统默认（7 内置角色）；engine 侧占位 |
| `scripts/check_ddl.py` | ✅ 静态校验（结构 + 唯一约束 + C3 + C4 + **M6** + migrations + **rollback**） |

## ⚠️ 迁移工具归属（M6 硬约束）

`DB-013` §2 **M6**：**一个迁移工具不得同时管理两库**（`ARCH-010` §5.3 原文）。

| 库 | 工具 | 真实迁移位置 | 本目录状态 |
|---|---|---|---|
| `platform_db` | **Flyway** | `platform_db/migrations/V###__` | ✅ 15+1 文件 |
| `ai_engine_db` | **Alembic** | `python-ai/migrations/versions/` | ⚠️ **刻意留空**（`.gitkeep` + README） |

> **修正记录**：`ai_engine_db/migrations/` 曾误生成 Flyway 脚本（违反 M6，且 `ARCH-007` 明令「Java 不得执行 `ai_engine_db` 的迁移」），**已删除**。
> `ai_engine_db/rollback/` **保留有效**——回滚 SQL 是工具无关产物（`DB-013` §7.2）。

## 实机验证结果（2026-12-15，PostgreSQL 16.15 / WSL Ubuntu）

| 检查 | 结果 |
|---|---|
| **C1 空库全量执行 `ddl/`** | ✅ **PASS** — platform 82 表（含 DEC-DB-006 邀请表），engine 26 表/86 索引 |
| **C2 迁移链执行 `migrations/`** | ✅ **PASS** — platform 82 表（含 DEC-DB-006 邀请表） |
| **C2 等价性（ddl vs migrations）** | ✅ **PASS** — 列 1127、索引 350、约束 595 **完全一致** |
| **Seeds 执行 + 幂等复跑** | ✅ **PASS** — `sys_permission(tenant=0)` = **101 条 / 24 资源类型**；`sys_role` = **7 个内置角色** |
| **回滚链（platform）** | ✅ **PASS** — 正向 82 表 → 逆序回滚 → **0 表**（含 seed 回滚） |
| **回滚链（engine）** | ✅ **PASS** — 正向 26 表 → 逆序回滚 → **0 表** |
| **Alembic 迁移链（engine）** | ✅ **PASS** — `upgrade head` 建 26 表；与 ddl 等价：列 421 / 索引 86 / 约束 183 |
| **models.py ↔ ddl 一致** | ✅ **PASS** — 表 26/26、列全等、无 M3 违规（`python-ai/scripts/check_models.py`） |

> ⚠️ 唯一降级：测试环境未装 **pgvector**，`VECTOR` 类型临时改 `TEXT` 验证。
> 生产环境**必须**安装 pgvector（`V001__init_extensions.sql` 会 FAIL 是预期行为）。

## Python 侧模型与迁移

| 工件 | 位置 | 说明 |
|---|---|---|
| SQLAlchemy 模型 | `python-ai/src/ai_platform/infrastructure/db/models.py` | **只含 `ai_engine_db` 26 表**（M3 红线） |
| Alembic revision | `python-ai/migrations/versions/2810645e0bca_*.py` | 初始版本，等价性已验证 |
| 一致性校验 | `python-ai/scripts/check_models.py` | 无需数据库，校验表/列/约束名 + M3 |
| PG 等价性校验 | `python-ai/scripts/verify_models_pg.py`、`verify_alembic_pg.py` | 需可连 PG |

> **主键策略**：14 张表 `id BIGINT PRIMARY KEY`（**无 IDENTITY**）→ ID 必须由应用分配；
> 其余为 `IDENTITY`/`BIGSERIAL`。若漏判，插入会报 `null value in column "id"`。

## 回滚体系（`DB-013` §7 三档）

| 档 | 本仓库情况 |
|---|---|
| **R-可逆** | ✅ 全部初始迁移均属此档（新增表/索引）→ 每份迁移配 `R###__` 反向脚本 |
| **R-半可逆** | — 当前无（无数据回填/字段拆分） |
| **R-不可逆** | — 当前无（无 DROP/类型收窄） |

**脚本位置**：`database/{db}/rollback/`（`DEC-DB-001` §1.5 定版路径）

**执行约束**：
- **手工执行**，不由 Flyway 自动运行（Community 版无 `U__`）。
- **不使用 `CASCADE`** —— 依赖顺序有误时应显式失败，而非静默级联删除。
- 只回滚「结构」，已写入的业务数据**不可恢复**（§7.1）。

```bash
# platform_db 回滚（严格逆序）
for f in $(ls rollback/R0*.sql | sort -r); do psql -d platform_db -v ON_ERROR_STOP=1 -f "$f"; done
# seed 回滚须先执行（在 DROP TABLE 之前）
psql -d platform_db -f rollback/R__seed_dictionary.rollback.sql
```

## 动作码种子（`sys_permission`）

来源：`docs/01-产品需求/AUTH-SPEC-001` §14.1~§14.7，**脚本机械生成**，非手工誊抄。

| 小节 | 动作数 |
|---|---|
| 14.1 平台与身份管理 | 22 |
| 14.2 模型管理 | 11 |
| 14.3 Prompt 管理 | 13 |
| 14.4 知识库与文档管理 | 22 |
| 14.5 运行与任务 | 12 |
| 14.6 评估与质量管理 | 8 |
| 14.7 运营、监控与审计 | 14 |
| **合计（去重）** | **101** |

**风险分布**：`CRITICAL` 8 / `HIGH` 37 / `MEDIUM` 33 / `LOW` 23

**生成与解析约束**：
- 排除 §14.8（「统一动作的边界」是说明性内容，非注册项）。
- 只登记「第 1 列为动作码」的表格行；**备注列中出现的码是别名说明**（如 `agent:execute`/`workflow:execute` 出现在 `run:create` 的备注里），不注册。
- 兼容 `**`粗体`**` 包裹的动作码与风险等级。

**`tenant_id = 0` 语义**：平台内置动作模板，共享给全租户。需 `sys_tenant` 中存在 `id = 0` 的内置租户（seed 已注入 `code='__SYSTEM__'`，并对齐 IDENTITY 序列）。

## 种子分层（`DB-013` §5.3）

| 层 | 内容 | 文件 | 状态 |
|---|---|---|---|
| **L1 字典/枚举** | 101 个动作码 / 24 资源类型 | `seeds/01_dictionary.sql` | ✅ |
| **L2 平台默认** | 7 个内置角色（`is_system=TRUE`） | `seeds/02_system_defaults.sql` | ✅ |
| **L3 演示数据** | 示例 Agent / KB | — | ❌ 不进生产 |
| **L4 业务配置版本** | `ai_*_version` | — | ❌ **禁止 seed**（`ADR-205` 版本不可变） |

### L2：7 个内置角色

来源：`权限矩阵-PRD-FIX-002` §1（该文声明「`PRD-01` §7 `PB-ROLE-001` 定义 7 个内置角色，与本文一致」）。

| 角色代码 | 名称 | 管理范围 | 关键限制 |
|---|---|---|---|
| `PLATFORM_ADMIN` | 平台管理员 | 平台配置、租户、全局政策 | 跨租户业务数据须 Break-glass |
| `TENANT_ADMIN` | 企业管理员 | 本企业用户/角色/资源/配额 | **不自动拥有员工私有会话读取权** |
| `AI_DEVELOPER` | AI 开发者 | Agent/Tool/Prompt/Workflow | 只能操作被授权资源；不得自审批 |
| `KNOWLEDGE_ADMIN` | 知识管理员 | 知识库/文档/索引 | 不能绕过文档 ACL |
| `EMPLOYEE` | 普通员工 | 已发布应用、私有会话 | 不得访问未授权应用与知识库 |
| `OPS_OPERATOR` | 运维人员 | 监控、告警、恢复、死信重放 | **不读取任何业务正文** |
| `SECURITY_AUDITOR` | 安全审计人员 | 审计记录、安全事件、合规检查 | 默认只读元数据 |

> **只登记角色存在性，不授予任何权限。**
> `sys_role_permission` 的绑定必须由租户按需配置——seed 预置权限矩阵会与
> `AUTH-SPEC-001` §8.4「默认拒绝」直接冲突。

### 执行顺序

`02_system_defaults.sql` **必须在** `01_dictionary.sql` 之后（`sys_role.tenant_id`
有 FK → `sys_tenant.id`，而 `id=0` 的系统租户由 01 创建）。
Flyway 按文件名排序执行 `R__` 脚本，`dictionary` < `system_defaults`，顺序天然正确。

### 明确**不** seed 的内容（及原因）

| 项 | 为何不做 |
|---|---|
| 默认 SLI/SLO 阈值 | `PRD-12` `OPS-REQ-118~120` 只定义「可用性/延迟/错误率」三类**需求**，未给出具体阈值与统计窗口；凭空填数值等于自创业务约定 |
| 默认限额/配额 | `PRD-01` 仅要求「默认租户策略」，具体数值由套餐模板决定，属 L4 业务配置 |
| `sys_role_permission` 绑定 | 见上：与「默认拒绝」冲突 |
| 任意 `ai_*_version` | `ADR-205` 决策 1：版本内容不可变，须走正常发布流程 |

## 目录约定

- **`ddl/`** = 工具无关纯 SQL，可对空库全量反复执行（用 `IF NOT EXISTS`）。
- **`migrations/`** = 工具产物：`platform_db` 用 Flyway（`V###__` / `R__`，**不含 `IF NOT EXISTS`**）；`ai_engine_db` 留空（Alembic 在 `python-ai/`）。
- **`rollback/`** = 反向 SQL（`R###__`），**手工执行**，与迁移工具无关。
- **`seeds/`** = 字典与系统默认，必须幂等，**禁止包含 `ai_*_version` 业务配置记录**（违反 `ADR-205` 版本不可变）。

## 权威性

`ddl/*.sql` 与 16 份 DB 文档的「完整 DDL」章节**逐字一致**（C3 已校验）。
`migrations/` 由 `ddl/` 机械转换生成（仅移除 `IF NOT EXISTS`），二者结构等价（C2 已校验）。

**不一致时以 `ddl/` 为准**，DB 文档与 migrations 须修正。

---

## DDL 文件清单（108 表）

### platform_db（82 表 / 15 文件）

| 文件 | 表数 | 来源 | 覆盖内容 |
|---|---|---|---|
| `00_extensions.sql` | 0 | — | 扩展（当前无需） |
| `01_sys_identity.sql` | 10 | DB-001 | 租户/用户/成员/邀请/组织/角色/权限 |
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
| `数据字典` 登记 | **108** |
| `ddl/*.sql` 实际 | **108** |
| **`platform_db`** | **82** 表（含 sys_tenant、sys_user 不计 tenant_id 惯例） |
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

已实现的静态检查：

| 检查 | 内容 |
|---|---|
| **结构** | 重复建表、PRIMARY KEY 缺失、括号平衡、分号完整 |
| **依赖** | `REFERENCES` 目标必须在同库内已定义 |
| **唯一约束支撑** | **FK 引用的列组合必须有 PK/UNIQUE**（C1 实机发现的缺陷类型） |
| **C4 跨库红线** | 双向前缀扫描 + 跨库限定名检测 |
| **C3 文档一致** | 106 表表名集合 + 语句内容逐字一致 |
| **M6 工具归属** | `platform_db` 只能是 Flyway 命名；`ai_engine_db` 出现 Flyway 脚本即报错 |
| **migrations 规范** | 命名 `V###__`/`R__`、**无 `IF NOT EXISTS`**、与 ddl 表集合一致 |
| **rollback 成对性** | 每份迁移必须有对应 `R###__`；**DROP 必须覆盖全部建表**；禁用 `CASCADE` |
| **seed 分层** | `seeds/` 与 `R__seed` 迁移数量一致；**禁止出现 `ai_*_version` 记录**（L4） |

实机检查（需 PostgreSQL + pgvector）：

| 检查 | 状态 |
|---|---|
| **C1 空库全量执行** | ✅ 已通过（PG 16.15） |
| **C2 迁移链执行** | ✅ 已通过 |
| **C2 等价性** | ✅ 已通过（列/索引/约束三维 diff 为空） |

### 复现 C1/C2 的命令

```bash
# platform_db（ddl）
psql -d platform_db -v ON_ERROR_STOP=1 -f ddl/00_extensions.sql
for f in ddl/0[1-9]*.sql ddl/1*.sql; do psql -d platform_db -v ON_ERROR_STOP=1 -f "$f"; done

# platform_db（migrations，Flyway 命名序）
for f in migrations/V*.sql migrations/R__*.sql; do psql -d platform_db -v ON_ERROR_STOP=1 -f "$f"; done

# 等价性：分别建库后比对
#   information_schema.columns / pg_indexes / pg_constraint 三处 diff 必须为空
```

---

## 已知未完成项

| 项 | 说明 | 阻塞 |
|---|---|---|
| Flyway 引擎版本 | `DB13-DEC-002` 待 M0.1 兼容验证 | 脚本内容不受影响 |
| Alembic revision ID 正式化 | 当前 `2810645e0bca` 为 autogenerate 产物，`DB13-DEC-003` 命名细节待定 | 不阻塞 |
| engine 侧 seeds | 当前为占位（状态枚举由 CHECK 承载） | 按需补充 |
| R-半可逆/不可逆档 | 当前迁移全为 R-可逆（新增表）；未来出现数据回填/DROP 时需补快照表 | 按需 |
| pgvector 生产验证 | 测试环境缺失，已用 `TEXT` 降级验证结构 | 生产必须安装 |

---

## migrations 文件清单

### platform_db（16 文件）

| 文件 | 表数 |
|---|---|
| `V001__init_extensions.sql` | 0 |
| `V002__sys_identity.sql` | 8 |
| `V003__sys_authorization.sql` | 5 |
| `V004__sys_config_model.sql` | 5 |
| `V005__sys_config_prompt.sql` | 2 |
| `V006__sys_knowledge.sql` | 3 |
| `V007__sys_agent_tool_workflow.sql` | 10 |
| `V008__sys_conversation_task.sql` | 5 |
| `V009__sys_approval_usage_audit.sql` | 13 |
| `V010__sys_integration.sql` | 8 |
| `V011__sys_operations.sql` | 11 |
| `V012__sys_manifest.sql` | 2 |
| `V013__sys_outbox_inbox.sql` | 2 |
| `V014__sys_file_object.sql` | 5 |
| `V015__sys_lifecycle.sql` | 1 |
| `R__seed_dictionary.sql` | — |

### ai_engine_db

**migrations/**：⚠️ 刻意留空（Alembic 在 `python-ai/migrations/versions/`，见 M6）

**rollback/**（8 文件，与 `ddl/` 对齐）

| 文件 | 表数 | 对应 |
|---|---|---|
| `R001__init_extensions.sql` | 0 | pgvector（不随迁移删除） |
| `R002__engine_core.sql` | 5 | ddl/01_engine_core |
| `R003__engine_result.sql` | 6 | ddl/02_engine_result |
| `R004__engine_rag.sql` | 8 | ddl/03_engine_rag |
| `R005__engine_memory.sql` | 3 | ddl/04_engine_memory |
| `R006__engine_fact_message.sql` | 3 | ddl/05_engine_fact_message |
| `R007__engine_artifact.sql` | 1 | ddl/06_engine_artifact |
| `R__seed_dictionary.rollback.sql` | — | 占位（no-op） |

### platform_db rollback（16 文件）

与 `migrations/` 一一对应：`V002__x.sql` → `R002__x.sql`。合计覆盖 82 表。