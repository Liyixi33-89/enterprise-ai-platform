"""RocketMQ 5.x gRPC 客户端适配（infrastructure 层；实现 core.mq 端口）。

协议要点（已实测，见 docs/03-Python-AI架构 或 e2e 脚本）：
- 端点：RocketMQ Proxy gRPC（如 127.0.0.1:18082）；
- metadata 必填：`x-mq-client-id`、`x-mq-language`（大写 PYTHON）、
  `x-mq-client-version`、`x-mq-protocol`；
- topic 名只允许 `[%|a-zA-Z0-9_-]`，逻辑 topic（点号）经 topic_names 物理化；
- 消费前必须打开 Telemetry 双向流并发送 `Settings(subscription=...)` 握手，
  否则 ReceiveMessage 返回 INTERNAL_SERVER_ERROR（settings is null）；
- 发送成功不代表处理成功；投递至少一次，重复由对端 Inbox 去重。

⚠️ 仅 infrastructure 可以 import grpc / proto（分层契约）。
"""

from __future__ import annotations

import queue
import threading
import uuid
from typing import Any

import grpc
from google.protobuf.timestamp_pb2 import Timestamp

from ai_platform.core.mq import ReceivedMessage
from ai_platform.infrastructure.mq.proto.apache.rocketmq.v2 import definition_pb2 as d
from ai_platform.infrastructure.mq.proto.apache.rocketmq.v2 import service_pb2 as s
from ai_platform.infrastructure.mq.proto.apache.rocketmq.v2 import service_pb2_grpc as sg
from ai_platform.infrastructure.mq.topic_names import to_physical


def _endpoints(endpoint: str) -> Any:
    host, _, port = endpoint.rpartition(":")
    return d.Endpoints(
        scheme=d.AddressScheme.IPv4,
        addresses=[d.Address(host=host or "127.0.0.1", port=int(port or 8081))],
    )


def _metadata(client_id: str) -> tuple[tuple[str, str], ...]:
    return (
        ("x-mq-client-id", client_id),
        ("x-mq-language", "PYTHON"),
        ("x-mq-client-version", "5.0.0"),
        ("x-mq-protocol", "v4"),
    )


class RocketMqGrpcProducer:
    """RocketMQ gRPC 生产者（实现 core.mq.MessageProducer）。"""

    def __init__(
        self, endpoint: str, *, client_id: str | None = None, timeout: float = 5.0
    ) -> None:
        self._endpoint = endpoint
        self._client_id = client_id or f"python-ai-engine-{uuid.uuid4().hex[:8]}"
        self._metadata = _metadata(self._client_id)
        self._endpoints = _endpoints(endpoint)
        self._timeout = timeout
        self._channel = grpc.insecure_channel(endpoint)
        self._stub = sg.MessagingServiceStub(self._channel)

    def publish(self, topic: str, body: bytes, *, partition_key: str | None = None) -> None:
        physical = to_physical(topic)
        resource = d.Resource(name=physical)
        route = self._stub.QueryRoute(
            s.QueryRouteRequest(topic=resource, endpoints=self._endpoints),
            metadata=self._metadata, timeout=self._timeout,
        )
        if route.status.code != d.Code.OK:
            raise RuntimeError(f"QueryRoute failed: {route.status.code} {route.status.message}")
        now = Timestamp()
        now.GetCurrentTime()
        props = d.SystemProperties(
            message_id=str(uuid.uuid4()),
            born_timestamp=now,
            born_host="127.0.0.1",
            body_encoding=d.Encoding.IDENTITY,
        )
        if partition_key:
            props.keys.append(str(partition_key)[:128])
        message = d.Message(
            topic=resource,
            system_properties=props,
            body=body,
        )
        resp = self._stub.SendMessage(
            s.SendMessageRequest(messages=[message]), metadata=self._metadata, timeout=self._timeout
        )
        if resp.status.code != d.Code.OK:
            raise RuntimeError(f"SendMessage failed: {resp.status.code} {resp.status.message}")

    def close(self) -> None:
        self._channel.close()


