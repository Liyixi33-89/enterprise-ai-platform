"""检索记录数据协议（core 契约；modules 与 infrastructure 共用）。

分层：core ← infrastructure ← modules ← apps。本文件只含纯数据类，
不依赖任何框架（CONTRACT-012；DEC-RAG-016/017/018；M4.2）。

⚠️ 只存引用指针：``evidence_ids`` 存 Evidence Map（Evidence ID → chunk/document/version/
locator/contentHash），``context_ref`` 存 context hash 引用，**不存 Context 全文**
（DEC-RAG-018）。
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any


@dataclass(frozen=True, slots=True)
class RetrievalRecordData:
    """``retrieval_record`` 行视图。

    ``retrieval_run_id`` 与表主键（BIGSERIAL id）一致；独立检索 ``execution_id`` 为 None
    （DEC-RAG-016 不伪造、不建平台任务）。
    """

    retrieval_run_id: str
    tenant_id: int
    platform_kb_id: int
    generation: str
    status: str
    profile: dict[str, Any] = field(default_factory=dict)
    query_hash: str = ""
    filter_summary: dict[str, Any] = field(default_factory=dict)
    evidence_ids: list[dict[str, Any]] = field(default_factory=list)
    context_ref: str = ""
    timings: dict[str, Any] = field(default_factory=dict)
    execution_id: int | None = None

    def to_dict(self) -> dict[str, Any]:
        return {
            "retrievalRunId": self.retrieval_run_id,
            "tenantId": self.tenant_id,
            "platformKbId": self.platform_kb_id,
            "generation": self.generation,
            "status": self.status,
            "profile": self.profile,
            "queryHash": self.query_hash,
            "filterSummary": self.filter_summary,
            "evidenceIds": self.evidence_ids,
            "contextRef": self.context_ref,
            "timings": self.timings,
            "executionId": None if self.execution_id is None else str(self.execution_id),
        }


__all__ = ["RetrievalRecordData"]