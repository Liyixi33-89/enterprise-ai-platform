"""评测执行服务（CONTRACT-014 §6/§7/§8；M7.1）。

职责（Python = 评测**执行**中心；Java = 治理中心）：
- 接收评测任务（caseId + 输入 + 期望 + 目标）；
- 按指标定义计算（检索类：recall/precision/mrr/citation；Agent 类：成功率/平均迭代）；
- 结果落库 ``evaluation_result``（``(tenant, platform_job_id, case_id, metric, metric_version)``
  唯一，幂等重算不产生重复行）；
- **不修改** Java 的 Dataset/Job 治理状态（只在执行域产出事实）。

⚠️ 本模块只依赖 core 与 modules（分层契约：不 import infrastructure）。
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from ai_platform.core.errors import ValidationError
from ai_platform.modules.evaluation.metrics import (
    AgentCase,
    RetrievalCase,
    citation_accuracy,
    precision_at_k,
    recall_at_k,
    reciprocal_rank,
)

METRIC_VERSION_DEFAULT = "1.0"
SUPPORTED_METRICS = frozenset({
    "recall", "precision", "mrr", "citation_accuracy",
    "success_rate", "average_iterations",
})


@dataclass(frozen=True, slots=True)
class CaseSample:
    """评测样本（对齐 CONTRACT-014 §5.2 样本 Envelope 的最小执行子集）。"""

    case_id: str
    sample_type: str  # RAG_RETRIEVAL | RAG_QA | AGENT_TASK | TEXT_GENERATION
    input: dict[str, Any]
    expected: dict[str, Any]
    observed: dict[str, Any]

    @classmethod
    def from_dict(cls, raw: dict[str, Any]) -> CaseSample:
        if not isinstance(raw, dict):
            raise ValidationError("EVAL_SAMPLE_INVALID", "样本必须是对象")
        case_id = raw.get("caseId") or raw.get("case_id")
        sample_type = raw.get("sampleType") or raw.get("sample_type")
        if not isinstance(case_id, str) or not case_id.strip():
            raise ValidationError("EVAL_SAMPLE_INVALID", "样本缺少 caseId")
        if not isinstance(sample_type, str) or not sample_type.strip():
            raise ValidationError("EVAL_SAMPLE_INVALID", "样本缺少 sampleType")
        raw_input = raw.get("input")
        raw_expected = raw.get("expected")
        raw_observed = raw.get("observed")
        return cls(
            case_id=case_id.strip(),
            sample_type=sample_type.strip().upper(),
            input=raw_input if isinstance(raw_input, dict) else {},
            expected=raw_expected if isinstance(raw_expected, dict) else {},
            observed=raw_observed if isinstance(raw_observed, dict) else {},
        )


@dataclass(frozen=True, slots=True)
class MetricResult:
    case_id: str
    metric: str
    metric_version: str
    value: float | None
    output_ref: str | None = None


def evaluate_case(
    sample: CaseSample, *, metric_version: str = METRIC_VERSION_DEFAULT
) -> list[MetricResult]:
    """按样本类型计算该 Case 的指标（未知类型 → 明确失败，不静默返回空）。"""
    if sample.sample_type in ("RAG_RETRIEVAL", "RAG_QA"):
        return _evaluate_retrieval_case(sample, metric_version)
    if sample.sample_type == "AGENT_TASK":
        return _evaluate_agent_case(sample, metric_version)
    if sample.sample_type == "TEXT_GENERATION":
        # 文本生成类需要 Judge/人工评分（不在本服务本地计算）→ 产出空结果占位
        return []
    raise ValidationError(
        "EVAL_SAMPLE_INVALID", f"不支持的样本类型: {sample.sample_type}"
    )


def _evaluate_retrieval_case(sample: CaseSample, metric_version: str) -> list[MetricResult]:
    relevant = _str_list(sample.expected.get("relevantChunkIds")
                         or sample.expected.get("evidenceRefs"))
    retrieved = _str_list(sample.observed.get("retrievedChunkIds")
                          or sample.observed.get("evidenceIds"))
    case = RetrievalCase(
        query=str(sample.input.get("question") or sample.input.get("query") or ""),
        relevant_chunk_ids=tuple(relevant),
        retrieved_chunk_ids=tuple(retrieved),
    )
    results = [
        MetricResult(sample.case_id, "recall", metric_version, recall_at_k(case, 5)),
        MetricResult(sample.case_id, "precision", metric_version, precision_at_k(case, 5)),
        MetricResult(sample.case_id, "mrr", metric_version, reciprocal_rank(case)),
    ]
    cited = _str_list(sample.observed.get("citedIds"))
    if cited:
        results.append(MetricResult(
            sample.case_id, "citation_accuracy", metric_version,
            citation_accuracy(cited, set(retrieved) or set(relevant)),
        ))
    return results


def _evaluate_agent_case(sample: CaseSample, metric_version: str) -> list[MetricResult]:
    succeeded = bool(sample.observed.get("succeeded"))
    iterations = _int_or_zero(sample.observed.get("iterations"))
    tool_calls = _int_or_zero(sample.observed.get("toolCalls"))
    case = AgentCase(
        task=str(sample.input.get("task") or ""),
        succeeded=succeeded,
        iterations=iterations,
        tool_calls=tool_calls,
    )
    return [
        MetricResult(sample.case_id, "success_rate", metric_version,
                     1.0 if case.succeeded else 0.0),
        MetricResult(sample.case_id, "average_iterations", metric_version,
                     float(case.iterations)),
    ]


def evaluate_batch(samples: list[dict[str, Any]], *,
                   metric_version: str = METRIC_VERSION_DEFAULT) -> list[MetricResult]:
    """批量评估（Java 侧调用：样本集合 → 指标结果集合）。"""
    results: list[MetricResult] = []
    for raw in samples:
        sample = CaseSample.from_dict(raw)
        results.extend(evaluate_case(sample, metric_version=metric_version))
    return results


def summarize(results: list[MetricResult]) -> dict[str, float]:
    """按 metric 聚合均值（Job Summary；CONTRACT-014 §12.4）。"""
    buckets: dict[str, list[float]] = {}
    for r in results:
        if r.value is None:
            continue
        buckets.setdefault(r.metric, []).append(float(r.value))
    return {
        metric: round(sum(values) / len(values), 4)
        for metric, values in buckets.items()
        if values
    }


def _str_list(value: Any) -> list[str]:
    if not isinstance(value, (list, tuple)):
        return []
    return [str(v) for v in value if str(v).strip()]


def _int_or_zero(value: Any) -> int:
    try:
        return int(value)
    except (TypeError, ValueError):
        return 0


__all__ = [
    "METRIC_VERSION_DEFAULT",
    "SUPPORTED_METRICS",
    "CaseSample",
    "MetricResult",
    "evaluate_batch",
    "evaluate_case",
    "summarize",
]