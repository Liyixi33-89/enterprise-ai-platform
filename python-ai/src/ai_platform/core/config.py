"""配置：全部来自环境变量，禁止硬编码密钥与外部地址。"""

from __future__ import annotations

from functools import lru_cache
from typing import Literal

from pydantic import Field, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """平台运行时配置。

    密钥只能来自环境变量或秘密注入；本对象不落盘、不写日志。
    """

    model_config = SettingsConfigDict(
        env_prefix="AI_",
        env_file=".env",
        env_file_encoding="utf-8",
        extra="forbid",
    )

    environment: Literal["local", "test", "staging", "prod"] = "local"
    service_name: str = "enterprise-ai-platform"
    api_prefix: str = "/api/v1/ai"
    cors_allow_origins: list[str] = Field(default_factory=list)

    # 平台元数据主库（PostgreSQL + pgvector）
    database_url: str = "postgresql+psycopg://ai:ai@127.0.0.1:5432/ai_platform"
    database_echo: bool = False

    # 身份：前端不可自证身份，必须以签名断言或受信任网关注入
    identity_signing_secret: str = ""
    identity_max_skew_seconds: int = Field(default=300, gt=0, le=3600)
    # 未启用断言时用于本地开发；生产必须关闭
    allow_anonymous_local: bool = False

    # 服务身份（Java→Python 内部 API；CONTRACT-003 §10；mTLS 未落地前的 HMAC 过渡方案）
    service_identity_secret: str = ""
    service_identity_max_skew_seconds: int = Field(default=300, gt=0, le=3600)

    # RocketMQ 5.x gRPC Proxy 端点（命令/事实 topic；CONTRACT-001 §4.2）。
    # 留空 = 不启用 MQ（命令经受控 HTTP 补报；事实经 OutboxHttpTransport）。
    mq_endpoint: str = ""

    # 模型网关
    model_default_provider: str = "none"
    model_timeout_seconds: float = Field(default=30.0, gt=0, le=300)
    model_max_retries: int = Field(default=2, ge=0, le=5)
    model_default_chat: str = "gpt-4o-mini"
    model_default_embedding: str = "text-embedding-3-small"

    # Agent 执行预算
    agent_max_iterations: int = Field(default=8, ge=1, le=20)
    agent_max_tool_calls: int = Field(default=10, ge=0, le=50)
    agent_max_duration_seconds: float = Field(default=120.0, gt=0, le=900)

    # RAG
    rag_top_k_default: int = Field(default=5, ge=1, le=20)
    rag_min_score: float = Field(default=0.2, ge=0.0, le=1.0)
    rag_embedding_dimensions: int = Field(default=8, ge=1, le=4096)

    @field_validator("database_url")
    @classmethod
    def _require_known_backend(cls, value: str) -> str:
        allowed = ("postgresql+psycopg://", "postgresql://", "sqlite+pysqlite://", "sqlite://")
        if not value.startswith(allowed):
            raise ValueError("database_url must target postgresql or sqlite")
        return value

    @property
    def has_identity_secret(self) -> bool:
        return bool(self.identity_signing_secret)

    @property
    def has_service_identity_secret(self) -> bool:
        return bool(self.service_identity_secret)


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    """进程级单例；测试用 ``get_settings.cache_clear()`` 重置。"""
    return Settings()