# 工作流：数据库迁移（Database Migration）

| 属性 | 内容 |
|---|---|
| 适用场景 | 新增/修改表、字段、约束、索引（`platform_db` Flyway / `ai_engine_db` Alembic） |
| 关联规则 | `AI-RULE-DB-001~012`、`AI-RULE-PY-010/011`、`AI-RULE-GOV-002` |
| 真源 | `docs/06-数据库设计/数据字典.md`、`ER图.md`、`DB-001~016`、`DB-013` |
| 可执行权威源 | `database/platform_db/{ddl,migrations,rollback,seeds}/`、`database/ai_engine_db/` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

---

## 0. 双库红线（先确认走哪一库）

| 库 | 归属 | 迁移工具 | 禁止 |
|---|---|---|---|
| `platform_db` | Java Platform | **Flyway**（`V###__*.sql` + `R__*.sql`） | 写入 Python 执行表；跨库 FK |
| `ai_engine_db` | Python AI Engine | **Alembic**（`python-ai/migrations/versions/`） | 写入 Java 管理表；跨库 FK；`create_all` |

- 一库一工具（M6）：`database/scripts/check_ddl.py` 已强制。
- 禁止跨库 JOIN / 跨库外键 / 共享账号（`AI-RULE-DB-003/004/005`）。

## 1. 执行顺序

1. **先改文档真源**：`docs/06-数据库设计/DB-0xx` 的字段表 / DDL 块 / 索引 / 验收。
2. 改 `database/<db>/ddl/*.sql`（**权威源**）。
3. 改 `database/platform_db/migrations/V###__*.sql`（与 ddl **逐字一致**；C3 校验）。
4. 改 rollback：`database/platform_db/rollback/R###__*.sql`（**不用 CASCADE**；R-可逆必须可删）。
5. 若涉及 seed：`seeds/01_dictionary.sql` 与 `migrations/R__seed_dictionary.sql` 同步（逐字一致）。
6. 同步 `docs/06-数据库设计/数据字典.md` 与 `ER图.md`（验证脚本要求表↔字典↔ER 三方闭合）。
7. 同步消费者：`check_ddl.py` 的租户/成员/状态门禁（如新增状态枚举）与 `DB-001` 验收表。
8. 跑验证。

## 2. 验证命令

```bash
python database/scripts/check_ddl.py
python .ai/scripts/verify_database.py
python .ai/scripts/verify_all.py
python scripts/verify_docs.py
```

`verify_database.py`（`.ai/scripts/`）当前检查：
- 双库表名前缀隔离（`platform_db` 不得出现 engine 前缀表；`ai_engine_db` 不得出现平台前缀表）；
- 禁止跨库限定名（`platform_db.` / `ai_engine_db.`）出现在 DDL；
- `sys_user` 不得含 `tenant_id`（`DEC-DB-003` 全局身份）；
- 禁止 DDL 中出现 `REFERENCES` 跨库。

## 3. 禁止

- 直接改表结构而不加迁移文件（`AI-RULE-DB-008`）
- 擅自删除/重命名已被消费者使用的字段（`AI-RULE-DB-009`）
- 使用 `create_all` 代替迁移（`AI-RULE-PY-010`）
- 迁移含 `IF NOT EXISTS`（`DB-013` §6.4；`check_ddl.py` 强制）
- 回滚脚本使用 `CASCADE`（静默级联删除风险）

## 4. 前提说明（与既有裁定一致）

本仓库尚无任何环境执行过 migration（见 `DEC-DB-002`、`DEC-DB-003` 的「前提说明」），
已存在迁移文件可直接修改而不会产生 Flyway checksum 冲突；一旦开始真实执行，只能新增版本。

## 5. 交付

按 `.ai/checklists/delivery.md` 输出，必须附：`check_ddl.py` 与 `verify_database.py` 的退出码、C3 是否通过。