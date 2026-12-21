"""真实执行器（Agent/Workflow 接入租约 + 钩子）与安全停止/UNKNOWN 单测（M2.1/M2.2）。"""

from __future__ import annotations

import json
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from sqlalchemy.engine import Engine

from ai_platform.core.config import Settings
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.infrastructure.db.execution_repository import SqlAlchemyExecutionRepository
from ai_platform.infrastructure.db.session import create_db_engine, init_schema, session_factory
from ai_platform.modules.agent.runtime import AgentPolicy, AgentRuntime
from ai_platform.modules.execution.driver import ExecutionDriver
from ai_platform.modules.execution.runner import ExecutionRunner
from ai_platform.modules.execution.service import ExecutionCommandService, ExecutionWorker
from ai_platform.modules.model.gateway import (
    ChatRequest,
    ChatResponse,
    ModelGateway,
    ModelKind,
    ModelSpec,
    Usage,
)
from ai_platform.modules.tool.registry import ToolRegistry, ToolRisk, ToolSpec
from ai_platform.modules.workflow.engine import (
    NodeKind,
    WorkflowDefinition,
    WorkflowEdge,
    WorkflowEngine,
    WorkflowNode,
)

TENANT = 10001
MANIFEST = "a" * 64


class ScriptedChat:
    def __init__(self, outputs: list[str]) -> None:
        self._outputs = outputs
        self.calls = 0

    async def chat(self, spec: ModelSpec, request: ChatRequest) -> ChatResponse:
        del request
        index = min(self.calls, len(self._outputs) - 1)
        self.calls += 1
        return ChatResponse(
            content=self._outputs[index],
            model=spec.model,
            usage=Usage(input_tokens=5, output_tokens=5),
            latency_ms=1,
        )


def _gateway(outputs: list[str]) -> ModelGateway:
    settings = Settings(environment="test", _env_file=None)  # type: ignore[call-arg]
    gateway = ModelGateway(settings, chat_backend=ScriptedChat(outputs))
    gateway.register(
        ModelSpec(provider="p", model="tool-model", kind=ModelKind.CHAT, supports_tools=True)
    )
    return gateway


