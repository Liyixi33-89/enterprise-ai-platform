"""真实执行器：把 AgentRuntime / WorkflowEngine 接入执行租约与 fencing（M2.1/M2.2）。

流程（Worker 执行单个 execution）：
1. claim（fencing_token+1）→ 拿到唯一租约；
2. 解析冻结 Manifest（manifest_json 内联；不换用最新配置）；
3. 构造 `TrustedPrincipal`（来自 Manifest 身份，不接受消息自报；
   ⚠️ 这里的授权上下文仅是最小执行身份，真实授权检查由 Java 侧在命令前完成）；
4. 按 execution_type 调 AgentRuntime 或 WorkflowEngine，带 `ExecutionHooks`：
   - `on_progress` 逐节点/迭代写 ExecutionProgressed 事件 + checkpoint（带 fencing）；
   - `should_stop` 检查取消意图/租约有效性/截止时间（安全停止点）；
5. 映射终态：SUCCEEDED→SUCCESS、FAILED→FAILED、CANCELED→CANCELED、
   TIMEOUT→TIMED_OUT、UNKNOWN→UNKNOWN（不折叠 FAILED）；
   `ExecutionAborted`（租约丢失）→ 不写终态（新 owner 接手）。

⚠️ 本模块只依赖 core 端口与 modules（分层契约：不 import infrastructure）。
"""

from __future__ import annotations

from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from datetime import UTC, datetime
from typing import Any

from ai_platform.core.execution import (
    ExecutionAborted,
    ExecutionHooks,
    ExecutionRecord,
)
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.agent.runtime import AgentRun, AgentRuntime, RunStatus
from ai_platform.modules.workflow.engine import (
    NodeStatus,
    WorkflowDefinition,
    WorkflowEngine,
    WorkflowInstance,
)


def _utcnow() -> datetime:
    return datetime.now(UTC)


@dataclass(frozen=True, slots=True)
class ExecutionOutcome:
    """Worker 执行结果（不表示已被 Java 投影）。"""

    execution_id: int
    status: str
    error: str | None = None
    detail: dict[str, Any] | None = None


class _HookAdapter(ExecutionHooks):
    """把 AgentRuntime/WorkflowEngine 的进度写回租约、事件与 checkpoint。"""

    def __init__(
        self,
        worker: ExecutionWorker,
        execution: ExecutionRecord,
        tenant_id: int,
        deadline: datetime,
    ) -> None:
        self._worker = worker
        self._execution = execution
        self._tenant_id = tenant_id
        self._deadline = deadline
        self._stop_reason: str | None = None

    def should_stop(self) -> bool:
        if self._stop_reason is not None:
            return True
        if _utcnow() > self._deadline:
            self._stop_reason = "DEADLINE_EXCEEDED"
            return True
        latest = self._worker.repository.find_execution_by_id(
            self._tenant_id, self._execution.execution_id
        )
        if latest is None:
            self._stop_reason = "EXECUTION_MISSING"
            return True
        if latest.cancel_requested:
            self._stop_reason = "CANCEL_REQUESTED"
            return True
        if latest.fencing_token != self._execution.fencing_token:
            self._stop_reason = "LEASE_LOST"
            return True
        return False

    async def on_progress(
        self,
        event_type: str,
        payload: dict[str, Any],
        checkpoint: dict[str, Any] | None = None,
        next_action: str | None = None,
    ) -> bool:
        if self._stop_reason is not None:
            return False
        ok = self._worker.progress(
            self._tenant_id,
            self._execution,
            {"status": "RUNNING", **payload},
            checkpoint_state=checkpoint,
            next_action=next_action,
        )
        return ok

    @property
    def stop_reason(self) -> str | None:
        return self._stop_reason


