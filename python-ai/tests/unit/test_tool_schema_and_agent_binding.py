"""Tool 入参 Schema 校验 + Agent 绑定白名单 + Token 预算（M5.1）。"""

from __future__ import annotations

import json
from typing import Any

import pytest

from ai_platform.core.config import Settings
from ai_platform.core.errors import BudgetExceededError, ValidationError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.agent.runtime import AgentPolicy, AgentRuntime, RunStatus
from ai_platform.modules.model.gateway import (
    ChatRequest,
    ChatResponse,
    ModelGateway,
    ModelKind,
    ModelSpec,
    Usage,
)
from ai_platform.modules.tool.registry import ToolRegistry, ToolRisk, ToolSpec
from ai_platform.modules.tool.schema import validate_args

PRINCIPAL = TrustedPrincipal(tenant_id=1, user_id=100, roles=("USER",), trace_id="t-1")

SCHEMA = {
    "type": "object",
    "required": ["query"],
    "properties": {
        "query": {"type": "string", "minLength": 1, "maxLength": 20},
        "limit": {"type": "integer", "minimum": 1, "maximum": 5},
        "mode": {"type": "string", "enum": ["A", "B"]},
    },
    "additionalProperties": False,
}


# ---------------------------------------------------------------- schema


def test_validate_args_accepts_valid_payload() -> None:
    validate_args(SCHEMA, {"query": "hello", "limit": 3, "mode": "A"})


def test_validate_args_rejects_missing_required() -> None:
    with pytest.raises(ValidationError) as exc:
        validate_args(SCHEMA, {})
    assert exc.value.detail.code == "TOOL_SCHEMA_INVALID"


def test_validate_args_rejects_unexpected_field() -> None:
    with pytest.raises(ValidationError):
        validate_args(SCHEMA, {"query": "x", "extra": 1})


def test_validate_args_rejects_bad_types_and_ranges() -> None:
    with pytest.raises(ValidationError):
        validate_args(SCHEMA, {"query": 123})
    with pytest.raises(ValidationError):
        validate_args(SCHEMA, {"query": "x", "limit": 0})
    with pytest.raises(ValidationError):
        validate_args(SCHEMA, {"query": "x", "limit": 9})
    with pytest.raises(ValidationError):
        validate_args(SCHEMA, {"query": "x", "mode": "C"})
    with pytest.raises(ValidationError):
        validate_args(SCHEMA, {"query": "x" * 21})


def test_validate_args_rejects_unsupported_keyword() -> None:
    with pytest.raises(ValidationError) as exc:
        validate_args({"type": "object", "anyOf": []}, {})
    assert exc.value.detail.code == "TOOL_SCHEMA_INVALID"


def test_validate_args_array_items() -> None:
    schema = {
        "type": "object",
        "properties": {"tags": {"type": "array", "items": {"type": "string"}, "maxItems": 2}},
    }
    validate_args(schema, {"tags": ["a", "b"]})
    with pytest.raises(ValidationError):
        validate_args(schema, {"tags": ["a", 1]})
    with pytest.raises(ValidationError):
        validate_args(schema, {"tags": ["a", "b", "c"]})


# ---------------------------------------------------------- registry


