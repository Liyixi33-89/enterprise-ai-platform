"""Workflow 六型节点执行器（CONTRACT-007 §4.1；M6.1）。

| 节点类型 | 行为 |
|---|---|
| START | 透传（输出上下文） |
| END | 终止（输出上下文） |
| LLM | 调 ModelGateway（明确 modelVersionId + promptVersionId；预算与错误定位） |
| RAG | 调检索（必须经 Mandatory Filter/ACL 前置；输出 evidence） |
| TOOL | 调 ToolExecutionGateway（副作用台账/幂等/UNKNOWN 语义） |
| CONDITION | 显式 cases + default 分支（记录已提交分支；表达式失败形成明确错误） |

⚠️ 无副作用约束：CONDITION 表达式只支持受控比较语法（`==`/`!=`/`<`/`<=`/`>`/`>=`），
不做 eval / 任意表达式求值（CONTRACT-007 §3.2.5）。

⚠️ 本模块只依赖 core 与 modules（分层契约：不 import infrastructure）。
"""

from __future__ import annotations

import json
import re
from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

from ai_platform.core.errors import PlatformError, ValidationError
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.modules.model.gateway import ChatMessage, ChatRequest, ModelGateway
from ai_platform.modules.tool.execution import ToolExecutionGateway
from ai_platform.modules.workflow.engine import (
    APPROVAL_TICKET_CONTEXT_KEY,
    ApprovalInterrupt,
    NodeKind,
    WorkflowNode,
)

_CONDITION_RE = re.compile(
    r"^\s*([A-Za-z_][A-Za-z0-9_.]*)\s*(==|!=|<=|>=|<|>)\s*(.+?)\s*$"
)


@dataclass(frozen=True, slots=True)
class NodeExecutionContext:
    """节点执行依赖（由装配根注入）。"""

    gateway: ModelGateway | None = None
    tool_executor: ToolExecutionGateway | None = None
    rag_retriever: Callable[[TrustedPrincipal, str, int], Any] | None = None
    default_model: str | None = None


def build_node_executors(deps: NodeExecutionContext) -> dict[NodeKind, Any]:
    """构造六型节点执行器（缺依赖时明确失败，不静默返回空结果）。"""
    return {
        NodeKind.START: _passthrough,
        NodeKind.END: _passthrough,
        NodeKind.LLM: _llm_executor(deps),
        NodeKind.RAG: _rag_executor(deps),
        NodeKind.TOOL: _tool_executor(deps),
        NodeKind.CONDITION: _condition_executor,
    }


async def _passthrough(
    principal: TrustedPrincipal, node: WorkflowNode, context: dict[str, Any]
) -> Any:
    """START/END 透传：返回上下文快照（浅拷贝，避免自引用导致序列化死循环）。"""
    del principal
    if node.node_id in context:
        return context[node.node_id]
    return {
        k: v for k, v in context.items() if k != APPROVAL_TICKET_CONTEXT_KEY
    }


def _llm_executor(deps: NodeExecutionContext) -> Any:
    async def execute(
        principal: TrustedPrincipal, node: WorkflowNode, context: dict[str, Any]
    ) -> Any:
        if deps.gateway is None:
            raise PlatformError("AGENT_WORKFLOW_NODE_UNSUPPORTED",
                                "LLM 节点执行器未装配 ModelGateway", status_code=500)
        cfg = node.config if isinstance(node.config, dict) else {}
        model_version = cfg.get("modelVersionId")
        if model_version is None or str(model_version).strip() in ("", "latest"):
            raise ValidationError("WORKFLOW_NODE_CONFIG_INVALID",
                                  f"节点 {node.node_id} 缺少明确 modelVersionId")
        prompt = _render_prompt(cfg, context)
        response = await deps.gateway.chat(
            principal.tenant_id,
            ChatRequest(
                messages=[ChatMessage(role="user", content=prompt)],
                model=cfg.get("model") or deps.default_model,
                max_tokens=int(cfg.get("maxTokens") or 512),
            ),
        )
        return {
            "content": response.content,
            "model": response.model,
            "usage": {
                "inputTokens": response.usage.input_tokens,
                "outputTokens": response.usage.output_tokens,
            },
        }

    return execute


