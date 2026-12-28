"""Prompt 渲染引擎（CHAT_MESSAGES_JSON + 变量 Schema + Token 预算）单测（M3.2）。"""

from __future__ import annotations

import json

import pytest

from ai_platform.core.errors import PlatformError, ValidationError
from ai_platform.modules.prompt.engine import (
    PromptEngine,
    definition_hash,
    estimate_tokens,
    extract_variables,
    parse_template,
)
from ai_platform.modules.prompt.registry import PromptRegistry
from ai_platform.modules.prompt.service import PromptRenderService

TEMPLATE = json.dumps({
    "schemaVersion": 1,
    "messages": [
        {"role": "system", "content": "你是企业知识助手。"},
        {"role": "user", "content": "问题：{{question}}\n证据：{{evidence}}"},
    ],
}, ensure_ascii=False)

VARIABLES = json.dumps({
    "type": "object",
    "additionalProperties": False,
    "required": ["question", "evidence"],
    "properties": {
        "question": {"type": "string", "minLength": 1, "maxLength": 100},
        "evidence": {"type": "string", "maxLength": 2000},
    },
})


def test_render_substitutes_and_reports_hash() -> None:
    engine = PromptEngine()
    result = engine.render(TEMPLATE, VARIABLES,
                           {"question": "怎么报销", "evidence": "附件需发票"})
    assert len(result.messages) == 2
    assert "怎么报销" in result.messages[1]["content"]
    assert "{{" not in result.messages[1]["content"]
    assert len(result.rendered_hash) == 64
    assert result.token_estimate > 0
    assert result.truncation["applied"] is False


def test_missing_variable_is_rejected() -> None:
    engine = PromptEngine()
    with pytest.raises(ValidationError) as exc:
        engine.render(TEMPLATE, VARIABLES, {"question": "x"})
    assert "缺少变量" in str(exc.value) or exc.value.detail.code == "PROMPT_VARIABLE_MISSING"


def test_unknown_variable_is_rejected() -> None:
    engine = PromptEngine()
    with pytest.raises(ValidationError) as exc:
        engine.render(TEMPLATE, VARIABLES,
                      {"question": "x", "evidence": "y", "extra": "z"})
    assert exc.value.detail.code == "PROMPT_VARIABLE_UNKNOWN"


def test_wrong_variable_type_is_rejected() -> None:
    variables = json.dumps({
        "type": "object", "required": ["count"],
        "properties": {"count": {"type": "integer"}},
    })
    template = json.dumps({"schemaVersion": 1, "messages": [
        {"role": "user", "content": "共 {{count}} 条"}]})
    with pytest.raises(PlatformError) as exc:
        PromptEngine().render(template, variables, {"count": "not-int"})
    assert exc.value.status_code == 422


def test_template_variable_must_be_declared() -> None:
    variables = json.dumps({"type": "object", "properties": {}})
    with pytest.raises(ValidationError):
        PromptEngine().render(TEMPLATE, variables, {})


def test_enum_and_length_constraints() -> None:
    variables = json.dumps({
        "type": "object", "required": ["lang"],
        "properties": {"lang": {"type": "string", "enum": ["zh-CN", "en-US"]}},
    })
    template = json.dumps({"schemaVersion": 1, "messages": [
        {"role": "user", "content": "语言 {{lang}}"}]})
    engine = PromptEngine()
    assert engine.render(template, variables, {"lang": "zh-CN"}).messages[0]["content"]
    with pytest.raises(PlatformError):
        engine.render(template, variables, {"lang": "fr-FR"})


def test_default_value_used_when_missing() -> None:
    variables = json.dumps({
        "type": "object", "properties": {
            "lang": {"type": "string", "enum": ["zh-CN", "en-US"], "default": "zh-CN"}},
    })
    template = json.dumps({"schemaVersion": 1, "messages": [
        {"role": "user", "content": "语言 {{lang}}"}]})
    result = PromptEngine().render(template, variables, {})
    assert result.messages[0]["content"] == "语言 zh-CN"


def test_invalid_template_structure_rejected() -> None:
    with pytest.raises(PlatformError) as exc:
        parse_template('{"schemaVersion": 1, "messages": []}')
    assert exc.value.status_code == 422
    with pytest.raises(PlatformError):
        parse_template('{"messages": [{"role": "user", "content": "x"}]}')
    with pytest.raises(PlatformError):
        parse_template('{"schemaVersion": 1, "messages": '
                       '[{"role": "hacker", "content": "x"}]}')
    with pytest.raises(PlatformError):
        parse_template('{"schemaVersion": 1, "messages": '
                       '[{"role": "user", "content": 123}]}')
    with pytest.raises(PlatformError):
        parse_template("not-json")


