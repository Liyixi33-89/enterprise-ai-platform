"""RAG 引擎：切分、向量化、检索、重排、上下文装配与引用。

安全要点：
- 租户与 ACL 在**召回前**过滤，检索后再次校验，双重防线。
- 引用（citation）由服务端 evidence map 构造，模型不能伪造来源。
- 上下文按 token 预算截断，超预算不静默丢弃全部证据。
"""

from __future__ import annotations

import math
from collections.abc import Iterable, Sequence
from dataclasses import dataclass, field
from enum import StrEnum

from ai_platform.core.errors import ValidationError
from ai_platform.core.identity import TrustedPrincipal


class ChunkStrategy(StrEnum):
    FIXED = "FIXED"
    PARAGRAPH = "PARAGRAPH"


@dataclass(frozen=True, slots=True)
class Document:
    document_id: str
    tenant_id: int
    title: str
    content: str
    acl_subjects: frozenset[str] = frozenset()


@dataclass(frozen=True, slots=True)
class Chunk:
    chunk_id: str
    document_id: str
    tenant_id: int
    title: str
    content: str
    index: int
    acl_subjects: frozenset[str] = frozenset()
    embedding: tuple[float, ...] = ()

    def visible_to(self, principal: TrustedPrincipal) -> bool:
        if self.tenant_id != principal.tenant_id:
            return False
        if not self.acl_subjects:
            return True
        subjects = {f"USER:{principal.user_id}", *(f"ROLE:{r}" for r in principal.roles)}
        return bool(self.acl_subjects & subjects)


@dataclass(frozen=True, slots=True)
class Evidence:
    evidence_id: str
    chunk_id: str
    document_id: str
    title: str
    content: str
    score: float
    index: int


@dataclass(frozen=True, slots=True)
class RagResult:
    query: str
    evidences: tuple[Evidence, ...]
    context: str
    truncated: bool = False
    extra: dict[str, object] = field(default_factory=dict)

    @property
    def has_evidence(self) -> bool:
        return bool(self.evidences)


def split_text(
    text: str, strategy: ChunkStrategy, *, size: int = 400, overlap: int = 40
) -> list[str]:
    """切分文本；overlap 必须小于 size，否则会产生无限循环。"""
    if size <= 0:
        raise ValidationError("CHUNK_SIZE_INVALID", "chunk size 必须为正")
    if overlap < 0 or overlap >= size:
        raise ValidationError("CHUNK_OVERLAP_INVALID", "overlap 必须满足 0 <= overlap < size")

    stripped = text.strip()
    if not stripped:
        return []

    if strategy is ChunkStrategy.PARAGRAPH:
        paragraphs = [p.strip() for p in stripped.split("\n\n") if p.strip()]
        chunks: list[str] = []
        for paragraph in paragraphs:
            chunks.extend(_slice(paragraph, size, overlap))
        return chunks
    return _slice(stripped, size, overlap)


def _slice(text: str, size: int, overlap: int) -> list[str]:
    step = size - overlap
    limit = max(len(text) - overlap, 1)
    return [
        text[i : i + size]
        for i in range(0, limit, step)
        if text[i : i + size]
    ]


def cosine(a: Sequence[float], b: Sequence[float]) -> float:
    if not a or not b or len(a) != len(b):
        raise ValidationError("VECTOR_DIMENSION_MISMATCH", "向量维度不一致或为空")
    dot = sum(x * y for x, y in zip(a, b, strict=True))
    na = math.sqrt(sum(x * x for x in a))
    nb = math.sqrt(sum(y * y for y in b))
    if na == 0.0 or nb == 0.0:
        return 0.0
    return dot / (na * nb)


class InMemoryVectorStore:
    """P0 实现；接口与 pgvector 实现保持一致，便于替换。"""

    def __init__(self) -> None:
        self._chunks: dict[tuple[int, str], Chunk] = {}

    def upsert(self, chunk: Chunk) -> None:
        self._chunks[(chunk.tenant_id, chunk.chunk_id)] = chunk

    def delete_document(self, tenant_id: int, document_id: str) -> int:
        keys = [
            k
            for k, c in self._chunks.items()
            if c.tenant_id == tenant_id and c.document_id == document_id
        ]
        for key in keys:
            del self._chunks[key]
        return len(keys)

    def count(self, tenant_id: int | None = None) -> int:
        if tenant_id is None:
            return len(self._chunks)
        return sum(1 for c in self._chunks.values() if c.tenant_id == tenant_id)

    def search(
        self,
        tenant_id: int,
        vector: tuple[float, ...],
        limit: int,
        *,
        principal: TrustedPrincipal | None = None,
    ) -> list[tuple[Chunk, float]]:
        """检索候选。

        ⚠️ ACL 必须在**召回前**过滤（AUTH-SPEC-001 / ADR-210 / DATA-001）：
        传入 ``principal`` 时，非可见 chunk 不参与打分，避免受限文档挤占候选池
        把授权文档挤出 top_k。不传 ``principal`` 时保持旧行为（仅按 tenant 过滤），
        供内部/测试用；生产路径必须传 principal。
        """
        if limit <= 0 or limit > 100:
            raise ValidationError("TOP_K_INVALID", "top_k 必须在 1..100")
        scored = [
            (chunk, cosine(vector, chunk.embedding))
            for chunk in self._chunks.values()
            if chunk.tenant_id == tenant_id
            and chunk.embedding
            and (principal is None or chunk.visible_to(principal))
        ]
        scored.sort(key=lambda item: item[1], reverse=True)
        return scored[:limit]


