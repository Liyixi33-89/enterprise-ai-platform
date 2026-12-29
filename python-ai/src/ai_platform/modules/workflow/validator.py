"""Workflow 定义完整图校验（CONTRACT-007 §5；M6.1）。

## 校验项（§5.2 必须通过）

| 校验项 | 规则 |
|---|---|
| START | 恰好一个 START |
| END | 至少一个 END |
| 节点 ID | 不得重复 |
| 边 ID | 不得重复 |
| 边引用 | source / target 必须存在 |
| 无环 | 首版 DAG 不允许环 |
| 孤立节点 | 不允许无意义孤立节点（除 START/END 外的入度或出度为 0 视为孤立） |
| 可达性 | 所有有效节点必须可从 START 到达 |
| 终止性 | 每条有效执行路径必须能够到达 END（无 dead-end） |
| 条件分支 | CONDITION 必须声明有序 cases 与 default |
| 变量引用 | 引用必须存在（节点输出引用必须在支配集内） |
| 节点能力 | 节点类型必须是已注册的六型（START/LLM/RAG/TOOL/CONDITION/END） |
| 预算 | runtimePolicy 必须符合平台限制 |

⚠️ ``uiMetadata`` 不参与 ``definitionHash`` 计算（§3.4.5）；
⚠️ 校验是**无副作用**的（§5.5 步骤 4：Validate API 不调用模型/工具）。
"""

from __future__ import annotations

import hashlib
import json
from collections import deque
from dataclasses import dataclass, field
from typing import Any

from ai_platform.modules.workflow.engine import NodeKind

SCHEMA_VERSION_DEFAULT = "1.0"
SUPPORTED_NODE_KINDS = frozenset(k.value for k in NodeKind)
VALIDATOR_VERSION = "workflow-validator-1.0"
MAX_NODES = 200
MAX_EDGES = 500
MAX_STEPS = 100
MAX_TIMEOUT_SECONDS = 3600
MAX_EXPRESSION_LENGTH = 500
FORBIDDEN_KEYS = frozenset({
    "apiKey", "api_key", "password", "secret", "token", "eval", "exec", "expression_code",
    "import", "shell", "command", "sql",
})
_SECRET_LIKE = (
    "sk-", "bearer ", "-----begin", "api_key=", "apikey=", "password=", "secret=",
)


@dataclass(frozen=True, slots=True)
class ValidationIssue:
    path: str
    code: str
    message: str
    node_id: str | None = None
    edge_id: str | None = None

    def to_dict(self) -> dict[str, Any]:
        item: dict[str, Any] = {"path": self.path, "code": self.code, "message": self.message}
        if self.node_id:
            item["nodeId"] = self.node_id
        if self.edge_id:
            item["edgeId"] = self.edge_id
        return item


@dataclass(slots=True)
class ValidationReport:
    errors: list[ValidationIssue] = field(default_factory=list)
    warnings: list[ValidationIssue] = field(default_factory=list)

    def error(self, path: str, code: str, message: str, *, node_id: str | None = None,
              edge_id: str | None = None) -> None:
        self.errors.append(ValidationIssue(path=path, code=code, message=message,
                                           node_id=node_id, edge_id=edge_id))

    def warning(self, path: str, code: str, message: str) -> None:
        self.warnings.append(ValidationIssue(path=path, code=code, message=message))

    @property
    def passed(self) -> bool:
        return not self.errors


def canonical_json(value: Any) -> str:
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False)


def definition_hash(definition: dict[str, Any]) -> str:
    """definitionHash = sha256(去 uiMetadata 的规范化定义)（§3.4.5：uiMetadata 不参与）。"""
    stripped = {k: v for k, v in definition.items() if k != "uiMetadata"}
    return hashlib.sha256(canonical_json(stripped).encode("utf-8")).hexdigest()


def content_hash_from_text(raw_json: str) -> str:
    """对原始定义 JSON 文本做 hash（Java 提交 contentHash 的对照口径）。"""
    return hashlib.sha256(raw_json.encode("utf-8")).hexdigest()


