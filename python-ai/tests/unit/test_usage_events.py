"""Raw Usage 事实落库与 P1 禁入口单测（M7.1；CONTRACT-009 / P0范围边界-PRD-FIX-004）。"""

from __future__ import annotations

from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from sqlalchemy.engine import Engine

from ai_platform.core.config import Settings
from ai_platform.core.errors import ValidationError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.infrastructure.db.execution_repository import SqlAlchemyExecutionRepository
from ai_platform.infrastructure.db.session import create_db_engine, init_schema, session_factory
from ai_platform.infrastructure.db.usage_event_repository import SqlAlchemyUsageEventStore
from ai_platform.modules.execution.service import ExecutionCommandService
from ai_platform.modules.execution.worker import to_command_envelope
from ai_platform.modules.tool.registry import (
    P1_PENDING_TOOL_TYPES,
    ToolRegistry,
    ToolRisk,
    ToolSpec,
)

TENANT = 10001
MANIFEST = "a" * 64


@pytest.fixture()
def engine() -> Engine:
    settings = Settings(environment="test", database_url="sqlite+pysqlite:///:memory:",
                        _env_file=None)  # type: ignore[call-arg]
    eng = create_db_engine(settings)
    init_schema(eng, settings)
    yield eng
    eng.dispose()


def _store(engine: Engine) -> SqlAlchemyUsageEventStore:
    return SqlAlchemyUsageEventStore(session_factory(engine))


def _seed_execution(engine: Engine) -> int:
    """创建一条 execution 行（engine_usage_event 有 execution FK）。"""
    svc = ExecutionCommandService(SqlAlchemyExecutionRepository(session_factory(engine)))
    env = {
        "schemaVersion": "1.0",
        "eventId": "aaaaaaaa-aaaa-aaaa-aaaa-000000000001",
        "commandId": "aaaaaaaa-aaaa-aaaa-aaaa-000000000001",
        "type": "ExecuteRun",
        "tenantId": str(TENANT),
        "runId": "40001",
        "manifestHash": MANIFEST,
        "payload": {
            "commandId": "aaaaaaaa-aaaa-aaaa-aaaa-000000000001",
            "runId": "40001",
            "taskId": "30001",
            "manifestId": "40001",
            "manifestHash": MANIFEST,
            "deadlineAt": (datetime.now(UTC) + timedelta(hours=1)).isoformat(),
            "schemaVersion": "1.0",
            "workflowVersionId": "6001",
        },
    }
    svc.handle(to_command_envelope(env))
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    execution = repo.find_execution_by_run(TENANT, 40001)
    assert execution is not None
    return execution.execution_id


# ------------------------------------------------------------ usage 事实


def test_usage_event_is_recorded_per_attempt(engine: Engine) -> None:
    execution_id = _seed_execution(engine)
    store = _store(engine)

    fact, created = store.record(
        tenant_id=TENANT, execution_id=execution_id, call_id="call-1", attempt_no=1,
        model_version_id=30001, usage_source="PROVIDER_REPORTED",
        input_tokens=10, output_tokens=20,
    )
    assert created is True
    assert fact.input_tokens == 10
    assert fact.total_tokens == 30

    # 不同 attempt_no = 不同事实（重试产生新的费用事实，不得按 run 汇总）
    second, created2 = store.record(
        tenant_id=TENANT, execution_id=execution_id, call_id="call-1", attempt_no=2,
        model_version_id=30001, usage_source="PROVIDER_REPORTED",
        input_tokens=12, output_tokens=24,
    )
    assert created2 is True
    assert second.attempt_no == 2
    facts = store.list_by_execution(TENANT, execution_id)
    assert len(facts) == 2
    assert {f.attempt_no for f in facts} == {1, 2}


def test_usage_event_is_idempotent_by_call_and_attempt(engine: Engine) -> None:
    execution_id = _seed_execution(engine)
    store = _store(engine)
    kwargs: dict[str, Any] = dict(
        tenant_id=TENANT, execution_id=execution_id, call_id="call-1", attempt_no=1,
        model_version_id=30001, usage_source="PROVIDER_REPORTED",
        input_tokens=10, output_tokens=20,
    )
    first, created = store.record(**kwargs)  # type: ignore[arg-type]
    assert created is True
    again, created2 = store.record(**kwargs)  # type: ignore[arg-type]
    assert created2 is False
    assert again.usage_event_id == first.usage_event_id
    assert len(store.list_by_execution(TENANT, execution_id)) == 1


def test_usage_event_rejects_invalid_attempt_and_source(engine: Engine) -> None:
    execution_id = _seed_execution(engine)
    store = _store(engine)
    with pytest.raises(ValidationError):
        store.record(tenant_id=TENANT, execution_id=execution_id, call_id="c", attempt_no=0,
                     model_version_id=1, usage_source="PROVIDER_REPORTED",
                     input_tokens=1, output_tokens=1)
    with pytest.raises(ValidationError):
        store.record(tenant_id=TENANT, execution_id=execution_id, call_id="c", attempt_no=1,
                     model_version_id=1, usage_source="BOGUS",
                     input_tokens=1, output_tokens=1)


def test_usage_event_unknown_source_allows_null_tokens(engine: Engine) -> None:
    execution_id = _seed_execution(engine)
    store = _store(engine)
    fact, created = store.record(
        tenant_id=TENANT, execution_id=execution_id, call_id="call-u", attempt_no=1,
        model_version_id=1, usage_source="UNKNOWN", input_tokens=None, output_tokens=None,
    )
    assert created is True
    assert fact.input_tokens is None
    assert fact.total_tokens == 0


def test_usage_event_is_tenant_scoped(engine: Engine) -> None:
    execution_id = _seed_execution(engine)
    store = _store(engine)
    store.record(tenant_id=TENANT, execution_id=execution_id, call_id="c1", attempt_no=1,
                 model_version_id=1, usage_source="PROVIDER_REPORTED",
                 input_tokens=1, output_tokens=1)
    assert store.list_by_execution(TENANT + 1, execution_id) == []


# ------------------------------------------------------- P1 禁入口（工具）


def test_p1_tool_types_are_blocked_at_registration() -> None:
    assert "MCP" in P1_PENDING_TOOL_TYPES
    assert "DATABASE_QUERY" in P1_PENDING_TOOL_TYPES

    async def handler(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        del principal, args
        return {}

    registry = ToolRegistry()
    for tool_type in ("MCP", "DATABASE_QUERY"):
        with pytest.raises(ValidationError) as exc:
            registry.register(
                ToolSpec(name=f"t-{tool_type.lower()}", description="x", risk=ToolRisk.READ,
                         input_schema={"type": "object"}, handler=handler,
                         tool_type=tool_type)
            )
        assert exc.value.detail.code == "AGENT_TOOL_TYPE_NOT_AVAILABLE"


def test_non_p1_tool_types_still_register() -> None:
    async def handler(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        del principal, args
        return {}

    registry = ToolRegistry()
    registry.register(
        ToolSpec(name="http-tool", description="x", risk=ToolRisk.READ,
                 input_schema={"type": "object"}, handler=handler, tool_type="HTTP_API")
    )
    assert registry.get("http-tool").tool_type == "HTTP_API"
    # 默认 tool_type 为 INTERNAL_SERVICE（内置工具不受影响）
    registry.register(
        ToolSpec(name="builtin", description="x", risk=ToolRisk.READ,
                 input_schema={"type": "object"}, handler=handler)
    )
    assert registry.get("builtin").tool_type == "INTERNAL_SERVICE"
