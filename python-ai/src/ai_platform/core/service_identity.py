"""服务身份断言校验（内部 API 入口；CONTRACT-003 §10）。

⚠️ 与 Java 侧 `ServiceIdentityVerifier` 的 HMAC 过渡方案对齐（mTLS 未落地前）：
格式 `base64url(json).hex(hmac_sha256)`，载荷字段
`serviceId / serviceType / environment / tenantId / exp`。

⚠️ 服务身份只证明「谁在调用」，**不替代**用户级 Delegation 授权（CONTRACT-003 §10.4）。
失败一律 403 SERVICE_IDENTITY_REJECTED（fail-closed）。
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import time
from dataclasses import dataclass

from ai_platform.core.config import Settings
from ai_platform.core.errors import PlatformError

SERVICE_ASSERTION_HEADER = "X-Service-Assertion"
TRUSTED_SERVICES = frozenset({"java-platform"})
ALLOWED_ENVIRONMENTS = frozenset({"production", "staging", "test", "local"})


@dataclass(frozen=True, slots=True)
class ServiceIdentity:
    service_id: str
    service_type: str
    environment: str
    tenant_id: int


def _rejected(reason: str) -> PlatformError:
    # 不向调用方泄露拒绝细节（仅服务端可记录 reason）
    del reason
    return PlatformError(
        "SERVICE_IDENTITY_REJECTED", "Service identity rejected.", status_code=403
    )


def verify_service_assertion(
    assertion: str | None,
    settings: Settings,
    *,
    now: float | None = None,
) -> ServiceIdentity:
    """校验服务身份断言；任何失败均抛 403 SERVICE_IDENTITY_REJECTED。"""
    secret = settings.service_identity_secret
    if not secret:
        raise _rejected("service identity secret not configured")
    if not assertion or "." not in assertion:
        raise _rejected("missing service assertion")
    try:
        encoded, signature = assertion.rsplit(".", 1)
        body = base64.urlsafe_b64decode(encoded.encode())
    except (ValueError, TypeError) as exc:
        raise _rejected("malformed assertion body") from exc

    expected = hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()
    if not hmac.compare_digest(expected, signature):
        raise _rejected("signature mismatch")

    try:
        payload = json.loads(body)
    except (json.JSONDecodeError, UnicodeDecodeError) as exc:
        raise _rejected("malformed assertion payload") from exc

    service_id = payload.get("serviceId")
    service_type = payload.get("serviceType")
    environment = payload.get("environment")
    exp = payload.get("exp")
    tenant_id = payload.get("tenantId")

    if service_id not in TRUSTED_SERVICES:
        raise _rejected("untrusted service")
    if service_type != "internal-service":
        raise _rejected("invalid service type")
    if environment not in ALLOWED_ENVIRONMENTS or environment != settings.environment:
        raise _rejected("environment mismatch")
    if not isinstance(exp, int):
        raise _rejected("missing expiry")
    current = time.time() if now is None else now
    if current > exp or abs(current - exp) > settings.service_identity_max_skew_seconds + 60:
        raise _rejected("assertion expired")
    if not isinstance(tenant_id, int) or tenant_id < 0:
        raise _rejected("tenant context missing")

    return ServiceIdentity(
        service_id=service_id,
        service_type=service_type,
        environment=environment,
        tenant_id=tenant_id,
    )


__all__ = [
    "ALLOWED_ENVIRONMENTS",
    "SERVICE_ASSERTION_HEADER",
    "TRUSTED_SERVICES",
    "ServiceIdentity",
    "verify_service_assertion",
]