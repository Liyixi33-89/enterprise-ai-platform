"""评估：检索与 Agent 质量指标。

用于建立回归基线，不是一次性演示数据。指标口径固定，避免“看起来不错”。
"""

from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True, slots=True)
class RetrievalCase:
    query: str
    relevant_chunk_ids: tuple[str, ...]
    retrieved_chunk_ids: tuple[str, ...]


def recall_at_k(case: RetrievalCase, k: int) -> float:
    if not case.relevant_chunk_ids:
        return 1.0
    retrieved = set(case.retrieved_chunk_ids[:k])
    hit = retrieved & set(case.relevant_chunk_ids)
    return len(hit) / len(case.relevant_chunk_ids)


def precision_at_k(case: RetrievalCase, k: int) -> float:
    retrieved = case.retrieved_chunk_ids[:k]
    if not retrieved:
        return 1.0 if not case.relevant_chunk_ids else 0.0
    hit = set(retrieved) & set(case.relevant_chunk_ids)
    return len(hit) / len(retrieved)


def reciprocal_rank(case: RetrievalCase) -> float:
    for position, chunk_id in enumerate(case.retrieved_chunk_ids, start=1):
        if chunk_id in case.relevant_chunk_ids:
            return 1.0 / position
    return 0.0


def citation_accuracy(cited_ids: list[str], allowed_ids: set[str]) -> float:
    """引用必须全部来自本次检索到的证据；伪造引用计为 0 分。"""
    if not cited_ids:
        return 0.0
    valid = sum(1 for cid in cited_ids if cid in allowed_ids)
    return valid / len(cited_ids)


@dataclass(frozen=True, slots=True)
class AgentCase:
    task: str
    succeeded: bool
    iterations: int
    tool_calls: int


def success_rate(cases: list[AgentCase]) -> float:
    if not cases:
        return 0.0
    return sum(1 for c in cases if c.succeeded) / len(cases)


def average_iterations(cases: list[AgentCase]) -> float:
    if not cases:
        return 0.0
    return sum(c.iterations for c in cases) / len(cases)


def evaluate_retrieval(cases: list[RetrievalCase], k: int = 5) -> dict[str, float]:
    if not cases:
        return {"recall": 0.0, "precision": 0.0, "mrr": 0.0}
    count = len(cases)
    return {
        "recall": round(sum(recall_at_k(c, k) for c in cases) / count, 4),
        "precision": round(sum(precision_at_k(c, k) for c in cases) / count, 4),
        "mrr": round(sum(reciprocal_rank(c) for c in cases) / count, 4),
    }