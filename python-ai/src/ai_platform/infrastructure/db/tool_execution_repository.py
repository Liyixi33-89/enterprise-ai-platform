"""Tool 副作用台账的 SQLAlchemy 实现（infrastructure 层；实现 core 端口）。

表归属：``tool_execution`` ∈ ai_engine_db（DB-010；唯一约束 tenant+execution+logical_call）。
只依赖 core 与 infrastructure（不 import modules）；由 apps 装配根注入。

状态约束（DDL）：
- ``tool_status`` ∈ CREATED | RUNNING | WAITING_APPROVAL | SUCCESS | FAILED | UNKNOWN | CANCELED
- ``effect_type`` ∈ READ | WRITE | APPROVAL_REQUIRED
- ``verification_status`` ∈ NOT_REQUIRED | PENDING | CONFIRMED_SUCCESS |
  CONFIRMED_NOT_EXECUTED | UNKNOWN
"""

from __future__ import annotations

from datetime import UTC, datetime

from sqlalchemy import func, select
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session, sessionmaker

from ai_platform.core.execution import ToolExecutionRecord
from ai_platform.infrastructure.db.models import ToolExecution
from ai_platform.infrastructure.db.session import session_factory


def _utcnow() -> datetime:
    return datetime.now(UTC)


def _to_record(row: ToolExecution) -> ToolExecutionRecord:
    return ToolExecutionRecord(
        tool_execution_id=row.id,
        tenant_id=row.tenant_id,
        execution_id=row.execution_id,
        logical_call_id=row.logical_call_id,
        tool_id=row.tool_id,
        tool_version_id=row.tool_version_id,
        args_hash=row.args_hash,
        tool_status=row.tool_status,
        effect_type=row.effect_type,
        verification_status=row.verification_status,
        business_idempotency_key=row.business_idempotency_key,
        external_request_id=row.external_request_id,
        result_ref=dict(row.result_ref) if isinstance(row.result_ref, dict) else None,
        error_code=row.error_code,
    )


