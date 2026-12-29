"""Tool 副作用台账幂等 / UNKNOWN / checkpoint 恢复 / 取消不抹 UNKNOWN（M5.2）。"""
from __future__ import annotations

import json
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from sqlalchemy.engine import Engine

from ai_platform.core.config import Settings
from ai_platform.core.errors import ValidationError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.infrastructure.db.execution_repository import SqlAlchemyExecutionRepository
from ai_platform.infrastructure.db.session import create_db_engine, init_schema, session_factory
from ai_platform.infrastructure.db.tool_execution_repository import (
    SqlAlchemyToolExecutionLedger,
)
from ai_platform.modules.execution.service import ExecutionCommandService, ExecutionWorker
from ai_platform.modules.execution.worker import to_command_envelope
from ai_platform.modules.tool.execution import (
    ToolExecutionGateway,
    canonical_args_hash,
    logical_call_id,
)
from ai_platform.modules.tool.registry import ToolRegistry, ToolRisk, ToolSpec
from ai_platform.modules.workflow.engine import (
    NodeKind,
    NodeStatus,
    WorkflowDefinition,
    WorkflowEdge,
    WorkflowEngine,
    WorkflowNode,
)

TENANT = 10001
MANIFEST = "a" * 64
PRINCIPAL = TrustedPrincipal(tenant_id=TENANT, user_id=100, roles=("EXECUTION",), trace_id="t")


@pytest.fixture()
def engine() -> Engine:
    settings = Settings(environment="test", database_url="sqlite+pysqlite:///:memory:",
                        _env_file=None)  # type: ignore[call-arg]
    eng = create_db_engine(settings)
    init_schema(eng, settings)
    yield eng
    eng.dispose()


# ------------------------------------------------------------ 参数 hash


def test_canonical_args_hash_is_order_independent() -> None:
    assert canonical_args_hash({"a": 1, "b": 2}) == canonical_args_hash({"b": 2, "a": 1})
    assert len(canonical_args_hash({"a": 1})) == 64


def test_logical_call_id_is_stable() -> None:
    a = logical_call_id(7, "search", canonical_args_hash({"q": "x"}))
    b = logical_call_id(7, "search", canonical_args_hash({"q": "x"}))
    assert a == b
    assert a.startswith("7:search:")


# ------------------------------------------------------------ 台账幂等


def _ledger(engine: Engine) -> SqlAlchemyToolExecutionLedger:
    return SqlAlchemyToolExecutionLedger(session_factory(engine))


def test_begin_intent_is_idempotent_by_logical_call(engine: Engine) -> None:
    ledger = _ledger(engine)
    # 需要先有 execution 行（FK）
    _seed_execution(engine)

    record, created = ledger.begin_intent(
        tenant_id=TENANT, execution_id=1, logical_call_id="c-1", tool_id=10,
        tool_version_id=11, args_hash="a" * 64, business_idempotency_key="biz:1",
        effect_type="WRITE",
    )
    assert created is True
    assert record.tool_status == "CREATED"
    record2, created2 = ledger.begin_intent(
        tenant_id=TENANT, execution_id=1, logical_call_id="c-1", tool_id=10,
        tool_version_id=11, args_hash="a" * 64, business_idempotency_key="biz:1",
        effect_type="WRITE",
    )
    assert created2 is False
    assert record2.tool_execution_id == record.tool_execution_id


def test_status_transitions_and_unknown(engine: Engine) -> None:
    ledger = _ledger(engine)
    _seed_execution(engine)
    record, _ = ledger.begin_intent(
        tenant_id=TENANT, execution_id=1, logical_call_id="c-2", tool_id=10,
        tool_version_id=11, args_hash="b" * 64, business_idempotency_key=None,
        effect_type="WRITE",
    )
    assert ledger.mark_running(TENANT, record.tool_execution_id)
    assert ledger.mark_unknown(TENANT, record.tool_execution_id, "TOOL_RESULT_UNKNOWN:TimeoutError")
    found = ledger.find_by_logical_call(TENANT, 1, "c-2")
    assert found is not None
    assert found.tool_status == "UNKNOWN"
    assert found.verification_status == "UNKNOWN"


