"""Python Outbox Relay（modules 层；M2.1）。

职责：读取 engine_outbox 待发布事实（RunStatusChanged 等），经受控 HTTP 补报路径
投递到 Java {@code POST /internal/v1/runtime-events}（服务身份断言 java-platform）。
MQ 不可用时由本 Relay 受控补报；投递至少一次，重复由 Java Inbox 去重。

⚠️ 只依赖 core 端口与标准库（分层契约：modules 不依赖 infrastructure）。
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from typing import Any, Protocol

from ai_platform.core.outbox_relay import OutboxStore

DEFAULT_LEASE_SECONDS = 30
MAX_BACKOFF_SECONDS = 300


class OutboxTransport(Protocol):
    """Outbox 事实投递端口（infrastructure 提供 HTTP 实现）。"""

    def publish(self, payload_json: dict[str, Any], tenant_id: int) -> None: ...


@dataclass(frozen=True, slots=True)
class RelayReport:
    published: int = 0
    failed: int = 0
    dead: int = 0

    def to_dict(self) -> dict[str, int]:
        return {"published": self.published, "failed": self.failed, "dead": self.dead}


class OutboxRelay:
    """发布引擎事实到 Java（至少一次；失败退避；达到 max_attempts 转 DEAD）。"""

    def __init__(
        self,
        store: OutboxStore,
        transport: OutboxTransport,
        *,
        relay_id: str = "python-outbox-relay",
        limit: int = 50,
        lease_seconds: int = DEFAULT_LEASE_SECONDS,
    ) -> None:
        self._store = store
        self._transport = transport
        self._relay_id = relay_id
        self._limit = max(1, min(limit, 200))
        self._lease = timedelta(seconds=lease_seconds)

    def run_once(self, now: datetime | None = None) -> RelayReport:
        current = datetime.now(UTC) if now is None else now
        published = 0
        failed = 0
        dead = 0
        for message in self._store.list_pending(current, self._limit):
            try:
                self._transport.publish(message.payload_json, message.tenant_id)
            except Exception as exc:
                backoff = min(
                    MAX_BACKOFF_SECONDS,
                    5 * (2 ** max(0, min(message.attempt_count, 6))),
                )
                next_retry = current + timedelta(seconds=backoff)
                self._store.mark_failed(
                    message.message_id,
                    message.fencing_token,
                    error_code=type(exc).__name__,
                    next_retry_at=next_retry,
                    now=current,
                )
                if message.attempt_count + 1 >= message.max_attempts:
                    dead += 1
                else:
                    failed += 1
                continue
            if self._store.mark_published(message.message_id, message.fencing_token, current):
                published += 1
        return RelayReport(published=published, failed=failed, dead=dead)


__all__ = [
    "DEFAULT_LEASE_SECONDS",
    "MAX_BACKOFF_SECONDS",
    "OutboxRelay",
    "OutboxTransport",
    "RelayReport",
]