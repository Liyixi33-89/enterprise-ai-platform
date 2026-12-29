"""Python Worker 装配与循环（独立进程入口；Workflow与异步任务设计 §4；M2.1/M2.2）。

职责（与 API 进程共用同一执行模块）：
1. 消费命令（RocketMQ `platform.ai.commands` → 物理 `platform_ai_commands`）：
   `ExecutionCommandConsumer.consume_once` → `ExecutionCommandService.handle`（commandId 去重）；
2. 扫描可执行 execution（ACCEPTED/QUEUED/CANCEL_REQUESTED）并执行：`ExecutionDriver.drain`
   → `ExecutionRunner`（claim 租约 / fencing / checkpoint / 事件 / outbox）；
3. 发布引擎事实：`OutboxRelay` + `OutboxMqPublisher`（→ 物理 `engine_platform_events`）
   或受控 HTTP 补报（`OutboxHttpTransport`）；
4. 租约过期扫描：`ExecutionWorker.release_expired`（不永久等待新消息）。

启动：`python -m ai_platform.apps_worker`（环境变量 `AI_*`）。
⚠️ 本文件只做装配与循环，不承载业务规则（业务在 modules）。
"""

from __future__ import annotations

import logging
import time
from typing import Any

from ai_platform.core.config import Settings, get_settings
from ai_platform.infrastructure.db.execution_repository import build_execution_repository
from ai_platform.infrastructure.db.outbox_repository import build_outbox_store
from ai_platform.infrastructure.db.session import create_db_engine
from ai_platform.infrastructure.db.tool_execution_repository import build_tool_execution_ledger
from ai_platform.infrastructure.http.outbox_transport import OutboxHttpTransport
from ai_platform.infrastructure.mq.rocketmq_grpc import (
    RocketMqGrpcConsumer,
    RocketMqGrpcProducer,
)
from ai_platform.modules.execution.driver import ExecutionDriver
from ai_platform.modules.execution.outbox_relay import OutboxRelay
from ai_platform.modules.execution.runner import ExecutionRunner
from ai_platform.modules.execution.service import (
    ExecutionCommandService,
    ExecutionWorker,
)
from ai_platform.modules.execution.worker import (
    ExecutionCommandConsumer,
    OutboxMqPublisher,
)
from ai_platform.modules.tool.execution import ToolExecutionGateway

log = logging.getLogger(__name__)


def build_worker(settings: Settings, agent_runtime: Any = None) -> dict[str, Any]:
    """装配 worker 组件（agent_runtime 由调用方注入：需要 ModelGateway 配置）。"""
    engine = create_db_engine(settings)
    repo = build_execution_repository(engine)
    command_service = ExecutionCommandService(repo)
    worker = ExecutionWorker(repo, worker_id="python-worker-1")
    ledger = build_tool_execution_ledger(engine)
    if agent_runtime is not None and getattr(agent_runtime, "_tool_executor", None) is None:
        # 给注入的 AgentRuntime 补上副作用台账网关（M5.2；未注入时保持原直调）
        agent_runtime._tool_executor = ToolExecutionGateway(agent_runtime._tools, ledger)
    runner = ExecutionRunner(worker, agent_runtime=agent_runtime)
    driver = ExecutionDriver(worker, runner)
    outbox_store = build_outbox_store(engine)

    transport: Any = None
    producer: RocketMqGrpcProducer | None = None
    consumer: RocketMqGrpcConsumer | None = None
    if settings.mq_endpoint:
        producer = RocketMqGrpcProducer(settings.mq_endpoint)
        transport = OutboxMqPublisher(producer)
        consumer = RocketMqGrpcConsumer(
            settings.mq_endpoint,
            topic="platform.ai.commands",
            group="python_ai_engine_commands",
        )
    elif settings.service_identity_secret:
        transport = OutboxHttpTransport(settings)

    relay = OutboxRelay(outbox_store, transport) if transport is not None else None
    command_consumer = (
        ExecutionCommandConsumer(command_service, driver) if consumer is not None else None
    )
    return {
        "engine": engine,
        "repo": repo,
        "command_service": command_service,
        "worker": worker,
        "driver": driver,
        "relay": relay,
        "consumer": consumer,
        "command_consumer": command_consumer,
        "producer": producer,
    }


def run_loop(settings: Settings, max_iterations: int | None = None,
             idle_sleep_seconds: float = 0.5) -> None:
    """Worker 主循环（轮询命令 + 执行 + 发布事实）；max_iterations 供测试/脚本使用。"""
    comp = build_worker(settings)
    consumer = comp["consumer"]
    command_consumer = comp["command_consumer"]
    driver = comp["driver"]
    relay = comp["relay"]
    iterations = 0
    try:
        while max_iterations is None or iterations < max_iterations:
            iterations += 1
            processed = 0
            if consumer is not None and command_consumer is not None:
                try:
                    report = command_consumer.consume_once(consumer, timeout_seconds=0.5)
                    processed += report.acked
                except Exception as exc:
                    log.warning("mq command consume failed: %s", exc)
                    time.sleep(idle_sleep_seconds)
            try:
                drain = driver.drain(limit=10)
                processed += drain.claimed
            except Exception as exc:
                log.warning("execution drain failed: %s", exc)
            if relay is not None:
                try:
                    relay_report = relay.run_once()
                    processed += relay_report.published
                except Exception as exc:
                    log.warning("outbox relay failed: %s", exc)
            if processed == 0 and max_iterations is None:
                time.sleep(idle_sleep_seconds)
    finally:
        if comp["consumer"] is not None:
            comp["consumer"].close()
        if comp["producer"] is not None:
            comp["producer"].close()
        comp["engine"].dispose()


if __name__ == "__main__":
    run_loop(get_settings())