def validate_workflow_definition(definition: dict[str, Any]) -> ValidationReport:
    """执行完整图校验；返回错误/警告列表（无副作用）。"""
    report = ValidationReport()
    if not isinstance(definition, dict):
        report.error("$", "WORKFLOW_DEFINITION_INVALID", "definition 必须是 JSON 对象")
        return report

    _check_secrets(definition, report)
    schema_version = definition.get("schemaVersion")
    if schema_version is not None and not isinstance(schema_version, str):
        report.error("/schemaVersion", "WORKFLOW_DEFINITION_INVALID", "schemaVersion 必须是字符串")

    nodes_raw = definition.get("nodes")
    edges_raw = definition.get("edges")
    if not isinstance(nodes_raw, list):
        report.error("/nodes", "WORKFLOW_DEFINITION_INVALID", "nodes 必须是数组")
        return report
    if not isinstance(edges_raw, list):
        report.error("/edges", "WORKFLOW_DEFINITION_INVALID", "edges 必须是数组")
        return report
    if len(nodes_raw) > MAX_NODES:
        report.error("/nodes", "WORKFLOW_BUDGET_INVALID", f"节点数超过上限 {MAX_NODES}")
    if len(edges_raw) > MAX_EDGES:
        report.error("/edges", "WORKFLOW_BUDGET_INVALID", f"边数超过上限 {MAX_EDGES}")

    nodes = _index_nodes(nodes_raw, report)
    _index_edges(edges_raw, report)

    _check_node_dedup(nodes_raw, report)
    _check_edge_dedup(edges_raw, report)
    _check_edge_refs(edges_raw, nodes, report)
    _check_start_end(nodes_raw, report)
    _check_node_types_and_config(nodes_raw, report)
    _check_cycles(nodes_raw, edges_raw, report)
    _check_isolated(nodes_raw, edges_raw, report)
    _check_reachability(nodes_raw, edges_raw, report)
    _check_termination(nodes_raw, edges_raw, report)
    _check_conditions(nodes_raw, edges_raw, report)
    _check_budget(definition, report)
    _check_variable_refs(nodes_raw, edges_raw, report)
    return report


# --------------------------------------------------------------- helpers


def _check_secrets(definition: dict[str, Any], report: ValidationReport) -> None:
    raw = canonical_json(definition).lower()
    for marker in _SECRET_LIKE:
        if marker in raw:
            report.error("$", "WORKFLOW_DEFINITION_INVALID", "定义中不得包含密钥形态内容")
            return

    def walk(value: Any, path: str) -> None:
        if isinstance(value, dict):
            for key, child in value.items():
                if key in FORBIDDEN_KEYS:
                    report.error(f"{path}/{key}", "WORKFLOW_DEFINITION_INVALID",
                                 f"定义中不得包含字段 {key}")
                walk(child, f"{path}/{key}")
        elif isinstance(value, list):
            for i, child in enumerate(value):
                walk(child, f"{path}/{i}")

    walk(definition, "")


def _index_nodes(nodes_raw: list[Any], report: ValidationReport) -> dict[str, dict[str, Any]]:
    nodes: dict[str, dict[str, Any]] = {}
    for i, item in enumerate(nodes_raw):
        if not isinstance(item, dict):
            report.error(f"/nodes/{i}", "WORKFLOW_DEFINITION_INVALID", "节点必须是对象")
            continue
        node_id = item.get("nodeId")
        if not isinstance(node_id, str) or not node_id.strip():
            report.error(f"/nodes/{i}/nodeId", "WORKFLOW_DEFINITION_INVALID",
                         "nodeId 必须为非空字符串")
            continue
        nodes[node_id] = item
    return nodes


def _index_edges(edges_raw: list[Any], report: ValidationReport) -> dict[str, dict[str, Any]]:
    edges: dict[str, dict[str, Any]] = {}
    for i, item in enumerate(edges_raw):
        if not isinstance(item, dict):
            report.error(f"/edges/{i}", "WORKFLOW_DEFINITION_INVALID", "边必须是对象")
            continue
        edge_id = item.get("edgeId")
        if not isinstance(edge_id, str) or not edge_id.strip():
            report.error(f"/edges/{i}/edgeId", "WORKFLOW_DEFINITION_INVALID",
                         "edgeId 必须为非空字符串")
            continue
        edges[edge_id] = item
    return edges


