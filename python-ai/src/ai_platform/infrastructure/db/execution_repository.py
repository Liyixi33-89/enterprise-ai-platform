"""执行事实与租约的 SQLAlchemy 实现（infrastructure 层；实现 core 端口）。

表归属：engine_execution / engine_inbox / engine_event / engine_checkpoint /
engine_outbox ∈ ai_engine_db（DB-009 / DB-011）。所有查询带 tenant_id，跨租户不可见。

⚠️ 租约与 fencing：所有状态提交必须携带 (owner, fencing_token) 且当前租约未过期；
旧 Worker 复活后提交 → 条件不满足 → 返回 False（拒绝写状态）。
"""

from __future__ import annotations

import hashlib
import json
import uuid
from datetime import UTC, datetime
from typing import Any

from sqlalchemy import func, select, update
from sqlalchemy.engine import Engine
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session, sessionmaker

from ai_platform.core.execution import (
    CheckpointRecord,
    EventRecord,
    ExecutionRecord,
    InboxDecision,
)
from ai_platform.infrastructure.db.models import (
    EngineCheckpoint,
    EngineEvent,
    EngineExecution,
    EngineInbox,
    EngineOutbox,
)
from ai_platform.infrastructure.db.session import session_factory

TOPIC_EVENTS = "engine.platform.events"
TERMINAL_STATUSES = ("SUCCESS", "FAILED", "CANCELED", "TIMED_OUT")


def _utcnow() -> datetime:
    return datetime.now(UTC)


def _as_utc(value: datetime | None) -> datetime | None:
    """SQLite 读回的是 naive 时间；统一视为 UTC，避免与本进程 aware 时间比较报错。"""
    if value is None:
        return None
    if value.tzinfo is None:
        return value.replace(tzinfo=UTC)
    return value.astimezone(UTC)


def _canonical_hash(payload: dict[str, Any]) -> str:
    body = json.dumps(payload, sort_keys=True, separators=(",", ":"), default=str).encode()
    return hashlib.sha256(body).hexdigest()


def _record(row: EngineExecution) -> ExecutionRecord:
    return ExecutionRecord(
        execution_id=row.id,
        tenant_id=row.tenant_id,
        platform_run_id=row.platform_run_id,
        platform_task_id=row.platform_task_id,
        execution_type=row.execution_type,
        execution_status=row.execution_status,
        manifest_id=row.manifest_id,
        manifest_hash=row.manifest_hash,
        deadline_at=_as_utc(row.deadline_at),  # type: ignore[arg-type]
        fencing_token=row.fencing_token,
        last_event_sequence=row.last_event_sequence,
        lease_owner=row.lease_owner,
        lease_until=_as_utc(row.lease_until),
        current_checkpoint_id=row.current_checkpoint_id,
        error_code=row.error_code,
        cancel_requested=row.cancel_requested_at is not None,
    )


