"""Memory 持久化仓储（ai_engine_db.memory_record；PRD-09 §记忆隔离与删除；M6.2）。

隔离规则：
- 所有记忆按 (tenant_id, user_id) 分区；跨租户/跨用户不可见（SQL 条件强制）。
- 删除必须真实生效：删除后 ``memory_status='DELETED'`` 且 content 被清空，
  查询永不返回（不能只标记而仍被召回）。

⚠️ 本模块只做 SQLAlchemy 映射，不承载业务流程（分层：infrastructure 不依赖 modules）。
"""

from __future__ import annotations

import hashlib
import json
from dataclasses import dataclass
from datetime import UTC, datetime
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session, sessionmaker

from ai_platform.infrastructure.db.models import MemoryRecord as MemoryRow


@dataclass(frozen=True, slots=True)
class MemoryItem:
    """记忆条目视图（对外只暴露稳定字段）。"""

    memory_id: str
    tenant_id: int
    user_id: int
    content: str
    created_at: str


def _canonical_hash(content: str) -> str:
    body = json.dumps({"text": content}, sort_keys=True, separators=(",", ":"),
                      ensure_ascii=False)
    return hashlib.sha256(body.encode("utf-8")).hexdigest()


class SqlAlchemyMemoryStore:
    """memory_record 的 SQLAlchemy 实现（与内存版 LongTermMemory 同签名）。"""

    def __init__(self, factory: sessionmaker[Session], *,
                 max_records_per_user: int = 200) -> None:
        self._factory = factory
        self._max_records_per_user = max_records_per_user

    # ------------------------------------------------------------------ save

    def save(self, principal: Any, memory_id: str, content: str) -> MemoryItem:
        if not content.strip():
            from ai_platform.core.errors import ValidationError

            raise ValidationError("MEMORY_EMPTY", "记忆内容不能为空")
        text = content.strip()
        tenant_id = int(principal.tenant_id)
        user_id = int(principal.user_id)
        now = datetime.now(UTC)
        with self._factory() as session:
            active = session.scalars(
                select(MemoryRow).where(
                    MemoryRow.tenant_id == tenant_id,
                    MemoryRow.user_id == user_id,
                    MemoryRow.memory_status == "ACTIVE",
                )
            ).all()
            existing = next(
                (r for r in active if self._memory_id(r) == memory_id), None
            )
            if existing is not None:
                existing.content = {"memory_id": memory_id, "text": text}
                existing.content_hash = _canonical_hash(text)
                existing.updated_at = now
                session.commit()
                return self._item(existing)
            own_count = len(active)
            if own_count >= self._max_records_per_user:
                from ai_platform.core.errors import ValidationError

                raise ValidationError("MEMORY_LIMIT_EXCEEDED", "记忆条数已达上限")
            row_id = self._next_id(session)
            session.add(
                MemoryRow(
                    id=row_id,
                    tenant_id=tenant_id,
                    context_id=None,
                    user_id=user_id,
                    memory_type="EXPLICIT",
                    content={"memory_id": memory_id, "text": text},
                    content_hash=_canonical_hash(text),
                    memory_status="ACTIVE",
                    created_at=now,
                    updated_at=now,
                )
            )
            session.commit()
            return MemoryItem(memory_id=memory_id, tenant_id=tenant_id, user_id=user_id,
                              content=text, created_at=now.isoformat())

    # ------------------------------------------------------------------ read

    def list_for(self, principal: Any) -> list[MemoryItem]:
        tenant_id = int(principal.tenant_id)
        user_id = int(principal.user_id)
        with self._factory() as session:
            rows = session.scalars(
                select(MemoryRow)
                .where(
                    MemoryRow.tenant_id == tenant_id,
                    MemoryRow.user_id == user_id,
                    MemoryRow.memory_status == "ACTIVE",
                )
                .order_by(MemoryRow.id)
            ).all()
        return [self._item(r) for r in rows]

    # ---------------------------------------------------------------- delete

    def delete(self, principal: Any, memory_id: str) -> bool:
        """真实删除：状态 DELETED + 清空 content（删除后不可再被召回）。"""
        tenant_id = int(principal.tenant_id)
        user_id = int(principal.user_id)
        now = datetime.now(UTC)
        with self._factory() as session:
            active = session.scalars(
                select(MemoryRow).where(
                    MemoryRow.tenant_id == tenant_id,
                    MemoryRow.user_id == user_id,
                    MemoryRow.memory_status == "ACTIVE",
                )
            ).all()
            row = next((r for r in active if self._memory_id(r) == memory_id), None)
            if row is None:
                return False
            row.memory_status = "DELETED"
            row.content = {"deleted": True}
            row.content_hash = _canonical_hash("")
            row.updated_at = now
            session.commit()
            return True

    def purge_user(self, tenant_id: int, user_id: int) -> int:
        """清理某用户的全部记忆（返回被清理条数）。"""
        now = datetime.now(UTC)
        with self._factory() as session:
            rows = session.scalars(
                select(MemoryRow).where(
                    MemoryRow.tenant_id == tenant_id,
                    MemoryRow.user_id == user_id,
                    MemoryRow.memory_status == "ACTIVE",
                )
            ).all()
            for row in rows:
                row.memory_status = "DELETED"
                row.content = {"deleted": True}
                row.content_hash = _canonical_hash("")
                row.updated_at = now
            session.commit()
            return len(rows)

    # --------------------------------------------------------------- helpers

    @staticmethod
    def _memory_id(row: MemoryRow) -> str:
        content = row.content if isinstance(row.content, dict) else {}
        return str(content.get("memory_id", ""))

    @staticmethod
    def _item(row: MemoryRow) -> MemoryItem:
        content = row.content if isinstance(row.content, dict) else {}
        return MemoryItem(
            memory_id=str(content.get("memory_id", "")),
            tenant_id=int(row.tenant_id),
            user_id=int(row.user_id),
            content=str(content.get("text", "")),
            created_at=row.created_at.isoformat() if row.created_at else "",
        )

    @staticmethod
    def _next_id(session: Session) -> int:
        current = session.scalars(select(MemoryRow.id).order_by(MemoryRow.id.desc())).first()
        return 1 if current is None else int(current) + 1


def build_memory_store(engine: Any) -> SqlAlchemyMemoryStore:
    from ai_platform.infrastructure.db.session import session_factory

    return SqlAlchemyMemoryStore(session_factory(engine))


__all__ = ["MemoryItem", "SqlAlchemyMemoryStore", "build_memory_store"]
