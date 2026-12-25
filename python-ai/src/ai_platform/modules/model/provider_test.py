"""Provider 连接测试服务（`POST /internal/v1/providers/test`；CONTRACT-013 §17.2；M3.1）。

规则：
- modelVersion / secretLeaseRef / 限额；**不接受任意 BaseURL**（baseUrl 只能来自 Java 配置）；
- 真实调用一次最小 chat（max_tokens=1），返回延迟/模型/用量与结果；
- 凭据解析由装配根注入（Secret Lease）；测试不落库、不写日志、不回显密钥。
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from ai_platform.core.errors import PlatformError, ValidationError
from ai_platform.modules.model.gateway import (
    ChatMessage,
    ChatRequest,
    ChatResponse,
    ModelGateway,
    ModelKind,
    ModelSpec,
)


@dataclass(frozen=True, slots=True)
class ProviderTestResult:
    ok: bool
    model: str
    latency_ms: int
    input_tokens: int
    output_tokens: int
    error_code: str | None = None

    def to_dict(self) -> dict[str, Any]:
        return {
            "ok": self.ok,
            "model": self.model,
            "latencyMs": self.latency_ms,
            "inputTokens": self.input_tokens,
            "outputTokens": self.output_tokens,
            "errorCode": self.error_code,
        }


class ProviderTestService:
    """对指定模型版本做一次最小真实调用（配额/费用受限；错误脱敏）。"""

    def __init__(self, gateway: ModelGateway) -> None:
        self._gateway = gateway

    async def test(
        self,
        *,
        tenant_id: int,
        model_version_id: int,
        prompt: str | None = None,
    ) -> ProviderTestResult:
        if model_version_id <= 0:
            raise ValidationError("COMMON_INVALID_ARGUMENT", "modelVersionId 必须为正整数")
        spec = self._find_spec(model_version_id)
        if spec is None:
            raise ValidationError(
                "MODEL_VERSION_NOT_FOUND", f"模型版本 {model_version_id} 未在网关注册"
            )
        request = ChatRequest(
            messages=[ChatMessage(role="user", content=(prompt or "ping").strip()[:200])],
            model=spec.model,
            temperature=0.0,
            max_tokens=1,
        )
        try:
            response: ChatResponse = await self._gateway.chat(tenant_id, request)
        except PlatformError as exc:
            return ProviderTestResult(
                ok=False, model=spec.model, latency_ms=0, input_tokens=0, output_tokens=0,
                error_code=str(exc.detail.code),
            )
        return ProviderTestResult(
            ok=True,
            model=response.model,
            latency_ms=response.latency_ms,
            input_tokens=response.usage.input_tokens,
            output_tokens=response.usage.output_tokens,
        )

    def _find_spec(self, model_version_id: int) -> ModelSpec | None:
        for spec in self._gateway.list_models(ModelKind.CHAT):
            if spec.model_version_id == model_version_id:
                return spec
        return None


__all__ = ["ProviderTestResult", "ProviderTestService"]