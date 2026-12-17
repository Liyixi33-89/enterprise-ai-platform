"""database DDL + migrations + rollback 静态校验

用法：python database/scripts/check_ddl.py
退出码：0 通过，1 失败

覆盖：
  - 结构完整性（重复建表 / PRIMARY KEY / 括号 / 分号）
  - 依赖闭合（REFERENCES 目标存在）
  - 唯一约束支撑（FK 引用列组合必须有 PK/UNIQUE）
  - C4 跨库红线
  - C3 文档↔ddl 一致性
  - M6 迁移工具归属（platform=Flyway, engine=Alembic）
  - migrations 规范（命名 / 无 IF NOT EXISTS / 与 ddl 表集合一致）
  - rollback 成对性与覆盖（R-可逆必须可删）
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

# M6：一个迁移工具不得同时管理两库
MIG_TOOL = {'platform_db': 'flyway', 'ai_engine_db': 'alembic'}
FLYWAY_NAME = re.compile(r'^(V\d{3}__[a-z0-9_]+|R__[a-z0-9_]+)\.sql\Z')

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


# ---------- 1. ddl 结构 ----------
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
        # sys_tenant 是租户主表本身；sys_user 是**全局身份**表
        # （DEC-PRD-003 方案 B / DEC-DB-003：用户与租户成员关系拆表），两者无 tenant_id 属设计预期。
        if t not in ('sys_tenant', 'sys_user') and 'TENANT_ID' not in stmt.upper():
            warns.append('[%s] %s 无 tenant_id' % (db, t))
        ddl_stmts[t] = stmt
        ddl_owner[t] = db

    for fm in re.finditer(
            r'FOREIGN KEY\s*\(([^)]*)\)\s*REFERENCES\s+"?([a-z_]\w*)"?\s*\(([^)]*)\)',
            text, re.S | re.I):
        rt = fm.group(2)
        ref = tuple(c.strip() for c in fm.group(3).split(','))
        if rt in uniq and ref not in uniq[rt]:
            errors.append('[%s] %s 缺唯一约束 %s（被 FK 引用）' % (db, rt, list(ref)))

    print('%-14s ddl %d 表' % (db, len(tables)))

# ---------- 2. migrations（含 M6 工具归属） ----------
for db in ('platform_db', 'ai_engine_db'):
    files = read_dir(os.path.join(ROOT, db, 'migrations'))
    tool = MIG_TOOL[db]

    if tool == 'alembic':
        flyway_like = [f for f in files if FLYWAY_NAME.match(f)]
        if flyway_like:
            errors.append('[%s] M6 违规：Alembic 库出现 Flyway 脚本 %s' % (db, flyway_like))
        # Alembic revision 必须在 python-ai/migrations/versions/ 存在
        py_versions = os.path.join(
            os.path.dirname(ROOT), 'python-ai', 'migrations', 'versions'
        )
        revs = ([f for f in os.listdir(py_versions) if f.endswith('.py')]
                if os.path.isdir(py_versions) else [])
        if not revs:
            warns.append('[%s] 未找到 Alembic revision（%s 为空）' % (db, py_versions))
        else:
            print('%-14s migrations: Alembic %d revision(s)' % (db, len(revs)))
        continue

    if not files:
        warns.append('[%s] migrations 为空' % db)
        continue

    mtables = set()
    for fname, s in files.items():
        if not FLYWAY_NAME.match(fname):
            errors.append('[%s] migrations 命名不合规: %s' % (db, fname))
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
    print('%-14s migrations %d 文件 / %d 表 (Flyway)' % (db, len(files), len(mtables)))

# ---------- 3. rollback 成对性与覆盖 ----------
for db in ('platform_db', 'ai_engine_db'):
    mig_files = read_dir(os.path.join(ROOT, db, 'migrations'))
    rb_files = read_dir(os.path.join(ROOT, db, 'rollback'))

    if not rb_files:
        warns.append('[%s] 无 rollback 脚本' % db)
        continue

    expected = set()
    for f in mig_files:
        if f.startswith('V'):
            expected.add('R' + f[1:])
        elif f.startswith('R__'):
            expected.add(f[:-4] + '.rollback.sql')

    # seeds/ 中的每个 0N_*.sql 也应有对应 rollback（命名 对应 R__ 形式）
    seed_dir = os.path.join(ROOT, db, 'seeds')
    seed_files = read_dir(seed_dir)
    for sf in seed_files:
        base = sf[:-4]  # 01_dictionary
        if base.endswith('_dictionary'):
            expected.add('R__seed_dictionary.rollback.sql')
        elif base.endswith('_system_defaults'):
            expected.add('R__seed_system_defaults.rollback.sql')

    missing = sorted(expected - set(rb_files))
    if missing:
        errors.append('[%s] 缺少回滚脚本: %s' % (db, missing))

    # seeds 与 R__ 迁移应成对（仅 Flyway 库适用；Alembic 库的 seed 在 python-ai 侧）
    if seed_files and MIG_TOOL[db] == 'flyway':
        r_seed = [f for f in mig_files if f.startswith('R__seed')]
        if len(r_seed) != len(seed_files):
            errors.append(
                '[%s] seeds(%d) 与 R__seed 迁移(%d) 数量不一致'
                % (db, len(seed_files), len(r_seed))
            )

    # seeds 不得含 ai_*_version 记录（DB-013 §5.3 L4）
    for sf, body in seed_files.items():
        if re.search(r'INSERT\s+INTO\s+ai_[a-z_]*_version', body, re.I):
            errors.append('[%s/%s] seed 含 ai_*_version 记录（L4 禁止）' % (db, sf))

    # 「多余」判定仅对 Flyway 库有意义；Alembic 库的回滚对应 ddl/ 而非 migrations/
    extra = sorted(set(rb_files) - expected) if (expected and MIG_TOOL[db] == 'flyway') else []
    if extra:
        warns.append('[%s] 多余回滚脚本（无对应迁移）: %s' % (db, extra))

    all_rb = '\n'.join(rb_files.values())
    dropped = set(re.findall(r'DROP TABLE IF EXISTS\s+([a-z_][a-z0-9_]*)', all_rb, re.I))

    created = set()
    for s in mig_files.values():
        created |= set(re.findall(
            r'CREATE TABLE(?: IF NOT EXISTS)?\s+"?([a-z_][a-z0-9_]*)', s, re.I))

    if created:
        not_dropped = sorted(created - dropped)
        if not_dropped:
            errors.append('[%s] 回滚未覆盖的表（R-可逆必须可删）: %s' % (db, not_dropped))
    else:
        # Alembic 库无迁移文件时，用 ddl 表集合校验覆盖
        dtables = {t for t, o in ddl_owner.items() if o == db}
        not_dropped = sorted(dtables - dropped)
        if not_dropped:
            errors.append('[%s] 回滚未覆盖 ddl 中的表: %s' % (db, not_dropped))

    if re.search(r'DROP TABLE[^;]*\bCASCADE\b', all_rb, re.I):
        warns.append('[%s] 回滚脚本使用了 CASCADE（静默级联删除风险）' % db)

    print('%-14s rollback %d 文件 / 覆盖 %d 表' % (db, len(rb_files), len(dropped)))

# ---------- 3.5 hash 列格式 CHECK（DEC-API-004） ----------
# 64-hex 摘要列应带格式 CHECK。区分三档：
#   A. 有 hex 格式 CHECK（~ '^[0-9a-f]{64}$'）—— 合规
#   B. 只有长度 CHECK（length(col) = 64）—— 部分满足，无法阻止非法字符
#   C. 无任何约束 —— 缺失
# 不强制 password_hash / secret_hash / upload_token_hash 等非摘要列。
HASH_EXEMPT = ('password_hash', 'secret_hash', 'upload_token_hash')
_MARK = "'^[0-9a-f]{64}$'"
hex_checked = hash_len_only = hash_no_check = 0
for _db in ('platform_db', 'ai_engine_db'):
    _ddl_dir = os.path.join(ROOT, _db, 'ddl')
    if not os.path.isdir(_ddl_dir):
        continue
    for _f in sorted(os.listdir(_ddl_dir)):
        if not _f.endswith('.sql'):
            continue
        _body_all = io.open(os.path.join(_ddl_dir, _f), encoding='utf-8').read()
        for _m in re.finditer(r'CREATE TABLE(?:\s+IF NOT EXISTS)?\s+(\w+)\s*\((.*?)\n\);',
                              _body_all, re.S):
            _tbl, _body = _m.group(1), _m.group(2)
            for _cm in re.finditer(r'^\s*(\w*_?hash\w*)\s+(?:VARCHAR|CHAR)\((\d+)\)',
                                   _body, re.M | re.I):
                _col, _n = _cm.group(1), int(_cm.group(2))
                if _col in HASH_EXEMPT or _n != 64:
                    continue
                _has_hex = False
                _has_len = False
                for _ln in _body.splitlines():
                    if _col in _ln and _MARK in _ln and '~' in _ln:
                        _has_hex = True
                    if _col in _ln and 'length(' in _ln and '= 64' in _ln:
                        _has_len = True
                if _has_hex:
                    hex_checked += 1
                elif _has_len:
                    hash_len_only += 1
                else:
                    hash_no_check += 1
if hash_len_only or hash_no_check:
    warns.append('[hash] 64-hex 摘要列格式 CHECK 覆盖不全 (DEC-API-004): '
                 'hex=%d len-only=%d none=%d' % (hex_checked, hash_len_only, hash_no_check))
print('hash 列: hex=%d len-only=%d none=%d'
      % (hex_checked, hash_len_only, hash_no_check))

# ---------- 3.6 租户状态枚举（DEC-DB-002 / PRD-01 PRD01-005 5 态） ----------
# 真源：PRD-01 PRD01-005 的 5 态；DEC-DB-002 裁定 DDL 收敛。
# 任何回退到 3 态（含已废弃的 DEACTIVATED）都会在此失败。
TENANT_STATUS_EXPECTED = ['PENDING', 'ACTIVE', 'SUSPENDED', 'DELETING', 'DELETED']
_tenant_ddl = os.path.join(ROOT, 'platform_db', 'ddl', '01_sys_identity.sql')
if os.path.isfile(_tenant_ddl):
    _t = io.open(_tenant_ddl, encoding='utf-8').read()
    _m = re.search(
        r"ck_sys_tenant_status\s*CHECK\s*\(\s*status\s+IN\s*\((.*?)\)\s*\)",
        _t, re.S)
    if not _m:
        errors.append('[tenant] 未在 01_sys_identity.sql 定位到 ck_sys_tenant_status')
    else:
        _vals = re.findall(r"'([^']+)'", _m.group(1))
        if _vals != TENANT_STATUS_EXPECTED:
            errors.append('[tenant] sys_tenant.status 枚举与 DEC-DB-002 不符: '
                          '实际=%s 期望=%s' % (_vals, TENANT_STATUS_EXPECTED))
        if 'DEACTIVATED' in _vals:
            errors.append('[tenant] sys_tenant.status 仍含已废弃的 DEACTIVATED')
    # 默认值必须是 PENDING（PRD-01 §5.1 规则 3 新租户初始态）
    _m2 = re.search(r"CREATE TABLE sys_tenant\s*\(.*?status\s+VARCHAR\(24\)\s+NOT NULL\s+DEFAULT\s+'(\w+)'",
                    _t, re.S)
    if not _m2 or _m2.group(1) != 'PENDING':
        errors.append('[tenant] sys_tenant.status 默认值应为 PENDING（DEC-DB-002 §2.2）')
    print('tenant status: %s (默认 %s)' % (
        '/'.join(_vals) if _m else '?', _m2.group(1) if _m2 else '?'))
else:
    errors.append('[tenant] 缺少 ddl/01_sys_identity.sql')

# ---------- 3.7 租户成员关系（DEC-DB-003 / GAP-TC001-002） ----------
# sys_user 必须是全局身份（无 tenant_id）；sys_tenant_member 必须存在；
# 8 个原指向 sys_user(tenant_id,id) 的复合外键必须改指成员表。
_platform_ddl_dir = os.path.join(ROOT, 'platform_db', 'ddl')
_all_platform = ''
for _f in sorted(os.listdir(_platform_ddl_dir)):
    if _f.endswith('.sql'):
        _all_platform += io.open(os.path.join(_platform_ddl_dir, _f), encoding='utf-8').read() + '\n'

if 'CREATE TABLE sys_tenant_member' not in _all_platform:
    errors.append('[member] 缺少 sys_tenant_member（DEC-DB-003 裁定一）')
else:
    _mm = re.search(r'CREATE TABLE sys_tenant_member\s*\((.*?)\n\);', _all_platform, re.S)
    _mb = _mm.group(1) if _mm else ''
    for _need in ('UNIQUE (tenant_id, user_id)', 'UNIQUE (tenant_id, id)',
                  'ck_sys_tenant_member_status'):
        if _need not in _mb:
            errors.append('[member] sys_tenant_member 缺约束: %s' % _need)
    for _st in ('ACTIVE', 'SUSPENDED', 'REMOVED'):
        if "'%s'" % _st not in _mb:
            errors.append('[member] sys_tenant_member.status 缺状态: %s' % _st)

# sys_user 必须无 tenant_id
_su = re.search(r'CREATE TABLE sys_user\s*\((.*?)\n\);', _all_platform, re.S)
if _su:
    if re.search(r'^\s*tenant_id\b', _su.group(1), re.M):
        errors.append('[member] sys_user 仍含 tenant_id（DEC-DB-003 裁定一：必须为全局身份）')
else:
    errors.append('[member] 未找到 sys_user 定义')

# 旧复合外键不得残留
if re.search(r'REFERENCES\s+sys_user\s*\(\s*tenant_id\s*,\s*id\s*\)', _all_platform):
    errors.append('[member] 仍有 FK 指向 sys_user(tenant_id, id)（DEC-DB-003 裁定二：应改指 sys_tenant_member）')

# 成员表必须被复合外键引用：
#   DEC-DB-003 的 8 个 + DEC-DB-006 邀请表 2 个（inviter_user_id / accepted_by）= 10
_ref_count = len(re.findall(r'REFERENCES\s+sys_tenant_member\s*\(\s*tenant_id\s*,\s*user_id\s*\)',
                            _all_platform))
if _ref_count != 10:
    errors.append('[member] 指向 sys_tenant_member(tenant_id,user_id) 的 FK 应为 10 个'
                  '（DEC-DB-003 8 个 + DEC-DB-006 邀请表 2 个），实际=%d' % _ref_count)

print('tenant member: sys_user 无 tenant_id=%s, 成员表FK=%d 个'
      % (not bool(re.search(r'^\s*tenant_id\b', _su.group(1), re.M)) if _su else False, _ref_count))

# ---------- 3.8 租户创建必填字段（DEC-DB-004 / GAP-TC001-003） ----------
# PRD01-004 的 4 个必填字段必须在 sys_tenant 有一等列 + 非空约束。
_tenant_body_m = re.search(r'CREATE TABLE sys_tenant\s*\((.*?)\n\);', _all_platform, re.S)
_tt = _tenant_body_m.group(1) if _tenant_body_m else ''
if not _tt:
    errors.append('[tenant-fields] 未找到 sys_tenant 定义')
else:
    for _col, _typ in (
        ('contact_name', 'VARCHAR(128)'),
        ('contact_email', 'VARCHAR(320)'),
        ('tenant_type', 'VARCHAR(32)'),
        ('default_timezone', 'VARCHAR(64)'),
        ('created_by', 'BIGINT'),
    ):
        if not re.search(r'^\s*%s\s+%s\s+NOT NULL' % (_col, re.escape(_typ)), _tt, re.M):
            errors.append('[tenant-fields] sys_tenant 缺 NOT NULL 列 %s %s（DEC-DB-004）'
                          % (_col, _typ))
    for _ck in ('ck_sys_tenant_contact_name', 'ck_sys_tenant_contact_email',
                'ck_sys_tenant_type', 'ck_sys_tenant_timezone'):
        if _ck not in _tt:
            errors.append('[tenant-fields] sys_tenant 缺 CHECK: %s' % _ck)
    for _tv in ('ENTERPRISE', 'TEAM', 'TRIAL'):
        if "'%s'" % _tv not in _tt:
            errors.append('[tenant-fields] sys_tenant.tenant_type 缺枚举值: %s' % _tv)
    if not re.search(r"default_timezone\s+VARCHAR\(64\)\s+NOT NULL\s+DEFAULT\s+'UTC'", _tt):
        errors.append("[tenant-fields] sys_tenant.default_timezone 默认值应为 'UTC'")
    print('tenant fields: contact_name/contact_email/tenant_type/default_timezone/created_by 存在')

# ---------- 3.9 成员邀请表（DEC-DB-006 / GAP-TC002-001） ----------
# PRD01-008 邀请信息 + 5 态 + token 摘要 + 重复邀请规则 + 同租户复合 FK。
_inv_m = re.search(r'CREATE TABLE sys_member_invitation\s*\((.*?)\n\);', _all_platform, re.S)
if not _inv_m:
    errors.append('[invitation] 缺少 sys_member_invitation（DEC-DB-006 裁定一）')
else:
    _ib = _inv_m.group(1)
    for _iv in ('PENDING', 'ACCEPTED', 'EXPIRED', 'REVOKED', 'REJECTED'):
        if "'%s'" % _iv not in _ib:
            errors.append('[invitation] sys_member_invitation.status 缺状态: %s' % _iv)
    if 'ck_sys_member_invitation_token_hex' not in _ib:
        errors.append('[invitation] 缺 token_hash 格式 CHECK ck_sys_member_invitation_token_hex')
    for _need in ('uk_sys_member_invitation_pending_email',
                  'uk_sys_member_invitation_token_hash',
                  'fk_sys_member_invitation_role',
                  'fk_sys_member_invitation_inviter',
                  'fk_sys_member_invitation_accepted_by'):
        if _need not in _all_platform:
            errors.append('[invitation] 缺少约束/索引: %s' % _need)
    if "uk_sys_member_invitation_pending_email" not in _all_platform:
        pass  # 已在上面循环校验
    if "WHERE status = 'PENDING'" not in _all_platform:
        errors.append("[invitation] 缺部分唯一索引 WHERE status = 'PENDING'（重复邀请规则）")
    print('member invitation: 5 态 + token hex + 部分唯一 PENDING 邮箱 + 同租户复合 FK 存在')

# ---------- 4. C3 文档一致 ----------
if os.path.isdir(DOCS):
    doc_stmts = {}
    for f in sorted(os.listdir(DOCS)):
        if not (f.startswith('DB-0') and f.endswith('.md')) or f.startswith('DB-013'):
            continue
        s = io.open(os.path.join(DOCS, f), encoding='utf-8').read()
        for _lang, blk in re.findall(r'```(\w*)\n(.*?)```', s, re.S):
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
    print('=== PASS === 结构 + 唯一约束 + C3 + C4 + M6 + migrations + rollback')

if warns:
    print()
    print('--- warnings (%d) ---' % len(warns))
    for w in warns[:20]:
        print('  !', w)

sys.exit(1 if errors else 0)