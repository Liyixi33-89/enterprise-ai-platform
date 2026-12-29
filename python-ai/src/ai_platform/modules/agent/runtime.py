"""Agent Runtime：ReAct 循环、工具调用、预算与执行轨迹。

设计要点：
- 状态机显式（RUNNING/WAITING/SUCCEEDED/FAILED/CANCELED/TIMEOUT），不接受隐式终态。
- 迭代/token/时长任一超限即终止，避免无限循环。
- 工具调用需先声明授权级别；模型无法自行扩大权限。
- 每步入 step 记录，作为可追溯轨迹（不保存隐藏思维链）。
"""

from __future__ import annotations

import json
import time
from collections.abc import Sequence
from dataclasses import dataclass, field
from enum import StrEnum
from typing import Any

from ai_platform.core.errors import BudgetExceededError, NotFoundError, UpstreamError
from ai_platform.core.execution import ExecutionAborted, ExecutionHooks
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.model.gateway import ChatMessage, ChatRequest, ModelGateway
from ai_platform.modules.tool.registry import ToolRegistry, ToolRisk


class RunStatus(StrEnum):
    RUNNING = "RUNNING"
    WAITING = "WAITING"
    SUCCEEDED = "SUCCEEDED"
    FAILED = "FAILED"
    CANCELED = "CANCELED"
    TIMEOUT = "TIMEOUT"
    UNKNOWN = "UNKNOWN"


class StepKind(StrEnum):
    MODEL = "MODEL"
    TOOL = "TOOL"
    FINAL = "FINAL"


@dataclass(frozen=True, slots=True)
class AgentPolicy:
    max_iterations: int = 8
    max_tool_calls: int = 10
    max_duration_seconds: float = 120.0
    token_budget: int = 0  # 0 = 不限制；>0 时累计 token 超限即终止（CONTRACT-008）


@dataclass(frozen=True, slots=True)
class Step:
    index: int
    kind: StepKind
    detail: str
    elapsed_ms: int


@dataclass(slots=True)
class AgentRun:
    run_id: str
    tenant_id: int
    user_id: int
    status: RunStatus = RunStatus.RUNNING
    steps: list[Step] = field(default_factory=list)
    answer: str | None = None
    error: str | None = None
    tool_calls: int = 0
    iterations: int = 0
    tokens_used: int = 0

    @property
    def succeeded(self) -> bool:
        return self.status is RunStatus.SUCCEEDED


@dataclass(frozen=True, slots=True)
class ToolCall:
    name: str
    arguments: dict[str, Any]


