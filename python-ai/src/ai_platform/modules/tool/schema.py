"""Tool 入参 JSON Schema 校验（M5.1；DB-006 §9.3 / CONTRACT-005）。

原则（DB-006 §9.3）：
- 运行时必须校验实际输入（不能因为 LLM 输出了合法 JSON 就认为参数具有执行权限）；
- 支持 JSON Schema 子集：type / properties / required / additionalProperties /
  enum / minimum / maximum / minLength / maxLength / items / minItems / maxItems；
- 不支持的 schema 关键字直接拒绝（fail-closed：宁可拒绝执行也不放过未校验字段）；
- 失败 → 422 ``TOOL_SCHEMA_INVALID``。

⚠️ 只依赖 core（分层契约）；不 eval、不解析任意表达式。
"""

from __future__ import annotations

from typing import Any

from ai_platform.core.errors import ValidationError

ALLOWED_KEYWORDS = frozenset({
    "type", "properties", "required", "additionalProperties", "enum",
    "minimum", "maximum", "minLength", "maxLength", "items", "minItems", "maxItems",
    "description", "title", "default", "pattern",
})
_ALLOWED_TYPES = frozenset({"string", "integer", "number", "boolean", "object", "array", "null"})
_MAX_DEPTH = 8


def _invalid(message: str) -> ValidationError:
    return ValidationError("TOOL_SCHEMA_INVALID", message)


def validate_args(schema: dict[str, Any], args: Any) -> None:
    """校验 Tool 入参。schema 顶层必须是 object。"""
    if not isinstance(schema, dict):
        raise _invalid("tool input schema must be an object")
    if schema.get("type") not in (None, "object"):
        raise _invalid("tool input schema type must be object")
    if not isinstance(args, dict):
        raise _invalid("tool arguments must be an object")
    _validate_node(schema, args, path="$", depth=0)


def _validate_node(schema: dict[str, Any], value: Any, *, path: str, depth: int) -> None:
    if depth > _MAX_DEPTH:
        raise _invalid(f"{path}: schema nesting too deep")
    for keyword in schema:
        if keyword not in ALLOWED_KEYWORDS:
            raise _invalid(f"{path}: unsupported schema keyword {keyword}")

    expected_type = schema.get("type")
    if expected_type is not None:
        if isinstance(expected_type, list):
            if not any(_matches(value, t) for t in expected_type):
                raise _invalid(f"{path}: type mismatch")
        elif expected_type not in _ALLOWED_TYPES:
            raise _invalid(f"{path}: unsupported type {expected_type}")
        elif not _matches(value, expected_type):
            raise _invalid(f"{path}: type mismatch, expected {expected_type}")

    if "enum" in schema:
        enum_values = schema["enum"]
        if not isinstance(enum_values, list):
            raise _invalid(f"{path}: enum must be a list")
        if value not in enum_values:
            raise _invalid(f"{path}: value is not in enum")

    if isinstance(value, str):
        if "minLength" in schema and len(value) < int(schema["minLength"]):
            raise _invalid(f"{path}: shorter than minLength")
        if "maxLength" in schema and len(value) > int(schema["maxLength"]):
            raise _invalid(f"{path}: longer than maxLength")
        if "pattern" in schema:
            import re

            try:
                if re.fullmatch(str(schema["pattern"]), value) is None:
                    raise _invalid(f"{path}: does not match pattern")
            except re.error as exc:
                raise _invalid(f"{path}: invalid pattern") from exc

    if isinstance(value, (int, float)) and not isinstance(value, bool):
        if "minimum" in schema and value < schema["minimum"]:
            raise _invalid(f"{path}: below minimum")
        if "maximum" in schema and value > schema["maximum"]:
            raise _invalid(f"{path}: above maximum")

    if isinstance(value, dict):
        properties = schema.get("properties")
        if properties is not None and not isinstance(properties, dict):
            raise _invalid(f"{path}: properties must be an object")
        props: dict[str, Any] = properties or {}
        required = schema.get("required")
        if required is not None:
            if not isinstance(required, list) or any(not isinstance(r, str) for r in required):
                raise _invalid(f"{path}: required must be a list of strings")
            missing = [r for r in required if r not in value]
            if missing:
                raise _invalid(f"{path}: missing required fields {missing}")
        additional = schema.get("additionalProperties", True)
        if additional is False:
            extra = [k for k in value if k not in props]
            if extra:
                raise _invalid(f"{path}: unexpected fields {extra}")
        elif isinstance(additional, dict):
            for key, item in value.items():
                if key not in props:
                    _validate_node(additional, item, path=f"{path}.{key}", depth=depth + 1)
        for key, item in value.items():
            prop_schema = props.get(key)
            if isinstance(prop_schema, dict):
                _validate_node(prop_schema, item, path=f"{path}.{key}", depth=depth + 1)

    if isinstance(value, list):
        if "minItems" in schema and len(value) < int(schema["minItems"]):
            raise _invalid(f"{path}: fewer than minItems")
        if "maxItems" in schema and len(value) > int(schema["maxItems"]):
            raise _invalid(f"{path}: more than maxItems")
        items = schema.get("items")
        if isinstance(items, dict):
            for index, item in enumerate(value):
                _validate_node(items, item, path=f"{path}[{index}]", depth=depth + 1)


def _matches(value: Any, expected: str) -> bool:
    if expected == "string":
        return isinstance(value, str)
    if expected == "integer":
        return isinstance(value, int) and not isinstance(value, bool)
    if expected == "number":
        return isinstance(value, (int, float)) and not isinstance(value, bool)
    if expected == "boolean":
        return isinstance(value, bool)
    if expected == "object":
        return isinstance(value, dict)
    if expected == "array":
        return isinstance(value, list)
    if expected == "null":
        return value is None
    return False


__all__ = ["ALLOWED_KEYWORDS", "validate_args"]