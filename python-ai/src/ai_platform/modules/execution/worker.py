"""执行命令 MQ 消费循环（M2.1/M2.2；modules 层）。

- 消息来源：`MessageConsumer`（core 端口；RocketMQ gRPC 实现）；
- 消息体：EventEnvelope JSON（event-envelope.schema.json）→ `CommandEnvelope`；
- 分发：`ExecutionCommandService.handle`（与内部 HTTP 共用 commandId 去重语义）；
- 毒消息（非 JSON / 缺字段）：ACK 并跳过（不无限重投）；
- 处理异常：不 ACK，等待 broker 重投（至少一次）；
- 收到命令后可选立即驱动 `ExecutionDriver.drain` 执行（`auto_execute=True`）。

⚠️ 本模块只依赖 core 与 modules（分层契约：不 import infrastructure）。
"""

from __future__ import annotations

import json
from dataclasses import dataclass
from typing import Any

from ai_platform.core.execution import CommandEnvelope
from ai_platform.core.mq import MessageConsumer, MessageProducer, ReceivedMessage

COMMAND_TOPIC_PHYSICAL = "platform_ai_commands"


def _tenant_of(envelope: dict[str, Any]) -> int:
    raw = envelope.get("tenantId")
    try:
        return int(str(raw))
    except (TypeError, ValueError) as exc:
        raise ValueError("tenantId 缺失或非法") from exc


def _run_id_of(envelope: dict[str, Any]) -> int | None:
    outer = envelope.get("runId")
    inner = envelope.get("payload") if isinstance(envelope.get("payload"), dict) else {}
    raw = outer if outer is not None else (inner.get("runId") if inner else None)
    if raw is None:
        return None
    try:
        return int(str(raw))
    except (TypeError, ValueError):
        return None


def to_command_envelope(envelope: dict[str, Any]) -> CommandEnvelope:
    """把 MQ 事件信封转成命令信封；缺 commandId / type / tenantId 抛 ValueError（毒消息）。"""
    command_id = envelope.get("commandId") or envelope.get("eventId")
    command_type = envelope.get("type")
    if not command_id or not command_type:
        raise ValueError("commandId / type 缺失")
    tenant_id = _tenant_of(envelope)
    return CommandEnvelope(
        command_id=str(command_id),
        type=str(command_type),
        tenant_id=tenant_id,
        run_id=_run_id_of(envelope),
        payload=envelope,
    )


@dataclass(frozen=True, slots=True)
class ConsumeReport:
    received: int = 0
    acked: int = 0
    skipped_poison: int = 0
    retry_later: int = 0
    executed: int = 0

    def to_dict(self) -> dict[str, int]:
        return {
            "received": self.received,
            "acked": self.acked,
            "skippedPoison": self.skipped_poison,
            "retryLater": self.retry_later,
            "executed": self.executed,
        }


class ExecutionCommandConsumer:
    """从 MQ 拉取命令并处理（同步；适合独立循环/线程池调用）。"""

    def __init__(self, service: Any, driver: Any = None) -> None:
        self._service = service
        self._driver = driver

    def consume_once(
        self, consumer: MessageConsumer, timeout_seconds: float = 1.0
    ) -> ConsumeReport:
        messages = consumer.poll(timeout_seconds)
        received = len(messages)
        acked = skipped = retry = executed = 0
        ack_batch: list[ReceivedMessage] = []
        for message in messages:
            try:
                body = json.loads(message.body.decode("utf-8"))
                if not isinstance(body, dict):
                    raise ValueError("消息体必须是 JSON 对象")
                envelope = to_command_envelope(body)
            except (UnicodeDecodeError, json.JSONDecodeError, ValueError):
                # 毒消息：ACK 跳过（不无限重投，不静默丢弃于业务侧）
                ack_batch.append(message)
                skipped += 1
                continue
            try:
                self._service.handle(envelope)
                ack_batch.append(message)
                acked += 1
            except Exception:
                retry += 1
                continue
        if ack_batch:
            consumer.ack(ack_batch)
        if self._driver is not None and acked > 0:
            report = self._driver.drain(limit=acked)
            executed = report.claimed
        return ConsumeReport(received=received, acked=acked, skipped_poison=skipped,
                             retry_later=retry, executed=executed)


class OutboxMqPublisher:
    """把 engine_outbox 待发布事实投递到 MQ（事实 topic，Python 最小生产权限）。

    失败抛异常 → OutboxRelay 记 RETRY_WAIT/DEAD（不丢弃）。
    """

    def __init__(
        self, producer: MessageProducer, topic_physical: str = "engine_platform_events"
    ) -> None:
        self._producer = producer
        self._topic = topic_physical

    def publish(self, payload_json: dict[str, Any], tenant_id: int) -> None:
        del tenant_id  # 租户已在信封内（不受信，仅用于对端隔离与绑定校验）
        body = json.dumps(payload_json, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        run_id = str(payload_json.get("runId") or payload_json.get("aggregateId") or "")
        self._producer.publish(self._topic, body, partition_key=run_id or None)