"""执行命令与 Worker 租约（CONTRACT-008 §3.5/§11；M2.1）。

- 命令入口（HTTP 内部 API 与 MQ 消费共用同一 commandId 去重语义）：
  ExecuteRun / CancelRun / ResumeRun；
- Worker 租约：claim（fencing_token 单调递增）/ renew / 带 fencing 提交 / 租约过期扫描；
- 终态唯一：已终态 execution 不再被改写；UNKNOWN 不折叠 FAILED。

端口：{@code ExecutionRepository}（SQLAlchemy 实现在 infrastructure 层，由 apps 装配）。
"""

from ai_platform.modules.execution.service import (
    COMMAND_TYPES,
    DEFAULT_LEASE_SECONDS,
    TERMINAL_STATUSES,
    CommandResult,
    ExecutionCommandService,
    ExecutionWorker,
)

__all__ = [
    "COMMAND_TYPES",
    "DEFAULT_LEASE_SECONDS",
    "TERMINAL_STATUSES",
    "CommandResult",
    "ExecutionCommandService",
    "ExecutionWorker",
]