def test_reconcile_unknown_to_success_or_failed(engine: Engine) -> None:
    ledger = _ledger(engine)
    _seed_execution(engine)
    r1, _ = ledger.begin_intent(
        tenant_id=TENANT, execution_id=1, logical_call_id="c-3", tool_id=10,
        tool_version_id=11, args_hash="c" * 64, business_idempotency_key=None,
        effect_type="WRITE",
    )
    ledger.mark_running(TENANT, r1.tool_execution_id)
    ledger.mark_unknown(TENANT, r1.tool_execution_id, "TOOL_RESULT_UNKNOWN")
    assert ledger.reconcile(TENANT, r1.tool_execution_id, "CONFIRMED_SUCCESS",
                           {"ok": True})
    found = ledger.find_by_logical_call(TENANT, 1, "c-3")
    assert found is not None
    assert found.tool_status == "SUCCESS"
    assert found.verification_status == "CONFIRMED_SUCCESS"

    r2, _ = ledger.begin_intent(
        tenant_id=TENANT, execution_id=1, logical_call_id="c-4", tool_id=10,
        tool_version_id=11, args_hash="d" * 64, business_idempotency_key=None,
        effect_type="WRITE",
    )
    ledger.mark_running(TENANT, r2.tool_execution_id)
    ledger.mark_unknown(TENANT, r2.tool_execution_id, "TOOL_RESULT_UNKNOWN")
    assert ledger.reconcile(TENANT, r2.tool_execution_id, "CONFIRMED_NOT_EXECUTED")
    found2 = ledger.find_by_logical_call(TENANT, 1, "c-4")
    assert found2 is not None
    assert found2.tool_status == "FAILED"
    assert found2.verification_status == "CONFIRMED_NOT_EXECUTED"


# ------------------------------------------------------- 网关幂等语义