def _check_node_dedup(nodes_raw: list[Any], report: ValidationReport) -> None:
    seen: set[str] = set()
    for i, item in enumerate(nodes_raw):
        if isinstance(item, dict) and isinstance(item.get("nodeId"), str):
            node_id = item["nodeId"]
            if node_id in seen:
                report.error(f"/nodes/{i}/nodeId", "WORKFLOW_DUPLICATE_NODE",
                             f"节点 ID 重复: {node_id}", node_id=node_id)
            seen.add(node_id)


def _check_edge_dedup(edges_raw: list[Any], report: ValidationReport) -> None:
    seen: set[str] = set()
    for i, item in enumerate(edges_raw):
        if isinstance(item, dict) and isinstance(item.get("edgeId"), str):
            edge_id = item["edgeId"]
            if edge_id in seen:
                report.error(f"/edges/{i}/edgeId", "WORKFLOW_DUPLICATE_EDGE",
                             f"边 ID 重复: {edge_id}", edge_id=edge_id)
            seen.add(edge_id)


def _check_edge_refs(edges_raw: list[Any], nodes: dict[str, dict[str, Any]],
                     report: ValidationReport) -> None:
    for i, item in enumerate(edges_raw):
        if not isinstance(item, dict):
            continue
        edge_id = item.get("edgeId") if isinstance(item.get("edgeId"), str) else None
        source = item.get("sourceNodeId")
        target = item.get("targetNodeId")
        if not isinstance(source, str) or source not in nodes:
            report.error(f"/edges/{i}/sourceNodeId", "WORKFLOW_EDGE_INVALID",
                         "sourceNodeId 引用了不存在的节点", edge_id=edge_id)
        if not isinstance(target, str) or target not in nodes:
            report.error(f"/edges/{i}/targetNodeId", "WORKFLOW_EDGE_INVALID",
                         "targetNodeId 引用了不存在的节点", edge_id=edge_id)
        if isinstance(source, str) and isinstance(target, str) and source == target:
            report.error(f"/edges/{i}", "WORKFLOW_EDGE_INVALID", "不允许自环边", edge_id=edge_id)


def _check_start_end(nodes_raw: list[Any], report: ValidationReport) -> None:
    starts = [n for n in nodes_raw if isinstance(n, dict) and n.get("nodeType") == "START"]
    ends = [n for n in nodes_raw if isinstance(n, dict) and n.get("nodeType") == "END"]
    if len(starts) != 1:
        report.error("/nodes", "WORKFLOW_START_INVALID",
                     f"必须恰好有一个 START 节点（实际 {len(starts)}）")
    if len(ends) < 1:
        report.error("/nodes", "WORKFLOW_END_MISSING", "至少需要一个 END 节点")


