"""RAG 检索流水线单测（M4.2；CONTRACT-012）。

覆盖：Mandatory Filter 服务端生成、空授权集合拒绝、Metadata Filter 白名单、
ACL 前置过滤（召回前）、去重/阈值/TopK、Evidence Map、Context 预算、
引用校验（INVALID_REFERENCE）、输出前二次授权复查（epoch/ACL 撤销）。
"""

from __future__ import annotations

import hashlib

import pytest

from ai_platform.core.errors import PlatformError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.rag.mandatory_filter import (
    MandatoryFilter,
    build_mandatory_filter,
    effective_filter,
    filter_summary,
    parse_metadata_filter,
)
from ai_platform.modules.rag.pipeline import (
    Citation,
    Evidence,
    RetrievalCandidate,
    RetrievalPipeline,
    normalize_query,
    query_hash,
    recheck_authorization,
)

PRINCIPAL = TrustedPrincipal(tenant_id=1, user_id=100, roles=("USER",), trace_id="t-1")
QUERY_VEC = (1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)


def _candidate(
    chunk_id: str,
    *,
    doc: str = "doc-1",
    version: str = "ver-1",
    content: str = "hello world",
    embedding: tuple[float, ...] = QUERY_VEC,
    acl: tuple[str, ...] = ("USER:100",),
    kb: str = "10",
    gen: str = "gen-1",
    page: int | None = None,
    section: str | None = None,
) -> RetrievalCandidate:
    return RetrievalCandidate(
        chunk_id=chunk_id,
        chunk_uid=f"{doc}#{chunk_id}",
        document_id=doc,
        document_version_id=version,
        knowledge_base_id=kb,
        generation_id=gen,
        content=content,
        content_hash=hashlib.sha256(content.encode()).hexdigest(),
        locator={"documentId": doc, "versionId": version},
        title=f"title-{doc}",
        page_number=page,
        section_path=section,
        embedding=embedding,
        acl_subjects=acl,
    )


def _mandatory(**overrides: object) -> MandatoryFilter:
    values: dict[str, object] = {
        "tenant_id": 1,
        "knowledge_base_id": 10,
        "generation_id": "gen-1",
        "authorized_document_ids": ["doc-1", "doc-2"],
        "authorized_document_version_ids": ["ver-1", "ver-2"],
        "authorization_epoch": 7,
        "acl_subjects": ("USER:100",),
    }
    values.update(overrides)
    return build_mandatory_filter(**values)  # type: ignore[arg-type]


# ------------------------------------------------------------ Mandatory Filter


def test_mandatory_filter_requires_generation() -> None:
    with pytest.raises(PlatformError) as exc:
        build_mandatory_filter(
            tenant_id=1, knowledge_base_id=10, generation_id="",
            authorized_document_ids=["d"], authorized_document_version_ids=["v"],
            authorization_epoch=1,
        )
    assert exc.value.detail.code == "KB_RETRIEVAL_GENERATION_UNAVAILABLE"


def test_empty_authorization_set_is_rejected() -> None:
    with pytest.raises(PlatformError) as exc:
        build_mandatory_filter(
            tenant_id=1, knowledge_base_id=10, generation_id="gen-1",
            authorized_document_ids=[], authorized_document_version_ids=[],
            authorization_epoch=1,
        )
    assert exc.value.detail.code == "KB_RETRIEVAL_EMPTY_AUTHORIZATION"
    assert exc.value.status_code == 403


def test_mandatory_filter_document_status_must_be_ready() -> None:
    with pytest.raises(PlatformError) as exc:
        build_mandatory_filter(
            tenant_id=1, knowledge_base_id=10, generation_id="gen-1",
            authorized_document_ids=["d"], authorized_document_version_ids=["v"],
            authorization_epoch=1, document_status="DELETING",
        )
    assert exc.value.detail.code == "KB_RETRIEVAL_FILTER_INVALID"


def test_effective_filter_keeps_mandatory_conditions() -> None:
    mandatory = _mandatory()
    metadata = parse_metadata_filter({
        "clauses": [{"field": "documentType", "operator": "IN", "values": ["POLICY"]}]
    })
    merged = effective_filter(mandatory, metadata)
    assert merged["tenantId"] == 1
    assert merged["generationId"] == "gen-1"
    assert merged["documentStatus"] == "READY"
    assert merged["metadata"][0]["field"] == "documentType"
    assert filter_summary(mandatory, metadata)["metadataClauseCount"] == 1


# ------------------------------------------------------------ Metadata Filter


