"""契约一致性检查（Contract Consistency）。

覆盖规则（`.ai/rules/06-api-contracts.md`）：
  AI-RULE-API-001  Java Public API 与 Python Internal API 必须明确分离
                   （servers 前缀 + public 路径不得含 /internal/）
  AI-RULE-API-003  请求/响应结构必须与正式 Schema 一致
                   （CONTRACT-001 引用的 contracts/ 文件必须存在）
  AI-RULE-API-011  API 错误响应必须遵守统一错误契约
                   （error-catalog.yaml 与 errors/modules/*.yaml 双向覆盖）
  AI-RULE-DATA-*   授权判定 reasonCode 词表 ↔ SC-004 enum 一致（DEC-API-008）

用法：
    python .ai/scripts/verify_contracts.py [--root <dir>]

退出码：0 无 FAIL；1 有 FAIL。
⚠️ 本检查器与 scripts/contracts/validate_contracts.py 互补：后者做 Schema 语义与
   fixtures，本脚本做跨文件「一致性 + 边界」断言。两者均不等于接口已实现。
"""
from __future__ import annotations

import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from _common import Result, parse_root, read_text  # noqa: E402

try:
    import yaml
    HAS_YAML = True
except ImportError:  # pragma: no cover
    HAS_YAML = False

NAME = "verify_contracts"
OPENAPI_FILES = {
    "java_public": "contracts/openapi/java-platform/public-v1.yaml",
    "java_internal": "contracts/openapi/java-platform/internal-v1.yaml",
    "python_internal": "contracts/openapi/python-ai-engine/internal-v1.yaml",
}


def _load_yaml(root: str, rel_path: str):
    p = os.path.join(root, rel_path)
    if not os.path.isfile(p):
        return None
    try:
        return yaml.safe_load(read_text(p))
    except yaml.YAMLError:
        return None


def check_openapi_boundaries(root: str, res: Result) -> None:
    loaded = {}
    for key, rel_path in OPENAPI_FILES.items():
        d = _load_yaml(root, rel_path)
        if d is None:
            res.fail(f"[API-001] 缺少或无法解析 OpenAPI: {rel_path}")
            continue
        loaded[key] = d
        srv = ((d.get("servers") or [{}])[0]).get("url", "")
        paths = d.get("paths") or {}
        if not srv:
            res.fail(f"[API-001] {rel_path} 缺少 servers.url")
        if key == "java_public":
            if not srv.startswith("/api/"):
                res.fail(f"[API-001] Java 公网 API servers.url 应为 /api/...，实际={srv}")
            for p in paths:
                if "/internal/" in p:
                    res.fail(f"[API-001] Java 公网 API 出现内部路径: {p}")
        else:
            if not srv.startswith("/internal/"):
                res.fail(f"[API-001] 内部 API servers.url 应为 /internal/...，实际={srv}")
    if "java_public" in loaded and "python_internal" in loaded:
        # 比较「完整路径」= servers.url + path（前缀不同则实际不重合；
        # 例：/api/v1/retrievals/{id} 与 /internal/v1/retrievals/{id} 是两个不同端点）
        def _full(d: dict) -> set[str]:
            srv = ((d.get("servers") or [{}])[0]).get("url", "").rstrip("/")
            return {srv + p for p in (d.get("paths") or {})}

        overlap = sorted(_full(loaded["java_public"]) & _full(loaded["python_internal"]))
        if overlap:
            res.fail(f"[API-001] Java 公网与 Python 内部路径重合: {overlap}")
    if not res.fails:
        print("  [OK] API-001: OpenAPI 服务前缀与路径边界分离")


