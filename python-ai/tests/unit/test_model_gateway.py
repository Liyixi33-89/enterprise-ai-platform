"""模型网关：路由、能力校验、重试、计量。"""

from __future__ import annotations

from typing import Any

import pytest

from ai_platform.core.config import Settings
from ai_platform.core.errors import ConflictError, NotFoundError, UpstreamError
from ai_platform.modules.model.gateway import (
    ChatMessage,
    ChatRequest,
    ChatResponse,
    EmbeddingResponse,
    ModelGateway,
    ModelKind,
    ModelSpec,
    Usage,
    UsageRecord,
)


def settings(**overrides: Any) -> Settings:
    base: dict[str, Any] = {"_env_file": None, "identity_signing_secret": "x" * 32}
    base.update(overrides)
    return Settings(**base)


class FakeChat:
    def __init__(self, fail_times: int = 0, content: str = "ok") -> None:
        self.fail_times = fail_times
        self.content = content
        self.calls = 0

    async def chat(self, spec: ModelSpec, request: ChatRequest) -> ChatResponse:
        self.calls += 1
        if self.calls <= self.fail_times:
            raise RuntimeError("temporary failure")
        return ChatResponse(
            content=self.content,
            model=spec.model,
            usage=Usage(input_tokens=10, output_tokens=5),
            latency_ms=1,
        )


class FakeEmbedding:
    async def embed(self, spec: ModelSpec, texts: list[str]) -> EmbeddingResponse:
        return EmbeddingResponse(
            vectors=[(1.0, 0.0) for _ in texts],
            model=spec.model,
            usage=Usage(input_tokens=len(texts), output_tokens=0),
        )


def request(model: str | None = None, tools: tuple[dict[str, Any], ...] = ()) -> ChatRequest:
    return ChatRequest(messages=[ChatMessage(role="user", content="hi")], model=model, tools=tools)


async def test_chat_records_usage_and_cost() -> None:
    records: list[UsageRecord] = []
    gateway = ModelGateway(
        settings(), chat_backend=FakeChat(), on_usage=lambda r: records.append(r)
    )
    response = await gateway.chat(1, request())
    assert response.content == "ok"
    assert records[0].input_tokens == 10
    assert records[0].cost > 0


async def test_retries_transient_failures() -> None:
    backend = FakeChat(fail_times=2)
    gateway = ModelGateway(settings(model_max_retries=2), chat_backend=backend)
    await gateway.chat(1, request())
    assert backend.calls == 3


async def test_exhausted_retries_raise_upstream_error() -> None:
    gateway = ModelGateway(settings(model_max_retries=1), chat_backend=FakeChat(fail_times=5))
    with pytest.raises(UpstreamError, match=r"MODEL_PROVIDER_UNAVAILABLE|模型调用失败"):
        await gateway.chat(1, request())


async def test_missing_backend_is_explicitly_not_configured() -> None:
    gateway = ModelGateway(settings())
    with pytest.raises(UpstreamError) as exc:
        await gateway.chat(1, request())
    assert exc.value.detail.code == "MODEL_NOT_CONFIGURED"


async def test_unknown_model_is_rejected() -> None:
    gateway = ModelGateway(settings(), chat_backend=FakeChat())
    with pytest.raises(NotFoundError):
        await gateway.chat(1, request(model="no-such-model"))


async def test_tool_calling_requires_capability() -> None:
    gateway = ModelGateway(settings(), chat_backend=FakeChat())
    gateway.register(
        ModelSpec(provider="p", model="plain", kind=ModelKind.CHAT, supports_tools=False)
    )
    with pytest.raises(UpstreamError) as exc:
        await gateway.chat(1, request(model="plain", tools=({"name": "t"},)))
    assert exc.value.detail.code == "MODEL_CAPABILITY_UNSUPPORTED"


async def test_duplicate_registration_conflicts() -> None:
    gateway = ModelGateway(settings())
    gateway.register(ModelSpec(provider="p", model="m", kind=ModelKind.CHAT, context_window=100))
    with pytest.raises(ConflictError):
        gateway.register(
            ModelSpec(provider="p", model="m", kind=ModelKind.CHAT, context_window=200)
        )


async def test_embedding_returns_vectors() -> None:
    gateway = ModelGateway(settings(), embedding_backend=FakeEmbedding())
    result = await gateway.embed(1, ["a", "b"])
    assert len(result.vectors) == 2


def test_list_models_filters_by_kind() -> None:
    gateway = ModelGateway(settings())
    embeddings = gateway.list_models(ModelKind.EMBEDDING)
    assert all(spec.kind is ModelKind.EMBEDDING for spec in embeddings)
    assert len(gateway.list_models()) == 2