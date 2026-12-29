"""检索记录仓储的 SQLAlchemy 实现（infrastructure 层；实现 modules 端口）。

表归属：``retrieval_record`` ∈ ai_engine_db（DB-010；DEC-RAG-016 独立检索 execution_id NULL）。
只依赖 core 与 infrastructure（不 import modules）；由 apps 装配根注入。
"""

from __future__ import annotations

from sqlalchemy import select
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session, sessionmaker

from ai_platform.core.rag import RetrievalRecordData
from ai_platform.infrastructure.db.models import RetrievalRecord
from ai_platform.infrastructure.db.session import session_factory


class SqlAlchemyRetrievalRepository:
    """``retrieval_record`` 读写（按 tenant 隔离）。

    ``retrievalRunId`` 即表主键（BIGSERIAL id）的字符串形式；
    ``evidenceIds`` 列存 ``{"evidenceMap": [...]}``（指针，不含正文副本，DEC-RAG-017）。
    """

    def __init__(self, factory: sessionmaker[Session]) -> None:
        self._session_factory = factory

    def save(self, record: RetrievalRecordData) -> RetrievalRecordData:
        with self._session_factory() as session:
            execution_id: int | None = record.execution_id
            row = RetrievalRecord(
                tenant_id=record.tenant_id,
                execution_id=execution_id,
                platform_kb_id=record.platform_kb_id,
                generation=record.generation,
                profile=record.profile,
                query_hash=record.query_hash,
                filter_summary=record.filter_summary,
                evidence_ids={
                    "evidenceMap": record.evidence_ids,
                    "status": record.status,
                },
                context_ref=record.context_ref,
                timings=record.timings,
            )
            session.add(row)
            session.commit()
            session.refresh(row)
            return to_data(row)

    def find(self, tenant_id: int, retrieval_run_id: str) -> RetrievalRecordData | None:
        try:
            row_id = int(retrieval_run_id)
        except (TypeError, ValueError):
            return None
        with self._session_factory() as session:
            row = session.scalars(
                select(RetrievalRecord).where(
                    RetrievalRecord.tenant_id == tenant_id,
                    RetrievalRecord.id == row_id,
                )
            ).first()
            return None if row is None else to_data(row)


def to_data(row: RetrievalRecord) -> RetrievalRecordData:
    evidence = row.evidence_ids if isinstance(row.evidence_ids, dict) else {}
    return RetrievalRecordData(
        retrieval_run_id=str(row.id),
        tenant_id=row.tenant_id,
        platform_kb_id=row.platform_kb_id,
        generation=row.generation,
        status=str(evidence.get("status", "OK")),
        profile=row.profile if isinstance(row.profile, dict) else {},
        query_hash=str(row.query_hash).strip(),
        filter_summary=row.filter_summary if isinstance(row.filter_summary, dict) else {},
        evidence_ids=list(evidence.get("evidenceMap", [])) if evidence else [],
        context_ref=row.context_ref or "",
        timings=row.timings if isinstance(row.timings, dict) else {},
        execution_id=row.execution_id,
    )


def build_retrieval_repository(engine: Engine) -> SqlAlchemyRetrievalRepository:
    return SqlAlchemyRetrievalRepository(session_factory(engine))


__all__ = [
    "SqlAlchemyRetrievalRepository",
    "build_retrieval_repository",
    "to_data",
]