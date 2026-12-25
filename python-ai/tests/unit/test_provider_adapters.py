"""Provider 协议适配器（OpenAI-compatible / Anthropic）与真实协议路由单测（M3.1）。"""

from __future__ import annotations

import json
from typing import Any

import httpx
import pytest

from ai_platform.core.config import Settings
from ai_platform.core.errors import UpstreamError
from ai_platform.modules.model.adapters import ProviderCredentials
from ai_platform.modules.model.anthropic_adapter import AnthropicAdapter
from ai_platform.modules.model.gateway import (
    ChatMessage,
    ChatRequest,
    ModelGateway,
    ModelKind,
    ModelSpec,
)
from ai_platform.modules.model.openai_adapter import OpenAiCompatibleAdapter

SPEC = ModelSpec(
    provider="openai", model="gpt-4o", kind=ModelKind.CHAT,
    supports_tools=True, provider_id=80001, model_version_id=82001,
    api_protocol="OPENAI_COMPATIBLE",
)
CRED = ProviderCredentials(
    api_protocol="OPENAI_COMPATIBLE", base_url="https://api.example.test/v1",
    api_key="sk-unit-key",
)


def _request(tools: tuple[dict[str, Any], ...] = ()) -> ChatRequest:
    return ChatRequest(
        messages=[ChatMessage(role="system", content="sys"),
                  ChatMessage(role="user", content="你好")],
        model="gpt-4o",
        tools=tools,
    )


def _mock_transport(handler: Any) -> httpx.MockTransport:
    return httpx.MockTransport(handler)


async def test_credentials_repr_never_leaks_key() -> None:
    assert "sk-unit-key" not in repr(CRED)
    assert CRED.api_key == "sk-unit-key"


async def test_openai_adapter_maps_chat_and_usage() -> None:
    captured: dict[str, Any] = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url)
        captured["auth"] = request.headers.get("authorization")
        captured["body"] = json.loads(request.content.decode())
        return httpx.Response(200, json={
            "model": "gpt-4o-2026",
            "choices": [{"message": {"role": "assistant", "content": "好的"}}],
            "usage": {"prompt_tokens": 12, "completion_tokens": 4},
        })

    adapter = OpenAiCompatibleAdapter(transport=_mock_transport(handler))
    response = await adapter.chat(SPEC, _request(), CRED)
    assert captured["url"] == "https://api.example.test/v1/chat/completions"
    assert captured["auth"] == "Bearer sk-unit-key"
    assert captured["body"]["model"] == "gpt-4o"
    assert response.content == "好的"
    assert response.model == "gpt-4o-2026"
    assert response.usage.input_tokens == 12
    assert response.usage.output_tokens == 4


async def test_openai_adapter_normalizes_tool_calls() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        del request
        return httpx.Response(200, json={
            "choices": [{"message": {"role": "assistant", "content": None,
                                     "tool_calls": [{"function": {
                                         "name": "search",
                                         "arguments": '{"q": "天气"}'}}]}}],
            "usage": {"prompt_tokens": 3, "completion_tokens": 2},
        })

    adapter = OpenAiCompatibleAdapter(transport=_mock_transport(handler))
    response = await adapter.chat(SPEC, _request(tools=({"name": "search"},)), CRED)
    payload = json.loads(response.content)
    assert payload == {"tool": "search", "arguments": {"q": "天气"}}


async def test_openai_adapter_maps_upstream_errors_without_leaking_body() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        del request
        return httpx.Response(401, json={"error": {"message": "invalid api key sk-secret"}})

    adapter = OpenAiCompatibleAdapter(transport=_mock_transport(handler))
    with pytest.raises(UpstreamError) as exc:
        await adapter.chat(SPEC, _request(), CRED)
    assert exc.value.detail.code == "UPSTREAM_UNAVAILABLE"
    assert "sk-secret" not in exc.value.detail.message