def _tools() -> ToolRegistry:
    async def echo(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        del principal
        return {"echo": args.get("value")}

    registry = ToolRegistry()
    registry.register(
        ToolSpec(name="echo", description="回显", risk=ToolRisk.READ,
                 input_schema={"type": "object"}, handler=echo)
    )
    return registry


@pytest.fixture()
def engine() -> Engine:
    settings = Settings(environment="test", database_url="sqlite+pysqlite:///:memory:",
                        _env_file=None)  # type: ignore[call-arg]
    eng = create_db_engine(settings)
    init_schema(eng, settings)
    yield eng
    eng.dispose()


def _execute_envelope(command_id: str, run_id: int = 20001,
                      agent: bool = True) -> dict[str, Any]:
    payload: dict[str, Any] = {
        "commandId": command_id,
        "runId": str(run_id),
        "taskId": "30001",
        "manifestId": "40001",
        "manifestHash": MANIFEST,
        "delegationRef": f"delegation-ref://run/{run_id}",
        "deadlineAt": (datetime.now(UTC) + timedelta(hours=1)).isoformat(),
        "schemaVersion": "1.0",
    }
    if agent:
        payload["agentVersionId"] = "5001"
    else:
        payload["workflowVersionId"] = "6001"
    return {
        "schemaVersion": "1.0",
        "eventId": command_id,
        "commandId": command_id,
        "producer": "java-platform",
        "type": "ExecuteRun",
        "tenantId": str(TENANT),
        "runId": str(run_id),
        "manifestHash": MANIFEST,
        "occurredAt": datetime.now(UTC).isoformat(),
        "payload": payload,
    }


def _command(engine: Engine, command_id: str, run_id: int = 20001, agent: bool = True) -> Any:
    from ai_platform.modules.execution.worker import to_command_envelope

    svc = ExecutionCommandService(SqlAlchemyExecutionRepository(session_factory(engine)))
    return svc.handle(to_command_envelope(_execute_envelope(command_id, run_id, agent)))


def _workflow_definition() -> WorkflowDefinition:
    return WorkflowDefinition(
        nodes=(
            WorkflowNode(node_id="start", kind=NodeKind.START),
            WorkflowNode(node_id="llm", kind=NodeKind.LLM),
            WorkflowNode(node_id="end", kind=NodeKind.END),
        ),
        edges=(
            WorkflowEdge(source="start", target="llm"),
            WorkflowEdge(source="llm", target="end"),
        ),
    )


async def _llm_passthrough(principal: TrustedPrincipal, node: Any,
                           context: dict[str, Any]) -> Any:
    del principal, node
    return {"echo": context.get("input")}


# ------------------------------------------------------------ 真实执行器

def test_runner_executes_agent_with_lease_and_writes_events_checkpoint(engine: Engine) -> None:
    _command(engine, "11111111-1111-1111-1111-000000000001")
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    worker = ExecutionWorker(repo, worker_id="worker-A", lease_seconds=30)
    runtime = AgentRuntime(_gateway(["最终回答"]), _tools(), AgentPolicy(max_iterations=3))
    runner = ExecutionRunner(worker, agent_runtime=runtime)

    driver = ExecutionDriver(worker, runner)
    report = driver.drain(limit=10)
    assert report.claimed == 1
    assert report.succeeded == 1, report.outcomes

    execution = repo.find_execution_by_id(TENANT, 1)
    assert execution is not None
    assert execution.execution_status == "SUCCESS"
    assert execution.lease_owner is None
    assert execution.last_event_sequence >= 3  # Accepted + Started + Succeeded
    events = repo.list_events(TENANT, 1, None, 50)
    types = [e.event_type for e in events]
    assert "ExecutionAccepted" in types
    assert "ExecutionStarted" in types
    assert "ExecutionSucceeded" in types


def test_runner_executes_workflow_nodes_and_progress_checkpoints(engine: Engine) -> None:
    _command(engine, "11111111-1111-1111-1111-000000000002", run_id=20002, agent=False)
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    worker = ExecutionWorker(repo, worker_id="worker-W", lease_seconds=30)

    async def unsupported(_p: TrustedPrincipal, _n: Any, _c: dict[str, Any]) -> Any:
        raise AssertionError("不应执行")

    engine_wf = WorkflowEngine({
        NodeKind.START: _llm_passthrough,
        NodeKind.END: _llm_passthrough,
        NodeKind.LLM: _llm_passthrough,
        NodeKind.RAG: unsupported,
        NodeKind.TOOL: unsupported,
        NodeKind.CONDITION: unsupported,
    })
    runner = ExecutionRunner(
        worker,
        workflow_engine=engine_wf,
        workflow_definition_resolver=lambda _manifest: _workflow_definition(),
    )
    report = ExecutionDriver(worker, runner).drain(limit=10)
    assert report.succeeded == 1, report.outcomes

    execution = repo.find_execution_by_id(TENANT, 1)
    assert execution is not None
    assert execution.execution_status == "SUCCESS"
    checkpoint = repo.find_latest_checkpoint(TENANT, 1)
    assert checkpoint is not None
    assert "nextNode" in checkpoint.state_json
    types = [e.event_type for e in repo.list_events(TENANT, 1, None, 50)]
    assert types.count("ExecutionProgressed") >= 1


def test_runner_marks_canceled_when_cancel_requested_before_start(engine: Engine) -> None:
    _command(engine, "11111111-1111-1111-1111-000000000003", run_id=20003)
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    repo.mark_cancel_requested(TENANT, 1, datetime.now(UTC))
    worker = ExecutionWorker(repo, worker_id="worker-C", lease_seconds=30)
    runtime = AgentRuntime(_gateway(["不会被调用"]), _tools())
    runner = ExecutionRunner(worker, agent_runtime=runtime)

    outcome = runner.run_execution(repo.find_execution_by_id(TENANT, 1))  # type: ignore[arg-type]
    assert outcome.status == "CANCELED"
    execution = repo.find_execution_by_id(TENANT, 1)
    assert execution is not None
    assert execution.execution_status == "CANCELED"


def test_runner_marks_unknown_when_side_effect_tool_times_out(engine: Engine) -> None:
    _command(engine, "11111111-1111-1111-1111-000000000004", run_id=20004)
    repo = SqlAlchemyExecutionRepository(session_factory(engine))

    async def timeout_tool(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        del principal, args
        raise TimeoutError("external side effect timed out")

    tools = ToolRegistry()
    tools.register(
        ToolSpec(name="charge", description="扣款", risk=ToolRisk.WRITE,
                 input_schema={"type": "object"}, handler=timeout_tool, required_role="EXECUTION")
    )
    chat = ScriptedChat([json.dumps({"tool": "charge", "arguments": {"amount": 1}})])
    settings = Settings(environment="test", _env_file=None)  # type: ignore[call-arg]
    gateway = ModelGateway(settings, chat_backend=chat)
    gateway.register(
        ModelSpec(provider="p", model="tool-model", kind=ModelKind.CHAT, supports_tools=True)
    )
    runtime = AgentRuntime(gateway, tools)
    worker = ExecutionWorker(repo, worker_id="worker-U", lease_seconds=30)
    outcome = ExecutionRunner(worker, agent_runtime=runtime).run_execution(
        repo.find_execution_by_id(TENANT, 1)  # type: ignore[arg-type]
    )
    assert outcome.status == "UNKNOWN", outcome
    execution = repo.find_execution_by_id(TENANT, 1)
    assert execution is not None
    assert execution.execution_status == "UNKNOWN"
    assert execution.error_code
    assert "TOOL_RESULT_UNKNOWN" in (execution.error_code or "")


def test_runner_skips_when_another_worker_holds_lease(engine: Engine) -> None:
    _command(engine, "11111111-1111-1111-1111-000000000005", run_id=20005)
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    holder = ExecutionWorker(repo, worker_id="worker-hold", lease_seconds=60)
    assert holder.claim(TENANT, 1) is not None

    worker = ExecutionWorker(repo, worker_id="worker-other", lease_seconds=30)
    runtime = AgentRuntime(_gateway(["x"]), _tools())
    outcome = ExecutionRunner(worker, agent_runtime=runtime).run_execution(
        repo.find_execution_by_id(TENANT, 1)  # type: ignore[arg-type]
    )
    assert outcome.status == "NOT_CLAIMED"


# ------------------------------------------------------- Workflow 安全停止

async def test_workflow_engine_aborts_at_safe_stop_point_when_canceled() -> None:
    from ai_platform.core.execution import ExecutionAborted

    class _StopHooks:
        def should_stop(self) -> bool:
            return True

        async def on_progress(self, *args: Any, **kwargs: Any) -> bool:
            return True

    engine_wf = WorkflowEngine({NodeKind.START: _llm_passthrough, NodeKind.END: _llm_passthrough})
    principal = TrustedPrincipal(tenant_id=1, user_id=1, roles=("USER",), trace_id="t")
    with pytest.raises(ExecutionAborted) as exc:
        await engine_wf.run(principal, "i1", _workflow_definition(), {}, hooks=_StopHooks())
    assert str(exc.value) == "CANCEL_REQUESTED"


async def test_workflow_tool_timeout_marks_node_unknown() -> None:
    async def slow_tool(principal: TrustedPrincipal, node: Any, context: dict[str, Any]) -> Any:
        del principal, node, context
        raise TimeoutError("tool timed out")

    definition = WorkflowDefinition(
        nodes=(
            WorkflowNode(node_id="start", kind=NodeKind.START),
            WorkflowNode(node_id="t", kind=NodeKind.TOOL),
            WorkflowNode(node_id="end", kind=NodeKind.END),
        ),
        edges=(
            WorkflowEdge(source="start", target="t"),
            WorkflowEdge(source="t", target="end"),
        ),
    )
    engine_wf = WorkflowEngine({
        NodeKind.START: _llm_passthrough,
        NodeKind.TOOL: slow_tool,
        NodeKind.END: _llm_passthrough,
    })
    principal = TrustedPrincipal(tenant_id=1, user_id=1, roles=("USER",), trace_id="t")
    instance = await engine_wf.run(principal, "i2", definition, {})
    from ai_platform.modules.workflow.engine import NodeStatus

    assert instance.status is NodeStatus.UNKNOWN
    assert instance.nodes[-1].status is NodeStatus.UNKNOWN