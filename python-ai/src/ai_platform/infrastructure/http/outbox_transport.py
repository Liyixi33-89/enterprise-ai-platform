"""Outbox 事实的受控 HTTP 补报实现（infrastructure 层；CONTRACT-008 §18 / PRD-16 §9.4）。

投递目标：Java {@code POST /internal/v1/runtime-events}（MQ 不可用时的受控补报路径）。
服务身份断言：以 java-platform 身份签发（格式 base64url(json).hex(hmac_sha256)）。
⚠️ 投递至少一次：失败抛异常由 Relay 记 RETRY_WAIT/DEAD；重复由 Java Inbox 去重。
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
from ai_platform.core.service_identity import SERVICE_ASSERTION_HEADER

DEFAULT_JAVA_BASE_URL = "http://127.0.0.1:8080"


class OutboxHttpTransport:
    """{@code OutboxTransport} 的 HTTP 实现（Java runtime-events 补报）。"""

    def __init__(self, settings: Settings, *, base_url: str | None = None) -> None:
        base = (base_url or DEFAULT_JAVA_BASE_URL).rstrip("/")
        parsed = urlparse(base)
        if parsed.scheme not in ("http", "https") or not parsed.netloc:
            raise ValueError("java-platform baseUrl must be a valid http(s) URL")
        self._base_url = base
        self._secret = settings.service_identity_secret
        self._environment = settings.environment
        timeout = settings.model_timeout_seconds
        self._timeout = timeout if timeout > 0 else 5.0

    def publish(self, payload_json: dict[str, Any], tenant_id: int) -> None:
        """投递 RunStatusChanged 等事实信封（event-envelope.schema.json 全文）。"""
        if not self._secret:
            raise RuntimeError("service identity secret not configured（无法签发服务身份断言）")
        envelope = dict(payload_json)
        event_id = str(envelope.get("eventId", ""))
        schema_version = str(envelope.get("schemaVersion", "1.0"))
        event_type = str(envelope.get("type", "RunStatusChanged"))
        producer = str(envelope.get("producer", "python-ai-engine"))
        body = {
            "eventId": event_id,
            "schemaVersion": schema_version,
            "eventType": event_type,
            "producer": producer,
            "payload": envelope,
        }
        assertion = self._sign(tenant_id)
        response = httpx.post(
            f"{self._base_url}/internal/v1/runtime-events",
            json=body,
            headers={SERVICE_ASSERTION_HEADER: assertion},
            timeout=self._timeout,
        )
        if response.status_code not in (200, 201, 202):
            raise RuntimeError(f"runtime-events rejected status={response.status_code}")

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


__all__ = ["DEFAULT_JAVA_BASE_URL", "OutboxHttpTransport"]