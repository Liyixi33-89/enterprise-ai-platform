"""依赖装配：把基础设施与业务服务绑定为 FastAPI 依赖。"""

from __future__ import annotations

from typing import Annotated

from fastapi import Depends, Header, Request

from ai_platform.core.config import Settings
from ai_platform.core.errors import UnauthorizedError
from ai_platform.core.identity import (
    ASSERTION_HEADER,
    TrustedPrincipal,
    local_principal,
    verify_assertion,
)
from ai_platform.modules.governance.service import GovernanceService


def get_app_settings(request: Request) -> Settings:
    settings: Settings = request.app.state.settings
    return settings


def get_principal(
    request: Request,
    settings: Annotated[Settings, Depends(get_app_settings)],
    assertion: str | None = Header(default=None, alias=ASSERTION_HEADER),
) -> TrustedPrincipal:
    """优先校验签名断言；未提供时仅在显式允许的本地环境降级。"""
    if assertion:
        return verify_assertion(assertion, settings)
    try:
        return local_principal(settings)
    except UnauthorizedError:
        raise UnauthorizedError("缺少身份断言") from None


def get_governance(request: Request) -> GovernanceService:
    service: GovernanceService = request.app.state.governance
    return service


def get_gateway(request: Request):  # type: ignore[no-untyped-def]
    return request.app.state.gateway


def get_rag(request: Request):  # type: ignore[no-untyped-def]
    return request.app.state.rag


def get_tools(request: Request):  # type: ignore[no-untyped-def]
    return request.app.state.tools


def get_agent_runtime(request: Request):  # type: ignore[no-untyped-def]
    return request.app.state.agent_runtime


def get_prompts(request: Request):  # type: ignore[no-untyped-def]
    return request.app.state.prompts


def get_memory(request: Request):  # type: ignore[no-untyped-def]
    return request.app.state.memory


def get_workflow_engine(request: Request):  # type: ignore[no-untyped-def]
    return request.app.state.workflow_engine