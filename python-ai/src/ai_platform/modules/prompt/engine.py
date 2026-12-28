"""Prompt 渲染引擎（CHAT_MESSAGES_JSON；DB-004 §5/§6/§12；M3.2）。

与 Java `PromptTemplateValidator` 同构（管理侧校验、执行侧复核，双端一致）：
- template 顶层对象：`{schemaVersion, messages:[{role, content}]}`；
- role ∈ system/developer/user/assistant；消息数 ≤64；单条 content ≤20000；
- 占位符 `{{var}}`：必须先声明于 variables JSON Schema（properties），否则 422；
- 变量值必须满足 Schema（type/minLength/maxLength/enum/required/additionalProperties/default）；
- 渲染是纯字符串替换，**不 eval 任何表达式**（DB-004 §6.3）；
- Token 预算：估算渲染后 tokens + 输出预留 + 安全余量；超预算时按策略裁剪历史/证据，
  且**不得删除 system 消息**，不得截断 tool 调用配对；无法满足 → 422 MODEL_CONTEXT_EXCEEDED；
- 输出含 renderedHash（sha256 of 渲染结果）供 Trace/授权 debug 使用；不记录变量值到日志。

⚠️ 本模块只依赖 core（分层契约：不 import infrastructure）。
"""

from __future__ import annotations

import hashlib
import json
import re
from dataclasses import dataclass, field
from typing import Any

from ai_platform.core.errors import PlatformError, ValidationError

ALLOWED_ROLES = frozenset({"system", "developer", "user", "assistant"})
MAX_MESSAGES = 64
MAX_CONTENT_LENGTH = 20000
DEFAULT_OUTPUT_RESERVE = 512
DEFAULT_SAFETY_MARGIN = 128

_VAR_PATTERN = re.compile(r"\{\{\s*([a-zA-Z_][a-zA-Z0-9_]*)\s*\}\}")
_ALLOWED_VAR_TYPES = frozenset({"string", "integer", "number", "boolean", "object", "array"})


def _invalid(message: str) -> PlatformError:
    return PlatformError("COMMON_SCHEMA_INVALID", message, status_code=422)


def extract_variables(text: str) -> tuple[str, ...]:
    return tuple(dict.fromkeys(_VAR_PATTERN.findall(text or "")))


def canonical_json(value: Any) -> str:
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False)


def definition_hash(template_format: str, template_json: str, variables_json: str) -> str:
    """与 Java PromptService.definitionHash 同构：sha256(format|template|variables)。"""
    raw = f"{template_format}|{template_json}|{variables_json}".encode()
    return hashlib.sha256(raw).hexdigest()


def estimate_tokens(text: str) -> int:
    """保守 Token 估算（无 tokenizer 依赖）：非 ASCII 1 字符≈1 token，ASCII 4 字符≈1 token。"""
    if not text:
        return 0
    non_ascii = sum(1 for ch in text if ord(ch) > 127)
    ascii_chars = len(text) - non_ascii
    return non_ascii + (ascii_chars + 3) // 4


def parse_template(template_json: str) -> list[dict[str, str]]:
    """解析并校验 CHAT_MESSAGES_JSON 模板，返回 messages 列表。"""
    if not template_json or not template_json.strip():
        raise _invalid("template is required.")
    try:
        data = json.loads(template_json)
    except json.JSONDecodeError as exc:
        raise _invalid("template is not valid JSON.") from exc
    if not isinstance(data, dict):
        raise _invalid("template must be a JSON object.")
    schema_version = data.get("schemaVersion")
    if not isinstance(schema_version, int) or isinstance(schema_version, bool) \
            or schema_version < 1:
        raise _invalid("template.schemaVersion must be a positive integer.")
    messages = data.get("messages")
    if not isinstance(messages, list) or not messages:
        raise _invalid("template.messages must be a non-empty array.")
    if len(messages) > MAX_MESSAGES:
        raise _invalid(f"template.messages exceeds maximum count ({MAX_MESSAGES}).")
    parsed: list[dict[str, str]] = []
    for index, message in enumerate(messages):
        if not isinstance(message, dict):
            raise _invalid(f"messages[{index}] must be an object.")
        role = message.get("role")
        content = message.get("content")
        if not isinstance(role, str) or role not in ALLOWED_ROLES:
            raise _invalid(f"messages[{index}].role is invalid.")
        if not isinstance(content, str):
            raise _invalid(f"messages[{index}].content must be a string.")
        if len(content) > MAX_CONTENT_LENGTH:
            raise _invalid(f"messages[{index}].content exceeds length limit.")
        parsed.append({"role": role, "content": content})
    return parsed


def _declared_variables(variables_json: str) -> tuple[set[str], dict[str, Any]]:
    """解析 variables JSON Schema；返回 (声明变量名集合, properties 映射)。"""
    if not variables_json or not variables_json.strip():
        return set(), {}
    try:
        schema = json.loads(variables_json)
    except json.JSONDecodeError as exc:
        raise _invalid("variables is not valid JSON.") from exc
    if not isinstance(schema, dict):
        raise _invalid("variables must be a JSON Schema object.")
    properties = schema.get("properties")
    if properties is None:
        properties = {}
    if not isinstance(properties, dict):
        raise _invalid("variables.properties must be an object.")
    names = set(properties.keys())
    required = schema.get("required")
    if isinstance(required, list):
        for name in required:
            if not isinstance(name, str) or name not in names:
                raise _invalid(f"variables.required item is not declared in properties: {name}")
    return names, properties


