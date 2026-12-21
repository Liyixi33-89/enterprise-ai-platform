package com.example.platform.integration.application.event;

import com.example.platform.common.inbox.InboxPort;
import com.example.platform.common.inbox.InboxPort.InboxInsertion;
import com.example.platform.common.inbox.InboxPort.InboxRecord;
import com.example.platform.common.inbox.InboxPort.PendingInbox;
import com.example.platform.task.application.runtime.RuntimeEventService;
import com.example.platform.task.domain.runtime.ProcessOutcome;
import com.example.platform.task.domain.runtime.RuntimeEventEnvelope;
import com.example.platform.task.domain.runtime.RuntimeEventProcessor;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RuntimeEventMqHandler 单测（MQ 消费入口的信封校验/分发/错误处理）。
 */
class RuntimeEventMqHandlerTest {

    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-21T04:00:00Z"), ZoneOffset.UTC);
    private static final String HASH = "a".repeat(64);

    private static final class FakeInbox implements InboxPort {
        final Map<UUID, InboxRecord> rows = new LinkedHashMap<>();

        @Override
        public boolean registerOnce(InboxInsertion i) {
            if (rows.containsKey(i.messageId())) {
                return false;
            }
            rows.put(i.messageId(), new InboxRecord(i.messageId(), i.tenantId(), i.messageType(),
                    i.schemaVersion(), i.producer(), i.payloadHash(), "RECEIVED", 0));
            return true;
        }

        @Override
        public Optional<InboxRecord> findByMessageId(long tenantId, UUID messageId) {
            return Optional.ofNullable(rows.get(messageId));
        }

        @Override
        public void updateStatus(long tenantId, UUID messageId, String status, String errorCode,
                                 String errorMessage) {
            InboxRecord r = rows.get(messageId);
            rows.put(messageId, new InboxRecord(r.messageId(), r.tenantId(), r.messageType(),
                    r.schemaVersion(), r.producer(), r.payloadHash(), status, r.retryCount()));
        }

        @Override
        public List<PendingInbox> listPending(int limit) {
            return List.of();
        }
    }

    private static final class RecordingProcessor implements RuntimeEventProcessor {
        final List<RuntimeEventEnvelope> seen = new ArrayList<>();
        ProcessOutcome outcome = ProcessOutcome.PROCESSED;

        @Override public boolean supports(String eventType) { return "RunStatusChanged".equals(eventType); }

        @Override
        public ProcessOutcome process(RuntimeEventEnvelope event) {
            seen.add(event);
            return outcome;
        }
    }

    private static String envelope(String eventId, String tenantId, String type, String payloadJson) {
        return "{\"schemaVersion\":\"1.0\",\"eventId\":\"" + eventId + "\",\"producer\":\"python-ai-engine\","
                + "\"type\":\"" + type + "\",\"tenantId\":\"" + tenantId
                + "\",\"aggregateVersion\":1,\"occurredAt\":\"2026-12-21T04:00:00Z\","
                + "\"payloadHash\":\"" + HASH + "\",\"payload\":" + payloadJson + "}";
    }

    @Test
    void 合法信封幂等登记并分发到处理器() {
        FakeInbox inbox = new FakeInbox();
        RecordingProcessor processor = new RecordingProcessor();
        RuntimeEventMqHandler handler = new RuntimeEventMqHandler(
                new RuntimeEventService(inbox, List.of(processor), CLOCK));
        String eventId = UUID.randomUUID().toString();
        String body = envelope(eventId, "10001", "RunStatusChanged", "{\"runId\":\"20001\"}");

        assertEquals(RuntimeEventMqHandler.ConsumeResult.ACK, handler.handle(body));
        assertEquals(1, processor.seen.size());
        assertEquals(10001L, processor.seen.get(0).tenantId());
        assertEquals("PROCESSED", inbox.rows.get(UUID.fromString(eventId)).status());

        // 同 eventId 同内容重复投递 → 幂等跳过，不再分发
        assertEquals(RuntimeEventMqHandler.ConsumeResult.ACK, handler.handle(body));
        assertEquals(1, processor.seen.size(), "重复投递不得重复分发");
    }

    @Test
    void 信封缺字段或ID非法直接ACK不重投() {
        FakeInbox inbox = new FakeInbox();
        RecordingProcessor processor = new RecordingProcessor();
        RuntimeEventMqHandler handler = new RuntimeEventMqHandler(
                new RuntimeEventService(inbox, List.of(processor), CLOCK));

        // 非 JSON
        assertEquals(RuntimeEventMqHandler.ConsumeResult.ACK, handler.handle("not-json"));
        // 缺 payloadHash
        String missingHash = envelope(UUID.randomUUID().toString(), "10001", "RunStatusChanged", "{}")
                .replace("\"payloadHash\":\"" + HASH + "\",", "");
        assertEquals(RuntimeEventMqHandler.ConsumeResult.ACK, handler.handle(missingHash));
        // eventId 非 UUID
        String badId = envelope("not-a-uuid", "10001", "RunStatusChanged", "{}");
        assertEquals(RuntimeEventMqHandler.ConsumeResult.ACK, handler.handle(badId));
        // 未知事件类型 → 由 RuntimeEventService 保存为 DEAD（不静默丢弃）
        String unknownType = envelope(UUID.randomUUID().toString(), "10001", "UnknownEvent", "{}");
        assertEquals(RuntimeEventMqHandler.ConsumeResult.ACK, handler.handle(unknownType));
        assertTrue(inbox.rows.values().stream().anyMatch(r -> "DEAD".equals(r.status())));
        assertEquals(0, processor.seen.size());
    }

    @Test
    void 处理器返回RETRY_WAIT时状态保留可重投() {
        FakeInbox inbox = new FakeInbox();
        RecordingProcessor processor = new RecordingProcessor();
        processor.outcome = ProcessOutcome.RETRY_WAIT;
        RuntimeEventMqHandler handler = new RuntimeEventMqHandler(
                new RuntimeEventService(inbox, List.of(processor), CLOCK));
        String eventId = UUID.randomUUID().toString();
        assertEquals(RuntimeEventMqHandler.ConsumeResult.ACK,
                handler.handle(envelope(eventId, "10001", "RunStatusChanged", "{}")));
        assertEquals("RETRY_WAIT", inbox.rows.get(UUID.fromString(eventId)).status());
    }
}