"""Workflow 引擎：确定性流程编排（与 Agent 的动态决策区分）。

P0 支持 START / LLM / RAG / TOOL / CONDITION / END 六类节点；
执行状态持久化于内存实现，接口与后续数据库实现保持一致。

约束：
- 图必须无环、恰好单入口；发布前校验。
- 节点失败即中止并保留已完成节点结果；不支持静默重试有副作用节点。
- 条件分支显式声明，不做隐式求值。
"""

from __future__ import annotations

from collections.abc import Awaitable, Callable
from dataclasses import dataclass, field
from enum import StrEnum
from typing import Any

from ai_platform.core.errors import ValidationError
from ai_platform.core.execution import ExecutionAborted, ExecutionHooks
from ai_platform.core.identity import TrustedPrincipal


class NodeKind(StrEnum):
    START = "START"
    LLM = "LLM"
    RAG = "RAG"
    TOOL = "TOOL"
    CONDITION = "CONDITION"
    END = "END"


class NodeStatus(StrEnum):
    PENDING = "PENDING"
    RUNNING = "RUNNING"
    SUCCEEDED = "SUCCEEDED"
    FAILED = "FAILED"
    SKIPPED = "SKIPPED"
    UNKNOWN = "UNKNOWN"
    CANCELED = "CANCELED"
    # interrupt/resume（CONTRACT-007 §12.3）：暂停等待 Java 真实审批，不代表已批准
    WAITING_APPROVAL = "WAITING_APPROVAL"


class ApprovalInterrupt(Exception):
    """节点需要审批时触发的工作流中断（CONTRACT-007 §12.3）。

    ⚠️ 只代表「执行等待」：不代表已批准、不代表权限通过，恢复前必须由 Java 校验并
    消费一次性审批票据。
    """

    def __init__(
        self,
        *,
        node_id: str,
        tool_name: str,
        action: str,
        args_hash: str,
        arguments: dict[str, Any],
    ) -> None:
        super().__init__(f"APPROVAL_REQUIRED: node={node_id} tool={tool_name}")
        self.node_id = node_id
        self.tool_name = tool_name
        self.action = action
        self.args_hash = args_hash
        self.arguments = arguments


@dataclass(frozen=True, slots=True)
class WorkflowNode:
    node_id: str
    kind: NodeKind
    config: dict[str, Any] = field(default_factory=dict)


@dataclass(frozen=True, slots=True)
class WorkflowEdge:
    source: str
    target: str
    branch: str | None = None


@dataclass(frozen=True, slots=True)
class WorkflowDefinition:
    nodes: tuple[WorkflowNode, ...]
    edges: tuple[WorkflowEdge, ...]

    def start(self) -> WorkflowNode:
        starts = [n for n in self.nodes if n.kind is NodeKind.START]
        if len(starts) != 1:
            raise ValidationError("WORKFLOW_START_INVALID", "工作流必须恰好有一个 START 节点")
        return starts[0]

    def node(self, node_id: str) -> WorkflowNode:
        for node in self.nodes:
            if node.node_id == node_id:
                return node
        raise ValidationError("WORKFLOW_NODE_MISSING", f"节点 {node_id} 不存在")

    def outgoing(self, node_id: str, branch: str | None = None) -> list[WorkflowEdge]:
        edges = [e for e in self.edges if e.source == node_id]
        if branch is not None:
            return [e for e in edges if e.branch == branch]
        return edges


def validate(definition: WorkflowDefinition) -> None:
    ids = [node.node_id for node in definition.nodes]
    if len(set(ids)) != len(ids):
        raise ValidationError("WORKFLOW_DUPLICATE_NODE", "节点 ID 重复")
    definition.start()
    if not any(node.kind is NodeKind.END for node in definition.nodes):
        raise ValidationError("WORKFLOW_END_MISSING", "至少需要一个 END 节点")
    for edge in definition.edges:
        if edge.source not in ids or edge.target not in ids:
            raise ValidationError("WORKFLOW_EDGE_INVALID", "连线引用了不存在的节点")
    if _has_cycle(definition):
        raise ValidationError("WORKFLOW_CYCLE", "P0 不支持循环")


def _has_cycle(definition: WorkflowDefinition) -> bool:
    adjacency: dict[str, list[str]] = {}
    for edge in definition.edges:
        adjacency.setdefault(edge.source, []).append(edge.target)
    visiting: set[str] = set()
    visited: set[str] = set()

    def walk(node_id: str) -> bool:
        if node_id in visiting:
            return True
        if node_id in visited:
            return False
        visiting.add(node_id)
        for nxt in adjacency.get(node_id, []):
            if walk(nxt):
                return True
        visiting.remove(node_id)
        visited.add(node_id)
        return False

    return any(walk(node_id) for node_id in adjacency)


