"""持久事件续传 / SSE 重放（CONTRACT-008 §16；API契约 §2；M2.2）。

规则（API契约 §2 GET /internal/v1/executions/{runId}/events）：
- `Last-Event-ID` 为 eventSeq 游标（只认整数 eventSeq；非法 → 422 COMMON_INVALID_ARGUMENT）；
- 未来游标（cursor > execution.last_event_sequence）→ 422（COMMON_INVALID_ARGUMENT）；
- 过期游标（事件已被清理，cursor < 最早保留 seq）→ 410（COMMON_RESOURCE_NOT_FOUND）；
- 断线不取消：GET 只读，不改变执行状态；
- 重放至少一次：客户端按 runId+eventSeq 去重；事件按 event_sequence 升序；
- SSE 帧：`id: {eventSeq}` / `event: {eventType}` / `data: {json}`。

⚠️ 本模块只依赖 core 端口与标准库（分层契约：modules 不 import infrastructure）。
"""

from __future__ import annotations

import json
from collections.abc import Iterator
from typing import Any

from ai_platform.core.errors import PlatformError
from ai_platform.core.execution import EventRecord, ExecutionRecord, ExecutionRepository

MAX_REPLAY_EVENTS = 500


class EventStreamError(PlatformError):
    """SSE 游标类错误（422 未来游标 / 非法游标）。"""

    def __init__(self, code: str, message: str, status_code: int) -> None:
        super().__init__(code, message, status_code=status_code)


class ExecutionEventStream:
    """事件续传服务（只读；不创建/不取消执行）。"""

    def __init__(self, repository: ExecutionRepository) -> None:
        self._repo = repository

    def resolve(
        self, tenant_id: int, run_id: int, last_event_id: str | None
    ) -> tuple[ExecutionRecord | None, list[EventRecord], bool]:
        """校验游标并返回 (执行, 事件列表, 是否还有更多)。

        Raises:
            EventStreamError: 422 非法游标；410 过期游标（事件已超出保留窗口）。
        """
        execution = self._repo.find_execution_by_run(tenant_id, run_id)
        if execution is None:
            return None, [], False
        cursor = self._parse_cursor(last_event_id)
        if cursor is not None and cursor < 0:
            raise EventStreamError("COMMON_INVALID_ARGUMENT", "Last-Event-ID 不能为负", 422)
        latest = execution.last_event_sequence
        # 未来游标：超过执行已产生的最大序号 → 422（客户端不能跳过尚未发生的事件）
        if cursor is not None and cursor > latest:
            raise EventStreamError(
                "COMMON_INVALID_ARGUMENT",
                f"Last-Event-ID {cursor} 超过执行当前最大序号 {latest}",
                422,
            )
        events = self._repo.list_events(
            tenant_id, execution.execution_id, cursor, MAX_REPLAY_EVENTS
        )
        if cursor is not None and cursor < latest:
            # 过期游标：游标之后的第一条保留事件与游标不连续 → 中间事件已被清理 → 410
            oldest = self._repo.list_events(tenant_id, execution.execution_id, None, 1)
            if oldest and oldest[0].event_sequence > cursor + 1:
                raise EventStreamError(
                    "COMMON_RESOURCE_NOT_FOUND",
                    "游标对应的事件已过期（超出保留窗口）",
                    410,
                )
            if not events:
                raise EventStreamError(
                    "COMMON_RESOURCE_NOT_FOUND",
                    "游标之后没有可重放事件（已超出保留窗口）",
                    410,
                )
        more = len(events) == MAX_REPLAY_EVENTS
        return execution, events, more

    def frames(
        self, tenant_id: int, run_id: int, last_event_id: str | None
    ) -> list[str]:
        """返回 SSE 帧列表（重放已持久化事件）。"""
        execution, events, _ = self.resolve(tenant_id, run_id, last_event_id)
        if execution is None:
            return []
        return [to_sse_frame(e) for e in events]

    def stream_iter(
        self,
        tenant_id: int,
        run_id: int,
        last_event_id: str | None,
        *,
        poll_interval_seconds: float = 0.2,
        idle_timeout_seconds: float = 2.0,
    ) -> Iterator[str]:
        """同步生成器：先重放历史，再轮询新事件直到 idle 超时（测试/代理用）。"""
        import time

        execution, events, _ = self.resolve(tenant_id, run_id, last_event_id)
        if execution is None:
            return
        for event in events:
            yield to_sse_frame(event)
        cursor = events[-1].event_sequence if events else (
            0 if last_event_id is None else int(last_event_id)
        )
        last_activity = time.monotonic()
        while time.monotonic() - last_activity < idle_timeout_seconds:
            fresh = self._repo.list_events(tenant_id, execution.execution_id, cursor, 50)
            if fresh:
                for event in fresh:
                    yield to_sse_frame(event)
                cursor = fresh[-1].event_sequence
                last_activity = time.monotonic()
                continue
            latest = self._repo.find_execution_by_id(tenant_id, execution.execution_id)
            if latest is None:
                return
            if latest.execution_status in ("SUCCESS", "FAILED", "CANCELED", "TIMED_OUT"):
                # 终态且无新事件：结束流
                return
            time.sleep(poll_interval_seconds)

    def latest_execution(self, tenant_id: int, run_id: int) -> ExecutionRecord | None:
        """读取执行当前状态（SSE 轮询用；只读）。"""
        return self._repo.find_execution_by_run(tenant_id, run_id)

    def incremental(self, tenant_id: int, run_id: int, cursor: int) -> list[EventRecord]:
        """读取 cursor 之后的新事件（升序）。"""
        execution = self._repo.find_execution_by_run(tenant_id, run_id)
        if execution is None:
            return []
        return self._repo.list_events(tenant_id, execution.execution_id, cursor, MAX_REPLAY_EVENTS)

    @staticmethod
    def _parse_cursor(raw: str | None) -> int | None:
        if raw is None or raw.strip() == "":
            return None
        try:
            return int(raw.strip())
        except ValueError as exc:
            raise EventStreamError(
                "COMMON_INVALID_ARGUMENT", "Last-Event-ID 必须是整数 eventSeq", 422
            ) from exc


def to_sse_frame(event: EventRecord) -> str:
    """SSE 帧：id=eventSeq，event=eventType，data=事件 JSON（含 payload 原样语义）。"""
    data: dict[str, Any] = {
        "eventId": str(event.event_id),
        "executionId": str(event.execution_id),
        "eventSeq": event.event_sequence,
        "eventType": event.event_type,
        "schemaVersion": event.schema_version,
        "payload": event.payload,
        "occurredAt": event.occurred_at.isoformat() if event.occurred_at else None,
    }
    return (
        f"id: {event.event_sequence}\n"
        f"event: {event.event_type}\n"
        f"data: {json.dumps(data, ensure_ascii=False, separators=(',', ':'))}\n\n"
    )


__all__ = ["EventStreamError", "ExecutionEventStream", "to_sse_frame"]