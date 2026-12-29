"""Workflow 定义完整图校验 + 六型节点执行器单测（M6.1；CONTRACT-007 §5）。"""

from __future__ import annotations

from typing import Any

import pytest

from ai_platform.core.errors import PlatformError, ValidationError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.workflow.engine import (
    NodeKind,
    NodeStatus,
    WorkflowDefinition,
    WorkflowEdge,
    WorkflowEngine,
    WorkflowNode,
)
from ai_platform.modules.workflow.nodes import NodeExecutionContext, build_node_executors
from ai_platform.modules.workflow.validation_service import validate_definition
from ai_platform.modules.workflow.validator import (
    definition_hash,
    validate_workflow_definition,
)

PRINCIPAL = TrustedPrincipal(tenant_id=1, user_id=1, roles=("USER",), trace_id="t")


def _def(nodes: list[dict[str, Any]], edges: list[dict[str, Any]], **extra: Any) -> dict[str, Any]:
    base: dict[str, Any] = {
        "schemaVersion": "1.0",
        "nodes": nodes,
        "edges": edges,
        "uiMetadata": {"viewport": {}, "positions": {}},
    }
    base.update(extra)
    return base


def _simple_nodes() -> list[dict[str, Any]]:
    return [
        {"nodeId": "start", "nodeType": "START", "config": {}},
        {"nodeId": "llm", "nodeType": "LLM",
         "config": {"modelVersionId": "30001", "promptVersionId": "40001", "prompt": "hi"}},
        {"nodeId": "end", "nodeType": "END", "config": {}},
    ]


def _simple_edges() -> list[dict[str, Any]]:
    return [
        {"edgeId": "e1", "sourceNodeId": "start", "targetNodeId": "llm"},
        {"edgeId": "e2", "sourceNodeId": "llm", "targetNodeId": "end"},
    ]


def _llm_cfg() -> dict[str, Any]:
    return {"modelVersionId": "1", "promptVersionId": "1", "prompt": "x"}


# ------------------------------------------------------------ 图校验


def test_valid_workflow_passes() -> None:
    report = validate_workflow_definition(_def(_simple_nodes(), _simple_edges()))
    assert report.passed, [e.to_dict() for e in report.errors]


def test_duplicate_node_and_edge_ids_rejected() -> None:
    nodes = [*_simple_nodes(), {"nodeId": "start", "nodeType": "START", "config": {}}]
    report = validate_workflow_definition(_def(nodes, _simple_edges()))
    codes = {e.code for e in report.errors}
    assert "WORKFLOW_DUPLICATE_NODE" in codes

    edges = [*_simple_edges(), {"edgeId": "e1", "sourceNodeId": "start", "targetNodeId": "end"}]
    report2 = validate_workflow_definition(_def(_simple_nodes(), edges))
    assert "WORKFLOW_DUPLICATE_EDGE" in {e.code for e in report2.errors}


def test_start_and_end_required() -> None:
    nodes = [
        {"nodeId": "a", "nodeType": "LLM",
         "config": {"modelVersionId": "1", "promptVersionId": "1", "prompt": "x"}},
        {"nodeId": "end", "nodeType": "END", "config": {}},
    ]
    report = validate_workflow_definition(_def(nodes, []))
    assert "WORKFLOW_START_INVALID" in {e.code for e in report.errors}

    nodes2 = [{"nodeId": "start", "nodeType": "START", "config": {}}]
    report2 = validate_workflow_definition(_def(nodes2, []))
    assert "WORKFLOW_END_MISSING" in {e.code for e in report2.errors}


def test_edge_reference_must_exist() -> None:
    edges = [*_simple_edges(), {"edgeId": "e3", "sourceNodeId": "ghost", "targetNodeId": "end"}]
    report = validate_workflow_definition(_def(_simple_nodes(), edges))
    assert "WORKFLOW_EDGE_INVALID" in {e.code for e in report.errors}


