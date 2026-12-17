# 故意违规反例 DV-007：业务模块直接 import Provider SDK（AI-RULE-PY-004 / PY-005）
import openai  # noqa: F401


class AgentRuntime:  # noqa: D101
    pass