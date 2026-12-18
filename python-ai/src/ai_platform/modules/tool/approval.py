"""审批票据验证（Python 侧执行前校验；Java 是审批权威）。

依据：
- ADR-207「审批 Java 绑定 argsHash / 主体 / 版本 / expiry / nonce，一次 CAS 消费；
  非空字符串绝不放行」
- AUTH-SPEC-001 §10.3「审批必须：Java 创建 / 绑定动作与参数 / 明确过期时间 /
  一次性消费 / 原子状态更新防重放 / 参数变化即失效」
- 安全设计 §2「当前『任意非空审批字符串即通过』属于缺陷，未修复前高风险工具禁用」

⚠️ 权威审批状态机在 Java（platform_db.ai_approval，原子 CAS 消费）。
本模块是 Python 侧的**本地票据闸门**：
- 只接受结构化票据（ApprovalTicket），**任何非结构化字符串一律拒绝**；
- 校验 tenant/user/action/argsHash/expiry/nonce，并**一次性消费**（同一票据不可重用）；
- Java 可用时以 Java 的消费结果为准（M1.2 接入）；在此之前本地票据仅是
  「非真实 Java 审批」的显式替身，不得当作生产审批。
"""
from __future__ import annotations

import hashlib
import hmac
import json
from dataclasses import dataclass
from datetime import UTC, datetime
from typing import Any

from ai_platform.core.errors import ForbiddenError

TICKET_INVALID = "审批票据无效"


def canonical_json(value: Any) -> str:
    """规范化 JSON（键排序、无多余空白、UTF-8、不转义非 ASCII）——argsHash 的输入。"""
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False)


def args_hash(arguments: dict[str, Any]) -> str:
    """调用参数哈希（sha256 hex，64 位小写）——对应契约 approval-ticket.argsHash。"""
    return hashlib.sha256(canonical_json(arguments).encode("utf-8")).hexdigest()


@dataclass(frozen=True, slots=True)
class ApprovalTicket:
    """结构化审批票据（字段对齐 contracts/security/approval-ticket.schema.json）。"""

    approval_id: str
    tenant_id: int
    user_id: int
    tool_version_id: str
    action: str
    args_hash: str
    nonce: str
    expiry: datetime
    signature: str = ""

    def is_expired(self, now: datetime | None = None) -> bool:
        current = datetime.now(UTC) if now is None else now
        if self.expiry.tzinfo is None:
            raise ValueError("expiry must be timezone-aware")
        return current >= self.expiry


class ApprovalLedger:
    """本地一次性消费台账（内存）；Java 才是权威，此处用于 Python 侧防重放。"""

    def __init__(self) -> None:
        self._consumed: set[str] = set()

    def consume(self, ticket: ApprovalTicket) -> None:
        key = ticket.approval_id
        if key in self._consumed:
            raise ForbiddenError("审批票据已消费（重放被拒）")
        self._consumed.add(key)

    def is_consumed(self, approval_id: str) -> bool:
        return approval_id in self._consumed


def verify_ticket(
    ticket: ApprovalTicket,
    *,
    tenant_id: int,
    user_id: int,
    action: str,
    arguments: dict[str, Any],
    now: datetime | None = None,
) -> None:
    """校验票据与本次调用匹配；不匹配/过期/重放一律拒绝（fail-closed）。"""
    if ticket.tenant_id != tenant_id:
        raise ForbiddenError(f"{TICKET_INVALID}：租户不匹配")
    if ticket.user_id != user_id:
        raise ForbiddenError(f"{TICKET_INVALID}：用户不匹配")
    if ticket.action != action:
        raise ForbiddenError(f"{TICKET_INVALID}：动作不匹配")
    if not hmac.compare_digest(ticket.args_hash, args_hash(arguments)):
        raise ForbiddenError(f"{TICKET_INVALID}：参数已变更")
    if not ticket.nonce or len(ticket.nonce) < 8:
        raise ForbiddenError(f"{TICKET_INVALID}：nonce 非法")
    if ticket.is_expired(now):
        raise ForbiddenError(f"{TICKET_INVALID}：已过期")
    if not ticket.approval_id or not ticket.approval_id.isdigit():
        raise ForbiddenError(f"{TICKET_INVALID}：approvalId 非法")