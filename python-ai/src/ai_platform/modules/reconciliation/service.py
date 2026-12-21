"""对账事实查询服务（CONTRACT-008 §18；DB-009）。

返回引擎侧权威事实：
- engine_execution 状态快照（含 last_event_sequence / manifest_hash）；
- engine_event 事件序列（按 event_sequence 升序、有界 cursor 分页）。

⚠️ 只读：对账不得修改执行事实，也不得伪造事件（CONTRACT-008 §18.4）。
⚠️ 本模块只依赖 core 端口（{@link ReconciliationFactReader}）；SQLAlchemy 实现在
infrastructure 层，由 apps 装配根注入（分层契约：modules 不依赖 infrastructure）。
"""

from __future__ import annotations

from ai_platform.core.errors import ValidationError
from ai_platform.core.reconciliation import (
    EventFact,
    ExecutionSnapshot,
    ReconciliationFactReader,
    ReconciliationSnapshot,
)

MAX_EVENTS_DEFAULT = 100
MAX_EVENTS_LIMIT = 200


class ReconciliationService:
    """对账事实只读查询（tenant 范围由调用方 principal 决定）。"""

    def __init__(self, reader: ReconciliationFactReader) -> None:
        self._reader = reader

    def snapshot(
        self,
        tenant_id: int,
        *,
        run_id: int | None,
        cursor: int | None,
        limit: int,
    ) -> ReconciliationSnapshot:
        if limit < 1 or limit > MAX_EVENTS_LIMIT:
            raise ValidationError(
                "COMMON_INVALID_ARGUMENT",
                f"limit 必须在 [1, {MAX_EVENTS_LIMIT}] 之间",
            )
        execution = self._reader.latest_execution(tenant_id, run_id)
        if execution is None:
            return ReconciliationSnapshot(execution=None, events=[], nextCursor=None)
        events = self._reader.list_events(tenant_id, execution.executionId, cursor, limit)
        next_cursor = str(events[-1].eventSeq) if len(events) == limit else None
        return ReconciliationSnapshot(
            execution=execution,
            events=events,
            nextCursor=next_cursor,
        )


__all__ = [
    "MAX_EVENTS_DEFAULT",
    "MAX_EVENTS_LIMIT",
    "EventFact",
    "ExecutionSnapshot",
    "ReconciliationFactReader",
    "ReconciliationService",
    "ReconciliationSnapshot",
]