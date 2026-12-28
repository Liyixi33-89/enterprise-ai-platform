"""Generation 构建与投影状态机（M4.1；DB-005 §10 / DEC-RAG-019）。

## 代次（Generation）生命周期（Python 侧管理）

``CREATED → BUILDING → VERIFYING → READY → ACTIVE → RETIRED → DELETING → DELETED``
（失败：``BUILDING/VERIFYING → FAILED``）。

## 投影状态机（DEC-RAG-019 决策⑤；五态）

| 投影状态 | 可检索 |
|---|---|
| ``NOT_APPLIED`` | ❌ |
| ``APPLYING`` | ❌ |
| ``APPLIED`` | ✅（且需 Java 指针匹配） |
| ``APPLY_FAILED`` | ❌ |
| ``STALE`` | ❌ |

**可检索判定（两个条件必须同时成立）**：
``(Java.active_generation_id == G) AND (Python.projection_state(G) == APPLIED)``

**激活协议十条硬约束**：
- 激活命令幂等：同 ``activation_epoch`` 重复投递不重复应用；
- 乱序丢弃：``epoch`` 小于当前已知值的命令必须丢弃（``KB_GENERATION_EPOCH_STALE``）；
- 超时 fail-closed：**不回退旧 Generation**，拒绝新检索（宁可不可用，不可越权可用）；
- 禁止因 ``APPLY_FAILED`` 自动回退到 ``STALE`` 代次。
"""

from __future__ import annotations

import hashlib
from dataclasses import dataclass, field
from enum import StrEnum
from typing import Any

from ai_platform.core.errors import ConflictError, PlatformError

# ---------------------------------------------------------------- 代次状态


class GenerationStatus(StrEnum):
    CREATED = "CREATED"
    BUILDING = "BUILDING"
    VERIFYING = "VERIFYING"
    READY = "READY"
    FAILED = "FAILED"
    ACTIVATING = "ACTIVATING"
    ACTIVE = "ACTIVE"
    RETIRED = "RETIRED"
    DELETING = "DELETING"
    DELETED = "DELETED"


class ProjectionState(StrEnum):
    """DEC-RAG-019 决策⑤ 的投影五态。"""

    NOT_APPLIED = "NOT_APPLIED"
    APPLYING = "APPLYING"
    APPLIED = "APPLIED"
    APPLY_FAILED = "APPLY_FAILED"
    STALE = "STALE"


@dataclass(slots=True)
class GenerationRecord:
    tenant_id: int
    kb_id: int
    generation_id: int
    generation_code: str
    index_profile_id: int
    manifest_hash: str
    status: GenerationStatus = GenerationStatus.CREATED
    projection_state: ProjectionState = ProjectionState.NOT_APPLIED
    activation_epoch: int = 0
    document_count: int = 0
    chunk_count: int = 0
    embedding_count: int = 0
    failure_code: str | None = None
    failure_message: str | None = None
    extra: dict[str, Any] = field(default_factory=dict)

    def searchable(self, *, java_active_generation_id: int | None) -> bool:
        """可检索判定：Java 指针匹配 且 投影 APPLIED（两个条件同时成立）。"""
        return (java_active_generation_id == self.generation_id
                and self.projection_state is ProjectionState.APPLIED)


