"""Secret Lease 端口（core 契约；CONTRACT-013 §11；DB-003 §5.6）。

Python 不持有长期 Provider API Key：每次实际 Provider 调用前向 Java 申请短期租约
（`POST /internal/v1/secret-leases`，响应 no-store），只在 Adapter 调用内存中使用。
⚠️ lease 的 secretValue 不得写入日志/DB/Checkpoint/事件；到期后必须重新申请（不得续期）。
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Protocol


@dataclass(frozen=True, slots=True)
class SecretLeaseGrant:
    """短期秘密租约（响应字段：CONTRACT-013 §11.2 / secret-lease.schema.json）。"""

    lease_id: str
    tenant_id: int
    run_id: int
    provider_id: int
    api_key_id: int | None
    model_version_id: int
    purpose: str
    delegation_jti: str
    issued_at: int
    expires_at: int
    jti: str
    secret_value: str
    base_url: str | None = None
    api_protocol: str | None = None

    def __repr__(self) -> str:  # 绝不泄露 secretValue
        return (f"SecretLeaseGrant(leaseId={self.lease_id!r}, providerId={self.provider_id!r}, "
                f"modelVersionId={self.model_version_id!r}, purpose={self.purpose!r}, "
                f"expiresAt={self.expires_at!r}, secretValue='***')")


class SecretLeaseClient(Protocol):
    """申请短期秘密租约（Java 是唯一签发方）。"""

    def issue(
        self,
        *,
        tenant_id: int,
        run_id: int,
        provider_id: int,
        model_version_id: int,
        purpose: str,
        delegation_jti: str,
    ) -> SecretLeaseGrant: ...


__all__ = ["SecretLeaseClient", "SecretLeaseGrant"]