class ExecutionRunner:
    """按 execution_type 选择执行器（AGENT / WORKFLOW），其余类型明确失败。"""

    def __init__(
        self,
        worker: ExecutionWorker,
        agent_runtime: AgentRuntime | None = None,
        workflow_engine: WorkflowEngine | None = None,
        workflow_definition_resolver: Callable[
            [dict[str, Any]], WorkflowDefinition | None
        ] | None = None,
    ) -> None:
        self._worker = worker
        self._agent_runtime = agent_runtime
        self._workflow_engine = workflow_engine
        self._workflow_resolver = workflow_definition_resolver

    def run_execution(self, record: ExecutionRecord) -> ExecutionOutcome:
        """同步执行（由调度/线程池调用）；执行前必须 claim。"""
        claimed = self._worker.claim(record.tenant_id, record.execution_id)
        if claimed is None:
            # 已被其他 Worker 抢占或已终态
            return ExecutionOutcome(record.execution_id, "NOT_CLAIMED")

        tenant_id = claimed.tenant_id
        deadline = claimed.deadline_at or _utcnow()
        manifest = self._worker.repository.manifest_json(tenant_id, claimed.execution_id)
        principal = _principal_from_manifest(tenant_id, manifest)

        hooks = _HookAdapter(self._worker, claimed, tenant_id, deadline)
        try:
            if claimed.execution_type == "AGENT":
                outcome = self._run_agent(claimed, manifest, principal, hooks)
            elif claimed.execution_type == "WORKFLOW":
                outcome = self._run_workflow(claimed, manifest, principal, hooks)
            else:
                outcome = ExecutionOutcome(
                    claimed.execution_id,
                    "FAILED",
                    error=f"EXECUTION_TYPE_UNSUPPORTED: {claimed.execution_type}",
                )
        except ExecutionAborted as exc:
            reason = str(exc)
            if reason == "LEASE_LOST" or hooks.stop_reason == "LEASE_LOST":
                # 租约丢失/被抢占：不写终态（新 owner 接手），由 fencing 保护
                return ExecutionOutcome(claimed.execution_id, "LEASE_LOST")
            if hooks.stop_reason == "DEADLINE_EXCEEDED":
                return self._finish(claimed, "TIMED_OUT", "EXECUTION_DEADLINE", None)
            return self._finish(claimed, "CANCELED", "CANCEL_REQUESTED", None)
        except Exception as exc:
            return self._finish(claimed, "FAILED", type(exc).__name__, None)

        if hooks.stop_reason == "CANCEL_REQUESTED" and outcome.status == "CANCELED":
            return self._finish(claimed, "CANCELED", "CANCEL_REQUESTED", outcome.detail)
        return self._finish(claimed, outcome.status, outcome.error, outcome.detail)

    # ------------------------------------------------------------ Agent

    def _run_agent(
        self,
        execution: ExecutionRecord,
        manifest: dict[str, Any],
        principal: TrustedPrincipal,
        hooks: _HookAdapter,
    ) -> ExecutionOutcome:
        if self._agent_runtime is None:
            return ExecutionOutcome(execution.execution_id, "FAILED",
                                    error="AGENT_RUNTIME_NOT_CONFIGURED")
        user_input = str(manifest.get("inputRef") or manifest.get("input") or "")
        if not user_input.strip():
            user_input = f"run:{execution.platform_run_id}"
        run: AgentRun = _run_sync(
            self._agent_runtime.run(
                principal,
                run_id=f"run:{execution.platform_run_id}",
                system_prompt="你是企业 AI 助手。",
                user_input=user_input,
                hooks=hooks,
                execution_id=execution.execution_id,
            )
        )
        status = _map_agent_status(run.status)
        detail = {"iterations": run.iterations, "toolCalls": run.tool_calls,
                  "answer": run.answer}
        return ExecutionOutcome(execution.execution_id, status, run.error, detail)

    # --------------------------------------------------------- Workflow

    def _run_workflow(
        self,
        execution: ExecutionRecord,
        manifest: dict[str, Any],
        principal: TrustedPrincipal,
        hooks: _HookAdapter,
    ) -> ExecutionOutcome:
        if self._workflow_engine is None or self._workflow_resolver is None:
            return ExecutionOutcome(execution.execution_id, "FAILED",
                                    error="WORKFLOW_ENGINE_NOT_CONFIGURED")
        definition = self._workflow_resolver(manifest)
        if definition is None:
            return ExecutionOutcome(execution.execution_id, "FAILED",
                                    error="WORKFLOW_DEFINITION_MISSING")
        # 恢复：读取持久 checkpoint（已完成节点输出/下一步），复用不重跑（CONTRACT-007 §11.6）
        latest = self._worker.repository.find_latest_checkpoint(
            execution.tenant_id, execution.execution_id
        )
        resume = latest.state_json if latest is not None else None
        instance: WorkflowInstance = _run_sync(
            self._workflow_engine.run(
                principal,
                instance_id=f"run:{execution.platform_run_id}",
                definition=definition,
                inputs=dict(manifest.get("inputs") or {}),
                hooks=hooks,
                resume=resume,
            )
        )
        status = _map_workflow_status(instance.status)
        detail: dict[str, Any] = {
            "nodes": [{"nodeId": n.node_id, "status": n.status.value} for n in instance.nodes],
        }
        if instance.waiting is not None:
            detail["waitingApproval"] = dict(instance.waiting)
        return ExecutionOutcome(execution.execution_id, status, None, detail)

    # ------------------------------------------------------------- finish

    def _finish(
        self,
        execution: ExecutionRecord,
        status: str,
        error: str | None,
        detail: dict[str, Any] | None,
    ) -> ExecutionOutcome:
        if status == "WAITING_APPROVAL":
            waiting = dict((detail or {}).get("waitingApproval") or {})
            ok = self._worker.waiting_approval(execution.tenant_id, execution, waiting)
            return ExecutionOutcome(
                execution.execution_id, "WAITING_APPROVAL" if ok else "LEASE_LOST",
                error or "APPROVAL_REQUIRED", detail,
            )
        if status == "UNKNOWN":
            ok = self._worker.unknown(
                execution.tenant_id, execution, error or "EXECUTION_UNKNOWN"
            )
            return ExecutionOutcome(
                execution.execution_id, "UNKNOWN" if ok else "LEASE_LOST",
                error or "EXECUTION_UNKNOWN", detail,
            )
        ok = self._worker.complete(
            execution.tenant_id,
            execution,
            status=status,
            error_code=error,
            detail=detail,
        )
        if not ok:
            return ExecutionOutcome(execution.execution_id, "LEASE_LOST", error, detail)
        return ExecutionOutcome(execution.execution_id, status, error, detail)


