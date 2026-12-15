"""database DDL 静态校验（DB-013 §9 C3/C4 + 结构完整性）

用法：python database/scripts/check_ddl.py
退出码：0 通过，1 失败
"""
import io
import os
import re
import sys
from collections import Counter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DOCS = os.path.join(os.path.dirname(ROOT), 'docs', '06-数据库设计')

# engine 库表名前缀（判定 platform_db 是否误含对方表）
ENGINE_PAT = re.compile(
    r'^(engine_|agent_execution|tool_execution|workflow_execution|workflow_node_execution|'
    r'document_processing_task|document_chunk|embedding_record|retrieval_record|'
    r'conversation_context|memory_record|evaluation_result|rag_)')
PLATFORM_PAT = re.compile(r'^(sys_|ai_|platform_|api_|integration_|mcp_|external_|ops_)')

errors, warns = [], []


def load_db(db):
    d = os.path.join(ROOT, db, 'ddl')
    if not os.path.isdir(d):
        errors.append('缺少目录: %s' % d)
        return {}
    return {f: io.open(os.path.join(d, f), encoding='utf-8').read()
            for f in sorted(os.listdir(d)) if f.endswith('.sql')}


def split_stmts(sql):
    """按 CREATE TABLE 切分，后续 CREATE INDEX 归属前一表"""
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
    """去注释/空行/多余空白，用于逐字比对"""
    lines = []
    for line in stmt.split('\n'):
        line = line.strip()
        if not line or line.startswith('--'):
            continue
        lines.append(re.sub(r'\s+', ' ', line))
    return ' '.join(lines).rstrip(';').strip()


# ---------- 1. 结构校验 ----------
ddl_all, ddl_stmts, ddl_owner = {}, {}, {}
for db, other_pat in (('platform_db', ENGINE_PAT), ('ai_engine_db', PLATFORM_PAT)):
    content = load_db(db)
    text = '\n'.join(content.values())
    ddl_all[db] = text

    tables = re.findall(r'CREATE TABLE(?: IF NOT EXISTS)?\s+"?([a-z_][a-z0-9_]*)', text, re.I)
    dup = {k: v for k, v in Counter(tables).items() if v > 1}
    if dup:
        errors.append('[%s] 重复建表: %s' % (db, dup))

    refs = re.findall(r'REFERENCES\s+"?([a-z_][a-z0-9_]*)', text, re.I)
    missing = sorted(set(refs) - set(tables))
    if missing:
        errors.append('[%s] REFERENCES 引用不存在表: %s' % (db, missing))

    offenders = sorted({t for t in set(tables) | set(refs) if other_pat.match(t)})
    if offenders:
        errors.append('[%s] 出现对方库表（C4 跨库红线）: %s' % (db, offenders))

    xdb = re.findall(r'\b(?:platform_db|ai_engine_db)\.\w+', text)
    if xdb:
        errors.append('[%s] 跨库限定名: %s' % (db, xdb))

    for fname, s in content.items():
        nc = len(re.findall(r'CREATE\s+(?:TABLE|INDEX|UNIQUE\s+INDEX)', s, re.I))
        if s.count(';') < nc:
            errors.append('[%s/%s] 分号不足: %d < %d' % (db, fname, s.count(';'), nc))

    if text.count('(') != text.count(')'):
        errors.append('[%s] 括号不平衡' % db)

    for t, stmt in split_stmts(text).items():
        body = stmt.upper()
        if 'PRIMARY KEY' not in body:
            errors.append('[%s] %s 缺 PRIMARY KEY' % (db, t))
        if t != 'sys_tenant' and 'TENANT_ID' not in body:
            warns.append('[%s] %s 无 tenant_id' % (db, t))
        ddl_stmts[t] = stmt
        ddl_owner[t] = db

    print('%-14s %d 表' % (db, len(tables)))

# ---------- 2. C3 文档-DDL 一致性 ----------
doc_stmts, doc_of = {}, {}
if os.path.isdir(DOCS):
    for f in sorted(os.listdir(DOCS)):
        if not (f.startswith('DB-0') and f.endswith('.md')) or f.startswith('DB-013'):
            continue
        s = io.open(os.path.join(DOCS, f), encoding='utf-8').read()
        for lang, blk in re.findall(r'```(\w*)\n(.*?)```', s, re.S):
            if 'CREATE TABLE' not in blk.upper():
                continue
            for t, stmt in split_stmts(blk).items():
                doc_stmts[t] = stmt
                doc_of[t] = f[:6]

    only_doc = sorted(set(doc_stmts) - set(ddl_stmts))
    only_ddl = sorted(set(ddl_stmts) - set(doc_stmts))
    if only_doc:
        errors.append('[C3] 仅文档有（DDL 缺失）: %s' % only_doc)
    if only_ddl:
        errors.append('[C3] 仅 DDL 有（文档缺失）: %s' % only_ddl)

    drift = [t for t in sorted(set(doc_stmts) & set(ddl_stmts))
             if norm(doc_stmts[t]) != norm(ddl_stmts[t])]
    if drift:
        errors.append('[C3] 语句内容漂移 %d 表: %s' % (len(drift), drift[:10]))

    print('%-14s %d 表（文档侧）' % ('docs', len(doc_stmts)))

# ---------- 3. 汇总 ----------
print()
if errors:
    print('=== FAIL: %d error(s) ===' % len(errors))
    for e in errors:
        print('  x', e)
else:
    print('=== PASS ===  结构完整 + C3 文档一致 + C4 跨库红线')

if warns:
    print()
    print('--- warnings (%d) ---' % len(warns))
    for w in warns[:20]:
        print('  !', w)

sys.exit(1 if errors else 0)