class RocketMqGrpcConsumer:
    """RocketMQ gRPC 消费者（实现 core.mq.MessageConsumer；Telemetry 握手 + long-poll）。

    简化点：每个主题读取 QueryRoute 返回的首个队列；消费位点由服务端按 group 维护。
    """

    def __init__(
        self,
        endpoint: str,
        *,
        topic: str,
        group: str,
        client_id: str | None = None,
        batch_size: int = 1,
        invisible_seconds: int = 30,
        long_poll_seconds: int = 0,
        timeout: float = 10.0,
    ) -> None:
        self._endpoint = endpoint
        self._topic_logical = topic
        self._topic_physical = to_physical(topic)
        self._group = group
        self._client_id = client_id or f"python-ai-engine-{uuid.uuid4().hex[:8]}"
        self._metadata = _metadata(self._client_id)
        self._endpoints = _endpoints(endpoint)
        self._batch_size = batch_size
        self._invisible = invisible_seconds
        self._long_poll = long_poll_seconds
        self._timeout = timeout
        self._channel = grpc.insecure_channel(endpoint)
        self._stub = sg.MessagingServiceStub(self._channel)
        self._route = self._query_route()
        self._queues = list(self._route)
        self._cursor = 0
        self._telemetry_queue: queue.Queue[s.TelemetryCommand | None] = queue.Queue()
        self._start_telemetry()

    def _query_route(self) -> list[Any]:
        topic = d.Resource(name=self._topic_physical)
        resp = self._stub.QueryRoute(
            s.QueryRouteRequest(topic=topic, endpoints=self._endpoints),
            metadata=self._metadata, timeout=self._timeout,
        )
        if resp.status.code != d.Code.OK:
            raise RuntimeError(f"QueryRoute failed: {resp.status.code} {resp.status.message}")
        return list(resp.message_queues)

    def _start_telemetry(self) -> None:
        topic = d.Resource(name=self._topic_physical)
        group = d.Resource(name=self._group)
        settings = d.Settings(
            client_type=d.ClientType.PUSH_CONSUMER,
            access_point=self._endpoints,
            subscription=d.Subscription(
                group=group,
                subscriptions=[d.SubscriptionEntry(
                    topic=topic,
                    expression=d.FilterExpression(type=d.FilterType.TAG, expression="*"),
                )],
                receive_batch_size=self._batch_size,
                long_polling_timeout={"seconds": self._long_poll},
            ),
        )
        self._telemetry_queue.put(s.TelemetryCommand(settings=settings))

        def stream_iter():
            while True:
                item = self._telemetry_queue.get()
                if item is None:
                    return
                yield item

        self._telemetry = self._stub.Telemetry(stream_iter(), metadata=self._metadata)

        def drain_server():
            try:
                for _ in self._telemetry:
                    pass
            except grpc.RpcError:
                pass

        threading.Thread(target=drain_server, daemon=True).start()

    def poll(self, timeout_seconds: float = 1.0) -> list[ReceivedMessage]:
        if not self._queues:
            return []
        message_queue = self._queues[self._cursor % len(self._queues)]
        self._cursor += 1
        request = s.ReceiveMessageRequest(
            group=d.Resource(name=self._group),
            message_queue=message_queue,
            filter_expression=d.FilterExpression(type=d.FilterType.TAG, expression="*"),
            batch_size=self._batch_size,
            invisible_duration={"seconds": self._invisible},
        )
        messages: list[ReceivedMessage] = []
        try:
            call = self._stub.ReceiveMessage(
                request,
                metadata=self._metadata,
                timeout=max(timeout_seconds, 2.0) + self._long_poll + 3.0,
            )
            for resp in call:
                if resp.HasField("message"):
                    msg = resp.message
                    messages.append(ReceivedMessage(
                        message_id=msg.system_properties.message_id,
                        receipt_handle=msg.system_properties.receipt_handle,
                        body=bytes(msg.body),
                    ))
                elif resp.HasField("status") and resp.status.code != d.Code.OK:
                    # 40000 + deadline：当前无消息且代理侧长轮询截止（正常空轮询，不视为失败）
                    message = resp.status.message or ""
                    if resp.status.code == d.Code.BAD_REQUEST and "deadline" in message.lower():
                        return messages
                    raise RuntimeError(
                        f"ReceiveMessage status: {resp.status.code} {resp.status.message}"
                    )
                if len(messages) >= self._batch_size:
                    break
        except grpc.RpcError as exc:
            raise RuntimeError(f"ReceiveMessage rpc failed: {exc.code()}") from exc
        return messages

    def ack(self, messages: list[ReceivedMessage]) -> None:
        if not messages:
            return
        entries = [s.AckMessageEntry(message_id=m.message_id, receipt_handle=m.receipt_handle)
                   for m in messages]
        resp = self._stub.AckMessage(
            s.AckMessageRequest(
                group=d.Resource(name=self._group),
                topic=d.Resource(name=self._topic_physical),
                entries=entries,
            ),
            metadata=self._metadata, timeout=self._timeout,
        )
        if resp.status.code != d.Code.OK:
            raise RuntimeError(f"AckMessage failed: {resp.status.code} {resp.status.message}")

    def close(self) -> None:
        self._telemetry_queue.put(None)
        self._channel.close()


__all__ = ["RocketMqGrpcConsumer", "RocketMqGrpcProducer"]