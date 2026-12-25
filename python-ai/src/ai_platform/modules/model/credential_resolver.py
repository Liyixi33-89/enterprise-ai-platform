"""凭据解析器装配（infrastructure 层；M3.1）。

把「向 Java 申请 Secret Lease」包装为 ModelGateway 的 `on_credentials` 回调：
- 每次 chat 调用前申请短期租约（不长期持有 Key）；
- base_url 来自租约（若 Java 未回传则从 Provider 配置读取）；
- 任何异常统一转 UpstreamError/PlatformError，不泄露密钥。

⚠️ SecretLeaseGrant 只在本函数内转换为 ProviderCredentials，不落库/日志。
"""

from __future__ import annotations

from ai_platform.core.errors import PlatformError, UpstreamError
from ai_platform.core.secret_lease import SecretLeaseClient
from ai_platform.modules.model.gateway import ModelSpec, ProviderCredentials


class SecretLeaseCredentialResolver:
    """`on_credentials` 的真实实现（依赖 Java Secret Lease 端点）。"""

    def __init__(
        self,
        client: SecretLeaseClient,
        *,
        run_id: int = 0,
        purpose: str = "provider-auth",
        delegation_jti: str = "provider-test",
    ) -> None:
        self._client = client
        self._run_id = run_id
        self._purpose = purpose
        self._delegation_jti = delegation_jti

    async def __call__(self, spec: ModelSpec, tenant_id: int) -> ProviderCredentials:
        if spec.provider_id is None or spec.model_version_id is None:
            raise UpstreamError(
                "MODEL_CONFIG_INVALID",
                "模型缺少 providerId / modelVersionId，无法申请 Secret Lease",
                status_code=422,
            )
        try:
            grant = self._client.issue(
                tenant_id=tenant_id,
                run_id=self._run_id,
                provider_id=spec.provider_id,
                model_version_id=spec.model_version_id,
                purpose=self._purpose,
                delegation_jti=self._delegation_jti,
            )
        except PlatformError:
            raise
        except Exception as exc:
            raise UpstreamError(
                "UPSTREAM_UNAVAILABLE", "Secret Lease 申请失败", status_code=503
            ) from exc
        base_url = grant.base_url or spec.base_url or ""
        if not base_url:
            raise UpstreamError(
                "MODEL_CONFIG_INVALID", "Provider base_url 缺失", status_code=422
            )
        return ProviderCredentials(
            api_protocol=_resolve_protocol(grant.api_protocol, spec.api_protocol),
            base_url=base_url,
            api_key=grant.secret_value,
        )


def _resolve_protocol(grant_protocol: str | None, spec_protocol: str | None) -> str:
    """租约响应 protocol 优先；两者都为空时按 OpenAI 兼容默认（不静默猜测模型能力）。"""
    raw = (grant_protocol or spec_protocol or "OPENAI_COMPATIBLE").strip().upper()
    if raw in ("OPENAI", "OPENAI_COMPATIBLE", "AZURE_OPENAI"):
        return "OPENAI_COMPATIBLE"
    if raw in ("ANTHROPIC", "ANTHROPIC_COMPATIBLE"):
        return "ANTHROPIC_COMPATIBLE"
    return raw


__all__ = ["SecretLeaseCredentialResolver"]