class Embedder:
    """可替换的嵌入器协议实现：测试用确定性哈希向量。"""

    def __init__(self, dimensions: int = 8) -> None:
        if dimensions < 1:
            raise ValidationError("EMBEDDING_DIMENSION_INVALID", "维度必须为正")
        self._dimensions = dimensions

    async def embed(self, texts: Iterable[str]) -> list[tuple[float, ...]]:
        return [self._vector(text) for text in texts]

    def _vector(self, text: str) -> tuple[float, ...]:
        # 稳定且与字符分布相关，保证相同文本得到相同向量。
        buckets = [0.0] * self._dimensions
        for position, char in enumerate(text):
            buckets[(ord(char) + position) % self._dimensions] += 1.0
        norm = math.sqrt(sum(v * v for v in buckets)) or 1.0
        return tuple(round(v / norm, 6) for v in buckets)


class Reranker:
    """简化重排：结合向量分与关键词覆盖率，避免同分下顺序不稳定。"""

    def score(self, query: str, chunk: Chunk, base: float) -> float:
        terms = {t for t in query.lower().split() if t}
        if not terms:
            return base
        hits = sum(1 for term in terms if term in chunk.content.lower())
        coverage = hits / len(terms)
        return round(base * 0.7 + coverage * 0.3, 6)


class RagEngine:
    def __init__(
        self,
        store: InMemoryVectorStore,
        embedder: Embedder,
        *,
        min_score: float = 0.2,
        reranker: Reranker | None = None,
        context_char_budget: int = 2000,
    ) -> None:
        self._store = store
        self._embedder = embedder
        self._min_score = min_score
        self._reranker = reranker or Reranker()
        self._budget = context_char_budget

    async def ingest(
        self, document: Document, *, strategy: ChunkStrategy = ChunkStrategy.FIXED
    ) -> int:
        pieces = split_text(document.content, strategy)
        if not pieces:
            return 0
        vectors = await self._embedder.embed(pieces)
        for index, (piece, vector) in enumerate(zip(pieces, vectors, strict=True)):
            self._store.upsert(
                Chunk(
                    chunk_id=f"{document.document_id}#{index}",
                    document_id=document.document_id,
                    tenant_id=document.tenant_id,
                    title=document.title,
                    content=piece,
                    index=index,
                    acl_subjects=document.acl_subjects,
                    embedding=vector,
                )
            )
        return len(pieces)

    async def retrieve(
        self, principal: TrustedPrincipal, query: str, *, top_k: int = 5
    ) -> RagResult:
        if not query.strip():
            raise ValidationError("QUERY_EMPTY", "查询不能为空")
        vectors = await self._embedder.embed([query])
        # ACL 在召回前过滤（DATA-001）：不可见 chunk 不进入候选池，
        # 避免受限文档挤占 top_k*3 候选把授权文档挤掉。
        candidates = self._store.search(
            principal.tenant_id, vectors[0], top_k * 3, principal=principal
        )

        scored: list[tuple[Chunk, float]] = []
        for chunk, base in candidates:
            if base < self._min_score:
                continue
            # 二次校验：检索后/输出前仍复查可见性（双重防线，DATA-004）
            if not chunk.visible_to(principal):
                continue
            scored.append((chunk, self._reranker.score(query, chunk, base)))
        scored.sort(key=lambda item: item[1], reverse=True)
        scored = scored[:top_k]

        evidences: list[Evidence] = []
        context_parts: list[str] = []
        used = 0
        truncated = False
        for chunk, score in scored:
            block = f"[{chunk.chunk_id}] {chunk.title}\n{chunk.content}"
            if used + len(block) > self._budget:
                truncated = True
                break
            used += len(block)
            context_parts.append(block)
            evidences.append(
                Evidence(
                    evidence_id=f"E{len(evidences) + 1}",
                    chunk_id=chunk.chunk_id,
                    document_id=chunk.document_id,
                    title=chunk.title,
                    content=chunk.content,
                    score=round(score, 4),
                    index=chunk.index,
                )
            )
        return RagResult(
            query=query,
            evidences=tuple(evidences),
            context="\n\n".join(context_parts),
            truncated=truncated,
        )

    def delete_document(self, tenant_id: int, document_id: str) -> int:
        return self._store.delete_document(tenant_id, document_id)