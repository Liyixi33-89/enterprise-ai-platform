"""统一错误契约：对外稳定 code + 可读 message + 脱敏 details。"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any


@dataclass(slots=True)
class ErrorDetail:
    code: str
    message: str
    details: dict[str, Any] = field(default_factory=dict)


class PlatformError(Exception):
    """可预期异常，由 HTTP 层统一映射。"""

    def __init__(self, code: str, message: str, *, status_code: int = 400) -> None:
        super().__init__(message)
        self.detail = ErrorDetail(code=code, message=message)
        self.status_code = status_code


class UnauthorizedError(PlatformError):
    def __init__(self, message: str = "身份校验失败") -> None:
        super().__init__("UNAUTHORIZED", message, status_code=401)


class ForbiddenError(PlatformError):
    def __init__(self, message: str = "无权执行该操作") -> None:
        super().__init__("ACCESS_DENIED", message, status_code=403)


class NotFoundError(PlatformError):
    def __init__(self, code: str = "RESOURCE_NOT_FOUND", message: str = "资源不存在") -> None:
        super().__init__(code, message, status_code=404)


class ConflictError(PlatformError):
    def __init__(self, code: str, message: str) -> None:
        super().__init__(code, message, status_code=409)


class ValidationError(PlatformError):
    def __init__(self, code: str, message: str) -> None:
        super().__init__(code, message, status_code=422)


class UpstreamError(PlatformError):
    """调用模型供应商或外部服务失败。"""

    def __init__(self, code: str, message: str, *, status_code: int = 502) -> None:
        super().__init__(code, message, status_code=status_code)


class BudgetExceededError(PlatformError):
    def __init__(self, message: str) -> None:
        super().__init__("RUN_BUDGET_EXCEEDED", message, status_code=429)