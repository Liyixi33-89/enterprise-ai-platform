"""执行命令处理与 Worker 租约服务（modules 层；M2.1）。

依据：CONTRACT-008 §3.5/§11/§18；Workflow与异步任务设计 §4；
API契约 §3（内部 HTTP 与 MQ 消费共用 command 去重语义）。

职责：
- ExecuteRun：commandId 幂等登记 → 幂等创建 execution（ACCEPTED + ExecutionAccepted 事件/outbox）；
- CancelRun：记录取消意图（不直接终态）；终态幂等；
- ResumeRun：原 Manifest 校验（manifestHash 必须一致；不换用最新版本）；
- Worker 租约：claim（fencing_token+1）/ renew / 带 fencing 提交（旧 Worker 复活被拒）；
- 终态唯一：已终态 execution 不再被改写；重复终态提交幂等；
- 租约过期扫描：返回可抢占候选（不永久等待新 MQ 消息）。

⚠️ 本模块只依赖 core 端口与标准库（分层契约：modules 不依赖 infrastructure）。
"""

from __future__ import annotations

import hashlib
import json
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from typing import Any

from ai_platform.core.errors import ConflictError, ValidationError
from ai_platform.core.execution import (
    CommandEnvelope,
    ExecutionRecord,
    ExecutionRepository,
)

DEFAULT_LEASE_SECONDS = 30
TERMINAL_STATUSES = ("SUCCESS", "FAILED", "CANCELED", "TIMED_OUT")
COMMAND_TYPES = ("ExecuteRun", "CancelRun", "ResumeRun")


def _utcnow() -> datetime:
    return datetime.now(UTC)


def _canonical_hash(payload: dict[str, Any]) -> str:
    body = json.dumps(payload, sort_keys=True, separators=(",", ":"), default=str).encode()
    return hashlib.sha256(body).hexdigest()


@dataclass(frozen=True, slots=True)
class CommandResult:
    """命令处理回执。"""

    command_id: str
    command_type: str
    execution_id: int | None
    status: str
    duplicate: bool = False

    def to_dict(self) -> dict[str, Any]:
        return {
            "commandId": self.command_id,
            "type": self.command_type,
            "executionId": None if self.execution_id is None else str(self.execution_id),
            "status": self.status,
            "duplicate": self.duplicate,
        }


