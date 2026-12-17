"""依赖方向与依赖清单检查（Dependency Boundaries）。

覆盖规则（`.ai/rules/01-architecture.md` / `03-python.md` / `02-java.md`）：
  AI-RULE-PY-001   Python 必须采用 api/application/domain/infrastructure 分层（方向检查）
  AI-RULE-PY-003   跨模块使用公开 Port / Protocol / 公开 Application API（禁止跨层反向依赖）
  AI-RULE-PY-004   模型调用统一经过 Model Gateway（业务模块不得直接 import httpx / Provider SDK）
  AI-RULE-PY-005   Provider SDK 只能存在于对应 Adapter
  AI-RULE-ARCH-003/ JAVA-007  Java 不得引入模型 SDK / Spring AI / LangChain4j（Java 工程出现后才评估）
  AI-RULE-ARCH-015 新增基础设施依赖必须经过任务授权（依赖声明变更需人工确认）

用法：
    python .ai/scripts/verify_dependencies.py [--root <dir>]

退出码：0 无 FAIL；1 有 FAIL。
⚠️ 本检查器是 AST/Import 层面的静态检查，不替代 Import Linter 的完整契约。
  Import Linter 未加装（`python-ai/pyproject.toml` 无 importlinter 配置）。
"""
from __future__ import annotations

import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from _common import (  # noqa: E402
    Result, parse_python_imports, parse_root, read_text, rel, strip_comments, walk,
)

NAME = "verify_dependencies"

# Provider SDK 根模块（PY-004 / PY-005）
PROVIDER_SDKS = {
    "openai", "anthropic", "cohere", "google", "vertexai", "boto3", "mistralai", "groq", "ollama",
}
# 允许直接使用 Provider SDK 的目录（Adapter / infrastructure）
ADAPTER_HINT = ("/adapters/", "/adapter/", "/infrastructure/", "/integrations/", "/providers/")

# Python 分层：包前缀 -> 允许依赖的其他包前缀（除此之外视为反向依赖）
# 当前仓库实际结构：core / infrastructure / modules / apps
LAYER_RULES = [
    ("/core/", ("/core/",)),
    ("/infrastructure/", ("/core/", "/infrastructure/")),
    ("/modules/", ("/core/", "/modules/")),
]


def _pkg_path(p: str) -> str:
    return p.replace("\\", "/")


def check_python_layering(root: str, res: Result) -> None:
    files = walk(root, ["python-ai/src", "python-ai/apps"], {".py"})
    if not files:
        res.skip("python-ai 不存在（PY-001 未评估）")
        return
    bad = 0
    for f in files:
        p = _pkg_path(f)
        mods = parse_python_imports(f)
        ap_mods = [m for m in mods if m == "ai_platform"]
        # 取 ai_platform.* 完整模块名做层级判断
        txt = read_text(f)
        imported = set(re.findall(r"^(?:from|import)\s+(ai_platform(?:\.[\w\.]+)?)", txt, re.M))
        for imp in imported:
            target = imp.replace(".", "/")
            # 目标属于哪一层
            target_layer = None
            for layer, _ in LAYER_RULES:
                if layer in ("/" + target + "/"):
                    target_layer = layer
                    break
            if target_layer is None:
                continue
            # 源文件属于哪一层
            src_layer = None
            for layer, _ in LAYER_RULES:
                if layer in p:
                    src_layer = layer
                    break
            if src_layer is None:
                continue
            allowed = dict(LAYER_RULES)[src_layer]
            if target_layer not in allowed:
                res.fail(f"[PY-001] 反向依赖: {rel(root, f)} ({src_layer.strip('/')}) -> {imp} ({target_layer.strip('/')})")
                bad += 1
    if bad == 0:
        print("  [OK] PY-001: Python 分层依赖方向合法（core ← infrastructure ← modules；apps 为装配根）")
    # domain 层是否依赖框架（PY-002）
    domain_files = [f for f in files if "/domain/" in _pkg_path(f)]
    if not domain_files:
        res.skip("未发现 domain/ 目录（PY-002 domain 依赖框架未评估）")
    else:
        fw = {"fastapi", "sqlalchemy", "pydantic", "starlette"}
        for f in domain_files:
            hit = sorted(parse_python_imports(f) & fw)
            if hit:
                res.fail(f"[PY-002] domain 依赖框架 {hit}: {rel(root, f)}")


