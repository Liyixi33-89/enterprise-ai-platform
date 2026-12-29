"""RAG 检索流水线（CONTRACT-012；M4.2）。

阶段：Query 校验 → Query Embedding → Mandatory Filter + ACL 前置过滤 → 向量检索 →
去重 → 阈值 → 重排 → 证据选择（Token 预算）→ Evidence Map → Context 组装 →
引用校验 → 输出前二次授权复查。

安全不变量（CONTRACT-012 §5/§6/§10/§11/§12）：
- ACL 必须在**召回前**过滤（先缩小候选空间，再打分）；
- 空授权集合拒绝（不退化）；
- 候选不足不扩大 TopK 权限（不补候选）；
- 每个 evidence 带 documentId/versionId/chunkId/locator/contentHash；
- Context 超预算：记录 selected/truncated 证据与原因；禁止静默丢光证据后伪造依据；
- Citation 只能引用本次 Retrieval 的 Evidence ID，未知引用 → INVALID_REFERENCE；
- 输出前二次授权复查（authorizationEpoch 变化/ACL 撤销 → 403 并停止输出）。
"""

from __future__ import annotations

import hashlib
import uuid
from collections.abc import Awaitable, Callable, Sequence
from dataclasses import dataclass, field
from typing import Any

from ai_platform.core.errors import PlatformError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.prompt.engine import estimate_tokens
from ai_platform.modules.rag.mandatory_filter import (
    MandatoryFilter,
    MetadataFilter,
    filter_summary,
)

EmbedFn = Callable[[list[str]], Awaitable[list[tuple[float, ...]]]]

MAX_QUERY_LENGTH = 4000
DEFAULT_TOP_K = 5
DEFAULT_MIN_SCORE = 0.2
DEFAULT_OUTPUT_RESERVE = 512
DEFAULT_SAFETY_MARGIN = 128


@dataclass(frozen=True, slots=True)
class RetrievalCandidate:
    """召回前的完整候选（带定位与授权元数据；只在服务端流转）。"""

    chunk_id: str
    chunk_uid: str
    document_id: str
    document_version_id: str
    knowledge_base_id: str
    generation_id: str
    content: str
    content_hash: str
    locator: dict[str, Any] = field(default_factory=dict)
    title: str = ""
    page_number: int | None = None
    section_path: str | None = None
    embedding: tuple[float, ...] = ()
    acl_subjects: tuple[str, ...] = ()
    metadata: dict[str, Any] = field(default_factory=dict)
    score: float = 0.0

    def visible_to(self, principal: TrustedPrincipal) -> bool:
        if not self.acl_subjects:
            return False  # 空 ACL 不等于全租户可见（CONTRACT-012 §5.5）
        subjects = {f"USER:{principal.user_id}", *(f"ROLE:{r}" for r in principal.roles)}
        return bool(set(self.acl_subjects) & subjects)


@dataclass(frozen=True, slots=True)
class Evidence:
    evidence_id: str
    chunk_id: str
    chunk_uid: str
    document_id: str
    document_version_id: str
    knowledge_base_id: str
    generation_id: str
    title: str
    content: str
    content_hash: str
    locator: dict[str, Any]
    score: float
    page_number: int | None = None
    section_path: str | None = None

    def locator_view(self) -> dict[str, Any]:
        return dict(self.locator)

    def map_entry(self) -> dict[str, Any]:
        """Evidence Map 条目（指针，不含正文副本语义）。"""
        return {
            "evidenceId": self.evidence_id,
            "chunkId": self.chunk_id,
            "chunkUid": self.chunk_uid,
            "documentId": self.document_id,
            "documentVersionId": self.document_version_id,
            "knowledgeBaseId": self.knowledge_base_id,
            "generationId": self.generation_id,
            "locator": self.locator,
            "contentHash": self.content_hash,
        }


@dataclass(frozen=True, slots=True)
class ContextAssembly:
    context: str
    context_hash: str
    token_count: int
    evidence_ids: tuple[str, ...]
    truncated_evidence_ids: tuple[str, ...]
    truncation_reason: str | None = None

    def to_dict(self) -> dict[str, Any]:
        return {
            "context": self.context,
            "contextHash": self.context_hash,
            "tokenCount": self.token_count,
            "evidenceIds": list(self.evidence_ids),
            "truncatedEvidenceIds": list(self.truncated_evidence_ids),
            "truncationReason": self.truncation_reason,
        }


@dataclass(frozen=True, slots=True)
class Citation:
    citation_id: str
    evidence_id: str
    claim: str = ""


