"""跨服务事实对账（CONTRACT-008 §18；API契约 §3 `/internal/v1/reconciliation`）。

对账只读本端权威事实（engine_execution / engine_event），供 Java 补齐缺失事件与重建投影；
不允许 Java 直连 Python 数据库，也不允许对账伪造缺失的执行事实。

端口：{@code ReconciliationFactReader}（SQLAlchemy 实现在 infrastructure 层，由 apps 装配）。
"""

from ai_platform.modules.reconciliation.service import (
    MAX_EVENTS_DEFAULT,
    MAX_EVENTS_LIMIT,
    ReconciliationService,
)

__all__ = [
    "MAX_EVENTS_DEFAULT",
    "MAX_EVENTS_LIMIT",
    "ReconciliationService",
]