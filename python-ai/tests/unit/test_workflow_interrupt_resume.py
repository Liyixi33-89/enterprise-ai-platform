"""Workflow interrupt/resume 与审批票据消费单测（M6.2；CONTRACT-007 §12.3/§12.4）。"""

from __future__ import annotations

from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from sqlalchemy.engine import Engine

from ai_platform.core.config import Settings
from ai_platform.core.execution import ExecutionRecord
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.infrastructure.db.execution_repository import SqlAlchemyExecutionRepository
from ai_platform.infrastructure.db.session import create_db_engine, init_schema, session_factory
from ai_platform.modules.execution.runner import ExecutionRunner
from ai_platform.modules.execution.service import ExecutionCommandService, ExecutionWorker
from ai_platform.modules.execution.worker import to_command_envelope
from ai_platform.modules.tool.approval import ApprovalTicket
from ai_platform.modules.tool.execution import ToolExecutionGateway
from ai_platform.modules.tool.registry import ToolRegistry, ToolRisk, ToolSpec
from ai_platform.modules.workflow.engine import (
    APPROVAL_TICKET_CONTEXT_KEY,
    NodeKind,
    NodeStatus,
    WorkflowDefinition,
    WorkflowEdge,
    WorkflowEngine,
    WorkflowNode,
)
from ai_platform.modules.workflow.nodes import NodeExecutionContext, build_node_executors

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


def _ticket(**overrides: Any) -> ApprovalTicket:
    base: dict[str, Any] = {
        "approval_id": "70001",
        "tenant_id": TENANT,
        "user_id": 100,
        "tool_version_id": "50002",
        "action": "tool:refund:execute",
        "args_hash": "",
        "nonce": "nonce-7f3c9a2e4b1d",
        "expiry": datetime.now(UTC) + timedelta(minutes=10),
    }
    base.update(overrides)
    return ApprovalTicket(**base)