@dataclass(frozen=True, slots=True)
class CitationVerification:
    citation_id: str
    evidence_id: str
    status: str  # VERIFIED | INVALID_REFERENCE | SOURCE_MISMATCH | UNVERIFIED
    reason: str | None = None

    def to_dict(self) -> dict[str, Any]:
        return {
            "citationId": self.citation_id,
            "evidenceId": self.evidence_id,
            "status": self.status,
            "reason": self.reason,
        }


@dataclass(frozen=True, slots=True)
class RetrievalOutcome:
    retrieval_run_id: str
    generation_id: str
    status: str  # OK | INSUFFICIENT | REJECTED
    evidences: tuple[Evidence, ...]
    context: ContextAssembly
    evidence_map: tuple[dict[str, Any], ...]
    filter_summary: dict[str, Any]
    timings: dict[str, Any]
    query_hash: str
    profile: dict[str, Any]
    stage_timings_ms: dict[str, int] = field(default_factory=dict)
    authorization_epoch: int = 0

    @property
    def has_evidence(self) -> bool:
        return bool(self.evidences)

    def to_record(self) -> dict[str, Any]:
        """retrieval_record 落库字段（DEC-RAG-017 只存引用指针，不存正文）。"""
        return {
            "retrievalRunId": self.retrieval_run_id,
            "generation": self.generation_id,
            "profile": self.profile,
            "queryHash": self.query_hash,
            "filterSummary": self.filter_summary,
            "evidenceIds": list(self.evidence_map),
            "contextRef": f"context://sha256/{self.context.context_hash}",
            "timings": {**self.timings, "stages": self.stage_timings_ms},
        }


def normalize_query(raw: str | None) -> str:
    if raw is None or not isinstance(raw, str):
        raise PlatformError("KB_RETRIEVAL_QUERY_INVALID", "query is required", status_code=422)
    query = raw.strip()
    if not query:
        raise PlatformError("KB_RETRIEVAL_QUERY_INVALID", "query must not be empty",
                            status_code=422)
    if len(query) > MAX_QUERY_LENGTH:
        raise PlatformError("KB_RETRIEVAL_QUERY_INVALID",
                            f"query exceeds max length {MAX_QUERY_LENGTH}", status_code=422)
    if any(ord(ch) < 0x20 and ch not in "\t\n\r" for ch in query):
        raise PlatformError("KB_RETRIEVAL_QUERY_INVALID", "query contains control characters",
                            status_code=422)
    return query


def query_hash(query: str) -> str:
    return hashlib.sha256(query.encode("utf-8")).hexdigest()


def _cosine(a: Sequence[float], b: Sequence[float]) -> float:
    if not a or not b or len(a) != len(b):
        return 0.0
    dot = sum(x * y for x, y in zip(a, b, strict=True))
    na = sum(x * x for x in a) ** 0.5
    nb = sum(y * y for y in b) ** 0.5
    if na == 0 or nb == 0:
        return 0.0
    return float(dot / (na * nb))


def _keyword_bonus(query: str, content: str) -> float:
    terms = {t for t in query.lower().split() if t}
    if not terms:
        return 0.0
    hits = sum(1 for term in terms if term in content.lower())
    return round(0.3 * hits / len(terms), 6)


