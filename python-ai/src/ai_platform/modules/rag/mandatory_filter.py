"""Mandatory Filter 与 Metadata Filter（CONTRACT-012 §5；M4.2）。

## 核心原则

- **Mandatory Filter 由可信服务端生成，用户/模型不能移除或覆盖**：
  tenant_id / knowledge_base_id / generation_id / document_id 集合 /
  document_version_id 集合 / document_status / ACL 主体 / authorization_epoch；
- **Metadata Filter 只能缩小授权范围**（字段白名单 + 操作符白名单 + 类型/长度/复杂度限制）；
- **空授权集合必须拒绝**（不是「无过滤」，CONTRACT-012 §5.5）：空集合 → 403
  ``KB_RETRIEVAL_EMPTY_AUTHORIZATION``；
- 禁止把「过滤条件」写成原始 SQL / 原生过滤表达式。

⚠️ 本模块只依赖 core（分层契约）。
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any

from ai_platform.core.errors import PlatformError

ALLOWED_OPERATORS = frozenset({"EQ", "IN", "RANGE", "EXISTS"})
ALLOWED_FIELDS = frozenset({"documentType", "department", "language", "year", "tag"})
MAX_VALUES = 50
MAX_EXPRESSION_COUNT = 10
MAX_STRING_LENGTH = 200
FORBIDDEN_FIELDS = frozenset({
    "tenantId", "tenant_id", "acl", "aclSubjects", "generationId", "generation_id",
    "documentStatus", "document_status", "authorizationEpoch", "knowledgeBaseId",
})


def _filter_invalid(message: str) -> PlatformError:
    return PlatformError("KB_RETRIEVAL_FILTER_INVALID", message, status_code=422)


@dataclass(frozen=True, slots=True)
class MandatoryFilter:
    """服务端生成的强制过滤条件（不可被用户覆盖）。"""

    tenant_id: int
    knowledge_base_id: int
    generation_id: str
    authorized_document_ids: tuple[str, ...]
    authorized_document_version_ids: tuple[str, ...]
    authorization_epoch: int
    acl_subjects: tuple[str, ...] = ()
    document_status: str = "READY"

    def is_empty(self) -> bool:
        return not self.authorized_document_ids and not self.authorized_document_version_ids


@dataclass(frozen=True, slots=True)
class MetadataClause:
    field: str
    operator: str
    values: tuple[Any, ...] = ()


@dataclass(frozen=True, slots=True)
class MetadataFilter:
    """用户可控的 Metadata Filter（只能进一步缩窄授权范围）。"""

    clauses: tuple[MetadataClause, ...] = field(default_factory=tuple)

    def is_empty(self) -> bool:
        return not self.clauses


def build_mandatory_filter(
    *,
    tenant_id: int,
    knowledge_base_id: int,
    generation_id: str,
    authorized_document_ids: list[str],
    authorized_document_version_ids: list[str],
    authorization_epoch: int,
    acl_subjects: tuple[str, ...] = (),
    document_status: str = "READY",
) -> MandatoryFilter:
    """构造 Mandatory Filter。

    ⚠️ 空授权集 → 403 KB_RETRIEVAL_EMPTY_AUTHORIZATION（禁止退化为仅 Tenant Filter）。
    """
    if not generation_id:
        raise PlatformError("KB_RETRIEVAL_GENERATION_UNAVAILABLE",
                            "generation_id is required", status_code=409)
    if document_status != "READY":
        raise _filter_invalid("document_status in Mandatory Filter must be READY")
    if not authorized_document_ids or not authorized_document_version_ids:
        raise PlatformError(
            "KB_RETRIEVAL_EMPTY_AUTHORIZATION",
            "no authorized documents for retrieval (empty authorization set must be rejected)",
            status_code=403,
        )
    return MandatoryFilter(
        tenant_id=tenant_id,
        knowledge_base_id=knowledge_base_id,
        generation_id=generation_id,
        authorized_document_ids=tuple(str(d) for d in authorized_document_ids),
        authorized_document_version_ids=tuple(str(v) for v in authorized_document_version_ids),
        authorization_epoch=authorization_epoch,
        acl_subjects=tuple(acl_subjects),
        document_status=document_status,
    )


def parse_metadata_filter(raw: dict[str, Any] | None) -> MetadataFilter:
    """解析用户 Metadata Filter（白名单校验；拒绝越权字段/操作符/原始表达式）。"""
    if raw is None:
        return MetadataFilter()
    if not isinstance(raw, dict):
        raise _filter_invalid("metadata filter must be an object")
    clauses_raw = raw.get("clauses")
    if clauses_raw is None:
        # 单条件形态：{field, operator, values}
        if "field" in raw:
            clauses_raw = [raw]
        else:
            raise _filter_invalid("metadata filter requires clauses")
    if not isinstance(clauses_raw, list) or len(clauses_raw) > MAX_EXPRESSION_COUNT:
        raise _filter_invalid(f"metadata filter supports at most {MAX_EXPRESSION_COUNT} clauses")

    clauses: list[MetadataClause] = []
    for index, clause_raw in enumerate(clauses_raw):
        if not isinstance(clause_raw, dict):
            raise _filter_invalid(f"clauses[{index}] must be an object")
        field_name = clause_raw.get("field")
        operator = clause_raw.get("operator")
        if not isinstance(field_name, str) or field_name not in ALLOWED_FIELDS:
            raise _filter_invalid(f"clauses[{index}].field is not allowed")
        if operator not in ALLOWED_OPERATORS:
            raise _filter_invalid(f"clauses[{index}].operator is not allowed")
        if clause_raw.get("sql") is not None or clause_raw.get("expression") is not None:
            raise _filter_invalid("raw sql/expression is not allowed")
        values_raw = clause_raw.get("values")
        if values_raw is None:
            values_raw = []
        if not isinstance(values_raw, list) or len(values_raw) > MAX_VALUES:
            raise _filter_invalid(f"clauses[{index}].values must be a list (max {MAX_VALUES})")
        for value in values_raw:
            if isinstance(value, str) and len(value) > MAX_STRING_LENGTH:
                raise _filter_invalid(f"clauses[{index}].values string too long")
            if not isinstance(value, (str, int, float, bool)):
                raise _filter_invalid(f"clauses[{index}].values only support scalar types")
        if operator == "RANGE" and len(values_raw) != 2:
            raise _filter_invalid("RANGE requires exactly two values [from, to]")
        if operator in ("EQ", "IN") and not values_raw and operator == "EQ":
            raise _filter_invalid("EQ requires exactly one value")
        clauses.append(MetadataClause(field=field_name, operator=operator,
                                      values=tuple(values_raw)))
    return MetadataFilter(clauses=tuple(clauses))


def effective_filter(mandatory: MandatoryFilter,
                     metadata: MetadataFilter | None) -> dict[str, Any]:
    """合并结果（Mandatory 在前，Metadata 只能追加）。

    ⚠️ Metadata Filter 不可能移除 Mandatory 条件：这里以结构化字典表达，
    查询层必须始终以 Mandatory 字段为先（禁止客户端传入覆盖）。
    """
    merged: dict[str, Any] = {
        "tenantId": mandatory.tenant_id,
        "knowledgeBaseId": mandatory.knowledge_base_id,
        "generationId": mandatory.generation_id,
        "authorizedDocumentIds": list(mandatory.authorized_document_ids),
        "authorizedDocumentVersionIds": list(mandatory.authorized_document_version_ids),
        "documentStatus": mandatory.document_status,
        "authorizationEpoch": mandatory.authorization_epoch,
        "aclSubjects": list(mandatory.acl_subjects),
    }
    if metadata is not None and not metadata.is_empty():
        merged["metadata"] = [
            {"field": c.field, "operator": c.operator, "values": list(c.values)}
            for c in metadata.clauses
        ]
    return merged


def filter_summary(mandatory: MandatoryFilter, metadata: MetadataFilter | None) -> dict[str, Any]:
    """写入 retrieval_record.filter_summary 的摘要（不含正文）。"""
    return {
        "documentCount": len(mandatory.authorized_document_ids),
        "versionCount": len(mandatory.authorized_document_version_ids),
        "generationId": mandatory.generation_id,
        "authorizationEpoch": mandatory.authorization_epoch,
        "metadataClauseCount": 0 if metadata is None else len(metadata.clauses),
    }


__all__ = [
    "ALLOWED_FIELDS",
    "ALLOWED_OPERATORS",
    "MandatoryFilter",
    "MetadataClause",
    "MetadataFilter",
    "build_mandatory_filter",
    "effective_filter",
    "filter_summary",
    "parse_metadata_filter",
]