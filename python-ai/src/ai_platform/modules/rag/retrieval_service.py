"""检索服务：编排 RetrievalPipeline + 检索记录落库（M4.2；CONTRACT-012）。

- 独立检索 ``execution_id`` 为 NULL，不伪造、不建通用任务（DEC-RAG-016）；
- 检索记录持久化：``generation`` / ``profile`` / ``query_hash`` / ``filter_summary`` /
  ``evidence_ids``（Evidence Map 指针）/ ``context_ref``（context hash 引用，不存全文）/
  ``timings`` —— 对应 ``retrieval_record`` 表（DEC-RAG-017/018）；
- 只依赖 core 与 modules（存储经仓储端口，infrastructure 实现）。
"""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass, field
from typing import Any, Protocol

from ai_platform.core.errors import PlatformError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.core.rag import RetrievalRecordData
from ai_platform.modules.rag.mandatory_filter import (
    build_mandatory_filter,
    parse_metadata_filter,
)
from ai_platform.modules.rag.pipeline import (
    Citation,
    CitationVerification,
    RetrievalCandidate,
    RetrievalOutcome,
    RetrievalPipeline,
)


class RetrievalRecordRepository(Protocol):
    """检索记录仓储端口（infrastructure 实现：SQLAlchemy / 内存测试）。"""

    def save(self, record: RetrievalRecordData) -> RetrievalRecordData: ...

    def find(self, tenant_id: int, retrieval_run_id: str) -> RetrievalRecordData | None: ...


@dataclass(slots=True)
class RetrievalRequest:
    """内部检索请求（Java 已生成 Mandatory Filter 输入：授权文档/版本/代次/epoch）。"""

    tenant_id: int
    user_id: int
    roles: tuple[str, ...]
    knowledge_base_id: int
    generation_id: str
    query: str
    authorized_document_ids: list[str]
    authorized_document_version_ids: list[str]
    authorization_epoch: int
    acl_subjects: tuple[str, ...] = ()
    metadata_filter: dict[str, Any] | None = None
    top_k: int | None = None
    model_context_window: int = 8192
    user_tokens: int = 64
    history_tokens: int = 0
    tool_tokens: int = 0
    execution_id: int | None = None
    mode: str = "execute"
    extra: dict[str, Any] = field(default_factory=dict)


