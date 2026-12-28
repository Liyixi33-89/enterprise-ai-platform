"""文档处理流水线：扫描 → 解析 → 切片 → Embedding（M4.1；DB-005 §9.3）。

阶段（与 DB-005 §9.3 对齐）：
``SECURITY_SCAN`` → ``FILE_PARSE`` → ``TEXT_NORMALIZE`` → ``CHUNK_SPLIT`` → ``EMBEDDING``。

设计要点：
- **fail-closed**：扫描不通过直接 422 ``KB_DOCUMENT_SCAN_FAILED``，不进入解析/Embedding；
- 阶段结果可序列化为 ``processing_manifest_hash``（Java 侧 ``ai_document_version`` 回写）；
- **向量维度隔离**（DB-010）：每个 profile 固定维度，维度不一致直接 422
  ``KB_EMBEDDING_DIMENSION_MISMATCH``，不混写不同维度向量；
- 可注入 ``embedder``（测试替身/真实 ModelGateway Embedding）；默认确定性哈希向量；
- 不依赖存储：产出可交给 ``KnowledgeRepository`` 落库（由 infrastructure 适配）。
"""

from __future__ import annotations

import hashlib
import time
from collections.abc import Awaitable, Callable, Sequence
from dataclasses import dataclass, field
from typing import Any

from ai_platform.core.errors import PlatformError
from ai_platform.modules.knowledge.chunker import (
    BuiltChunk,
    build_chunks,
    chunk_manifest_hash,
    embedding_profile_hash,
)
from ai_platform.modules.knowledge.parsers import (
    ParsedDocument,
    parse_document,
    scan_document,
)

EmbedderFn = Callable[[Sequence[str]], Awaitable[Sequence[tuple[float, ...]]]]


@dataclass(frozen=True, slots=True)
class ProcessingOutcome:
    """单文档处理结果（供 Java 回写 READY/FAILED 与落库）。"""

    document_version_id: int
    chunks: tuple[BuiltChunk, ...]
    chunk_manifest_hash: str
    profile_hash: str
    parser_version: str
    embedding_dimensions: int
    embeddings: tuple[tuple[float, ...], ...]
    stages: tuple[dict[str, Any], ...] = field(default_factory=tuple)

    @property
    def processing_manifest_hash(self) -> str:
        raw = "|".join([str(self.document_version_id), self.chunk_manifest_hash,
                        self.profile_hash, self.parser_version])
        return hashlib.sha256(raw.encode("utf-8")).hexdigest()


class DocumentProcessingPipeline:
    """处理流水线（无存储；由 repository 层落库）。"""

    def __init__(
        self,
        embedder: EmbedderFn,
        *,
        embedding_dimensions: int = 8,
        chunk_size: int = 400,
        chunk_overlap: int = 40,
        model_code: str = "local-hash-embedding",
        model_version: str = "v1",
        distance_metric: str = "COSINE",
        normalization: str = "L2",
    ) -> None:
        self._embedder = embedder
        self._dimensions = embedding_dimensions
        self._chunk_size = chunk_size
        self._chunk_overlap = chunk_overlap
        self._model_code = model_code
        self._model_version = model_version
        self._distance_metric = distance_metric
        self._normalization = normalization

    async def process(
        self,
        *,
        document_version_id: int,
        data: bytes,
        mime: str,
    ) -> ProcessingOutcome:
        stages: list[dict[str, Any]] = []

        started = time.perf_counter()
        scan = scan_document(data, mime)
        stages.append(_stage("SECURITY_SCAN", scan.passed, started))
        if not scan.passed:
            raise PlatformError(
                "KB_DOCUMENT_SCAN_FAILED",
                f"document security scan failed: {scan.reason}",
                status_code=422,
            )

        started = time.perf_counter()
        parsed: ParsedDocument = parse_document(data, mime)
        stages.append(_stage("FILE_PARSE", True, started,
                             extra={"parserVersion": parsed.parser_version,
                                    "chars": parsed.char_count}))

        started = time.perf_counter()
        chunks = build_chunks(
            parsed,
            generation_document_id=document_version_id,
            chunk_size=self._chunk_size,
            chunk_overlap=self._chunk_overlap,
        )
        stages.append(_stage("CHUNK_SPLIT", True, started, extra={"chunks": len(chunks)}))
        if not chunks:
            raise PlatformError("KB_DOCUMENT_PARSE_FAILED", "no chunks produced", status_code=422)

        started = time.perf_counter()
        vectors = await self._embed([c.content for c in chunks])
        stages.append(_stage("EMBEDDING", True, started, extra={"vectors": len(vectors)}))

        return ProcessingOutcome(
            document_version_id=document_version_id,
            chunks=tuple(chunks),
            chunk_manifest_hash=chunk_manifest_hash(chunks),
            profile_hash=embedding_profile_hash(
                model_code=self._model_code,
                model_version=self._model_version,
                dimensions=self._dimensions,
                distance_metric=self._distance_metric,
                normalization=self._normalization,
                chunk_policy_hash=_chunk_policy_hash(self._chunk_size, self._chunk_overlap),
            ),
            parser_version=parsed.parser_version,
            embedding_dimensions=self._dimensions,
            embeddings=tuple(vectors),
            stages=tuple(stages),
        )

    async def _embed(self, texts: list[str]) -> list[tuple[float, ...]]:
        raw = list(await self._embedder(texts))
        if len(raw) != len(texts):
            raise PlatformError("KB_EMBEDDING_DIMENSION_MISMATCH",
                                "embedding count mismatch", status_code=422)
        for vector in raw:
            if len(vector) != self._dimensions:
                raise PlatformError(
                    "KB_EMBEDDING_DIMENSION_MISMATCH",
                    f"embedding dimension {len(vector)} != profile dimension {self._dimensions}",
                    status_code=422,
                )
        return raw


def _chunk_policy_hash(size: int, overlap: int) -> str:
    return hashlib.sha256(f"chunkSize={size}|overlap={overlap}".encode()).hexdigest()


def _stage(name: str, ok: bool, started: float,
           *, extra: dict[str, Any] | None = None) -> dict[str, Any]:
    payload: dict[str, Any] = {
        "stage": name,
        "status": "SUCCESS" if ok else "FAILED",
        "durationMs": int((time.perf_counter() - started) * 1000),
    }
    if extra:
        payload.update(extra)
    return payload


__all__ = ["DocumentProcessingPipeline", "EmbedderFn", "ProcessingOutcome"]