class AgentRuntime:
    """极简 ReAct：模型返回工具调用则执行并回填，否则输出最终答案。"""

    def __init__(
        self,
        gateway: ModelGateway,
        tools: ToolRegistry,
        policy: AgentPolicy | None = None,
        tool_executor: Any = None,
    ) -> None:
        self._gateway = gateway
        self._tools = tools
        self._policy = policy or AgentPolicy()
        # ToolExecutionGateway（M5.2 副作用台账/幂等/UNKNOWN）；未注入时直接调 registry
        self._tool_executor = tool_executor

    async def run(
        self,
        principal: TrustedPrincipal,
        run_id: str,
        system_prompt: str,
        user_input: str,
        *,
        model: str | None = None,
        hooks: ExecutionHooks | None = None,
        bound_tools: set[str] | None = None,
        execution_id: int | None = None,
    ) -> AgentRun:
        if not user_input.strip():
            raise UpstreamError("INPUT_EMPTY", "用户输入不能为空", status_code=422)

        run = AgentRun(run_id=run_id, tenant_id=principal.tenant_id, user_id=principal.user_id)
        messages: list[ChatMessage] = [
            ChatMessage(role="system", content=system_prompt),
            ChatMessage(role="user", content=user_input),
        ]
        started = time.perf_counter()

        try:
            for iteration in range(1, self._policy.max_iterations + 1):
                self._check_deadline(started, run)
                # 安全停止点：模型调用前允许被取消/租约丢失中止
                self._check_stop(hooks, run)
                run.iterations = iteration
                step_started = time.perf_counter()

                response = await self._gateway.chat(
                    principal.tenant_id,
                    ChatRequest(
                        messages=messages,
                        model=model,
                        tools=self._tools.model_catalog(allowed=bound_tools),
                    ),
                )
                run.tokens_used += response.usage.total
                if self._policy.token_budget > 0 and run.tokens_used > self._policy.token_budget:
                    raise BudgetExceededError(
                        f"Token 预算超限（{run.tokens_used} > {self._policy.token_budget}）"
                    )
                run.steps.append(
                    Step(
                        index=len(run.steps),
                        kind=StepKind.MODEL,
                        detail=(
                            f"model={response.model} tokens={response.usage.total}"
                        ),
                        elapsed_ms=int((time.perf_counter() - step_started) * 1000),
                    )
                )

                tool_call = _parse_tool_call(response.content)
                if tool_call is None:
                    run.answer = response.content
                    run.status = RunStatus.SUCCEEDED
                    run.steps.append(
                        Step(
                            index=len(run.steps),
                            kind=StepKind.FINAL,
                            detail="final answer produced",
                            elapsed_ms=int((time.perf_counter() - step_started) * 1000),
                        )
                    )
                    return run

                if run.tool_calls >= self._policy.max_tool_calls:
                    raise BudgetExceededError("工具调用次数超出预算")
                # 工具执行前仍是安全停止点（尚未产生外部副作用）
                self._check_stop(hooks, run)
                run.tool_calls += 1

                tool_started = time.perf_counter()
                if bound_tools is not None and tool_call.name not in bound_tools:
                    # 未经 AgentVersion 绑定的工具不得执行（CONTRACT-005 §10.3）
                    run.steps.append(
                        Step(
                            index=len(run.steps),
                            kind=StepKind.TOOL,
                            detail=f"{tool_call.name} rejected=NOT_BOUND",
                            elapsed_ms=int((time.perf_counter() - tool_started) * 1000),
                        )
                    )
                    messages.append(ChatMessage(role="assistant", content=response.content))
                    messages.append(
                        ChatMessage(
                            role="tool",
                            content=json.dumps(
                                {"error": f"工具 {tool_call.name} 未绑定到当前 Agent 版本"},
                                ensure_ascii=False,
                            ),
                        )
                    )
                    continue
                try:
                    if self._tool_executor is not None:
                        outcome = await self._tool_executor.execute(
                            tool_call.name, principal, tool_call.arguments,
                            execution_id=execution_id,
                        )
                        output = outcome.output
                        status = "reused" if outcome.reused else "ok"
                    else:
                        output = await self._tools.execute(
                            tool_call.name, principal, tool_call.arguments
                        )
                        status = "ok"
                except Exception as exc:
                    # 有副作用工具结果不确定（超时/连接中断）→ UNKNOWN，不得折叠 FAILED 或重放
                    if hooks is not None and self._is_uncertain_tool_error(tool_call.name, exc):
                        run.status = RunStatus.UNKNOWN
                        run.error = f"TOOL_RESULT_UNKNOWN: {type(exc).__name__}"
                        run.steps.append(
                            Step(
                                index=len(run.steps),
                                kind=StepKind.TOOL,
                                detail=f"{tool_call.name} status=unknown",
                                elapsed_ms=int((time.perf_counter() - tool_started) * 1000),
                            )
                        )
                        return run
                    if getattr(exc, "detail", None) is not None and getattr(
                            getattr(exc, "detail", None), "code", ""
                    ) == "TOOL_RESULT_UNKNOWN":
                        # 台账中该 logicalCall 已为 UNKNOWN：不得折叠 FAILED，不重放
                        run.status = RunStatus.UNKNOWN
                        run.error = str(exc)
                        run.steps.append(
                            Step(
                                index=len(run.steps),
                                kind=StepKind.TOOL,
                                detail=f"{tool_call.name} status=unknown",
                                elapsed_ms=int((time.perf_counter() - tool_started) * 1000),
                            )
                        )
                        return run
                    output = {"error": str(exc)}
                    status = "error"

                run.steps.append(
                    Step(
                        index=len(run.steps),
                        kind=StepKind.TOOL,
                        detail=f"{tool_call.name} status={status}",
                        elapsed_ms=int((time.perf_counter() - tool_started) * 1000),
                    )
                )
                if hooks is not None:
                    ok = await hooks.on_progress(
                        "ExecutionProgressed",
                        {
                            "status": "RUNNING",
                            "iterations": iteration,
                            "toolCalls": run.tool_calls,
                        },
                        checkpoint={
                            "iterations": iteration,
                            "toolCalls": run.tool_calls,
                            "lastTool": tool_call.name,
                        },
                        next_action="MODEL",
                    )
                    if not ok:
                        raise ExecutionAborted("LEASE_LOST")
                messages.append(ChatMessage(role="assistant", content=response.content))
                messages.append(
                    ChatMessage(
                        role="tool",
                        content=json.dumps(output, ensure_ascii=False, default=str)[:4000],
                    )
                )

            run.status = RunStatus.FAILED
            run.error = "达到最大迭代次数"
            return run
        except ExecutionAborted:
            raise
        except BudgetExceededError as exc:
            run.status = RunStatus.FAILED
            run.error = str(exc)
            return run
        except TimeoutError:
            run.status = RunStatus.TIMEOUT
            run.error = "执行超时"
            return run

    def _check_deadline(self, started: float, run: AgentRun) -> None:
        if time.perf_counter() - started > self._policy.max_duration_seconds:
            run.status = RunStatus.TIMEOUT
            raise TimeoutError("agent execution exceeded deadline")

    @staticmethod
    def _check_stop(hooks: ExecutionHooks | None, run: AgentRun) -> None:
        if hooks is not None and hooks.should_stop():
            run.status = RunStatus.CANCELED
            raise ExecutionAborted("CANCEL_REQUESTED")

    def _is_uncertain_tool_error(self, name: str, exc: Exception) -> bool:
        """有副作用（WRITE/APPROVAL_REQUIRED）工具的超时/连接中断 → 结果不确定（UNKNOWN）。"""
        if not isinstance(exc, (TimeoutError, ConnectionError, OSError)):
            return False
        try:
            spec = self._tools.get(name)
        except NotFoundError:
            return False
        return spec.risk is not ToolRisk.READ


def _parse_tool_call(content: str) -> ToolCall | None:
    """约定：模型输出形如 {"tool":"name","arguments":{...}} 即视为工具调用。"""
    stripped = content.strip()
    if not stripped.startswith("{"):
        return None
    try:
        payload = json.loads(stripped)
    except json.JSONDecodeError:
        return None
    if not isinstance(payload, dict):
        return None
    name = payload.get("tool")
    arguments = payload.get("arguments", {})
    if isinstance(name, str) and name and isinstance(arguments, dict):
        return ToolCall(name=name, arguments=arguments)
    return None


def format_history(messages: Sequence[ChatMessage]) -> str:
    """用于调试输出，不进入模型上下文。"""
    return "\n".join(f"{m.role}: {m.content}" for m in messages)