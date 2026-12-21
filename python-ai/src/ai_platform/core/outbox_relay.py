"""Python Outbox Relay 端口（core 契约；CONTRACT-008 §18 / Workflow与异步任务设计 §4）。

engine_outbox 事实（ExecutionStarted / ExecutionProgressed / ExecutionSucceeded …）由
Relay 发布到 Java；MQ 不可用时不丢弃（PENDING/RETRY_WAIT 保留），由受控补报路径兜底。
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime
from typing import Any, Protocol


@dataclass(frozen=True, slots=True)
class PendingOutbox:
    """待发布 outbox 记录（engine_outbox 行）。"""

    message_id: str
    tenant_id: int
    message_type: str
    payload_json: dict[str, Any]
    payload_hash: str
    topic_code: str
    partition_key: str | None
    attempt_count: int
    max_attempts: int
    lease_owner: str | None
    lease_until: datetime | None
    fencing_token: int


class OutboxStore(Protocol):
    """Outbox 存储端口（infrastructure 提供 SQLAlchemy 实现）。"""

    def list_pending(self, now: datetime, limit: int = 50) -> list[PendingOutbox]: ...

    def mark_published(self, message_id: str, fencing_token: int, now: datetime) -> bool: ...

    def mark_failed(
        self,
        message_id: str,
        fencing_token: int,
        error_code: str,
        next_retry_at: datetime,
        now: datetime,
    ) -> bool: ...


__all__ = ["OutboxStore", "PendingOutbox"]