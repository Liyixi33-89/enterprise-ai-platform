#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""从契约真源生成前端 TypeScript 类型与 Schema 向量（F0.1）。

真源（禁止手工修改生成物）：
  - contracts/errors/error-catalog.yaml            → ERROR_CODES / ErrorCode / 错误元数据
  - contracts/state/*.schema.json                  → RUN_STATUS / EXECUTION_STATUS / TASK_STATUS
  - contracts/security/*.schema.json 等 JSON Schema → TS 类型
  - contracts/compatibility/fixtures/**/cases.yaml → schema-vectors.json（共享正负向量）

用法：
  python scripts/contracts/generate_frontend_types.py            # 生成/更新
  python scripts/contracts/generate_frontend_types.py --check     # 仅比对，漂移则退出 1（CI/verify 门禁）
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CONTRACTS = ROOT / "contracts"
OUT_DIR = ROOT / "frontend" / "src" / "api" / "generated"

try:
    import yaml
except ImportError:  # pragma: no cover
    print("FAIL: 需要 pyyaml（pip install pyyaml）", file=sys.stderr)
    raise SystemExit(2)

HEADER = """// ⚠️ 生成物，禁止手工修改。
// 真源：contracts/（error-catalog.yaml + contracts/**/*.schema.json）
// 生成：python scripts/contracts/generate_frontend_types.py
// 校验：python scripts/contracts/generate_frontend_types.py --check
"""

STATE_SCHEMAS = {
    "run-state": ("RunState", "RUN_STATUS"),
    "execution-state": ("ExecutionState", "EXECUTION_STATUS"),
    "task-state": ("TaskState", "TASK_STATUS"),
}


# --------------------------------------------------------------------------- TS


def _ts_type(schema: dict, defs: dict, indent: int) -> str:
    """把 JSON Schema 子集转成 TS 类型（只做结构映射，约束仍由运行时校验器兜底）。"""
    if "$ref" in schema:
        ref = str(schema["$ref"])
        if ref.startswith("#/$defs/"):
            return ref.split("/")[-1]
        if ref.startswith("#/properties/"):
            return "unknown"
        return "unknown"
    if "const" in schema:
        return json.dumps(schema["const"], ensure_ascii=False)
    if "enum" in schema:
        return " | ".join(json.dumps(v, ensure_ascii=False) for v in schema["enum"])
    if "oneOf" in schema or "anyOf" in schema:
        branches = schema.get("oneOf") or schema.get("anyOf")
        parts = [_ts_type(b, defs, indent) for b in branches]
        # 去重保持顺序
        seen: list[str] = []
        for p in parts:
            if p not in seen:
                seen.append(p)
        return " | ".join(seen)
    t = schema.get("type")
    if isinstance(t, list):
        parts = [_ts_type({**schema, "type": x}, defs, indent) for x in t]
        return " | ".join(dict.fromkeys(parts))
    if t == "string":
        return "string"
    if t in ("integer", "number"):
        return "number"
    if t == "boolean":
        return "boolean"
    if t == "null":
        return "null"
    if t == "array":
        items = schema.get("items")
        inner = _ts_type(items, defs, indent) if isinstance(items, dict) else "unknown"
        if "|" in inner and not inner.startswith("{"):
            inner = f"({inner})"
        return f"readonly {inner}[]"
    if t == "object" or "properties" in schema:
        props = schema.get("properties")
        if not props:
            return "Readonly<Record<string, unknown>>"
        required = set(schema.get("required") or [])
        pad = " " * (indent + 2)
        lines = ["{"]
        for name, sub in props.items():
            optional = "" if name in required else "?"
            lines.append(f"{pad}readonly {name}{optional}: {_ts_type(sub, defs, indent + 2)};")
        lines.append(" " * indent + "}")
        return "\n".join(lines)
    return "unknown"


def _emit_interface(name: str, schema: dict, defs: dict) -> str:
    body = _ts_type(schema, defs, 0)
    if body.startswith("{"):
        return f"export interface {name} {body}\n"
    # 非对象（别名类型）不能写成 interface
    return f"export type {name} = {body};\n"