def test_cycle_rejected() -> None:
    nodes = [*_simple_nodes(), {"nodeId": "llm2", "nodeType": "LLM", "config": _llm_cfg()}]
    edges = [
        *_simple_edges(),
        {"edgeId": "e3", "sourceNodeId": "llm", "targetNodeId": "llm2"},
        {"edgeId": "e4", "sourceNodeId": "llm2", "targetNodeId": "llm"},
    ]
    report = validate_workflow_definition(_def(nodes, edges))
    assert "WORKFLOW_CYCLE" in {e.code for e in report.errors}


def test_isolated_node_and_unreachable_and_dead_end() -> None:
    nodes = [*_simple_nodes(),
             {"nodeId": "orphan", "nodeType": "LLM", "config": _llm_cfg()}]
    report = validate_workflow_definition(_def(nodes, _simple_edges()))
    codes = {e.code for e in report.errors}
    assert "WORKFLOW_NODE_ISOLATED" in codes

    # 无法到达 END 的节点：llm → llm2 但没有出口
    nodes2 = [*_simple_nodes(), {"nodeId": "llm2", "nodeType": "LLM", "config": _llm_cfg()}]
    edges2 = [
        {"edgeId": "e1", "sourceNodeId": "start", "targetNodeId": "llm"},
        {"edgeId": "e2", "sourceNodeId": "llm", "targetNodeId": "llm2"},
        {"edgeId": "e3", "sourceNodeId": "end", "targetNodeId": "llm2"},
    ]
    report2 = validate_workflow_definition(_def(nodes2, edges2))
    assert "WORKFLOW_DEAD_END" in {e.code for e in report2.errors}


def test_unsupported_node_type_and_latest_ref_rejected() -> None:
    nodes = [
        {"nodeId": "start", "nodeType": "START", "config": {}},
        {"nodeId": "magic", "nodeType": "AGENT", "config": {}},
        {"nodeId": "end", "nodeType": "END", "config": {}},
    ]
    edges = [
        {"edgeId": "e1", "sourceNodeId": "start", "targetNodeId": "magic"},
        {"edgeId": "e2", "sourceNodeId": "magic", "targetNodeId": "end"},
    ]
    report = validate_workflow_definition(_def(nodes, edges))
    assert "AGENT_WORKFLOW_NODE_UNSUPPORTED" in {e.code for e in report.errors}

    nodes2 = _simple_nodes()
    nodes2[1]["config"] = {"modelVersionId": "latest", "promptVersionId": "40001",
                           "prompt": "hi"}
    report2 = validate_workflow_definition(_def(nodes2, _simple_edges()))
    assert "WORKFLOW_NODE_CONFIG_INVALID" in {e.code for e in report2.errors}


def test_condition_requires_cases_default_and_branch_edges() -> None:
    nodes = [
        {"nodeId": "start", "nodeType": "START", "config": {}},
        {"nodeId": "cond", "nodeType": "CONDITION",
         "config": {"cases": [], "default": ""}},
        {"nodeId": "end", "nodeType": "END", "config": {}},
    ]
    edges = [
        {"edgeId": "e1", "sourceNodeId": "start", "targetNodeId": "cond"},
        {"edgeId": "e2", "sourceNodeId": "cond", "targetNodeId": "end"},
    ]
    report = validate_workflow_definition(_def(nodes, edges))
    assert "WORKFLOW_CONDITION_INVALID" in {e.code for e in report.errors}

    # 声明了分支但缺出边
    nodes2 = [
        {"nodeId": "start", "nodeType": "START", "config": {}},
        {"nodeId": "cond", "nodeType": "CONDITION",
         "config": {"cases": [{"branch": "yes", "expression": "x == 1"}],
                    "default": "no"}},
        {"nodeId": "end", "nodeType": "END", "config": {}},
    ]
    edges2 = [
        {"edgeId": "e1", "sourceNodeId": "start", "targetNodeId": "cond"},
        {"edgeId": "e2", "sourceNodeId": "cond", "targetNodeId": "end", "condition": "no"},
    ]
    report2 = validate_workflow_definition(_def(nodes2, edges2))
    assert "WORKFLOW_CONDITION_INVALID" in {e.code for e in report2.errors}


def test_budget_limits_enforced() -> None:
    report = validate_workflow_definition(_def(
        _simple_nodes(), _simple_edges(),
        runtimePolicy={"maxSteps": 0, "timeoutSeconds": 99999},
    ))
    codes = {e.code for e in report.errors}
    assert "WORKFLOW_BUDGET_INVALID" in codes


