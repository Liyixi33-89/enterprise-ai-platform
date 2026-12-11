"""SQLAlchemy 2.x 声明式模型：平台元数据主库（PostgreSQL + pgvector）。

说明：
- 这里定义的是表结构与约束，不代表已执行迁移；迁移见 migrations/。
- 向量列在 pgvector 环境使用 Vector 类型；SQLite 测试环境退化为 JSON 文本。
- 所有业务表按 tenant_id 隔离，禁止跨租户查询。
"""

from __future__ import annotations

from datetime import UTC, datetime

from sqlalchemy import DateTime, ForeignKey, Index, Integer, String, Text, UniqueConstraint
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, relationship


def _now() -> datetime:
    return datetime.now(UTC)


class Base(DeclarativeBase):
    pass


class TenantScopedMixin:
    tenant_id: Mapped[int] = mapped_column(Integer, nullable=False, index=True)


class Provider(Base, TenantScopedMixin):
    __tablename__ = "ai_provider"
    __table_args__ = (UniqueConstraint("tenant_id", "code", name="uk_provider_code"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    code: Mapped[str] = mapped_column(String(64), nullable=False)
    kind: Mapped[str] = mapped_column(String(32), nullable=False)
    base_url: Mapped[str | None] = mapped_column(String(512))
    # 仅存密文引用，密钥本体在外部秘密服务
    secret_ref: Mapped[str | None] = mapped_column(String(255))
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="ACTIVE")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=_now)


class Model(Base, TenantScopedMixin):
    __tablename__ = "ai_model"
    __table_args__ = (UniqueConstraint("tenant_id", "provider_id", "name", name="uk_model"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    provider_id: Mapped[int] = mapped_column(ForeignKey("ai_provider.id"), nullable=False)
    name: Mapped[str] = mapped_column(String(128), nullable=False)
    kind: Mapped[str] = mapped_column(String(32), nullable=False)
    context_window: Mapped[int] = mapped_column(Integer, default=8192)
    supports_tools: Mapped[bool] = mapped_column(Integer, default=0)
    status: Mapped[str] = mapped_column(String(16), default="ACTIVE")


class Prompt(Base, TenantScopedMixin):
    __tablename__ = "ai_prompt"
    __table_args__ = (UniqueConstraint("tenant_id", "prompt_key", name="uk_prompt_key"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    prompt_key: Mapped[str] = mapped_column(String(64), nullable=False)
    name: Mapped[str] = mapped_column(String(128), nullable=False)
    versions: Mapped[list[PromptVersion]] = relationship(back_populates="prompt")


class PromptVersion(Base):
    __tablename__ = "ai_prompt_version"
    __table_args__ = (UniqueConstraint("prompt_id", "version", name="uk_prompt_version"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    prompt_id: Mapped[int] = mapped_column(ForeignKey("ai_prompt.id"), nullable=False)
    version: Mapped[int] = mapped_column(Integer, nullable=False)
    template: Mapped[str] = mapped_column(Text, nullable=False)
    status: Mapped[str] = mapped_column(String(16), default="DRAFT")
    published_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    prompt: Mapped[Prompt] = relationship(back_populates="versions")


class KnowledgeBase(Base, TenantScopedMixin):
    __tablename__ = "ai_knowledge_base"
    __table_args__ = (UniqueConstraint("tenant_id", "kb_key", name="uk_kb_key"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    kb_key: Mapped[str] = mapped_column(String(64), nullable=False)
    name: Mapped[str] = mapped_column(String(128), nullable=False)
    embedding_model: Mapped[str] = mapped_column(String(128), nullable=False)
    status: Mapped[str] = mapped_column(String(16), default="ACTIVE")


class Document(Base):
    __tablename__ = "ai_document"
    __table_args__ = (UniqueConstraint("kb_id", "document_key", name="uk_document_key"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    kb_id: Mapped[int] = mapped_column(ForeignKey("ai_knowledge_base.id"), nullable=False)
    tenant_id: Mapped[int] = mapped_column(Integer, nullable=False, index=True)
    document_key: Mapped[str] = mapped_column(String(64), nullable=False)
    title: Mapped[str] = mapped_column(String(255), nullable=False)
    status: Mapped[str] = mapped_column(String(16), default="READY")


class DocumentChunk(Base):
    __tablename__ = "ai_document_chunk"
    __table_args__ = (
        UniqueConstraint("document_id", "chunk_index", name="uk_chunk_index"),
        Index("ix_chunk_tenant", "tenant_id"),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    document_id: Mapped[int] = mapped_column(ForeignKey("ai_document.id"), nullable=False)
    tenant_id: Mapped[int] = mapped_column(Integer, nullable=False)
    chunk_index: Mapped[int] = mapped_column(Integer, nullable=False)
    content: Mapped[str] = mapped_column(Text, nullable=False)
    # pgvector 环境替换为 Vector(dim)；此处保留 JSON 文本以兼容测试
    embedding: Mapped[str | None] = mapped_column(Text)


class Agent(Base, TenantScopedMixin):
    __tablename__ = "ai_agent"
    __table_args__ = (UniqueConstraint("tenant_id", "agent_key", name="uk_agent_key"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    agent_key: Mapped[str] = mapped_column(String(64), nullable=False)
    name: Mapped[str] = mapped_column(String(128), nullable=False)
    status: Mapped[str] = mapped_column(String(16), default="DRAFT")


class Conversation(Base, TenantScopedMixin):
    __tablename__ = "ai_conversation"
    __table_args__ = (Index("ix_conversation_user", "tenant_id", "user_id"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(Integer, nullable=False)
    title: Mapped[str] = mapped_column(String(255), default="")
    status: Mapped[str] = mapped_column(String(16), default="ACTIVE")


class Message(Base):
    __tablename__ = "ai_message"
    __table_args__ = (Index("ix_message_conversation", "conversation_id", "seq"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    conversation_id: Mapped[int] = mapped_column(ForeignKey("ai_conversation.id"), nullable=False)
    tenant_id: Mapped[int] = mapped_column(Integer, nullable=False)
    seq: Mapped[int] = mapped_column(Integer, nullable=False)
    role: Mapped[str] = mapped_column(String(16), nullable=False)
    content: Mapped[str] = mapped_column(Text, nullable=False)


class AgentRunRecord(Base, TenantScopedMixin):
    __tablename__ = "ai_agent_run"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    run_id: Mapped[str] = mapped_column(String(64), unique=True, nullable=False)
    agent_key: Mapped[str] = mapped_column(String(64), nullable=False)
    user_id: Mapped[int] = mapped_column(Integer, nullable=False)
    status: Mapped[str] = mapped_column(String(16), nullable=False)
    error: Mapped[str | None] = mapped_column(String(512))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=_now)


class UsageRecordRow(Base, TenantScopedMixin):
    __tablename__ = "ai_usage_record"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    model: Mapped[str] = mapped_column(String(128), nullable=False)
    input_tokens: Mapped[int] = mapped_column(Integer, default=0)
    output_tokens: Mapped[int] = mapped_column(Integer, default=0)
    cost: Mapped[str] = mapped_column(String(32), default="0")
    at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=_now)


class AuditLogRow(Base, TenantScopedMixin):
    __tablename__ = "ai_audit_log"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(Integer, nullable=False)
    action: Mapped[str] = mapped_column(String(64), nullable=False)
    resource: Mapped[str] = mapped_column(String(128), nullable=False)
    trace_id: Mapped[str] = mapped_column(String(64), default="")
    at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=_now)