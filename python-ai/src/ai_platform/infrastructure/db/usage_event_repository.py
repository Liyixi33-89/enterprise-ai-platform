"""Raw Usage 事实仓储（ai_engine_db.engine_usage_event；CONTRACT-009；M7.1）。

职责：ModelGateway 每次真实模型调用产出一条 Raw Usage 事实（append-only）。
幂等：``(tenant_id, call_id, attempt_no)`` 唯一（**逐 attempt** 记录，不是按 run 汇总）。

⚠️ 金额不在此层计算（费用由 Java 侧按价格版本归集 → ai_usage_record）；
本表只存 token 事实与 usage_source（PROVIDER_REPORTED / ESTIMATED / UNKNOWN）。
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import UTC, datetime
from typing import Any

from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session, sessionmaker

from ai_platform.infrastructure.db.models import EngineUsageEvent


@dataclass(frozen=True, slots=True)
class UsageEventFact:
    """一条 Raw Usage 事实（对外只读视图）。"""

    usage_event_id: int
    tenant_id: int
    execution_id: int
    call_id: str
    attempt_no: int
    model_version_id: int
    usage_source: str
    input_tokens: int | None
    output_tokens: int | None
    total_tokens: int | None
    occurred_at: datetime


class SqlAlchemyUsageEventStore:
    """engine_usage_event 的 SQLAlchemy 实现（幂等写入 + 按 execution 查询）。"""

    def __init__(self, factory: sessionmaker[Session]) -> None:
        self._factory = factory

    # ----------------------------------------------------------------- write

    def record(
        self,
        *,
        tenant_id: int,
        execution_id: int,
        call_id: str,
        attempt_no: int,
        model_version_id: int,
        usage_source: str,
        input_tokens: int | None,
        output_tokens: int | None,
        total_tokens: int | None = None,
        provider_request_id: str | None = None,
        step_id: int | None = None,
        attempt_id: int | None = None,
        provider_usage_json: dict[str, Any] | None = None,
        occurred_at: datetime | None = None,
    ) -> tuple[UsageEventFact, bool]:
        """幂等写入一条 usage 事实（同 call_id+attempt_no 重复 → 返回既有记录）。

        ⚠️ 逐 attempt：不同 attempt_no 是不同事实（重试会产生新的费用事实）。
        """
        if attempt_no <= 0:
            from ai_platform.core.errors import ValidationError

            raise ValidationError("COMMON_INVALID_ARGUMENT", "attempt_no 必须 > 0")
        if usage_source not in ("PROVIDER_REPORTED", "ESTIMATED", "UNKNOWN"):
            from ai_platform.core.errors import ValidationError

            raise ValidationError("COMMON_INVALID_ARGUMENT", f"usage_source 非法: {usage_source}")
        now = occurred_at or datetime.now(UTC)
        with self._factory() as session:
            existing = session.scalars(
                select(EngineUsageEvent).where(
                    EngineUsageEvent.tenant_id == tenant_id,
                    EngineUsageEvent.call_id == call_id,
                    EngineUsageEvent.attempt_no == attempt_no,
                )
            ).first()
            if existing is not None:
                return self._fact(existing), False
            row_id = self._next_id(session)
            row = EngineUsageEvent(
                id=row_id,
                tenant_id=tenant_id,
                execution_id=execution_id,
                step_id=step_id,
                attempt_id=attempt_id,
                call_id=call_id,
                attempt_no=attempt_no,
                provider_request_id=provider_request_id,
                model_version_id=model_version_id,
                usage_source=usage_source,
                input_tokens=input_tokens,
                output_tokens=output_tokens,
                cached_input_tokens=None,
                total_tokens=total_tokens
                if total_tokens is not None
                else ((input_tokens or 0) + (output_tokens or 0)),
                provider_usage_json=provider_usage_json,
                occurred_at=now,
            )
            session.add(row)
            try:
                session.commit()
            except IntegrityError:
                session.rollback()
                again = session.scalars(
                    select(EngineUsageEvent).where(
                        EngineUsageEvent.tenant_id == tenant_id,
                        EngineUsageEvent.call_id == call_id,
                        EngineUsageEvent.attempt_no == attempt_no,
                    )
                ).first()
                if again is not None:
                    return self._fact(again), False
                raise
            return self._fact(row), True

    # ------------------------------------------------------------------ read

    def list_by_execution(self, tenant_id: int, execution_id: int) -> list[UsageEventFact]:
        with self._factory() as session:
            rows = session.scalars(
                select(EngineUsageEvent)
                .where(
                    EngineUsageEvent.tenant_id == tenant_id,
                    EngineUsageEvent.execution_id == execution_id,
                )
                .order_by(EngineUsageEvent.id)
            ).all()
        return [self._fact(r) for r in rows]

    # --------------------------------------------------------------- helpers

    @staticmethod
    def _fact(row: EngineUsageEvent) -> UsageEventFact:
        return UsageEventFact(
            usage_event_id=int(row.id),
            tenant_id=int(row.tenant_id),
            execution_id=int(row.execution_id),
            call_id=row.call_id,
            attempt_no=int(row.attempt_no),
            model_version_id=int(row.model_version_id),
            usage_source=row.usage_source,
            input_tokens=row.input_tokens,
            output_tokens=row.output_tokens,
            total_tokens=row.total_tokens,
            occurred_at=row.occurred_at,
        )

    @staticmethod
    def _next_id(session: Session) -> int:
        current = session.scalars(
            select(EngineUsageEvent.id).order_by(EngineUsageEvent.id.desc())
        ).first()
        return 1 if current is None else int(current) + 1


def build_usage_event_store(engine: Any) -> SqlAlchemyUsageEventStore:
    from ai_platform.infrastructure.db.session import session_factory

    return SqlAlchemyUsageEventStore(session_factory(engine))


__all__ = ["SqlAlchemyUsageEventStore", "UsageEventFact", "build_usage_event_store"]