NodeExecutor = Callable[[TrustedPrincipal, WorkflowNode, dict[str, Any]], Awaitable[Any]]


@dataclass(slots=True)
class NodeExecution:
    node_id: str
    status: NodeStatus
    output: Any = None
    error: str | None = None


@dataclass(slots=True)
class WorkflowInstance:
    instance_id: str
    status: NodeStatus = NodeStatus.PENDING
    nodes: list[NodeExecution] = field(default_factory=list)
    output: Any = None
    # interrupt/resume（CONTRACT-007 §12.3）：等待审批时记录待恢复位置与待审批动作
    waiting: dict[str, Any] | None = None


# 审批票据在节点上下文中的键（恢复时由 runner 注入，TOOL 执行器读取）
APPROVAL_TICKET_CONTEXT_KEY = "__approvalTicket"


class WorkflowEngine:
    def __init__(self, executors: dict[NodeKind, NodeExecutor]) -> None:
        self._executors = executors

    async def run(
        self,
        principal: TrustedPrincipal,
        instance_id: str,
        definition: WorkflowDefinition,
        inputs: dict[str, Any],
        *,
        hooks: ExecutionHooks | None = None,
        resume: dict[str, Any] | None = None,
    ) -> WorkflowInstance:
        """执行工作流。

        ``resume``（来自持久 checkpoint，CONTRACT-007 §11.6）：
        - ``completed``：已成功节点 ID 列表（**复用其结果，不重新执行**）；
        - ``outputs``：已完成节点输出（JSON 安全字典）；
        - ``nextNode``：下一步节点 ID（已提交的分支选择不再重算）。
        """
        validate(definition)
        instance = WorkflowInstance(instance_id=instance_id, status=NodeStatus.RUNNING)
        context: dict[str, Any] = dict(inputs)
        completed_prior: list[str] = []
        if resume is not None:
            completed_prior = [str(n) for n in (resume.get("completed") or [])]
            outputs = resume.get("outputs") or {}
            if isinstance(outputs, dict):
                for node_id, value in outputs.items():
                    context[str(node_id)] = value
                    instance.nodes.append(NodeExecution(
                        node_id=str(node_id), status=NodeStatus.SUCCEEDED, output=value))
            # interrupt/resume（CONTRACT-007 §12.4）：恢复时由 Java 侧审批通过后
            # 通过 ResumeRun 下发一次性审批票据，注入本次执行上下文供 TOOL 节点消费。
            ticket = resume.get("approvalTicket")
            if isinstance(ticket, dict) and ticket:
                context[APPROVAL_TICKET_CONTEXT_KEY] = ticket
            next_node = resume.get("nextNode")
            if isinstance(next_node, str) and next_node:
                current = definition.node(next_node)
            else:
                current = definition.start()
        else:
            current = definition.start()

        while True:
            # 安全停止点：节点开始前允许被取消/租约丢失中止（不重跑已完成节点）
            if hooks is not None and hooks.should_stop():
                instance.status = NodeStatus.CANCELED
                raise ExecutionAborted("CANCEL_REQUESTED")
            execution = NodeExecution(node_id=current.node_id, status=NodeStatus.RUNNING)
            instance.nodes.append(execution)
            if current.kind is NodeKind.END:
                execution.status = NodeStatus.SUCCEEDED
                instance.status = NodeStatus.SUCCEEDED
                instance.output = context
                return instance

            # 恢复：已完成节点（checkpoint 中记录）直接复用输出，不重新执行（尤其不重跑 TOOL）
            if current.node_id in completed_prior:
                execution.status = NodeStatus.SUCCEEDED
                branch = None
                if current.kind is NodeKind.CONDITION and current.node_id in context:
                    branch = str(context[current.node_id])
                edges = (
                    definition.outgoing(current.node_id, branch) if branch
                    else definition.outgoing(current.node_id)
                )
                if not edges:
                    execution.status = NodeStatus.FAILED
                    execution.error = "没有后继节点"
                    instance.status = NodeStatus.FAILED
                    return instance
                current = definition.node(edges[0].target)
                continue

            executor = self._executors.get(current.kind)
            if executor is None:
                execution.status = NodeStatus.FAILED
                execution.error = f"未注册节点类型 {current.kind.value}"
                instance.status = NodeStatus.FAILED
                return instance

            try:
                result = await executor(principal, current, context)
            except ApprovalInterrupt as interrupt:
                # interrupt/resume（CONTRACT-007 §12.3）：只代表执行等待，不代表已批准；
                # 保存待恢复位置 + 待审批动作，由 Java 审批决定后通过 ResumeRun 继续。
                execution.status = NodeStatus.WAITING_APPROVAL
                execution.error = "APPROVAL_REQUIRED"
                instance.status = NodeStatus.WAITING_APPROVAL
                instance.waiting = {
                    "nodeId": current.node_id,
                    "toolName": interrupt.tool_name,
                    "action": interrupt.action,
                    "argsHash": interrupt.args_hash,
                    "arguments": _json_safe(interrupt.arguments),
                    "approvalId": None,
                    "status": "WAITING_APPROVAL",
                }
                if hooks is not None:
                    completed = [n.node_id for n in instance.nodes
                                 if n.status is NodeStatus.SUCCEEDED]
                    outputs = {nid: _json_safe(context.get(nid)) for nid in completed}
                    ok = await hooks.on_progress(
                        "ExecutionWaitingApproval",
                        {"status": "WAITING", "nodeId": current.node_id,
                         "waitingReason": "APPROVAL", **instance.waiting},
                        checkpoint={
                            "completed": completed,
                            "nextNode": current.node_id,
                            "outputs": outputs,
                            "waitingApproval": instance.waiting,
                        },
                        next_action=current.node_id,
                    )
                    if not ok:
                        instance.status = NodeStatus.CANCELED
                        raise ExecutionAborted("LEASE_LOST") from None
                return instance
            except Exception as exc:
                # 有副作用节点（TOOL）超时/连接中断 → 结果不确定（UNKNOWN），不折叠失败、不自动重放
                if current.kind is NodeKind.TOOL and isinstance(
                    exc, (TimeoutError, ConnectionError, OSError)
                ):
                    execution.status = NodeStatus.UNKNOWN
                    execution.error = f"TOOL_RESULT_UNKNOWN: {type(exc).__name__}"
                    instance.status = NodeStatus.UNKNOWN
                    return instance
                execution.status = NodeStatus.FAILED
                execution.error = str(exc)
                instance.status = NodeStatus.FAILED
                return instance

            execution.status = NodeStatus.SUCCEEDED
            execution.output = result
            branch = None
            if current.kind is NodeKind.CONDITION:
                branch = str(result)
            context[current.node_id] = result
            # 一次性票据在消费它的 TOOL 节点成功后移除（不得被下游节点复用）
            if current.kind is NodeKind.TOOL:
                context.pop(APPROVAL_TICKET_CONTEXT_KEY, None)

            edges = definition.outgoing(current.node_id, branch) if branch else definition.outgoing(
                current.node_id
            )
            if not edges:
                execution.status = NodeStatus.FAILED
                execution.error = "没有后继节点"
                instance.status = NodeStatus.FAILED
                return instance
            if len(edges) > 1 and current.kind is not NodeKind.CONDITION:
                execution.status = NodeStatus.FAILED
                execution.error = "非条件节点不能有多个后继"
                instance.status = NodeStatus.FAILED
                return instance
            target = definition.node(edges[0].target)
            if hooks is not None:
                completed = [n.node_id for n in instance.nodes if n.status is NodeStatus.SUCCEEDED]
                # checkpoint 含已完成节点输出（JSON 安全）：resume 时复用，不重跑副作用
                outputs = {nid: _json_safe(context.get(nid)) for nid in completed}
                ok = await hooks.on_progress(
                    "ExecutionProgressed",
                    {"status": "RUNNING", "nodeId": current.node_id, "completed": completed},
                    checkpoint={"completed": completed, "nextNode": target.node_id,
                                "outputs": outputs},
                    next_action=target.node_id,
                )
                if not ok:
                    instance.status = NodeStatus.CANCELED
                    raise ExecutionAborted("LEASE_LOST")
            current = target

def _json_safe(value: Any) -> Any:
    """把节点输出收敛为 JSON 安全结构（checkpoint 只能存可序列化数据，不存密钥/对象）。

    ⚠️ 审批票据（APPROVAL_TICKET_CONTEXT_KEY）不进入 checkpoint（一次性凭据不得落盘）。
    """
    if value is None or isinstance(value, (str, int, float, bool)):
        return value
    if isinstance(value, dict):
        return {
            str(k): _json_safe(v)
            for k, v in value.items()
            if str(k) != APPROVAL_TICKET_CONTEXT_KEY
        }
    if isinstance(value, (list, tuple)):
        return [_json_safe(v) for v in value]
    return str(value)


__all__ = [
    "APPROVAL_TICKET_CONTEXT_KEY",
    "ApprovalInterrupt",
    "NodeExecution",
    "NodeExecutor",
    "NodeKind",
    "NodeStatus",
    "WorkflowDefinition",
    "WorkflowEdge",
    "WorkflowEngine",
    "WorkflowInstance",
    "WorkflowNode",
    "validate",
]
