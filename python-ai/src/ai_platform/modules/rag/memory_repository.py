"""检索记录内存仓储（dev/test 默认；生产由 SQLAlchemy 实现替换）。

仅存指针（Evidence Map / context_ref），不存正文（DEC-RAG-017/018）。
"""

from __future__ import annotations

from ai_platform.core.rag import RetrievalRecordData


class InMemoryRetrievalRepository:
    def __init__(self) -> None:
        self._records: dict[tuple[int, str], RetrievalRecordData] = {}
        self._seq = 0

    def save(self, record: RetrievalRecordData) -> RetrievalRecordData:
        self._seq += 1
        run_id = record.retrieval_run_id or str(self._seq)
        saved = RetrievalRecordData(
            retrieval_run_id=run_id,
            tenant_id=record.tenant_id,
            platform_kb_id=record.platform_kb_id,
            generation=record.generation,
            status=record.status,
            profile=record.profile,
            query_hash=record.query_hash,
            filter_summary=record.filter_summary,
            evidence_ids=record.evidence_ids,
            context_ref=record.context_ref,
            timings=record.timings,
            execution_id=record.execution_id,
        )
        self._records[(saved.tenant_id, run_id)] = saved
        return saved

    def find(self, tenant_id: int, retrieval_run_id: str) -> RetrievalRecordData | None:
        return self._records.get((tenant_id, retrieval_run_id))


__all__ = ["InMemoryRetrievalRepository"]