class SqlAlchemyExecutionRepository:
    """{@code ExecutionRepository} 的 SQLAlchemy 实现。"""

    def __init__(self, factory: sessionmaker[Session]) -> None:
        self._session_factory = factory

    # ------------------------------------------------------------------ reads

    def find_execution_by_run(
        self, tenant_id: int, platform_run_id: int
    ) -> ExecutionRecord | None:
        with self._session_factory() as session:
            row = session.scalars(
                select(EngineExecution).where(
                    EngineExecution.tenant_id == tenant_id,
                    EngineExecution.platform_run_id == platform_run_id,
                )
            ).first()
            return None if row is None else _record(row)

    def find_execution_by_id(self, tenant_id: int, execution_id: int) -> ExecutionRecord | None:
        with self._session_factory() as session:
            row = session.scalars(
                select(EngineExecution).where(
                    EngineExecution.tenant_id == tenant_id,
                    EngineExecution.id == execution_id,
                )
            ).first()
            return None if row is None else _record(row)

    # ---------------------------------------------------------------- command

    def register_command(
        self,
        *,
        message_id: str,
        tenant_id: int,
        message_type: str,
        schema_version: str,
        producer: str,
        payload: dict[str, Any],
    ) -> InboxDecision:
        """命令幂等登记（engine_inbox.message_id 唯一）。

        同 commandId 同内容 → duplicate（复用已处理结果）；
        同 commandId 不同内容 → conflict（拒绝并记录安全事件，CONTRACT-008 §11.2）。
        """
        mid = uuid.UUID(str(message_id))
        payload_hash = _canonical_hash(payload)
        with self._session_factory() as session:
            existing = session.scalars(
                select(EngineInbox).where(EngineInbox.message_id == mid)
            ).first()
            if existing is not None:
                if existing.payload_hash == payload_hash and existing.tenant_id == tenant_id:
                    return InboxDecision(accepted=False, duplicate=True)
                return InboxDecision(accepted=False, conflict=True)
            row = EngineInbox(
                message_id=mid,
                tenant_id=tenant_id,
                message_type=message_type,
                message_kind="COMMAND",
                schema_version=schema_version,
                producer=producer,
                payload_json=payload,
                payload_hash=payload_hash,
                status="RECEIVED",
            )
            session.add(row)
            try:
                session.commit()
            except IntegrityError:
                session.rollback()
                return InboxDecision(accepted=False, duplicate=True)
            return InboxDecision(accepted=True)

    def mark_inbox_status(
        self, message_id: str, status: str, error_code: str | None = None
    ) -> None:
        mid = uuid.UUID(str(message_id))
        with self._session_factory() as session:
            session.execute(
                update(EngineInbox)
                .where(EngineInbox.message_id == mid)
                .values(status=status, error_code=error_code, updated_at=_utcnow())
            )
            session.commit()

    # -------------------------------------------------------------- execution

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
    ) -> tuple[ExecutionRecord, bool]:
        """幂等创建执行：同 (tenant, platform_run_id) 返回既有（created=False）。"""
        with self._session_factory() as session:
            existing = session.scalars(
                select(EngineExecution).where(
                    EngineExecution.tenant_id == tenant_id,
                    EngineExecution.platform_run_id == platform_run_id,
                )
            ).first()
            if existing is not None:
                return _record(existing), False
            now = _utcnow()
            row = EngineExecution(
                id=self._next_id(session, EngineExecution),
                tenant_id=tenant_id,
                platform_run_id=platform_run_id,
                platform_task_id=platform_task_id,
                execution_type=execution_type,
                execution_status="ACCEPTED",
                manifest_id=manifest_id,
                manifest_hash=manifest_hash,
                manifest_schema_version=manifest_schema_version,
                manifest_json=manifest_json,
                execution_config_hash=execution_config_hash,
                deadline_at=deadline_at,
                last_event_sequence=0,
                fencing_token=0,
                created_at=now,
                updated_at=now,
            )
            session.add(row)
            try:
                session.flush()
            except IntegrityError:
                session.rollback()
                again = session.scalars(
                    select(EngineExecution).where(
                        EngineExecution.tenant_id == tenant_id,
                        EngineExecution.platform_run_id == platform_run_id,
                    )
                ).first()
                if again is None:
                    raise
                return _record(again), False
            self._append_event(session, tenant_id, row, "ExecutionAccepted",
                              {"status": "ACCEPTED"}, now, emit_outbox=True)
            session.commit()
            return _record(row), True

    # ------------------------------------------------------------------ lease

    def claim_lease(
        self, tenant_id: int, execution_id: int, owner: str, lease_until: datetime, now: datetime
    ) -> ExecutionRecord | None:
        """抢占执行租约：ACCEPTED/QUEUED 或租约已过期的 RUNNING/WAITING 可被抢占。

        fencing_token 单调递增；旧 Worker 持旧 token 提交时会被拒绝（见 commit_with_fence）。
        """
        with self._session_factory() as session:
            row = session.scalars(
                select(EngineExecution)
                .where(
                    EngineExecution.tenant_id == tenant_id,
                    EngineExecution.id == execution_id,
                )
                .with_for_update()
            ).first()
            if row is None:
                return None
            lease_until_row = _as_utc(row.lease_until)
            # CANCEL_REQUESTED 也可抢占：Worker claim 后在安全停止点直接收敛为 CANCELED
            claimable = row.execution_status in ("ACCEPTED", "QUEUED", "CANCEL_REQUESTED")
            lease_expired = (
                row.execution_status in ("RUNNING", "WAITING")
                and (lease_until_row is None or lease_until_row <= now)
            )
            if not (claimable or lease_expired):
                return None
            row.execution_status = "RUNNING"
            row.lease_owner = owner
            row.lease_until = lease_until
            row.fencing_token = row.fencing_token + 1
            row.heartbeat_at = now
            if row.started_at is None:
                row.started_at = now
            row.updated_at = now
            row.row_version = row.row_version + 1
            self._append_event(session, tenant_id, row, "ExecutionStarted",
                               {"status": "RUNNING"}, now, emit_outbox=True)
            session.commit()
            return _record(row)

    def renew_lease(
        self,
        tenant_id: int,
        execution_id: int,
        owner: str,
        fencing_token: int,
        lease_until: datetime,
    ) -> bool:
        now = _utcnow()
        with self._session_factory() as session:
            result = session.execute(
                update(EngineExecution)
                .where(
                    EngineExecution.tenant_id == tenant_id,
                    EngineExecution.id == execution_id,
                    EngineExecution.lease_owner == owner,
                    EngineExecution.fencing_token == fencing_token,
                    EngineExecution.execution_status == "RUNNING",
                )
                .values(lease_until=lease_until, heartbeat_at=now, updated_at=now)
            )
            session.commit()
            rowcount: int = int(getattr(result, "rowcount", 0) or 0)
            return rowcount == 1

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
    ) -> bool:
        """带 fencing 校验的原子提交（状态 + 事件 + checkpoint + outbox 同事务）。

        校验：owner 匹配、fencing_token 匹配、租约未过期；不匹配 → False（拒绝写状态）。
        终态唯一：已处于终态的 execution 不允许再被改写（返回 False）。
        """
        with self._session_factory() as session:
            row = session.scalars(
                select(EngineExecution)
                .where(
                    EngineExecution.tenant_id == tenant_id,
                    EngineExecution.id == execution_id,
                )
                .with_for_update()
            ).first()
            if row is None:
                return False
            lease_until = _as_utc(row.lease_until)
            if (
                row.lease_owner != owner
                or row.fencing_token != fencing_token
                or lease_until is None
                or lease_until < now
            ):
                return False
            if row.execution_status in TERMINAL_STATUSES:
                return False

            if new_status is not None:
                row.execution_status = new_status
            if error_code is not None:
                row.error_code = error_code
            if error_summary is not None:
                row.error_summary = error_summary
            if started and row.started_at is None:
                row.started_at = now
            if finished:
                row.finished_at = now
                row.lease_owner = None
                row.lease_until = None
            row.updated_at = now
            row.row_version = row.row_version + 1

            if event_type is not None and event_payload is not None:
                self._append_event(session, tenant_id, row, event_type, event_payload, now,
                                   emit_outbox=outbox_type is None)
            if checkpoint_state is not None:
                self._append_checkpoint(session, tenant_id, row, checkpoint_state,
                                        next_action, fencing_token)
            if outbox_type is not None and outbox_payload is not None:
                self._add_outbox(session, tenant_id, row, event_seq=row.last_event_sequence,
                                 payload=outbox_payload, now=now,
                                 message_type=outbox_type)
            session.commit()
            return True

    def mark_cancel_requested(
        self, tenant_id: int, execution_id: int, now: datetime
    ) -> ExecutionRecord | None:
        """记录取消意图（仅非终态）；不直接置 CANCELED（取消意图不是终态）。"""
        with self._session_factory() as session:
            row = session.scalars(
                select(EngineExecution)
                .where(
                    EngineExecution.tenant_id == tenant_id,
                    EngineExecution.id == execution_id,
                )
                .with_for_update()
            ).first()
            if row is None:
                return None
            if row.execution_status in TERMINAL_STATUSES:
                return _record(row)
            row.cancel_requested_at = _as_utc(row.cancel_requested_at) or now
            # ⚠️ UNKNOWN 不因取消请求被抹掉（CONTRACT-007 §15.2：取消不抹 UNKNOWN，
            #    无法取消的外部操作必须进入核验流程）——只记录取消意图，状态保持 UNKNOWN。
            if row.execution_status != "RUNNING" and row.execution_status != "UNKNOWN":
                row.execution_status = "CANCEL_REQUESTED"
            row.updated_at = now
            session.commit()
            return _record(row)

    def list_expired_leases(self, now: datetime, limit: int = 50) -> list[ExecutionRecord]:
        with self._session_factory() as session:
            rows = session.scalars(
                select(EngineExecution)
                .where(
                    EngineExecution.execution_status.in_(("RUNNING", "WAITING")),
                    EngineExecution.lease_until.is_not(None),
                )
                .order_by(EngineExecution.lease_until)
                .limit(limit)
            ).all()
            out: list[ExecutionRecord] = []
            for row in rows:
                lease_until = _as_utc(row.lease_until)
                if lease_until is not None and lease_until < now:
                    out.append(_record(row))
            return out

    def list_claimable(self, limit: int = 50) -> list[ExecutionRecord]:
        """待抢占执行：ACCEPTED / QUEUED（按创建顺序）。"""
        with self._session_factory() as session:
            rows = session.scalars(
                select(EngineExecution)
                .where(EngineExecution.execution_status.in_(("ACCEPTED", "QUEUED")))
                .order_by(EngineExecution.id)
                .limit(limit)
            ).all()
            return [_record(r) for r in rows]

    def requeue_for_resume(
        self,
        tenant_id: int,
        execution_id: int,
        now: datetime,
        *,
        approval_ticket: dict[str, Any] | None = None,
    ) -> bool:
        """恢复：非终态且非 UNKNOWN 的执行置回 QUEUED（由下一次 claim 重新租约）。

        ``approval_ticket``（interrupt/resume，CONTRACT-007 §12.4）：审批通过后由 Java
        ResumeRun 下发的一次性票据。写入新的 checkpoint（state 合并 approvalTicket），
        由 Worker 恢复时注入执行上下文；票据只在 Java 侧真实校验/消费后才有效。
        """
        with self._session_factory() as session:
            row = session.scalars(
                select(EngineExecution)
                .where(
                    EngineExecution.tenant_id == tenant_id,
                    EngineExecution.id == execution_id,
                )
                .with_for_update()
            ).first()
            if (
                row is None
                or row.execution_status in TERMINAL_STATUSES
                or row.execution_status == "UNKNOWN"
            ):
                return False
            if row.execution_status == "WAITING_APPROVAL" and not approval_ticket:
                return False
            if approval_ticket:
                prev = session.scalars(
                    select(EngineCheckpoint)
                    .where(
                        EngineCheckpoint.tenant_id == tenant_id,
                        EngineCheckpoint.execution_id == execution_id,
                    )
                    .order_by(EngineCheckpoint.checkpoint_sequence.desc())
                ).first()
                state: dict[str, Any] = (
                    dict(prev.state_json) if prev is not None and prev.state_json else {}
                )
                state["approvalTicket"] = approval_ticket
                seq = 1 if prev is None else prev.checkpoint_sequence + 1
                cp_id = self._next_id(session, EngineCheckpoint)
                session.add(
                    EngineCheckpoint(
                        id=cp_id,
                        tenant_id=tenant_id,
                        execution_id=execution_id,
                        checkpoint_sequence=seq,
                        graph_version="v1",
                        runtime_version="1.0",
                        state_schema_version="1.0",
                        state_json=state,
                        state_hash=_canonical_hash(state),
                        next_action=prev.next_action if prev is not None else None,
                        parent_checkpoint_id=row.current_checkpoint_id,
                        fencing_token=row.fencing_token,
                    )
                )
                row.current_checkpoint_id = cp_id
            row.execution_status = "QUEUED"
            row.cancel_requested_at = None
            row.updated_at = now
            row.row_version = row.row_version + 1
            session.commit()
            return True

    def manifest_json(self, tenant_id: int, execution_id: int) -> dict[str, Any]:
        with self._session_factory() as session:
            row = session.scalars(
                select(EngineExecution).where(
                    EngineExecution.tenant_id == tenant_id,
                    EngineExecution.id == execution_id,
                )
            ).first()
            if row is None:
                return {}
            return dict(row.manifest_json or {})

    def find_latest_checkpoint(
        self, tenant_id: int, execution_id: int
    ) -> CheckpointRecord | None:
        with self._session_factory() as session:
            row = session.scalars(
                select(EngineCheckpoint)
                .where(
                    EngineCheckpoint.tenant_id == tenant_id,
                    EngineCheckpoint.execution_id == execution_id,
                )
                .order_by(EngineCheckpoint.checkpoint_sequence.desc())
            ).first()
            if row is None:
                return None
            return CheckpointRecord(
                checkpoint_id=row.id,
                execution_id=row.execution_id,
                checkpoint_sequence=row.checkpoint_sequence,
                state_json=dict(row.state_json),
                next_action=row.next_action,
                fencing_token=row.fencing_token,
            )

    def list_events(
        self, tenant_id: int, execution_id: int, cursor: int | None, limit: int
    ) -> list[EventRecord]:
        with self._session_factory() as session:
            stmt = select(EngineEvent).where(
                EngineEvent.tenant_id == tenant_id,
                EngineEvent.execution_id == execution_id,
            )
            if cursor is not None:
                stmt = stmt.where(EngineEvent.event_sequence > cursor)
            rows = session.scalars(
                stmt.order_by(EngineEvent.event_sequence).limit(limit)
            ).all()
            return [
                EventRecord(
                    event_id=r.id,
                    execution_id=r.execution_id,
                    event_sequence=r.event_sequence,
                    event_type=r.event_type,
                    schema_version=r.event_schema_version,
                    payload=dict(r.event_payload),
                    occurred_at=_as_utc(r.occurred_at),  # type: ignore[arg-type]
                )
                for r in rows
            ]

    # ---------------------------------------------------------------- helpers

    def _append_event(
        self,
        session: Session,
        tenant_id: int,
        row: EngineExecution,
        event_type: str,
        payload: dict[str, Any],
        now: datetime,
        *,
        emit_outbox: bool,
    ) -> int:
        seq = row.last_event_sequence + 1
        session.add(
            EngineEvent(
                id=self._next_id(session, EngineEvent),
                tenant_id=tenant_id,
                execution_id=row.id,
                event_sequence=seq,
                event_type=event_type,
                event_schema_version="1.0",
                event_payload=payload,
                occurred_at=now,
            )
        )
        row.last_event_sequence = seq
        if emit_outbox:
            self._add_outbox(session, tenant_id, row, event_seq=seq, payload=payload, now=now,
                             message_type="RunStatusChanged")
        return seq

    def _append_checkpoint(
        self,
        session: Session,
        tenant_id: int,
        row: EngineExecution,
        state: dict[str, Any],
        next_action: str | None,
        fencing_token: int,
    ) -> None:
        prev = session.scalars(
            select(EngineCheckpoint)
            .where(
                EngineCheckpoint.tenant_id == tenant_id,
                EngineCheckpoint.execution_id == row.id,
            )
            .order_by(EngineCheckpoint.checkpoint_sequence.desc())
        ).first()
        seq = 1 if prev is None else prev.checkpoint_sequence + 1
        cp_id = self._next_id(session, EngineCheckpoint)
        session.add(
            EngineCheckpoint(
                id=cp_id,
                tenant_id=tenant_id,
                execution_id=row.id,
                checkpoint_sequence=seq,
                graph_version="v1",
                runtime_version="1.0",
                state_schema_version="1.0",
                state_json=state,
                state_hash=_canonical_hash(state),
                next_action=next_action,
                parent_checkpoint_id=row.current_checkpoint_id,
                fencing_token=fencing_token,
            )
        )
        row.current_checkpoint_id = cp_id

    def _add_outbox(
        self,
        session: Session,
        tenant_id: int,
        row: EngineExecution,
        *,
        event_seq: int,
        payload: dict[str, Any],
        now: datetime,
        message_type: str,
    ) -> None:
        """写入 engine_outbox 事实信封（status=PENDING；Relay 发布到 engine.platform.events）。"""
        event_id = str(uuid.uuid4())
        full_payload = {
            "runId": str(row.platform_run_id),
            "taskId": None if row.platform_task_id is None else str(row.platform_task_id),
            "executionId": str(row.id),
            "status": payload.get("status"),
            "eventSeq": event_seq,
            "occurredAt": now.isoformat(),
            "waitingReason": payload.get("waitingReason"),
            "errorCode": payload.get("errorCode"),
            "reconciliationRequired": bool(payload.get("reconciliationRequired", False)),
        }
        envelope = {
            "schemaVersion": "1.0",
            "eventId": event_id,
            "producer": "python-ai-engine",
            "type": "RunStatusChanged",
            "tenantId": str(tenant_id),
            "runId": str(row.platform_run_id),
            "aggregateType": "RUN",
            "aggregateId": f"run:{row.platform_run_id}",
            "aggregateVersion": event_seq,
            "manifestHash": row.manifest_hash,
            "occurredAt": now.isoformat(),
            "payloadHash": _canonical_hash(full_payload),
            "payload": full_payload,
        }
        session.add(
            EngineOutbox(
                message_id=uuid.UUID(event_id),
                tenant_id=tenant_id,
                message_type=message_type,
                message_kind="EVENT",
                schema_version="1.0",
                producer="python-ai-engine",
                consumer="java-platform",
                aggregate_type="RUN",
                aggregate_id=f"run:{row.platform_run_id}",
                aggregate_sequence=event_seq,
                command_id=None,
                correlation_id=uuid.UUID(event_id),
                causation_id=None,
                payload_json=envelope,
                payload_hash=_canonical_hash(envelope),
                topic_code=TOPIC_EVENTS,
                partition_key=str(row.platform_run_id),
                priority=5,
                status="PENDING",
                attempt_count=0,
                max_attempts=20,
                fencing_token=0,
                occurred_at=now,
            )
        )

    def _next_id(self, session: Session, table: type[Any]) -> int:
        """应用分配主键（BIGINT 无 IDENTITY）：当前最大 id + 1。"""
        max_id = session.scalar(select(func.max(table.id)))
        return int(max_id or 0) + 1


def build_execution_repository(engine: Engine) -> SqlAlchemyExecutionRepository:
    """装配 root 使用：构造 SQLAlchemy 执行仓储。"""
    return SqlAlchemyExecutionRepository(session_factory(engine))


__all__ = [
    "TOPIC_EVENTS",
    "SqlAlchemyExecutionRepository",
    "build_execution_repository",
]