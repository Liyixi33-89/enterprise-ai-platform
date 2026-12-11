"""可信身份：前端不能自证 userId/tenantId。

生产模式必须提供 HMAC 签名断言（由网关或 BFF 签发）；
未配置密钥且未显式允许本地匿名时，一律拒绝请求（fail-closed）。
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import time
from dataclasses import dataclass
from typing import Any

from ai_platform.core.config import Settings
from ai_platform.core.errors import UnauthorizedError

ASSERTION_HEADER = "X-Identity-Assertion"


@dataclass(frozen=True, slots=True)
class TrustedPrincipal:
    tenant_id: int
    user_id: int
    roles: tuple[str, ...]
    trace_id: str

    def has_role(self, role: str) -> bool:
        return role in self.roles


def sign_assertion(payload: dict[str, Any], secret: str) -> str:
    """base64url(json).hmac_sha256hex，供网关与测试使用。"""
    body = json.dumps(payload, sort_keys=True, separators=(",", ":")).encode()
    signature = hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()
    return f"{base64.urlsafe_b64encode(body).decode()}.{signature}"


def verify_assertion(
    assertion: str, settings: Settings, *, now: float | None = None
) -> TrustedPrincipal:
    secret = settings.identity_signing_secret
    if not secret:
        raise UnauthorizedError("服务未配置身份签名密钥，拒绝受理")

    try:
        encoded, signature = assertion.rsplit(".", 1)
        body = base64.urlsafe_b64decode(encoded.encode())
    except (ValueError, TypeError) as exc:
        raise UnauthorizedError("身份断言格式非法") from exc

    expected = hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()
    if not hmac.compare_digest(expected, signature):
        raise UnauthorizedError("身份断言签名校验失败")

    try:
        payload = json.loads(body)
    except json.JSONDecodeError as exc:
        raise UnauthorizedError("身份断言格式非法") from exc

    expires_at = payload.get("exp")
    if not isinstance(expires_at, int):
        raise UnauthorizedError("身份断言缺少过期时间")
    current = time.time() if now is None else now
    if abs(current - expires_at) > settings.identity_max_skew_seconds:
        raise UnauthorizedError("身份断言已过期或时钟偏差过大")

    try:
        tenant_id = int(payload["tenantId"])
        user_id = int(payload["userId"])
        roles = tuple(str(r) for r in payload["roles"])
        trace_id = str(payload["traceId"])
    except (KeyError, TypeError, ValueError) as exc:
        raise UnauthorizedError("身份断言字段缺失") from exc

    if tenant_id <= 0 or user_id <= 0 or not trace_id:
        raise UnauthorizedError("身份断言取值非法")

    return TrustedPrincipal(tenant_id=tenant_id, user_id=user_id, roles=roles, trace_id=trace_id)


def local_principal(settings: Settings) -> TrustedPrincipal:
    """仅在明确允许的本地/测试环境使用，绝不用于生产。"""
    if not (settings.allow_anonymous_local and settings.environment in {"local", "test"}):
        raise UnauthorizedError("缺少身份断言")
    return TrustedPrincipal(tenant_id=1, user_id=1, roles=("ADMIN",), trace_id="local-trace")