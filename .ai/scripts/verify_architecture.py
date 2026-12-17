"""架构边界检查（Architecture Boundary）。

覆盖规则（`.ai/rules/01-architecture.md` / `03-python.md` / `04-frontend.md`）：
  AI-RULE-ARCH-006  React 不得直接访问 Python 内部 API（/internal/v1）
  AI-RULE-ARCH-011  Domain 不得依赖 Framework / Infrastructure（Python domain 层）
  AI-RULE-ARCH-013  Agent 与 Workflow 不得形成双向模块依赖
  AI-RULE-PY-007    不得直接连接 platform_db（配置/注释/代码扫描；静态侧）
  AI-RULE-PY-012    RAG 核心流程不得绑定 LangGraph 节点类型
  AI-RULE-FE-005    不得将 Bearer Token 或 Provider Key 存入 localStorage

用法：
    python .ai/scripts/verify_architecture.py [--root <dir>]

退出码：0 无 FAIL；1 有 FAIL。
⚠️ 本检查器是静态文本/AST 扫描，不等于运行期证明。
"""
from __future__ import annotations

import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from _common import (  # noqa: E402
    Result, parse_python_imports, parse_root, read_text, rel, strip_comments, walk,
)

NAME = "verify_architecture"
FE_EXTS = {".ts", ".tsx", ".js", ".jsx"}
PY_EXTS = {".py"}
FRAMEWORK_MODULES = {"fastapi", "sqlalchemy", "pydantic", "starlette", "flask", "django"}


def check_frontend_internal_api(root: str, res: Result) -> None:
    files = walk(root, ["frontend/src"], FE_EXTS)
    if not files:
        res.skip("frontend/src 不存在（ARCH-006 未评估）")
        return
    hits = 0
    for f in files:
        body = strip_comments(read_text(f))
        for i, ln in enumerate(body.splitlines(), 1):
            if "/internal/v1" in ln and ("fetch(" in ln or "axios" in ln or "http" in ln or "url" in ln.lower() or "`" in ln):
                res.fail(f"[ARCH-006] React 直接访问 Python 内部 API: {rel(root, f)}:{i}")
                hits += 1
    if hits == 0:
        print("  [OK] ARCH-006: frontend/src 无 /internal/v1 调用")


def check_python_domain_framework(root: str, res: Result) -> None:
    files = walk(root, ["python-ai/src"], PY_EXTS)
    if not files:
        res.skip("python-ai/src 不存在（ARCH-011 未评估）")
        return
    bad = 0
    domain_files = [f for f in files if "/domain/" in f.replace("\\", "/")]
    if not domain_files:
        res.skip("未发现 domain/ 目录（ARCH-011 暂无可评估对象）")
        return
    for f in domain_files:
        mods = parse_python_imports(f)
        hit = sorted(mods & FRAMEWORK_MODULES)
        if hit:
            res.fail(f"[ARCH-011] domain 依赖框架模块 {hit}: {rel(root, f)}")
            bad += 1
    if bad == 0:
        print("  [OK] ARCH-011: python domain 层无框架依赖")


def check_agent_workflow_bidirectional(root: str, res: Result) -> None:
    files = walk(root, ["python-ai/src"], PY_EXTS)
    if not files:
        res.skip("python-ai/src 不存在（ARCH-013 未评估）")
        return
    edge_aw = False
    edge_wa = False
    for f in files:
        p = f.replace("\\", "/")
        if "/modules/agent/" in p:
            mods = parse_python_imports(f)
            if "langgraph" in mods:
                res.fail(f"[PY-012] RAG/Agent 模块直接依赖 langgraph 节点类型: {rel(root, f)}")
            for m in read_text(f).splitlines():
                if "modules.workflow" in m:
                    edge_aw = True
        if "/modules/workflow/" in p:
            for m in read_text(f).splitlines():
                if "modules.agent" in m:
                    edge_wa = True
    if edge_aw and edge_wa:
        res.fail("[ARCH-013] Agent 与 Workflow 存在双向依赖")
    else:
        print("  [OK] ARCH-013: agent/workflow 无双向依赖")


