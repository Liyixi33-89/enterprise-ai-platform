"""执行命令/调度端口（core 契约；modules 与 infrastructure 共用）。

依据：CONTRACT-008 §3.5/§11/§18；Workflow与异步任务设计 §4（租约与调度）；
分层规则（core ← infrastructure ← modules）：modules 只依赖本文件的端口与数据类，
SQLAlchemy 实现在 infrastructure，由 apps 装配根注入。
"""

from __future__ import annotations

from dataclasses import dataclass, field
from datetime import datetime
from typing import Any, Protocol


@dataclass(frozen=True, slots=True)
class CommandEnvelope:
    """Java → Python 命令信封（event-envelope 字段 + ExecuteRun/CancelRun/ResumeRun payload）。"""

    command_id: str
    type: str
    tenant_id: int
    run_id: int | None
    payload: dict[str, Any]


class ExecutionAborted(Exception):
    """执行被中止（租约丢失 /  fencing 失效 / 取消请求）。"""


class ExecutionHooks(Protocol):
    """执行钩子端口（modules 层 runner 用它把进度写回租约/checkpoint/event）。"""

    async def on_progress(
        self,
        event_type: str,
        payload: dict[str, Any],
        checkpoint: dict[str, Any] | None = None,
        next_action: str | None = None,
    ) -> bool: ...

    def should_stop(self) -> bool: ...


@dataclass(frozen=True, slots=True)
class ManifestSnapshot:
    """冻结 Manifest（由 Java 侧 {@code GET /internal/v1/runs/{runId}/manifest} 提供）。"""

    manifest_hash: str
    entry_type: str
    entry_version_id: int
    content: dict[str, Any]


class ManifestProvider(Protocol):
    """Manifest 来源端口（infrastructure 提供 HTTP 实现）。"""

    def fetch(self, tenant_id: int, run_id: int) -> ManifestSnapshot | None: ...


@dataclass(frozen=True, slots=True)
class ExecutionRecord:
    """engine_execution 视图（不可变快照字段 + 租约/状态）。"""

    execution_id: int
    tenant_id: int
    platform_run_id: int
    platform_task_id: int | None
    execution_type: str
    execution_status: str
    manifest_id: int
    manifest_hash: str
    deadline_at: datetime
    fencing_token: int
    last_event_sequence: int
    lease_owner: str | None
    lease_until: datetime | None
    current_checkpoint_id: int | None
    error_code: str | None
    cancel_requested: bool = False


@dataclass(frozen=True, slots=True)
class CheckpointRecord:
    """engine_checkpoint 视图（恢复用）。"""

    checkpoint_id: int
    execution_id: int
    checkpoint_sequence: int
    state_json: dict[str, Any]
    next_action: str | None
    fencing_token: int


@dataclass(frozen=True, slots=True)
class EventRecord:
    """engine_event 视图（SSE/对账用）。"""

    event_id: int
    execution_id: int
    event_sequence: int
    event_type: str
    schema_version: str
    payload: dict[str, Any]
    occurred_at: datetime


@dataclass(frozen=True, slots=True)
class InboxDecision:
    """命令去重结果：ACCEPTED（新命令）/ 已处理结果复用 / 冲突拒绝。"""

    accepted: bool
    duplicate: bool = False
    conflict: bool = False
    payload: dict[str, Any] = field(default_factory=dict)


class ExecutionRepository(Protocol):
    """执行存储端口（infrastructure 提供 SQLAlchemy 实现）。"""

    def find_execution_by_run(
        self, tenant_id: int, platform_run_id: int
    ) -> ExecutionRecord | None: ...

    def find_execution_by_id(self, tenant_id: int, execution_id: int) -> ExecutionRecord | None: ...

    def register_command(
        self,
        *,
        message_id: str,
        tenant_id: int,
        message_type: str,
        schema_version: str,
        producer: str,
        payload: dict[str, Any],
    ) -> InboxDecision: ...

    def mark_inbox_status(
        self, message_id: str, status: str, error_code: str | None = None
    ) -> None: ...

    def create_or_get_execution(
        self,
        *,
        tenant_id: int,
        platform_run_id: int,
        platform_task_id: int | None,
        execution_type: str,
        manifest_id: int,
        manifest_hash: str,
        manifest_schema_version: str,
        manifest_json: dict[str, Any],
        execution_config_hash: str,
        deadline_at: datetime,
    ) -> tuple[ExecutionRecord, bool]: ...

    def claim_lease(
        self, tenant_id: int, execution_id: int, owner: str, lease_until: datetime, now: datetime
    ) -> ExecutionRecord | None: ...

    def renew_lease(
        self,
        tenant_id: int,
        execution_id: int,
        owner: str,
        fencing_token: int,
        lease_until: datetime,
    ) -> bool: ...

    def commit_with_fence(
        self,
        *,
        tenant_id: int,
        execution_id: int,
        owner: str,
        fencing_token: int,
        now: datetime,
        new_status: str | None = None,
        error_code: str | None = None,
        error_summary: str | None = None,
        finished: bool = False,
        event_type: str | None = None,
        event_payload: dict[str, Any] | None = None,
        checkpoint_state: dict[str, Any] | None = None,
        next_action: str | None = None,
        outbox_type: str | None = None,
        outbox_payload: dict[str, Any] | None = None,
        started: bool = False,
    ) -> bool: ...

    def mark_cancel_requested(
        self, tenant_id: int, execution_id: int, now: datetime
    ) -> ExecutionRecord | None: ...

    def list_expired_leases(self, now: datetime, limit: int = 50) -> list[ExecutionRecord]: ...

    def list_claimable(self, limit: int = 50) -> list[ExecutionRecord]: ...

    def requeue_for_resume(
        self, tenant_id: int, execution_id: int, now: datetime
    ) -> bool: ...

    def manifest_json(self, tenant_id: int, execution_id: int) -> dict[str, Any]: ...

    def find_latest_checkpoint(
        self, tenant_id: int, execution_id: int
    ) -> CheckpointRecord | None: ...

    def list_events(
        self, tenant_id: int, execution_id: int, cursor: int | None, limit: int
    ) -> list[EventRecord]: ...


__all__ = [
    "CheckpointRecord",
    "CommandEnvelope",
    "EventRecord",
    "ExecutionAborted",
    "ExecutionHooks",
    "ExecutionRecord",
    "ExecutionRepository",
    "InboxDecision",
    "ManifestProvider",
    "ManifestSnapshot",
]