def test_secret_like_and_forbidden_keys_rejected() -> None:
    nodes = _simple_nodes()
    nodes[1]["config"]["apiKey"] = "sk-live-1234567890abcdef"
    report = validate_workflow_definition(_def(nodes, _simple_edges()))
    assert "WORKFLOW_DEFINITION_INVALID" in {e.code for e in report.errors}


def test_variable_ref_must_exist_and_be_dominating() -> None:
    nodes = _simple_nodes()
    nodes[1]["inputMapping"] = {"x": "$ref:ghost.out"}
    report = validate_workflow_definition(_def(nodes, _simple_edges()))
    assert "WORKFLOW_VAR_INVALID" in {e.code for e in report.errors}

    # 支配：start → llm（引用 end，end 不在路径上）
    nodes2 = _simple_nodes()
    nodes2[1]["inputMapping"] = {"x": "$ref:end.out"}
    report2 = validate_workflow_definition(_def(nodes2, _simple_edges()))
    assert "WORKFLOW_VAR_INVALID" in {e.code for e in report2.errors}

    # 合法引用 start
    nodes3 = _simple_nodes()
    nodes3[1]["inputMapping"] = {"x": "$ref:start.input"}
    report3 = validate_workflow_definition(_def(nodes3, _simple_edges()))
    assert report3.passed


def test_definition_hash_ignores_ui_metadata() -> None:
    a = _def(_simple_nodes(), _simple_edges(), uiMetadata={"positions": {"a": [1, 2]}})
    b = _def(_simple_nodes(), _simple_edges(), uiMetadata={"positions": {"b": [9, 9]}})
    assert definition_hash(a) == definition_hash(b)


# ------------------------------------------------------- 校验回执


def test_validate_definition_returns_pass_receipt() -> None:
    receipt = validate_definition(
        manifest=_def(_simple_nodes(), _simple_edges()),
        schema_version="1.0", declared_hash="0" * 64,
    )
    assert receipt["validationStatus"] == "PASS"
    assert receipt["valid"] is True
    assert len(receipt["contentHash"]) == 64
    assert len(receipt["receiptHash"]) == 64
    assert receipt["errors"] == []
    assert receipt["expiry"]


def test_validate_definition_returns_fail_receipt() -> None:
    bad = _def(_simple_nodes(), [])
    receipt = validate_definition(manifest=bad, schema_version="1.0", declared_hash="0" * 64)
    assert receipt["validationStatus"] == "FAIL"
    assert receipt["valid"] is False
    assert receipt["errors"]


def test_validate_definition_indeterminate_for_unknown_resource() -> None:
    receipt = validate_definition(
        manifest={}, schema_version="1.0", declared_hash="0" * 64,
        resource_type="MAGIC",
    )
    assert receipt["validationStatus"] == "INDETERMINATE"
    assert receipt["valid"] is False


# ------------------------------------------------------------ 节点执行器


class _FakeGateway:
    def __init__(self) -> None:
        self.requests: list[Any] = []

    async def chat(self, tenant_id: int, request: Any) -> Any:
        self.requests.append((tenant_id, request))

        class R:
            content = "llm-output"
            model = "m"
            usage = type("U", (), {"input_tokens": 3, "output_tokens": 4})()
        return R()


class _FakeToolExecutor:
    def __init__(self) -> None:
        self.calls: list[tuple[str, dict[str, Any]]] = []

    async def execute(self, name: str, principal: Any, args: dict[str, Any],
                      execution_id: int | None = None) -> Any:
        self.calls.append((name, args))

        class Outcome:
            def __init__(self) -> None:
                self.output = {"ok": True}
                self.status = "SUCCESS"
                self.reused = False

        return Outcome()


async def test_condition_executor_selects_branch_by_controlled_expression() -> None:
    executors = build_node_executors(NodeExecutionContext())
    node = WorkflowNode(node_id="c", kind=NodeKind.CONDITION, config={
        "cases": [{"branch": "high", "expression": "score >= 80"}],
        "default": "low",
    })
    assert await executors[NodeKind.CONDITION](PRINCIPAL, node, {"score": 90}) == "high"
    assert await executors[NodeKind.CONDITION](PRINCIPAL, node, {"score": 10}) == "low"


