"""Tool 执行台账与幂等语义（M5.2；CONTRACT-007 §14 / CONTRACT-005 / Agent 工具设计 §3）。


## 语义（按顺序，先登记 intent 再发请求）

1. **稳定 logicalCallId**：``{executionId}:{toolName}:{argsHash前16}``（可复现）；
2. **先登记 intent**（``tool_execution``，唯一约束 tenant+execution+logical_call）：
   - 已存在 SUCCESS → **复用原结果**（不重复执行副作用）；
   - 已存在 UNKNOWN → **不重跑**，返回 UNKNOWN（等待核验）；
   - 已存在 FAILED（已确认无副作用）→ 允许重试新 Attempt；
   - 已存在 RUNNING/CREATED/WAITING_APPROVAL → 视为进行中，不重复执行；
3. 执行：WRITE/APPROVAL_REQUIRED 超时/连接中断 → **UNKNOWN**（不得折叠 FAILED 后重放）；
4. READ 工具结果不确定 → 仍按普通错误回填模型（无外部副作用，可重试）。

⚠️ 本模块只依赖 core 与 modules（分层契约：不 import infrastructure）。
"""

from __future__ import annotations

import hashlib
from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from typing import Any

from ai_platform.core.errors import NotFoundError, ValidationError
from ai_platform.core.execution import ToolExecutionLedger, ToolExecutionRecord
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.tool.approval import ApprovalTicket
from ai_platform.modules.tool.registry import ToolRegistry, ToolRisk


