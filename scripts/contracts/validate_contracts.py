"""契约产物校验（L2 语法 + L3 语义 + 跨文件引用完整性）

用法：
    python scripts/contracts/validate_contracts.py
    python scripts/contracts/validate_contracts.py --verbose

退出码：0 全部通过，1 有失败项

覆盖（对齐 CONTRACT-001 §13 四级验收）：
  L2 语法有效  YAML / JSON 可解析
  L3 语义有效  Schema 结构正确、$ref 引用完整、错误码引用已注册
  L4 兼容有效  （未实现——见 CONTRACT-001 §13.3，需真实实现与契约测试）

⚠️ 本脚本通过 ≠ 接口已实现。见 CONTRACT-001 §13.3。
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CONTRACTS = ROOT / "contracts"

errors: list[str] = []
warnings: list[str] = []
stats: dict[str, int] = {}


def fail(msg: str) -> None:
    errors.append(msg)


def warn(msg: str) -> None:
    warnings.append(msg)


# ---------------------------------------------------------------------------
# 依赖检测（缺失时降级，不静默跳过）
# ---------------------------------------------------------------------------
try:
    import yaml
    HAS_YAML = True
except ImportError:
    HAS_YAML = False
    warn("PyYAML 未安装，跳过 YAML 内容校验（仅校验可解析性与结构）")

try:
    import jsonschema
    HAS_JSONSCHEMA = True
except ImportError:
    HAS_JSONSCHEMA = False
    warn("jsonschema 未安装，Schema 元结构校验降级为人工规则")

# ⚠️ 依赖缺失不得静默通过。
#    实测发现：用无依赖的解释器运行时，多项检查被跳过但结果仍是 PASS，
#    这会让人误以为校验通过。必须显式失败。
#
#    若确实需要在无依赖环境跑「仅语法」模式，须显式传 --allow-degraded。
_ALLOW_DEGRADED = "--allow-degraded" in sys.argv

if not HAS_YAML or not HAS_JSONSCHEMA:
    missing = []
    if not HAS_YAML:
        missing.append("PyYAML")
    if not HAS_JSONSCHEMA:
        missing.append("jsonschema")
    msg = (f"校验依赖缺失: {', '.join(missing)} —— L3/L4 检查将无法执行")
    if _ALLOW_DEGRADED:
        warn(msg + "（因 --allow-degraded 而放行，结果不完整）")
    else:
        fail(msg + "。请在有依赖的环境中运行（如项目 venv），"
                   "或显式传 --allow-degraded 仅做语法校验")


# ---------------------------------------------------------------------------
# L2: 语法校验
# ---------------------------------------------------------------------------
def check_json_syntax() -> list[Path]:
    files = sorted(CONTRACTS.rglob("*.json"))
    stats["json"] = len(files)
    ok = []
    for p in files:
        rel = p.relative_to(ROOT).as_posix()
        try:
            data = json.loads(p.read_text(encoding="utf-8"))
        except json.JSONDecodeError as e:
            fail(f"[L2/JSON] {rel}: 解析失败 — {e}")
            continue
        ok.append(p)
        # 基本元数据
        if p.name.endswith(".schema.json"):
            if "$schema" not in data:
                warn(f"[L3] {rel}: schema 文件缺 $schema 声明")
            if "$id" not in data and "title" not in data:
                warn(f"[L3] {rel}: schema 文件既无 $id 也无 title")
    return ok


def check_yaml_syntax() -> list[Path]:
    files = sorted(list(CONTRACTS.rglob("*.yaml")) + list(CONTRACTS.rglob("*.yml")))
    stats["yaml"] = len(files)
    ok = []
    for p in files:
        rel = p.relative_to(ROOT).as_posix()
        text = p.read_text(encoding="utf-8")
        if not HAS_YAML:
            # 降级：至少检查不是明显空文件
            if not text.strip():
                fail(f"[L2/YAML] {rel}: 空文件")
            else:
                ok.append(p)
            continue
        try:
            data = yaml.safe_load(text)
        except yaml.YAMLError as e:
            fail(f"[L2/YAML] {rel}: 解析失败 — {e}")
            continue
        if data is None:
            fail(f"[L2/YAML] {rel}: 内容为空")
            continue
        ok.append(p)
    return ok


# ---------------------------------------------------------------------------
# L3: 错误码注册表语义校验
# ---------------------------------------------------------------------------
ERROR_CODE_PATTERN = re.compile(r"^[A-Z][A-Z0-9_]*$")
VALID_HTTP = {200, 201, 202, 204, 400, 401, 403, 404, 405, 409, 410, 412, 413,
              415, 422, 428, 429, 500, 501, 503, 504}


def check_error_catalog() -> None:
    if not HAS_YAML:
        return
    p = CONTRACTS / "errors" / "error-catalog.yaml"
    if not p.exists():
        fail("[L3/errors] 缺少 error-catalog.yaml")
        return

    data = yaml.safe_load(p.read_text(encoding="utf-8"))
    modules = data.get("modules") or {}
    errors_def = data.get("errors") or {}
    stats["error_codes"] = len(errors_def)

    if not modules:
        fail("[L3/errors] modules 段缺失或为空")
    if not errors_def:
        fail("[L3/errors] errors 段缺失或为空")
        return

    seen_http_retry: dict[tuple, list[str]] = {}

    for code, spec in errors_def.items():
        loc = f"[L3/errors] {code}"

        if not ERROR_CODE_PATTERN.match(code):
            fail(f"{loc}: 错误码格式非法（须 ^[A-Z][A-Z0-9_]*$）")

        if not isinstance(spec, dict):
            fail(f"{loc}: 定义必须是对象")
            continue

        for field in ("module", "httpStatus", "retryable", "message", "description", "owner"):
            if field not in spec:
                fail(f"{loc}: 缺少必填字段 {field}")

        module = spec.get("module")
        if module and module not in modules:
            fail(f"{loc}: module={module} 未在 modules 中注册")

        status = spec.get("httpStatus")
        if status is not None:
            if not isinstance(status, int):
                fail(f"{loc}: httpStatus 必须是整数")
            elif status not in VALID_HTTP:
                warn(f"{loc}: httpStatus={status} 不在常用集合内")

        rc = spec.get("retryable")
        if not isinstance(rc, bool):
            fail(f"{loc}: retryable 必须是布尔值（不得用字符串）")

        # retryable 与 httpStatus 的一致性提示（不强制，因为规则允许例外）
        if isinstance(rc, bool) and isinstance(status, int):
            key = (status, rc)
            seen_http_retry.setdefault(key, []).append(code)

        # legacyCode 若存在，必须是合法格式
        legacy = spec.get("legacyCode")
        if legacy and not ERROR_CODE_PATTERN.match(str(legacy)):
            fail(f"{loc}: legacyCode 格式非法")

        # 描述不得为空
        if not str(spec.get("description", "")).strip():
            fail(f"{loc}: description 不得为空")

    # 提示：同一 httpStatus 同时出现 retryable true/false 的情况需人工复核
    by_status: dict[int, set[bool]] = {}
    for (status, rc) in seen_http_retry:
        by_status.setdefault(status, set()).add(rc)
    for status, rcs in by_status.items():
        if len(rcs) > 1:
            codes = seen_http_retry[(status, True)] + seen_http_retry[(status, False)]
            warn(
                f"[L3/errors] httpStatus={status} 同时存在 retryable=true 与 false"
                f"（{', '.join(sorted(codes))}）——须逐个人工确认，不可由状态码推导"
            )

    check_error_prefix_policy(errors_def, modules)
    check_tenant_error_codes(errors_def, modules)
    check_common_sec_error_codes(errors_def, modules)
    check_auth_error_codes(errors_def)
    check_member_error_codes(errors_def, modules)
    check_internal_error_codes(errors_def, modules)


# DEC-DB-006：4 个成员/邀请错误码 —— 固化断言，删/改即 FAIL
MEMBER_ERROR_EXPECT = {
    "MEMBER_INVITATION_NOT_FOUND": ("MEMBER", 404),
    "MEMBER_INVITATION_ALREADY_EXISTS": ("MEMBER", 409),
    "MEMBER_INVITATION_STATE_CONFLICT": ("MEMBER", 409),
    "MEMBER_INVITATION_TOKEN_INVALID": ("MEMBER", 403),
}


# DEC-API-009：INTERNAL_UNEXPECTED_ERROR（500）—— 固化断言，删/改即 FAIL
INTERNAL_ERROR_EXPECT = {
    "INTERNAL_UNEXPECTED_ERROR": ("INTERNAL", 500),
}


def check_internal_error_codes(errors_def: dict, modules: dict) -> None:
    """DEC-API-009：INTERNAL 模块与 500 码已注册（CONTRACT-015 §5.1 与 catalog 不再漂移）。"""
    if "INTERNAL" not in modules:
        fail("[L3/errors] DEC-API-009：catalog.modules 缺 INTERNAL 模块")
    for code, (mod, status) in INTERNAL_ERROR_EXPECT.items():
        spec = errors_def.get(code)
        if not spec:
            fail(f"[L3/errors] DEC-API-009：内部异常错误码缺失: {code}")
            continue
        if spec.get("module") != mod:
            fail(f"[L3/errors] {code}.module 应为 {mod}，实际={spec.get('module')}")
        if spec.get("httpStatus") != status:
            fail(f"[L3/errors] {code}.httpStatus 应为 {status}，实际={spec.get('httpStatus')}")
        if spec.get("retryable") is not False:
            fail(f"[L3/errors] {code}.retryable 应为 false，实际={spec.get('retryable')}")


def check_member_error_codes(errors_def: dict, modules: dict) -> None:
    """DEC-DB-006：成员邀请错误码已注册且属性正确（GAP-TC002-001 / -004 回归门禁）。"""
    if "MEMBER" not in modules:
        fail("[L3/errors] DEC-DB-006：catalog.modules 缺 MEMBER 模块")
    for code, (mod, status) in MEMBER_ERROR_EXPECT.items():
        spec = errors_def.get(code)
        if not spec:
            fail(f"[L3/errors] DEC-DB-006：成员错误码缺失: {code}")
            continue
        if spec.get("module") != mod:
            fail(f"[L3/errors] {code}.module 应为 {mod}，实际={spec.get('module')}")
        if spec.get("httpStatus") != status:
            fail(f"[L3/errors] {code}.httpStatus 应为 {status}，实际={spec.get('httpStatus')}")


# DEC-API-007：AUTH_TOKEN_EXPIRED 注册 + 映射码/reasonCode 守卫
AUTH_MAPPED_ONLY = frozenset({"AUTH_TOKEN_INVALID", "AUTH_PERMISSION_DENIED"})

# AUTH-SPEC-001 §17 的 13 个非冻结 reasonCode（授权判定词汇，非 HTTP 错误码）
AUTH_REASON_CODE_VOCAB = frozenset({
    "AUTHENTICATION_REQUIRED", "TENANT_MISMATCH", "ACTION_NOT_REGISTERED",
    "ACTION_DISABLED", "PERMISSION_DENIED", "RESOURCE_SCOPE_DENIED",
    "RESOURCE_ACCESS_REVOKED", "POLICY_DENIED", "APPROVAL_REQUIRED",
    "APPROVAL_INVALID", "APPROVAL_REPLAYED", "DELEGATION_SCOPE_MISMATCH",
    "AUTHORIZATION_UNAVAILABLE",
})


def check_auth_error_codes(errors_def: dict) -> None:
    """DEC-API-007：AUTH_TOKEN_EXPIRED 已注册；映射码与 reasonCode 词汇不得进 catalog。"""
    spec = errors_def.get("AUTH_TOKEN_EXPIRED")
    if not spec:
        fail("[L3/errors] DEC-API-007：认证错误码缺失: AUTH_TOKEN_EXPIRED")
    else:
        if spec.get("module") != "AUTH":
            fail(f"[L3/errors] AUTH_TOKEN_EXPIRED.module 应为 AUTH，实际={spec.get('module')}")
        if spec.get("httpStatus") != 401:
            fail(f"[L3/errors] AUTH_TOKEN_EXPIRED.httpStatus 应为 401，实际={spec.get('httpStatus')}")
        if spec.get("retryable") is not False:
            fail("[L3/errors] AUTH_TOKEN_EXPIRED.retryable 应为 false")
    leaked_map = sorted(AUTH_MAPPED_ONLY & set(errors_def))
    if leaked_map:
        fail(f"[L3/errors] DEC-API-007 §2.1：以下 AUTH 建议码应映射冻结码、不得注册同义码: {leaked_map}")
    leaked_reason = sorted(AUTH_REASON_CODE_VOCAB & set(errors_def))
    if leaked_reason:
        fail(f"[L3/errors] DEC-API-007 §2.2：reasonCode 词汇不得登记为 HTTP 错误码: {leaked_reason}")


# DEC-API-005 裁定的租户管理错误码（含 422 通用校验码）——固化断言，删/改即 FAIL
TENANT_ERROR_EXPECT = {
    "TENANT_ALREADY_EXISTS": ("TENANT", 409),
    "TENANT_NOT_FOUND": ("TENANT", 404),
    "TENANT_STATE_CONFLICT": ("TENANT", 409),
    "TENANT_CONTEXT_MISMATCH": ("TENANT", 403),
    "COMMON_SCHEMA_INVALID": ("COMMON", 422),
}

# DEC-API-006：8 个 COMMON_* + 8 个 SEC_* ——固化断言，删/改即 FAIL
COMMON_SEC_ERROR_EXPECT = {
    "COMMON_INVALID_ARGUMENT": ("COMMON", 400),
    "COMMON_RESOURCE_NOT_FOUND": ("COMMON", 404),
    "COMMON_VERSION_MISMATCH": ("COMMON", 412),
    "COMMON_STATE_CONFLICT": ("COMMON", 409),
    "COMMON_IDEMPOTENCY_CONFLICT": ("COMMON", 409),
    "COMMON_PRECONDITION_REQUIRED": ("COMMON", 428),
    "COMMON_REQUEST_TOO_LARGE": ("COMMON", 413),
    "COMMON_METHOD_NOT_ALLOWED": ("COMMON", 405),
    "SEC_DELEGATION_REVOKED": ("SEC", 403),
    "SEC_RUN_BINDING_MISMATCH": ("SEC", 403),
    "SEC_TENANT_BINDING_MISMATCH": ("SEC", 403),
    "SEC_MANIFEST_HASH_MISMATCH": ("SEC", 403),
    "SEC_AUTHORIZATION_STALE": ("SEC", 403),
    "SEC_AUTHORIZATION_UNAVAILABLE": ("SEC", 503),
    "SEC_APPROVAL_REQUIRED": ("SEC", 403),
    "SEC_APPROVAL_INVALID": ("SEC", 403),
}

# DEC-API-006 §2.2.1：映射到冻结码的建议码**不得**注册为新常量（防同义码）
SEC_MAPPED_ONLY = frozenset({
    "SEC_INVALID_DELEGATION", "SEC_INVALID_SIGNATURE", "SEC_INVALID_ISSUER",
    "SEC_INVALID_AUDIENCE", "SEC_DELEGATION_EXPIRED", "SEC_ACTION_NOT_ALLOWED",
    "SEC_RESOURCE_SCOPE_DENIED", "SEC_SERVICE_IDENTITY_INVALID",
    "SEC_APPROVAL_CONSUMED",
})


def check_common_sec_error_codes(errors_def: dict, modules: dict) -> None:
    """DEC-API-006：COMMON_* 与 SEC_* 错误码已注册且属性正确（遗留 001 回归门禁）。"""
    if "SEC" not in modules:
        fail("[L3/errors] DEC-API-006：catalog.modules 缺 SEC 模块")
    for code, (mod, status) in COMMON_SEC_ERROR_EXPECT.items():
        spec = errors_def.get(code)
        if not spec:
            fail(f"[L3/errors] DEC-API-006：错误码缺失: {code}")
            continue
        if spec.get("module") != mod:
            fail(f"[L3/errors] {code}.module 应为 {mod}，实际={spec.get('module')}")
        if spec.get("httpStatus") != status:
            fail(f"[L3/errors] {code}.httpStatus 应为 {status}，实际={spec.get('httpStatus')}")
    leaked = sorted(SEC_MAPPED_ONLY & set(errors_def))
    if leaked:
        fail(f"[L3/errors] DEC-API-006 §2.2.1：以下 SEC 建议码应映射冻结码、不得注册同义码: {leaked}")


def check_tenant_error_codes(errors_def: dict, modules: dict) -> None:
    """DEC-API-005：租户管理错误码已注册且属性正确（GAP-TC001-004 回归门禁）。"""
    if "TENANT" not in modules:
        fail("[L3/errors] DEC-API-005：catalog.modules 缺 TENANT 模块")
    for code, (mod, status) in TENANT_ERROR_EXPECT.items():
        spec = errors_def.get(code)
        if not spec:
            fail(f"[L3/errors] DEC-API-005：租户相关错误码缺失: {code}")
            continue
        if spec.get("module") != mod:
            fail(f"[L3/errors] {code}.module 应为 {mod}，实际={spec.get('module')}")
        if spec.get("httpStatus") != status:
            fail(f"[L3/errors] {code}.httpStatus 应为 {status}，实际={spec.get('httpStatus')}")


# DEC-API-001 §2.1：存量 22 个码冻结，不得改名。此处固化名单，
# 一旦有人改动存量码值，校验立即失败。
FROZEN_CODES = frozenset({
    "UNAUTHORIZED", "SERVICE_IDENTITY_REJECTED", "DELEGATION_INVALID",
    "DELEGATION_EXPIRED", "DELEGATION_SCOPE_EXCEEDED", "ACCESS_DENIED",
    "ACCESS_REVOKED",
    "APPROVAL_NOT_FOUND", "APPROVAL_STATE_INVALID", "APPROVAL_EXPIRED",
    "APPROVAL_REVOKED", "APPROVAL_ALREADY_CONSUMED", "APPROVAL_BINDING_MISMATCH",
    "APPROVAL_NOT_PERMITTED", "APPROVAL_DECISION_DUPLICATED",
    "RUN_BUDGET_EXCEEDED", "TOOL_RESULT_UNKNOWN", "TOOL_SCHEMA_INVALID",
    "UPSTREAM_UNAVAILABLE", "UPSTREAM_TIMEOUT",
    "CONFIG_VALIDATION_FAILED", "CONFIG_VALIDATION_INDETERMINATE",
    "TOOL_EXECUTION_FAILED", "TOOL_EXECUTION_IN_PROGRESS",
})


def check_error_prefix_policy(errors_def: dict, modules: dict) -> None:
    """DEC-API-001 §2.2：新增码必须带模块前缀或显式标注 generic。

    存量码（FROZEN_CODES）豁免——它们按裁定冻结，不追溯前缀规范。
    """
    prefix_of = {
        "COMMON": "COMMON_", "AUTH": "AUTH_", "MODEL": "MODEL_", "KB": "KB_",
        "AGENT": "AGENT_", "RUN": "RUN_", "APPROVAL": "APPROVAL_",
        "FILE": "FILE_", "CONFIG": "CONFIG_", "EVAL": "EVAL_",
        "TENANT": "TENANT_", "SEC": "SEC_", "MEMBER": "MEMBER_",
        "INTERNAL": "INTERNAL_", "PROMPT": "PROMPT_",
    }

    missing_frozen = FROZEN_CODES - set(errors_def)
    if missing_frozen:
        fail(
            "[L3/errors] DEC-API-001 §2.1 规定存量码冻结，但以下码已消失: "
            f"{sorted(missing_frozen)}"
        )

    # 守卫：catalog.modules 中每个模块都应有前缀登记，否则前缀校验会静默跳过
    orphan_modules = sorted(set(modules) - set(prefix_of))
    if orphan_modules:
        fail(
            "[L3/errors] 模块缺前缀登记，前缀校验会静默跳过: "
            f"{orphan_modules} —— 见 DEC-API-005 §2.1"
        )

    for code, spec in errors_def.items():
        if code in FROZEN_CODES:
            continue  # 存量豁免

        module = spec.get("module")
        expected = prefix_of.get(module)
        is_generic = bool(spec.get("generic"))

        if is_generic:
            continue  # §2.2 例外：显式标注通用码

        if expected and not code.startswith(expected):
            fail(
                f"[L3/errors] 新增码 {code} 未带模块前缀（module={module} "
                f"应为 {expected}*，且未标注 generic: true）——见 DEC-API-001 §2.2"
            )

        # 新增码建议带 sinceVersion，便于版本追踪（不强制）
        if "sinceVersion" not in spec:
            warn(f"[L3/errors] 新增码 {code} 缺 sinceVersion")


# ---------------------------------------------------------------------------
# L3: JSON Schema 内部一致性（$ref 可解析）
# ---------------------------------------------------------------------------
def collect_schema_ids() -> dict[str, Path]:
    ids: dict[str, Path] = {}
    for p in CONTRACTS.rglob("*.schema.json"):
        try:
            data = json.loads(p.read_text(encoding="utf-8"))
        except json.JSONDecodeError:
            continue
        sid = data.get("$id")
        if isinstance(sid, str):
            ids[sid] = p
    return ids


def check_schema_refs(schema_files: list[Path]) -> None:
    ids = collect_schema_ids()

    for p in schema_files:
        rel = p.relative_to(ROOT).as_posix()
        try:
            data = json.loads(p.read_text(encoding="utf-8"))
        except json.JSONDecodeError:
            continue

        refs = []

        def walk(node):
            if isinstance(node, dict):
                for k, v in node.items():
                    if k == "$ref" and isinstance(v, str):
                        refs.append(v)
                    else:
                        walk(v)
            elif isinstance(node, list):
                for item in node:
                    walk(item)

        walk(data)

        for ref in refs:
            # 忽略外部标准 schema
            if ref.startswith("https://json-schema.org"):
                continue
            if ref.startswith("#"):
                # 本地指针，检查能否在本文档内解析
                if not _resolve_local_pointer(data, ref):
                    fail(f"[L3/{rel}] $ref 本地指针无法解析: {ref}")
                continue
            if ref.startswith("https://enterprise-ai-platform/"):
                if ref not in ids:
                    warn(f"[L3/{rel}] $ref 指向未登记的 $id: {ref}")
                continue
            # 相对路径
            target = (p.parent / ref).resolve()
            if not target.exists():
                fail(f"[L3/{rel}] $ref 目标文件不存在: {ref}")

        # examples 若存在，用自身 schema 校验（自检）
        if HAS_JSONSCHEMA and "examples" in data:
            try:
                validator_cls = jsonschema.validators.validator_for(data)
                validator_cls.check_schema(data)
                for i, ex in enumerate(data.get("examples") or []):
                    validator_cls(data).validate(ex)
            except jsonschema.SchemaError as e:
                fail(f"[L3/{rel}] Schema 本身非法: {e.message}")
            except jsonschema.ValidationError as e:
                fail(f"[L3/{rel}] 自带 example 未通过自身 Schema 校验: {e.message}")
            except Exception as e:  # noqa: BLE001
                warn(f"[L3/{rel}] example 校验跳过: {e}")

    stats["schema_ids"] = len(ids)


def _resolve_local_pointer(doc, pointer: str) -> bool:
    if pointer in ("", "#"):
        return True
    if not pointer.startswith("#/"):
        return False
    node = doc
    for raw in pointer[2:].split("/"):
        token = raw.replace("~1", "/").replace("~0", "~")
        if isinstance(node, dict):
            if token not in node:
                return False
            node = node[token]
        elif isinstance(node, list):
            try:
                node = node[int(token)]
            except (ValueError, IndexError):
                return False
        else:
            return False
    return True


# ---------------------------------------------------------------------------
# L3: 文档 ↔ 契约 引用完整性
# ---------------------------------------------------------------------------
def check_doc_references() -> None:
    docs_dir = ROOT / "docs" / "07-接口与事件契约"
    if not docs_dir.is_dir():
        warn("[L3/docs] docs/07-接口与事件契约 目录不存在")
        return

    api_docs = sorted(docs_dir.glob("API-*.md"))
    stats["api_docs"] = len(api_docs)

    # 检查契约映射表中提到的 contracts/ 文件是否真实存在
    index = docs_dir / "CONTRACT-001-契约产物清单与目录映射.md"
    if not index.exists():
        fail("[L3/docs] 缺少 CONTRACT-001 契约产物清单与目录映射")
        return

    text = index.read_text(encoding="utf-8")
    referenced = set(re.findall(r"`(contracts/[^`\s]+)`", text))
    missing = []
    for ref in sorted(referenced):
        if "*" in ref or "{" in ref:
            continue
        if not (ROOT / ref).exists():
            missing.append(ref)

    if missing:
        # 计划中的文件尚未创建属正常，降级为提示
        warn(
            f"[L3/docs] CONTRACT-001 引用但尚未创建的契约文件 {len(missing)} 个"
            f"（属建设期正常状态）: {', '.join(missing[:5])}"
            + (" ..." if len(missing) > 5 else "")
        )

    # 每个 API-0xx 文档是否存在（仅统计）
    existing_ids = {p.name.split("-")[1] for p in api_docs if p.name.startswith("API-")}


# ---------------------------------------------------------------------------
# L3: OpenAPI 公共 Schema 校验（CONTRACT-002 落地）
# ---------------------------------------------------------------------------
OPENAPI_COMMON = CONTRACTS / "openapi" / "common"

REQUIRED_COMMON_SCHEMAS = {
    "schemas/identifiers.yaml": ["Identifier", "NullableIdentifier"],
    "schemas/timestamps.yaml": ["UtcTimestamp", "NullableUtcTimestamp"],
    "schemas/common.yaml": ["TraceId", "CurrencyCode", "DecimalAmount", "Money",
                            "SuccessEnvelope"],
    "schemas/error.yaml": ["ErrorFieldDetail", "ErrorDetails", "ErrorBody",
                           "ErrorResponse"],
    "schemas/pagination.yaml": ["PaginationRequest", "PageMetadata", "PaginatedData",
                                "PaginatedResponse"],
    "parameters/idempotency-key.yaml": ["IdempotencyKey"],
    "parameters/if-match.yaml": ["IfMatch"],
    "parameters/last-event-id.yaml": ["LastEventId"],
}


def check_openapi_common() -> None:
    """校验 CONTRACT-002 的 8 个公共契约文件与必要 schema 是否存在。"""
    if not HAS_YAML:
        return

    total = 0
    for rel, required_names in REQUIRED_COMMON_SCHEMAS.items():
        path = OPENAPI_COMMON / rel
        if not path.exists():
            fail(f"[L3/openapi-common] 缺少文件: {rel}")
            continue

        try:
            data = yaml.safe_load(path.read_text(encoding="utf-8"))
        except yaml.YAMLError as e:
            fail(f"[L3/openapi-common] {rel} YAML 解析失败: {e}")
            continue

        comp = (data or {}).get("components") or {}
        bucket = comp.get("schemas") or comp.get("parameters") or {}
        total += len(bucket)

        for name in required_names:
            if name not in bucket:
                fail(f"[L3/openapi-common] {rel} 缺少定义: {name}")

        # 公共 schema 内不应有悬空的组件内 $ref
        for name, spec in bucket.items():
            for ref in _collect_refs(spec):
                if ref.startswith("#/components/"):
                    parts = ref.lstrip("#/").split("/")
                    node = data
                    ok = True
                    for token in parts:
                        if not isinstance(node, dict) or token not in node:
                            ok = False
                            break
                        node = node[token]
                    if not ok:
                        fail(f"[L3/openapi-common] {rel}#{name} $ref 无法解析: {ref}")

    stats["openapi_common_defs"] = total


def _collect_refs(node) -> list[str]:
    out = []

    def walk(n):
        if isinstance(n, dict):
            for k, v in n.items():
                if k == "$ref" and isinstance(v, str):
                    out.append(v)
                else:
                    walk(v)
        elif isinstance(n, list):
            for item in n:
                walk(item)

    walk(node)
    return out


def check_error_dual_form() -> None:
    """error.yaml（OpenAPI 形态）与 error-response.schema.json（JSON Schema 形态）
    必须是同一契约的两种序列化形态，字段不得漂移。

    这是 CONTRACT-001 / CONTRACT-002 中「单一真源」承诺的可执行保证。
    """
    if not HAS_YAML:
        return

    y_path = OPENAPI_COMMON / "schemas" / "error.yaml"
    j_path = CONTRACTS / "errors" / "error-response.schema.json"
    if not y_path.exists() or not j_path.exists():
        return

    try:
        y = yaml.safe_load(y_path.read_text(encoding="utf-8"))
        j = json.loads(j_path.read_text(encoding="utf-8"))
    except (yaml.YAMLError, json.JSONDecodeError) as e:
        fail(f"[L3/error-dual] 解析失败: {e}")
        return

    ys = ((y or {}).get("components") or {}).get("schemas") or {}
    y_resp = ys.get("ErrorResponse")
    if not y_resp:
        fail("[L3/error-dual] error.yaml 缺少 ErrorResponse")
        return

    # 顶层必填字段
    y_req = set(y_resp.get("required") or [])
    j_req = set(j.get("required") or [])
    if y_req != j_req:
        fail(f"[L3/error-dual] 顶层 required 不一致: yaml={sorted(y_req)} "
             f"json={sorted(j_req)}")

    # error 对象内部必填字段
    y_err = ys.get("ErrorBody") or {}
    j_err = ((j.get("properties") or {}).get("error") or {})
    y_err_req = set(y_err.get("required") or [])
    j_err_req = set(j_err.get("required") or [])
    if y_err_req != j_err_req:
        fail(f"[L3/error-dual] error.required 不一致: yaml={sorted(y_err_req)} "
             f"json={sorted(j_err_req)}")

    # 顶层属性名集合
    y_props = set((y_resp.get("properties") or {}).keys())
    j_props = set((j.get("properties") or {}).keys())
    if y_props != j_props:
        fail(f"[L3/error-dual] 顶层属性不一致: yaml={sorted(y_props)} "
             f"json={sorted(j_props)}")

    stats["error_dual_checked"] = 1


# ---------------------------------------------------------------------------
# L3: 安全契约校验（CONTRACT-003 落地）
# ---------------------------------------------------------------------------
SECURITY_DIR = CONTRACTS / "security"

REQUIRED_SECURITY = {
    "delegation.schema.json": [
        "iss", "aud", "sub", "tenantId", "userId", "runId", "manifestHash",
        "allowedActions", "resourceScopes", "authEpoch", "iat", "exp", "jti",
    ],
    "authorization-context.schema.json": [
        "tenantId", "userId", "runId", "delegationId", "manifestHash",
        "authEpoch", "allowedActions", "resourceScopes", "evaluatedAt",
        "authorizationStatus",
    ],
    "authorization-check-request.schema.json": [
        "delegationId", "tenantId", "userId", "runId", "manifestHash",
        "authEpoch", "action", "resource", "requestId",
    ],
    "authorization-check-response.schema.json": [
        "decision", "authorizationStatus", "evaluatedAt", "authEpoch", "reasonCode",
    ],
    "service-identity.schema.json": ["serviceId", "serviceType", "environment"],
    "approval-ticket.schema.json": [
        "approvalId", "tenantId", "userId", "runId", "toolVersionId",
        "action", "argsHash", "nonce", "expiry", "status",
    ],
    "validation-receipt.schema.json": [
        "validationStatus", "valid", "contentHash", "receiptHash",
        "engineProtocolVersion", "expiry",
    ],
    "manifest.schema.json": [
        "manifestSchemaVersion", "manifestId", "manifestVersion", "createdAt",
        "identity", "agent", "prompts", "models", "tools", "knowledge",
        "execution", "configurationReferences", "integrity",
    ],
    "secret-lease.schema.json": [
        "leaseId", "tenantId", "runId", "providerId", "modelVersionId",
        "purpose", "delegationJti", "issuedAt", "expiresAt", "jti",
    ],
    "secret-lease-request.schema.json": [
        "tenantId", "runId", "providerId", "modelVersionId", "purpose",
        "delegationJti", "requestId",
    ],
    "tool-policy.schema.json": [
        "policyVersionId", "toolId", "toolVersionId", "toolType", "riskLevel",
        "actionPolicies", "resourceScopeType", "networkPolicy", "approvalRequired",
    ],
}


def check_security_schemas() -> None:
    """校验 CONTRACT-003 的 7 个安全契约。"""
    if not SECURITY_DIR.is_dir():
        warn("[L3/security] security/ 目录不存在")
        return

    total = 0
    for fname, required_fields in REQUIRED_SECURITY.items():
        path = SECURITY_DIR / fname
        if not path.exists():
            fail(f"[L3/security] 缺少文件: {fname}")
            continue
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except json.JSONDecodeError as e:
            fail(f"[L3/security] {fname} 解析失败: {e}")
            continue

        total += 1
        req = set(data.get("required") or [])
        missing = [f for f in required_fields if f not in req]
        if missing:
            fail(f"[L3/security] {fname} 缺少必填字段: {missing}")

        # 每个 required 字段必须在 properties 中定义
        props = set((data.get("properties") or {}).keys())
        undefined = [f for f in req if f not in props]
        if undefined:
            fail(f"[L3/security] {fname} required 中的字段未在 properties 定义: {undefined}")

        # 禁止 additionalProperties 放行（安全结构必须封闭）
        if data.get("additionalProperties") is not False:
            fail(f"[L3/security] {fname} 必须设置 additionalProperties: false"
                 "（安全结构不得接受未声明字段）")

        # 每个 example 必须通过自身 Schema 校验
        if HAS_JSONSCHEMA:
            try:
                cls = jsonschema.validators.validator_for(data)
                cls.check_schema(data)
                for i, ex in enumerate(data.get("examples") or []):
                    cls(data).validate(ex)
            except jsonschema.SchemaError as e:
                fail(f"[L3/security] {fname} Schema 本身非法: {e.message}")
            except jsonschema.ValidationError as e:
                fail(f"[L3/security] {fname} example 未通过自身 Schema: {e.message}")

    stats["security_schemas"] = total
    check_security_semantics()


def check_security_semantics() -> None:
    """跨字段语义约束校验。

    标准 JSON Schema 无法表达这类规则（需要 $data 等非标准扩展），
    因此由本函数显式断言。对应各 schema 中 allOf 的 description 说明。

    规则来源：CONTRACT-003 §5.3（sub==userId）、§5.7（禁止通配）。
    """
    if not HAS_JSONSCHEMA:
        return

    delegate = SECURITY_DIR / "delegation.schema.json"
    if not delegate.exists():
        return
    try:
        data = json.loads(delegate.read_text(encoding="utf-8"))
        validator_cls = jsonschema.validators.validator_for(data)
        validator_cls.check_schema(data)
    except json.JSONDecodeError as e:
        fail(f"[L3/security-sem] delegation.schema.json 解析失败: {e}")
        return
    except jsonschema.SchemaError as e:
        fail(f"[L3/security-sem] delegation Schema 非法: {e.message}")
        return

    # --- 规则 1：allowedActions 不得为通配 '*'（Schema 层必须拦住） ---
    base = {
        "iss": "https://platform.internal",
        "aud": "python-ai-engine",
        "sub": "100002",
        "tenantId": "100001",
        "userId": "100002",
        "runId": "100004",
        "manifestHash": "a" * 64,  # DEC-API-004：裸 64 位十六进制
        "allowedActions": ["agent.execute"],
        "resourceScopes": [
            {"resourceType": "agent", "resourceId": "200001",
             "actions": ["agent.execute"]}
        ],
        "authEpoch": 1,
        "iat": 100,
        "exp": 200,
        "jti": "delegation-test",
    }

    # 合法样例：应当通过
    try:
        validator_cls(data).validate(base)
    except jsonschema.ValidationError as e:
        fail(f"[L3/security-sem] 合法 Delegation 被拒: {e.message}")

    # 通配动作：enum 应拒绝
    wildcard = dict(base)
    wildcard["allowedActions"] = ["*"]
    if _validates(validator_cls, data, wildcard):
        fail("[L3/security-sem] allowedActions=['*'] 未被拒绝（enum 应排除通配）")

    # 通配 audience：Schema 只约束格式，需语义规则确认不允许 '*'
    star_aud = dict(base)
    star_aud["aud"] = "*"
    # 这里 '*' 能通过 string 类型约束，属已知限制——由服务端校验。
    # 仅记录为提示，不算失败。
    if _validates(validator_cls, data, star_aud):
        warn("[L3/security-sem] aud='*' 通过 Schema 校验（已知限制：须由服务端拒绝）")

    # resourceId 缺失：应被拒绝（禁止「只限类型不限 ID」）
    no_res_id = dict(base)
    no_res_id["resourceScopes"] = [
        {"resourceType": "agent", "actions": ["agent.execute"]}
    ]
    if _validates(validator_cls, data, no_res_id):
        fail("[L3/security-sem] resourceScopes 缺少 resourceId 未被拒绝")

    # 未声明的额外字段：应被拒绝（additionalProperties: false）
    extra = dict(base)
    extra["isAdmin"] = True
    if _validates(validator_cls, data, extra):
        fail("[L3/security-sem] 未声明字段 isAdmin 未被拒绝")

    # --- 规则 2：sub == userId（Schema 无法表达，须人工/服务端强制） ---
    # 构造反例，确认 Schema 本身不拦（记录该限制，避免误以为已覆盖）
    bad_sub = dict(base)
    bad_sub["sub"] = "999999"
    if _validates(validator_cls, data, bad_sub):
        warn("[L3/security-sem] sub != userId 通过 Schema（已知限制：须由服务端强制，"
             "见 CONTRACT-003 §5.3）")

    # --- 规则 3：exp > iat（同上） ---
    bad_exp = dict(base)
    bad_exp["iat"] = 200
    bad_exp["exp"] = 100
    if _validates(validator_cls, data, bad_exp):
        warn("[L3/security-sem] exp <= iat 通过 Schema（已知限制：须由服务端强制）")

    stats["security_semantics"] = 6
    _check_secret_lease_semantics()


def _check_secret_lease_semantics() -> None:
    """SecretLease（SC-005）语义断言。

    1. 响应侧必须带 secretRef 或 secretValue（二者至少其一）
    2. 请求侧**不得**出现秘密字段（secretValue / apiKey 等）
    3. 请求侧 secret 字段必须是 additionalProperties:false 才安全
    """
    if not HAS_JSONSCHEMA:
        return
    req_path = SECURITY_DIR / "secret-lease-request.schema.json"
    resp_path = SECURITY_DIR / "secret-lease.schema.json"
    if not req_path.exists() or not resp_path.exists():
        return

    try:
        req = json.loads(req_path.read_text(encoding="utf-8"))
        resp = json.loads(resp_path.read_text(encoding="utf-8"))
        rq = jsonschema.validators.validator_for(req)
        rp = jsonschema.validators.validator_for(resp)
    except Exception:  # noqa: BLE001
        return

    # 1) 请求侧不得有秘密字段
    req_props = set((req.get("properties") or {}).keys())
    forbidden_in_req = {"secretValue", "apiKey", "password", "accessToken"}
    hit = sorted(req_props & forbidden_in_req)
    if hit:
        fail("[L3/security-sem] secret-lease-request 含秘密字段: %s" % hit)

    if req.get("additionalProperties") is not False:
        fail("[L3/security-sem] secret-lease-request 必须 additionalProperties:false")

    # 2) 响应侧应有 secretRef / secretValue 字段
    resp_props = set((resp.get("properties") or {}).keys())
    if not ({"secretRef", "secretValue"} & resp_props):
        fail("[L3/security-sem] secret-lease 缺 secretRef/secretValue —— "
             "租约必须能交付秘密或引用")

    # 3) 正向/负向：请求侧注入明文应被拒
    good = (req.get("examples") or [None])[0]
    if good:
        bad = dict(good)
        bad["secretValue"] = "sk-live-xxx"
        if _validates(rq, req, bad):
            fail("[L3/security-sem] secret-lease-request 接受 secretValue 明文")

    stats["secret_lease_semantics"] = 1
    check_manifest_semantics()


def check_manifest_semantics() -> None:
    """Manifest 契约的语义断言（CONTRACT-004）。

    重点验证「不可变快照」的关键防护：
    - 禁止 latest / current 等浮动版本标识
    - 禁止 knowledge 只给 generation 名而不给 generationId
    - 禁止 Manifest 中出现密钥明文字段
    - 禁止 integrity 内出现非白名单字段
    """
    if not HAS_JSONSCHEMA:
        return

    path = SECURITY_DIR / "manifest.schema.json"
    if not path.exists():
        return
    try:
        schema = json.loads(path.read_text(encoding="utf-8"))
        cls = jsonschema.validators.validator_for(schema)
    except json.JSONDecodeError as e:
        fail(f"[L3/manifest-sem] manifest.schema.json 解析失败: {e}")
        return

    good = json.loads(path.read_text(encoding="utf-8"))["examples"][0]

    def mutate(fn):
        inst = json.loads(json.dumps(good))
        fn(inst)
        return inst

    def should_reject(label, inst):
        if _validates(cls, schema, inst):
            fail(f"[L3/manifest-sem] {label} 未被拒绝")

    def should_accept(label, inst):
        try:
            cls(schema).validate(inst)
        except jsonschema.ValidationError as e:
            fail(f"[L3/manifest-sem] {label} 被误拦: {e.message}")

    # 合法样例应通过
    should_accept("合法 Manifest", good)

    # 1) agent.version 不得为 latest
    def set_latest(i):
        i["agent"]["version"] = "latest"
    # latest 能通过 string 约束——属已知限制，记提示
    if _validates(cls, schema, mutate(set_latest)):
        warn("[L3/manifest-sem] agent.version='latest' 通过 Schema"
             "（已知限制：字符串格式合法，须由 Java 生成时禁止）")

    # 2) knowledge 不得只给 generation 名（缺 generationId）
    def drop_gen_id(i):
        i["knowledge"][0].pop("generationId")
    should_reject("knowledge 缺 generationId", mutate(drop_gen_id))

    # 3) 禁止 Manifest 直接出现密钥明文字段
    def add_plain_key(i):
        i["models"][0]["apiKey"] = "sk-live-xxx"
    should_reject("models[0] 出现 apiKey 明文", mutate(add_plain_key))

    # 4) integrity 只允许 4 个白名单字段
    def add_bad_integrity(i):
        i["integrity"]["signature"] = "xxx"
    should_reject("integrity 出现未声明字段 signature", mutate(add_bad_integrity))

    # 5) canonicalization 只允许 RFC8785
    def bad_canon(i):
        i["integrity"]["canonicalization"] = "JAVA_DEFAULT_JSON"
    should_reject("canonicalization 非 RFC8785", mutate(bad_canon))

    # 6) configurationReferences 为空应被拒（minItems: 1）
    def empty_refs(i):
        i["configurationReferences"] = []
    should_reject("configurationReferences 为空", mutate(empty_refs))

    # 7) 缺 integrity 应被拒
    def drop_integrity(i):
        i.pop("integrity")
    should_reject("缺 integrity", mutate(drop_integrity))

    # 8) manifestSchemaVersion 格式非法
    def bad_schema_ver(i):
        i["manifestSchemaVersion"] = "v1"
    should_reject("manifestSchemaVersion='v1'", mutate(bad_schema_ver))

    stats["manifest_semantics"] = 8
    check_tool_policy_semantics()
    check_naming_consistency()


def check_tool_policy_semantics() -> None:
    """Tool 策略语义断言（CONTRACT-005 / DEC-API-002）。

    重点验证安全边界：
    - R3 必须审批（if/then）
    - EXACT 范围不得为空
    - 网络策略必须显式声明安全默认值
    - 禁止明文 secret、通配符 host
    """
    if not HAS_JSONSCHEMA:
        return

    path = SECURITY_DIR / "tool-policy.schema.json"
    if not path.exists():
        return
    try:
        schema = json.loads(path.read_text(encoding="utf-8"))
        cls = jsonschema.validators.validator_for(schema)
        cls.check_schema(schema)
    except json.JSONDecodeError as e:
        fail(f"[L3/tool-policy] 解析失败: {e}")
        return

    good = schema["examples"][0]

    def mutate(fn):
        inst = json.loads(json.dumps(good))
        fn(inst)
        return inst

    def reject(label, inst):
        if _validates(cls, schema, inst):
            fail(f"[L3/tool-policy] {label} 未被拒绝")

    # 合法样例
    if not _validates(cls, schema, good):
        fail("[L3/tool-policy] 合法样例被误拦")

    # R3 必须审批
    def r3_no_approval(i):
        i["riskLevel"] = "R3"
        i["approvalRequired"] = False
    reject("R3 但 approvalRequired=false", mutate(r3_no_approval))

    # EXACT 范围不得为空
    reject("EXACT 但 resourceScopes=[]", mutate(lambda i: i.update(resourceScopes=[])))

    # 网络策略必须显式声明
    reject("缺 allowPrivateNetworks",
           mutate(lambda i: i["networkPolicy"].pop("allowPrivateNetworks")))
    reject("缺 allowRedirects",
           mutate(lambda i: i["networkPolicy"].pop("allowRedirects")))

    # 禁止 http / 通配 host
    reject("allowedSchemes 含 http",
           mutate(lambda i: i["networkPolicy"].update(allowedSchemes=["http"])))
    reject("allowedHosts 通配 *",
           mutate(lambda i: i["networkPolicy"].update(allowedHosts=["*"])))
    reject("allowedHosts 前缀通配 *.example.com",
           mutate(lambda i: i["networkPolicy"].update(allowedHosts=["*.example.com"])))

    # 资源与密钥
    reject("resourceIds 为空",
           mutate(lambda i: i["resourceScopes"][0].update(resourceIds=[])))
    reject("secretReferences 带明文",
           mutate(lambda i: i["secretReferences"][0].update(secretValue="sk-live-xxx")))

    stats["tool_policy_semantics"] = 10


def check_auth_reason_codes() -> None:
    """DEC-API-008：授权判定 reasonCode 词表（SC-016）一致性与跨字段语义校验。

    校验：
    1. contracts/security/auth-reason-codes.yaml 存在且结构有效（>= 17 条：1 ALLOW + 16 DENY）
    2. 与 authorization-check-response.schema.json (SC-004) 的 properties.reasonCode.enum 精确一致
    3. DENY 态词表与 contracts/errors/modules/auth.yaml 的 reasonCodeVocabulary 精确一致
    4. 与 error-catalog.yaml 隔离：sameNameHttpCode=true 项须存在冻结码，其余项不得进 catalog
    5. SC-004 跨字段语义约束（ALLOW<->AUTHORIZED+AUTHORIZATION_VALID；DENY 不得配 AUTHORIZED/AUTHORIZATION_VALID）
    """
    if not HAS_YAML:
        return
    rc_path = SECURITY_DIR / "auth-reason-codes.yaml"
    resp_path = SECURITY_DIR / "authorization-check-response.schema.json"
    auth_mod_path = CONTRACTS / "errors" / "modules" / "auth.yaml"
    catalog_path = CONTRACTS / "errors" / "error-catalog.yaml"

    if not rc_path.exists():
        fail("[L3/reason-codes] 缺少 contracts/security/auth-reason-codes.yaml（DEC-API-008）")
        return

    try:
        rc_data = yaml.safe_load(rc_path.read_text(encoding="utf-8")) or {}
    except yaml.YAMLError as e:
        fail(f"[L3/reason-codes] auth-reason-codes.yaml 解析失败: {e}")
        return

    entries = rc_data.get("reasonCodes") or []
    if not entries:
        fail("[L3/reason-codes] reasonCodes 为空")
        return

    seen: set[str] = set()
    allow_codes: list[str] = []
    deny_codes: list[str] = []
    same_name_codes: set[str] = set()
    non_same_name_codes: set[str] = set()

    for idx, item in enumerate(entries, 1):
        if not isinstance(item, dict):
            fail(f"[L3/reason-codes] 第 {idx} 条不是对象")
            continue
        code = item.get("code")
        if not code or not ERROR_CODE_PATTERN.match(str(code)):
            fail(f"[L3/reason-codes] 第 {idx} 条 code 格式非法: {code}")
            continue
        if code in seen:
            fail(f"[L3/reason-codes] code 重复: {code}")
            continue
        seen.add(code)

        decision = item.get("applicableDecision")
        if decision == "ALLOW":
            allow_codes.append(code)
        elif decision == "DENY":
            deny_codes.append(code)
        else:
            fail(f"[L3/reason-codes] {code}.applicableDecision 非法: {decision}")

        statuses = item.get("allowedAuthorizationStatuses")
        if not isinstance(statuses, list) or not statuses:
            fail(f"[L3/reason-codes] {code} 缺少 allowedAuthorizationStatuses")
        if not str(item.get("description", "")).strip():
            fail(f"[L3/reason-codes] {code} description 不得为空")

        if item.get("sameNameHttpCode"):
            same_name_codes.add(code)
        else:
            non_same_name_codes.add(code)

    if "AUTHORIZATION_VALID" not in allow_codes:
        fail("[L3/reason-codes] 缺少 ALLOW 态标准码 AUTHORIZATION_VALID")
    if len(deny_codes) < 16:
        fail(f"[L3/reason-codes] DENY 态词汇数量不足 16: 实际={len(deny_codes)}")

    stats["auth_reason_codes"] = len(seen)

    # 2) 与 SC-004 enum 精确一致
    if resp_path.exists():
        try:
            resp_schema = json.loads(resp_path.read_text(encoding="utf-8"))
        except json.JSONDecodeError as e:
            fail(f"[L3/reason-codes] authorization-check-response.schema.json 解析失败: {e}")
            resp_schema = None
        if resp_schema is not None:
            rc_prop = (resp_schema.get("properties") or {}).get("reasonCode") or {}
            schema_enum = rc_prop.get("enum")
            if not isinstance(schema_enum, list) or not schema_enum:
                fail("[L3/reason-codes] SC-004 properties.reasonCode 缺少 enum 约束（DEC-API-008）")
            else:
                if set(schema_enum) != seen or len(schema_enum) != len(seen):
                    missing_in_schema = sorted(seen - set(schema_enum))
                    extra_in_schema = sorted(set(schema_enum) - seen)
                    fail(
                        "[L3/reason-codes] SC-004 reasonCode.enum 与 auth-reason-codes.yaml 不一致: "
                        f"缺={missing_in_schema}, 多={extra_in_schema}"
                    )

            # 5) SC-004 跨字段语义断言（JSON Schema 无法表达的部分）
            if HAS_JSONSCHEMA:
                cls = jsonschema.validators.validator_for(resp_schema)
                base_allow = {
                    "decision": "ALLOW",
                    "authorizationStatus": "AUTHORIZED",
                    "evaluatedAt": "2026-12-16T08:30:00.000Z",
                    "authEpoch": 12,
                    "reasonCode": "AUTHORIZATION_VALID",
                }
                if not _validates(cls, resp_schema, base_allow):
                    fail("[L3/reason-codes] SC-004 合法 ALLOW 样例未通过 Schema")
                bad_unreg = dict(base_allow, decision="DENY", authorizationStatus="DENIED",
                                 reasonCode="UNREGISTERED_REASON_CODE")
                if _validates(cls, resp_schema, bad_unreg):
                    fail("[L3/reason-codes] SC-004 未拒绝未登记 reasonCode")
                bad_combo = dict(base_allow, authorizationStatus="REVOKED")
                if _validates(cls, resp_schema, bad_combo):
                    fail("[L3/reason-codes] SC-004 未拒绝 ALLOW + REVOKED 矛盾组合")
                bad_deny_valid = dict(base_allow, decision="DENY", authorizationStatus="DENIED")
                if _validates(cls, resp_schema, bad_deny_valid):
                    fail("[L3/reason-codes] SC-004 未拒绝 DENY + AUTHORIZATION_VALID 矛盾组合")

    # 3) 与 modules/auth.yaml reasonCodeVocabulary 精确一致
    if auth_mod_path.exists():
        try:
            auth_mod = yaml.safe_load(auth_mod_path.read_text(encoding="utf-8")) or {}
            vocab = auth_mod.get("reasonCodeVocabulary") or []
            if set(vocab) != set(deny_codes) or len(vocab) != len(deny_codes):
                fail(
                    "[L3/reason-codes] modules/auth.yaml reasonCodeVocabulary 与 "
                    "auth-reason-codes.yaml DENY 集合不一致: "
                    f"缺={sorted(set(deny_codes) - set(vocab))}, "
                    f"多={sorted(set(vocab) - set(deny_codes))}"
                )
        except yaml.YAMLError:
            pass

    # 4) 与 error-catalog.yaml 隔离一致性
    if catalog_path.exists():
        try:
            cat = yaml.safe_load(catalog_path.read_text(encoding="utf-8")) or {}
            errs = set((cat.get("errors") or {}).keys())
            missing_same = sorted(same_name_codes - errs)
            if missing_same:
                fail(f"[L3/reason-codes] sameNameHttpCode=true 项在 error-catalog 中缺失: {missing_same}")
            leaked = sorted(non_same_name_codes & errs)
            if leaked:
                fail(f"[L3/reason-codes] 非同名 reasonCode 词汇泄漏进 error-catalog: {leaked}")
        except yaml.YAMLError:
            pass


def check_error_module_views() -> None:
    """L3: 模块错误码视图（contracts/errors/modules/*.yaml）必须与 catalog 一致。

    视图只能**引用** catalog 中的常量，不得改 httpStatus/retryable，
    不得把其他模块的码放进本模块 codes，不得引用不存在的码。
    这是为了防止「视图与真源漂移」——本轮初稿就出现过归属错配
    （TOOL_RESULT_UNKNOWN 被放进 AGENT，catalog 实际归 RUN）。
    """
    if not HAS_YAML:
        return
    mod_dir = CONTRACTS / "errors" / "modules"
    catalog_path = CONTRACTS / "errors" / "error-catalog.yaml"
    if not mod_dir.is_dir() or not catalog_path.exists():
        return

    catalog = yaml.safe_load(catalog_path.read_text(encoding="utf-8")) or {}
    errors_def = catalog.get("errors") or {}
    catalog_modules = set((catalog.get("modules") or {}).keys())

    views = sorted(mod_dir.glob("*.yaml"))
    stats["error_modules"] = len(views)
    checked = 0

    for p in views:
        try:
            data = yaml.safe_load(p.read_text(encoding="utf-8")) or {}
        except yaml.YAMLError as e:
            fail(f"[L3/errors-mod] {p.name} 解析失败: {e}")
            continue

        mod = data.get("module")
        if mod not in catalog_modules:
            fail(f"[L3/errors-mod] {p.name} module={mod} 未在 catalog.modules 注册")
            continue

        # codes 段：每个 code 必须存在、必须属于该 module，
        # 且**不得重复定义** catalog 已有的 httpStatus/retryable（防漂移）
        for entry in data.get("codes") or []:
            code = entry.get("code")
            if code not in errors_def:
                fail(f"[L3/errors-mod] {p.name} 引用未注册的错误码: {code}")
                continue
            real_mod = errors_def[code].get("module")
            if real_mod != mod:
                fail(f"[L3/errors-mod] {p.name} 把 {code} 放入 {mod} 模块，"
                     f"但 catalog 归属为 {real_mod}")
            for drift_field in ("httpStatus", "retryable"):
                if drift_field in entry:
                    if entry[drift_field] != errors_def[code].get(drift_field):
                        fail(f"[L3/errors-mod] {p.name} 的 {code}.{drift_field} "
                             f"= {entry[drift_field]} 与 catalog "
                             f"{errors_def[code].get(drift_field)} 不一致")
                    else:
                        warn(f"[L3/errors-mod] {p.name} 的 {code} 重复定义了 "
                             f"{drift_field}（视图不应重复常量，建议删除）")
            checked += 1

        # relatedCodes 的 catalogModule 提示必须与 catalog 一致（若给了）
        for rel in data.get("relatedCodes") or []:
            code = rel.get("code")
            if code not in errors_def:
                fail(f"[L3/errors-mod] {p.name} relatedCodes 引用未注册码: {code}")
                continue
            declared = rel.get("catalogModule")
            if declared and declared != errors_def[code].get("module"):
                fail(f"[L3/errors-mod] {p.name} 说 {code} 属 {declared}，"
                     f"catalog 实际为 {errors_def[code].get('module')}")

        # 视图覆盖度：catalog 中该 module 的每个码都应在本视图 codes 中出现
        in_view = {e.get("code") for e in (data.get("codes") or [])}
        in_catalog = {c for c, s in errors_def.items() if s.get("module") == mod}
        missing = sorted(in_catalog - in_view)
        if missing:
            fail(f"[L3/errors-mod] {p.name} 缺少本模块已注册错误码: {missing}")

    # 反向：catalog 每个 module 都应有视图文件
    view_modules = set()
    for p in views:
        try:
            d = yaml.safe_load(p.read_text(encoding="utf-8")) or {}
            view_modules.add(d.get("module"))
        except yaml.YAMLError:
            continue
    orphan = sorted(catalog_modules - view_modules)
    if orphan:
        warn(f"[L3/errors-mod] catalog 模块尚无视图文件: {orphan}")

    stats["error_module_codes_checked"] = checked


def check_event_contracts() -> None:
    """L3: 事件契约结构校验（EV-001~017）。

    校验：
    - 7 个命令 payload + 5 个事实 payload + 2 个 SSE Schema + 1 个目录 YAML 存在
    - event-types.yaml 与 run-events.schema.json 的 eventType enum 一致
    - RunStatusChanged 不得出现执行层值 SUCCESS（DEC-API-003 §2.3）
    - 每个命令 payload 必含 commandId（幂等键）
    - payload 不得包含 Key/Token 等敏感字段名
    """
    if not HAS_YAML:
        return
    ev = CONTRACTS / "events"
    if not ev.is_dir():
        return

    required = [
        "commands/execute-run.schema.json",
        "commands/cancel-run.schema.json",
        "commands/resume-run.schema.json",
        "commands/process-document.schema.json",
        "commands/delete-document.schema.json",
        "commands/activate-generation.schema.json",
        "commands/evaluate.schema.json",
        "messages/run-status-changed.schema.json",
        "messages/usage-measured.schema.json",
        "messages/document-ready.schema.json",
        "messages/document-deleted.schema.json",
        "messages/evaluation-finished.schema.json",
        "sse/event-envelope.schema.json",
        "sse/run-events.schema.json",
    ]
    present = 0
    for rel in required:
        p = ev / rel
        if not p.exists():
            fail(f"[L3/events] 缺少事件契约文件: contracts/events/{rel}")
        else:
            present += 1
    stats["event_schemas"] = present

    # 命令必须有 commandId
    for rel in required[:7]:
        p = ev / rel
        if not p.exists():
            continue
        try:
            d = json.loads(p.read_text(encoding="utf-8"))
        except json.JSONDecodeError:
            continue
        req = set(d.get("required") or [])
        if "commandId" not in req:
            fail(f"[L3/events] {rel} 缺少必填 commandId（命令幂等键）")

    # 敏感字段黑名单扫描（键名含这些词且不属安全引用字段）
    SENSITIVE = ("apiKey", "API_KEY", "secretValue", "password", "accessToken",
                 "refreshToken", "privateKey", "delegationToken")
    for p in sorted(ev.rglob("*.schema.json")):
        try:
            d = json.loads(p.read_text(encoding="utf-8"))
        except json.JSONDecodeError:
            continue
        props = set()
        def collect(node):
            if isinstance(node, dict):
                if isinstance(node.get("properties"), dict):
                    props.update(node["properties"].keys())
                for v in node.values():
                    collect(v)
            elif isinstance(node, list):
                for v in node:
                    collect(v)
        collect(d)
        hits = sorted(props & set(SENSITIVE))
        if hits:
            fail(f"[L3/events] {p.name} 出现敏感字段: {hits}")

    # SSE 事件类型枚举一致性
    types_path = ev / "sse" / "event-types.yaml"
    run_events = ev / "sse" / "run-events.schema.json"
    if types_path.exists() and run_events.exists():
        try:
            t = yaml.safe_load(types_path.read_text(encoding="utf-8")) or {}
            yaml_types = sorted(e.get("type") for e in (t.get("eventTypes") or []))
            d = json.loads(run_events.read_text(encoding="utf-8"))
            enum = sorted(d["properties"]["eventType"]["enum"])
            if yaml_types != enum:
                only_yaml = [x for x in yaml_types if x not in enum]
                only_enum = [x for x in enum if x not in yaml_types]
                fail(f"[L3/events] event-types.yaml 与 run-events.schema.json 不一致："
                     f"仅 YAML {only_yaml}，仅 Schema {only_enum}")
        except (yaml.YAMLError, KeyError) as e:
            warn(f"[L3/events] 事件类型一致性校验跳过: {e}")

    # RunStatusChanged 不得出现 SUCCESS（执行层值）
    rsc = ev / "messages" / "run-status-changed.schema.json"
    if rsc.exists():
        try:
            d = json.loads(rsc.read_text(encoding="utf-8"))
            if "SUCCESS" in d["properties"]["status"]["enum"]:
                fail("[L3/events] RunStatusChanged status 含执行层值 SUCCESS"
                     "（DEC-API-003 §2.3 要求投影层用 SUCCEEDED）")
        except KeyError:
            pass


def check_hash_format_uniformity() -> None:
    """DEC-API-004：所有 hash 字段的 pattern 必须是裸 64 位小写十六进制。

    禁止 `^sha256:` 前缀的 pattern（DDL 26 个 hash 列全部是 ^[0-9a-f]{64}$，
    事件信封 EV-001 亦然）。
    只检查 schema 的 pattern 值，不检查 prose（说明文字可以提到该词）。
    """
    hits = []
    bad = []
    for p in sorted(CONTRACTS.rglob("*.schema.json")):
        try:
            d = json.loads(p.read_text(encoding="utf-8"))
        except json.JSONDecodeError:
            continue
        rel = p.relative_to(ROOT).as_posix()

        def walk(node):
            if isinstance(node, dict):
                pat = node.get("pattern")
                if isinstance(pat, str) and "sha256:" in pat:
                    bad.append((rel, pat))
                for v in node.values():
                    walk(v)
            elif isinstance(node, list):
                for x in node:
                    walk(x)

        walk(d)

    for rel, pat in bad:
        fail(f"[L3/hash] {rel} 的 pattern 含 sha256: 前缀: {pat}"
             f"（DEC-API-004 要求统一为 ^[0-9a-f]{{64}}$）")
    stats["hash_pattern_checked"] = len(list(CONTRACTS.rglob("*.schema.json")))


def check_naming_consistency() -> None:
    """DEC-API-002 §2.1：全库禁止 argumentsHash（统一为 argsHash）。

    例外：记录废弃关系的文件需保留该词用于说明。
    判定方式不是按文件名豁免（那会变成后门），而是按**上下文**：
    若该词只出现在 `replacedBy` / `status: RETIRED` / 裁定文档中，
    视为合法引用；若出现在字段定义位置，则 FAIL。
    """
    scan_roots = [ROOT / "docs", CONTRACTS]
    offenders: list[str] = []
    legal_refs: list[str] = []

    # 允许「引用废弃项」的结构键——出现这些键的附近提及不算违规
    LEGAL_MARKERS = ("replacedBy", "deprecatedSince", "legacyCode",
                     "早期笔误", "已废弃", "废弃", "旧字段", "统一为")

    for base in scan_roots:
        if not base.is_dir():
            continue
        for p in base.rglob("*"):
            if not p.is_file() or p.suffix not in (".md", ".json", ".yaml", ".yml"):
                continue
            if p.name.startswith("DEC-API-002"):
                continue  # 裁定文档本身须引用以说明废弃
            try:
                text = p.read_text(encoding="utf-8")
            except (OSError, UnicodeDecodeError):
                continue
            if "argumentsHash" not in text:
                continue

            rel = p.relative_to(ROOT).as_posix()
            # 逐行判定：区分「当作字段名使用」与「说明某个名字已废弃」
            #
            # 违规形态：作为字段键或 JSON 键出现，例如
            #     "argumentsHash": "sha256:..."
            #     argumentsHash = ...
            #
            # 合规形态：作为被谈论的对象，例如
            #     CONTRACT-005/006 用 argumentsHash，CONTRACT-010 用 argsHash
            #     - contract: "argumentsHash"   (deprecations 段)
            violation_lines: list[str] = []
            for line in text.splitlines():
                if "argumentsHash" not in line:
                    continue
                if any(m in line for m in LEGAL_MARKERS):
                    continue
                # YAML/JSON 键：引号包裹 + 紧跟冒号
                if re.search(r'["\']?argumentsHash["\']?\s*:', line):
                    violation_lines.append(line.strip())
                    continue
                # 赋值形态
                if re.search(r'argumentsHash\s*=', line):
                    violation_lines.append(line.strip())
                    continue
                # 其余视为文本引用，不判违规

            if violation_lines:
                offenders.append(f"{rel}（{violation_lines[0]}）")
            else:
                legal_refs.append(rel)

    if offenders:
        fail(f"[L3/naming] DEC-API-002 §2.1 规定统一为 argsHash，"
             f"但以下文件在字段位置使用了 argumentsHash: {offenders}")

    if legal_refs:
        stats["naming_legal_refs"] = len(legal_refs)

    # 校验 CONTRACT-010 已把规范化标准冻结为 RFC 8785
    c010 = ROOT / "docs" / "07-接口与事件契约" / (
        "CONTRACT-010-审批人工介入与高风险操作授权契约.md")
    if c010.exists():
        text = c010.read_text(encoding="utf-8")
        if "RFC 8785" not in text:
            warn("[L3/naming] CONTRACT-010 未标注 RFC 8785 规范化标准"
                 "（DEC-API-002 §2.2）")

    stats["naming_checked"] = 1


def _validates(validator_cls, schema, instance) -> bool:
    """返回 instance 是否通过 schema 校验（不抛异常）。"""
    try:
        validator_cls(schema).validate(instance)
        return True
    except jsonschema.ValidationError:
        return False


# ---------------------------------------------------------------------------
# L4: 兼容性校验（CONTRACT-001 §4.5）
# ---------------------------------------------------------------------------
COMPAT_DIR = CONTRACTS / "compatibility"

REQUIRED_COMPAT = [
    "version-policy.yaml",
    "breaking-change-policy.yaml",
    "deprecation-policy.yaml",
    "contract-consumers.yaml",
    "compatibility-matrix.yaml",
]

STATUS_VALUES = {"SUPPORTED", "PENDING", "NOT_STARTED", "N_A"}
TOLERANCE_VALUES = {"STRICT", "LENIENT", "UNKNOWN"}


def check_compatibility_policies() -> None:
    """L4-1: 兼容性政策文件的存在性与内部一致性。"""
    if not COMPAT_DIR.is_dir():
        fail("[L4/compat] compatibility/ 目录不存在")
        return

    for fname in REQUIRED_COMPAT:
        if not (COMPAT_DIR / fname).exists():
            fail(f"[L4/compat] 缺少政策文件: {fname}")

    if not HAS_YAML:
        return

    # 五个政策文件都必须有 version 与 lastModified
    for fname in REQUIRED_COMPAT:
        p = COMPAT_DIR / fname
        if not p.exists():
            continue
        try:
            data = yaml.safe_load(p.read_text(encoding="utf-8"))
        except yaml.YAMLError as e:
            fail(f"[L4/compat] {fname} YAML 解析失败: {e}")
            continue
        if not isinstance(data, dict):
            fail(f"[L4/compat] {fname} 顶层必须是 mapping")
            continue
        for key in ("version", "lastModified"):
            if key not in data:
                fail(f"[L4/compat] {fname} 缺少 {key}")

    # contract-consumers.yaml 结构校验
    consumers_path = COMPAT_DIR / "contract-consumers.yaml"
    consumer_ids: set[str] = set()
    if consumers_path.exists():
        try:
            data = yaml.safe_load(consumers_path.read_text(encoding="utf-8"))
        except yaml.YAMLError:
            data = None
        if isinstance(data, dict):
            for c in data.get("consumers") or []:
                cid = c.get("id")
                if not cid:
                    fail("[L4/compat] contract-consumers.yaml 存在无 id 的消费者")
                    continue
                if cid in consumer_ids:
                    fail(f"[L4/compat] 消费者 id 重复: {cid}")
                consumer_ids.add(cid)
                tol = c.get("tolerance")
                if tol not in TOLERANCE_VALUES:
                    fail(f"[L4/compat] 消费者 {cid} 的 tolerance 非法: {tol}")
            stats["compat_consumers"] = len(consumer_ids)

    # compatibility-matrix.yaml 的 consumers 必须已登记
    matrix_path = COMPAT_DIR / "compatibility-matrix.yaml"
    if matrix_path.exists():
        try:
            data = yaml.safe_load(matrix_path.read_text(encoding="utf-8"))
        except yaml.YAMLError:
            data = None
        if isinstance(data, dict):
            rows = data.get("matrix") or []
            stats["compat_matrix_rows"] = len(rows)
            for row in rows:
                contract = row.get("contract")
                for cid, info in (row.get("consumers") or {}).items():
                    if consumer_ids and cid not in consumer_ids:
                        fail(f"[L4/compat] matrix 中的消费者 {cid} 未在 "
                             f"contract-consumers.yaml 登记（契约 {contract}）")
                    status = (info or {}).get("status")
                    if status not in STATUS_VALUES:
                        fail(f"[L4/compat] matrix 中 {contract}/{cid} 的 status 非法: "
                             f"{status}")

            # 契约路径必须真实存在（允许通配）
            for row in rows:
                contract = row.get("contract") or ""
                if not contract or "/*" in contract or contract.endswith("/"):
                    continue
                if not (ROOT / contract).exists():
                    fail(f"[L4/compat] matrix 引用了不存在的契约: {contract}")

    stats["compat_policies"] = len(REQUIRED_COMPAT)


def check_fixtures() -> None:
    """L4-2: 双向 Fixture 校验。

    正向用例必须通过 Schema；负向用例必须被 Schema 拒绝。
    若负向用例意外通过，说明 Schema 存在漏洞——这是本检查的核心价值。
    """
    if not HAS_YAML or not HAS_JSONSCHEMA:
        return

    pos = COMPAT_DIR / "fixtures" / "positive" / "cases.yaml"
    neg = COMPAT_DIR / "fixtures" / "negative" / "cases.yaml"

    passed = 0
    failed = 0

    def load_schema(rel: str):
        p = ROOT / rel
        if not p.exists():
            return None, None
        try:
            schema = json.loads(p.read_text(encoding="utf-8"))
            cls = jsonschema.validators.validator_for(schema)
            cls.check_schema(schema)
            return schema, cls
        except (json.JSONDecodeError, jsonschema.SchemaError):
            return None, None

    def validate_case(case, expect_valid: bool, kind: str):
        nonlocal passed, failed
        cid = case.get("id", "<no-id>")
        rel = case.get("schema")
        instance = case.get("instance")
        if instance is None:
            # 未内联实例的用例仅做登记，不执行
            return
        if not rel:
            fail(f"[L4/fixture/{kind}] {cid} 缺少 schema 字段")
            failed += 1
            return
        schema, cls = load_schema(rel)
        if schema is None:
            fail(f"[L4/fixture/{kind}] {cid} 引用的 Schema 不存在或非法: {rel}")
            failed += 1
            return

        ok = _validates(cls, schema, instance)
        if expect_valid and not ok:
            fail(f"[L4/fixture/{kind}] {cid} 正向用例被 Schema 拒绝"
                 f"（{case.get('description', '')}）")
            failed += 1
        elif not expect_valid and ok:
            fail(f"[L4/fixture/{kind}] {cid} 负向用例意外通过 Schema —— Schema 存在漏洞"
                 f"（{case.get('description', '')}）")
            failed += 1
        else:
            passed += 1

    if pos.exists():
        try:
            data = yaml.safe_load(pos.read_text(encoding="utf-8"))
            cases = (data or {}).get("cases") or []
            stats["fixture_positive"] = len(cases)
            for c in cases:
                validate_case(c, True, "positive")
        except yaml.YAMLError as e:
            fail(f"[L4/fixture] positive/cases.yaml 解析失败: {e}")

    if neg.exists():
        try:
            data = yaml.safe_load(neg.read_text(encoding="utf-8"))
            cases = (data or {}).get("cases") or []
            stats["fixture_negative"] = len(cases)
            for c in cases:
                validate_case(c, False, "negative")

            # 覆盖度：如实报告未覆盖项，不隐藏
            cov = (data or {}).get("coverage") or {}
            uncovered = [k for k, v in cov.items() if not (v or {}).get("covered")]
            if uncovered:
                warn(f"[L4/fixture] CONTRACT-001 §4.5 要求的负向场景中 "
                     f"{len(uncovered)} 项未覆盖（属 Schema 能力边界，需运行时校验）: "
                     f"{', '.join(uncovered)}")
            stats["fixture_uncovered"] = len(uncovered)
        except yaml.YAMLError as e:
            fail(f"[L4/fixture] negative/cases.yaml 解析失败: {e}")

    stats["fixture_passed"] = passed
    stats["fixture_failed"] = failed


def check_schema_evolution() -> None:
    """L4-3: Schema 演进基线检查。

    ⚠️ 本检查的能力边界（必须如实说明）：
    完整的兼容性 diff 需要「新旧 Schema 并存」。
    当前仓库每个契约只保留一份（无历史版本目录），
    因此**无法执行真正的 breaking-change diff**。

    本函数只做两件可做的事：
    1. 校验 compat 政策文件中的规则 ID 唯一且完整
    2. 检查是否已建立基线目录（若没有，明确降级而非假装通过）
    """
    baseline = COMPAT_DIR / "baseline"
    if not baseline.is_dir():
        warn("[L4/evolution] 未建立 contracts/compatibility/baseline/ 目录，"
             "无法执行新旧 Schema 兼容性 diff。已降级为政策文件校验。")
        stats["evolution_checked"] = 0
        return

    # 若基线目录存在，逐个比对
    checked = 0
    for base_file in sorted(baseline.glob("*.json")):
        current = CONTRACTS / base_file.name
        if not current.exists():
            warn(f"[L4/evolution] 基线 {base_file.name} 在当前契约中已不存在")
            continue
        try:
            old = json.loads(base_file.read_text(encoding="utf-8"))
            new = json.loads(current.read_text(encoding="utf-8"))
        except json.JSONDecodeError:
            continue
        findings = diff_schema(old, new)
        for sev, msg in findings:
            if sev == "BREAKING":
                fail(f"[L4/evolution] {base_file.name}: {msg}")
            else:
                warn(f"[L4/evolution] {base_file.name}: {msg}")
        checked += 1

    stats["evolution_checked"] = checked


def diff_schema(old: dict, new: dict, path: str = "") -> list[tuple[str, str]]:
    """Schema 兼容性 diff（对齐 breaking-change-policy.yaml 的 BC-* 规则）。

    只检查能静态判定的规则；语义变更（BC-007）无法自动检测。
    """
    out: list[tuple[str, str]] = []
    loc = path or "<root>"

    old_props = (old.get("properties") or {})
    new_props = (new.get("properties") or {})
    old_req = set(old.get("required") or [])
    new_req = set(new.get("required") or [])

    # BC-001 字段删除
    for k in old_props:
        if k not in new_props:
            out.append(("BREAKING", f"{loc}.{k} 被删除（BC-001）"))

    # BC-004 新增必填字段
    for k in new_req - old_req:
        out.append(("BREAKING", f"{loc}.{k} 变为必填（BC-004）"))

    # BC-003 类型变更 + BC-006 枚举收缩 + BC-005/BC-103 约束变化
    for k in set(old_props) & set(new_props):
        o, n = old_props[k], new_props[k]
        ot, nt = o.get("type"), n.get("type")
        if ot and nt and ot != nt:
            out.append(("BREAKING", f"{loc}.{k} 类型 {ot} -> {nt}（BC-003）"))

        oe = set(o.get("enum") or [])
        ne = set(n.get("enum") or [])
        if oe and ne:
            removed = oe - ne
            added = ne - oe
            if removed:
                out.append(("BREAKING",
                            f"{loc}.{k} 枚举值被移除 {sorted(removed)}（BC-006）"))
            if added:
                out.append(("COMPATIBLE",
                            f"{loc}.{k} 新增枚举值 {sorted(added)}（BC-102）"))

        # 约束收紧/放宽
        for bound, tighter in (("maxLength", "smaller"), ("maximum", "smaller"),
                               ("minLength", "larger"), ("minimum", "larger"),
                               ("minItems", "larger"), ("maxItems", "smaller")):
            ov, nv = o.get(bound), n.get(bound)
            if ov is None or nv is None or ov == nv:
                continue
            tightened = (nv < ov) if tighter == "smaller" else (nv > ov)
            if tightened:
                out.append(("BREAKING",
                            f"{loc}.{k}.{bound} {ov} -> {nv} 收紧（BC-005）"))
            else:
                out.append(("COMPATIBLE",
                            f"{loc}.{k}.{bound} {ov} -> {nv} 放宽（BC-103）"))

    # BC-004 反向：required 减少属兼容
    for k in old_req - new_req:
        out.append(("COMPATIBLE", f"{loc}.{k} 不再必填（BC-103）"))

    # 递归 $defs
    for k in set((old.get("$defs") or {})) & set((new.get("$defs") or {})):
        out.extend(diff_schema(old["$defs"][k], new["$defs"][k],
                               f"{loc}.$defs.{k}"))

    return out


def check_state_enum_consistency() -> None:
    """DEC-API-003：三层状态枚举必须完全一致。

    核对三方：
      1. DDL（database/ai_engine_db/ddl/01_engine_core.sql）
      2. Schema（contracts/state/*.schema.json）
      3. 文档（CONTRACT-008 §7.2/§7.3/§7.4 的表格）

    ⚠️ 这是真实发生过的漂移：曾出现 DDL 11 态 vs 文档 7 态、
    TIMEOUT vs TIMED_OUT 的冲突（DEC-API-003 已裁定）。
    本检查用于防止复发。
    """
    state_dir = CONTRACTS / "state"
    if not state_dir.is_dir():
        warn("[L3/state] state/ 目录不存在，跳过枚举一致性校验")
        return

    doc_path = (ROOT / "docs" / "07-接口与事件契约" /
                "CONTRACT-008-Run-Task-Execution与状态投影契约.md")
    if not doc_path.exists():
        warn("[L3/state] CONTRACT-008 不存在，跳过文档/Schema 一致性校验")
        return
    doc_text = doc_path.read_text(encoding="utf-8")

    def schema_enum(fname: str) -> list[str] | None:
        p = state_dir / fname
        if not p.exists():
            return None
        try:
            d = json.loads(p.read_text(encoding="utf-8"))
            return list(d["properties"]["status"]["enum"])
        except (json.JSONDecodeError, KeyError):
            return None

    def doc_enum(anchor: str) -> list[str] | None:
        i = doc_text.find(anchor)
        if i < 0:
            return None
        seg = doc_text[i:i + 3000]
        vals: list[str] = []
        started = False
        for line in seg.splitlines():
            stripped = line.strip()
            if stripped.startswith("|"):
                cells = [c.strip() for c in stripped.strip("|").split("|")]
                if not cells:
                    continue
                c0 = cells[0]
                if set(c0) <= set("-: "):
                    started = True
                    continue
                if c0 in ("状态", "Python Execution 状态"):
                    continue
                if started:
                    v = c0.strip("`")
                    if re.fullmatch(r"[A-Z_]+", v):
                        vals.append(v)
            elif started and stripped and not stripped.startswith("|"):
                break
        return vals or None

    pairs = [
        ("Run", "### 7.2 Run 状态", "run-state.schema.json"),
        ("Task", "### 7.3 Task 状态", "task-state.schema.json"),
        ("Execution", "### 7.4 Execution 状态", "execution-state.schema.json"),
    ]

    checked = 0
    for label, anchor, fname in pairs:
        sch = schema_enum(fname)
        if sch is None:
            fail(f"[L3/state] {fname} 缺失或无法读取 status.enum")
            continue
        doc = doc_enum(anchor)
        if doc is None:
            fail(f"[L3/state] CONTRACT-008 {anchor} 未找到状态表")
            continue
        missing = [v for v in sch if v not in doc]
        extra = [v for v in doc if v not in sch]
        if missing:
            fail(f"[L3/state] {label}: Schema 有但文档缺 {missing}"
                 f"（DEC-API-003 要求三层一致）")
        if extra:
            fail(f"[L3/state] {label}: 文档有但 Schema 无 {extra}"
                 f"（DEC-API-003 要求三层一致）")
        checked += 1

    # DDL 与 Execution Schema 比对
    ddl_path = (ROOT / "database" / "ai_engine_db" / "ddl" / "01_engine_core.sql")
    if ddl_path.exists():
        ddl_text = ddl_path.read_text(encoding="utf-8")
        m = re.search(
            r"ck_engine_execution_status\s*\n?\s*CHECK\s*\(\s*\w+\s+IN\s*\((.*?)\)\s*\)",
            ddl_text, re.S)
        if m:
            ddl_vals = re.findall(r"'([^']+)'", m.group(1))
            sch = schema_enum("execution-state.schema.json") or []
            if ddl_vals != sch:
                only_ddl = [v for v in ddl_vals if v not in sch]
                only_sch = [v for v in sch if v not in ddl_vals]
                fail(f"[L3/state] DDL 与 Execution Schema 不一致："
                     f"仅 DDL 有 {only_ddl}，仅 Schema 有 {only_sch}"
                     f"（DEC-API-003 §2.1 规定 DDL 为真源）")
        else:
            warn("[L3/state] 未能在 DDL 中定位 ck_engine_execution_status 约束")

    # 投影层不得出现执行层值 SUCCESS（DEC-API-003 §2.3）
    for fname, label in (("run-state.schema.json", "Run"),
                         ("task-state.schema.json", "Task")):
        sch = schema_enum(fname) or []
        if "SUCCESS" in sch:
            fail(f"[L3/state] {label} 投影层出现执行层值 SUCCESS，"
                 f"应为 SUCCEEDED（DEC-API-003 §2.3）")

    # 全库不得出现裸 TIMEOUT（DEC-API-003 §2.2）
    for fname in ("run-state.schema.json", "task-state.schema.json",
                  "execution-state.schema.json"):
        sch = schema_enum(fname) or []
        if "TIMEOUT" in sch:
            fail(f"[L3/state] {fname} 含已废弃的 TIMEOUT，"
                 f"应为 TIMED_OUT（DEC-API-003 §2.2）")

    stats["state_enum_checked"] = checked


def check_directory_contract() -> None:
    """CONTRACT-001 §1.1 的三条硬边界。"""
    md_in_contracts = [p for p in CONTRACTS.rglob("*.md")]
    for p in md_in_contracts:
        rel = p.relative_to(ROOT).as_posix()
        # 允许 README（索引性质）
        if p.name.lower() == "readme.md":
            continue
        fail(f"[B1] contracts/ 内不应有设计说明 Markdown: {rel}")

    # B2: docs/07 不复制 YAML/JSON
    docs_dir = ROOT / "docs" / "07-接口与事件契约"
    if docs_dir.is_dir():
        dup = [p for p in docs_dir.rglob("*") if p.suffix in (".yaml", ".yml", ".json")]
        for p in dup:
            rel = p.relative_to(ROOT).as_posix()
            fail(f"[B2] docs/07 内不应复制机器契约文件（双真源）: {rel}")


# ---------------------------------------------------------------------------
# main
# ---------------------------------------------------------------------------
def main() -> int:
    ap = argparse.ArgumentParser(description="校验 contracts/ 下的契约产物")
    ap.add_argument("--verbose", "-v", action="store_true", help="输出通过项明细")
    ap.add_argument("--allow-degraded", action="store_true",
                    help="允许在缺少 PyYAML/jsonschema 时降级运行（结果不完整，仅做语法校验）")
    args = ap.parse_args()

    if not CONTRACTS.is_dir():
        print(f"FAIL: 找不到契约目录 {CONTRACTS}")
        return 1

    print("=" * 70)
    print("契约产物校验（CONTRACT-001 §13）")
    print("=" * 70)

    json_files = check_json_syntax()
    yaml_files = check_yaml_syntax()
    check_error_catalog()
    check_error_module_views()
    check_event_contracts()
    check_hash_format_uniformity()
    check_schema_refs(json_files)
    check_openapi_common()
    check_error_dual_form()
    check_security_schemas()
    check_auth_reason_codes()
    check_state_enum_consistency()
    check_compatibility_policies()
    check_fixtures()
    check_schema_evolution()
    check_doc_references()
    check_directory_contract()

    print()
    print("--- 统计 ---")
    print(f"  JSON 文件        : {stats.get('json', 0)}")
    print(f"  YAML 文件        : {stats.get('yaml', 0)}")
    print(f"  错误码           : {stats.get('error_codes', 0)}")
    print(f"  错误模块视图     : {stats.get('error_modules', 0)}"
          f"（引用常量 {stats.get('error_module_codes_checked', 0)}）")
    print(f"  事件契约         : {stats.get('event_schemas', 0)}")
    print(f"  Schema ($id)     : {stats.get('schema_ids', 0)}")
    print(f"  公共契约定义     : {stats.get('openapi_common_defs', 0)}")
    print(f"  安全契约         : {stats.get('security_schemas', 0)}")
    print(f"  授权原因码       : {stats.get('auth_reason_codes', 0)}")
    print(f"  安全语义断言     : {stats.get('security_semantics', 0)}")
    print(f"  Manifest 语义断言: {stats.get('manifest_semantics', 0)}")
    print(f"  Tool策略语义断言 : {stats.get('tool_policy_semantics', 0)}")
    print(f"  命名一致性校验   : {'已执行' if stats.get('naming_checked') else '跳过'}")
    print(f"  状态枚举一致性   : {stats.get('state_enum_checked', 0)} 组")
    print(f"  兼容性政策文件   : {stats.get('compat_policies', 0)}")
    print(f"  已登记消费者     : {stats.get('compat_consumers', 0)}")
    print(f"  兼容矩阵行数     : {stats.get('compat_matrix_rows', 0)}")
    print(f"  Fixture 正向     : {stats.get('fixture_positive', 0)}")
    print(f"  Fixture 负向     : {stats.get('fixture_negative', 0)}")
    print(f"  Fixture 通过/失败: {stats.get('fixture_passed', 0)}"
          f"/{stats.get('fixture_failed', 0)}")
    print(f"  Fixture 未覆盖   : {stats.get('fixture_uncovered', 0)}（Schema 能力边界）")
    print(f"  Schema 演进比对  : {stats.get('evolution_checked', 0)}")
    print(f"  错误双形态校验   : {'已执行' if stats.get('error_dual_checked') else '跳过'}")
    print(f"  API 文档         : {stats.get('api_docs', 0)}")

    if args.verbose and (json_files or yaml_files):
        print()
        print("--- 通过的文件 ---")
        for p in json_files + yaml_files:
            print(f"  + {p.relative_to(ROOT).as_posix()}")

    if warnings:
        print()
        print(f"--- 提示 ({len(warnings)}) ---")
        for w in warnings:
            print(f"  ! {w}")

    print()
    if errors:
        print(f"=== FAIL: {len(errors)} 项 ===")
        for e in errors:
            print(f"  x {e}")
        return 1

    print("=== PASS（L2 语法 + L3 语义 + L4 兼容性政策 + 引用完整性）===")
    print()
    print("⚠️ L4 演进 diff 需 contracts/compatibility/baseline/（当前未建，已降级）；")
    print("   契约通过校验 ≠ 接口已实现（CONTRACT-001 §13.3）。")
    return 0


if __name__ == "__main__":
    sys.exit(main())