"""Memory：短期（会话窗口）与长期（可检索记忆）管理。

隔离规则：所有记忆按 (tenant, user) 分区，跨租户/跨用户检索直接不可见。
删除能力必须真实生效，不能只标记而仍被召回。
"""

from __future__ import annotations

from dataclasses import dataclass, field
from datetime import UTC, datetime

from ai_platform.core.errors import ValidationError
from ai_platform.core.identity import TrustedPrincipal


@dataclass(frozen=True, slots=True)
class Message:
    role: str
    content: str


@dataclass(slots=True)
class ShortTermMemory:
    """最近 N 条消息窗口；超限自动裁剪最旧消息。"""

    max_messages: int = 20

    def __post_init__(self) -> None:
        if self.max_messages < 1:
            raise ValidationError("MEMORY_WINDOW_INVALID", "max_messages 必须为正")

    def window(self, messages: list[Message]) -> list[Message]:
        if len(messages) <= self.max_messages:
            return list(messages)
        return messages[-self.max_messages :]


@dataclass(frozen=True, slots=True)
class MemoryRecord:
    memory_id: str
    tenant_id: int
    user_id: int
    content: str
    created_at: str


@dataclass(slots=True)
class LongTermMemory:
    """显式保存的记忆；按主体分区，支持真实删除。"""

    _records: dict[tuple[int, int, str], MemoryRecord] = field(default_factory=dict)
    max_records_per_user: int = 200

    def save(self, principal: TrustedPrincipal, memory_id: str, content: str) -> MemoryRecord:
        if not content.strip():
            raise ValidationError("MEMORY_EMPTY", "记忆内容不能为空")
        key = (principal.tenant_id, principal.user_id, memory_id)
        own = [r for k, r in self._records.items() if k[:2] == key[:2]]
        if key not in self._records and len(own) >= self.max_records_per_user:
            raise ValidationError("MEMORY_LIMIT_EXCEEDED", "记忆条数已达上限")
        record = MemoryRecord(
            memory_id=memory_id,
            tenant_id=principal.tenant_id,
            user_id=principal.user_id,
            content=content.strip(),
            created_at=datetime.now(UTC).isoformat(),
        )
        self._records[key] = record
        return record

    def list_for(self, principal: TrustedPrincipal) -> list[MemoryRecord]:
        return [
            record
            for (tenant, user, _), record in self._records.items()
            if tenant == principal.tenant_id and user == principal.user_id
        ]

    def delete(self, principal: TrustedPrincipal, memory_id: str) -> bool:
        key = (principal.tenant_id, principal.user_id, memory_id)
        return self._records.pop(key, None) is not None

    def purge_user(self, tenant_id: int, user_id: int) -> int:
        keys = [k for k in self._records if k[0] == tenant_id and k[1] == user_id]
        for key in keys:
            del self._records[key]
        return len(keys)