def _principal_from_manifest(tenant_id: int, manifest: dict[str, Any]) -> TrustedPrincipal:
    """执行身份（最小角色；真实授权由 Java 在命令前完成，不信任消息自报）。"""
    user_id = manifest.get("userId")
    try:
        parsed_user = int(user_id) if user_id is not None else 0
    except (TypeError, ValueError):
        parsed_user = 0
    return TrustedPrincipal(
        tenant_id=tenant_id,
        user_id=parsed_user,
        roles=("EXECUTION",),
        trace_id=f"exec:{manifest.get('runId', 'unknown')}",
    )


def _map_agent_status(status: RunStatus) -> str:
    return {
        RunStatus.SUCCEEDED: "SUCCESS",
        RunStatus.FAILED: "FAILED",
        RunStatus.CANCELED: "CANCELED",
        RunStatus.TIMEOUT: "TIMED_OUT",
        RunStatus.UNKNOWN: "UNKNOWN",
        RunStatus.WAITING: "WAITING",
        RunStatus.RUNNING: "RUNNING",
    }.get(status, "FAILED")


def _map_workflow_status(status: NodeStatus) -> str:
    return {
        NodeStatus.SUCCEEDED: "SUCCESS",
        NodeStatus.FAILED: "FAILED",
        NodeStatus.CANCELED: "CANCELED",
        NodeStatus.UNKNOWN: "UNKNOWN",
        NodeStatus.RUNNING: "RUNNING",
        NodeStatus.PENDING: "RUNNING",
        NodeStatus.SKIPPED: "SUCCESS",
        NodeStatus.WAITING_APPROVAL: "WAITING_APPROVAL",
    }.get(status, "FAILED")


def _run_sync(coro: Awaitable[Any]) -> Any:
    """在工作线程里跑协程（执行器本身是同步入口；AsyncIO 由调用线程提供）。"""
    import asyncio

    try:
        asyncio.get_running_loop()
    except RuntimeError:
        return asyncio.run(coro)  # type: ignore[arg-type]
    # 已在事件循环中：在新线程中跑，避免嵌套 loop
    import threading

    box: dict[str, Any] = {}

    def _runner() -> None:
        try:
            box["value"] = asyncio.run(coro)  # type: ignore[arg-type]
        except BaseException as exc:
            box["error"] = exc

    t = threading.Thread(target=_runner, daemon=True)
    t.start()
    t.join()
    if "error" in box:
        raise box["error"]
    return box["value"]


# 避免模块顶层循环导入（Worker 定义在 service.py；本模块只引用其协议）
from ai_platform.modules.execution.service import ExecutionWorker  # noqa: E402

__all__ = ["ExecutionOutcome", "ExecutionRunner"]