"""MQ 消费循环（commandId 去重/毒消息 ACK）与 topic 映射单测（M2.1/M2.2）。"""

from __future__ import annotations

import json
import uuid
from dataclasses import dataclass, field
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from sqlalchemy.engine import Engine

from ai_platform.core.config import Settings
from ai_platform.core.mq import TOPIC_COMMANDS, TOPIC_EVENTS, ReceivedMessage
from ai_platform.infrastructure.db.execution_repository import SqlAlchemyExecutionRepository
from ai_platform.infrastructure.db.session import create_db_engine, init_schema, session_factory
from ai_platform.infrastructure.mq.topic_names import (
    PHYSICAL_TOPIC_COMMANDS,
    PHYSICAL_TOPIC_EVENTS,
    to_logical,
    to_physical,
)
from ai_platform.modules.execution.service import ExecutionCommandService
from ai_platform.modules.execution.worker import (
    ExecutionCommandConsumer,
    OutboxMqPublisher,
    to_command_envelope,
)

TENANT = 10001


@dataclass
class FakeConsumer:
    messages: list[ReceivedMessage] = field(default_factory=list)
    acked: list[ReceivedMessage] = field(default_factory=list)

    def poll(self, timeout_seconds: float = 1.0) -> list[ReceivedMessage]:
        del timeout_seconds
        out, self.messages = self.messages, []
        return out

    def ack(self, messages: list[ReceivedMessage]) -> None:
        self.acked.extend(messages)

    def close(self) -> None:
        pass


class _Producer:
    def __init__(self) -> None:
        self.calls: list[tuple[str, bytes, str | None]] = []

    def publish(self, topic: str, body: bytes, *, partition_key: str | None = None) -> None:
        self.calls.append((topic, body, partition_key))

    def close(self) -> None:
        pass


@pytest.fixture()
def engine() -> Engine:
    settings = Settings(environment="test", database_url="sqlite+pysqlite:///:memory:",
                        _env_file=None)  # type: ignore[call-arg]
    eng = create_db_engine(settings)
    init_schema(eng, settings)
    yield eng
    eng.dispose()


def _envelope(command_id: str, run_id: int = 20001) -> dict[str, Any]:
    payload = {
        "commandId": command_id,
        "runId": str(run_id),
        "taskId": "30001",
        "agentVersionId": "5001",
        "manifestId": "40001",
        "manifestHash": "a" * 64,
        "delegationRef": f"delegation-ref://run/{run_id}",
        "deadlineAt": (datetime.now(UTC) + timedelta(hours=1)).isoformat(),
        "schemaVersion": "1.0",
    }
    return {
        "schemaVersion": "1.0",
        "eventId": command_id,
        "commandId": command_id,
        "producer": "java-platform",
        "type": "ExecuteRun",
        "tenantId": str(TENANT),
        "runId": str(run_id),
        "manifestHash": "a" * 64,
        "occurredAt": datetime.now(UTC).isoformat(),
        "payload": payload,
    }


def test_topic_logical_physical_mapping() -> None:
    assert to_physical(TOPIC_COMMANDS) == PHYSICAL_TOPIC_COMMANDS
    assert to_physical(TOPIC_EVENTS) == PHYSICAL_TOPIC_EVENTS
    assert to_logical(PHYSICAL_TOPIC_COMMANDS) == TOPIC_COMMANDS
    assert to_logical(PHYSICAL_TOPIC_EVENTS) == TOPIC_EVENTS
    # RocketMQ 物理 topic 只允许 [%|a-zA-Z0-9_-]
    for physical in (PHYSICAL_TOPIC_COMMANDS, PHYSICAL_TOPIC_EVENTS):
        assert "." not in physical


def test_to_command_envelope_extracts_fields() -> None:
    command_id = str(uuid.uuid4())
    env = to_command_envelope(_envelope(command_id))
    assert env.command_id == command_id
    assert env.type == "ExecuteRun"
    assert env.tenant_id == TENANT
    assert env.run_id == 20001
    # 缺少 commandId / type / tenantId → ValueError（毒消息）
    with pytest.raises(ValueError):
        to_command_envelope({"type": "ExecuteRun", "tenantId": "1"})
    with pytest.raises(ValueError):
        to_command_envelope({"commandId": "x", "tenantId": "1"})
    with pytest.raises(ValueError):
        to_command_envelope({"commandId": "x", "type": "ExecuteRun"})


def test_consumer_handles_command_acks_and_skips_poison(engine: Engine) -> None:
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    svc = ExecutionCommandService(repo)
    consumer = FakeConsumer()
    command_id = str(uuid.uuid4())
    consumer.messages = [
        ReceivedMessage(message_id=command_id, receipt_handle="r1",
                        body=json.dumps(_envelope(command_id)).encode()),
        ReceivedMessage(message_id="poison", receipt_handle="r2", body=b"not-json"),
    ]
    handler = ExecutionCommandConsumer(svc, driver=None)
    report = handler.consume_once(consumer)
    assert report.received == 2
    assert report.acked == 1
    assert report.skipped_poison == 1
    assert len(consumer.acked) == 2  # 成功 + 毒消息都被 ACK（不无限重投）
    execution = repo.find_execution_by_run(TENANT, 20001)
    assert execution is not None
    assert execution.execution_status == "ACCEPTED"


def test_consumer_does_not_ack_on_processing_failure_for_redelivery(engine: Engine) -> None:
    class _FailingService:
        def handle(self, envelope: Any) -> Any:
            raise RuntimeError("temporary failure")

    consumer = FakeConsumer()
    command_id = str(uuid.uuid4())
    consumer.messages = [ReceivedMessage(
        message_id=command_id, receipt_handle="r1",
        body=json.dumps(_envelope(command_id)).encode(),
    )]
    report = ExecutionCommandConsumer(_FailingService()).consume_once(consumer)
    assert report.retry_later == 1
    assert report.acked == 0
    assert consumer.acked == []


def test_outbox_mq_publisher_sends_envelope_to_fact_topic() -> None:
    producer = _Producer()
    publisher = OutboxMqPublisher(producer)
    publisher.publish({"runId": "20001", "eventId": "e1", "status": "SUCCEEDED"}, TENANT)
    assert len(producer.calls) == 1
    topic, body, key = producer.calls[0]
    assert topic == PHYSICAL_TOPIC_EVENTS
    assert json.loads(body.decode())["runId"] == "20001"
    assert key == "20001"