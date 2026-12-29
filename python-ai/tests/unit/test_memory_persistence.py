"""Memory 持久化（私有隔离 + 真实删除）单测（M6.2；PRD-09 §记忆隔离与删除）。"""

from __future__ import annotations

import pytest
from sqlalchemy.engine import Engine

from ai_platform.core.config import Settings
from ai_platform.core.errors import ValidationError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.infrastructure.db.memory_repository import SqlAlchemyMemoryStore
from ai_platform.infrastructure.db.session import create_db_engine, init_schema, session_factory


@pytest.fixture()
def engine() -> Engine:
    settings = Settings(environment="test", database_url="sqlite+pysqlite:///:memory:",
                        _env_file=None)  # type: ignore[call-arg]
    eng = create_db_engine(settings)
    init_schema(eng, settings)
    yield eng
    eng.dispose()


def _store(engine: Engine) -> SqlAlchemyMemoryStore:
    return SqlAlchemyMemoryStore(session_factory(engine))


def _principal(tenant: int = 1, user: int = 100) -> TrustedPrincipal:
    return TrustedPrincipal(tenant_id=tenant, user_id=user, roles=("USER",), trace_id="t")


def test_save_and_list_are_user_scoped(engine: Engine) -> None:
    store = _store(engine)
    store.save(_principal(1, 100), "m1", "偏好中文")
    store.save(_principal(1, 200), "m2", "别的用户")
    store.save(_principal(2, 100), "m3", "别的租户")

    assert [m.memory_id for m in store.list_for(_principal(1, 100))] == ["m1"]
    assert [m.memory_id for m in store.list_for(_principal(1, 200))] == ["m2"]
    assert [m.memory_id for m in store.list_for(_principal(2, 100))] == ["m3"]


def test_delete_is_real_and_removes_from_list(engine: Engine) -> None:
    store = _store(engine)
    store.save(_principal(), "m1", "会被删除")
    assert store.delete(_principal(), "m1") is True
    assert store.list_for(_principal()) == []
    # 再删一次（已不存在）返回 False
    assert store.delete(_principal(), "m1") is False
    # 其他用户看不出变化
    store.save(_principal(1, 200), "m2", "保留")
    assert [m.memory_id for m in store.list_for(_principal(1, 200))] == ["m2"]


def test_delete_is_tenant_and_user_isolated(engine: Engine) -> None:
    store = _store(engine)
    store.save(_principal(1, 100), "m1", "内容")
    # 其他用户/租户删不掉
    assert store.delete(_principal(1, 200), "m1") is False
    assert store.delete(_principal(2, 100), "m1") is False
    assert [m.memory_id for m in store.list_for(_principal(1, 100))] == ["m1"]


def test_save_overwrites_same_memory_id(engine: Engine) -> None:
    store = _store(engine)
    store.save(_principal(), "m1", "旧内容")
    store.save(_principal(), "m1", "新内容")
    items = store.list_for(_principal())
    assert len(items) == 1
    assert items[0].content == "新内容"


def test_empty_content_rejected(engine: Engine) -> None:
    store = _store(engine)
    with pytest.raises(ValidationError):
        store.save(_principal(), "m1", "   ")


def test_quota_enforced(engine: Engine) -> None:
    store = SqlAlchemyMemoryStore(session_factory(engine), max_records_per_user=2)
    store.save(_principal(), "m1", "a")
    store.save(_principal(), "m2", "b")
    with pytest.raises(ValidationError):
        store.save(_principal(), "m3", "c")
    # 覆盖已有 memory_id 不受配额限制
    store.save(_principal(), "m1", "a2")


def test_purge_user_removes_only_that_user(engine: Engine) -> None:
    store = _store(engine)
    store.save(_principal(1, 100), "m1", "a")
    store.save(_principal(1, 100), "m2", "b")
    store.save(_principal(1, 200), "m3", "c")
    assert store.purge_user(1, 100) == 2
    assert store.list_for(_principal(1, 100)) == []
    assert [m.memory_id for m in store.list_for(_principal(1, 200))] == ["m3"]


def test_deleted_memory_not_returned_after_save_again(engine: Engine) -> None:
    store = _store(engine)
    store.save(_principal(), "m1", "a")
    store.delete(_principal(), "m1")
    store.save(_principal(), "m1", "b")
    items = store.list_for(_principal())
    assert len(items) == 1
    assert items[0].content == "b"
