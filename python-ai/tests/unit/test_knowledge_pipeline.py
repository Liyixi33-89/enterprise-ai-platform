"""文档处理 / 切片 / Generation 构建单测（M4.1）。"""

from __future__ import annotations

import io
import zipfile

import pytest

from ai_platform.core.errors import PlatformError, ValidationError
from ai_platform.modules.knowledge.chunker import (
    build_chunks,
    chunk_manifest_hash,
    content_hash,
    embedding_profile_hash,
)
from ai_platform.modules.knowledge.generation import (
    GenerationBuilder,
    GenerationRecord,
    GenerationStatus,
    ProjectionCoordinator,
    ProjectionState,
    generation_manifest_hash,
)
from ai_platform.modules.knowledge.parsers import (
    parse_document,
    scan_document,
)
from ai_platform.modules.knowledge.pipeline import DocumentProcessingPipeline

# ------------------------------------------------------------------ 解析


def test_parse_markdown_keeps_headings_and_paragraphs() -> None:
    data = "# 标题\n\n第一段内容。\n\n## 小节\n\n第二段内容。".encode()
    parsed = parse_document(data, "text/markdown")
    assert parsed.char_count > 0
    assert any(s.section_path == "标题" for s in parsed.sections)
    assert any("第二段内容" in s.text for s in parsed.sections)


def test_parse_text_and_csv() -> None:
    parsed = parse_document(b"hello\nworld", "text/plain")
    assert "hello" in parsed.text
    csv_parsed = parse_document(b"a,b\n1,2\n", "text/csv")
    assert csv_parsed.sections[0].section_path == "csv"


def test_parse_html_strips_script_and_tags() -> None:
    html = b"<html><script>alert(1)</script><p>Hello</p><div>World</div></html>"
    parsed = parse_document(html, "text/html")
    assert "alert" not in parsed.text
    assert "Hello" in parsed.text and "World" in parsed.text


def test_parse_pdf_with_text_layer_extracts_pages() -> None:
    pdf = b"%PDF-1.4\n1 0 obj<< /Type /Page >>endobj\nBT (Hello PDF) Tj ET"
    parsed = parse_document(pdf, "application/pdf")
    assert "Hello PDF" in parsed.text
    assert parsed.sections[0].page_number == 1


def test_parse_scanned_pdf_requires_ocr() -> None:
    scanned = b"%PDF-1.4\n1 0 obj<< /Type /Page >>endobj\n% no text operators"
    with pytest.raises(PlatformError) as exc:
        parse_document(scanned, "application/pdf")
    assert exc.value.detail.code == "KB_DOCUMENT_OCR_REQUIRED"
    assert exc.value.status_code == 422


def test_parse_encrypted_pdf_rejected() -> None:
    with pytest.raises(PlatformError) as exc:
        parse_document(b"%PDF-1.7 /Encrypt <<>>", "application/pdf")
    assert exc.value.detail.code == "KB_DOCUMENT_PARSE_FAILED"


