"""校验 models.py 与 ai_engine_db/ddl 的表集合一致性 + M3 红线

用法：python python-ai/scripts/check_models.py
退出码：0 通过，1 失败

不需要数据库：只比对表名/列名/约束名（结构细节由真实 PG 的 C2 等价性验证覆盖）。
"""
from __future__ import annotations

import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
PY_ROOT = os.path.dirname(HERE)
REPO = os.path.dirname(PY_ROOT)
DDL_DIR = os.path.join(REPO, 'database', 'ai_engine_db', 'ddl')

sys.path.insert(0, os.path.join(PY_ROOT, 'src'))

errors: list[str] = []
warns: list[str] = []

try:
    from ai_platform.infrastructure.db.models import (
        ENGINE_TABLES,
        PLATFORM_TABLE_PREFIXES,
        Base,
        assert_no_platform_tables,
    )
except Exception as exc:  # pragma: no cover
    print('无法导入模型：%s' % exc)
    sys.exit(1)


# ---------- 1. 从 ddl 提取期望结构 ----------
ddl_tables: dict[str, dict[str, object]] = {}

for name in sorted(os.listdir(DDL_DIR)):
    if not name.endswith('.sql'):
        continue
    text = open(os.path.join(DDL_DIR, name), encoding='utf-8').read()
    # 按 CREATE TABLE 切分
    parts = re.split(r'(?=^\s*CREATE TABLE)', text, flags=re.M)
    for part in parts:
        m = re.search(r'CREATE TABLE\s+"?([a-z_][a-z0-9_]*)"?\s*\(', part, re.I)
        if not m:
            continue
        table = m.group(1)
        body = part[m.end():]
        # 只在「顶层（括号深度 0）」的行才可能是列定义；
        # CHECK(...)/FOREIGN KEY(...) 的续行深度 >0，不能当列名。
        cols = []
        depth = 0
        in_col_section = True
        for line in body.split('\n'):
            s = line.strip()
            if s.startswith('CONSTRAINT') or re.match(
                r'^(PRIMARY\s+KEY|FOREIGN\s+KEY|UNIQUE\s*\(|CHECK\s*\()', s, re.I
            ):
                in_col_section = False
            if in_col_section and depth == 0 and s and not s.startswith('--'):
                cm = re.match(r'^([a-z_][a-z0-9_]*)\s+\S', s, re.I)
                if cm:
                    cols.append(cm.group(1))
            depth += s.count('(') - s.count(')')
            if depth < 0:
                depth = 0
        ddl_tables[table] = {
            'columns': cols,
            'ident_cols': [l.strip() for l in body.split('\n')],
            'file': name,
        }

print('ddl 表数: %d' % len(ddl_tables))
print('models 表数: %d' % len(Base.metadata.tables))

# ---------- 2. 表集合比对 ----------
model_tables = set(Base.metadata.tables)
ddl_set = set(ddl_tables)

only_model = sorted(model_tables - ddl_set)
only_ddl = sorted(ddl_set - model_tables)

if only_model:
    errors.append('models 多出的表（ddl 中不存在）: %s' % only_model)
if only_ddl:
    errors.append('models 缺失的表（ddl 中有）: %s' % only_ddl)

# ---------- 3. ENGINE_TABLES 常量一致性 ----------
if set(ENGINE_TABLES) != model_tables:
    errors.append(
        'ENGINE_TABLES 常量与 Base.metadata 不一致: 常量多=%s 常量缺=%s'
        % (sorted(set(ENGINE_TABLES) - model_tables), sorted(model_tables - set(ENGINE_TABLES)))
    )

# ---------- 4. M3 红线 ----------
try:
    assert_no_platform_tables()
except RuntimeError as exc:
    errors.append(str(exc))

bad_prefix = [t for t in model_tables if t.startswith(PLATFORM_TABLE_PREFIXES)]
if bad_prefix:
    errors.append('M3 违规：模型含平台库表 %s' % bad_prefix)

# ---------- 5. 列集合比对 ----------
for table in sorted(model_tables & ddl_set):
    model_cols = {c.name for c in Base.metadata.tables[table].columns}
    ddl_cols = set(ddl_tables[table]['columns'])  # type: ignore[arg-type]
    if model_cols != ddl_cols:
        missing = sorted(ddl_cols - model_cols)
        extra = sorted(model_cols - ddl_cols)
        errors.append(
            '[%s] 列不一致: ddl 有而模型缺=%s; 模型多=%s' % (table, missing, extra)
        )

# ---------- 6. 约束名比对 ----------
for table in sorted(model_tables & ddl_set):
    ddl_body = '\n'.join(ddl_tables[table]['ident_cols'])  # type: ignore[arg-type]
    ddl_cons = set(re.findall(r'CONSTRAINT\s+([a-z_][a-z0-9_]*)', ddl_body, re.I))
    model_cons = set()
    for c in Base.metadata.tables[table].constraints:
        if c.name:
            model_cons.add(c.name)
    if ddl_cons != model_cons:
        missing = sorted(ddl_cons - model_cons)
        extra = sorted(model_cons - ddl_cons)
        if missing or extra:
            warns.append('[%s] 约束名差异: ddl 有而模型缺=%s; 模型多=%s' % (table, missing, extra))

# ---------- 输出 ----------
print()
if errors:
    print('=== FAIL: %d ===' % len(errors))
    for e in errors:
        print('  x %s' % e)
else:
    print('=== PASS === 表集合 + 列集合 + M3 红线 一致')

if warns:
    print()
    print('--- warnings (%d) ---' % len(warns))
    for w in warns[:30]:
        print('  ! %s' % w)

sys.exit(1 if errors else 0)