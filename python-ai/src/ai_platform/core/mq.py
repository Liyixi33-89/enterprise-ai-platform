"""消息传输端口（core 契约；CONTRACT-001 §4.2 / ARCH-005）。

- 命令 topic `platform.ai.commands`（Java → Python，类型 Command）
- 事实 topic `engine.platform.events`（Python → Java，类型 Event）

⚠️ 传输至少一次：重复由接收方 Inbox / commandId 去重语义处理。
⚠️ 物理 topic 名只允许 `[%|a-zA-Z0-9_-]`（RocketMQ 限制），逻辑名与物理名映射见
   infrastructure/mq/topic_names.py。
"""

from __future__ import annotations

from collections.abc import Iterator
from dataclasses import dataclass
from typing import Any, Protocol

TOPIC_COMMANDS = "platform.ai.commands"
TOPIC_EVENTS = "engine.platform.events"


@dataclass(frozen=True, slots=True)
class ReceivedMessage:
    """一条已接收消息（含 ACK 所需凭据）。"""

    message_id: str
    receipt_handle: str
    body: bytes


class MessageConsumer(Protocol):
    """消息消费端口（infrastructure 提供 RocketMQ gRPC 实现）。"""

    def poll(self, timeout_seconds: float = 1.0) -> list[ReceivedMessage]: ...

    def ack(self, messages: list[ReceivedMessage]) -> None: ...

    def close(self) -> None: ...


class MessageProducer(Protocol):
    """消息生产端口（infrastructure 提供 RocketMQ gRPC 实现）。"""

    def publish(self, topic: str, body: bytes, *, partition_key: str | None = None) -> None: ...

    def close(self) -> None: ...


class MessageSource(Protocol):
    """可轮询的消息来源（供 worker 循环迭代）。"""

    def poll(self, timeout_seconds: float = 1.0) -> list[ReceivedMessage]: ...


__all__ = [
    "TOPIC_COMMANDS",
    "TOPIC_EVENTS",
    "MessageConsumer",
    "MessageProducer",
    "MessageSource",
    "ReceivedMessage",
]


def iter_messages(source: MessageSource, *, max_batches: int | None = None) -> Iterator[
    list[ReceivedMessage]
]:
    """轮询消息批次（供测试/工作循环使用）。"""
    batches = 0
    while max_batches is None or batches < max_batches:
        yield source.poll()
        batches += 1


def decode_body(message: ReceivedMessage) -> dict[str, Any]:
    """解析消息体为 JSON 对象；非法内容返回空字典（由调用方记毒消息）。"""
    import json

    try:
        data = json.loads(message.body.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError):
        return {}
    return data if isinstance(data, dict) else {}