"""执行命令入口 / Worker 租约 / fencing / 终态唯一 / Outbox Relay 单测（M2.1）。

用内存 SQLite（仅验证业务语义；PG 特有约束由真实 PG 集成测试覆盖）。
"""

from __future__ import annotations

import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from sqlalchemy.engine import Engine

from ai_platform.core.config import Settings
from ai_platform.core.errors import ConflictError, ValidationError
from ai_platform.core.execution import CommandEnvelope
from ai_platform.core.outbox_relay import PendingOutbox
from ai_platform.infrastructure.db.execution_repository import SqlAlchemyExecutionRepository
from ai_platform.infrastructure.db.outbox_repository import SqlAlchemyOutboxStore
from ai_platform.infrastructure.db.session import create_db_engine, init_schema, session_factory
from ai_platform.modules.execution.outbox_relay import OutboxRelay
from ai_platform.modules.execution.service import ExecutionCommandService, ExecutionWorker

TENANT = 10001
MANIFEST = "a" * 64


def _cid(n: int) -> str:
    """测试用 commandId（必须是 UUID：engine_inbox.message_id 为 UUID 列）。"""
    return f"11111111-1111-1111-1111-{n:012d}"


@pytest.fixture()
def engine() -> Engine:
    settings = Settings(
        environment="test",
        database_url="sqlite+pysqlite:///:memory:",
        _env_file=None,  # type: ignore[call-arg]
    )
    eng = create_db_engine(settings)
    init_schema(eng, settings)
    yield eng
    eng.dispose()


def _repo(engine: Engine) -> SqlAlchemyExecutionRepository:
    return SqlAlchemyExecutionRepository(session_factory(engine))


def _execute_envelope(command_id: str | None = None, run_id: int = 20001,
                      manifest_hash: str = MANIFEST, **extra: Any) -> CommandEnvelope:
    resolved_cid = command_id or str(uuid.uuid4())
    payload: dict[str, Any] = {
        "schemaVersion": "1.0",
        "eventId": resolved_cid,
        "commandId": resolved_cid,
        "producer": "java-platform",
        "type": "ExecuteRun",
        "tenantId": str(TENANT),
        "runId": str(run_id),
        "manifestHash": manifest_hash,
        "occurredAt": "2026-12-21T09:00:00+00:00",
        "payload": {
            "commandId": resolved_cid,
            "runId": str(run_id),
            "taskId": "30001",
            "agentVersionId": "5001",
            "manifestId": "40001",
            "manifestHash": manifest_hash,
            "delegationRef": f"delegation-ref://run/{run_id}",
            "deadlineAt": "2026-12-21T10:00:00+00:00",
            "schemaVersion": "1.0",
        },
    }
    payload.update(extra)
    return CommandEnvelope(
        command_id=str(payload["commandId"]),
        type=str(payload["type"]),
        tenant_id=TENANT,
        run_id=int(str(payload["runId"])),
        payload=payload,
    )


# ------------------------------------------------------------------ 命令去重

def test_execute_run_creates_execution_and_is_command_idempotent(engine: Engine) -> None:
    svc = ExecutionCommandService(_repo(engine))
    cmd = _execute_envelope(_cid(1))
    first = svc.handle(cmd)
    assert first.status == "ACCEPTED"
    assert first.duplicate is False
    assert first.execution_id is not None

    # 相同 commandId 同内容重复投递 → 复用既有 execution，不重复创建
    second = svc.handle(_execute_envelope(_cid(1)))
    assert second.duplicate is True
    assert second.execution_id == first.execution_id

    execution = svc.get_execution(TENANT, 20001)
    assert execution is not None
    assert execution.execution_status == "ACCEPTED"
    assert execution.last_event_sequence == 1


def test_same_command_id_different_content_is_rejected(engine: Engine) -> None:
    svc = ExecutionCommandService(_repo(engine))
    svc.handle(_execute_envelope(_cid(2)))
    other = _execute_envelope(_cid(2), run_id=20002)
    with pytest.raises(ConflictError) as exc:
        svc.handle(other)
    assert exc.value.detail.code == "COMMON_IDEMPOTENCY_CONFLICT"


def test_execute_run_rejects_missing_version_choice(engine: Engine) -> None:
    svc = ExecutionCommandService(_repo(engine))
    env = _execute_envelope(_cid(3))
    inner = dict(env.payload["payload"])
    inner.pop("agentVersionId")
    env = CommandEnvelope(env.command_id, env.type, env.tenant_id, env.run_id,
                          {**env.payload, "payload": inner})
    with pytest.raises(ValidationError):
        svc.handle(env)