def _render_prompt(cfg: dict[str, Any], context: dict[str, Any]) -> str:
    """把 promptVersionId 对应内容或 inline prompt 渲染为文本。

    ⚠️ Workflow 节点只接受 inline `prompt` 文本或 `promptVersionId`（由 Java 解析后注入到
    config.prompt）；不做任意模板表达式求值。
    """
    template = cfg.get("prompt")
    if not isinstance(template, str) or not template.strip():
        raise ValidationError("WORKFLOW_NODE_CONFIG_INVALID", "LLM 节点缺少 prompt 内容")
    rendered = template
    for key, value in context.items():
        if isinstance(value, (str, int, float, bool)):
            rendered = rendered.replace("{{" + str(key) + "}}", str(value))
    return rendered


def _rag_executor(deps: NodeExecutionContext) -> Any:
    async def execute(
        principal: TrustedPrincipal, node: WorkflowNode, context: dict[str, Any]
    ) -> Any:
        if deps.rag_retriever is None:
            raise PlatformError("AGENT_WORKFLOW_NODE_UNSUPPORTED",
                                "RAG 节点执行器未装配检索器", status_code=500)
        cfg = node.config if isinstance(node.config, dict) else {}
        if cfg.get("knowledgeBaseId") is None or str(cfg.get("knowledgeBaseId")).strip() in (
                "", "latest"):
            raise ValidationError("WORKFLOW_NODE_CONFIG_INVALID",
                                  f"节点 {node.node_id} 缺少明确 knowledgeBaseId")
        query = cfg.get("query")
        if not isinstance(query, str) or not query.strip():
            query = str(context.get("input") or "")
        top_k = int(cfg.get("topK") or 5)
        result = await deps.rag_retriever(principal, query, top_k)
        return {"evidence": getattr(result, "context", ""), "query": query}

    return execute


def _tool_executor(deps: NodeExecutionContext) -> Any:
    async def execute(
        principal: TrustedPrincipal, node: WorkflowNode, context: dict[str, Any]
    ) -> Any:
        if deps.tool_executor is None:
            raise PlatformError("AGENT_WORKFLOW_NODE_UNSUPPORTED",
                                "TOOL 节点执行器未装配 ToolExecutionGateway", status_code=500)
        cfg = node.config if isinstance(node.config, dict) else {}
        tool_name = cfg.get("toolName")
        if not isinstance(tool_name, str) or not tool_name.strip():
            raise ValidationError("WORKFLOW_NODE_CONFIG_INVALID",
                                  f"节点 {node.node_id} 缺少 toolName")
        raw_args = cfg.get("arguments")
        args: dict[str, Any] = raw_args if isinstance(raw_args, dict) else {}
        # 高风险工具：无审批票据时触发 interrupt（CONTRACT-007 §12.2/§12.3），
        # 只代表执行等待，不代表已批准；恢复必须由 Java 校验并消费一次性票据。
        risk = getattr(deps.tool_executor, "risk_of", lambda _n: None)(tool_name)
        if str(getattr(risk, "value", risk)) == "APPROVAL_REQUIRED":
            ticket = _ticket_from_context(context)
            if ticket is None:
                raise ApprovalInterrupt(
                    node_id=node.node_id,
                    tool_name=tool_name,
                    action=f"tool:{tool_name}:execute",
                    args_hash=_args_hash(args),
                    arguments=dict(args),
                )
            outcome = await deps.tool_executor.execute(
                tool_name, principal, dict(args), execution_id=None, approval_ticket=ticket,
            )
            return {"tool": tool_name, "output": outcome.output, "status": outcome.status}
        outcome = await deps.tool_executor.execute(
            tool_name, principal, dict(args), execution_id=None,
        )
        return {"tool": tool_name, "output": outcome.output, "status": outcome.status}

    return execute


