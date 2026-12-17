# 故意违规反例 AV-006：Agent 与 Workflow 双向依赖（AI-RULE-ARCH-013）
from ai_platform.modules.workflow.engine import WorkflowEngine  # noqa: F401


class AgentRuntime:  # noqa: D101
    pass