class RetrievalPipeline:
    """独立检索 / Agent 内检索共用（受控证据、Evidence Map、Context、引用校验）。"""

    def __init__(
        self,
        *,
        top_k: int = DEFAULT_TOP_K,
        min_score: float = DEFAULT_MIN_SCORE,
        output_reserve: int = DEFAULT_OUTPUT_RESERVE,
        safety_margin: int = DEFAULT_SAFETY_MARGIN,
    ) -> None:
        self._top_k = top_k
        self._min_score = min_score
        self._output_reserve = output_reserve
        self._safety_margin = safety_margin

    async def retrieve(
        self,
        *,
        principal: TrustedPrincipal,
        query: str,
        candidates: Sequence[RetrievalCandidate],
        mandatory: MandatoryFilter,
        metadata: MetadataFilter | None = None,
        model_context_window: int = 8192,
        user_tokens: int = 64,
        history_tokens: int = 0,
        tool_tokens: int = 0,
        embed_fn: EmbedFn | None = None,
    ) -> RetrievalOutcome:
        """执行检索。

        ⚠️ 候选已经在服务端由 Mandatory Filter 限定（tenant/kb/generation/version/status），
        本方法再做 principal 级 ACL 复核（双重防线）。
        """
        normalized_query = normalize_query(query)
        # ---- 0) 可检索代次校验（Java 指针 + 投影 APPLIED 由调用方判定，这里校验 Mandatory 一致性）
        if mandatory.is_empty():
            raise PlatformError(
                "KB_RETRIEVAL_EMPTY_AUTHORIZATION",
                "empty authorization set must be rejected", status_code=403,
            )
        # ---- 1) Mandatory Filter 前置筛选（tenant / kb / generation / doc / version / status）
        scoped = [
            c for c in candidates
            if c.generation_id == mandatory.generation_id
            and c.knowledge_base_id == str(mandatory.knowledge_base_id)
            and c.document_id in mandatory.authorized_document_ids
            and c.document_version_id in mandatory.authorized_document_version_ids
        ]
        # ---- 2) ACL 前置过滤（召回前；空 ACL 不可见）
        scoped = [c for c in scoped if c.visible_to(principal)]
        acl_filtered_count = len(scoped)
        if not scoped:
            return self._insufficient(
                principal=principal, query=normalized_query, mandatory=mandatory,
                profile={"topK": self._top_k, "minScore": self._min_score},
            )

        # ---- 3) Query Embedding
        vectors: list[tuple[float, ...]]
        if embed_fn is not None:
            vectors = await embed_fn([normalized_query])
        else:
            vectors = [_local_embed(normalized_query, len(scoped[0].embedding))]
        query_vector = vectors[0]

        # ---- 4) 打分（只对授权候选；不扩 TopK 权限）
        ranked = sorted(
            (
                (
                    c,
                    round(
                        (_cosine(query_vector, c.embedding) if c.embedding else 0.0)
                        + _keyword_bonus(normalized_query, c.content),
                        6,
                    ),
                )
                for c in scoped
            ),
            key=lambda item: item[1],
            reverse=True,
        )
        del acl_filtered_count

        # ---- 5) 阈值 + 去重（同 content_hash 只留最高分）+ TopK
        seen_hashes: set[str] = set()
        selected_pairs: list[tuple[RetrievalCandidate, float]] = []
        for candidate, score in ranked:
            if score < self._min_score:
                continue
            if candidate.content_hash in seen_hashes:
                continue
            seen_hashes.add(candidate.content_hash)
            selected_pairs.append((candidate, score))
            if len(selected_pairs) >= self._top_k:
                break

        if not selected_pairs:
            return self._insufficient(
                principal=principal, query=normalized_query, mandatory=mandatory,
                profile={"topK": self._top_k, "minScore": self._min_score},
            )

        # ---- 6) Evidence Map（E1..En；正文与模型输出分离）
        evidences: list[Evidence] = []
        for index, (candidate, score) in enumerate(selected_pairs, start=1):
            locator = dict(candidate.locator)
            if candidate.page_number is not None:
                locator["pageNumber"] = candidate.page_number
            if candidate.section_path is not None:
                locator["sectionPath"] = candidate.section_path
            evidences.append(Evidence(
                evidence_id=f"evidence_{index:03d}",
                chunk_id=candidate.chunk_id,
                chunk_uid=candidate.chunk_uid,
                document_id=candidate.document_id,
                document_version_id=candidate.document_version_id,
                knowledge_base_id=candidate.knowledge_base_id,
                generation_id=candidate.generation_id,
                title=candidate.title,
                content=candidate.content,
                content_hash=candidate.content_hash,
                locator=locator,
                score=score,
                page_number=candidate.page_number,
                section_path=candidate.section_path,
            ))

        # ---- 7) Context Assembly（Token 预算）
        budget = max(
            0,
            model_context_window - user_tokens - history_tokens - tool_tokens
            - self._output_reserve - self._safety_margin,
        )
        evidence_map = tuple(e.map_entry() for e in evidences)
        assembly = self._assemble_context(evidences, budget)
        if not assembly.evidence_ids:
            # 预算无法容纳任何证据 → 明确错误（不得静默伪造依据）
            raise PlatformError(
                "KB_RETRIEVAL_CONTEXT_BUDGET_EXCEEDED",
                "context budget cannot hold any evidence; refusing to fabricate grounding",
                status_code=422,
            )

        run_id = str(uuid.uuid4())
        qhash = query_hash(normalized_query)
        return RetrievalOutcome(
            retrieval_run_id=run_id,
            generation_id=mandatory.generation_id,
            status="OK",
            evidences=tuple(evidences),
            context=assembly,
            evidence_map=evidence_map,
            filter_summary=filter_summary(mandatory, metadata),
            timings={"totalMs": 0},
            query_hash=qhash,
            profile={"topK": self._top_k, "minScore": self._min_score},
            stage_timings_ms={
                "filter": 0, "embedding": 0, "vectorSearch": 0,
                "rerank": 0, "contextAssembly": 0,
            },
            authorization_epoch=mandatory.authorization_epoch,
        )

    def _insufficient(
        self, *, principal: TrustedPrincipal, query: str, mandatory: MandatoryFilter,
        profile: dict[str, Any],
    ) -> RetrievalOutcome:
        del principal
        return RetrievalOutcome(
            retrieval_run_id=str(uuid.uuid4()),
            generation_id=mandatory.generation_id,
            status="INSUFFICIENT",
            evidences=(),
            context=ContextAssembly(
                context="", context_hash=hashlib.sha256(b"").hexdigest(), token_count=0,
                evidence_ids=(), truncated_evidence_ids=(), truncation_reason=None),
            evidence_map=(),
            filter_summary=filter_summary(mandatory, None),
            timings={"totalMs": 0},
            query_hash=query_hash(query),
            profile=profile,
        )

    def _assemble_context(self, evidences: Sequence[Evidence], budget: int) -> ContextAssembly:
        parts: list[str] = []
        selected: list[str] = []
        truncated: list[str] = []
        used = 0
        for evidence in evidences:
            block = f"[{evidence.evidence_id}] {evidence.title}\n{evidence.content}"
            cost = estimate_tokens(block)
            if used + cost > budget:
                truncated.append(evidence.evidence_id)
                continue
            selected.append(evidence.evidence_id)
            parts.append(block)
            used += cost
        context = "\n\n".join(parts)
        return ContextAssembly(
            context=context,
            context_hash=hashlib.sha256(context.encode("utf-8")).hexdigest(),
            token_count=used,
            evidence_ids=tuple(selected),
            truncated_evidence_ids=tuple(truncated),
            truncation_reason=("BUDGET_LIMIT" if truncated else None),
        )

    @staticmethod
    def verify_citations(
        *,
        retrieval: RetrievalOutcome,
        citations: Sequence[Citation],
    ) -> tuple[CitationVerification, ...]:
        """引用校验（CONTRACT-012 §11.3/§12）：只允许引用本次 Retrieval 的 Evidence ID。"""
        by_id = {e.evidence_id: e for e in retrieval.evidences}
        results: list[CitationVerification] = []
        for citation in citations:
            evidence = by_id.get(citation.evidence_id)
            if evidence is None:
                results.append(CitationVerification(
                    citation_id=citation.citation_id,
                    evidence_id=citation.evidence_id,
                    status="INVALID_REFERENCE",
                    reason="evidenceId is not part of this retrieval",
                ))
                continue
            results.append(CitationVerification(
                citation_id=citation.citation_id,
                evidence_id=citation.evidence_id,
                status="VERIFIED",
                reason=None,
            ))
        return tuple(results)


