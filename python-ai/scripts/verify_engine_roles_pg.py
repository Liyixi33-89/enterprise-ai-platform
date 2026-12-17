"""验证 ai_engine_db 侧角色隔离（ADR-203 §5.2 / DB-013 §5.2）——M1.1 卡级验收「双账号跨库拒绝」。

前置：alembic upgrade head 已执行（含 `7c1d9e4a2b30_engine_roles_and_grants` 创建三角色）。

在真实 PostgreSQL 上验证（不是只读 SQL 脚本）：
  1. `ai_engine_app_role` 能连 `ai_engine_db`（DML 正常）；
  2. `ai_engine_app_role` 不能连 `platform_db`（CONNECT 被拒）；
  3. `ai_engine_app_role` 无 DDL 权限（CREATE TABLE 被拒）；
  4. `engine_readonly_role` 只能 SELECT（CREATE TABLE 被拒）。

环境变量（与 verify_models_pg.py 一致）：
  PGHOST / PGPORT / PGUSER / PGPASSWORD（默认 127.0.0.1 / 55436 / postgres / 空）

用法：
    python scripts/verify_engine_roles_pg.py
    PGPORT=15437 python scripts/verify_engine_roles_pg.py
"""
from __future__ import annotations

import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
PY_ROOT = os.path.dirname(HERE)

import psycopg

PGHOST = os.environ.get('PGHOST', '127.0.0.1')
PGPORT = int(os.environ.get('PGPORT', '55436'))
PGUSER = os.environ.get('PGUSER', 'postgres')
PGPASSWORD = os.environ.get('PGPASSWORD', '')
ENGINE_DB = 'ai_engine_roles_it'
PLATFORM_DB = 'platform_role_probe'

PLATFORM_REF = 'platform_db'  # 仅做 CONNECT 拒绝探测用（不建业务对象）


def dsn(db: str, user: str = PGUSER) -> str:
    s = 'host=%s port=%s user=%s dbname=%s connect_timeout=5' % (PGHOST, PGPORT, user, db)
    if PGPASSWORD:
        s += ' password=%s' % PGPASSWORD
    return s


def has_pgvector() -> bool:
    with psycopg.connect(dsn('postgres'), autocommit=True) as c:
        return c.execute(
            "SELECT count(*) FROM pg_available_extensions WHERE name='vector'"
        ).fetchone()[0] == 1