class GenerationBuilder:
    """构建期状态机（校验 + 状态迁移；不落库）。"""

    def mark_building(self, record: GenerationRecord) -> GenerationRecord:
        self._require_status(record, GenerationStatus.CREATED)
        record.status = GenerationStatus.BUILDING
        return record

    def mark_verifying(self, record: GenerationRecord) -> GenerationRecord:
        self._require_status(record, GenerationStatus.BUILDING, GenerationStatus.VERIFYING)
        record.status = GenerationStatus.VERIFYING
        return record

    def verify(
        self,
        record: GenerationRecord,
        *,
        expected_chunk_count: int,
        actual_chunk_count: int,
        expected_manifest_hash: str,
        actual_manifest_hash: str,
        embedding_count: int,
        expected_embedding_count: int,
    ) -> GenerationRecord:
        """构建结果核验（DB-005 §10.1：核验 Chunk 数 / Manifest Hash / 向量完整性）。"""
        self._require_status(record, GenerationStatus.VERIFYING, GenerationStatus.BUILDING)
        if actual_chunk_count != expected_chunk_count:
            return self._fail(record, "CHUNK_COUNT_MISMATCH",
                              f"chunk count {actual_chunk_count} != {expected_chunk_count}")
        if actual_manifest_hash != expected_manifest_hash:
            return self._fail(record, "MANIFEST_HASH_MISMATCH", "manifest hash mismatch")
        if embedding_count != expected_embedding_count:
            return self._fail(record, "EMBEDDING_COUNT_MISMATCH",
                              f"embedding count {embedding_count} != {expected_embedding_count}")
        record.status = GenerationStatus.READY
        record.projection_state = ProjectionState.NOT_APPLIED
        return record

    def _fail(self, record: GenerationRecord, code: str, message: str) -> GenerationRecord:
        record.status = GenerationStatus.FAILED
        record.projection_state = ProjectionState.NOT_APPLIED
        record.failure_code = code
        record.failure_message = message
        return record

    @staticmethod
    def _require_status(record: GenerationRecord, *allowed: GenerationStatus) -> None:
        if record.status not in allowed:
            raise ConflictError(
                "KB_STATE_CONFLICT",
                f"generation {record.generation_id} status {record.status} not in {allowed}",
            )


class ProjectionCoordinator:
    """激活命令处理（DEC-RAG-019：幂等 + 乱序丢弃 + fail-closed）。"""

    def __init__(self) -> None:
        self._current_epoch: dict[int, int] = {}

    def apply_activation(
        self, record: GenerationRecord, *, epoch: int
    ) -> GenerationRecord:
        """应用激活命令：epoch 小于已知值 → 丢弃并抛 KB_GENERATION_EPOCH_STALE。"""
        allowed = (GenerationStatus.READY, GenerationStatus.ACTIVATING,
                   GenerationStatus.ACTIVE)
        if record.status not in allowed:
            raise PlatformError("KB_GENERATION_NOT_READY",
                                f"generation status is {record.status}", status_code=409)
        known = self._current_epoch.get(record.kb_id, 0)
        if epoch < known:
            raise PlatformError(
                "KB_GENERATION_EPOCH_STALE",
                f"epoch {epoch} < known {known}; command discarded",
                status_code=409,
            )
        # 幂等：同 epoch 已应用 → 不重复应用
        if epoch == record.activation_epoch and record.projection_state is ProjectionState.APPLIED:
            return record
        if epoch == known and record.projection_state is ProjectionState.APPLIED:
            return record

        record.activation_epoch = epoch
        self._current_epoch[record.kb_id] = epoch
        record.status = GenerationStatus.ACTIVATING
        record.projection_state = ProjectionState.APPLYING
        record.projection_state = ProjectionState.APPLIED
        record.status = GenerationStatus.ACTIVE
        return record

    def apply_failed(self, record: GenerationRecord, reason: str) -> GenerationRecord:
        """应用失败：置 APPLY_FAILED（不自动回退旧代次，DB-005 禁止）。"""
        record.projection_state = ProjectionState.APPLY_FAILED
        record.failure_code = "APPLY_FAILED"
        record.failure_message = reason
        return record

    def mark_stale(self, record: GenerationRecord) -> GenerationRecord:
        record.projection_state = ProjectionState.STALE
        if record.status is GenerationStatus.ACTIVE:
            record.status = GenerationStatus.RETIRED
        return record

    def fail_closed_check(
        self, record: GenerationRecord, *, java_active_generation_id: int | None,
        confirmation_timeout: bool = False,
    ) -> bool:
        """可检索判定；确认超时 → fail-closed（不回退旧代次）。"""
        if confirmation_timeout:
            return False
        return record.searchable(java_active_generation_id=java_active_generation_id)


def generation_manifest_hash(
    *, tenant_id: int, kb_id: int, generation_code: str, profile_hash: str,
    document_version_ids: list[int],
) -> str:
    """代次构建清单 hash（确定性：排序后的文档版本集合）。"""
    joined = "|".join([
        str(tenant_id), str(kb_id), generation_code, profile_hash,
        ",".join(str(i) for i in sorted(document_version_ids)),
    ])
    return hashlib.sha256(joined.encode("utf-8")).hexdigest()


__all__ = [
    "GenerationBuilder",
    "GenerationRecord",
    "GenerationStatus",
    "ProjectionCoordinator",
    "ProjectionState",
    "generation_manifest_hash",
]