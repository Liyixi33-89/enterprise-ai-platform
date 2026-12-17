# 故意违规反例 AV-007：modules 反向依赖 infrastructure（AI-RULE-PY-001 / PY-003）
from ai_platform.infrastructure.db.session import session_factory  # noqa: F401


class RagEngine:  # noqa: D101
    pass