def generate_types() -> str:
    chunks: list[str] = [HEADER]

    # ---- 错误码（唯一真源：error-catalog.yaml） ----
    catalog = yaml.safe_load((CONTRACTS / "errors" / "error-catalog.yaml").read_text(encoding="utf-8"))
    errors: dict[str, dict] = catalog["errors"]
    chunks.append(
        "/** 错误码常量（真源：contracts/errors/error-catalog.yaml）。 */\n"
        "export const ERROR_CODES = [\n"
        + "".join(f"  {json.dumps(code)},\n" for code in errors)
        + "] as const;\n\n"
        "export type ErrorCode = (typeof ERROR_CODES)[number];\n\n"
        "export interface ErrorCodeMeta {\n"
        "  readonly httpStatus: number;\n"
        "  readonly retryable: boolean;\n"
        "  readonly message: string;\n"
        "  readonly module: string;\n"
        "}\n\n"
        "export const ERROR_CODE_META: Readonly<Record<ErrorCode, ErrorCodeMeta>> = {\n"
        + "".join(
            f"  {json.dumps(code)}: {{ httpStatus: {meta['httpStatus']}, "
            f"retryable: {'true' if meta.get('retryable') else 'false'}, "
            f"message: {json.dumps(meta.get('message', ''), ensure_ascii=False)}, "
            f"module: {json.dumps(meta.get('module', ''))} }},\n"
            for code, meta in errors.items()
        )
        + "};\n"
    )

    # ---- 状态枚举（唯一真源：contracts/state/*.schema.json） ----
    for file_stem, (type_name, const_name) in STATE_SCHEMAS.items():
        schema = json.loads((CONTRACTS / "state" / f"{file_stem}.schema.json").read_text(encoding="utf-8"))
        values = schema["properties"]["status"]["enum"]
        chunks.append(
            f"\n/** {type_name} 状态枚举（真源：contracts/state/{file_stem}.schema.json）。 */\n"
            f"export const {const_name} = [\n"
            + "".join(f"  {json.dumps(v)},\n" for v in values)
            + f"] as const;\n\n"
            f"export type {type_name.replace('State', 'Status')} = (typeof {const_name})[number];\n"
        )

    # ---- 结构类型（fixtures 涉及的全部 schema，保证消费方类型与契约同源） ----
    pos = yaml.safe_load(
        (CONTRACTS / "compatibility" / "fixtures" / "positive" / "cases.yaml").read_text(encoding="utf-8")
    )
    neg = yaml.safe_load(
        (CONTRACTS / "compatibility" / "fixtures" / "negative" / "cases.yaml").read_text(encoding="utf-8")
    )
    rels = sorted({c["schema"] for c in pos["cases"] + neg["cases"]})
    emitted: set[str] = set()
    for rel in rels:
        path = ROOT / rel
        schema = json.loads(path.read_text(encoding="utf-8"))
        defs = schema.get("$defs") or {}
        base = path.name.replace(".schema.json", "")
        # PascalCase 命名对齐 schema title
        title = schema.get("title") or base
        title = "".join(part if not part else part[0].upper() + part[1:] for part in title.replace("-", "_").split("_"))
        chunks.append(f"\n/** 真源：{rel} */\n")
        for def_name, def_schema in defs.items():
            if def_name in emitted:
                continue  # 同名 $defs 跨文件重复：保留先出现的定义
            emitted.add(def_name)
            chunks.append(_emit_interface(def_name, def_schema, defs))
        if title not in emitted:
            emitted.add(title)
            chunks.append(_emit_interface(title, schema, defs))

    return "".join(chunks)


def generate_vectors() -> str:
    """把共享正负 fixtures 与其目标 schema 打成一个 JSON 供前端契约测试消费。"""
    def load(kind: str) -> list[dict]:
        p = CONTRACTS / "compatibility" / "fixtures" / kind / "cases.yaml"
        return (yaml.safe_load(p.read_text(encoding="utf-8")) or {}).get("cases") or []

    cases = []
    schema_cache: dict[str, dict] = {}
    for kind, items in (("positive", load("positive")), ("negative", load("negative"))):
        for case in items:
            # 只有内联 instance 的用例可向量化；未内联的属「仅登记」，由 Python jsonschema 侧同样跳过
            if case.get("instance") is None:
                continue
            rel = case["schema"]
            if rel not in schema_cache:
                schema_cache[rel] = json.loads((ROOT / rel).read_text(encoding="utf-8"))
            cases.append(
                {
                    "id": case["id"],
                    "kind": kind,
                    "description": case.get("description", ""),
                    "schemaRef": rel,
                    "expectValid": bool(case.get("valid")),
                    "expectError": case.get("expectError"),
                    "instance": case["instance"],
                }
            )
    payload = {"version": "1.0", "schemas": schema_cache, "cases": cases}
    return json.dumps(payload, ensure_ascii=False, indent=2, sort_keys=True) + "\n"


TARGETS = {
    "contracts.ts": generate_types,
    "schema-vectors.json": generate_vectors,
}


def main() -> int:
    check = "--check" in sys.argv
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    drift = False
    for filename, builder in TARGETS.items():
        content = builder()
        target = OUT_DIR / filename
        existing = target.read_text(encoding="utf-8") if target.exists() else None
        if existing != content:
            if check:
                print(f"DRIFT: {target.relative_to(ROOT)} 与契约真源不一致；"
                      f"请运行 python scripts/contracts/generate_frontend_types.py")
                drift = True
            else:
                target.write_text(content, encoding="utf-8", newline="\n")
                print(f"written: {target.relative_to(ROOT)}")
    if check:
        if drift:
            return 1
        print("OK: 前端生成类型与契约真源一致")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())