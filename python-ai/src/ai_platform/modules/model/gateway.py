"""模型网关：多 Provider 注册、路由、重试、超时与 Token 计量。

约束：
- 业务模块（RAG/Agent/Workflow）只依赖 ``ModelGateway``，不直接使用供应商 SDK。
- 每个请求都必须经过网关，才能统一记录用量与成本。
- 密钥通过 Provider 注册注入，绝不进入日志或响应。
"""

from __future__ import annotations

import asyncio
import time
from collections.abc import Awaitable, Callable, Sequence
from dataclasses import dataclass, field
from enum import StrEnum
from typing import Any, Protocol

from ai_platform.core.config import Settings
from ai_platform.core.errors import ConflictError, NotFoundError, UpstreamError


class ModelKind(StrEnum):
    CHAT = "CHAT"
    EMBEDDING = "EMBEDDING"
    RERANK = "RERANK"


@dataclass(frozen=True, slots=True)
class ModelSpec:
    """一个已注册模型的静态描述。"""

    provider: str
    model: str
    kind: ModelKind
    context_window: int = 8192
    supports_tools: bool = False
    input_price_per_1k: float = 0.0
    output_price_per_1k: float = 0.0


@dataclass(frozen=True, slots=True)
class ChatMessage:
    role: str
    content: str


@dataclass(frozen=True, slots=True)
class ChatRequest:
    messages: Sequence[ChatMessage]
    model: str | None = None
    temperature: float = 0.2
    max_tokens: int = 1024
    tools: Sequence[dict[str, Any]] = field(default_factory=tuple)


@dataclass(frozen=True, slots=True)
class Usage:
    input_tokens: int
    output_tokens: int

    @property
    def total(self) -> int:
        return self.input_tokens + self.output_tokens


@dataclass(frozen=True, slots=True)
class ChatResponse:
    content: str
    model: str
    usage: Usage
    latency_ms: int


@dataclass(frozen=True, slots=True)
class EmbeddingResponse:
    vectors: list[tuple[float, ...]]
    model: str
    usage: Usage


class ChatBackend(Protocol):
    async def chat(self, spec: ModelSpec, request: ChatRequest) -> ChatResponse: ...


class EmbeddingBackend(Protocol):
    async def embed(self, spec: ModelSpec, texts: Sequence[str]) -> EmbeddingResponse: ...


@dataclass(slots=True)
class UsageRecord:
    tenant_id: int
    model: str
    kind: ModelKind
    input_tokens: int
    output_tokens: int
    latency_ms: int
    cost: float


class ModelGateway:
    """统一模型入口，带重试与用量登记。"""

    def __init__(
        self,
        settings: Settings,
        *,
        chat_backend: ChatBackend | None = None,
        embedding_backend: EmbeddingBackend | None = None,
        on_usage: Callable[[UsageRecord], Awaitable[None] | None] | None = None,
    ) -> None:
        self._settings = settings
        self._chat_backend = chat_backend
        self._embedding_backend = embedding_backend
        self._on_usage = on_usage
        self._models: dict[str, dict[str, ModelSpec]] = {}
        self.register(
            ModelSpec(
                provider="local",
                model=settings.model_default_chat,
                kind=ModelKind.CHAT,
                supports_tools=True,
                input_price_per_1k=0.0005,
                output_price_per_1k=0.0015,
            )
        )
        self.register(
            ModelSpec(
                provider="local",
                model=settings.model_default_embedding,
                kind=ModelKind.EMBEDDING,
            )
        )

    # ---------------------------------------------------------------- registry
    def register(self, spec: ModelSpec) -> None:
        bucket = self._models.setdefault(spec.kind.value, {})
        if spec.model in bucket and bucket[spec.model] != spec:
            raise ConflictError("MODEL_ALREADY_REGISTERED", f"模型 {spec.model} 已注册且配置不同")
        bucket[spec.model] = spec

    def resolve(self, model: str | None, kind: ModelKind) -> ModelSpec:
        bucket = self._models.get(kind.value, {})
        if model is not None:
            name = model
        elif kind is ModelKind.CHAT:
            name = self._settings.model_default_chat
        else:
            name = self._settings.model_default_embedding
        spec = bucket.get(name)
        if spec is None:
            raise NotFoundError("MODEL_NOT_FOUND", f"未注册的模型：{name}")
        return spec

    def list_models(self, kind: ModelKind | None = None) -> list[ModelSpec]:
        if kind is not None:
            return list(self._models.get(kind.value, {}).values())
        return [spec for bucket in self._models.values() for spec in bucket.values()]

    # ---------------------------------------------------------------- calls
    async def chat(self, principal_tenant: int, request: ChatRequest) -> ChatResponse:
        spec = self.resolve(request.model, ModelKind.CHAT)
        if request.tools and not spec.supports_tools:
            raise UpstreamError("MODEL_CAPABILITY_UNSUPPORTED", f"{spec.model} 不支持工具调用")
        if self._chat_backend is None:
            raise UpstreamError(
                "MODEL_NOT_CONFIGURED", "尚未配置模型供应商，无法执行推理", status_code=503
            )
        started = time.perf_counter()
        response: ChatResponse = await self._with_retry(
            lambda: self._chat_backend.chat(spec, request)  # type: ignore[union-attr]
        )
        latency = int((time.perf_counter() - started) * 1000)
        await self._record(principal_tenant, spec, response.usage, latency)
        return response

    async def embed(
        self, principal_tenant: int, texts: Sequence[str], model: str | None = None
    ) -> EmbeddingResponse:
        spec = self.resolve(model, ModelKind.EMBEDDING)
        if self._embedding_backend is None:
            raise UpstreamError(
                "MODEL_NOT_CONFIGURED", "尚未配置 Embedding 供应商", status_code=503
            )
        started = time.perf_counter()
        response: EmbeddingResponse = await self._with_retry(
            lambda: self._embedding_backend.embed(spec, texts)  # type: ignore[union-attr]
        )
        latency = int((time.perf_counter() - started) * 1000)
        if response.usage.total:
            await self._record(principal_tenant, spec, response.usage, latency)
        return response

    async def _with_retry(self, call: Callable[[], Awaitable[Any]]) -> Any:
        attempts = self._settings.model_max_retries + 1
        last: Exception | None = None
        for attempt in range(attempts):
            try:
                return await asyncio.wait_for(call(), timeout=self._settings.model_timeout_seconds)
            except TimeoutError as exc:
                last = exc
            except UpstreamError:
                raise
            except Exception as exc:
                last = exc
            if attempt < attempts - 1:
                await asyncio.sleep(min(0.2 * 2**attempt, 2.0))
        raise UpstreamError("MODEL_PROVIDER_UNAVAILABLE", f"模型调用失败：{last}")

    async def _record(self, tenant_id: int, spec: ModelSpec, usage: Usage, latency: int) -> None:
        if self._on_usage is None:
            return
        cost = (
            usage.input_tokens / 1000 * spec.input_price_per_1k
            + usage.output_tokens / 1000 * spec.output_price_per_1k
        )
        record = UsageRecord(
            tenant_id=tenant_id,
            model=spec.model,
            kind=spec.kind,
            input_tokens=usage.input_tokens,
            output_tokens=usage.output_tokens,
            latency_ms=latency,
            cost=round(cost, 6),
        )
        result = self._on_usage(record)
        if asyncio.iscoroutine(result):
            await result