def _check_node_types_and_config(nodes_raw: list[Any], report: ValidationReport) -> None:
    for i, item in enumerate(nodes_raw):
        if not isinstance(item, dict) or not isinstance(item.get("nodeId"), str):
            continue
        node_id = item["nodeId"]
        node_type = item.get("nodeType")
        if not isinstance(node_type, str) or node_type not in SUPPORTED_NODE_KINDS:
            report.error(
                f"/nodes/{i}/nodeType", "AGENT_WORKFLOW_NODE_UNSUPPORTED",
                f"节点类型不受支持: {node_type}", node_id=node_id,
            )
            continue
        config = item.get("config")
        if config is not None and not isinstance(config, dict):
            report.error(f"/nodes/{i}/config", "WORKFLOW_DEFINITION_INVALID",
                         "config 必须是对象", node_id=node_id)
            continue
        cfg = config if isinstance(config, dict) else {}
        if node_type == "LLM":
            if not isinstance(cfg.get("modelVersionId"), (str, int)) or str(
                    cfg.get("modelVersionId") or "").strip() in ("", "latest"):
                report.error(f"/nodes/{i}/config/modelVersionId", "WORKFLOW_NODE_CONFIG_INVALID",
                             "LLM 节点必须绑定明确的 modelVersionId（禁止 latest）",
                             node_id=node_id)
            if not isinstance(cfg.get("promptVersionId"), (str, int)) or str(
                    cfg.get("promptVersionId") or "").strip() in ("", "latest"):
                report.error(f"/nodes/{i}/config/promptVersionId", "WORKFLOW_NODE_CONFIG_INVALID",
                             "LLM 节点必须绑定明确的 promptVersionId（禁止 latest）",
                             node_id=node_id)
        elif node_type == "RAG":
            kb_id = cfg.get("knowledgeBaseId")
            if not isinstance(kb_id, (str, int)) or str(kb_id).strip() in ("", "latest"):
                report.error(f"/nodes/{i}/config/knowledgeBaseId", "WORKFLOW_NODE_CONFIG_INVALID",
                             "RAG 节点必须绑定明确的 knowledgeBaseId", node_id=node_id)
        elif node_type == "TOOL":
            if not isinstance(cfg.get("toolName"), str) or not cfg.get("toolName", "").strip():
                report.error(f"/nodes/{i}/config/toolName", "WORKFLOW_NODE_CONFIG_INVALID",
                             "TOOL 节点必须声明 toolName", node_id=node_id)
        elif node_type == "CONDITION":
            cases = cfg.get("cases")
            if not isinstance(cases, list) or not cases:
                report.error(f"/nodes/{i}/config/cases", "WORKFLOW_CONDITION_INVALID",
                             "CONDITION 节点必须声明有序 cases", node_id=node_id)
            else:
                for j, case in enumerate(cases):
                    if not isinstance(case, dict) or not isinstance(case.get("branch"), str):
                        report.error(f"/nodes/{i}/config/cases/{j}", "WORKFLOW_CONDITION_INVALID",
                                     "case 必须含 branch", node_id=node_id)
                        continue
                    expr = case.get("expression")
                    if not isinstance(expr, str) or not expr.strip():
                        report.error(f"/nodes/{i}/config/cases/{j}/expression",
                                     "WORKFLOW_CONDITION_INVALID",
                                     "case 必须含 expression", node_id=node_id)
                    elif len(expr) > MAX_EXPRESSION_LENGTH:
                        report.error(f"/nodes/{i}/config/cases/{j}/expression",
                                     "WORKFLOW_CONDITION_INVALID",
                                     "expression 超长", node_id=node_id)
            if not isinstance(cfg.get("default"), str) or not cfg.get("default", "").strip():
                report.error(f"/nodes/{i}/config/default", "WORKFLOW_CONDITION_INVALID",
                             "CONDITION 节点必须声明 default 分支", node_id=node_id)


def _adjacency(edges_raw: list[Any]) -> tuple[dict[str, list[str]], dict[str, int]]:
    adj: dict[str, list[str]] = {}
    in_degree: dict[str, int] = {}
    for item in edges_raw:
        if not isinstance(item, dict):
            continue
        source = item.get("sourceNodeId")
        target = item.get("targetNodeId")
        if isinstance(source, str) and isinstance(target, str):
            adj.setdefault(source, []).append(target)
            in_degree[target] = in_degree.get(target, 0) + 1
            in_degree.setdefault(source, in_degree.get(source, 0))
    return adj, in_degree


def _check_cycles(nodes_raw: list[Any], edges_raw: list[Any], report: ValidationReport) -> None:
    node_ids = [n["nodeId"] for n in nodes_raw
                if isinstance(n, dict) and isinstance(n.get("nodeId"), str)]
    adj, _ = _adjacency(edges_raw)
    # Kahn 拓扑排序
    indeg: dict[str, int] = {nid: 0 for nid in node_ids}
    for targets in adj.values():
        for t in targets:
            if t in indeg:
                indeg[t] += 1
    queue = deque([nid for nid in node_ids if indeg[nid] == 0])
    visited = 0
    while queue:
        cur = queue.popleft()
        visited += 1
        for t in adj.get(cur, []):
            if t in indeg:
                indeg[t] -= 1
                if indeg[t] == 0:
                    queue.append(t)
    if visited != len(node_ids):
        report.error("/edges", "WORKFLOW_CYCLE", "存在环（首版 DAG 不允许循环）")