class ExecutionCommandService:
    """执行命令入口（HTTP 内部 API 与 MQ 消费共用同一去重与处理路径）。"""

    def __init__(self, repository: ExecutionRepository) -> None:
        self._repo = repository

    def handle(self, envelope: CommandEnvelope) -> CommandResult:
        if envelope.type not in COMMAND_TYPES:
            raise ValidationError("COMMON_INVALID_ARGUMENT", f"未知命令类型: {envelope.type}")
        if not envelope.command_id:
            raise ValidationError("COMMON_INVALID_ARGUMENT", "commandId 必填")
        # 信封内层 payload（event-envelope 的 payload 字段）承载命令参数
        outer = envelope.payload or {}
        inner = outer.get("payload") if isinstance(outer.get("payload"), dict) else None
        payload: dict[str, Any] = dict(inner) if inner is not None else dict(outer)

        decision = self._repo.register_command(
            message_id=envelope.command_id,
            tenant_id=envelope.tenant_id,
            message_type=envelope.type,
            schema_version="1.0",
            producer="java-platform",
            payload=payload,
        )
        if decision.conflict:
            raise ConflictError(
                "COMMON_IDEMPOTENCY_CONFLICT",
                "同一 commandId 携带不同请求内容（拒绝并记录安全事件）",
            )
        if envelope.type == "ExecuteRun":
            result = self._handle_execute(envelope, payload, duplicate=decision.duplicate)
        elif envelope.type == "CancelRun":
            result = self._handle_cancel(envelope, payload, duplicate=decision.duplicate)
        else:
            result = self._handle_resume(envelope, payload, duplicate=decision.duplicate)

        if not decision.duplicate:
            self._repo.mark_inbox_status(envelope.command_id, "PROCESSED")
        return result

    # ------------------------------------------------------------- ExecuteRun

    def _handle_execute(self, envelope: CommandEnvelope, payload: dict[str, Any],
                        *, duplicate: bool) -> CommandResult:
        run_id = _require_int(_pick(payload, envelope.payload, "runId"), "runId")
        task_id = _optional_int(payload.get("taskId"))
        manifest_id = _require_int(payload.get("manifestId"), "manifestId")
        manifest_hash = _require_text(payload.get("manifestHash"), "manifestHash")
        deadline = _require_datetime(payload.get("deadlineAt"), "deadlineAt")
        if len(manifest_hash) != 64:
            raise ValidationError("COMMON_INVALID_ARGUMENT", "manifestHash 必须是 64 位十六进制")
        if payload.get("agentVersionId") is not None:
            execution_type = "AGENT"
        elif payload.get("workflowVersionId") is not None:
            execution_type = "WORKFLOW"
        else:
            raise ValidationError(
                "COMMON_INVALID_ARGUMENT", "agentVersionId / workflowVersionId 必须二选一"
            )

        manifest_json = {
            "manifestId": str(manifest_id),
            "manifestHash": manifest_hash,
            "deadlineAt": deadline.isoformat(),
            "agentVersionId": payload.get("agentVersionId"),
            "workflowVersionId": payload.get("workflowVersionId"),
            "inputRef": payload.get("inputRef"),
            # 发起用户（CONTRACT-008 §3.5）：执行身份与审批票据 user_id 绑定必须一致
            "userId": payload.get("userId"),
        }
        execution, created = self._repo.create_or_get_execution(
            tenant_id=envelope.tenant_id,
            platform_run_id=run_id,
            platform_task_id=task_id,
            execution_type=execution_type,
            manifest_id=manifest_id,
            manifest_hash=manifest_hash,
            manifest_schema_version="1.0",
            manifest_json=manifest_json,
            execution_config_hash=_canonical_hash(manifest_json),
            deadline_at=deadline,
        )
        return CommandResult(
            command_id=envelope.command_id,
            command_type="ExecuteRun",
            execution_id=execution.execution_id,
            status=execution.execution_status,
            duplicate=duplicate or not created,
        )

    # -------------------------------------------------------------- CancelRun

    def _handle_cancel(self, envelope: CommandEnvelope, payload: dict[str, Any],
                       *, duplicate: bool) -> CommandResult:
        run_raw = _pick(payload, envelope.payload, "runId")
        run_id = _require_int(run_raw if run_raw is not None else envelope.run_id, "runId")
        execution = self._repo.find_execution_by_run(envelope.tenant_id, run_id)
        if execution is None:
            # 命令先于创建到达：幂等 ACK（执行创建后由后续 CancelRun 处理）
            return CommandResult(envelope.command_id, "CancelRun", None, "NO_EXECUTION",
                                 duplicate=duplicate)
        updated = self._repo.mark_cancel_requested(
            envelope.tenant_id, execution.execution_id, _utcnow()
        )
        status = "CANCELED" if updated and updated.execution_status in TERMINAL_STATUSES \
            else "CANCEL_REQUESTED"
        return CommandResult(envelope.command_id, "CancelRun", execution.execution_id, status,
                             duplicate=duplicate)

    # -------------------------------------------------------------- ResumeRun

    def _handle_resume(self, envelope: CommandEnvelope, payload: dict[str, Any],
                       *, duplicate: bool) -> CommandResult:
        run_raw = _pick(payload, envelope.payload, "runId")
        run_id = _require_int(run_raw if run_raw is not None else envelope.run_id, "runId")
        manifest_hash = _require_text(
            _pick(payload, envelope.payload, "manifestHash"), "manifestHash"
        )
        execution = self._repo.find_execution_by_run(envelope.tenant_id, run_id)
        if execution is None:
            raise ValidationError("COMMON_RESOURCE_NOT_FOUND", "执行不存在，无法恢复")
        if execution.manifest_hash != manifest_hash:
            # 恢复必须使用创建时的 Manifest（不得自动获取最新配置替换）
            raise ConflictError(
                "SEC_MANIFEST_HASH_MISMATCH", "恢复命令的 manifestHash 与创建时不一致"
            )
        if execution.execution_status == "UNKNOWN":
            # UNKNOWN 必须先裁决，不得直接恢复（API契约 §2）
            raise ConflictError("RUN_STATE_CONFLICT", "UNKNOWN 执行必须先裁决后才能恢复")
        approval_ticket = payload.get("approvalTicket")
        ticket: dict[str, Any] | None = (
            approval_ticket if isinstance(approval_ticket, dict) and approval_ticket else None
        )
        if execution.execution_status == "WAITING_APPROVAL" and ticket is None:
            # interrupt/resume（CONTRACT-007 §12.4）：等待审批必须携带一次性审批票据
            raise ConflictError(
                "APPROVAL_STATE_INVALID", "WAITING_APPROVAL 恢复必须携带审批票据"
            )
        # 非终态且非 UNKNOWN：置回 QUEUED 供 Worker 重新 claim（新 fencing_token）
        requeued = self._repo.requeue_for_resume(
            envelope.tenant_id, execution.execution_id, _utcnow(),
            approval_ticket=ticket,
        )
        status = "QUEUED" if requeued else execution.execution_status
        return CommandResult(
            command_id=envelope.command_id,
            command_type="ResumeRun",
            execution_id=execution.execution_id,
            status=status,
            duplicate=duplicate,
        )

    # --------------------------------------------------------------- 查询

    def get_execution(self, tenant_id: int, run_id: int) -> ExecutionRecord | None:
        return self._repo.find_execution_by_run(tenant_id, run_id)

    def get_checkpoint(self, tenant_id: int, run_id: int) -> tuple[ExecutionRecord | None, Any]:
        execution = self._repo.find_execution_by_run(tenant_id, run_id)
        if execution is None:
            return None, None
        return execution, self._repo.find_latest_checkpoint(tenant_id, execution.execution_id)

    def list_events(
        self, tenant_id: int, run_id: int, cursor: int | None, limit: int
    ) -> list[Any]:
        execution = self._repo.find_execution_by_run(tenant_id, run_id)
        if execution is None:
            return []
        return self._repo.list_events(tenant_id, execution.execution_id, cursor, limit)