async def test_registry_execute_validates_schema_before_handler() -> None:
    called: list[dict[str, Any]] = []

    async def handler(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        called.append(args)
        return {"ok": True}

    registry = ToolRegistry()
    registry.register(ToolSpec(name="search", description="d", risk=ToolRisk.READ,
                               input_schema=SCHEMA, handler=handler))

    # 非法入参在 handler 前被拒
    with pytest.raises(ValidationError):
        await registry.execute("search", PRINCIPAL, {"query": 123})
    assert called == []

    result = await registry.execute("search", PRINCIPAL, {"query": "ok"})
    assert result == {"ok": True}
    assert len(called) == 1


def test_model_catalog_filters_by_binding() -> None:
    async def handler(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        return None

    registry = ToolRegistry()
    for name in ("a", "b"):
        registry.register(ToolSpec(name=name, description=name, risk=ToolRisk.READ,
                                   input_schema={"type": "object"}, handler=handler))
    assert {t["name"] for t in registry.model_catalog()} == {"a", "b"}
    assert {t["name"] for t in registry.model_catalog(allowed={"a"})} == {"a"}
    assert registry.model_catalog(allowed=set()) == []


# -------------------------------------------------------- agent runtime


class ScriptedChat:
    def __init__(self, outputs: list[str], tokens: tuple[int, int] = (5, 5)) -> None:
        self._outputs = outputs
        self._tokens = tokens
        self.seen: list[ChatRequest] = []

    async def chat(self, spec: ModelSpec, request: ChatRequest) -> ChatResponse:
        self.seen.append(request)
        index = min(len(self.seen) - 1, len(self._outputs) - 1)
        return ChatResponse(content=self._outputs[index], model=spec.model,
                            usage=Usage(input_tokens=self._tokens[0],
                                        output_tokens=self._tokens[1]),
                            latency_ms=1)


def _gateway(outputs: list[str], tokens: tuple[int, int] = (5, 5)) -> ModelGateway:
    settings = Settings(_env_file=None, identity_signing_secret="x" * 32)  # type: ignore[call-arg]
    gateway = ModelGateway(settings, chat_backend=ScriptedChat(outputs, tokens))
    gateway.register(ModelSpec(provider="p", model="tool-model", kind=ModelKind.CHAT,
                               supports_tools=True))
    return gateway


def _registry() -> ToolRegistry:
    async def handler(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        return {"echo": args.get("value")}

    registry = ToolRegistry()
    for name in ("echo", "other"):
        registry.register(ToolSpec(name=name, description=name, risk=ToolRisk.READ,
                                   input_schema={"type": "object"}, handler=handler))
    return registry


async def test_unbound_tool_is_not_exposed_and_not_executed() -> None:
    gateway = _gateway([
        json.dumps({"tool": "other", "arguments": {"value": 1}}),
        "final answer",
    ])
    runtime = AgentRuntime(gateway, _registry())
    run = await runtime.run(PRINCIPAL, "run-1", "system", "hi", bound_tools={"echo"})
    assert run.status is RunStatus.SUCCEEDED
    assert run.answer == "final answer"
    # 未绑定工具未被计入成功工具调用（回填错误给模型）
    assert any("NOT_BOUND" in step.detail for step in run.steps)


async def test_exposed_tools_respect_binding() -> None:
    chat = ScriptedChat(["final answer"])
    gateway = ModelGateway(
        Settings(_env_file=None, identity_signing_secret="x" * 32),  # type: ignore[call-arg]
        chat_backend=chat,
    )
    gateway.register(ModelSpec(provider="p", model="m", kind=ModelKind.CHAT, supports_tools=True))
    runtime = AgentRuntime(gateway, _registry())
    await runtime.run(PRINCIPAL, "run-2", "system", "hi", bound_tools={"echo"})
    names = {t["name"] for t in chat.seen[0].tools}
    assert names == {"echo"}


async def test_token_budget_exceeded_terminates() -> None:
    gateway = _gateway(["final answer"], tokens=(10, 10))
    runtime = AgentRuntime(gateway, _registry(), AgentPolicy(token_budget=15))
    run = await runtime.run(PRINCIPAL, "run-3", "system", "hi")
    assert run.status is RunStatus.FAILED
    assert "Token" in (run.error or "")
    assert run.tokens_used == 20


async def test_token_budget_within_limit_passes() -> None:
    gateway = _gateway(["final answer"], tokens=(5, 5))
    runtime = AgentRuntime(gateway, _registry(), AgentPolicy(token_budget=100))
    run = await runtime.run(PRINCIPAL, "run-4", "system", "hi")
    assert run.status is RunStatus.SUCCEEDED
    assert run.tokens_used == 10


def test_budget_error_is_budget_exceeded() -> None:
    exc = BudgetExceededError("x")
    assert exc.detail.code == "RUN_BUDGET_EXCEEDED"