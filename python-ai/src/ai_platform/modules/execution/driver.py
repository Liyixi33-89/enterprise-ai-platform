"""执行驱动：扫描可执行 execution 并交给真实执行器（M2.1/M2.2）。

- 待执行集合：ACCEPTED / QUEUED（`list_claimable`）；
- 每个 execution 由 `ExecutionRunner` claim 租约后执行（fencing_token 保护）；
- 单条失败不影响其他 execution（异常隔离并计入 failed）；
- 租约到期扫描：`release_expired` 只返回候选，真正的接管由下一次 claim 完成
  （不永久等待新 MQ 消息：Workflow与异步任务设计 §4）。

⚠️ 本模块只依赖 core 与 modules（分层契约：不 import infrastructure）。
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Protocol

from ai_platform.core.execution import ExecutionRecord
from ai_platform.modules.execution.runner import ExecutionRunner


class _WorkerLike(Protocol):
    @property
    def repository(self) -> Any: ...


@dataclass(frozen=True, slots=True)
class DrainReport:
    claimed: int = 0
    succeeded: int = 0
    failed: int = 0
    canceled: int = 0
    unknown: int = 0
    skipped: int = 0
    outcomes: list[dict[str, Any]] = field(default_factory=list)

    def to_dict(self) -> dict[str, Any]:
        return {
            "claimed": self.claimed,
            "succeeded": self.succeeded,
            "failed": self.failed,
            "canceled": self.canceled,
            "unknown": self.unknown,
            "skipped": self.skipped,
            "outcomes": self.outcomes,
        }


class ExecutionDriver:
    """从可执行队列取任务并执行（同步；适合线程池/调度器调用）。"""

    def __init__(self, worker: _WorkerLike, runner: ExecutionRunner) -> None:
        self._worker = worker
        self._runner = runner

    def drain(self, limit: int = 10) -> DrainReport:
        records: list[ExecutionRecord] = self._worker.repository.list_claimable(limit)
        claimed = succeeded = failed = canceled = unknown = skipped = 0
        outcomes: list[dict[str, Any]] = []
        for record in records:
            try:
                outcome = self._runner.run_execution(record)
            except Exception as exc:  # pragma: no cover - runner 已收敛异常，此处仅兜底
                skipped += 1
                outcomes.append({"executionId": record.execution_id,
                                 "status": "ERROR", "error": type(exc).__name__})
                continue
            outcomes.append({
                "executionId": outcome.execution_id,
                "status": outcome.status,
                "error": outcome.error,
            })
            if outcome.status == "NOT_CLAIMED" or outcome.status == "LEASE_LOST":
                skipped += 1
                continue
            claimed += 1
            if outcome.status == "SUCCESS":
                succeeded += 1
            elif outcome.status == "CANCELED":
                canceled += 1
            elif outcome.status == "UNKNOWN":
                unknown += 1
            else:
                failed += 1
        return DrainReport(claimed=claimed, succeeded=succeeded, failed=failed,
                           canceled=canceled, unknown=unknown, skipped=skipped,
                           outcomes=outcomes)


__all__ = ["DrainReport", "ExecutionDriver"]