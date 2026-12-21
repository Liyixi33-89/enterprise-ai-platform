"""engine_outbox 的 SQLAlchemy 实现（infrastructure 层；实现 core 端口）。

表归属：engine_outbox ∈ ai_engine_db（DB-011）。Relay 只发布 Python 产生的执行事实
（ARCH-005 §3.3：不得把 Java 产生的业务事实写入 Python Outbox）。

⚠️ 发布租约：CLAIMED 且租约到期的消息可被其他 Relay 抢占（fencing_token 递增）；
旧 Relay 发布成功后 CAS 失败，不覆盖新 owner 状态。
"""

from __future__ import annotations

import uuid
from datetime import UTC, datetime

from sqlalchemy import select, update
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session, sessionmaker

from ai_platform.core.outbox_relay import PendingOutbox
from ai_platform.infrastructure.db.models import EngineOutbox
from ai_platform.infrastructure.db.session import session_factory


def _as_utc(value: datetime | None) -> datetime | None:
    if value is None:
        return None
    if value.tzinfo is None:
        return value.replace(tzinfo=UTC)
    return value.astimezone(UTC)


class SqlAlchemyOutboxStore:
    """{@code OutboxStore} 的 SQLAlchemy 实现。"""

    def __init__(self, factory: sessionmaker[Session]) -> None:
        self._session_factory = factory

    def list_pending(self, now: datetime, limit: int = 50) -> list[PendingOutbox]:
        """待发布消息：PENDING；RETRY_WAIT 且 next_retry_at 已到；CLAIMED 且租约过期。"""
        with self._session_factory() as session:
            rows = session.scalars(
                select(EngineOutbox)
                .where(
                    EngineOutbox.status.in_(("PENDING", "RETRY_WAIT", "CLAIMED"))
                )
                .order_by(EngineOutbox.priority, EngineOutbox.occurred_at, EngineOutbox.id)
                .limit(limit * 2)
            ).all()
            out: list[PendingOutbox] = []
            for row in rows:
                status = row.status
                next_retry = _as_utc(row.next_retry_at)
                lease_until = _as_utc(row.lease_until)
                eligible = (
                    status == "PENDING"
                    or (status == "RETRY_WAIT" and (next_retry is None or next_retry <= now))
                    or (status == "CLAIMED" and lease_until is not None and lease_until < now)
                )
                if not eligible:
                    continue
                out.append(
                    PendingOutbox(
                        message_id=str(row.message_id),
                        tenant_id=row.tenant_id,
                        message_type=row.message_type,
                        payload_json=dict(row.payload_json),
                        payload_hash=row.payload_hash,
                        topic_code=row.topic_code,
                        partition_key=row.partition_key,
                        attempt_count=row.attempt_count,
                        max_attempts=row.max_attempts,
                        lease_owner=row.lease_owner,
                        lease_until=lease_until,
                        fencing_token=row.fencing_token,
                    )
                )
                if len(out) >= limit:
                    break
            return out

    def mark_published(self, message_id: str, fencing_token: int, now: datetime) -> bool:
        mid = uuid.UUID(str(message_id))
        with self._session_factory() as session:
            result = session.execute(
                update(EngineOutbox)
                .where(
                    EngineOutbox.message_id == mid,
                    EngineOutbox.fencing_token == fencing_token,
                    EngineOutbox.status.in_(("PENDING", "CLAIMED", "RETRY_WAIT", "PUBLISHING")),
                )
                .values(
                    status="PUBLISHED",
                    published_at=now,
                    attempt_count=EngineOutbox.attempt_count + 1,
                    lease_owner=None,
                    lease_until=None,
                    updated_at=now,
                )
            )
            session.commit()
            rowcount: int = int(getattr(result, "rowcount", 0) or 0)
            return rowcount == 1

    def mark_failed(
        self,
        message_id: str,
        fencing_token: int,
        error_code: str,
        next_retry_at: datetime,
        now: datetime,
    ) -> bool:
        mid = uuid.UUID(str(message_id))
        with self._session_factory() as session:
            row = session.scalars(
                select(EngineOutbox).where(EngineOutbox.message_id == mid)
            ).first()
            if row is None or row.fencing_token != fencing_token:
                return False
            new_status = (
                "DEAD" if row.attempt_count + 1 >= row.max_attempts else "RETRY_WAIT"
            )
            session.execute(
                update(EngineOutbox)
                .where(EngineOutbox.message_id == mid, EngineOutbox.fencing_token == fencing_token)
                .values(
                    status=new_status,
                    attempt_count=EngineOutbox.attempt_count + 1,
                    next_retry_at=next_retry_at if new_status == "RETRY_WAIT" else None,
                    last_error_code=error_code,
                    lease_owner=None,
                    lease_until=None,
                    updated_at=now,
                )
            )
            session.commit()
            return True


def build_outbox_store(engine: Engine) -> SqlAlchemyOutboxStore:
    return SqlAlchemyOutboxStore(session_factory(engine))


__all__ = ["SqlAlchemyOutboxStore", "build_outbox_store"]