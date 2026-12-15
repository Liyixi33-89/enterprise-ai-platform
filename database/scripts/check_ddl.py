"""database DDL + Flyway migrations 静态校验

用法：python database/scripts/check_ddl.py
覆盖：
  - 结构完整性（重复建表/主键/括号/分号）
  - 依赖闭合（REFERENCES 目标存在）
  - 唯一约束支撑（FK 引用列组合必须有 UNIQUE/PK）  ← 新增，C1 教训
  - C4 跨库红线
  - C3 文档↔ddl 一致性
  - migrations 规范（无 IF NOT EXISTS、命名、与 ddl 表集合一致）  ← 新增
"""
import io
import os
import re
import sys
from collections import Counter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DOCS = os.path.join(os.path.dirname(ROOT), 'docs', '06-数据库设计')

ENGINE_PAT = re.compile(
    r'^(engine_|agent_execution|tool_execution|workflow_execution|workflow_node_execution|'
    r'document_processing_task|document_chunk|embedding_record|retrieval_record|'
    r'conversation_context|memory_record|evaluation_result|rag_)')
PLATFORM_PAT = re.compile(r'^(sys_|ai_|platform_|api_|integration_|mcp_|external_|ops_)')

errors, warns = [], []


def read_dir(d):
    if not os.path.isdir(d):
        return {}
    return {f: io.open(os.path.join(d, f), encoding='utf-8').read()
            for f in sorted(os.listdir(d)) if f.endswith('.sql')}


def split_stmts(sql):
    parts = re.split(r'(?=^\s*CREATE TABLE)', sql, flags=re.M)
    out, cur = {}, None
    for p in parts:
        if not p.strip():
            continue
        m = re.search(r'CREATE TABLE(?: IF NOT EXISTS)?\s+"?([a-z_][a-z0-9_]*)', p, re.I)
        if m:
            cur = m.group(1)
            out[cur] = p
        elif cur:
            out[cur] += p
    return out


def norm(stmt):
    lines = []
    for line in stmt.split('\n'):
        line = line.strip()
        if not line or line.startswith('--'):
            continue
        lines.append(re.sub(r'\s+', ' ', line))
    return ' '.join(lines).rstrip(';').strip()


def uniq_sets(body):
    """返回该表定义中的唯一列组合集合"""
    s = set()
    for pm in re.finditer(r'PRIMARY KEY\s*\(([^)]*)\)', body, re.I):
        s.add(tuple(c.strip() for c in pm.group(1).split(',')))
    for pm in re.finditer(r'(\w+)\s+\w[^\n,]*\bPRIMARY KEY\b', body, re.I):
        s.add((pm.group(1).strip(),))
    for um in re.finditer(r'UNIQUE\s*\(([^)]*)\)', body, re.I):
        s.add(tuple(c.strip() for c in um.group(1).split(',')))
    for um in re.finditer(r'(\w+)\s+\w[^\n,]*\bUNIQUE\b(?!\s*\()', body, re.I):
        s.add((um.group(1).strip(),))
    return s


# ---------- 1. ddl 结构校验 ----------
ddl_stmts, ddl_owner = {}, {}
for db, other in (('platform_db', ENGINE_PAT), ('ai_engine_db', PLATFORM_PAT)):
    files = read_dir(os.path.join(ROOT, db, 'ddl'))
    text = '\n'.join(files.values())

    tables = re.findall(r'CREATE TABLE(?: IF NOT EXISTS)?\s+"?([a-z_][a-z0-9_]*)', text, re.I)
    dup = {k: v for k, v in Counter(tables).items() if v > 1}
    if dup:
        errors.append('[%s] 重复建表: %s' % (db, dup))

    refs = re.findall(r'REFERENCES\s+"?([a-z_][a-z0-9_]*)', text, re.I)
    missing = sorted(set(refs) - set(tables))
    if missing:
        errors.append('[%s] REFERENCES 不存在表: %s' % (db, missing))

    offenders = sorted({t for t in set(tables) | set(refs) if other.match(t)})
    if offenders:
        errors.append('[%s] C4 出现对方库表: %s' % (db, offenders))

    xdb = re.findall(r'\b(?:platform_db|ai_engine_db)\.\w+', text)
    if xdb:
        errors.append('[%s] 跨库限定名: %s' % (db, xdb))

    for fname, s in files.items():
        nc = len(re.findall(r'CREATE\s+(?:TABLE|INDEX|UNIQUE\s+INDEX)', s, re.I))
        if s.count(';') < nc:
            errors.append('[%s/%s] 分号不足' % (db, fname))

    if text.count('(') != text.count(')'):
        errors.append('[%s] 括号不平衡' % db)

    stmts = split_stmts(text)
    uniq = {}
    for t, stmt in stmts.items():
        body = stmt[stmt.find('(') + 1:]
        uniq[t] = uniq_sets(body)
        if 'PRIMARY KEY' not in stmt.upper():
            errors.append('[%s] %s 缺 PRIMARY KEY' % (db, t))
        if t != 'sys_tenant' and 'TENANT_ID' not in stmt.upper():
            warns.append('[%s] %s 无 tenant_id' % (db, t))
        ddl_stmts[t] = stmt
        ddl_owner[t] = db

    # FK 引用的列组合必须有唯一约束（C1 教训）
    for fm in re.finditer(
            r'FOREIGN KEY\s*\(([^)]*)\)\s*REFERENCES\s+"?([a-z_]\w*)"?\s*\(([^)]*)\)',
            text, re.S | re.I):
        rt = fm.group(2)
        ref = tuple(c.strip() for c in fm.group(3).split(','))
        if rt in uniq and ref not in uniq[rt]:
            errors.append('[%s] %s 缺唯一约束 %s（被 FK 引用）' % (db, rt, list(ref)))

    print('%-14s ddl %d 表' % (db, len(tables)))