def test_token_budget_trims_history_but_keeps_system_and_last() -> None:
    template = json.dumps({"schemaVersion": 1, "messages": [
        {"role": "system", "content": "系统约束不可删"},
        {"role": "user", "content": "历史一 " + "x" * 200},
        {"role": "assistant", "content": "回答一 " + "y" * 200},
        {"role": "user", "content": "当前问题 {{q}}"},
    ]}, ensure_ascii=False)
    variables = json.dumps({"type": "object", "required": ["q"],
                            "properties": {"q": {"type": "string"}}})
    engine = PromptEngine()
    # 预算很小 → 触发裁剪（预留/余量显式调小，聚焦裁剪逻辑）
    result = engine.render(template, variables, {"q": "报销"}, token_budget=120,
                           output_reserve=16, safety_margin=8)
    assert result.truncation["applied"] is True
    assert result.truncation["removedMessages"] >= 1
    assert result.messages[0]["role"] == "system"
    assert result.messages[-1]["content"] == "当前问题 报销"


def test_token_budget_too_small_raises() -> None:
    template = json.dumps({"schemaVersion": 1, "messages": [
        {"role": "system", "content": "系统约束"},
        {"role": "user", "content": "提问 {{q}}"},
    ]}, ensure_ascii=False)
    variables = json.dumps({"type": "object", "required": ["q"],
                            "properties": {"q": {"type": "string"}}})
    with pytest.raises(PlatformError) as exc:
        PromptEngine().render(template, variables, {"q": "x"}, token_budget=100)
    assert exc.value.detail.code == "MODEL_CONTEXT_EXCEEDED"


def test_estimate_tokens_handles_cjk_and_ascii() -> None:
    assert estimate_tokens("") == 0
    assert estimate_tokens("abcd") == 1
    assert estimate_tokens("中文") == 2
    assert estimate_tokens("a" * 8) == 2


def test_extract_variables_dedupes_in_order() -> None:
    assert extract_variables("{{a}} {{b}} {{a}}") == ("a", "b")


def test_definition_hash_matches_java_formula() -> None:
    # 与 Java PromptService.definitionHash(format|template|variables) 同构
    h = definition_hash("CHAT_MESSAGES_JSON", "t", "{}")
    import hashlib
    assert h == hashlib.sha256(b"CHAT_MESSAGES_JSON|t|{}").hexdigest()


def test_render_service_rejects_hash_mismatch_and_format() -> None:
    service = PromptRenderService()
    with pytest.raises(PlatformError) as exc:
        service.render(template_format="CHAT_MESSAGES_JSON", template=TEMPLATE,
                       variables=VARIABLES,
                       values={"question": "q", "evidence": "e"},
                       expected_definition_hash="0" * 64)
    assert exc.value.status_code == 412
    with pytest.raises(ValidationError):
        service.render(template_format="OTHER", template=TEMPLATE, variables=VARIABLES,
                       values={})


async def test_render_and_test_without_model_returns_render_only() -> None:
    service = PromptRenderService(gateway=None)
    outcome = await service.render_and_test(
        tenant_id=1, template_format="CHAT_MESSAGES_JSON", template=TEMPLATE,
        variables=VARIABLES, values={"question": "q", "evidence": "e"},
    )
    assert outcome.reply is None
    assert outcome.error_code is None
    assert outcome.render.token_estimate > 0

    outcome2 = await service.render_and_test(
        tenant_id=1, template_format="CHAT_MESSAGES_JSON", template=TEMPLATE,
        variables=VARIABLES, values={"question": "q", "evidence": "e"},
        model_version_id=82001,
    )
    assert outcome2.error_code == "MODEL_NOT_CONFIGURED"


def test_registry_structured_version_render_end_to_end() -> None:
    registry = PromptRegistry()
    registry.create_structured(1, "rag", "RAG Prompt", "RAG")
    version = registry.add_structured_version(1, "rag", TEMPLATE, VARIABLES)
    assert version.template_format == "CHAT_MESSAGES_JSON"
    assert version.variables_json == VARIABLES
    rendered = registry.render_structured(1, "rag", 1,
                                          {"question": "q", "evidence": "e"})
    assert "q" in rendered.messages[1]["content"]