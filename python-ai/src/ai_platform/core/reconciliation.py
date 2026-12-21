"""对账事实读取端口（core 契约；modules 与 infrastructure 共用）。

依据：CONTRACT-008 §18（对账与恢复）；分层规则（core ← infrastructure ← modules）。

- 本端口只声明**只读事实查询**（engine_execution 快照 + engine_event 序列）；
- SQLAlchemy 实现在 `infrastructure/db/reconciliation_repository.py`；
- 用例编排在 `modules/reconciliation/service.py`；
- 两者都只依赖 core，避免 modules ↔ infrastructure 反向依赖。
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Protocol


@dataclass(frozen=True, slots=True)
class EventFact:
    """引擎事件事实（engine_event 行）。"""

    eventId: int
    executionId: int
    eventSeq: int
    eventType: str
    schemaVersion: str
    payload: dict[str, Any]
    occurredAt: str


@dataclass(frozen=True, slots=True)
class ExecutionSnapshot:
    """执行快照（engine_execution 行）。"""

    executionId: int
    platformRunId: int
    platformTaskId: int | None
    status: str
    lastEventSequence: int
    manifestHash: str
    errorCode: str | None
    startedAt: str | None
    finishedAt: str | None
    updatedAt: str | None


@dataclass(frozen=True, slots=True)
class ReconciliationSnapshot:
    execution: ExecutionSnapshot | None
    events: list[EventFact] = field(default_factory=list)
    nextCursor: str | None = None


class ReconciliationFactReader(Protocol):
    """对账事实只读端口（infrastructure 提供 SQLAlchemy 实现）。"""

    def latest_execution(self, tenant_id: int, run_id: int | None) -> ExecutionSnapshot | None: ...

    def list_events(
        self,
        tenant_id: int,
        execution_id: int,
        cursor: int | None,
        limit: int,
    ) -> list[EventFact]: ...


__all__ = [
    "EventFact",
    "ExecutionSnapshot",
    "ReconciliationFactReader",
    "ReconciliationSnapshot",
]