def test_metadata_filter_rejects_unlisted_field_and_operator() -> None:
    with pytest.raises(PlatformError) as exc:
        parse_metadata_filter({"field": "password", "operator": "EQ", "values": ["x"]})
    assert exc.value.detail.code == "KB_RETRIEVAL_FILTER_INVALID"
    with pytest.raises(PlatformError):
        parse_metadata_filter({"field": "documentType", "operator": "LIKE", "values": ["x"]})


def test_metadata_filter_rejects_raw_sql_and_forbidden_fields() -> None:
    with pytest.raises(PlatformError):
        parse_metadata_filter({"field": "documentType", "operator": "EQ", "values": ["x"],
                               "sql": "1=1"})
    with pytest.raises(PlatformError):
        parse_metadata_filter({"field": "tenantId", "operator": "EQ", "values": [2]})
    with pytest.raises(PlatformError):
        parse_metadata_filter({"field": "acl", "operator": "IN", "values": ["USER:1"]})


def test_metadata_filter_range_requires_two_values() -> None:
    with pytest.raises(PlatformError):
        parse_metadata_filter({"field": "year", "operator": "RANGE", "values": [2020]})
    parsed = parse_metadata_filter({"field": "year", "operator": "RANGE",
                                   "values": [2020, 2024]})
    assert parsed.clauses[0].values == (2020, 2024)


def test_metadata_filter_limits_clause_count_and_string_length() -> None:
    with pytest.raises(PlatformError):
        parse_metadata_filter({
            "clauses": [
                {"field": "documentType", "operator": "EQ", "values": ["A"]}
                for _ in range(11)
            ]
        })
    with pytest.raises(PlatformError):
        parse_metadata_filter({"field": "tag", "operator": "EQ", "values": ["x" * 201]})


# ---------------------------------------------------------------- 检索流水线


def test_normalize_query_rejects_empty_and_control_chars() -> None:
    with pytest.raises(PlatformError) as exc:
        normalize_query("   ")
    assert exc.value.detail.code == "KB_RETRIEVAL_QUERY_INVALID"
    with pytest.raises(PlatformError):
        normalize_query("bad\x00query")
    assert normalize_query("  hello  ") == "hello"
    assert len(query_hash("hello")) == 64


async def test_acl_filtered_before_recall() -> None:
    pipeline = RetrievalPipeline(top_k=5, min_score=0.0)
    candidates = [
        _candidate("c1", doc="doc-1", acl=("USER:999",), content="secret"),
        _candidate("c2", doc="doc-2", version="ver-2", acl=("USER:100",), content="mine"),
    ]
    outcome = await pipeline.retrieve(
        principal=PRINCIPAL, query="hello", candidates=candidates, mandatory=_mandatory(),
    )
    assert len(outcome.evidences) == 1
    assert outcome.evidences[0].chunk_id == "c2"
    assert outcome.status == "OK"


async def test_empty_acl_not_visible() -> None:
    pipeline = RetrievalPipeline(top_k=5, min_score=0.0)
    candidates = [_candidate("c1", acl=())]
    outcome = await pipeline.retrieve(
        principal=PRINCIPAL, query="hello", candidates=candidates, mandatory=_mandatory(),
    )
    assert outcome.status == "INSUFFICIENT"
    assert not outcome.evidences


async def test_mandatory_filter_excludes_unauthorized_documents() -> None:
    pipeline = RetrievalPipeline(top_k=5, min_score=0.0)
    candidates = [
        _candidate("c1", doc="doc-9", acl=("USER:100",)),
        _candidate("c2", doc="doc-1", acl=("USER:100",)),
    ]
    outcome = await pipeline.retrieve(
        principal=PRINCIPAL, query="hello", candidates=candidates, mandatory=_mandatory(),
    )
    assert [e.document_id for e in outcome.evidences] == ["doc-1"]


async def test_dedupe_by_content_hash_and_top_k() -> None:
    pipeline = RetrievalPipeline(top_k=2, min_score=0.0)
    candidates = [
        _candidate("c1", doc="doc-1", content="same content"),
        _candidate("c2", doc="doc-1", content="same content"),
        _candidate("c3", doc="doc-1", content="other content"),
        _candidate("c4", doc="doc-2", version="ver-2", content="third content"),
    ]
    outcome = await pipeline.retrieve(
        principal=PRINCIPAL, query="same", candidates=candidates, mandatory=_mandatory(),
    )
    assert len(outcome.evidences) == 2
    content_hashes = [e.content_hash for e in outcome.evidences]
    assert len(set(content_hashes)) == 2