def test_parse_docx_extracts_paragraphs() -> None:
    xml = ("<w:document><w:body><w:p><w:r><w:t>第一段</w:t></w:r></w:p>"
           "<w:p><w:r><w:t>第二段</w:t></w:r></w:p></w:body></w:document>").encode()
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as archive:
        archive.writestr("word/document.xml", xml)
    parsed = parse_document(buf.getvalue(),
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    assert "第一段" in parsed.text and "第二段" in parsed.text


def test_parse_unsupported_mime_rejected() -> None:
    with pytest.raises(PlatformError) as exc:
        parse_document(b"binary", "application/zip")
    assert exc.value.detail.code == "KB_DOCUMENT_PARSE_FAILED"


def test_parse_empty_document_rejected() -> None:
    with pytest.raises(PlatformError):
        parse_document(b"", "text/plain")


# ------------------------------------------------------------------ 扫描


def test_scan_passes_plain_text() -> None:
    assert scan_document(b"hello world", "text/plain").passed


def test_scan_rejects_script_and_macro() -> None:
    assert not scan_document(b"<script>alert(1)</script>", "text/html").passed
    assert not scan_document(b"%PDF-1.4 /JavaScript", "application/pdf").passed
    docx = b"PK\x03\x04vbaProject.bin"
    assert not scan_document(
        docx, "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    ).passed


# ------------------------------------------------------------------ 切片


def test_build_chunks_has_locators_and_hashes() -> None:
    parsed = parse_document(("# H\n\n" + "x" * 900).encode(), "text/markdown")
    chunks = build_chunks(parsed, generation_document_id=9, chunk_size=400, chunk_overlap=40)
    assert len(chunks) >= 2
    assert chunks[0].chunk_uid == "9#0"
    assert chunks[0].content_hash == content_hash(chunks[0].content)
    assert chunks[0].token_count > 0
    assert chunks[0].section_path == "H"
    assert len(chunk_manifest_hash(chunks)) == 64


def test_build_chunks_rejects_bad_size_or_overlap() -> None:
    parsed = parse_document(b"abc", "text/plain")
    with pytest.raises(ValidationError):
        build_chunks(parsed, generation_document_id=1, chunk_size=0)
    with pytest.raises(ValidationError):
        build_chunks(parsed, generation_document_id=1, chunk_size=100, chunk_overlap=100)


def test_embedding_profile_hash_is_stable() -> None:
    a = embedding_profile_hash(model_code="m", model_version="1", dimensions=8,
                               distance_metric="COSINE", normalization="L2",
                               chunk_policy_hash="p")
    b = embedding_profile_hash(model_code="m", model_version="1", dimensions=8,
                               distance_metric="COSINE", normalization="L2",
                               chunk_policy_hash="p")
    assert a == b and len(a) == 64


# ------------------------------------------------------------------ 流水线


async def _fake_embedder(texts: list[str]) -> list[tuple[float, ...]]:
    return [tuple(1.0 if i == 0 else 0.0 for i in range(8)) for _ in texts]


async def test_pipeline_processes_text_document() -> None:
    pipeline = DocumentProcessingPipeline(_fake_embedder)
    outcome = await pipeline.process(document_version_id=77,
                                    data="# 标题\n\n正文内容".encode(),
                                    mime="text/markdown")
    assert outcome.chunks
    assert len(outcome.embeddings) == len(outcome.chunks)
    assert len(outcome.processing_manifest_hash) == 64
    assert [s["stage"] for s in outcome.stages] == [
        "SECURITY_SCAN", "FILE_PARSE", "CHUNK_SPLIT", "EMBEDDING",
    ]


async def test_pipeline_fails_closed_on_scan() -> None:
    pipeline = DocumentProcessingPipeline(_fake_embedder)
    with pytest.raises(PlatformError) as exc:
        await pipeline.process(document_version_id=1,
                              data=b"<script>alert(1)</script>", mime="text/html")
    assert exc.value.detail.code == "KB_DOCUMENT_SCAN_FAILED"


async def test_pipeline_rejects_dimension_mismatch() -> None:
    async def wrong_embedder(texts: list[str]) -> list[tuple[float, ...]]:
        return [tuple(1.0 for _ in range(4)) for _ in texts]

    pipeline = DocumentProcessingPipeline(wrong_embedder, embedding_dimensions=8)
    with pytest.raises(PlatformError) as exc:
        await pipeline.process(document_version_id=1, data=b"hello", mime="text/plain")
    assert exc.value.detail.code == "KB_EMBEDDING_DIMENSION_MISMATCH"


# ------------------------------------------------------------ Generation


def _record(status: GenerationStatus = GenerationStatus.CREATED) -> GenerationRecord:
    return GenerationRecord(tenant_id=1, kb_id=10, generation_id=100, generation_code="g-100",
                            index_profile_id=5, manifest_hash="a" * 64, status=status)


def test_generation_build_and_verify() -> None:
    builder = GenerationBuilder()
    record = _record()
    builder.mark_building(record)
    builder.mark_verifying(record)
    builder.verify(record, expected_chunk_count=3, actual_chunk_count=3,
                   expected_manifest_hash="a" * 64, actual_manifest_hash="a" * 64,
                   embedding_count=3, expected_embedding_count=3)
    assert record.status is GenerationStatus.READY
    assert record.projection_state is ProjectionState.NOT_APPLIED


def test_generation_verify_failure_sets_failed() -> None:
    builder = GenerationBuilder()
    record = _record(GenerationStatus.BUILDING)
    builder.verify(record, expected_chunk_count=3, actual_chunk_count=2,
                   expected_manifest_hash="a" * 64, actual_manifest_hash="a" * 64,
                   embedding_count=3, expected_embedding_count=3)
    assert record.status is GenerationStatus.FAILED
    assert record.failure_code == "CHUNK_COUNT_MISMATCH"


def test_projection_activation_is_idempotent_and_discards_stale_epoch() -> None:
    coordinator = ProjectionCoordinator()
    record = _record(GenerationStatus.READY)
    coordinator.apply_activation(record, epoch=2)
    assert record.projection_state is ProjectionState.APPLIED
    assert record.status is GenerationStatus.ACTIVE
    # 同 epoch 重复投递：幂等
    coordinator.apply_activation(record, epoch=2)
    assert record.activation_epoch == 2
    # 旧 epoch：丢弃
    record2 = _record(GenerationStatus.READY)
    with pytest.raises(PlatformError) as exc:
        coordinator.apply_activation(record2, epoch=1)
    assert exc.value.detail.code == "KB_GENERATION_EPOCH_STALE"


def test_projection_requires_ready_status() -> None:
    coordinator = ProjectionCoordinator()
    record = _record(GenerationStatus.BUILDING)
    with pytest.raises(PlatformError) as exc:
        coordinator.apply_activation(record, epoch=1)
    assert exc.value.detail.code == "KB_GENERATION_NOT_READY"


def test_searchable_needs_both_java_pointer_and_applied() -> None:
    record = _record(GenerationStatus.ACTIVE)
    record.projection_state = ProjectionState.APPLIED
    assert record.searchable(java_active_generation_id=record.generation_id)
    assert not record.searchable(java_active_generation_id=999)
    record.projection_state = ProjectionState.APPLY_FAILED
    assert not record.searchable(java_active_generation_id=record.generation_id)


def test_fail_closed_on_confirmation_timeout() -> None:
    coordinator = ProjectionCoordinator()
    record = _record(GenerationStatus.ACTIVE)
    record.projection_state = ProjectionState.APPLIED
    assert not coordinator.fail_closed_check(
        record, java_active_generation_id=record.generation_id, confirmation_timeout=True
    )


def test_manifest_hash_is_order_independent() -> None:
    h1 = generation_manifest_hash(tenant_id=1, kb_id=2, generation_code="g",
                                  profile_hash="p", document_version_ids=[3, 1, 2])
    h2 = generation_manifest_hash(tenant_id=1, kb_id=2, generation_code="g",
                                  profile_hash="p", document_version_ids=[1, 2, 3])
    assert h1 == h2