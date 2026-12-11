"""Agent Runtime：ReAct 循环、预算终止、工具权限与轨迹。"""

from __future__ import annotations

import json
from typing import Any

import pytest

from ai_platform.core.config import Settings
from ai_platform.core.errors import ForbiddenError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.agent.runtime import AgentPolicy, AgentRuntime, RunStatus, StepKind
from ai_platform.modules.model.gateway import (
    ChatRequest,
    ChatResponse,
    ModelGateway,
    ModelKind,
    ModelSpec,
    Usage,
)
from ai_platform.modules.tool.registry import ToolRegistry, ToolRisk, ToolSpec

PRINCIPAL = TrustedPrincipal(tenant_id=1, user_id=100, roles=("USER",), trace_id="t-1")


class ScriptedChat:
    """按顺序返回预定输出，用于驱动 ReAct 循环。"""

    def __init__(self, outputs: list[str]) -> None:
        self._outputs = outputs
        self.seen: list[ChatRequest] = []

    async def chat(self, spec: ModelSpec, request: ChatRequest) -> ChatResponse:
        self.seen.append(request)
        index = min(len(self.seen) - 1, len(self._outputs) - 1)
        return ChatResponse(
            content=self._outputs[index],
            model=spec.model,
            usage=Usage(input_tokens=5, output_tokens=5),
            latency_ms=1,
        )


def settings(**overrides: Any) -> Settings:
    base: dict[str, Any] = {"_env_file": None, "identity_signing_secret": "x" * 32}
    base.update(overrides)
    return Settings(**base)


def gateway_with(outputs: list[str]) -> ModelGateway:
    gateway = ModelGateway(settings(), chat_backend=ScriptedChat(outputs))
    gateway.register(
        ModelSpec(provider="p", model="tool-model", kind=ModelKind.CHAT, supports_tools=True)
    )
    return gateway


def registry_with_read() -> ToolRegistry:
    async def handler(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        return {"echo": args.get("value")}

    registry = ToolRegistry()
    registry.register(
        ToolSpec(
            name="echo",
            description="回显",
            risk=ToolRisk.READ,
            input_schema={"type": "object"},
            handler=handler,
        )
    )
    return registry


def tool_call(name: str, **args: Any) -> str:
    return json.dumps({"tool": name, "arguments": args})


async def test_returns_final_answer_without_tools() -> None:
    runtime = AgentRuntime(gateway_with(["最终答案"]), registry_with_read())
    run = await runtime.run(PRINCIPAL, "r1", "sys", "你好", model="tool-model")
    assert run.status is RunStatus.SUCCEEDED
    assert run.answer == "最终答案"
    assert [s.kind for s in run.steps] == [StepKind.MODEL, StepKind.FINAL]


async def test_executes_tool_then_answers() -> None:
    runtime = AgentRuntime(
        gateway_with([tool_call("echo", value="x"), "完成"]), registry_with_read()
    )
    run = await runtime.run(PRINCIPAL, "r2", "sys", "执行", model="tool-model")
    assert run.status is RunStatus.SUCCEEDED
    assert run.tool_calls == 1
    assert StepKind.TOOL in [s.kind for s in run.steps]


async def test_tool_arguments_are_passed_through() -> None:
    backend = ScriptedChat([tool_call("echo", value="hello"), "done"])
    gateway = ModelGateway(settings(), chat_backend=backend)
    gateway.register(
        ModelSpec(
            provider="p", model="tool-model", kind=ModelKind.CHAT, supports_tools=True
        )
    )
    runtime = AgentRuntime(gateway, registry_with_read())
    await runtime.run(PRINCIPAL, "r3", "sys", "执行", model="tool-model")
    tool_message = backend.seen[-1].messages[-1]
    assert tool_message.role == "tool"
    assert "hello" in tool_message.content


async def test_unknown_tool_error_is_fed_back_to_model() -> None:
    runtime = AgentRuntime(
        gateway_with([tool_call("ghost"), "已处理"]), registry_with_read()
    )
    run = await runtime.run(PRINCIPAL, "r4", "sys", "执行", model="tool-model")
    assert run.status is RunStatus.SUCCEEDED
    assert any("ghost" in s.detail for s in run.steps)


async def test_iteration_budget_terminates_run() -> None:
    loop = [tool_call("echo", value="1")] * 5
    runtime = AgentRuntime(
        gateway_with(loop), registry_with_read(), AgentPolicy(max_iterations=2, max_tool_calls=10)
    )
    run = await runtime.run(PRINCIPAL, "r5", "sys", "无限", model="tool-model")
    assert run.status is RunStatus.FAILED
    assert run.error is not None


async def test_tool_call_budget_is_enforced() -> None:
    loop = [tool_call("echo", value="1")] * 10
    runtime = AgentRuntime(
        gateway_with(loop), registry_with_read(), AgentPolicy(max_iterations=10, max_tool_calls=1)
    )
    run = await runtime.run(PRINCIPAL, "r6", "sys", "无限", model="tool-model")
    assert run.status is RunStatus.FAILED
    assert "预算" in (run.error or "")


async def test_write_tool_requires_role_at_execution() -> None:
    async def handler(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        return {"ok": True}

    registry = ToolRegistry()
    registry.register(
        ToolSpec(
            name="dangerous",
            description="写操作",
            risk=ToolRisk.WRITE,
            input_schema={"type": "object"},
            handler=handler,
            required_role="ADMIN",
        )
    )
    with pytest.raises(ForbiddenError):
        await registry.execute("dangerous", PRINCIPAL, {})


async def test_write_tools_are_not_exposed_to_model() -> None:
    async def handler(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        return {}

    registry = ToolRegistry()
    registry.register(
        ToolSpec(
            name="w",
            description="写",
            risk=ToolRisk.WRITE,
            input_schema={},
            handler=handler,
            required_role="ADMIN",
        )
    )
    assert registry.model_catalog() == []


async def test_empty_input_rejected() -> None:
    from ai_platform.core.errors import UpstreamError

    runtime = AgentRuntime(gateway_with(["x"]), registry_with_read())
    with pytest.raises(UpstreamError):
        await runtime.run(PRINCIPAL, "r7", "sys", "  ", model="tool-model")