async def test_anthropic_adapter_maps_system_and_usage() -> None:
    captured: dict[str, Any] = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url)
        captured["api_key"] = request.headers.get("x-api-key")
        captured["version"] = request.headers.get("anthropic-version")
        captured["body"] = json.loads(request.content.decode())
        return httpx.Response(200, json={
            "model": "claude-x",
            "content": [{"type": "text", "text": "回答"}],
            "usage": {"input_tokens": 7, "output_tokens": 3},
        })

    cred = ProviderCredentials(api_protocol="ANTHROPIC_COMPATIBLE",
                               base_url="https://api.anthropic.test", api_key="ak-u")
    adapter = AnthropicAdapter(transport=_mock_transport(handler))
    response = await adapter.chat(SPEC, _request(), cred)
    assert captured["url"] == "https://api.anthropic.test/messages"
    assert captured["api_key"] == "ak-u"
    assert captured["version"] == "2023-06-01"
    assert captured["body"]["system"] == "sys"
    assert [m["role"] for m in captured["body"]["messages"]] == ["user"]
    assert response.content == "回答"
    assert response.usage.input_tokens == 7


async def test_anthropic_adapter_normalizes_tool_use() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        del request
        return httpx.Response(200, json={
            "content": [{"type": "tool_use", "name": "lookup", "input": {"id": 1}}],
            "usage": {"input_tokens": 1, "output_tokens": 1},
        })

    cred = ProviderCredentials(api_protocol="ANTHROPIC_COMPATIBLE",
                               base_url="https://api.anthropic.test", api_key="ak-u")
    adapter = AnthropicAdapter(transport=_mock_transport(handler))
    response = await adapter.chat(SPEC, _request(tools=({"name": "lookup"},)), cred)
    assert json.loads(response.content) == {"tool": "lookup", "arguments": {"id": 1}}


def _settings() -> Settings:
    return Settings(environment="test", _env_file=None)  # type: ignore[call-arg]


async def test_gateway_routes_by_protocol_and_requires_credentials() -> None:
    calls: list[str] = []

    class RecordingAdapter:
        async def chat(self, spec: ModelSpec, request: ChatRequest,
                       credentials: ProviderCredentials) -> Any:
            from ai_platform.modules.model.gateway import ChatResponse, Usage
            calls.append(f"{credentials.api_protocol}:{credentials.api_key}")
            del spec, request
            return ChatResponse(content="ok", model="gpt-4o",
                                usage=Usage(input_tokens=1, output_tokens=1), latency_ms=1)

    gateway = ModelGateway(_settings())
    gateway.register(SPEC)
    gateway.register_adapter("OPENAI_COMPATIBLE", RecordingAdapter())
    # 未注入凭据解析器 → 拒绝（不静默回退 mock backend）
    with pytest.raises(UpstreamError) as exc:
        await gateway.chat(1, _request())
    assert exc.value.detail.code == "MODEL_NOT_CONFIGURED"

    async def credentials(spec: ModelSpec, tenant_id: int) -> ProviderCredentials:
        del spec, tenant_id
        return CRED

    gateway2 = ModelGateway(_settings(), on_credentials=credentials)
    gateway2.register(SPEC)
    gateway2.register_adapter("OPENAI_COMPATIBLE", RecordingAdapter())
    response = await gateway2.chat(1, _request())
    assert response.content == "ok"
    assert calls == ["OPENAI_COMPATIBLE:sk-unit-key"]


async def test_gateway_rejects_tools_when_model_lacks_capability() -> None:
    gateway = ModelGateway(_settings(), on_credentials=lambda s, t: None)  # type: ignore[arg-type]
    gateway.register(ModelSpec(provider="p", model="plain", kind=ModelKind.CHAT,
                               supports_tools=False, api_protocol="OPENAI_COMPATIBLE"))
    gateway.register_adapter("OPENAI_COMPATIBLE", object())
    plain_request = ChatRequest(
        messages=[ChatMessage(role="user", content="hi")],
        model="plain",
        tools=({"name": "t"},),
    )
    with pytest.raises(UpstreamError) as exc:
        await gateway.chat(1, plain_request)
    assert exc.value.detail.code == "MODEL_CAPABILITY_UNSUPPORTED"