class ExecutionWorker:
    """Worker 租约与状态提交（fencing 围栏 + 终态唯一）。"""

    def __init__(
        self,
        repository: ExecutionRepository,
        *,
        worker_id: str,
        lease_seconds: int = DEFAULT_LEASE_SECONDS,
    ) -> None:
        self._repo = repository
        self._worker_id = worker_id
        self._lease = timedelta(seconds=lease_seconds)

    @property
    def repository(self) -> ExecutionRepository:
        return self._repo

    def claim(self, tenant_id: int, execution_id: int) -> ExecutionRecord | None:
        """抢占租约（fencing_token 单调递增）。"""
        now = _utcnow()
        return self._repo.claim_lease(
            tenant_id, execution_id, self._worker_id, now + self._lease, now
        )

    def renew(self, tenant_id: int, execution: ExecutionRecord) -> bool:
        now = _utcnow()
        return self._repo.renew_lease(
            tenant_id, execution.execution_id, self._worker_id, execution.fencing_token,
            now + self._lease,
        )

    def progress(self, tenant_id: int, execution: ExecutionRecord, event_payload: dict[str, Any],
                 checkpoint_state: dict[str, Any] | None = None,
                 next_action: str | None = None) -> bool:
        """运行中进度提交（带 fencing）。"""
        return self._repo.commit_with_fence(
            tenant_id=tenant_id,
            execution_id=execution.execution_id,
            owner=self._worker_id,
            fencing_token=execution.fencing_token,
            now=_utcnow(),
            event_type="ExecutionProgressed",
            event_payload=event_payload,
            checkpoint_state=checkpoint_state,
            next_action=next_action,
        )

    def complete(self, tenant_id: int, execution: ExecutionRecord, *,
                 status: str = "SUCCESS", error_code: str | None = None,
                 detail: dict[str, Any] | None = None) -> bool:
        """终态提交（SUCCESS/FAILED/CANCELED/TIMED_OUT）；终态唯一（重复提交返回 False）。"""
        if status not in TERMINAL_STATUSES:
            raise ValidationError("COMMON_INVALID_ARGUMENT", f"非法终态: {status}")
        event_type, run_status = _terminal_event(status)
        payload = {
            "status": run_status,
            "eventSeq": execution.last_event_sequence + 1,
            "errorCode": error_code,
            "reconciliationRequired": run_status == "WAITING",
        }
        if run_status == "WAITING":
            payload["waitingReason"] = "RECONCILIATION"
        if detail:
            payload["detail"] = detail
        return self._repo.commit_with_fence(
            tenant_id=tenant_id,
            execution_id=execution.execution_id,
            owner=self._worker_id,
            fencing_token=execution.fencing_token,
            now=_utcnow(),
            new_status=status,
            error_code=error_code,
            finished=True,
            event_type=event_type,
            event_payload=payload,
            outbox_type="RunStatusChanged",
            outbox_payload=payload,
        )

    def unknown(self, tenant_id: int, execution: ExecutionRecord, error_code: str) -> bool:
        """UNKNOWN 提交：WAITING + reconciliationRequired（不得折叠 FAILED）。"""
        payload = {
            "status": "WAITING",
            "waitingReason": "RECONCILIATION",
            "reconciliationRequired": True,
            "errorCode": error_code,
            "eventSeq": execution.last_event_sequence + 1,
        }
        return self._repo.commit_with_fence(
            tenant_id=tenant_id,
            execution_id=execution.execution_id,
            owner=self._worker_id,
            fencing_token=execution.fencing_token,
            now=_utcnow(),
            new_status="UNKNOWN",
            error_code=error_code,
            event_type="ExecutionUnknown",
            event_payload=payload,
            outbox_type="RunStatusChanged",
            outbox_payload=payload,
        )

    def waiting_approval(
        self,
        tenant_id: int,
        execution: ExecutionRecord,
        waiting: dict[str, Any],
    ) -> bool:
        """interrupt：执行进入 WAITING_APPROVAL（不写终态；释放租约等待 Java 审批）。

        ⚠️ 等待审批不代表已批准（CONTRACT-007 §12.3）；恢复必须由 Java 校验审批状态
        并通过 ResumeRun 下发一次性审批票据。
        """
        payload = {
            "status": "WAITING",
            "waitingReason": "APPROVAL",
            "nodeId": waiting.get("nodeId"),
            "toolName": waiting.get("toolName"),
            "action": waiting.get("action"),
            "argsHash": waiting.get("argsHash"),
            "eventSeq": execution.last_event_sequence + 1,
        }
        return self._repo.commit_with_fence(
            tenant_id=tenant_id,
            execution_id=execution.execution_id,
            owner=self._worker_id,
            fencing_token=execution.fencing_token,
            now=_utcnow(),
            new_status="WAITING_APPROVAL",
            error_code="APPROVAL_REQUIRED",
            finished=True,
            event_type="ExecutionWaitingApproval",
            event_payload=payload,
            outbox_type="RunStatusChanged",
            outbox_payload=payload,
        )

    def release_expired(
        self, now: datetime | None = None, limit: int = 50
    ) -> list[ExecutionRecord]:
        """租约过期扫描（不永久等待新 MQ 消息；供调度抢占恢复）。"""
        return self._repo.list_expired_leases(_utcnow() if now is None else now, limit)