def _check_isolated(nodes_raw: list[Any], edges_raw: list[Any], report: ValidationReport) -> None:
    adj, in_degree = _adjacency(edges_raw)
    for i, item in enumerate(nodes_raw):
        if not isinstance(item, dict) or not isinstance(item.get("nodeId"), str):
            continue
        node_id = item["nodeId"]
        node_type = item.get("nodeType")
        if node_type in ("START", "END"):
            continue
        out_deg = len(adj.get(node_id, []))
        in_deg = in_degree.get(node_id, 0)
        if in_deg == 0 or out_deg == 0:
            report.error(f"/nodes/{i}", "WORKFLOW_NODE_ISOLATED",
                         f"节点 {node_id} 为孤立节点（入度 {in_deg}，出度 {out_deg}）",
                         node_id=node_id)


def _check_reachability(nodes_raw: list[Any], edges_raw: list[Any],
                        report: ValidationReport) -> None:
    starts = [n for n in nodes_raw if isinstance(n, dict) and n.get("nodeType") == "START"]
    if len(starts) != 1:
        return
    start_id = starts[0].get("nodeId")
    if not isinstance(start_id, str):
        return
    adj, _ = _adjacency(edges_raw)
    seen: set[str] = set()
    queue = deque([start_id])
    while queue:
        cur = queue.popleft()
        if cur in seen:
            continue
        seen.add(cur)
        for t in adj.get(cur, []):
            queue.append(t)
    for i, item in enumerate(nodes_raw):
        if not isinstance(item, dict) or not isinstance(item.get("nodeId"), str):
            continue
        node_id = item["nodeId"]
        if node_id not in seen:
            report.error(f"/nodes/{i}", "WORKFLOW_NODE_UNREACHABLE",
                         f"节点 {node_id} 无法从 START 到达", node_id=node_id)


def _check_termination(nodes_raw: list[Any], edges_raw: list[Any],
                       report: ValidationReport) -> None:
    """反图可达：从 END 沿反向边可达的节点才可能到达 END。"""
    adj, _ = _adjacency(edges_raw)
    reverse: dict[str, list[str]] = {}
    for src, targets in adj.items():
        for t in targets:
            reverse.setdefault(t, []).append(src)
    ends = [n["nodeId"] for n in nodes_raw
            if isinstance(n, dict) and n.get("nodeType") == "END"]
    seen: set[str] = set()
    queue = deque(ends)
    while queue:
        cur = queue.popleft()
        if cur in seen:
            continue
        seen.add(cur)
        for prev in reverse.get(cur, []):
            queue.append(prev)
    for i, item in enumerate(nodes_raw):
        if not isinstance(item, dict) or not isinstance(item.get("nodeId"), str):
            continue
        node_id = item["nodeId"]
        if item.get("nodeType") == "END":
            continue
        if node_id not in seen:
            report.error(f"/nodes/{i}", "WORKFLOW_DEAD_END",
                         f"节点 {node_id} 无法到达 END", node_id=node_id)


def _check_conditions(nodes_raw: list[Any], edges_raw: list[Any],
                      report: ValidationReport) -> None:
    """CONDITION 的分支必须与出边 branch 对应（cases + default 均有出边）。"""
    for i, item in enumerate(nodes_raw):
        if not isinstance(item, dict) or item.get("nodeType") != "CONDITION":
            continue
        node_id = item.get("nodeId")
        raw_cfg = item.get("config")
        cfg: dict[str, Any] = raw_cfg if isinstance(raw_cfg, dict) else {}
        branches = {str(e.get("condition")) for e in edges_raw
                    if isinstance(e, dict) and e.get("sourceNodeId") == node_id}
        declared: set[str] = set()
        for case in (cfg.get("cases") or []):
            if isinstance(case, dict) and isinstance(case.get("branch"), str):
                declared.add(case["branch"])
        default = cfg.get("default")
        if isinstance(default, str) and default.strip():
            declared.add(default)
        missing = sorted(b for b in declared if b and b not in branches)
        if missing:
            report.error(f"/nodes/{i}/config", "WORKFLOW_CONDITION_INVALID",
                         f"CONDITION 声明的分支缺少出边: {missing}", node_id=node_id)
        unknown = sorted(str(b) for b in branches if b not in (None, "None") and b not in declared)
        if unknown:
            report.error(f"/nodes/{i}/config", "WORKFLOW_CONDITION_INVALID",
                         f"出边 branch 未在 cases/default 中声明: {unknown}", node_id=node_id)