def recheck_authorization(
    *,
    retrieval: RetrievalOutcome,
    principal: TrustedPrincipal,
    current_epoch: int,
    acl_allows: Callable[[Evidence], bool],
) -> None:
    """输出前二次授权复查（CONTRACT-012 §15）：epoch 变化/ACL 撤销 → 403 且停止输出。"""
    if current_epoch != retrieval.authorization_epoch:
        raise PlatformError("KB_RETRIEVAL_AUTHORIZATION_STALE",
                            "authorization epoch changed during retrieval", status_code=403)
    if principal.tenant_id <= 0:
        raise PlatformError("KB_RETRIEVAL_AUTHORIZATION_STALE",
                            "principal tenant invalid", status_code=403)
    for evidence in retrieval.evidences:
        if not acl_allows(evidence):
            raise PlatformError(
                "KB_RETRIEVAL_AUTHORIZATION_STALE",
                "evidence authorization revoked before output", status_code=403,
            )


def _local_embed(text: str, dimensions: int) -> tuple[float, ...]:
    if dimensions <= 0:
        dimensions = 8
    buckets = [0.0] * dimensions
    for position, char in enumerate(text):
        buckets[(ord(char) + position) % dimensions] += 1.0
    norm = sum(v * v for v in buckets) ** 0.5 or 1.0
    return tuple(round(v / norm, 6) for v in buckets)


__all__ = [
    "Citation",
    "CitationVerification",
    "ContextAssembly",
    "Evidence",
    "RetrievalCandidate",
    "RetrievalOutcome",
    "RetrievalPipeline",
    "normalize_query",
    "query_hash",
    "recheck_authorization",
]