def check_rag_langgraph(root: str, res: Result) -> None:
    files = walk(root, ["python-ai/src/ai_platform/modules/rag"], PY_EXTS)
    if not files:
        res.skip("modules/rag 不存在（PY-012 未评估）")
        return
    bad = 0
    for f in files:
        body = strip_comments(read_text(f))
        if re.search(r"^\s*(from|import)\s+langgraph", body, re.M):
            res.fail(f"[PY-012] RAG 核心流程绑定 LangGraph: {rel(root, f)}")
            bad += 1
    if bad == 0:
        print("  [OK] PY-012: RAG 模块无 langgraph 依赖")


def _code_strings_without_docstrings(path: str) -> list[tuple[int, str]]:
    """返回 (行号, 字符串字面量值) —— 排除 docstring（模块/类/函数级表达式语句）。

    这样注释、docstring 中提及 `platform_db` 不会误报；
    只有真正的配置/连接串/表达式字符串才算违规。
    """
    import ast
    try:
        tree = ast.parse(read_text(path))
    except SyntaxError:
        return []
    docstrings: set[tuple[int, int]] = set()
    for node in ast.walk(tree):
        if isinstance(node, (ast.Module, ast.ClassDef, ast.FunctionDef, ast.AsyncFunctionDef)):
            body = getattr(node, "body", None) or []
            if body and isinstance(body[0], ast.Expr) and isinstance(body[0].value, ast.Constant) \
                    and isinstance(body[0].value.value, str):
                docstrings.add((body[0].lineno, body[0].col_offset))
    out: list[tuple[int, str]] = []
    for node in ast.walk(tree):
        if isinstance(node, ast.Constant) and isinstance(node.value, str):
            if (node.lineno, node.col_offset) in docstrings:
                continue
            if "platform_db" in node.value:
                out.append((node.lineno, node.value))
    return out


def _looks_like_dsn(value: str) -> bool:
    """连接串/配置特征：含 :// 或 dbname=/database= 或 url 形式。

    错误消息文案（如「Python 无权访问 platform_db」）不满足该特征，不误报。
    """
    low = value.lower()
    return ("://" in low) or ("dbname=" in low) or ("database=" in low) or ("host=" in low)


def check_python_platform_db(root: str, res: Result) -> None:
    files = walk(root, ["python-ai/src", "python-ai/apps", "python-ai/migrations"], PY_EXTS)
    if not files:
        res.skip("python-ai 不存在（PY-007 未评估）")
        return
    bad = 0
    for f in files:
        for lineno, value in _code_strings_without_docstrings(f):
            if not _looks_like_dsn(value):
                continue
            res.fail(f"[PY-007] Python 配置/连接串指向 platform_db: {rel(root, f)}:{lineno} -> {value[:60]}")
            bad += 1
    if bad == 0:
        print("  [OK] PY-007: Python 无指向 platform_db 的连接串/配置（注释/docstring/错误文案不计）")


def check_frontend_storage(root: str, res: Result) -> None:
    files = walk(root, ["frontend/src"], FE_EXTS)
    if not files:
        res.skip("frontend/src 不存在（FE-005 未评估）")
        return
    bad = 0
    for f in files:
        body = strip_comments(read_text(f))
        for i, ln in enumerate(body.splitlines(), 1):
            if re.search(r"(localStorage|sessionStorage)\s*\.\s*(setItem|getItem)", ln):
                res.fail(f"[FE-005] 前端使用 localStorage/sessionStorage: {rel(root, f)}:{i}")
                bad += 1
    if bad == 0:
        print("  [OK] FE-005: frontend/src 无 localStorage/sessionStorage 存储调用")


def main() -> int:
    root = parse_root()
    res = Result(NAME)
    check_frontend_internal_api(root, res)
    check_frontend_storage(root, res)
    check_python_domain_framework(root, res)
    check_agent_workflow_bidirectional(root, res)
    check_rag_langgraph(root, res)
    check_python_platform_db(root, res)
    return res.report()


if __name__ == "__main__":
    sys.exit(main())