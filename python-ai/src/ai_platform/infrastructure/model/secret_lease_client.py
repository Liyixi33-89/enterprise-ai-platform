"""Java Secret Lease HTTP 客户端（infrastructure 层；CONTRACT-013 §11）。

`POST {java-base}/internal/v1/secret-leases`，服务身份断言 `X-Service-Assertion`（java-platform）。
响应必须 no-store：不缓存响应体，不把 secretValue 写入日志。
失败映射：403 → ACCESS_DENIED / SERVICE_IDENTITY_REJECTED / DELEGATION_INVALID 等
（Java 返回码在 error.code 内，原样保留为 PlatformError.code）。
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import time
from typing import Any
from urllib.parse import urlparse

import httpx

from ai_platform.core.config import Settings
from ai_platform.core.errors import PlatformError, UnauthorizedError
from ai_platform.core.secret_lease import SecretLeaseGrant
from ai_platform.core.service_identity import SERVICE_ASSERTION_HEADER

DEFAULT_JAVA_BASE_URL = "http://127.0.0.1:8080"


class HttpSecretLeaseClient:
    """{@code SecretLeaseClient} 的 HTTP 实现（Python → Java 内部 API）。"""

    def __init__(
        self,
        settings: Settings,
        *,
        base_url: str | None = None,
        transport: httpx.BaseTransport | None = None,
    ) -> None:
        base = (base_url or DEFAULT_JAVA_BASE_URL).rstrip("/")
        parsed = urlparse(base)
        if parsed.scheme not in ("http", "https") or not parsed.netloc:
            raise ValueError("java-platform baseUrl must be a valid http(s) URL")
        self._base_url = base
        self._secret = settings.service_identity_secret
        self._environment = settings.environment
        self._timeout = 5.0
        self._transport = transport

    def issue(
        self,
        *,
        tenant_id: int,
        run_id: int,
        provider_id: int,
        model_version_id: int,
        purpose: str,
        delegation_jti: str,
    ) -> SecretLeaseGrant:
        if not self._secret:
            raise UnauthorizedError("service identity secret not configured")
        body: dict[str, Any] = {
            "tenantId": str(tenant_id),
            "runId": str(run_id),
            "providerId": str(provider_id),
            "modelVersionId": str(model_version_id),
            "purpose": purpose,
            "delegationJti": delegation_jti,
            "requestId": f"req-{int(time.time() * 1000)}",
        }
        headers = {SERVICE_ASSERTION_HEADER: self._sign(tenant_id)}
        try:
            with httpx.Client(timeout=self._timeout, transport=self._transport) as client:
                response = client.post(
                    f"{self._base_url}/internal/v1/secret-leases", json=body, headers=headers
                )
        except httpx.TimeoutException as exc:
            raise PlatformError(
                "UPSTREAM_TIMEOUT", "Secret lease service timeout", status_code=504
            ) from exc
        except httpx.HTTPError as exc:
            raise PlatformError("UPSTREAM_UNAVAILABLE", "Secret lease service unavailable",
                                status_code=503) from exc
        if response.status_code != 200:
            raise _error_from_response(response)
        data = response.json()
        return _grant_from_json(data)

    def _sign(self, tenant_id: int) -> str:
        payload = {
            "serviceId": "java-platform",
            "serviceType": "internal-service",
            "environment": self._environment,
            "tenantId": tenant_id,
            "exp": int(time.time()) + 120,
        }
        raw = json.dumps(payload, sort_keys=True, separators=(",", ":")).encode()
        signature = hmac.new(self._secret.encode(), raw, hashlib.sha256).hexdigest()
        return base64.urlsafe_b64encode(raw).decode() + "." + signature


def _error_from_response(response: httpx.Response) -> PlatformError:
    code = "UPSTREAM_UNAVAILABLE"
    message = "Secret lease request failed"
    try:
        data = response.json()
        if isinstance(data, dict):
            error = data.get("error")
            if isinstance(error, dict):
                code = str(error.get("code") or code)
                message = str(error.get("message") or message)
    except ValueError:
        pass
    return PlatformError(code, message, status_code=response.status_code)


def _grant_from_json(data: dict[str, Any]) -> SecretLeaseGrant:
    def _int(key: str) -> int:
        try:
            return int(str(data.get(key) or 0))
        except ValueError:
            return 0

    api_key_raw = data.get("apiKeyId")
    api_key_id: int | None
    try:
        api_key_id = int(str(api_key_raw)) if api_key_raw is not None else None
    except (TypeError, ValueError):
        api_key_id = None
    return SecretLeaseGrant(
        lease_id=str(data.get("leaseId") or ""),
        tenant_id=_int("tenantId"),
        run_id=_int("runId"),
        provider_id=_int("providerId"),
        api_key_id=api_key_id,
        model_version_id=_int("modelVersionId"),
        purpose=str(data.get("purpose") or ""),
        delegation_jti=str(data.get("delegationJti") or ""),
        issued_at=_int("issuedAt"),
        expires_at=_int("expiresAt"),
        jti=str(data.get("jti") or ""),
        secret_value=str(data.get("secretValue") or ""),
        base_url=data.get("baseUrl") if isinstance(data.get("baseUrl"), str) else None,
        api_protocol=data.get("apiProtocol") if isinstance(data.get("apiProtocol"), str) else None,
    )


__all__ = ["DEFAULT_JAVA_BASE_URL", "HttpSecretLeaseClient"]