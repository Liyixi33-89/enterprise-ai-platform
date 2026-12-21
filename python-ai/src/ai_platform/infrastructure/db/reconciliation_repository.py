"""对账事实读取的 SQLAlchemy 实现（infrastructure 层；实现 core 端口）。

表归属：engine_execution / engine_event ∈ ai_engine_db（DB-009）。只读查询，带 tenant_id。
分层：本文件只依赖 core 与 infrastructure（不 import modules）；用例编排
（ReconciliationService）在 modules 层、由 apps 装配根组合。
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import select
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session, sessionmaker

from ai_platform.core.reconciliation import EventFact, ExecutionSnapshot
from ai_platform.infrastructure.db.models import EngineEvent, EngineExecution
from ai_platform.infrastructure.db.session import session_factory


def _iso(value: datetime | None) -> str | None:
    if value is None:
        return None
    return value.isoformat()


class SqlAlchemyReconciliationFactReader:
    """{@code ReconciliationFactReader} 的 SQLAlchemy 实现。"""

    def __init__(self, factory: sessionmaker[Session]) -> None:
        self._session_factory = factory

    def latest_execution(self, tenant_id: int, run_id: int | None) -> ExecutionSnapshot | None:
        with self._session_factory() as session:
            stmt = select(EngineExecution).where(EngineExecution.tenant_id == tenant_id)
            if run_id is not None:
                stmt = stmt.where(EngineExecution.platform_run_id == run_id)
            row = session.scalars(stmt.order_by(EngineExecution.id.desc()).limit(1)).first()
            if row is None:
                return None
            return ExecutionSnapshot(
                executionId=row.id,
                platformRunId=row.platform_run_id,
                platformTaskId=row.platform_task_id,
                status=row.execution_status,
                lastEventSequence=row.last_event_sequence,
                manifestHash=row.manifest_hash,
                errorCode=row.error_code,
                startedAt=_iso(row.started_at),
                finishedAt=_iso(row.finished_at),
                updatedAt=_iso(row.updated_at),
            )

    def list_events(
        self,
        tenant_id: int,
        execution_id: int,
        cursor: int | None,
        limit: int,
    ) -> list[EventFact]:
        with self._session_factory() as session:
            stmt = select(EngineEvent).where(
                EngineEvent.tenant_id == tenant_id,
                EngineEvent.execution_id == execution_id,
            )
            if cursor is not None:
                stmt = stmt.where(EngineEvent.event_sequence > cursor)
            rows = session.scalars(stmt.order_by(EngineEvent.event_sequence).limit(limit)).all()
            return [
                EventFact(
                    eventId=row.id,
                    executionId=row.execution_id,
                    eventSeq=row.event_sequence,
                    eventType=row.event_type,
                    schemaVersion=row.event_schema_version,
                    payload=dict(row.event_payload),
                    occurredAt=row.occurred_at.isoformat(),
                )
                for row in rows
            ]


def build_reconciliation_reader(engine: Engine) -> SqlAlchemyReconciliationFactReader:
    """装配 root 使用：构造 SQLAlchemy 读者（再由 apps 包进 modules 的 ReconciliationService）。"""
    return SqlAlchemyReconciliationFactReader(session_factory(engine))


__all__ = [
    "SqlAlchemyReconciliationFactReader",
    "build_reconciliation_reader",
]