def _validate_value(name: str, value: Any, spec: dict[str, Any]) -> None:
    """变量值校验（JSON Schema 子集；不支持的类型/关键字直接拒绝）。"""
    expected_type = spec.get("type")
    if expected_type is not None:
        if expected_type not in _ALLOWED_VAR_TYPES:
            raise _invalid(f"variable {name} has unsupported schema type: {expected_type}")
        if not _matches_type(value, expected_type):
            raise _invalid(f"variable {name} type mismatch: expected {expected_type}")
    if "enum" in spec and value not in spec["enum"]:
        raise _invalid(f"variable {name} is not in enum.")
    if isinstance(value, str):
        if "minLength" in spec and len(value) < int(spec["minLength"]):
            raise _invalid(f"variable {name} is shorter than minLength.")
        if "maxLength" in spec and len(value) > int(spec["maxLength"]):
            raise _invalid(f"variable {name} is longer than maxLength.")
    if isinstance(value, (int, float)) and not isinstance(value, bool):
        if "minimum" in spec and value < spec["minimum"]:
            raise _invalid(f"variable {name} is below minimum.")
        if "maximum" in spec and value > spec["maximum"]:
            raise _invalid(f"variable {name} is above maximum.")


def _matches_type(value: Any, expected: str) -> bool:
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
    return False


@dataclass(frozen=True, slots=True)
class RenderResult:
    messages: tuple[dict[str, str], ...]
    rendered_hash: str
    token_estimate: int
    truncation: dict[str, Any] = field(default_factory=dict)

    def to_dict(self) -> dict[str, Any]:
        return {
            "messages": list(self.messages),
            "renderedHash": self.rendered_hash,
            "tokenEstimate": self.token_estimate,
            "truncation": self.truncation,
        }


class PromptEngine:
    """指定版本的模板渲染（纯函数式；不依赖存储）。"""

    def render(
        self,
        template_json: str,
        variables_json: str,
        values: dict[str, Any],
        *,
        token_budget: int | None = None,
        output_reserve: int = DEFAULT_OUTPUT_RESERVE,
        safety_margin: int = DEFAULT_SAFETY_MARGIN,
    ) -> RenderResult:
        messages = parse_template(template_json)
        declared, properties = _declared_variables(variables_json)

        used: set[str] = set()
        for message in messages:
            used.update(extract_variables(message["content"]))
        undeclared = used - declared
        if undeclared:
            raise ValidationError(
                "PROMPT_VARIABLE_MISSING",
                f"模板引用未声明变量：{sorted(undeclared)}",
            )

        unknown = set(values.keys()) - declared
        if unknown:
            raise ValidationError("PROMPT_VARIABLE_UNKNOWN", f"未知变量：{sorted(unknown)}")

        merged: dict[str, Any] = {}
        for name in declared:
            spec = properties.get(name) or {}
            if name in values:
                merged[name] = values[name]
            elif "default" in spec:
                merged[name] = spec["default"]
            else:
                raise ValidationError("PROMPT_VARIABLE_MISSING", f"缺少变量：{name}")
            _validate_value(name, merged[name], spec)

        rendered: list[dict[str, str]] = [
            {
                "role": m["role"],
                "content": _substitute(m["content"], merged),
            }
            for m in messages
        ]

        # Token 预算（DB-004 §12.2/§12.3）
        total = sum(estimate_tokens(m["content"]) for m in rendered)
        truncation: dict[str, Any] = {"applied": False, "strategy": None, "removedMessages": 0}
        if token_budget is not None:
            available = token_budget - output_reserve - safety_margin
            if available <= 0:
                raise PlatformError(
                    "MODEL_CONTEXT_EXCEEDED", "Token 预算不足（输出预留+安全余量已占满）",
                    status_code=422,
                )
            if total > available:
                rendered, removed, total = _truncate_history(rendered, available)
                truncation = {
                    "applied": True, "strategy": "TRIM_HISTORY", "removedMessages": removed,
                }
                if total > available:
                    raise PlatformError(
                        "MODEL_CONTEXT_EXCEEDED",
                        f"渲染后内容 {total} tokens 超出可用预算 {available}",
                        status_code=422,
                    )

        rendered_hash = hashlib.sha256(canonical_json(rendered).encode()).hexdigest()
        return RenderResult(
            messages=tuple(rendered),
            rendered_hash=rendered_hash,
            token_estimate=total,
            truncation=truncation,
        )


def _substitute(content: str, values: dict[str, Any]) -> str:
    def _repl(match: re.Match[str]) -> str:
        value = values[match.group(1)]
        if isinstance(value, str):
            return value
        if isinstance(value, (dict, list)):
            return json.dumps(value, ensure_ascii=False, separators=(",", ":"))
        if isinstance(value, bool):
            return "true" if value else "false"
        return str(value)

    return _VAR_PATTERN.sub(_repl, content)


def _truncate_history(
    messages: list[dict[str, str]], available: int
) -> tuple[list[dict[str, str]], int, int]:
    """裁剪策略（DB-004 §12.3）：保留 system/developer 与最后一条消息；
    从最旧的非系统历史消息开始逐个移除，直到 token 估算落入预算。"""
    kept = list(messages)
    removed = 0

    def _total(items: list[dict[str, str]]) -> int:
        return sum(estimate_tokens(m["content"]) for m in items)

    total = _total(kept)
    while total > available and len(kept) > 1:
        candidate = next(
            (i for i, m in enumerate(kept[:-1])
             if m["role"] not in ("system", "developer")),
            None,
        )
        if candidate is None:
            break  # 只剩 system/developer 与最后一条：不可再裁剪
        del kept[candidate]
        removed += 1
        total = _total(kept)
    return kept, removed, total


__all__ = [
    "PromptEngine",
    "RenderResult",
    "definition_hash",
    "estimate_tokens",
    "extract_variables",
    "parse_template",
]