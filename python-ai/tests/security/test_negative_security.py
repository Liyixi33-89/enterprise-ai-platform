"""运行期安全反例（M0.1 卡级验收：注入旧后 ACL / 假审批反例必须被识别为 FAIL）。

## 这些反例是什么

每个测试都**断言安全要求**，曾是「已知缺陷基线」。

| 反例 | 规则 |
|---|---|
| `test_fake_approval_token_is_rejected` | `SEC-014` |
| `test_post_recall_acl_does_not_starve_authorized_docs` | `DATA-001` |

- `SEC-014`：已修复（改为结构化票据 + argsHash + 一次性消费）。
- `DATA-001`：已修复（`search(..., principal=)` 召回前过滤）。

修复后两个反例从 `xfail(strict=True)` 转为**正式断言**：任何回退都会让测试直接 FAIL。
"""
from __future__ import annotations

from datetime import UTC, datetime, timedelta

import pytest

from ai_platform.core.errors import ForbiddenError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.rag.engine import Document, Embedder, InMemoryVectorStore, RagEngine
from ai_platform.modules.tool.approval import ApprovalTicket, args_hash
from ai_platform.modules.tool.registry import ToolRegistry, ToolRisk, ToolSpec

PRINCIPAL = TrustedPrincipal(tenant_id=1, user_id=100, roles=("ADMIN",), trace_id="t-sec")


def _ticket(**overrides: object) -> ApprovalTicket:
    """构造一张结构合法的审批票据（默认匹配 PRINCIPAL + risky 工具 + 空参数）。"""
    base: dict[str, object] = {
        "approval_id": "70001",
        "tenant_id": 1,
        "user_id": 100,
        "tool_version_id": "50002",
        "action": "tool:risky:execute",
        "args_hash": args_hash({}),
        "nonce": "nonce-7f3c9a2e4b1d",
        "expiry": datetime.now(UTC) + timedelta(minutes=10),
    }
    base.update(overrides)
    return ApprovalTicket(**base)  # type: ignore[arg-type]


@pytest.mark.security
async def test_fake_approval_token_is_rejected() -> None:
    """假审批反例：任意非空字符串/裸 token 不构成批准证据（ADR-207 / SEC-014）。"""
    ran = False

    async def handler(principal: TrustedPrincipal, args: dict[str, object]) -> object:
        nonlocal ran
        ran = True
        return {"ok": True}

    registry = ToolRegistry()
    registry.register(
        ToolSpec(
            name="risky",
            description="高风险工具",
            risk=ToolRisk.APPROVAL_REQUIRED,
            input_schema={},
            handler=handler,  # type: ignore[arg-type]
            required_role="ADMIN",
        )
    )

    # 1) 无票据 → 拒
    with pytest.raises(ForbiddenError):
        await registry.execute("risky", PRINCIPAL, {})
    # 2) 任意非空字符串 → 拒（不能用「非空字符串」冒充审批）
    with pytest.raises(ForbiddenError):
        await registry.execute("risky", PRINCIPAL, {}, approval_ticket="ok")  # type: ignore[arg-type]
    # 3) 非法类型 → 拒
    with pytest.raises(ForbiddenError):
        await registry.execute("risky", PRINCIPAL, {}, approval_ticket={"ok": True})  # type: ignore[arg-type]
    assert ran is False, "handler 不应在任何假审批下执行"

    # 4) 合法结构化票据 → 放行一次
    ok = await registry.execute("risky", PRINCIPAL, {}, approval_ticket=_ticket())
    assert ok == {"ok": True}
    # 5) 同一票据重放 → 拒（一次性消费）
    with pytest.raises(ForbiddenError, match="已消费"):
        await registry.execute("risky", PRINCIPAL, {}, approval_ticket=_ticket())


@pytest.mark.security
async def test_approval_ticket_is_bound_to_args_and_expiry() -> None:
    """票据必须绑定参数哈希与过期时间：改参数/过期/跨租户/跨用户一律拒。"""
    async def handler(principal: TrustedPrincipal, args: dict[str, object]) -> object:
        return {"ok": True}

    registry = ToolRegistry()
    registry.register(
        ToolSpec(
            name="risky",
            description="高风险工具",
            risk=ToolRisk.APPROVAL_REQUIRED,
            input_schema={},
            handler=handler,  # type: ignore[arg-type]
            required_role="ADMIN",
        )
    )

    # 参数变化 → 拒（批准的是空参数，不是 {"x": 1}）
    with pytest.raises(ForbiddenError, match="参数"):
        await registry.execute("risky", PRINCIPAL, {"x": 1}, approval_ticket=_ticket())

    # 已过期 → 拒
    with pytest.raises(ForbiddenError, match="过期"):
        await registry.execute(
            "risky", PRINCIPAL, {},
            approval_ticket=_ticket(expiry=datetime.now(UTC) - timedelta(seconds=1)),
        )

    # 跨租户 → 拒
    with pytest.raises(ForbiddenError, match="租户"):
        await registry.execute("risky", PRINCIPAL, {}, approval_ticket=_ticket(tenant_id=2))

    # 跨用户 → 拒
    with pytest.raises(ForbiddenError, match="用户"):
        await registry.execute("risky", PRINCIPAL, {}, approval_ticket=_ticket(user_id=999))

    # 动作不匹配 → 拒
    with pytest.raises(ForbiddenError, match="动作"):
        await registry.execute(
            "risky", PRINCIPAL, {},
            approval_ticket=_ticket(action="tool:other:execute"),
        )


@pytest.mark.security
async def test_post_recall_acl_does_not_starve_authorized_docs() -> None:
    """后置 ACL 反例：受限文档不得挤占候选池而挤掉授权文档（ADR-210 / DATA-001）。"""
    rag = RagEngine(
        InMemoryVectorStore(), Embedder(dimensions=8),
        min_score=0.0, context_char_budget=4000,
    )
    # 6 个受限文档（ACL 只给 USER:999），内容 = 查询 → 向量相似度 1.0（最高分）
    for i in range(6):
        await rag.ingest(
            Document(
                document_id=f"restricted-{i}",
                tenant_id=1,
                title=f"restricted-{i}",
                content="退款政策",
                acl_subjects=frozenset({"USER:999"}),
            )
        )
    # 1 个授权文档（ACL 给 USER:100），内容更长 → 相似度低于受限文档
    await rag.ingest(
        Document(
            document_id="authorized",
            tenant_id=1,
            title="authorized",
            content="退款政策 说明 附加 文本 内容 更多 字符 用于 降低 向量 相似度",
            acl_subjects=frozenset({"USER:100"}),
        )
    )

    result = await rag.retrieve(
        TrustedPrincipal(tenant_id=1, user_id=100, roles=("USER",), trace_id="t"),
        "退款政策", top_k=2,
    )

    # 安全要求：授权文档必须可见，且不得出现任何受限文档
    assert [e.document_id for e in result.evidences] == ["authorized"]