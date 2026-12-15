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
})


def check_error_prefix_policy(errors_def: dict, modules: dict) -> None:
    """DEC-API-001 §2.2：新增码必须带模块前缀或显式标注 generic。

    存量码（FROZEN_CODES）豁免——它们按裁定冻结，不追溯前缀规范。
    """
    prefix_of = {
        "COMMON": "COMMON_", "AUTH": "AUTH_", "MODEL": "MODEL_", "KB": "KB_",
        "AGENT": "AGENT_", "RUN": "RUN_", "APPROVAL": "APPROVAL_",
        "FILE": "FILE_", "CONFIG": "CONFIG_", "EVAL": "EVAL_",
    }

    missing_frozen = FROZEN_CODES - set(errors_def)
    if missing_frozen:
        fail(
            "[L3/errors] DEC-API-001 §2.1 规定存量码冻结，但以下码已消失: "
            f"{sorted(missing_frozen)}"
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
        "manifestHash": "sha256:" + "a" * 64,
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


def check_naming_consistency() -> None:
    """DEC-API-002 §2.1：全库禁止 argumentsHash（统一为 argsHash）。

    同时校验 DEC-API-002 §2.2 的规范化标准已在 CONTRACT-010 落地。
    """
    scan_roots = [ROOT / "docs", CONTRACTS]
    legacy_hits = []

    for base in scan_roots:
        if not base.is_dir():
            continue
        for p in base.rglob("*"):
            if not p.is_file() or p.suffix not in (".md", ".json", ".yaml", ".yml"):
                continue
            # 裁定文档本身需保留该词用于说明废弃关系
            if p.name.startswith("DEC-API-002"):
                continue
            try:
                text = p.read_text(encoding="utf-8")
            except (OSError, UnicodeDecodeError):
                continue
            if "argumentsHash" in text:
                legacy_hits.append(p.relative_to(ROOT).as_posix())

    if legacy_hits:
        fail(f"[L3/naming] DEC-API-002 §2.1 规定统一为 argsHash，"
             f"但以下文件仍有 argumentsHash: {legacy_hits}")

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


def check_directory_contract() -> None:
    """CONTRACT-001 §1.1 的三条硬边界。"""
    # B1: contracts/ 不放 Markdown 设计说明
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
    check_schema_refs(json_files)
    check_openapi_common()
    check_error_dual_form()
    check_security_schemas()
    check_doc_references()
    check_directory_contract()

    print()
    print("--- 统计 ---")
    print(f"  JSON 文件        : {stats.get('json', 0)}")
    print(f"  YAML 文件        : {stats.get('yaml', 0)}")
    print(f"  错误码           : {stats.get('error_codes', 0)}")
    print(f"  Schema ($id)     : {stats.get('schema_ids', 0)}")
    print(f"  公共契约定义     : {stats.get('openapi_common_defs', 0)}")
    print(f"  安全契约         : {stats.get('security_schemas', 0)}")
    print(f"  安全语义断言     : {stats.get('security_semantics', 0)}")
    print(f"  Manifest 语义断言: {stats.get('manifest_semantics', 0)}")
    print(f"  Tool策略语义断言 : {stats.get('tool_policy_semantics', 0)}")
    print(f"  命名一致性校验   : {'已执行' if stats.get('naming_checked') else '跳过'}")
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

    print("=== PASS（L2 语法 + L3 语义 + 引用完整性）===")
    print()
    print("⚠️ L4 兼容性校验未实现；契约通过校验 ≠ 接口已实现（CONTRACT-001 §13.3）。")
    return 0


if __name__ == "__main__":
    sys.exit(main())