def _check_budget(definition: dict[str, Any], report: ValidationReport) -> None:
    policy = definition.get("runtimePolicy")
    if policy is None:
        return
    if not isinstance(policy, dict):
        report.error("/runtimePolicy", "WORKFLOW_BUDGET_INVALID", "runtimePolicy 必须是对象")
        return
    max_steps = policy.get("maxSteps")
    if max_steps is not None and (not isinstance(max_steps, int) or isinstance(max_steps, bool)
                                  or max_steps <= 0 or max_steps > MAX_STEPS):
        report.error("/runtimePolicy/maxSteps", "WORKFLOW_BUDGET_INVALID",
                     f"maxSteps 必须为 1..{MAX_STEPS}")
    timeout = policy.get("timeoutSeconds")
    if timeout is not None and (not isinstance(timeout, (int, float)) or isinstance(timeout, bool)
                                or timeout <= 0 or timeout > MAX_TIMEOUT_SECONDS):
        report.error("/runtimePolicy/timeoutSeconds", "WORKFLOW_BUDGET_INVALID",
                     f"timeoutSeconds 必须为 (0, {MAX_TIMEOUT_SECONDS}]")


def _check_variable_refs(nodes_raw: list[Any], edges_raw: list[Any],
                         report: ValidationReport) -> None:
    """输入映射引用必须存在于支配（所有到达路径上都已产生）的节点输出。"""
    node_ids = {n["nodeId"] for n in nodes_raw
                if isinstance(n, dict) and isinstance(n.get("nodeId"), str)}
    adj, _ = _adjacency(edges_raw)
    for i, item in enumerate(nodes_raw):
        if not isinstance(item, dict):
            continue
        node_id = item.get("nodeId")
        if not isinstance(node_id, str):
            continue
        mapping = item.get("inputMapping")
        if not isinstance(mapping, dict):
            continue
        for key, ref in mapping.items():
            if not isinstance(ref, str):
                continue
            if not ref.startswith("$ref:"):
                continue
            target = ref[len("$ref:"):].split(".")[0]
            if target in ("input", "context"):
                continue
            if target not in node_ids:
                report.error(f"/nodes/{i}/inputMapping/{key}", "WORKFLOW_VAR_INVALID",
                             f"引用了不存在的节点输出: {ref}", node_id=node_id)
                continue
            # 支配：所有从 START 到 node_id 的路径都必须经过 target
            if not _dominates(target, node_id, nodes_raw, adj):
                report.error(f"/nodes/{i}/inputMapping/{key}", "WORKFLOW_VAR_INVALID",
                             f"引用 {ref} 不在支配路径上（可能未定义）", node_id=node_id)


def _dominates(target: str, node_id: str, nodes_raw: list[Any],
               adj: dict[str, list[str]]) -> bool:
    if target == node_id:
        return False
    starts = [n["nodeId"] for n in nodes_raw
              if isinstance(n, dict) and n.get("nodeType") == "START"]
    if len(starts) != 1:
        return True
    start = starts[0]
    if target == start:
        return True
    # 去掉 target 后若 node_id 不可达 → target 在所有路径上
    seen: set[str] = set()
    queue = deque([start])
    while queue:
        cur = queue.popleft()
        if cur in seen:
            continue
        seen.add(cur)
        if cur == target and cur != start:
            continue  # 不穿过 target
        for nxt in adj.get(cur, []):
            if nxt == target:
                continue
            queue.append(nxt)
    return node_id not in seen


__all__ = [
    "SUPPORTED_NODE_KINDS",
    "VALIDATOR_VERSION",
    "ValidationIssue",
    "ValidationReport",
    "canonical_json",
    "content_hash_from_text",
    "definition_hash",
    "validate_workflow_definition",
]