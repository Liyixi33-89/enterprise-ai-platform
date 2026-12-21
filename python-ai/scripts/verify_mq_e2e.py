"""RocketMQ 真实端到端校验（CONTRACT-001 §4.2；M2.1/M2.2 遗留修复）。

校验目标（真实 broker；缺 broker → 非 0 退出，由 verify.py 记为 BLOCKED/FAIL 前先 TCP 探活）：
1. 命令 topic（platform.ai.commands → 物理 platform_ai_commands）：
   RocketMqGrpcProducer 发布命令信封 → RocketMqGrpcConsumer 消费 → ACK → commandId/信封一致；
2. 事实 topic（engine.platform.events → 物理 engine_platform_events）：
   OutboxMqPublisher 发布 RunStatusChanged 事实 → RocketMqGrpcConsumer 消费 → ACK；

环境变量：
  RMQ_GRPC_ENDPOINT（默认 127.0.0.1:18082）
  RMQ_NAMESRV        （默认 127.0.0.1:9876，仅用于提示）
  RMQ_TOPIC_AUTO     （默认 1：若 topic 不存在则尝试通过 mqadmin 创建？不，保持只读校验）
"""
from __future__ import annotations

import json
import os
import sys
import uuid
from datetime import UTC, datetime

HERE = os.path.dirname(os.path.abspath(__file__))
PY_ROOT = os.path.dirname(HERE)
sys.path.insert(0, os.path.join(PY_ROOT, "src"))

ENDPOINT = os.environ.get("RMQ_GRPC_ENDPOINT", "127.0.0.1:18082")

from ai_platform.core.mq import TOPIC_COMMANDS, TOPIC_EVENTS
from ai_platform.infrastructure.mq.rocketmq_grpc import (
    RocketMqGrpcConsumer,
    RocketMqGrpcProducer,
)
from ai_platform.modules.execution.worker import OutboxMqPublisher


def _command_envelope(command_id: str) -> dict:
    return {
        "schemaVersion": "1.0",
        "eventId": command_id,
        "commandId": command_id,
        "producer": "java-platform",
        "type": "ExecuteRun",
        "tenantId": "10001",
        "runId": "20001",
        "manifestHash": "a" * 64,
        "occurredAt": datetime.now(UTC).isoformat(),
        "payload": {
            "commandId": command_id,
            "runId": "20001",
            "taskId": "30001",
            "agentVersionId": "5001",
            "manifestId": "40001",
            "manifestHash": "a" * 64,
            "delegationRef": "delegation-ref://run/20001",
            "deadlineAt": datetime.now(UTC).isoformat(),
            "schemaVersion": "1.0",
        },
    }


def _roundtrip(producer: RocketMqGrpcProducer, *, topic: str, group: str,
               body: dict, marker_key: str, marker: str) -> bool:
    consumer = RocketMqGrpcConsumer(
        ENDPOINT, topic=topic, group=group, batch_size=1, long_poll_seconds=0
    )
    try:
        payload = json.dumps(body, ensure_ascii=False).encode("utf-8")
        producer.publish(topic, payload)
        for _ in range(10):
            messages = consumer.poll(2.0)
            for message in messages:
                try:
                    decoded = json.loads(message.body.decode("utf-8"))
                except (UnicodeDecodeError, json.JSONDecodeError):
                    decoded = {}
                if decoded.get(marker_key) == marker:
                    consumer.ack([message])
                    return True
                # 非目标消息：也 ack（测试 topic 上无其他消费者）
                consumer.ack([message])
        return False
    finally:
        consumer.close()


def main() -> int:
    producer = RocketMqGrpcProducer(ENDPOINT)
    try:
        command_id = str(uuid.uuid4())
        command_ok = _roundtrip(
            producer,
            topic=TOPIC_COMMANDS,
            group="python_ai_engine_commands",
            body=_command_envelope(command_id),
            marker_key="commandId",
            marker=command_id,
        )
        print(f"[1/2] command topic 真实收发: {'OK' if command_ok else 'FAIL'} ({command_id})")

        fact_id = str(uuid.uuid4())
        fact = {
            "schemaVersion": "1.0",
            "eventId": fact_id,
            "producer": "python-ai-engine",
            "type": "RunStatusChanged",
            "tenantId": "10001",
            "runId": "20001",
            "aggregateType": "RUN",
            "aggregateId": "run:20001",
            "aggregateVersion": 1,
            "manifestHash": "a" * 64,
            "occurredAt": datetime.now(UTC).isoformat(),
            "payloadHash": "b" * 64,
            "payload": {"runId": "20001", "status": "SUCCEEDED", "eventSeq": 1},
        }
        # OutboxMqPublisher 走同一生产者包装（engine_outbox 事实发布路径）
        publisher = OutboxMqPublisher(producer)

        def _publish_all(payload_json: dict, tenant_id: int) -> None:
            publisher.publish(payload_json, tenant_id)

        consumer = RocketMqGrpcConsumer(
            ENDPOINT, topic=TOPIC_EVENTS, group="java_platform_runtime_events",
            batch_size=1, long_poll_seconds=0,
        )
        try:
            _publish_all(fact, 10001)
            fact_ok = False
            for _ in range(10):
                for message in consumer.poll(2.0):
                    try:
                        decoded = json.loads(message.body.decode("utf-8"))
                    except (UnicodeDecodeError, json.JSONDecodeError):
                        decoded = {}
                    if decoded.get("eventId") == fact_id:
                        fact_ok = True
                    consumer.ack([message])
                if fact_ok:
                    break
        finally:
            consumer.close()
        print(f"[2/2] fact topic 真实收发: {'OK' if fact_ok else 'FAIL'} ({fact_id})")

        if command_ok and fact_ok:
            print("PASS: RocketMQ 真实端到端（命令 + 事实 topic）")
            return 0
        print("FAIL: RocketMQ 真实端到端未通过")
        return 1
    finally:
        producer.close()


if __name__ == "__main__":
    sys.exit(main())