async def test_condition_executor_rejects_bad_expression() -> None:
    executors = build_node_executors(NodeExecutionContext())
    node = WorkflowNode(node_id="c", kind=NodeKind.CONDITION, config={
        "cases": [{"branch": "x", "expression": "eval('1+1')"}],
        "default": "low",
    })
    with pytest.raises(ValidationError) as exc:
        await executors[NodeKind.CONDITION](PRINCIPAL, node, {})
    assert exc.value.detail.code == "WORKFLOW_CONDITION_INVALID"


async def test_llm_executor_calls_gateway_and_requires_explicit_version() -> None:
    gateway = _FakeGateway()
    executors = build_node_executors(NodeExecutionContext(gateway=gateway))  # type: ignore[arg-type]
    node = WorkflowNode(node_id="l", kind=NodeKind.LLM, config={
        "modelVersionId": "30001", "promptVersionId": "40001", "prompt": "hi {{input}}",
    })
    result = await executors[NodeKind.LLM](PRINCIPAL, node, {"input": "world"})
    assert result["content"] == "llm-output"
    assert gateway.requests[0][1].messages[0].content == "hi world"

    bad = WorkflowNode(node_id="l", kind=NodeKind.LLM, config={"prompt": "x"})
    with pytest.raises(ValidationError):
        await executors[NodeKind.LLM](PRINCIPAL, bad, {})


async def test_tool_executor_calls_gateway() -> None:
    tool_executor = _FakeToolExecutor()
    executors = build_node_executors(
        NodeExecutionContext(tool_executor=tool_executor)  # type: ignore[arg-type]
    )
    node = WorkflowNode(node_id="t", kind=NodeKind.TOOL,
                        config={"toolName": "search_knowledge", "arguments": {"query": "q"}})
    result = await executors[NodeKind.TOOL](PRINCIPAL, node, {})
    assert result["tool"] == "search_knowledge"
    assert tool_executor.calls[0][0] == "search_knowledge"


async def test_rag_executor_requires_retriever_and_kb() -> None:
    executors = build_node_executors(NodeExecutionContext())
    node = WorkflowNode(node_id="r", kind=NodeKind.RAG,
                        config={"knowledgeBaseId": "10", "query": "q"})
    with pytest.raises(PlatformError) as exc:
        await executors[NodeKind.RAG](PRINCIPAL, node, {})
    assert exc.value.detail.code == "AGENT_WORKFLOW_NODE_UNSUPPORTED"


async def test_condition_path_executes_in_engine() -> None:
    """两条件路径实际执行：CONDITION 选分支后只走对应路径（M6.1 验收）。"""

    async def start(principal: TrustedPrincipal, node: Any, context: dict[str, Any]) -> Any:
        return {"input": 10}

    async def end(principal: TrustedPrincipal, node: Any, context: dict[str, Any]) -> Any:
        return context

    executors = build_node_executors(NodeExecutionContext())
    engine = WorkflowEngine({
        NodeKind.START: start,
        NodeKind.CONDITION: executors[NodeKind.CONDITION],
        NodeKind.END: end,
    })
    definition = WorkflowDefinition(
        nodes=(
            WorkflowNode(node_id="start", kind=NodeKind.START),
            WorkflowNode(node_id="cond", kind=NodeKind.CONDITION, config={
                "cases": [{"branch": "high", "expression": "input >= 5"}],
                "default": "low",
            }),
            WorkflowNode(node_id="high_end", kind=NodeKind.END),
            WorkflowNode(node_id="low_end", kind=NodeKind.END),
        ),
        edges=(
            WorkflowEdge(source="start", target="cond"),
            WorkflowEdge(source="cond", target="high_end", branch="high"),
            WorkflowEdge(source="cond", target="low_end", branch="low"),
        ),
    )
    instance = await engine.run(PRINCIPAL, "i1", definition, {"input": 10})
    assert instance.status is NodeStatus.SUCCEEDED
    assert instance.nodes[-1].node_id == "high_end"