# ---------- 2. migrations 校验 ----------
for db in ('platform_db', 'ai_engine_db'):
    files = read_dir(os.path.join(ROOT, db, 'migrations'))
    if not files:
        warns.append('[%s] migrations 为空' % db)
        continue
    mtables = set()
    for fname, s in files.items():
        if not re.match(r'^(V\d{3}__[a-z0-9_]+|R__[a-z0-9_]+)\.sql$', fname):
            errors.append('[%s] migrations 命名不合规: %s' % (db, fname))
        # 迁移不得用 IF NOT EXISTS（CREATE EXTENSION 例外）
        for ln in s.split('\n'):
            if re.match(r'\s*--', ln):
                continue
            if re.search(r'CREATE\s+(TABLE|(UNIQUE\s+)?INDEX)\s+IF\s+NOT\s+EXISTS', ln, re.I):
                errors.append('[%s/%s] 迁移含 IF NOT EXISTS' % (db, fname))
        mtables |= set(re.findall(
            r'CREATE TABLE(?: IF NOT EXISTS)?\s+"?([a-z_][a-z0-9_]*)', s, re.I))
    dtables = {t for t, o in ddl_owner.items() if o == db}
    if mtables != dtables:
        errors.append('[%s] migrations 与 ddl 表集合不一致: 仅m=%s 仅d=%s'
                      % (db, sorted(mtables - dtables), sorted(dtables - mtables)))
    print('%-14s migrations %d 文件 / %d 表' % (db, len(files), len(mtables)))

# ---------- 3. C3 文档一致 ----------
if os.path.isdir(DOCS):
    doc_stmts = {}
    for f in sorted(os.listdir(DOCS)):
        if not (f.startswith('DB-0') and f.endswith('.md')) or f.startswith('DB-013'):
            continue
        s = io.open(os.path.join(DOCS, f), encoding='utf-8').read()
        for lang, blk in re.findall(r'```(\w*)\n(.*?)```', s, re.S):
            if 'CREATE TABLE' not in blk.upper():
                continue
            doc_stmts.update(split_stmts(blk))

    only_doc = sorted(set(doc_stmts) - set(ddl_stmts))
    only_ddl = sorted(set(ddl_stmts) - set(doc_stmts))
    if only_doc:
        errors.append('[C3] 仅文档有: %s' % only_doc)
    if only_ddl:
        errors.append('[C3] 仅 DDL 有: %s' % only_ddl)
    drift = [t for t in sorted(set(doc_stmts) & set(ddl_stmts))
             if norm(doc_stmts[t]) != norm(ddl_stmts[t])]
    if drift:
        errors.append('[C3] 内容漂移 %d 表: %s' % (len(drift), drift[:10]))
    print('%-14s docs %d 表' % ('docs', len(doc_stmts)))

# ---------- 汇总 ----------
print()
if errors:
    print('=== FAIL: %d ===' % len(errors))
    for e in errors:
        print('  x', e)
else:
    print('=== PASS === 结构 + 唯一约束支撑 + C3 + C4 + migrations 规范')

if warns:
    print()
    print('--- warnings (%d) ---' % len(warns))
    for w in warns[:20]:
        print('  !', w)

sys.exit(1 if errors else 0)