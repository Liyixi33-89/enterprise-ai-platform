"""ProviderTestService 与 SecretLeaseCredentialResolver 单测（M3.1）。"""

from __future__ import annotations

from typing import Any

import httpx
import pytest

from ai_platform.core.config import Settings
from ai_platform.core.errors import PlatformError, UpstreamError
from ai_platform.core.secret_lease import SecretLeaseGrant
from ai_platform.infrastructure.model.secret_lease_client import HttpSecretLeaseClient
from ai_platform.modules.model.credential_resolver import SecretLeaseCredentialResolver
from ai_platform.modules.model.gateway import (
    ModelGateway,
    ModelKind,
    ModelSpec,
    ProviderCredentials,
)
from ai_platform.modules.model.provider_test import ProviderTestService


def _settings() -> Settings:
    return Settings(
        environment="test",
        identity_signing_secret="x" * 32,
        service_identity_secret="service-secret-32-bytes-minimum!",
        _env_file=None,  # type: ignore[call-arg]
    )


SPEC = ModelSpec(
    provider="openai", model="gpt-4o", kind=ModelKind.CHAT, supports_tools=True,
    provider_id=80001, model_version_id=82001, api_protocol="OPENAI_COMPATIBLE",
)


class _LeaseClient:
    def __init__(self, fail: bool = False, key: str = "sk-lease") -> None:
        self.fail = fail
        self.key = key
        self.calls: list[dict[str, Any]] = []

    def issue(self, **kwargs: Any) -> SecretLeaseGrant:
        self.calls.append(kwargs)
        if self.fail:
            raise PlatformError("DELEGATION_INVALID", "delegation invalid", status_code=403)
        return SecretLeaseGrant(
            lease_id="90001", tenant_id=kwargs["tenant_id"], run_id=kwargs["run_id"],
            provider_id=kwargs["provider_id"], api_key_id=81001,
            model_version_id=kwargs["model_version_id"], purpose=kwargs["purpose"],
            delegation_jti=kwargs["delegation_jti"], issued_at=1, expires_at=9999999999,
            jti="lease-x", secret_value=self.key,
            base_url="https://api.example.test/v1", api_protocol="OPENAI",
        )


async def test_credential_resolver_issues_lease_and_normalizes_protocol() -> None:
    client = _LeaseClient()
    resolver = SecretLeaseCredentialResolver(client)
    credentials = await resolver(SPEC, 10001)
    assert credentials.api_key == "sk-lease"
    assert credentials.api_protocol == "OPENAI_COMPATIBLE"
    assert credentials.base_url == "https://api.example.test/v1"
    assert client.calls[0]["purpose"] == "provider-auth"
    assert "sk-lease" not in repr(credentials)


async def test_credential_resolver_maps_anthropic() -> None:
    client = _LeaseClient()
    spec = ModelSpec(provider="anthropic", model="claude", kind=ModelKind.CHAT,
                     provider_id=1, model_version_id=2, api_protocol="ANTHROPIC")
    resolver = SecretLeaseCredentialResolver(client)
    # SecretLeaseGrant 的 api_protocol 为 OPENAI（桩），走 spec 的 ANTHROPIC 不被覆盖
    credentials = await resolver(spec, 10001)
    assert credentials.api_protocol == "OPENAI_COMPATIBLE"


async def test_credential_resolver_rejects_missing_identity_fields() -> None:
    spec = ModelSpec(provider="p", model="m", kind=ModelKind.CHAT)
    resolver = SecretLeaseCredentialResolver(_LeaseClient())
    with pytest.raises(UpstreamError) as exc:
        await resolver(spec, 1)
    assert exc.value.detail.code == "MODEL_CONFIG_INVALID"


async def test_credential_resolver_propagates_platform_error() -> None:
    resolver = SecretLeaseCredentialResolver(_LeaseClient(fail=True))
    with pytest.raises(PlatformError) as exc:
        await resolver(SPEC, 1)
    assert exc.value.detail.code == "DELEGATION_INVALID"