# -------------------------------------------------------------- 租约与 fencing

def test_worker_claim_renew_progress_and_terminal_unique(engine: Engine) -> None:
    svc = ExecutionCommandService(_repo(engine))
    svc.handle(_execute_envelope(_cid(10)))
    repo = _repo(engine)
    worker = ExecutionWorker(repo, worker_id="worker-A", lease_seconds=30)

    claimed = worker.claim(TENANT, 1)
    assert claimed is not None
    assert claimed.execution_status == "RUNNING"
    assert claimed.fencing_token == 1
    assert claimed.lease_owner == "worker-A"

    # 租约有效期内其他 Worker 不能抢占
    other = ExecutionWorker(repo, worker_id="worker-B")
    assert other.claim(TENANT, 1) is None

    assert worker.renew(TENANT, claimed) is True
    assert worker.progress(TENANT, claimed, {"status": "RUNNING"},
                           checkpoint_state={"nextNode": "n2"}) is True

    # 终态唯一：成功提交后再次提交（即便同 token）被拒
    assert worker.complete(TENANT, claimed, status="SUCCESS") is True
    assert worker.complete(TENANT, claimed, status="FAILED") is False

    final = repo.find_execution_by_id(TENANT, 1)
    assert final is not None
    assert final.execution_status == "SUCCESS"
    assert final.lease_owner is None
    cp = repo.find_latest_checkpoint(TENANT, 1)
    assert cp is not None and cp.state_json == {"nextNode": "n2"}


def test_expired_lease_can_be_claimed_by_new_worker_and_old_fencing_rejected(
    engine: Engine,
) -> None:
    svc = ExecutionCommandService(_repo(engine))
    svc.handle(_execute_envelope(_cid(20)))
    repo = _repo(engine)
    worker_a = ExecutionWorker(repo, worker_id="worker-A", lease_seconds=0)
    claimed_a = worker_a.claim(TENANT, 1)
    assert claimed_a is not None and claimed_a.fencing_token == 1

    # 租约过期（lease_seconds=0，现在已晚于 lease_until）→ worker-B 可抢占
    worker_b = ExecutionWorker(repo, worker_id="worker-B", lease_seconds=30)
    claimed_b = worker_b.claim(TENANT, 1)
    assert claimed_b is not None
    assert claimed_b.fencing_token == 2
    assert claimed_b.lease_owner == "worker-B"

    # 旧 Worker 复活：带旧 fencing_token 提交被拒
    assert worker_a.complete(TENANT, claimed_a, status="SUCCESS") is False
    assert worker_b.progress(TENANT, claimed_b, {"status": "RUNNING"}) is True

    final = repo.find_execution_by_id(TENANT, 1)
    assert final is not None
    assert final.execution_status == "RUNNING"
    assert final.fencing_token == 2


def test_list_expired_leases_returns_stale_running_executions(engine: Engine) -> None:
    svc = ExecutionCommandService(_repo(engine))
    svc.handle(_execute_envelope(_cid(30)))
    repo = _repo(engine)
    worker = ExecutionWorker(repo, worker_id="worker-A", lease_seconds=0)
    assert worker.claim(TENANT, 1) is not None

    expired = worker.release_expired(now=datetime.now(UTC) + timedelta(seconds=1))
    assert [e.execution_id for e in expired] == [1]


# -------------------------------------------------------------- 取消与恢复

def test_cancel_records_intent_not_terminal_and_is_idempotent(engine: Engine) -> None:
    svc = ExecutionCommandService(_repo(engine))
    svc.handle(_execute_envelope(_cid(40)))
    cancel = CommandEnvelope(
        command_id=_cid(101),
        type="CancelRun",
        tenant_id=TENANT,
        run_id=20001,
        payload={
            "commandId": _cid(101),
            "type": "CancelRun",
            "runId": "20001",
            "reason": "USER_REQUEST",
            "requestedAt": "2026-12-21T09:30:00+00:00",
        },
    )
    result = svc.handle(cancel)
    assert result.execution_id == 1
    assert result.status == "CANCEL_REQUESTED", "取消是意图不是终态"

    execution = svc.get_execution(TENANT, 20001)
    assert execution is not None
    assert execution.execution_status == "CANCEL_REQUESTED"


