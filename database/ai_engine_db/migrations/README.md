# ai_engine_db/migrations —— 由 Alembic 管理（本目录刻意留空）

> **规范依据**：`DB-013` §2 **M6**「一个迁移工具不得同时管理两库」（`ARCH-010` §5.3 原文）。
> **工具归属**：`技术选型.md`「Python数据 \| SQLAlchemy2/Alembic/psycopg \| ai_engine_db」。

## 为什么不在这里放 Flyway 脚本

| 方案 | 判定 | 原因 |
|---|---|---|
| Flyway 管两库 | ❌ **违反 M6** | 一个工具不得同时管理两库，且 `ARCH-007` 明令「Java 不得执行 `ai_engine_db` 的迁移」 |
| Alembic 管 `ai_engine_db` | ✅ **正确** | `技术选型.md` / `ARCH-003` §15.4 / `ARCH-010` §4.3 三处一致 |

> ⚠️ 本目录曾经生成过 Flyway `V###__` 脚本，**已删除**——那是一次规范偏离，见下方「修正记录」。

## 真实迁移位置

Alembic 迁移在 **Python 工程内**，不在本目录：

```
python-ai/
├── alembic.ini
└── migrations/
    ├── env.py
    └── versions/          ← 正式 revision 放这里（当前为空）
```

## 与 `ddl/` 的关系

`database/ai_engine_db/ddl/` 仍是**工具无关权威源**，Alembic revision 必须与它结构等价（`DB-013` §9.4 C2）。

```
ddl/*.sql  ──(人工/脚本转换)──▶  python-ai/migrations/versions/*.py
     │                                      │
     └────── C2 等价性校验 ◀────────────────┘
            (alembic upgrade head 后与 ddl 建库结构 diff 为空)
```

## C2 校验方式（Alembic 侧）

```bash
# 1. 用 ddl 建参照库
createdb ai_engine_db_ref
for f in database/ai_engine_db/ddl/*.sql; do psql -d ai_engine_db_ref -f "$f"; done

# 2. 用 Alembic 建被测库
cd python-ai && alembic upgrade head

# 3. 结构 diff（列 / 索引 / 约束三维度，必须为空）
#    同 database/scripts/check_ddl.py 的等价性比对逻辑
```

## 修正记录

| 日期 | 事件 | 处置 |
|---|---|---|
| 2026-12-15 | 误将 `ai_engine_db` 迁移生成为 Flyway `V###__` 脚本 | **删除**，恢复为空目录占位；Flyway 仅保留在 `platform_db/migrations/` |

> 教训：`DB-013` §2 的 M6 是**硬约束**，不是建议。生成迁移前必须先确认「该库由哪个工具管理」。
> 同批次生成的 `ai_engine_db/rollback/` **保留有效**——回滚 SQL 是工具无关产物（§7.2 纯 SQL 手工脚本）。