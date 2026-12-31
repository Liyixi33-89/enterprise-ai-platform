"""评测结果仓储（ai_engine_db.evaluation_result；CONTRACT-014 §7/§8；M7.1）。

幂等：``(tenant_id, platform_job_id, case_id, metric, metric_version)`` 唯一
（同一样本同一指标重复计算 → 复用既有行，不产生重复结果）。
⚠️ 只写 Python 执行域的 ``evaluation_result``；Dataset/Job 治理状态归 Java。
"""

from __future__ import annotations

from dataclasses import dataclass
from decimal import Decimal
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session, sessionmaker

from ai_platform.infrastructure.db.models import EvaluationResult


@dataclass(frozen=True, slots=True)
class EvaluationResultFact:
    result_id: int
    tenant_id: int
    execution_id: int
    platform_job_id: int
    case_id: str
    metric: str
    metric_version: str
    value: float | None
    output_ref: str | None


class SqlAlchemyEvaluationResultStore:
    """evaluation_result 的 SQLAlchemy 实现（幂等写入 + 按 job 查询/聚合）。"""

    def __init__(self, factory: sessionmaker[Session]) -> None:
        self._factory = factory

    def record(
        self,
        *,
        tenant_id: int,
        execution_id: int,
        platform_job_id: int,
        case_id: str,
        metric: str,
        metric_version: str,
        value: float | None,
        output_ref: str | None = None,
    ) -> tuple[EvaluationResultFact, bool]:
        """幂等写入一条指标结果（唯一键重复 → 返回既有记录）。"""
        with self._factory() as session:
            existing = session.scalars(
                select(EvaluationResult).where(
                    EvaluationResult.tenant_id == tenant_id,
                    EvaluationResult.platform_job_id == platform_job_id,
                    EvaluationResult.case_id == case_id,
                    EvaluationResult.metric == metric,
                    EvaluationResult.metric_version == metric_version,
                )
            ).first()
            if existing is not None:
                return self._fact(existing), False
            row = EvaluationResult(
                tenant_id=tenant_id,
                execution_id=execution_id,
                platform_job_id=platform_job_id,
                case_id=case_id,
                metric=metric,
                metric_version=metric_version,
                value=None if value is None else Decimal(str(value)),
                output_ref=output_ref,
            )
            session.add(row)
            session.commit()
            session.refresh(row)
            return self._fact(row), True

    def list_by_job(self, tenant_id: int, platform_job_id: int) -> list[EvaluationResultFact]:
        with self._factory() as session:
            rows = session.scalars(
                select(EvaluationResult)
                .where(
                    EvaluationResult.tenant_id == tenant_id,
                    EvaluationResult.platform_job_id == platform_job_id,
                )
                .order_by(EvaluationResult.id)
            ).all()
        return [self._fact(r) for r in rows]

    def summarize(self, tenant_id: int, platform_job_id: int) -> dict[str, float]:
        """按 metric 聚合均值（Job Summary）。"""
        buckets: dict[str, list[float]] = {}
        for fact in self.list_by_job(tenant_id, platform_job_id):
            if fact.value is None:
                continue
            buckets.setdefault(fact.metric, []).append(float(fact.value))
        return {
            metric: round(sum(values) / len(values), 4)
            for metric, values in buckets.items()
            if values
        }

    @staticmethod
    def _fact(row: EvaluationResult) -> EvaluationResultFact:
        return EvaluationResultFact(
            result_id=int(row.id or 0),
            tenant_id=int(row.tenant_id),
            execution_id=int(row.execution_id),
            platform_job_id=int(row.platform_job_id),
            case_id=row.case_id,
            metric=row.metric,
            metric_version=row.metric_version,
            value=None if row.value is None else float(row.value),
            output_ref=row.output_ref,
        )


def build_evaluation_result_store(engine: Any) -> SqlAlchemyEvaluationResultStore:
    from ai_platform.infrastructure.db.session import session_factory

    return SqlAlchemyEvaluationResultStore(session_factory(engine))


__all__ = [
    "EvaluationResultFact",
    "SqlAlchemyEvaluationResultStore",
    "build_evaluation_result_store",
]