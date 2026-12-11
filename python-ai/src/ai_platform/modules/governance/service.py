"""治理：租户配额、审计与敏感信息处理。

原则：
- 配额在调用网关前检查，超限直接拒绝，不“先用后报”。
- 审计记录只保留必要字段，密钥与完整 Prompt 不入库。
- 脱敏集中在出口，避免各模块自行决定。
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from datetime import UTC, datetime

from ai_platform.core.errors import BudgetExceededError
from ai_platform.core.identity import TrustedPrincipal

_EMAIL = re.compile(r"[\w.+-]+@[\w-]+\.[\w.]+")
_PHONE = re.compile(r"\b1[3-9]\d{9}\b")
_SECRET_HINTS = re.compile(r"(sk-[A-Za-z0-9]{8,}|Bearer\s+[A-Za-z0-9._-]{10,})")


@dataclass(slots=True)
class TenantQuota:
    max_requests_per_day: int = 10_000
    max_tokens_per_day: int = 5_000_000


@dataclass(slots=True)
class TenantUsage:
    requests: int = 0
    tokens: int = 0
    day: str = field(default_factory=lambda: datetime.now(UTC).date().isoformat())

    def rollover(self, today: str) -> None:
        if self.day != today:
            self.day = today
            self.requests = 0
            self.tokens = 0


class GovernanceService:
    def __init__(self) -> None:
        self._quotas: dict[int, TenantQuota] = {}
        self._usage: dict[int, TenantUsage] = {}
        self._audit: list[dict[str, str]] = []

    def set_quota(self, tenant_id: int, quota: TenantQuota) -> None:
        self._quotas[tenant_id] = quota

    def check_and_consume(self, tenant_id: int, tokens: int = 0) -> None:
        today = datetime.now(UTC).date().isoformat()
        usage = self._usage.setdefault(tenant_id, TenantUsage())
        usage.rollover(today)
        quota = self._quotas.get(tenant_id, TenantQuota())
        if usage.requests + 1 > quota.max_requests_per_day:
            raise BudgetExceededError("日请求配额已用尽")
        if usage.tokens + tokens > quota.max_tokens_per_day:
            raise BudgetExceededError("日 Token 配额已用尽")
        usage.requests += 1
        usage.tokens += tokens

    def usage(self, tenant_id: int) -> TenantUsage:
        return self._usage.setdefault(tenant_id, TenantUsage())

    def audit(self, principal: TrustedPrincipal, action: str, resource: str) -> None:
        self._audit.append(
            {
                "tenantId": str(principal.tenant_id),
                "userId": str(principal.user_id),
                "action": action,
                "resource": resource,
                "at": datetime.now(UTC).isoformat(),
                "traceId": principal.trace_id,
            }
        )

    def audit_log(self, tenant_id: int) -> list[dict[str, str]]:
        return [item for item in self._audit if item["tenantId"] == str(tenant_id)]


def redact(text: str) -> str:
    """出口脱敏：邮箱、手机号、疑似密钥。"""
    masked = _EMAIL.sub("[email]", text)
    masked = _PHONE.sub("[phone]", masked)
    return _SECRET_HINTS.sub("[secret]", masked)