def main() -> int:
    ok = True
    vec = has_pgvector()

    # 1) 建空库（engine 侧） + 模拟 platform 库（验证 CONNECT 拒绝）
    with psycopg.connect(dsn('postgres'), autocommit=True) as c:
        for db in (ENGINE_DB, PLATFORM_DB):
            if c.execute('select 1 from pg_database where datname=%s', (db,)).fetchone():
                c.execute('DROP DATABASE IF EXISTS "%s" WITH (FORCE)' % db)
            c.execute('CREATE DATABASE "%s"' % db)
        # platform 探测库：按 ADR-203 不授予 engine 账号 CONNECT
        c.execute('REVOKE CONNECT ON DATABASE "%s" FROM PUBLIC' % PLATFORM_DB)
    print('[setup] created %s / %s' % (ENGINE_DB, PLATFORM_DB))

    # 2) alembic upgrade head（engine 无 pgvector 时临时把 Vector 改 TEXT，同 verify_alembic_pg.py）
    vec_file = os.path.join(PY_ROOT, 'migrations', 'versions',
                            '2810645e0bca_init_ai_engine_db_schema.py')
    original = open(vec_file, encoding='utf-8').read() if not vec else None
    if not vec:
        open(vec_file, 'w', encoding='utf-8', newline='\n').write(
            original.replace('pgvector.sqlalchemy.Vector()', 'sa.Text()'))
    env = dict(os.environ)
    env['AI_DATABASE_URL'] = 'postgresql+psycopg://%s@%s:%s/%s' % (
        PGUSER, PGHOST, PGPORT, ENGINE_DB)
    env['PYTHONPATH'] = os.path.join(PY_ROOT, 'src') + os.pathsep + PY_ROOT
    try:
        r = subprocess.run([sys.executable, '-m', 'alembic', 'upgrade', 'head'],
                           cwd=PY_ROOT, env=env, capture_output=True, text=True,
                           encoding='utf-8')
    finally:
        if not vec and original is not None:
            open(vec_file, 'w', encoding='utf-8', newline='\n').write(original)
    print('[alembic] upgrade head exit=%s' % r.returncode)
    if r.returncode != 0:
        print(r.stdout[-800:])
        print(r.stderr[-2000:])
        return 1

    try:
        # 3) ai_engine_app_role 连本库成功
        try:
            with psycopg.connect(dsn(ENGINE_DB, 'ai_engine_app_role'), autocommit=True) as c:
                n = c.execute(
                    "select count(*) from information_schema.tables "
                    "where table_schema='public'").fetchone()[0]
            print('[PASS] ai_engine_app_role 连接 %s 成功 (tables=%d)' % (ENGINE_DB, n))
        except Exception as e:
            print('[FAIL] ai_engine_app_role 连接 %s 失败: %r' % (ENGINE_DB, e))
            ok = False

        # 4) 跨库拒绝：ai_engine_app_role 不能连 platform 探测库
        try:
            with psycopg.connect(dsn(PLATFORM_DB, 'ai_engine_app_role'), autocommit=True) as c:
                c.execute('select 1')
            print('[FAIL] ai_engine_app_role 竟能连 %s（应被拒）' % PLATFORM_DB)
            ok = False
        except Exception as e:
            print('[PASS] ai_engine_app_role 连接 %s 被拒绝: %s'
                  % (PLATFORM_DB, str(e).splitlines()[0][:120]))

        # 5) 无 DDL 权限
        try:
            with psycopg.connect(dsn(ENGINE_DB, 'ai_engine_app_role'), autocommit=True) as c:
                c.execute('create table _ddl_probe_engine (id int)')
            print('[FAIL] ai_engine_app_role 竟能 CREATE TABLE（应无 DDL）')
            ok = False
        except Exception as e:
            print('[PASS] ai_engine_app_role CREATE TABLE 被拒绝: %s'
                  % str(e).splitlines()[0][:120])

        # 6) 只读角色只能 SELECT
        try:
            with psycopg.connect(dsn(ENGINE_DB, 'engine_readonly_role'), autocommit=True) as c:
                n = c.execute(
                    "select count(*) from information_schema.tables "
                    "where table_schema='public'").fetchone()[0]
            print('[PASS] engine_readonly_role SELECT 成功 (tables=%d)' % n)
        except Exception as e:
            print('[FAIL] engine_readonly_role SELECT 失败: %r' % e)
            ok = False
        try:
            with psycopg.connect(dsn(ENGINE_DB, 'engine_readonly_role'), autocommit=True) as c:
                c.execute('create table _ro_probe (id int)')
            print('[FAIL] engine_readonly_role 竟能 CREATE TABLE（应只读）')
            ok = False
        except Exception as e:
            print('[PASS] engine_readonly_role CREATE TABLE 被拒绝: %s'
                  % str(e).splitlines()[0][:120])
    finally:
        with psycopg.connect(dsn('postgres'), autocommit=True) as c:
            for db in (ENGINE_DB, PLATFORM_DB):
                c.execute('DROP DATABASE IF EXISTS "%s" WITH (FORCE)' % db)
        print('[cleanup] dropped %s / %s' % (ENGINE_DB, PLATFORM_DB))

    print()
    if ok:
        print('PASS: engine 角色隔离（跨库拒绝 / 无 DDL / 只读）')
        return 0
    print('FAIL: engine 角色隔离存在未通过项')
    return 1


if __name__ == '__main__':
    sys.exit(main())