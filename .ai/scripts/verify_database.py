"""双库隔离与数据库边界检查（Database Isolation）。

覆盖规则（`.ai/rules/05-database.md`）：
  AI-RULE-DB-001  Java 业务数据只存储在 platform_db（静态前缀侧）
  AI-RULE-DB-002  Python 执行数据只存储在 ai_engine_db（静态前缀侧）
  AI-RULE-DB-003/004  禁止跨库 JOIN / 跨库外键（限定名扫描）
  AI-RULE-DB-006  业务表必须带 tenant_id（sys_tenant / sys_user 例外）
  AI-RULE-PY-010  不得使用 SQLAlchemy create_all 代替正式迁移（仅测试守卫允许）

用法：
    python .ai/scripts/verify_database.py [--root <dir>]

退出码：0 无 FAIL；1 有 FAIL。
⚠️ 静态校验，不替代运行期 DB 账号权限测试（见 AI-RULE-DB-005）。
"""
from __future__ import annotations

import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from _common import Result, parse_root, read_text, rel, strip_comments, walk  # noqa: E402

NAME = "verify_database"

ENGINE_PAT = re.compile(
    r"^(engine_|agent_execution|tool_execution|workflow_execution|workflow_node_execution|"
    r"document_processing_task|document_chunk|embedding_record|retrieval_record|"
    r"conversation_context|memory_record|evaluation_result|rag_)")
PLATFORM_PAT = re.compile(r"^(sys_|ai_|platform_|api_|integration_|mcp_|external_|ops_)")
TENANT_EXEMPT = {"sys_tenant", "sys_user"}


def _ddl_tables(root: str, db: str) -> dict[str, str]:
    """返回 {表名: CREATE TABLE 语句原文}（仅读 ddl 目录）。"""
    out: dict[str, str] = {}
    files = walk(root, [f"database/{db}/ddl"], {".sql"})
    for f in files:
        s = read_text(f)
        for m in re.finditer(r"CREATE TABLE(?:\s+IF NOT EXISTS)?\s+\"?([a-z_][a-z0-9_]*)\"?\s*\((.*?)\n\);",
                             s, re.S | re.I):
            out[m.group(1)] = m.group(0)
    return out


def check_cross_db_tables(root: str, res: Result) -> None:
    p = _ddl_tables(root, "platform_db")
    e = _ddl_tables(root, "ai_engine_db")
    if not p and not e:
        res.skip("database/*/ddl 为空（DB-001/002 未评估）")
        return
    for name in sorted(p):
        if ENGINE_PAT.match(name):
            res.fail(f"[DB-001] platform_db 出现 engine 前缀表: {name}")
    for name in sorted(e):
        if PLATFORM_PAT.match(name):
            res.fail(f"[DB-002] ai_engine_db 出现平台前缀表: {name}")
    print(f"  [OK] DB-001/002: platform_db {len(p)} 表 / ai_engine_db {len(e)} 表 前缀隔离")


def check_cross_db_qualified(root: str, res: Result) -> None:
    bad = 0
    for db in ("platform_db", "ai_engine_db"):
        for f in walk(root, [f"database/{db}/ddl", f"database/{db}/migrations"], {".sql"}):
            body = strip_comments(read_text(f))
            for i, ln in enumerate(body.splitlines(), 1):
                if re.search(r"\b(?:platform_db|ai_engine_db)\s*\.\s*\w+", ln):
                    res.fail(f"[DB-003/004] DDL 出现跨库限定名: {rel(root, f)}:{i}")
                    bad += 1
    if bad == 0:
        print("  [OK] DB-003/004: DDL 无跨库限定名")


def check_tenant_id(root: str, res: Result) -> None:
    p = _ddl_tables(root, "platform_db")
    if not p:
        res.skip("platform_db ddl 为空（DB-006 未评估）")
        return
    bad = 0
    for name, body in p.items():
        if name in TENANT_EXEMPT:
            continue
        if not re.search(r"^\s*tenant_id\b", body, re.M):
            res.fail(f"[DB-006] 业务表缺 tenant_id（非 sys_tenant/sys_user）: {name}")
            bad += 1
    if bad == 0:
        print("  [OK] DB-006: platform_db 表均含 tenant_id（sys_tenant/sys_user 例外）")


def check_python_create_all(root: str, res: Result) -> None:
    files = walk(root, ["python-ai/src", "python-ai/apps"], {".py"})
    if not files:
        res.skip("python-ai 不存在（PY-010 未评估）")
        return
    bad = 0
    for f in files:
        body = strip_comments(read_text(f))
        if "create_all(" not in body:
            continue
        # 仅当文件有测试环境守卫（environment != "test"）时才允许
        if 'environment != "test"' not in read_text(f) and "environment != 'test'" not in read_text(f):
            res.fail(f"[PY-010] create_all 无测试环境守卫: {rel(root, f)}")
            bad += 1
    if bad == 0:
        print("  [OK] PY-010: create_all 调用均带测试环境守卫")


def main() -> int:
    root = parse_root()
    res = Result(NAME)
    check_cross_db_tables(root, res)
    check_cross_db_qualified(root, res)
    check_tenant_id(root, res)
    check_python_create_all(root, res)
    return res.report()


if __name__ == "__main__":
    sys.exit(main())