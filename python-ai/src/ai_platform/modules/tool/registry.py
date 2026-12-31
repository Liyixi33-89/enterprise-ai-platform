"""工具注册：READ / WRITE / APPROVAL_REQUIRED 三级授权。

模型只能看到 READ 工具；WRITE 需显式角色；高风险需审批令牌。
所有工具接收已校验的 principal 与参数 dict，不接触原始请求。
"""

from __future__ import annotations

from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from enum import StrEnum
from typing import Any, Protocol

from ai_platform.core.errors import ForbiddenError, NotFoundError, ValidationError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.tool.approval import (
    ApprovalLedger,
    ApprovalTicket,
    verify_ticket,
)
from ai_platform.modules.tool.schema import validate_args


class ToolRisk(StrEnum):
    READ = "READ"
    WRITE = "WRITE"
    APPROVAL_REQUIRED = "APPROVAL_REQUIRED"


# P1 未交付类型（M7.1 禁入口；P0范围边界-PRD-FIX-004 N-08/N-09）：
# MCP 与只读 SQL 模板（DATABASE_QUERY）在 P1 交付前禁止注册与执行。
P1_PENDING_TOOL_TYPES = frozenset({"MCP", "DATABASE_QUERY"})


@dataclass(frozen=True, slots=True)
class ToolSpec:
    name: str
    description: str
    risk: ToolRisk
    input_schema: dict[str, Any]
    handler: Callable[[TrustedPrincipal, dict[str, Any]], Awaitable[Any]]
    required_role: str | None = None
    tool_type: str = "INTERNAL_SERVICE"


class ToolHandler(Protocol):
    async def __call__(self, principal: TrustedPrincipal, args: dict[str, Any]) -> Any: ...


def _require_str(args: dict[str, Any], key: str, max_length: int = 64) -> str:
    value = args.get(key)
    if not isinstance(value, str) or not value.strip():
        raise ValidationError("TOOL_ARG_INVALID", f"参数 {key} 必须是非空字符串")
    if len(value) > max_length:
        raise ValidationError("TOOL_ARG_INVALID", f"参数 {key} 超长")
    return value.strip()


class ToolRegistry:
    def __init__(self) -> None:
        self._tools: dict[str, ToolSpec] = {}
        self._approvals = ApprovalLedger()

    def register(self, spec: ToolSpec) -> None:
        if spec.name in self._tools:
            raise ValidationError("TOOL_DUPLICATE", f"工具 {spec.name} 已注册")
        # P1 禁入口（M7.1）：MCP / 只读 SQL 模板未交付前禁止注册（不得静默降级）
        if spec.tool_type in P1_PENDING_TOOL_TYPES:
            raise ValidationError(
                "AGENT_TOOL_TYPE_NOT_AVAILABLE",
                f"工具类型 {spec.tool_type} 尚未交付（P1 禁入口）",
            )
        if spec.risk is not ToolRisk.READ and spec.required_role is None:
            raise ValidationError("TOOL_ROLE_REQUIRED", f"{spec.name} 缺少必需角色")
        self._tools[spec.name] = spec

    def get(self, name: str) -> ToolSpec:
        spec = self._tools.get(name)
        if spec is None:
            raise NotFoundError("TOOL_NOT_FOUND", f"工具 {name} 未注册")
        return spec

    def catalog(self) -> list[dict[str, Any]]:
        """返回给管理端/前端的安全目录，不含 handler。"""
        return [
            {
                "name": s.name,
                "description": s.description,
                "risk": s.risk.value,
                "schema": s.input_schema,
            }
            for s in self._tools.values()
        ]

    def model_catalog(self, *, allowed: set[str] | None = None) -> list[dict[str, Any]]:
        """只向模型暴露只读工具。

        ⚠️ ``allowed`` = AgentVersion 绑定集合（Java 下发）。绑定之外的工具不暴露，
        即「授权交集」的一部分（CONTRACT-005 §10.3 / Agent 工具设计 §1）。
        """
        return [
            {"name": s.name, "description": s.description, "input_schema": s.input_schema}
            for s in self._tools.values()
            if s.risk is ToolRisk.READ and (allowed is None or s.name in allowed)
        ]

    def bound_tools(self, bound: set[str]) -> list[ToolSpec]:
        """返回 AgentVersion 绑定集合内的已注册工具（供模型目录与执行前校验）。"""
        return [s for name, s in self._tools.items() if name in bound]

    async def execute(
        self,
        name: str,
        principal: TrustedPrincipal,
        args: dict[str, Any],
        *,
        approval_ticket: ApprovalTicket | None = None,
    ) -> Any:
        """执行工具。

        ⚠️ SEC-014 / ADR-207：高风险的 APPROVAL_REQUIRED 工具**只接受结构化
        ApprovalTicket**（校验 tenant/user/action/argsHash/expiry/nonce 并一次性消费）；
        任意非空字符串、裸 token 一律拒绝（「非空字符串绝不放行」）。
        """
        spec = self.get(name)
        # DB-006 §9.3 / CONTRACT-005：运行时必须校验实际输入
        validate_args(spec.input_schema, args)
        if spec.risk is ToolRisk.READ:
            return await spec.handler(principal, args)
        if spec.risk is ToolRisk.WRITE:
            if spec.required_role and not principal.has_role(spec.required_role):
                raise ForbiddenError(f"工具 {name} 需要角色 {spec.required_role}")
            return await spec.handler(principal, args)

        # APPROVAL_REQUIRED：结构化票据 + 绑定校验 + 一次性消费
        if approval_ticket is None or not isinstance(approval_ticket, ApprovalTicket):
            raise ForbiddenError(f"工具 {name} 需要人工审批（须提供结构化审批票据）")
        if spec.required_role and not principal.has_role(spec.required_role):
            raise ForbiddenError(f"工具 {name} 需要角色 {spec.required_role}")
        verify_ticket(
            approval_ticket,
            tenant_id=principal.tenant_id,
            user_id=principal.user_id,
            action=f"tool:{name}:execute",
            arguments=args,
        )
        self._approvals.consume(approval_ticket)
        return await spec.handler(principal, args)


def build_default_registry() -> ToolRegistry:
    """注册平台内置工具。查询类为示例实现，真实数据源由业务方注入。"""

    async def search_knowledge(principal: TrustedPrincipal, args: dict[str, Any]) -> Any:
        query = _require_str(args, "query", max_length=200)
        return {"query": query, "tenantId": principal.tenant_id, "note": "由 RAG 引擎实际执行"}

    async def current_time(_: TrustedPrincipal, args: dict[str, Any]) -> Any:
        from datetime import UTC, datetime

        tz = args.get("timezone", "UTC")
        if not isinstance(tz, str) or len(tz) > 64:
            raise ValidationError("TOOL_ARG_INVALID", "timezone 非法")
        return {"iso": datetime.now(UTC).isoformat(), "timezone": tz}

    registry = ToolRegistry()
    registry.register(
        ToolSpec(
            name="search_knowledge",
            description="在企业知识库中检索相关文档（只读）",
            risk=ToolRisk.READ,
            input_schema={
                "type": "object",
                "properties": {"query": {"type": "string", "maxLength": 200}},
                "required": ["query"],
                "additionalProperties": False,
            },
            handler=search_knowledge,
        )
    )
    registry.register(
        ToolSpec(
            name="current_time",
            description="获取当前时间（只读）",
            risk=ToolRisk.READ,
            input_schema={
                "type": "object",
                "properties": {"timezone": {"type": "string", "maxLength": 64}},
                "additionalProperties": False,
            },
            handler=current_time,
        )
    )
    return registry