"""API 请求/响应模型。校验在入口完成，业务层只接收合法结构。"""

from __future__ import annotations

from datetime import datetime
from typing import Any, Literal

from pydantic import BaseModel, Field


class ChatIn(BaseModel):
    message: str = Field(min_length=1, max_length=4000)
    conversation_id: str | None = Field(default=None, max_length=64)
    model: str | None = Field(default=None, max_length=128)


class MessageOut(BaseModel):
    role: str
    content: str


class UsageOut(BaseModel):
    input_tokens: int
    output_tokens: int
    total: int


class ChatOut(BaseModel):
    run_id: str
    status: str
    answer: str | None
    steps: list[dict[str, Any]]
    usage: UsageOut | None = None
    error: str | None = None


class RagQueryIn(BaseModel):
    query: str = Field(min_length=1, max_length=2000)
    top_k: int = Field(default=5, ge=1, le=20)


class EvidenceOut(BaseModel):
    evidence_id: str
    chunk_id: str
    document_id: str
    title: str
    content: str
    score: float


class RagQueryOut(BaseModel):
    query: str
    evidences: list[EvidenceOut]
    context: str
    truncated: bool


class DocumentIn(BaseModel):
    document_key: str = Field(min_length=1, max_length=64)
    title: str = Field(min_length=1, max_length=255)
    content: str = Field(min_length=1, max_length=200_000)
    strategy: Literal["FIXED", "PARAGRAPH"] = "FIXED"
    acl_subjects: list[str] = Field(default_factory=list, max_length=50)


class DocumentOut(BaseModel):
    document_key: str
    chunks: int


class PromptCreateIn(BaseModel):
    prompt_key: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=128)


class PromptVersionIn(BaseModel):
    template: str = Field(min_length=1, max_length=20_000)


class PromptRenderIn(BaseModel):
    version: int = Field(ge=1)
    values: dict[str, str] = Field(default_factory=dict)


class PromptRenderOut(BaseModel):
    version: int
    rendered: str


class ToolOut(BaseModel):
    name: str
    description: str
    risk: str
    schema_: dict[str, Any] = Field(alias="schema")


class ApprovalTicketIn(BaseModel):
    """结构化审批票据（字段对齐 contracts/security/approval-ticket.schema.json）。

    ⚠️ SEC-014 / ADR-207：不接受裸字符串 token；必须提供结构化票据，
    由 Python 校验 tenant/user/action/argsHash/expiry/nonce 并一次性消费。
    """

    approval_id: str = Field(min_length=1, max_length=20, pattern="^[1-9][0-9]*$")
    tenant_id: int
    user_id: int
    tool_version_id: str = Field(min_length=1, max_length=20)
    action: str = Field(min_length=1, max_length=64)
    args_hash: str = Field(pattern="^[0-9a-f]{64}$")
    nonce: str = Field(min_length=8, max_length=128)
    expiry: datetime
    signature: str = Field(default="", max_length=256)


class ToolExecuteIn(BaseModel):
    arguments: dict[str, Any] = Field(default_factory=dict)
    approval_ticket: ApprovalTicketIn | None = None


class WorkflowRunIn(BaseModel):
    instance_id: str = Field(min_length=1, max_length=64)
    inputs: dict[str, Any] = Field(default_factory=dict)


class MemoryIn(BaseModel):
    memory_id: str = Field(min_length=1, max_length=64)
    content: str = Field(min_length=1, max_length=4000)


class HealthOut(BaseModel):
    status: str
    models: int
    java_bridge: str = "not-configured"