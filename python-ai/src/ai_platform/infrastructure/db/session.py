"""数据库会话与引擎装配。

## 建表策略（重要）

`create_all()` **只在测试环境**允许（`DB-010` §17：禁止生产环境依靠
SQLAlchemy `create_all()` 作为正式数据库迁移机制）。

| 环境 | 建表方式 |
|---|---|
| `test` | `create_all()`（SQLite 内存库，无外部依赖） |
| `local` / `staging` / `prod` | **仅 Alembic**：`alembic upgrade head` |

非测试环境调用 `init_schema()` 会直接抛错，避免误用。
"""

from __future__ import annotations

from collections.abc import Iterator
from contextlib import contextmanager

from sqlalchemy import create_engine
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session, sessionmaker

from ai_platform.core.config import Settings
from ai_platform.infrastructure.db.models import Base, assert_no_platform_tables


def create_db_engine(settings: Settings) -> Engine:
    url = settings.database_url
    if url.startswith("sqlite"):
        from sqlalchemy.pool import StaticPool

        return create_engine(
            url,
            echo=settings.database_echo,
            future=True,
            connect_args={"check_same_thread": False},
            poolclass=StaticPool,
        )
    return create_engine(url, echo=settings.database_echo, future=True, pool_pre_ping=True)


def init_schema(engine: Engine, settings: Settings) -> None:
    """建表 —— **仅测试环境**可用。

    Args:
        engine: 目标引擎。
        settings: 用于判定 `environment`。

    Raises:
        RuntimeError: 非 `test` 环境调用时抛出，提示改用 Alembic。
        RuntimeError: 模型含平台库表（M3 违规）时抛出。
    """
    if settings.environment != "test":
        raise RuntimeError(
            "init_schema() 仅限测试环境（DB-010 §17：禁止生产 create_all）。"
            f"当前 environment={settings.environment!r}；正式环境请执行 `alembic upgrade head`。"
        )

    # M3 自检：确保没有误把 platform_db 的表加进模型
    assert_no_platform_tables()

    # SQLite 不支持 JSONB / UUID 原生类型，先降级
    if engine.dialect.name == "sqlite":
        from ai_platform.infrastructure.db.models import _adapt_for_sqlite

        _adapt_for_sqlite()

    Base.metadata.create_all(engine)


def session_factory(engine: Engine) -> sessionmaker[Session]:
    return sessionmaker(bind=engine, expire_on_commit=False, future=True)


@contextmanager
def session_scope(factory: sessionmaker[Session]) -> Iterator[Session]:
    session = factory()
    try:
        yield session
        session.commit()
    except Exception:
        session.rollback()
        raise
    finally:
        session.close()