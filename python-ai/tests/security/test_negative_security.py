"""运行期安全反例（M0.1 卡级验收：注入旧后 ACL / 假审批反例必须能被识别为 FAIL）。

## 这些反例是什么

每个测试都**断言安全要求**（例如「任意非空审批 token 必须被拒」）。当原型仍存在
已知缺陷时，断言会失败——因此用 `xfail(strict=True)` 收录为**已知缺陷基线**：

- 正常跑：`xfailed`（不阻断 CI，但缺陷被登记在案）；
- 若缺陷被修复：pytest 报 `XPASS(strict)` 失败，提醒把该反例转为正式正向断言；
- 若反例失效（断言被弱化）：也会暴露。

## 当前登记的两类缺陷（见 docs/02-系统架构/现状与迁移.md §2）

| 反例 | 规则 |
|---|---|
| `test_fake_approval_token_is_rejected` | `SEC-014` |
| `test_post_recall_acl_does_not_starve_authorized_docs` | `DATA-001` |

缺陷说明：

- **SEC-014**：`ToolRegistry.execute` 只检查 `approval_token` 非空，任意非空字符串即放行
  （无一次性 CAS 消费与绑定校验）。
- **DATA-001**：`RagEngine.retrieve` 先取 `top_k*3` 候选再 `visible_to` 过滤（后置 ACL）；
  受限文档占满候选池时会挤掉授权文档。
"""

from __future__ import annotations

import pytest

from ai_platform.core.errors import ForbiddenError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.rag.engine import Document, Embedder, InMemoryVectorStore, RagEngine
from ai_platform.modules.tool.registry import ToolRegistry, ToolRisk, ToolSpec

PRINCIPAL = TrustedPrincipal(tenant_id=1, user_id=100, roles=("ADMIN",), trace_id="t-sec")


@pytest.mark.security
@pytest.mark.xfail(
    strict=True,
    reason="已知缺陷 SEC-014：ToolRegistry 只判 approval_token 非空，任意非空字符串放行"
    "（非一次性 CAS 消费）",
)
async def test_fake_approval_token_is_rejected() -> None:
    """假审批反例：任意非空 token 不应构成批准证据（ADR-207 / SEC-014）。"""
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

    # 安全要求：伪造的任意非空字符串必须被拒，且不得执行 handler
    with pytest.raises(ForbiddenError):
        await registry.execute("risky", PRINCIPAL, {}, approval_token="ok")
    assert ran is False, "handler 不应在假审批下执行"


@pytest.mark.security
@pytest.mark.xfail(
    strict=True,
    reason="已知缺陷 DATA-001：RagEngine 先取 top_k*3 候选再 visible_to 过滤（后置 ACL），"
    "受限文档挤占候选池",
)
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