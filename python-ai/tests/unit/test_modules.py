"""Prompt 版本、渲染严格性；工具注册授权；记忆隔离；治理配额与脱敏。"""

from __future__ import annotations

import time

import pytest

from ai_platform.core.config import Settings
from ai_platform.core.errors import (
    BudgetExceededError,
    ConflictError,
    ForbiddenError,
    NotFoundError,
    ValidationError,
)
from ai_platform.core.identity import TrustedPrincipal, sign_assertion, verify_assertion
from ai_platform.modules.governance.service import GovernanceService, TenantQuota, redact
from ai_platform.modules.memory.store import LongTermMemory, Message, ShortTermMemory
from ai_platform.modules.prompt.registry import PromptRegistry, extract_variables, render
from ai_platform.modules.tool.approval import ApprovalTicket
from ai_platform.modules.tool.registry import ToolRisk, ToolSpec, build_default_registry

PRINCIPAL = TrustedPrincipal(tenant_id=1, user_id=100, roles=("USER",), trace_id="t-1")
OTHER = TrustedPrincipal(tenant_id=1, user_id=200, roles=("USER",), trace_id="t-2")
SECRET = "unit-test-secret-value-32bytes-min"


def settings(**overrides: object) -> Settings:
    base: dict[str, object] = {"_env_file": None, "identity_signing_secret": SECRET}
    base.update(overrides)
    return Settings(**base)  # type: ignore[arg-type]


# ------------------------------------------------------------------ prompt
def test_variables_are_extracted_once() -> None:
    assert extract_variables("{{a}} {{b}} {{a}}") == ("a", "b")


def test_render_replaces_all_occurrences() -> None:
    assert render("{{x}}-{{x}}", {"x": "1"}) == "1-1"


def test_render_rejects_missing_variable() -> None:
    with pytest.raises(ValidationError, match="缺少变量"):
        render("{{x}}", {})


def test_render_rejects_unknown_variable() -> None:
    with pytest.raises(ValidationError, match="未知变量"):
        render("{{x}}", {"x": "1", "y": "2"})


def test_prompt_versioning_and_publish() -> None:
    registry = PromptRegistry()
    registry.create(1, "rag", "RAG Prompt")
    v1 = registry.add_version(1, "rag", "问题：{{q}}")
    assert v1.version == 1 and v1.status.value == "DRAFT"
    published = registry.publish(1, "rag", 1)
    assert published.status.value == "PUBLISHED"
    assert registry.render_version(1, "rag", 1, {"q": "退款"}) == "问题：退款"


def test_identical_prompt_version_rejected() -> None:
    registry = PromptRegistry()
    registry.create(1, "p", "P")
    registry.add_version(1, "p", "same")
    with pytest.raises(ConflictError):
        registry.add_version(1, "p", "same")


def test_prompt_is_tenant_isolated() -> None:
    registry = PromptRegistry()
    registry.create(1, "p", "P")
    with pytest.raises(NotFoundError):
        registry.get(2, "p")


def test_publish_unknown_version() -> None:
    registry = PromptRegistry()
    registry.create(1, "p", "P")
    with pytest.raises(NotFoundError):
        registry.publish(1, "p", 9)


# -------------------------------------------------------------------- tool
def test_default_registry_exposes_only_read_tools_to_model() -> None:
    registry = build_default_registry()
    names = {t["name"] for t in registry.model_catalog()}
    assert names == {"search_knowledge", "current_time"}


async def test_unknown_tool_rejected() -> None:
    with pytest.raises(NotFoundError):
        await build_default_registry().execute("nope", PRINCIPAL, {})


async def test_write_tool_without_role_rejected() -> None:
    async def handler(principal: TrustedPrincipal, args: dict[str, object]) -> object:
        return {}

    registry = build_default_registry()
    registry.register(
        ToolSpec(
            name="w",
            description="写",
            risk=ToolRisk.WRITE,
            input_schema={},
            handler=handler,  # type: ignore[arg-type]
            required_role="ADMIN",
        )
    )
    with pytest.raises(ForbiddenError):
        await registry.execute("w", PRINCIPAL, {})


def _approval_ticket(action: str, args: dict[str, object]) -> ApprovalTicket:
    from datetime import UTC, datetime, timedelta

    from ai_platform.modules.tool.approval import args_hash

    return ApprovalTicket(
        approval_id="70001",
        tenant_id=1,
        user_id=9,
        tool_version_id="50002",
        action=action,
        args_hash=args_hash(args),
        nonce="nonce-7f3c9a2e4b1d",
        expiry=datetime.now(UTC) + timedelta(minutes=10),
    )


