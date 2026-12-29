"""配置定义校验服务（CONTRACT-003 §SC-007 / ADR-205；M6.1）。

- 无副作用：不调用模型/工具（§5.5 步骤 4）；
- 返回三态 ``validationStatus``（PASS / FAIL / INDETERMINATE）+ 派生 ``valid``；
- 回执绑定 ``contentHash`` / ``receiptHash`` / ``engineProtocolVersion`` / ``expiry``；
- 支持 ``resourceType`` = WORKFLOW / AGENT（Agent 走基础结构检查，Workflow 走完整图校验）。
"""

from __future__ import annotations

import hashlib
from datetime import UTC, datetime, timedelta
from typing import Any

from ai_platform.modules.workflow.validator import (
    VALIDATOR_VERSION,
    ValidationReport,
    canonical_json,
    definition_hash,
    validate_workflow_definition,
)

ENGINE_PROTOCOL_VERSION = "1.0"
RECEIPT_TTL_SECONDS = 300
SUPPORTED_RESOURCE_TYPES = frozenset({"WORKFLOW", "AGENT", "TOOL", "PROMPT", "MODEL"})
AGENT_NODE_TYPES = frozenset({"GENERAL", "RAG", "WORKFLOW", "ASSISTANT", "SPECIALIZED"})


def _sha256(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def _receipt_hash(payload: dict[str, Any]) -> str:
    return _sha256(canonical_json(payload))


def validate_definition(
    *,
    manifest: dict[str, Any],
    schema_version: str,
    declared_hash: str,
    resource_type: str = "WORKFLOW",
    now: datetime | None = None,
) -> dict[str, Any]:
    """执行校验并构造回执（``validation-receipt.schema.json`` 兼容字段）。

    ⚠️ INDETERMINATE 仅在无法判定时使用（如不支持的 resourceType）；
    配置非法 → FAIL；通过 → PASS。
    """
    del schema_version
    timestamp = now or datetime.now(UTC)
    resource = (resource_type or "WORKFLOW").upper()

    content_hash = _sha256(canonical_json(manifest))
    computed_hash = definition_hash(manifest) if isinstance(manifest, dict) else ""
    del declared_hash

    if resource not in SUPPORTED_RESOURCE_TYPES:
        return _receipt(
            status="INDETERMINATE", content_hash=content_hash, timestamp=timestamp,
            errors=[{
                "path": "/resourceType", "code": "CONFIG_VALIDATION_FAILED",
                "message": f"不支持的 resourceType: {resource}",
            }],
            warnings=[],
        )

    if resource == "WORKFLOW":
        report: ValidationReport = validate_workflow_definition(manifest)
        if not report.passed:
            return _receipt(
                status="FAIL", content_hash=content_hash, timestamp=timestamp,
                errors=[e.to_dict() for e in report.errors],
                warnings=[w.to_dict() for w in report.warnings],
            )
        return _receipt(
            status="PASS", content_hash=content_hash, timestamp=timestamp,
            errors=[], warnings=[w.to_dict() for w in report.warnings],
        )

    # 非 WORKFLOW：最小结构检查（Agent/Tool/Prompt/Model 由 Java 侧主导校验）
    errors: list[dict[str, Any]] = []
    if not isinstance(manifest, dict) or not manifest:
        errors.append({"path": "$", "code": "WORKFLOW_DEFINITION_INVALID",
                       "message": "定义必须是非空对象"})
    elif resource == "AGENT":
        agent_type = manifest.get("agentType")
        if agent_type is not None and agent_type not in AGENT_NODE_TYPES:
            errors.append({"path": "/agentType", "code": "AGENT_DEFINITION_INVALID",
                           "message": f"不支持的 agentType: {agent_type}"})
    if errors:
        return _receipt(status="FAIL", content_hash=content_hash, timestamp=timestamp,
                        errors=errors, warnings=[])
    del computed_hash
    return _receipt(status="PASS", content_hash=content_hash, timestamp=timestamp,
                    errors=[], warnings=[])


def _receipt(
    *, status: str, content_hash: str, timestamp: datetime,
    errors: list[dict[str, Any]], warnings: list[dict[str, Any]],
) -> dict[str, Any]:
    expiry = timestamp + timedelta(seconds=RECEIPT_TTL_SECONDS)
    body = {
        "validationStatus": status,
        "valid": status == "PASS",
        "contentHash": content_hash,
        "engineProtocolVersion": ENGINE_PROTOCOL_VERSION,
        "validatorVersion": VALIDATOR_VERSION,
        "validatedAt": _iso_ms(timestamp),
        "expiry": _iso_ms(expiry),
        "errors": errors,
        "warnings": warnings,
    }
    body["receiptHash"] = _receipt_hash({
        "validationStatus": status, "contentHash": content_hash,
        "engineProtocolVersion": ENGINE_PROTOCOL_VERSION,
        "validatorVersion": VALIDATOR_VERSION, "expiry": body["expiry"],
    })
    return body


def _iso_ms(value: datetime) -> str:
    return (value.astimezone(UTC).strftime("%Y-%m-%dT%H:%M:%S.")
            + f"{value.microsecond // 1000:03d}Z")


__all__ = ["ENGINE_PROTOCOL_VERSION", "validate_definition"]