class SqlAlchemyToolExecutionLedger:
    """``tool_execution`` 读写（幂等：logical_call_id 唯一；先 intent 后执行）。"""

    def __init__(self, factory: sessionmaker[Session]) -> None:
        self._session_factory = factory

    def begin_intent(
        self,
        *,
        tenant_id: int,
        execution_id: int,
        logical_call_id: str,
        tool_id: int,
        tool_version_id: int,
        args_hash: str,
        business_idempotency_key: str | None,
        effect_type: str,
    ) -> tuple[ToolExecutionRecord, bool]:
        """登记 intent（幂等）。

        返回 ``(record, created)``：
        - 已存在同 logical_call_id → 返回既有记录，``created=False``（不重复执行）；
        - 新建 → ``tool_status=CREATED``，``created=True``。
        """
        with self._session_factory() as session:
            existing = session.scalars(
                select(ToolExecution).where(
                    ToolExecution.tenant_id == tenant_id,
                    ToolExecution.execution_id == execution_id,
                    ToolExecution.logical_call_id == logical_call_id,
                )
            ).first()
            if existing is not None:
                return _to_record(existing), False
            max_id = session.scalar(select(func.max(ToolExecution.id)))
            row = ToolExecution(
                id=int(max_id or 0) + 1,
                tenant_id=tenant_id,
                execution_id=execution_id,
                tool_id=tool_id,
                tool_version_id=tool_version_id,
                logical_call_id=logical_call_id,
                business_idempotency_key=business_idempotency_key,
                args_hash=args_hash,
                tool_status="CREATED",
                effect_type=effect_type,
                verification_status="NOT_REQUIRED",
                created_at=_utcnow(),
                updated_at=_utcnow(),
                row_version=0,
            )
            session.add(row)
            session.commit()
            return _to_record(row), True

    def mark_running(self, tenant_id: int, tool_execution_id: int) -> bool:
        with self._session_factory() as session:
            row = self._locked(session, tenant_id, tool_execution_id)
            if row is None or row.tool_status != "CREATED":
                return False
            row.tool_status = "RUNNING"
            row.started_at = _utcnow()
            row.updated_at = _utcnow()
            row.row_version = row.row_version + 1
            session.commit()
            return True

    def mark_success(
        self,
        tenant_id: int,
        tool_execution_id: int,
        result_ref: dict[str, object],
        external_request_id: str | None = None,
    ) -> bool:
        with self._session_factory() as session:
            row = self._locked(session, tenant_id, tool_execution_id)
            if row is None:
                return False
            row.tool_status = "SUCCESS"
            row.result_ref = dict(result_ref)
            if external_request_id is not None:
                row.external_request_id = external_request_id
            row.finished_at = _utcnow()
            row.updated_at = _utcnow()
            row.row_version = row.row_version + 1
            session.commit()
            return True

    def mark_failed(
        self, tenant_id: int, tool_execution_id: int, error_code: str
    ) -> bool:
        with self._session_factory() as session:
            row = self._locked(session, tenant_id, tool_execution_id)
            if row is None:
                return False
            row.tool_status = "FAILED"
            row.error_code = error_code[:96]
            row.finished_at = _utcnow()
            row.updated_at = _utcnow()
            row.row_version = row.row_version + 1
            session.commit()
            return True

    def mark_unknown(
        self, tenant_id: int, tool_execution_id: int, error_code: str
    ) -> bool:
        """结果不确定 → UNKNOWN + verification_status=UNKNOWN（不得折叠 FAILED）。"""
        with self._session_factory() as session:
            row = self._locked(session, tenant_id, tool_execution_id)
            if row is None:
                return False
            row.tool_status = "UNKNOWN"
            row.verification_status = "UNKNOWN"
            row.error_code = error_code[:96]
            row.finished_at = _utcnow()
            row.updated_at = _utcnow()
            row.row_version = row.row_version + 1
            session.commit()
            return True

    def find_by_logical_call(
        self, tenant_id: int, execution_id: int, logical_call_id: str
    ) -> ToolExecutionRecord | None:
        with self._session_factory() as session:
            row = session.scalars(
                select(ToolExecution).where(
                    ToolExecution.tenant_id == tenant_id,
                    ToolExecution.execution_id == execution_id,
                    ToolExecution.logical_call_id == logical_call_id,
                )
            ).first()
            return None if row is None else _to_record(row)

    def list_by_execution(
        self, tenant_id: int, execution_id: int
    ) -> list[ToolExecutionRecord]:
        with self._session_factory() as session:
            rows = session.scalars(
                select(ToolExecution)
                .where(
                    ToolExecution.tenant_id == tenant_id,
                    ToolExecution.execution_id == execution_id,
                )
                .order_by(ToolExecution.id)
            ).all()
            return [_to_record(r) for r in rows]

    def reconcile(
        self,
        tenant_id: int,
        tool_execution_id: int,
        outcome: str,
        result_ref: dict[str, object] | None = None,
    ) -> bool:
        """外部核验裁决（CONTRACT-007 §14.3）。

        outcome:
        - ``CONFIRMED_SUCCESS`` → SUCCESS + verification_status=CONFIRMED_SUCCESS；
        - ``CONFIRMED_NOT_EXECUTED`` → FAILED + verification_status=CONFIRMED_NOT_EXECUTED；
        - 其他 → 保持 UNKNOWN。
        """
        with self._session_factory() as session:
            row = self._locked(session, tenant_id, tool_execution_id)
            if row is None or row.tool_status != "UNKNOWN":
                return False
            if outcome == "CONFIRMED_SUCCESS":
                row.tool_status = "SUCCESS"
                if result_ref is not None:
                    row.result_ref = dict(result_ref)
            elif outcome == "CONFIRMED_NOT_EXECUTED":
                row.tool_status = "FAILED"
            else:
                return False
            row.verification_status = outcome
            row.updated_at = _utcnow()
            row.row_version = row.row_version + 1
            session.commit()
            return True

    @staticmethod
    def _locked(
        session: Session, tenant_id: int, tool_execution_id: int
    ) -> ToolExecution | None:
        return session.scalars(
            select(ToolExecution)
            .where(
                ToolExecution.tenant_id == tenant_id,
                ToolExecution.id == tool_execution_id,
            )
            .with_for_update()
        ).first()


def build_tool_execution_ledger(engine: Engine) -> SqlAlchemyToolExecutionLedger:
    return SqlAlchemyToolExecutionLedger(session_factory(engine))


__all__ = ["SqlAlchemyToolExecutionLedger", "build_tool_execution_ledger"]