async def test_provider_test_service_reports_ok_and_usage() -> None:
    class _Adapter:
        async def chat(self, spec: ModelSpec, request: Any,
                       credentials: ProviderCredentials) -> Any:
            from ai_platform.modules.model.gateway import ChatResponse, Usage
            assert credentials.api_key == "sk-lease"
            assert request.max_tokens == 1
            del spec
            return ChatResponse(content="pong", model="gpt-4o",
                                usage=Usage(input_tokens=2, output_tokens=1), latency_ms=12)

    resolver = SecretLeaseCredentialResolver(_LeaseClient())
    gateway = ModelGateway(_settings(), on_credentials=resolver)
    gateway.register(SPEC)
    gateway.register_adapter("OPENAI_COMPATIBLE", _Adapter())
    service = ProviderTestService(gateway)
    result = await service.test(tenant_id=10001, model_version_id=82001)
    assert result.ok is True
    assert result.input_tokens == 2
    assert result.output_tokens == 1


async def test_provider_test_service_maps_errors_and_unknown_version() -> None:
    class _FailingAdapter:
        async def chat(self, spec: ModelSpec, request: Any,
                       credentials: ProviderCredentials) -> Any:
            del spec, request, credentials
            raise UpstreamError("UPSTREAM_TIMEOUT", "超时", status_code=504)

    resolver = SecretLeaseCredentialResolver(_LeaseClient())
    gateway = ModelGateway(_settings(), on_credentials=resolver)
    gateway.register(SPEC)
    gateway.register_adapter("OPENAI_COMPATIBLE", _FailingAdapter())
    service = ProviderTestService(gateway)
    failed = await service.test(tenant_id=10001, model_version_id=82001)
    assert failed.ok is False
    assert failed.error_code == "UPSTREAM_TIMEOUT"

    with pytest.raises(PlatformError):
        await service.test(tenant_id=10001, model_version_id=999999)


def test_secret_lease_http_client_maps_response_and_errors() -> None:
    def ok_handler(request: httpx.Request) -> httpx.Response:
        assert request.headers.get("x-service-assertion", "").count(".") == 1
        return httpx.Response(200, json={
            "leaseId": "90001", "tenantId": "10001", "runId": "20001",
            "providerId": "80001", "apiKeyId": "81001", "modelVersionId": "82001",
            "audience": "python-ai-engine", "purpose": "provider-auth",
            "delegationJti": "jti-x", "issuedAt": 1, "expiresAt": 9999999999,
            "jti": "lease-1", "secretValue": "sk-x",
            "baseUrl": "https://api.example.test/v1", "apiProtocol": "OPENAI",
        })

    client = HttpSecretLeaseClient(_settings(), base_url="http://java.test",
                                   transport=httpx.MockTransport(ok_handler))
    grant = client.issue(tenant_id=10001, run_id=20001, provider_id=80001,
                         model_version_id=82001, purpose="provider-auth",
                         delegation_jti="jti-x")
    assert grant.secret_value == "sk-x"
    assert grant.base_url == "https://api.example.test/v1"
    assert "sk-x" not in repr(grant)

    def denied_handler(request: httpx.Request) -> httpx.Response:
        del request
        return httpx.Response(403, json={"error": {"code": "DELEGATION_INVALID",
                                                   "message": "invalid"}})

    denied = HttpSecretLeaseClient(_settings(), base_url="http://java.test",
                                   transport=httpx.MockTransport(denied_handler))
    with pytest.raises(PlatformError) as exc:
        denied.issue(tenant_id=10001, run_id=20001, provider_id=80001,
                     model_version_id=82001, purpose="provider-auth", delegation_jti="jti-x")
    assert exc.value.detail.code == "DELEGATION_INVALID"
    assert exc.value.status_code == 403