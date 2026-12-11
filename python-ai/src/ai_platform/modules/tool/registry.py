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


class ToolRisk(StrEnum):
    READ = "READ"
    WRITE = "WRITE"
    APPROVAL_REQUIRED = "APPROVAL_REQUIRED"


@dataclass(frozen=True, slots=True)
class ToolSpec:
    name: str
    description: str
    risk: ToolRisk
    input_schema: dict[str, Any]
    handler: Callable[[TrustedPrincipal, dict[str, Any]], Awaitable[Any]]
    required_role: str | None = None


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

    def register(self, spec: ToolSpec) -> None:
        if spec.name in self._tools:
            raise ValidationError("TOOL_DUPLICATE", f"工具 {spec.name} 已注册")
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

    def model_catalog(self) -> list[dict[str, Any]]:
        """只向模型暴露只读工具。"""
        return [
            {"name": s.name, "description": s.description, "input_schema": s.input_schema}
            for s in self._tools.values()
            if s.risk is ToolRisk.READ
        ]

    async def execute(
        self,
        name: str,
        principal: TrustedPrincipal,
        args: dict[str, Any],
        *,
        approval_token: str | None = None,
    ) -> Any:
        spec = self.get(name)
        if spec.risk is ToolRisk.READ:
            return await spec.handler(principal, args)
        if spec.risk is ToolRisk.WRITE:
            if spec.required_role and not principal.has_role(spec.required_role):
                raise ForbiddenError(f"工具 {name} 需要角色 {spec.required_role}")
            return await spec.handler(principal, args)
        if not approval_token:
            raise ForbiddenError(f"工具 {name} 需要人工审批")
        if spec.required_role and not principal.has_role(spec.required_role):
            raise ForbiddenError(f"工具 {name} 需要角色 {spec.required_role}")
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