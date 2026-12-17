"""验证 Alembic 迁移链：alembic upgrade head 后与 ddl 结构等价（C2）。

pgvector 缺失时自动降级（跳过 embedding 列类型比对）。
"""
from __future__ import annotations

import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
PY_ROOT = os.path.dirname(HERE)
REPO = os.path.dirname(PY_ROOT)
DDL_DIR = os.path.join(REPO, 'database', 'ai_engine_db', 'ddl')

PGHOST = os.environ.get('PGHOST', '127.0.0.1')
PGPORT = int(os.environ.get('PGPORT', '55436'))
PGUSER = os.environ.get('PGUSER', 'postgres')
A, B = 'alc_ref', 'alc_head'

import psycopg

sys.path.insert(0, os.path.join(PY_ROOT, 'src'))


def conn(db):
    return psycopg.connect(host=PGHOST, port=PGPORT, user=PGUSER, dbname=db, autocommit=True)


def run(db, sql):
    with conn(db) as c, c.cursor() as cur:
        cur.execute(sql)
        if cur.description is None:
            return ''
        return '\n'.join('|'.join('' if v is None else str(v) for v in row) for row in cur.fetchall())


def has_pgvector():
    return run('postgres', "SELECT count(*) FROM pg_available_extensions WHERE name='vector';").strip() == '1'


VEC = has_pgvector()
print('pgvector 可用:', VEC)

# 参照库（ddl）
run('postgres', 'DROP DATABASE IF EXISTS %s' % A)
run('postgres', 'CREATE DATABASE %s' % A)
if VEC:
    run(A, 'CREATE EXTENSION IF NOT EXISTS vector')
for n in sorted(os.listdir(DDL_DIR)):
    if not n.endswith('.sql') or n.startswith('00_'):
        continue
    t = open(os.path.join(DDL_DIR, n), encoding='utf-8').read()
    if not VEC:
        t = t.replace(' embedding VECTOR NOT NULL', ' embedding TEXT NOT NULL')
    run(A, t)
print('[1/4] 参照库（ddl）已建')

# 被测库（alembic upgrade head）
run('postgres', 'DROP DATABASE IF EXISTS %s' % B)
run('postgres', 'CREATE DATABASE %s' % B)

env = dict(os.environ)
env['AI_DATABASE_URL'] = 'postgresql+psycopg://%s@%s:%s/%s' % (PGUSER, PGHOST, PGPORT, B)
env['PYTHONPATH'] = os.path.join(PY_ROOT, 'src') + os.pathsep + PY_ROOT

if VEC:
    run(B, 'CREATE EXTENSION IF NOT EXISTS vector')
else:
    # 无 pgvector：把迁移脚本里的 Vector 类型临时改写为 TEXT，
    # 以便验证其余 25 张表 + 全部索引/约束。这是环境降级，不是跳过校验。
    import glob

    for path in glob.glob(os.path.join(PY_ROOT, 'migrations', 'versions', '*.py')):
        src = open(path, encoding='utf-8').read()
        if 'pgvector.sqlalchemy.Vector()' not in src:
            continue
        patched = src.replace('pgvector.sqlalchemy.Vector()', 'sa.Text()')
        open(path, 'w', encoding='utf-8', newline='\n').write(patched)
    print('  已将 Vector 改写为 TEXT（仅本次验证，验证后恢复）')

r = subprocess.run([sys.executable, '-m', 'alembic', 'upgrade', 'head'],
                   cwd=PY_ROOT, env=env, capture_output=True, text=True, encoding='utf-8')
print('[2/4] alembic upgrade head: exit', r.returncode)
if r.returncode != 0:
    print(r.stdout[-1500:])
    print(r.stderr[-3000:])
    sys.exit(1)

# alembic 版本表不算结构
run(B, 'DROP TABLE IF EXISTS alembic_version')
print('[3/4] 已移除 alembic_version 以比对纯业务结构')

Q = {
    '列': """SELECT table_name, column_name, data_type, is_nullable
            FROM information_schema.columns WHERE table_schema='public'
            ORDER BY table_name, ordinal_position""",
    '索引': "SELECT indexname, indexdef FROM pg_indexes WHERE schemaname='public' ORDER BY indexname",
    '约束': """SELECT conrelid::regclass::text, conname, pg_get_constraintdef(oid)
              FROM pg_constraint WHERE connamespace='public'::regnamespace
              ORDER BY conrelid::regclass::text, conname""",
}

fail = 0
for label, q in Q.items():
    a = [x for x in run(A, q).strip().split('\n') if x]
    b = [x for x in run(B, q).strip().split('\n') if x]
    if a == b:
        print('[4/4] %-3s 一致（%d 项）' % (label, len(a)))
        continue
    oa, ob = sorted(set(a) - set(b)), sorted(set(b) - set(a))
    if not VEC and label == '列':
        oa = [x for x in oa if not x.startswith('embedding_record|embedding|')]
        ob = [x for x in ob if not x.startswith('embedding_record|embedding|')]
        if not oa and not ob:
            print('[4/4] %-3s 一致（%d 项；embedding 跳过）' % (label, len(a)))
            continue
    print('[4/4] %-3s 不一致' % label)
    for x in oa[:8]:
        print('    ddl 独有   :', x[:150])
    for x in ob[:8]:
        print('    alembic 独有:', x[:150])
    fail += 1

run('postgres', 'DROP DATABASE IF EXISTS %s' % A)
run('postgres', 'DROP DATABASE IF EXISTS %s' % B)

# 恢复迁移脚本中被临时改写的 Vector 类型
if not VEC:
    import glob

    for path in glob.glob(os.path.join(PY_ROOT, 'migrations', 'versions', '*.py')):
        src = open(path, encoding='utf-8').read()
        if "sa.Column('embedding', sa.Text(), nullable=False)" in src:
            patched = src.replace('sa.Text(), nullable=False),',
                                  'pgvector.sqlalchemy.Vector(), nullable=False),', 1)
            open(path, 'w', encoding='utf-8', newline='\n').write(patched)
    print('  已恢复 Vector 类型')

print()
if fail:
    print('FAIL: %d 维度不一致' % fail)
    sys.exit(1)
print('PASS: Alembic 迁移链与 ddl 结构等价')