def check_provider_sdk_location(root: str, res: Result) -> None:
    files = walk(root, ["python-ai/src", "python-ai/apps"], {".py"})
    if not files:
        res.skip("python-ai 不存在（PY-004/005 未评估）")
        return
    bad = 0
    for f in files:
        p = _pkg_path(f)
        mods = parse_python_imports(f) & PROVIDER_SDKS
        if not mods:
            continue
        if any(h in p for h in ADAPTER_HINT):
            continue
        res.fail(f"[PY-005] Provider SDK 出现在非 Adapter/infrastructure: {rel(root, f)} -> {sorted(mods)}")
        bad += 1
    if bad == 0:
        print("  [OK] PY-004/005: 业务模块无 Provider SDK 直接依赖")

    # PY-004：业务模块不得直接 import httpx（应走 Model Gateway）
    biz_subs = ["python-ai/src/ai_platform/modules/agent", "python-ai/src/ai_platform/modules/rag",
                "python-ai/src/ai_platform/modules/workflow", "python-ai/src/ai_platform/modules/tool"]
    b2 = 0
    for f in walk(root, biz_subs, {".py"}):
        if "httpx" in parse_python_imports(f):
            res.fail(f"[PY-004] 业务模块直接使用 httpx（应经 Model Gateway）: {rel(root, f)}")
            b2 += 1
    if b2 == 0:
        print("  [OK] PY-004: agent/rag/workflow/tool 无 httpx 直连")


def _java_build_files(root: str) -> list[str]:
    """返回 Java 工程的 pom.xml / build.gradle(.kts)；不存在则返回空列表。

    ⚠️ walk() 按**扩展名**过滤，不能传 "pom.xml"（会被当成扩展名而永不命中）。
    """
    out: list[str] = []
    for sub in ("backend-java", "backend", "java"):
        base = os.path.join(root, sub)
        if not os.path.isdir(base):
            continue
        for dp, dn, fn in os.walk(base):
            dn[:] = [d for d in dn if d not in {"target", "build", ".gradle", "node_modules"}]
            for f in fn:
                if f == "pom.xml" or f in ("build.gradle", "build.gradle.kts"):
                    out.append(os.path.join(dp, f))
    return out


def check_java_forbidden_deps(root: str, res: Result) -> None:
    """Java 工程存在时才评估；不存在 → NOT_APPLICABLE（不得谎称已通过）。"""
    build_files = _java_build_files(root)
    if not build_files:
        res.skip("Java 工程尚不存在（ARCH-003 / JAVA-007 未评估）")
        return
    forbidden = re.compile(r"(spring-ai|langchain4j|openai-java|anthropic|cohere|vertex)", re.I)
    hits = 0
    for f in build_files:
        s = read_text(f)
        for i, ln in enumerate(s.splitlines(), 1):
            if forbidden.search(ln) and ("dependency" in ln.lower() or "implementation" in ln.lower()
                                          or "spring-ai" in ln or "langchain4j" in ln):
                res.fail(f"[ARCH-003/JAVA-007] Java 依赖禁止的模型/推理 SDK: {rel(root, f)}:{i} -> {ln.strip()[:80]}")
                hits += 1
    if hits == 0:
        print(f"  [OK] ARCH-003/JAVA-007: Java 构建文件 {len(build_files)} 个，无模型/推理 SDK 依赖")


def check_java_engine_db_reference(root: str, res: Result) -> None:
    """JAVA-004 静态侧：Java 源码/配置不得出现指向 ai_engine_db 的连接串/配置。"""
    java_files = walk(root, ["backend-java"], {".java", ".yml", ".yaml", ".properties"})
    if not java_files:
        res.skip("Java 工程不存在（JAVA-004 静态侧未评估）")
        return
    bad = 0
    for f in java_files:
        body = strip_comments(read_text(f))
        for i, ln in enumerate(body.splitlines(), 1):
            low = ln.lower()
            if "ai_engine_db" in low and ("://" in low or "jdbc" in low or "datasource" in low
                                          or "url" in low or "username" in low):
                res.fail(f"[JAVA-004] Java 配置/源码指向 ai_engine_db: {rel(root, f)}:{i}")
                bad += 1
    if bad == 0:
        print("  [OK] JAVA-004: Java 源码/配置无 ai_engine_db 连接串")


def main() -> int:
    root = parse_root()
    res = Result(NAME)
    check_python_layering(root, res)
    check_provider_sdk_location(root, res)
    check_java_forbidden_deps(root, res)
    check_java_engine_db_reference(root, res)
    return res.report()


if __name__ == "__main__":
    sys.exit(main())