class RetrievalService:
    """检索用例（执行 + 查询 + 引用核验）。"""

    def __init__(
        self,
        repository: RetrievalRecordRepository,
        pipeline: RetrievalPipeline | None = None,
    ) -> None:
        self._repository = repository
        self._pipeline = pipeline or RetrievalPipeline()

    async def execute(
        self,
        request: RetrievalRequest,
        candidates: Sequence[RetrievalCandidate],
    ) -> RetrievalOutcome:
        principal = TrustedPrincipal(
            tenant_id=request.tenant_id, user_id=request.user_id,
            roles=tuple(request.roles), trace_id=str(request.extra.get("traceId", "retrieval")),
        )
        mandatory = build_mandatory_filter(
            tenant_id=request.tenant_id,
            knowledge_base_id=request.knowledge_base_id,
            generation_id=request.generation_id,
            authorized_document_ids=request.authorized_document_ids,
            authorized_document_version_ids=request.authorized_document_version_ids,
            authorization_epoch=request.authorization_epoch,
            acl_subjects=request.acl_subjects,
        )
        metadata = parse_metadata_filter(request.metadata_filter)
        outcome = await self._pipeline.retrieve(
            principal=principal,
            query=request.query,
            candidates=candidates,
            mandatory=mandatory,
            metadata=metadata,
            model_context_window=request.model_context_window,
            user_tokens=request.user_tokens,
            history_tokens=request.history_tokens,
            tool_tokens=request.tool_tokens,
        )
        record = RetrievalRecordData(
            retrieval_run_id=outcome.retrieval_run_id,
            tenant_id=request.tenant_id,
            platform_kb_id=request.knowledge_base_id,
            generation=outcome.generation_id,
            status=outcome.status,
            profile=outcome.profile,
            query_hash=outcome.query_hash,
            filter_summary=outcome.filter_summary,
            evidence_ids=list(outcome.evidence_map),
            context_ref=f"context://sha256/{outcome.context.context_hash}",
            timings={**outcome.timings, "stages": outcome.stage_timings_ms},
            execution_id=request.execution_id,
        )
        saved = self._repository.save(record)
        outcome = _with_run_id(outcome, saved.retrieval_run_id)
        return outcome

    def get(self, tenant_id: int, retrieval_run_id: str) -> RetrievalRecordData:
        record = self._repository.find(tenant_id, retrieval_run_id)
        if record is None:
            raise PlatformError("KB_RETRIEVAL_NOT_FOUND",
                                "retrieval record not found", status_code=404)
        return record

    @staticmethod
    def verify_citations(
        retrieval: RetrievalOutcome, citations: Sequence[dict[str, Any]]
    ) -> tuple[CitationVerification, ...]:
        """引用补充核验（引用仅限本次 Evidence Map）。"""
        parsed = [
            Citation(
                citation_id=str(c.get("citationId") or f"citation_{i + 1:03d}"),
                evidence_id=str(c.get("evidenceId") or ""),
                claim=str(c.get("claim") or ""),
            )
            for i, c in enumerate(citations)
        ]
        return RetrievalPipeline.verify_citations(retrieval=retrieval, citations=parsed)

    @staticmethod
    def verify_citations_from_record(
        record: RetrievalRecordData, citations: Sequence[dict[str, Any]]
    ) -> tuple[CitationVerification, ...]:
        """按检索记录（Evidence Map 指针）做引用核验。

        ⚠️ 记录里只有指针（evidenceId + 定位），引用合法性只取决于 evidenceId 是否在本次
        Evidence Map 中；不允许按模型给的文本去「补」引用（CONTRACT-012 §11.3）。
        """
        known_ids = {
            str(entry.get("evidenceId"))
            for entry in record.evidence_ids
            if isinstance(entry, dict) and entry.get("evidenceId")
        }
        results: list[CitationVerification] = []
        for index, citation in enumerate(citations):
            citation_id = str(
                (citation.get("citationId") if isinstance(citation, dict) else None)
                or f"citation_{index + 1:03d}"
            )
            evidence_id = str(
                (citation.get("evidenceId") if isinstance(citation, dict) else "")
                or ""
            )
            if evidence_id in known_ids:
                results.append(CitationVerification(
                    citation_id=citation_id, evidence_id=evidence_id,
                    status="VERIFIED", reason=None,
                ))
            else:
                results.append(CitationVerification(
                    citation_id=citation_id, evidence_id=evidence_id,
                    status="INVALID_REFERENCE",
                    reason="evidenceId is not part of this retrieval",
                ))
        return tuple(results)


def _with_run_id(outcome: RetrievalOutcome, run_id: str) -> RetrievalOutcome:
    """落库后以表主键 as retrievalRunId（保证与 retrieval_record.id 一致）。"""
    if run_id == outcome.retrieval_run_id:
        return outcome
    return RetrievalOutcome(
        retrieval_run_id=run_id,
        generation_id=outcome.generation_id,
        status=outcome.status,
        evidences=outcome.evidences,
        context=outcome.context,
        evidence_map=outcome.evidence_map,
        filter_summary=outcome.filter_summary,
        timings=outcome.timings,
        query_hash=outcome.query_hash,
        profile=outcome.profile,
        stage_timings_ms=outcome.stage_timings_ms,
        authorization_epoch=outcome.authorization_epoch,
    )


__all__ = [
    "RetrievalRecordRepository",
    "RetrievalRequest",
    "RetrievalService",
]