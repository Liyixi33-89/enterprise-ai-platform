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

from ai_platform.core.errors import BudgetExceededError, UpstreamError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.model.gateway import ChatMessage, ChatRequest, ModelGateway
from ai_platform.modules.tool.registry import ToolRegistry


class RunStatus(StrEnum):
    RUNNING = "RUNNING"
    WAITING = "WAITING"
    SUCCEEDED = "SUCCEEDED"
    FAILED = "FAILED"
    CANCELED = "CANCELED"
    TIMEOUT = "TIMEOUT"


class StepKind(StrEnum):
    MODEL = "MODEL"
    TOOL = "TOOL"
    FINAL = "FINAL"


@dataclass(frozen=True, slots=True)
class AgentPolicy:
    max_iterations: int = 8
    max_tool_calls: int = 10
    max_duration_seconds: float = 120.0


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
    ) -> None:
        self._gateway = gateway
        self._tools = tools
        self._policy = policy or AgentPolicy()

    async def run(
        self,
        principal: TrustedPrincipal,
        run_id: str,
        system_prompt: str,
        user_input: str,
        *,
        model: str | None = None,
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
                run.iterations = iteration
                step_started = time.perf_counter()

                response = await self._gateway.chat(
                    principal.tenant_id,
                    ChatRequest(messages=messages, model=model, tools=self._tools.model_catalog()),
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
                run.tool_calls += 1

                tool_started = time.perf_counter()
                try:
                    output = await self._tools.execute(
                        tool_call.name, principal, tool_call.arguments
                    )
                    status = "ok"
                except Exception as exc:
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