def canonical_args_hash(arguments: dict[str, Any]) -> str:
    """参数 hash（与 approval.args_hash 同一规范化：键排序、无空格、UTF-8）。"""
    import json

    body = json.dumps(arguments, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
    return hashlib.sha256(body.encode("utf-8")).hexdigest()


def logical_call_id(execution_id: int, tool_name: str, args_hash: str) -> str:
    """稳定 logicalCallId（同一 execution + 工具 + 参数 → 恒定 id）。"""
    return f"{execution_id}:{tool_name}:{args_hash[:16]}"


@dataclass(frozen=True, slots=True)
class ToolExecutionOutcome:
    """一次工具调用的结果（含台账状态；供 AgentRuntime 回填模型）。"""

    logical_call_id: str
    status: str  # SUCCESS | FAILED | UNKNOWN | DUPLICATE_REUSED
    output: Any = None
    error: str | None = None
    reused: bool = False

    @property
    def succeeded(self) -> bool:
        return self.status in ("SUCCESS", "DUPLICATE_REUSED")


class ToolExecutionGateway:
    """带副作用台账的工具执行入口（AgentRuntime 调用它而不是直接调 registry）。

    ⚠️ 未注入 ledger 时退化为直接调 registry（保持既有单测/内存用法）。
    """

    def __init__(
        self,
        registry: ToolRegistry,
        ledger: ToolExecutionLedger | None = None,
        *,
        tool_ids: dict[str, tuple[int, int]] | None = None,
    ) -> None:
        self._registry = registry
        self._ledger = ledger
        self._tool_ids = tool_ids or {}

    def risk_of(self, name: str) -> ToolRisk:
        """工具风险等级（未注册 → NotFoundError，不写台账）。"""
        return self._registry.get(name).risk

    async def execute(
        self,
        name: str,
        principal: TrustedPrincipal,
        args: dict[str, Any],
        *,
        execution_id: int | None = None,
        approval_ticket: ApprovalTicket | None = None,
    ) -> ToolExecutionOutcome:
        if self._ledger is None or execution_id is None:
            output = await self._registry.execute(
                name, principal, args, approval_ticket=approval_ticket
            )
            return ToolExecutionOutcome(
                logical_call_id="", status="SUCCESS", output=output
            )

        spec = self._registry.get(name)  # 未注册 → NotFoundError（不写入台账）
        args_hash = canonical_args_hash(args)
        call_id = logical_call_id(execution_id, name, args_hash)
        tool_id, tool_version_id = self._tool_ids.get(name, (0, 0))
        record, created = self._ledger.begin_intent(
            tenant_id=principal.tenant_id,
            execution_id=execution_id,
            logical_call_id=call_id,
            tool_id=tool_id,
            tool_version_id=tool_version_id,
            args_hash=args_hash,
            business_idempotency_key=_business_key(spec.risk, execution_id, call_id),
            effect_type=spec.risk.value,
        )

        if not created:
            return self._replay_existing(record)

        self._ledger.mark_running(principal.tenant_id, record.tool_execution_id)
        try:
            output = await self._registry.execute(
                name, principal, args, approval_ticket=approval_ticket
            )
        except Exception as exc:
            if spec.risk is not ToolRisk.READ and isinstance(
                exc, (TimeoutError, ConnectionError, OSError)
            ):
                # 有副作用工具结果不确定 → UNKNOWN（不得折叠 FAILED 或重放）
                self._ledger.mark_unknown(
                    principal.tenant_id, record.tool_execution_id,
                    f"TOOL_RESULT_UNKNOWN:{type(exc).__name__}",
                )
                raise
            self._ledger.mark_failed(
                principal.tenant_id, record.tool_execution_id, type(exc).__name__
            )
            raise

        result_ref = output if isinstance(output, dict) else {"value": output}
        self._ledger.mark_success(principal.tenant_id, record.tool_execution_id, result_ref)
        return ToolExecutionOutcome(
            logical_call_id=call_id, status="SUCCESS", output=output
        )

    @staticmethod
    def _replay_existing(record: ToolExecutionRecord) -> ToolExecutionOutcome:
        """已存在 logical_call：按台账状态复用/拒绝（不重复执行副作用）。"""
        if record.tool_status == "SUCCESS":
            return ToolExecutionOutcome(
                logical_call_id=record.logical_call_id,
                status="DUPLICATE_REUSED",
                output=record.result_ref,
                reused=True,
            )
        if record.tool_status == "UNKNOWN":
            raise ValidationError(
                "TOOL_RESULT_UNKNOWN",
                f"工具调用 {record.logical_call_id} 结果未知，须先核验（不自动重放）",
            )
        if record.tool_status == "FAILED":
            # 已确认失败的 Attempt：允许重新登记 → 由上层重新走 begin_intent 的新记录路径
            # （同 logical_call_id 唯一约束下，直接抛出让上层决定是否新建 Attempt）
            raise ValidationError(
                "TOOL_EXECUTION_FAILED",
                f"工具调用 {record.logical_call_id} 已确认失败",
            )
        raise ValidationError(
            "TOOL_EXECUTION_IN_PROGRESS",
            f"工具调用 {record.logical_call_id} 处于 {record.tool_status}，不重复执行",
        )


def _business_key(risk: ToolRisk, execution_id: int, call_id: str) -> str | None:
    """WRITE / APPROVAL_REQUIRED 必须有业务幂等键；READ 不需要。"""
    if risk is ToolRisk.READ:
        return None
    return f"biz:{execution_id}:{call_id}"


# ------------------------------------------------------------------ reconcile

ReconcileFn = Callable[[ToolExecutionRecord], Awaitable[tuple[str, dict[str, Any] | None]]]


class ToolReconciler:
    """UNKNOWN 外部核验（CONTRACT-007 §14.3）。

    - ``CONFIRMED_SUCCESS``：持久化成功事实 → 继续执行（不重跑）；
    - ``CONFIRMED_NOT_EXECUTED``：已确认无副作用 → 允许新 Attempt；
    - 其他 / 无核验能力 → 保持 UNKNOWN（等待人工或后续核验）。
    """

    def __init__(self, ledger: ToolExecutionLedger) -> None:
        self._ledger = ledger

    async def reconcile(
        self,
        tenant_id: int,
        record: ToolExecutionRecord,
        verifier: ReconcileFn | None,
    ) -> str:
        if verifier is None:
            return "UNKNOWN"
        try:
            outcome, result_ref = await verifier(record)
        except Exception:
            return "UNKNOWN"
        if outcome not in ("CONFIRMED_SUCCESS", "CONFIRMED_NOT_EXECUTED"):
            return "UNKNOWN"
        if not self._ledger.reconcile(tenant_id, record.tool_execution_id, outcome,
                                      result_ref):
            return "UNKNOWN"
        return outcome


def require_registered(registry: ToolRegistry, name: str) -> Any:
    """取工具 spec（未注册 → NotFoundError；不写台账）。"""
    try:
        return registry.get(name)
    except NotFoundError:
        raise


__all__ = [
    "ToolExecutionGateway",
    "ToolExecutionOutcome",
    "ToolReconciler",
    "canonical_args_hash",
    "logical_call_id",
    "require_registered",
]