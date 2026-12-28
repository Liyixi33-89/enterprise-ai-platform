"""文档切片与代次构建（M4.1；DB-005 §10 / DB-010 / PRD-04 §6.2）。

- 切片：按段落 + 定长重叠（0 <= overlap < chunkSize <= embedding 维度上限约束由调用方保证）；
- 每个 chunk 保留 locator：page_number / section_path / char_start / char_end（不伪造页号）；
- chunk_uid 稳定：``{generation_document_id}#{chunk_index}``（重建可复现）；
- content_hash = sha256(content)；token 估算复用 prompt.engine.estimate_tokens（双端同构）。

⚠️ 原文证据不能被 LLM 改写后替代（DB-005 §2）：切片是原文的切片，不是摘要。
"""

from __future__ import annotations

import hashlib
from dataclasses import dataclass

from ai_platform.core.errors import ValidationError
from ai_platform.modules.knowledge.parsers import ParsedDocument, TextSection
from ai_platform.modules.prompt.engine import estimate_tokens

DEFAULT_CHUNK_SIZE = 400
DEFAULT_CHUNK_OVERLAP = 40


def content_hash(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


@dataclass(frozen=True, slots=True)
class BuiltChunk:
    """切分产物（对应 document_chunk 一行）。"""

    chunk_index: int
    chunk_uid: str
    content: str
    content_hash: str
    token_count: int
    char_start: int | None
    char_end: int | None
    page_number: int | None
    section_path: str | None


def _slice_section(section: TextSection, size: int, overlap: int) -> list[tuple[str, int, int]]:
    text = section.text
    if not text:
        return []
    if len(text) <= size:
        return [(text, 0, len(text))]
    step = size - overlap
    out: list[tuple[str, int, int]] = []
    start = 0
    while start < len(text):
        end = min(start + size, len(text))
        piece = text[start:end]
        if piece.strip():
            out.append((piece, start, end))
        if end >= len(text):
            break
        start += step
    return out


def build_chunks(
    parsed: ParsedDocument,
    *,
    generation_document_id: int,
    chunk_size: int = DEFAULT_CHUNK_SIZE,
    chunk_overlap: int = DEFAULT_CHUNK_OVERLAP,
) -> list[BuiltChunk]:
    """按段切片；locator / hash / token 一并产出。"""
    if chunk_size <= 0:
        raise ValidationError("KB_CHUNK_SIZE_INVALID", "chunkSize 必须为正")
    if chunk_overlap < 0 or chunk_overlap >= chunk_size:
        raise ValidationError("KB_CHUNK_OVERLAP_INVALID",
                              "overlap 必须满足 0 <= overlap < chunkSize")

    chunks: list[BuiltChunk] = []
    for section in parsed.sections:
        for text, start, end in _slice_section(section, chunk_size, chunk_overlap):
            index = len(chunks)
            chunks.append(
                BuiltChunk(
                    chunk_index=index,
                    chunk_uid=f"{generation_document_id}#{index}",
                    content=text,
                    content_hash=content_hash(text),
                    token_count=estimate_tokens(text),
                    char_start=start,
                    char_end=end,
                    page_number=section.page_number,
                    section_path=section.section_path,
                )
            )
    return chunks


def chunk_manifest_hash(chunks: list[BuiltChunk]) -> str:
    """切片清单 hash（确定性：按 chunk_uid 序拼接 content_hash）。"""
    joined = "\n".join(f"{c.chunk_uid}:{c.content_hash}" for c in chunks)
    return hashlib.sha256(joined.encode("utf-8")).hexdigest()


def embedding_profile_hash(
    *,
    model_code: str,
    model_version: str,
    dimensions: int,
    distance_metric: str,
    normalization: str,
    chunk_policy_hash: str,
) -> str:
    """Embedding Profile hash（DB-010：modelVersion/dimensions/metric/tokenizer/chunkPolicy）。"""
    raw = "|".join([
        model_code, model_version, str(dimensions), distance_metric, normalization,
        chunk_policy_hash,
    ])
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


__all__ = [
    "DEFAULT_CHUNK_OVERLAP",
    "DEFAULT_CHUNK_SIZE",
    "BuiltChunk",
    "build_chunks",
    "chunk_manifest_hash",
    "content_hash",
    "embedding_profile_hash",
]