async def test_approval_required_tool_needs_token() -> None:
    async def handler(principal: TrustedPrincipal, args: dict[str, object]) -> object:
        return {"ok": True}

    registry = build_default_registry()
    registry.register(
        ToolSpec(
            name="risky",
            description="高风险",
            risk=ToolRisk.APPROVAL_REQUIRED,
            input_schema={},
            handler=handler,  # type: ignore[arg-type]
            required_role="ADMIN",
        )
    )
    admin = TrustedPrincipal(tenant_id=1, user_id=9, roles=("ADMIN",), trace_id="t")
    with pytest.raises(ForbiddenError, match="人工审批"):
        await registry.execute("risky", admin, {})
    # SEC-014：任意非空字符串不再放行（必须结构化票据）
    with pytest.raises(ForbiddenError, match="人工审批"):
        await registry.execute("risky", admin, {}, approval_ticket="ok")  # type: ignore[arg-type]
    ticket = _approval_ticket("tool:risky:execute", {})
    assert await registry.execute("risky", admin, {}, approval_ticket=ticket) == {"ok": True}


def test_write_tool_requires_role_definition() -> None:
    async def handler(principal: TrustedPrincipal, args: dict[str, object]) -> object:
        return {}

    registry = build_default_registry()
    with pytest.raises(ValidationError, match="必需角色"):
        registry.register(
            ToolSpec(
                name="bad",
                description="缺角色",
                risk=ToolRisk.WRITE,
                input_schema={},
                handler=handler,  # type: ignore[arg-type]
            )
        )


# ------------------------------------------------------------------ memory
def test_short_term_window_keeps_latest() -> None:
    memory = ShortTermMemory(max_messages=3)
    messages = [Message(role="user", content=str(i)) for i in range(5)]
    assert [m.content for m in memory.window(messages)] == ["2", "3", "4"]


def test_long_term_memory_is_user_scoped() -> None:
    memory = LongTermMemory()
    memory.save(PRINCIPAL, "m1", "偏好中文")
    assert memory.list_for(OTHER) == []
    assert len(memory.list_for(PRINCIPAL)) == 1


def test_memory_delete_is_real() -> None:
    memory = LongTermMemory()
    memory.save(PRINCIPAL, "m1", "内容")
    assert memory.delete(PRINCIPAL, "m1") is True
    assert memory.list_for(PRINCIPAL) == []
    assert memory.delete(PRINCIPAL, "m1") is False


def test_memory_empty_content_rejected() -> None:
    with pytest.raises(ValidationError):
        LongTermMemory().save(PRINCIPAL, "m1", "   ")


def test_memory_quota_enforced() -> None:
    memory = LongTermMemory(max_records_per_user=2)
    memory.save(PRINCIPAL, "a", "1")
    memory.save(PRINCIPAL, "b", "2")
    with pytest.raises(ValidationError, match="上限"):
        memory.save(PRINCIPAL, "c", "3")


# -------------------------------------------------------------- governance
def test_quota_blocks_after_limit() -> None:
    service = GovernanceService()
    service.set_quota(1, TenantQuota(max_requests_per_day=2, max_tokens_per_day=100))
    service.check_and_consume(1)
    service.check_and_consume(1)
    with pytest.raises(BudgetExceededError):
        service.check_and_consume(1)


def test_token_quota_blocks_large_request() -> None:
    service = GovernanceService()
    service.set_quota(1, TenantQuota(max_requests_per_day=10, max_tokens_per_day=50))
    with pytest.raises(BudgetExceededError):
        service.check_and_consume(1, tokens=100)


def test_audit_is_tenant_scoped() -> None:
    service = GovernanceService()
    service.audit(PRINCIPAL, "chat", "c1")
    assert len(service.audit_log(1)) == 1
    assert service.audit_log(2) == []


def test_redact_removes_email_phone_and_secret() -> None:
    text = "联系 a@b.com 或 13800138000，key=sk-abcdefgh12345"
    masked = redact(text)
    assert "a@b.com" not in masked
    assert "13800138000" not in masked
    assert "sk-abcdefgh12345" not in masked


# ---------------------------------------------------------------- identity
def test_assertion_roundtrip() -> None:
    payload = {
        "tenantId": 1,
        "userId": 2,
        "roles": ["USER"],
        "traceId": "t",
        "exp": int(time.time()),
    }
    principal = verify_assertion(sign_assertion(payload, SECRET), settings())
    assert principal.user_id == 2


def test_assertion_rejected_without_secret() -> None:
    payload = {"tenantId": 1, "userId": 2, "roles": [], "traceId": "t", "exp": int(time.time())}
    with pytest.raises(Exception, match="未配置身份签名密钥"):
        verify_assertion(sign_assertion(payload, SECRET), settings(identity_signing_secret=""))


def test_assertion_rejects_expired() -> None:
    payload = {
        "tenantId": 1,
        "userId": 2,
        "roles": [],
        "traceId": "t",
        "exp": int(time.time()) - 9999,
    }
    with pytest.raises(Exception, match="过期"):
        verify_assertion(sign_assertion(payload, SECRET), settings())