def check_error_catalog_modules(root: str, res: Result) -> None:
    cat = _load_yaml(root, "contracts/errors/error-catalog.yaml")
    if cat is None:
        res.fail("[API-011] 缺少 contracts/errors/error-catalog.yaml")
        return
    modules = set((cat.get("modules") or {}).keys())
    errors = cat.get("errors") or {}
    bad_module = sorted({v.get("module") for v in errors.values() if v.get("module") not in modules})
    if bad_module:
        res.fail(f"[API-011] error-catalog 存在未在 modules 注册的 module: {bad_module}")

    # 模块视图与 catalog 双向覆盖
    mod_dir = os.path.join(root, "contracts", "errors", "modules")
    if not os.path.isdir(mod_dir):
        res.fail("[API-011] 缺少 contracts/errors/modules/ 目录")
        return
    view_modules = set()
    for fn in sorted(os.listdir(mod_dir)):
        if not fn.endswith((".yaml", ".yml")):
            continue
        v = _load_yaml(root, f"contracts/errors/modules/{fn}")
        if not isinstance(v, dict):
            res.fail(f"[API-011] 模块视图无法解析: {fn}")
            continue
        m = v.get("module")
        view_modules.add(m)
        for entry in (v.get("codes") or []):
            code = (entry or {}).get("code")
            if code and code not in errors:
                res.fail(f"[API-011] 视图 {fn} 引用未注册错误码: {code}")
    missing = sorted(modules - view_modules)
    if missing:
        res.fail(f"[API-011] 以下 catalog module 无对应模块视图: {missing}")
    if not res.fails:
        print(f"  [OK] API-011: error-catalog {len(errors)} 码 / {len(modules)} modules / {len(view_modules)} 视图 对齐")


def check_reason_codes_alignment(root: str, res: Result) -> None:
    rc = _load_yaml(root, "contracts/security/auth-reason-codes.yaml")
    schema_p = os.path.join(root, "contracts/security/authorization-check-response.schema.json")
    if rc is None or not os.path.isfile(schema_p):
        res.skip("auth-reason-codes.yaml 或 SC-004 不存在（reasonCode 对齐未评估）")
        return
    import json
    try:
        sc = json.loads(read_text(schema_p))
    except json.JSONDecodeError:
        res.fail("[DATA] authorization-check-response.schema.json 无法解析")
        return
    vocab = {e.get("code") for e in (rc.get("reasonCodes") or []) if isinstance(e, dict)}
    enum = ((sc.get("properties") or {}).get("reasonCode") or {}).get("enum") or []
    enum_set = set(enum)
    if vocab != enum_set:
        res.fail(f"[DATA] reasonCode 词表与 SC-004 enum 不一致: 缺={sorted(vocab - enum_set)} 多={sorted(enum_set - vocab)}")
    else:
        print(f"  [OK] reasonCode: SC-016 {len(vocab)} 词 ↔ SC-004 enum 一致")


def check_contract_001_references(root: str, res: Result) -> None:
    p = os.path.join(root, "docs/07-接口与事件契约/CONTRACT-001-契约产物清单与目录映射.md")
    if not os.path.isfile(p):
        res.skip("CONTRACT-001 不存在（引用存在性未评估）")
        return
    import re
    text = read_text(p)
    refs = set(re.findall(r"`(contracts/[^`\s]+)`", text))
    missing = [r for r in sorted(refs) if "*" not in r and "{" not in r
               and not os.path.exists(os.path.join(root, r))]
    if missing:
        res.fail(f"[API-003] CONTRACT-001 引用的契约文件不存在: {missing[:8]}")
    else:
        print(f"  [OK] API-003: CONTRACT-001 引用 {len(refs)} 个 contracts/ 文件均存在")


def main() -> int:
    root = parse_root()
    res = Result(NAME)
    if not HAS_YAML:
        res.fail("[ENV] PyYAML 未安装，无法校验 YAML 契约（不得静默通过）")
        return res.report()
    check_openapi_boundaries(root, res)
    check_error_catalog_modules(root, res)
    check_reason_codes_alignment(root, res)
    check_contract_001_references(root, res)
    return res.report()


if __name__ == "__main__":
    sys.exit(main())