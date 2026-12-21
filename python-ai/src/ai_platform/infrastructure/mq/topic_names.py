"""逻辑 topic ↔ 物理 topic 映射（RocketMQ 物理名限制）。

RocketMQ 物理 topic 只允许 `^[%|a-zA-Z0-9_-]+$`，而契约 topic 含点号
（`platform.ai.commands`、`engine.platform.events`）。映射规则：`.` → `_`。
"""

from __future__ import annotations

from ai_platform.core.mq import TOPIC_COMMANDS, TOPIC_EVENTS

PHYSICAL_TOPIC_COMMANDS = "platform_ai_commands"
PHYSICAL_TOPIC_EVENTS = "engine_platform_events"


def to_physical(logical_topic: str) -> str:
    """逻辑 topic → RocketMQ 物理 topic 名。"""
    return logical_topic.replace(".", "_")


def to_logical(physical_topic: str) -> str:
    """物理 topic → 契约逻辑 topic 名（仅用于日志/断言展示）。"""
    mapping = {
        PHYSICAL_TOPIC_COMMANDS: TOPIC_COMMANDS,
        PHYSICAL_TOPIC_EVENTS: TOPIC_EVENTS,
    }
    return mapping.get(physical_topic, physical_topic)


__all__ = [
    "PHYSICAL_TOPIC_COMMANDS",
    "PHYSICAL_TOPIC_EVENTS",
    "to_logical",
    "to_physical",
]