# ------------------------------------------------------------------ helpers

def _pick(inner: dict[str, Any], outer: dict[str, Any], field: str) -> Any:
    """优先内层 payload 字段；缺失时回退信封顶层字段。"""
    value = inner.get(field)
    if value is None or str(value).strip() == "":
        value = outer.get(field)
    return value


def _terminal_event(status: str) -> tuple[str, str]:
    """执行层终态 → (事件类型, 投影层状态)；UNKNOWN 不折叠为 FAILED。"""
    if status == "SUCCESS":
        return "ExecutionSucceeded", "SUCCEEDED"
    if status == "FAILED":
        return "ExecutionFailed", "FAILED"
    if status == "CANCELED":
        return "ExecutionCanceled", "CANCELED"
    if status == "TIMED_OUT":
        return "ExecutionTimedOut", "TIMED_OUT"
    return "ExecutionUnknown", "WAITING"


def _require_int(value: Any, field: str) -> int:
    try:
        parsed = int(str(value))
    except (TypeError, ValueError) as exc:
        raise ValidationError("COMMON_INVALID_ARGUMENT", f"{field} 必须是正整数") from exc
    if parsed <= 0:
        raise ValidationError("COMMON_INVALID_ARGUMENT", f"{field} 必须是正整数")
    return parsed


def _optional_int(value: Any) -> int | None:
    if value is None or str(value).strip() == "":
        return None
    return _require_int(value, "optionalId")


def _require_text(value: Any, field: str) -> str:
    text = "" if value is None else str(value).strip()
    if not text:
        raise ValidationError("COMMON_INVALID_ARGUMENT", f"{field} 必填")
    return text


def _require_datetime(value: Any, field: str) -> datetime:
    text = "" if value is None else str(value).strip()
    if not text:
        raise ValidationError("COMMON_INVALID_ARGUMENT", f"{field} 必填")
    try:
        parsed = datetime.fromisoformat(text.replace("Z", "+00:00"))
    except ValueError as exc:
        raise ValidationError("COMMON_INVALID_ARGUMENT", f"{field} 必须是 ISO-8601 时间") from exc
    return parsed if parsed.tzinfo is not None else parsed.replace(tzinfo=UTC)


__all__ = [
    "COMMAND_TYPES",
    "DEFAULT_LEASE_SECONDS",
    "TERMINAL_STATUSES",
    "CommandResult",
    "ExecutionCommandService",
    "ExecutionWorker",
]