async def test_evidence_map_contains_pointers_not_content_copy() -> None:
    pipeline = RetrievalPipeline(top_k=5, min_score=0.0)
    candidates = [_candidate("c1", page=3, section="2.1")]
    outcome = await pipeline.retrieve(
        principal=PRINCIPAL, query="hello", candidates=candidates, mandatory=_mandatory(),
    )
    entry = outcome.evidence_map[0]
    assert entry["evidenceId"] == "evidence_001"
    assert entry["documentId"] == "doc-1"
    assert entry["locator"]["pageNumber"] == 3
    assert entry["locator"]["sectionPath"] == "2.1"
    assert "content" not in entry  # 只存指针（DEC-RAG-017）


async def test_context_budget_truncates_evidence_and_records_reason() -> None:
    pipeline = RetrievalPipeline(top_k=5, min_score=0.0, output_reserve=0, safety_margin=0)
    candidates = [
        _candidate("c1", doc="doc-1", content="A" * 500),
        _candidate("c2", doc="doc-2", version="ver-2", content="B" * 500),
    ]
    outcome = await pipeline.retrieve(
        principal=PRINCIPAL, query="hello", candidates=candidates, mandatory=_mandatory(),
        model_context_window=200, user_tokens=50,
    )
    assert outcome.context.truncated_evidence_ids
    assert outcome.context.truncation_reason == "BUDGET_LIMIT"
    assert len(outcome.context.evidence_ids) >= 1


async def test_context_budget_too_small_raises() -> None:
    pipeline = RetrievalPipeline(top_k=5, min_score=0.0, output_reserve=0, safety_margin=0)
    candidates = [_candidate("c1", content="A" * 1000)]
    with pytest.raises(PlatformError) as exc:
        await pipeline.retrieve(
            principal=PRINCIPAL, query="hello", candidates=candidates, mandatory=_mandatory(),
            model_context_window=100, user_tokens=80,
        )
    assert exc.value.detail.code == "KB_RETRIEVAL_CONTEXT_BUDGET_EXCEEDED"


def test_citation_verification_marks_invalid_reference() -> None:
    from ai_platform.modules.rag.pipeline import ContextAssembly, RetrievalOutcome

    evidence = Evidence(
        evidence_id="evidence_001", chunk_id="c1", chunk_uid="doc#1",
        document_id="doc-1", document_version_id="ver-1", knowledge_base_id="10",
        generation_id="gen-1", title="t", content="c", content_hash="h" * 64,
        locator={}, score=0.9,
    )
    context = ContextAssembly(context="", context_hash="0" * 64, token_count=0,
                              evidence_ids=("evidence_001",), truncated_evidence_ids=())
    outcome = RetrievalOutcome(
        retrieval_run_id="r1", generation_id="gen-1", status="OK",
        evidences=(evidence,), context=context,
        evidence_map=({"evidenceId": "evidence_001"},), filter_summary={},
        timings={}, query_hash="q" * 64, profile={},
    )
    results = RetrievalPipeline.verify_citations(
        retrieval=outcome,
        citations=[Citation("c1", "evidence_001"), Citation("c2", "evidence_999")],
    )
    assert results[0].status == "VERIFIED"
    assert results[1].status == "INVALID_REFERENCE"


def test_recheck_authorization_rejects_epoch_change_and_revocation() -> None:
    from ai_platform.modules.rag.pipeline import ContextAssembly, RetrievalOutcome

    evidence = Evidence(
        evidence_id="evidence_001", chunk_id="c1", chunk_uid="doc#1",
        document_id="doc-1", document_version_id="ver-1", knowledge_base_id="10",
        generation_id="gen-1", title="t", content="c", content_hash="h" * 64,
        locator={}, score=0.9,
    )
    outcome = RetrievalOutcome(
        retrieval_run_id="r1", generation_id="gen-1", status="OK",
        evidences=(evidence,),
        context=ContextAssembly(context="", context_hash="0" * 64, token_count=0,
                                evidence_ids=("evidence_001",), truncated_evidence_ids=()),
        evidence_map=(),
        filter_summary={}, timings={}, query_hash="q" * 64, profile={},
        authorization_epoch=7,
    )
    with pytest.raises(PlatformError) as exc:
        recheck_authorization(retrieval=outcome, principal=PRINCIPAL, current_epoch=8,
                              acl_allows=lambda e: True)
    assert exc.value.detail.code == "KB_RETRIEVAL_AUTHORIZATION_STALE"
    with pytest.raises(PlatformError) as exc2:
        recheck_authorization(retrieval=outcome, principal=PRINCIPAL, current_epoch=7,
                              acl_allows=lambda e: False)
    assert exc2.value.detail.code == "KB_RETRIEVAL_AUTHORIZATION_STALE"
    recheck_authorization(retrieval=outcome, principal=PRINCIPAL, current_epoch=7,
                          acl_allows=lambda e: True)