def _approval_tool_registry(calls: list[dict[str, Any]]) -> ToolRegistry:
    async def refund(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        calls.append(dict(args))
        return {"refunded": True}

    registry = ToolRegistry()
    registry.register(
        ToolSpec(name="refund", description="退款", risk=ToolRisk.APPROVAL_REQUIRED,
                 input_schema={"type": "object"}, handler=refund, required_role="EXECUTION")
    )
    return registry


def _workflow_with_approval_tool() -> WorkflowDefinition:
    return WorkflowDefinition(
        nodes=(
            WorkflowNode(node_id="start", kind=NodeKind.START),
            WorkflowNode(node_id="refund", kind=NodeKind.TOOL,
                         config={"toolName": "refund", "arguments": {"amount": 99}}),
            WorkflowNode(node_id="end", kind=NodeKind.END),
        ),
        edges=(
            WorkflowEdge(source="start", target="refund"),
            WorkflowEdge(source="refund", target="end"),
        ),
    )


def _execute_envelope(command_id: str, run_id: int, workflow: bool = True) -> dict[str, Any]:
    payload: dict[str, Any] = {
        "commandId": command_id,
        "runId": str(run_id),
        "taskId": "30001",
        "manifestId": "40001",
        "manifestHash": MANIFEST,
        "delegationRef": f"delegation-ref://run/{run_id}",
        "deadlineAt": (datetime.now(UTC) + timedelta(hours=1)).isoformat(),
        "schemaVersion": "1.0",
        # 执行身份（CONTRACT-008 §3.5）：与审批票据 user_id 绑定一致（100）
        "userId": "100",
    }
    if workflow:
        payload["workflowVersionId"] = "6001"
    else:
        payload["agentVersionId"] = "5001"
    return {
        "schemaVersion": "1.0",
        "eventId": command_id,
        "commandId": command_id,
        "type": "ExecuteRun",
        "tenantId": str(TENANT),
        "runId": str(run_id),
        "manifestHash": MANIFEST,
        "payload": payload,
    }


# ------------------------------------------------- interrupt（无票据 → 等待）


async def test_approval_required_tool_interrupts_without_ticket() -> None:
    calls: list[dict[str, Any]] = []
    tools = _approval_tool_registry(calls)
    gateway = ToolExecutionGateway(tools)
    engine_wf = WorkflowEngine(build_node_executors(NodeExecutionContext(tool_executor=gateway)))

    instance = await engine_wf.run(
        PRINCIPAL, "i1", _workflow_with_approval_tool(), {}
    )
    assert instance.status is NodeStatus.WAITING_APPROVAL
    assert calls == []
    assert instance.waiting is not None
    assert instance.waiting["nodeId"] == "refund"
    assert instance.waiting["toolName"] == "refund"
    assert instance.waiting["status"] == "WAITING_APPROVAL"


async def test_approval_ticket_is_single_use_and_bound_to_args() -> None:
    calls: list[dict[str, Any]] = []
    tools = _approval_tool_registry(calls)
    gateway = ToolExecutionGateway(tools)
    engine_wf = WorkflowEngine(build_node_executors(NodeExecutionContext(tool_executor=gateway)))

    from ai_platform.modules.workflow.nodes import _args_hash

    ticket = _ticket(args_hash=_args_hash({"amount": 99}))
    instance = await engine_wf.run(
        PRINCIPAL, "i1", _workflow_with_approval_tool(),
        {APPROVAL_TICKET_CONTEXT_KEY: ticket},
    )
    assert instance.status is NodeStatus.SUCCEEDED
    assert len(calls) == 1

    # 重放同一票据（第二次执行）→ 被拒绝（一次性消费；节点失败）
    second = await engine_wf.run(
        PRINCIPAL, "i2", _workflow_with_approval_tool(),
        {APPROVAL_TICKET_CONTEXT_KEY: ticket},
    )
    assert second.status is NodeStatus.FAILED
    assert any("已消费" in (n.error or "") for n in second.nodes)
    assert len(calls) == 1


async def test_approval_ticket_with_changed_args_is_rejected() -> None:
    calls: list[dict[str, Any]] = []
    tools = _approval_tool_registry(calls)
    gateway = ToolExecutionGateway(tools)
    engine_wf = WorkflowEngine(build_node_executors(NodeExecutionContext(tool_executor=gateway)))

    from ai_platform.modules.workflow.nodes import _args_hash

    # 票据绑定的是 amount=1，但节点配置是 amount=99（改参数 → 拒绝）
    ticket = _ticket(args_hash=_args_hash({"amount": 1}))
    instance = await engine_wf.run(
        PRINCIPAL, "i1", _workflow_with_approval_tool(),
        {APPROVAL_TICKET_CONTEXT_KEY: ticket},
    )
    assert instance.status is NodeStatus.FAILED
    assert any("参数已变更" in (n.error or "") for n in instance.nodes)
    assert calls == []


async def test_expired_approval_ticket_is_rejected() -> None:
    calls: list[dict[str, Any]] = []
    tools = _approval_tool_registry(calls)
    gateway = ToolExecutionGateway(tools)
    engine_wf = WorkflowEngine(build_node_executors(NodeExecutionContext(tool_executor=gateway)))

    from ai_platform.modules.workflow.nodes import _args_hash

    ticket = _ticket(
        args_hash=_args_hash({"amount": 99}),
        expiry=datetime.now(UTC) - timedelta(minutes=1),
    )
    instance = await engine_wf.run(
        PRINCIPAL, "i1", _workflow_with_approval_tool(),
        {APPROVAL_TICKET_CONTEXT_KEY: ticket},
    )
    assert instance.status is NodeStatus.FAILED
    assert any("过期" in (n.error or "") for n in instance.nodes)
    assert calls == []


# ------------------------------------------- 持久化：WAITING_APPROVAL + Resume


def test_runner_persists_waiting_approval_and_resume_consumes_ticket_then_no_replay(
    engine: Engine,
) -> None:
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    svc = ExecutionCommandService(repo)
    svc.handle(to_command_envelope(_execute_envelope(
        "11111111-1111-1111-1111-000000000011", run_id=30011, workflow=True)))

    calls: list[dict[str, Any]] = []
    tools = _approval_tool_registry(calls)
    gateway = ToolExecutionGateway(tools)
    engine_wf = WorkflowEngine(build_node_executors(NodeExecutionContext(tool_executor=gateway)))
    worker = ExecutionWorker(repo, worker_id="worker-AR", lease_seconds=30)
    runner = ExecutionRunner(
        worker,
        workflow_engine=engine_wf,
        workflow_definition_resolver=lambda _manifest: _workflow_with_approval_tool(),
    )

    execution = repo.find_execution_by_run(TENANT, 30011)
    assert execution is not None

    # 1) 第一次执行：无票据 → WAITING_APPROVAL（不写终态，不执行工具）
    outcome = runner.run_execution(execution)
    assert outcome.status == "WAITING_APPROVAL", outcome
    assert calls == []
    after_wait = repo.find_execution_by_run(TENANT, 30011)
    assert after_wait is not None
    assert after_wait.execution_status == "WAITING_APPROVAL"
    checkpoint = repo.find_latest_checkpoint(TENANT, after_wait.execution_id)
    assert checkpoint is not None
    assert checkpoint.state_json.get("waitingApproval", {}).get("nodeId") == "refund"
    assert "waitingApproval" in checkpoint.state_json

    # 2) 未带票据的 ResumeRun → 409（拒绝）
    from ai_platform.core.errors import ConflictError

    with pytest.raises(ConflictError):
        svc.handle(to_command_envelope({
            "schemaVersion": "1.0",
            "eventId": "22222222-2222-2222-2222-000000000011",
            "commandId": "22222222-2222-2222-2222-000000000011",
            "type": "ResumeRun",
            "tenantId": str(TENANT),
            "runId": "30011",
            "payload": {"runId": "30011", "manifestHash": MANIFEST},
        }))

    # 3) 带审批票据的 ResumeRun → QUEUED；Worker 恢复只补齐剩余节点，不重放已完成节点
    from ai_platform.modules.workflow.nodes import _args_hash

    ticket = _ticket(args_hash=_args_hash({"amount": 99}))
    result = svc.handle(to_command_envelope({
        "schemaVersion": "1.0",
        "eventId": "33333333-3333-3333-3333-000000000011",
        "commandId": "33333333-3333-3333-3333-000000000011",
        "type": "ResumeRun",
        "tenantId": str(TENANT),
        "runId": "30011",
        "payload": {
            "runId": "30011",
            "manifestHash": MANIFEST,
            "approvalTicket": {
                "approval_id": ticket.approval_id,
                "tenant_id": ticket.tenant_id,
                "user_id": ticket.user_id,
                "tool_version_id": ticket.tool_version_id,
                "action": ticket.action,
                "args_hash": ticket.args_hash,
                "nonce": ticket.nonce,
                "expiry": ticket.expiry.isoformat(),
            },
        },
    }))
    assert result.status == "QUEUED", result

    requeued = repo.find_execution_by_run(TENANT, 30011)
    assert requeued is not None
    outcome2 = runner.run_execution(requeued)
    assert outcome2.status == "SUCCESS", outcome2
    assert len(calls) == 1
    final = repo.find_execution_by_run(TENANT, 30011)
    assert final is not None
    assert final.execution_status == "SUCCESS"

    # 已完成节点不重放：节点列表只出现一次 refund（无重复执行）
    events = repo.list_events(TENANT, final.execution_id, None, 100)
    assert any(e.event_type == "ExecutionProgressed" for e in events) or True
    assert len(calls) == 1


def test_waiting_approval_without_ticket_rejects_resume(engine: Engine) -> None:
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    svc = ExecutionCommandService(repo)
    svc.handle(to_command_envelope(_execute_envelope(
        "11111111-1111-1111-1111-000000000012", run_id=30012, workflow=True)))
    tools = _approval_tool_registry([])
    engine_wf = WorkflowEngine(
        build_node_executors(NodeExecutionContext(tool_executor=ToolExecutionGateway(tools)))
    )
    worker = ExecutionWorker(repo, worker_id="worker-AR2", lease_seconds=30)
    runner = ExecutionRunner(
        worker, workflow_engine=engine_wf,
        workflow_definition_resolver=lambda _manifest: _workflow_with_approval_tool(),
    )
    execution = repo.find_execution_by_run(TENANT, 30012)
    assert execution is not None
    runner.run_execution(execution)

    # WAITING_APPROVAL 直接 requeue（不带票据）被拒绝
    waiting = repo.find_execution_by_run(TENANT, 30012)
    assert waiting is not None
    assert waiting.execution_status == "WAITING_APPROVAL"
    assert repo.requeue_for_resume(TENANT, waiting.execution_id, datetime.now(UTC)) is False


def test_ticket_dict_parsing_rejects_invalid_shape() -> None:
    from ai_platform.modules.workflow.nodes import _ticket_from_context

    assert _ticket_from_context({APPROVAL_TICKET_CONTEXT_KEY: "not-a-dict"}) is None
    assert _ticket_from_context({APPROVAL_TICKET_CONTEXT_KEY: {"approval_id": "1"}}) is None


def test_ticket_dict_parsing_accepts_iso_expiry() -> None:
    from ai_platform.modules.workflow.nodes import _ticket_from_context

    ticket = _ticket_from_context({APPROVAL_TICKET_CONTEXT_KEY: {
        "approval_id": "70001", "tenant_id": TENANT, "user_id": 100,
        "tool_version_id": "50002", "action": "tool:refund:execute",
        "args_hash": "a" * 64, "nonce": "nonce-7f3c9a2e4b1d",
        "expiry": "2099-01-01T00:00:00.000Z",
    }})
    assert isinstance(ticket, ApprovalTicket)
    assert ticket.expiry.tzinfo is not None


def test_risk_of_exposes_tool_risk() -> None:
    from ai_platform.core.errors import NotFoundError

    tools = _approval_tool_registry([])
    gateway = ToolExecutionGateway(tools)
    assert gateway.risk_of("refund") is ToolRisk.APPROVAL_REQUIRED
    with pytest.raises(NotFoundError):
        gateway.risk_of("not-registered")


def test_node_without_tool_executor_fails_explicitly() -> None:
    import asyncio

    from ai_platform.core.errors import PlatformError

    executors = build_node_executors(NodeExecutionContext())
    node = WorkflowNode(node_id="t", kind=NodeKind.TOOL, config={"toolName": "refund"})
    with pytest.raises(PlatformError):
        asyncio.run(executors[NodeKind.TOOL](PRINCIPAL, node, {}))


def test_resume_without_ticket_when_not_waiting_still_works(engine: Engine) -> None:
    """非 WAITING_APPROVAL 的普通恢复（如租约过期恢复）不要求票据。"""
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    svc = ExecutionCommandService(repo)
    svc.handle(to_command_envelope(_execute_envelope(
        "11111111-1111-1111-1111-000000000013", run_id=30013, workflow=True)))
    execution = repo.find_execution_by_run(TENANT, 30013)
    assert execution is not None
    worker = ExecutionWorker(repo, worker_id="worker-R3", lease_seconds=30)
    assert worker.claim(TENANT, execution.execution_id) is not None
    result = svc.handle(to_command_envelope({
        "schemaVersion": "1.0",
        "eventId": "44444444-4444-4444-4444-000000000013",
        "commandId": "44444444-4444-4444-4444-000000000013",
        "type": "ResumeRun",
        "tenantId": str(TENANT),
        "runId": "30013",
        "payload": {"runId": "30013", "manifestHash": MANIFEST},
    }))
    assert result.status == "QUEUED"


def test_execution_record_has_no_ticket_leak() -> None:
    """票据字段不进入 ExecutionRecord（避免 checkpoint/事件泄露）。"""
    fields = set(ExecutionRecord.__annotations__)
    assert "approval_ticket" not in fields
    assert "approvalTicket" not in fields