def _ticket_from_context(context: dict[str, Any]) -> Any:
    """从恢复上下文读取一次性审批票据（ApprovalTicket 或 dict）。"""
    from ai_platform.modules.tool.approval import ApprovalTicket
    from ai_platform.modules.workflow.engine import APPROVAL_TICKET_CONTEXT_KEY

    raw = context.get(APPROVAL_TICKET_CONTEXT_KEY)
    if isinstance(raw, ApprovalTicket):
        return raw
    if isinstance(raw, dict):
        try:
            expiry = raw["expiry"]
            if isinstance(expiry, str):
                from datetime import UTC, datetime

                expiry = datetime.fromisoformat(expiry.replace("Z", "+00:00"))
                if expiry.tzinfo is None:
                    expiry = expiry.replace(tzinfo=UTC)
            return ApprovalTicket(
                approval_id=str(raw["approval_id"]),
                tenant_id=int(raw["tenant_id"]),
                user_id=int(raw["user_id"]),
                tool_version_id=str(raw["tool_version_id"]),
                action=str(raw["action"]),
                args_hash=str(raw["args_hash"]),
                nonce=str(raw["nonce"]),
                expiry=expiry,
                signature=str(raw.get("signature") or ""),
            )
        except (KeyError, TypeError, ValueError):
            return None
    return None


def _args_hash(arguments: dict[str, Any]) -> str:
    """参数 hash（与 approval.args_hash 同一规范化）。"""
    import hashlib

    body = json.dumps(arguments, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
    return hashlib.sha256(body.encode("utf-8")).hexdigest()


async def _condition_executor(
    principal: TrustedPrincipal, node: WorkflowNode, context: dict[str, Any]
) -> Any:
    """CONDITION：按 cases 顺序求值（受控比较语法），否则 default。

    ⚠️ 表达式只支持 `var op literal`（CONTRACT-007 §3.2.5：不得 eval/任意表达式）；
    求值异常必须形成明确错误，不默认为 default（§5.3.5）。
    """
    del principal
    cfg = node.config if isinstance(node.config, dict) else {}
    cases = cfg.get("cases")
    if not isinstance(cases, list) or not cases:
        raise ValidationError("WORKFLOW_CONDITION_INVALID", f"节点 {node.node_id} 缺少 cases")
    default_branch = cfg.get("default")
    if not isinstance(default_branch, str) or not default_branch.strip():
        raise ValidationError("WORKFLOW_CONDITION_INVALID", f"节点 {node.node_id} 缺少 default")
    for case in cases:
        if not isinstance(case, dict):
            continue
        matched = _evaluate(case.get("expression"), context, node.node_id)
        if matched:
            return str(case.get("branch"))
    return default_branch


def _evaluate(expression: Any, context: dict[str, Any], node_id: str) -> bool:
    if not isinstance(expression, str) or not expression.strip():
        raise ValidationError("WORKFLOW_CONDITION_INVALID", f"节点 {node_id} 表达式为空")
    match = _CONDITION_RE.match(expression)
    if match is None:
        raise ValidationError("WORKFLOW_CONDITION_INVALID",
                              f"节点 {node_id} 表达式不受支持: {expression}")
    name, operator, literal = match.group(1), match.group(2), match.group(3)
    actual = _lookup(name, context)
    expected = _parse_literal(literal)
    return _compare(actual, operator, expected, node_id)


def _lookup(name: str, context: dict[str, Any]) -> Any:
    current: Any = context
    for part in name.split("."):
        if isinstance(current, dict) and part in current:
            current = current[part]
        else:
            return None
    return current


def _parse_literal(raw: str) -> Any:
    text = raw.strip()
    try:
        return json.loads(text)
    except json.JSONDecodeError:
        return text.strip("\"'")


def _compare(actual: Any, operator: str, expected: Any, node_id: str) -> bool:
    try:
        if operator == "==":
            return bool(actual == expected)
        if operator == "!=":
            return bool(actual != expected)
        if operator in ("<", "<=", ">", ">="):
            left, right = float(actual), float(expected)
            if operator == "<":
                return left < right
            if operator == "<=":
                return left <= right
            if operator == ">":
                return left > right
            return left >= right
    except (TypeError, ValueError) as exc:
        raise ValidationError("WORKFLOW_CONDITION_INVALID",
                              f"节点 {node_id} 比较失败（类型不匹配）") from exc
    raise ValidationError("WORKFLOW_CONDITION_INVALID", f"节点 {node_id} 操作符不受支持")


__all__ = [
    "NodeExecutionContext",
    "build_node_executors",
]