async def test_gateway_duplicate_call_reuses_result_without_reexecuting(engine: Engine) -> None:
    _seed_execution(engine)
    ledger = _ledger(engine)
    calls = {"n": 0}

    async def handler(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        calls["n"] += 1
        return {"charged": args.get("amount")}

    registry = ToolRegistry()
    registry.register(ToolSpec(name="charge", description="扣款", risk=ToolRisk.WRITE,
                               input_schema={"type": "object"},
                               handler=handler, required_role="EXECUTION"))
    gateway = ToolExecutionGateway(registry, ledger, tool_ids={"charge": (10, 11)})

    first = await gateway.execute("charge", PRINCIPAL, {"amount": 5}, execution_id=1)
    assert first.succeeded
    assert calls["n"] == 1

    second = await gateway.execute("charge", PRINCIPAL, {"amount": 5}, execution_id=1)
    assert second.reused is True
    assert calls["n"] == 1  # 未重复执行副作用
    assert second.output == {"charged": 5}


async def test_gateway_unknown_then_replay_refuses(engine: Engine) -> None:
    _seed_execution(engine)
    ledger = _ledger(engine)
    calls = {"n": 0}

    async def timeout_handler(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        calls["n"] += 1
        raise TimeoutError("external timeout")

    registry = ToolRegistry()
    registry.register(ToolSpec(name="charge", description="扣款", risk=ToolRisk.WRITE,
                               input_schema={"type": "object"},
                               handler=timeout_handler, required_role="EXECUTION"))
    gateway = ToolExecutionGateway(registry, ledger, tool_ids={"charge": (10, 11)})

    with pytest.raises(TimeoutError):
        await gateway.execute("charge", PRINCIPAL, {"amount": 1}, execution_id=1)
    record = ledger.find_by_logical_call(
        TENANT, 1, logical_call_id(1, "charge", canonical_args_hash({"amount": 1})))
    assert record is not None and record.tool_status == "UNKNOWN"

    with pytest.raises(ValidationError) as exc:
        await gateway.execute("charge", PRINCIPAL, {"amount": 1}, execution_id=1)
    assert exc.value.detail.code == "TOOL_RESULT_UNKNOWN"
    assert calls["n"] == 1  # 未重放


# ------------------------------------------------------- 取消不抹 UNKNOWN


def test_cancel_does_not_erase_unknown(engine: Engine) -> None:
    _seed_execution(engine)
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    # 把执行置为 UNKNOWN
    worker = ExecutionWorker(repo, worker_id="w-1", lease_seconds=30)
    claimed = worker.claim(TENANT, 1)
    assert claimed is not None
    assert worker.unknown(TENANT, claimed, "TOOL_RESULT_UNKNOWN:TimeoutError")
    assert repo.find_execution_by_id(TENANT, 1).execution_status == "UNKNOWN"  # type: ignore[union-attr]

    updated = repo.mark_cancel_requested(TENANT, 1, datetime.now(UTC))
    assert updated is not None
    # 取消请求不得抹掉 UNKNOWN（CONTRACT-007 §15.2）
    assert updated.execution_status == "UNKNOWN"


# ------------------------------------------ Workflow checkpoint 恢复


def _workflow_definition() -> WorkflowDefinition:
    return WorkflowDefinition(
        nodes=(
            WorkflowNode(node_id="start", kind=NodeKind.START),
            WorkflowNode(node_id="tool", kind=NodeKind.TOOL),
            WorkflowNode(node_id="end", kind=NodeKind.END),
        ),
        edges=(
            WorkflowEdge(source="start", target="tool"),
            WorkflowEdge(source="tool", target="end"),
        ),
    )


async def test_workflow_resume_reuses_completed_nodes_without_reexecuting_tool() -> None:
    calls = {"tool": 0}

    async def passthrough(principal: TrustedPrincipal, node: Any, context: dict[str, Any]) -> Any:
        del principal, node
        return {"echo": context.get("input")}

    async def tool_exec(principal: TrustedPrincipal, node: Any, context: dict[str, Any]) -> Any:
        del principal, node, context
        calls["tool"] += 1
        return {"paid": True}

    engine_wf = WorkflowEngine({
        NodeKind.START: passthrough, NodeKind.TOOL: tool_exec, NodeKind.END: passthrough,
    })
    principal = TrustedPrincipal(tenant_id=1, user_id=1, roles=("USER",), trace_id="t")

    # 已有 checkpoint：start + tool 已完成，nextNode=end
    instance = await engine_wf.run(
        principal, "i-resume", _workflow_definition(), {"input": "v"},
        resume={"completed": ["start", "tool"], "nextNode": "end",
                "outputs": {"start": {"echo": "v"}, "tool": {"paid": True}}},
    )
    assert instance.status is NodeStatus.SUCCEEDED
    assert calls["tool"] == 0  # 已完成节点不重跑


async def test_workflow_without_checkpoint_runs_all_nodes() -> None:
    calls = {"tool": 0}

    async def passthrough(principal: TrustedPrincipal, node: Any, context: dict[str, Any]) -> Any:
        del principal, node
        return {"echo": context.get("input")}

    async def tool_exec(principal: TrustedPrincipal, node: Any, context: dict[str, Any]) -> Any:
        del principal, node, context
        calls["tool"] += 1
        return {"paid": True}

    engine_wf = WorkflowEngine({
        NodeKind.START: passthrough, NodeKind.TOOL: tool_exec, NodeKind.END: passthrough,
    })
    principal = TrustedPrincipal(tenant_id=1, user_id=1, roles=("USER",), trace_id="t")
    instance = await engine_wf.run(principal, "i-fresh", _workflow_definition(), {"input": "v"})
    assert instance.status is NodeStatus.SUCCEEDED
    assert calls["tool"] == 1


class _RecordingHooks:
    """记录 on_progress 的 checkpoint 内容。"""

    def __init__(self) -> None:
        self.checkpoints: list[dict[str, Any]] = []

    def should_stop(self) -> bool:
        return False

    async def on_progress(self, event_type: str, payload: dict[str, Any],
                          checkpoint: dict[str, Any] | None = None,
                          next_action: str | None = None) -> bool:
        del event_type, payload, next_action
        if checkpoint is not None:
            self.checkpoints.append(checkpoint)
        return True


async def test_workflow_checkpoint_contains_outputs() -> None:
    async def passthrough(principal: TrustedPrincipal, node: Any, context: dict[str, Any]) -> Any:
        del principal, node
        return {"echo": context.get("input")}

    engine_wf = WorkflowEngine({
        NodeKind.START: passthrough, NodeKind.TOOL: passthrough, NodeKind.END: passthrough,
    })
    hooks = _RecordingHooks()
    principal = TrustedPrincipal(tenant_id=1, user_id=1, roles=("USER",), trace_id="t")
    await engine_wf.run(principal, "i-cp", _workflow_definition(), {"input": "v"}, hooks=hooks)
    assert hooks.checkpoints
    assert "outputs" in hooks.checkpoints[0]
    assert "completed" in hooks.checkpoints[0]
    # checkpoint 必须 JSON 安全
    json.dumps(hooks.checkpoints[0])


# ------------------------------------------------------ seed helper


def _seed_execution(engine: Engine) -> None:
    """创建一个 execution 行（供 tool_execution FK 使用）。"""
    envelope = {
        "schemaVersion": "1.0",
        "eventId": "11111111-1111-1111-1111-000000000001",
        "commandId": "11111111-1111-1111-1111-000000000001",
        "producer": "java-platform",
        "type": "ExecuteRun",
        "tenantId": str(TENANT),
        "runId": "90001",
        "manifestHash": MANIFEST,
        "occurredAt": datetime.now(UTC).isoformat(),
        "payload": {
            "commandId": "11111111-1111-1111-1111-000000000001",
            "runId": "90001",
            "taskId": "30001",
            "manifestId": "40001",
            "manifestHash": MANIFEST,
            "delegationRef": "delegation-ref://run/90001",
            "deadlineAt": (datetime.now(UTC) + timedelta(hours=1)).isoformat(),
            "schemaVersion": "1.0",
            "agentVersionId": "5001",
        },
    }
    svc = ExecutionCommandService(SqlAlchemyExecutionRepository(session_factory(engine)))
    svc.handle(to_command_envelope(envelope))
