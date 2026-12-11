"""RAG：切分、租户/ACL 前置过滤、重排、预算与引用。"""

from __future__ import annotations

import pytest

from ai_platform.core.errors import ValidationError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.rag.engine import (
    ChunkStrategy,
    Document,
    Embedder,
    InMemoryVectorStore,
    RagEngine,
    cosine,
    split_text,
)

PRINCIPAL = TrustedPrincipal(tenant_id=1, user_id=100, roles=("USER",), trace_id="t-1")


def engine(*, budget: int = 2000) -> RagEngine:
    return RagEngine(
        InMemoryVectorStore(),
        Embedder(dimensions=8),
        min_score=0.0,
        context_char_budget=budget,
    )


async def ingest(rag: RagEngine, doc_id: str, content: str, *, tenant: int = 1,
                 acl: tuple[str, ...] = ()) -> int:
    return await rag.ingest(
        Document(
            document_id=doc_id,
            tenant_id=tenant,
            title=f"doc-{doc_id}",
            content=content,
            acl_subjects=frozenset(acl),
        )
    )


def test_fixed_split_respects_overlap() -> None:
    text = "a" * 1000
    chunks = split_text(text, ChunkStrategy.FIXED, size=100, overlap=20)
    assert all(len(c) <= 100 for c in chunks)
    assert len(chunks) > 1


def test_overlap_must_be_less_than_size() -> None:
    with pytest.raises(ValidationError):
        split_text("abc", ChunkStrategy.FIXED, size=10, overlap=10)


def test_paragraph_split_keeps_paragraphs() -> None:
    chunks = split_text("p1\n\np2", ChunkStrategy.PARAGRAPH, size=100, overlap=0)
    assert chunks == ["p1", "p2"]


def test_empty_document_produces_no_chunks() -> None:
    assert split_text("   ", ChunkStrategy.FIXED) == []


async def test_retrieves_only_own_tenant() -> None:
    rag = engine()
    await ingest(rag, "mine", "退款政策说明")
    await ingest(rag, "other", "退款政策说明", tenant=2)
    result = await rag.retrieve(PRINCIPAL, "退款政策")
    assert {e.document_id for e in result.evidences} == {"mine"}


async def test_acl_blocks_restricted_documents() -> None:
    rag = engine()
    await ingest(rag, "secret", "退款政策", acl=("USER:999",))
    await ingest(rag, "open", "退款政策", acl=("USER:100",))
    result = await rag.retrieve(PRINCIPAL, "退款政策")
    assert {e.document_id for e in result.evidences} == {"open"}


async def test_role_acl_is_honoured() -> None:
    rag = engine()
    await ingest(rag, "role", "退款政策", acl=("ROLE:USER",))
    result = await rag.retrieve(PRINCIPAL, "退款政策")
    assert {e.document_id for e in result.evidences} == {"role"}


async def test_empty_query_rejected() -> None:
    with pytest.raises(ValidationError):
        await engine().retrieve(PRINCIPAL, "  ")


async def test_evidence_ids_are_sequential_and_sources_are_real() -> None:
    rag = engine()
    await ingest(rag, "d1", "退货流程与时限")
    await ingest(rag, "d2", "退货所需材料")
    result = await rag.retrieve(PRINCIPAL, "退货", top_k=5)
    assert [e.evidence_id for e in result.evidences] == [
        f"E{i + 1}" for i in range(len(result.evidences))
    ]
    assert all(e.chunk_id.startswith(e.document_id) for e in result.evidences)


async def test_context_budget_truncates_instead_of_dropping_silently() -> None:
    rag = engine(budget=10)
    await ingest(rag, "long", "退货" * 200)
    result = await rag.retrieve(PRINCIPAL, "退货")
    assert result.truncated is True
    assert result.context == ""


async def test_delete_removes_from_index() -> None:
    rag = engine()
    await ingest(rag, "temp", "退货政策")
    assert rag.delete_document(1, "temp") > 0
    result = await rag.retrieve(PRINCIPAL, "退货政策")
    assert result.evidences == ()


async def test_delete_is_tenant_scoped() -> None:
    rag = engine()
    await ingest(rag, "d", "退货政策", tenant=2)
    assert rag.delete_document(1, "d") == 0


def test_cosine_rejects_dimension_mismatch() -> None:
    with pytest.raises(ValidationError):
        cosine([1.0, 0.0], [1.0])