def test_resume_requires_same_manifest_hash(engine: Engine) -> None:
    svc = ExecutionCommandService(_repo(engine))
    svc.handle(_execute_envelope(_cid(50)))
    ok = svc.handle(CommandEnvelope(
        command_id=_cid(201),
        type="ResumeRun",
        tenant_id=TENANT,
        run_id=20001,
        payload={
            "commandId": _cid(201),
            "type": "ResumeRun",
            "runId": "20001",
            "executionId": "1",
            "checkpointRef": "checkpoint://run/20001",
            "manifestHash": MANIFEST,
        },
    ))
    assert ok.execution_id == 1

    with pytest.raises(ConflictError) as exc:
        svc.handle(CommandEnvelope(
            command_id=_cid(202),
            type="ResumeRun",
            tenant_id=TENANT,
            run_id=20001,
            payload={
                "commandId": _cid(202),
                "type": "ResumeRun",
                "runId": "20001",
                "executionId": "1",
                "checkpointRef": "checkpoint://run/20001",
                "manifestHash": "b" * 64,
            },
        ))
    assert exc.value.detail.code == "SEC_MANIFEST_HASH_MISMATCH"


def test_unknown_status_rejects_resume_and_marks_waiting(engine: Engine) -> None:
    svc = ExecutionCommandService(_repo(engine))
    svc.handle(_execute_envelope(_cid(60)))
    repo = _repo(engine)
    worker = ExecutionWorker(repo, worker_id="worker-A")
    claimed = worker.claim(TENANT, 1)
    assert claimed is not None
    assert worker.unknown(TENANT, claimed, "TOOL_RESULT_UNKNOWN") is True

    execution = svc.get_execution(TENANT, 20001)
    assert execution is not None
    assert execution.execution_status == "UNKNOWN", "UNKNOWN 不得折叠 FAILED"
    assert execution.error_code == "TOOL_RESULT_UNKNOWN"

    with pytest.raises(ConflictError) as exc:
        svc.handle(CommandEnvelope(
            command_id=_cid(203),
            type="ResumeRun",
            tenant_id=TENANT,
            run_id=20001,
            payload={"commandId": _cid(203), "runId": "20001", "manifestHash": MANIFEST},
        ))
    assert exc.value.detail.code == "RUN_STATE_CONFLICT"


# -------------------------------------------------------------- Outbox Relay

class _Transport:
    def __init__(self) -> None:
        self.calls: list[tuple[dict[str, Any], int]] = []
        self.fail = False

    def publish(self, payload_json: dict[str, Any], tenant_id: int) -> None:
        if self.fail:
            raise RuntimeError("java platform unavailable")
        self.calls.append((payload_json, tenant_id))


def test_outbox_relay_publishes_facts_and_retries_on_failure(engine: Engine) -> None:
    svc = ExecutionCommandService(_repo(engine))
    svc.handle(_execute_envelope(_cid(70)))
    store = SqlAlchemyOutboxStore(session_factory(engine))
    pending = store.list_pending(datetime.now(UTC) + timedelta(seconds=1))
    assert len(pending) == 1
    assert pending[0].payload_json["type"] == "RunStatusChanged"
    assert pending[0].payload_json["payload"]["status"] == "ACCEPTED"

    transport = _Transport()
    transport.fail = True
    relay = OutboxRelay(store, transport)
    report = relay.run_once(datetime.now(UTC) + timedelta(seconds=1))
    assert report.failed == 1 and report.published == 0

    # 退避未到不重投
    immediate = store.list_pending(datetime.now(UTC) + timedelta(seconds=1))
    assert immediate == []

    transport.fail = False
    later = datetime.now(UTC) + timedelta(seconds=60)
    report2 = relay.run_once(later)
    assert report2.published == 1
    assert len(transport.calls) == 1
    assert store.list_pending(later + timedelta(seconds=1)) == []


def test_outbox_relay_dead_letter_after_max_attempts(engine: Engine) -> None:
    svc = ExecutionCommandService(_repo(engine))
    svc.handle(_execute_envelope(_cid(80)))

    class _SinglePending:
        def list_pending(self, now: datetime, limit: int = 50) -> list[PendingOutbox]:
            return [PendingOutbox(
                message_id=str(uuid.uuid4()), tenant_id=TENANT, message_type="RunStatusChanged",
                payload_json={}, payload_hash="a" * 64, topic_code="engine.platform.events",
                partition_key=None, attempt_count=19, max_attempts=20, lease_owner=None,
                lease_until=None, fencing_token=0,
            )]

        def mark_published(self, message_id: str, fencing_token: int, now: datetime) -> bool:
            return False

        def mark_failed(self, message_id: str, fencing_token: int, error_code: str,
                        next_retry_at: datetime, now: datetime) -> bool:
            return True

    transport = _Transport()
    transport.fail = True
    report = OutboxRelay(_SinglePending(), transport).run_once(datetime.now(UTC))
    assert report.dead == 1