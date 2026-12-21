package com.example.platform.task.application.runtime;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.runtime.ProcessOutcome;
import com.example.platform.task.domain.runtime.RuntimeEventEnvelope;
import com.example.platform.task.domain.runtime.RuntimeEventProcessor;
import com.example.platform.task.domain.runtime.RuntimeEventRepository;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RuntimeEventService 单元测试（internal-v1.yaml /runtime-events；M1.3 消费状态与分发）。
 */
class RuntimeEventServiceTest {

    private static final long TENANT = 100001L;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T09:00:00Z"), ZoneOffset.UTC);

    /** 内存 Inbox（按 tenant+messageId 存）。 */
    private static final class FakeRepo implements RuntimeEventRepository {
        final Map<UUID, InboxRecord> rows = new LinkedHashMap<>();
        final List<UUID> updates = new ArrayList<>();

        @Override
        public boolean registerOnce(RuntimeEventInsertion i) {
            if (rows.containsKey(i.messageId())) {
                return false;
            }
            rows.put(i.messageId(), new InboxRecord(i.messageId(), i.tenantId(), i.messageType(),
                    i.schemaVersion(), i.producer(), i.payloadHash(), "RECEIVED", 0));
            return true;
        }

        @Override
        public boolean exists(long tenantId, UUID messageId) {
            return rows.containsKey(messageId);
        }

        @Override
        public Optional<InboxRecord> findByMessageId(long tenantId, UUID messageId) {
            return Optional.ofNullable(rows.get(messageId));
        }

        @Override
        public void updateStatus(long tenantId, UUID messageId, String status, String errorCode,
                                 String errorMessage) {
            updates.add(messageId);
            InboxRecord r = rows.get(messageId);
            rows.put(messageId, new InboxRecord(r.messageId(), r.tenantId(), r.messageType(),
                    r.schemaVersion(), r.producer(), r.payloadHash(), status,
                    "RETRY_WAIT".equals(status) ? r.retryCount() + 1 : r.retryCount()));
        }
    }

    /** 测试处理器：记录收到的 envelope，返回固定 outcome。 */
    private static final class RecordingProcessor implements RuntimeEventProcessor {
        final String type;
        ProcessOutcome outcome;
        final List<RuntimeEventEnvelope> seen = new ArrayList<>();

        RecordingProcessor(String type, ProcessOutcome outcome) {
            this.type = type;
            this.outcome = outcome;
        }

        @Override
        public boolean supports(String eventType) {
            return type.equals(eventType);
        }

        @Override
        public ProcessOutcome process(RuntimeEventEnvelope event) {
            seen.add(event);
            return outcome;
        }
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static String json(String payload) throws Exception {
        return payload;
    }

    @Test
    void 首次登记并分发处理器且记录PROCESSED() {
        FakeRepo repo = new FakeRepo();
        RecordingProcessor p = new RecordingProcessor("RunStatusChanged", ProcessOutcome.PROCESSED);
        RuntimeEventService svc = new RuntimeEventService(repo, List.of(p), CLOCK);
        String eventId = UUID.randomUUID().toString();
        String payload = "{\"runId\":\"20001\",\"status\":\"RUNNING\",\"eventSeq\":2}";

        RuntimeEventResult r = svc.register(TENANT, eventId, "1.0", payload, "python-ai-engine",
                "RunStatusChanged");
        assertTrue(r.created());
        assertEquals(ProcessOutcome.PROCESSED, r.outcome());
        assertEquals("PROCESSED", repo.rows.get(UUID.fromString(eventId)).status());
        assertEquals(1, p.seen.size());
        assertEquals("RunStatusChanged", p.seen.get(0).eventType());
    }

    @Test
    void 重复登记同内容返回createdFalse且不再分发() {
        FakeRepo repo = new FakeRepo();
        RecordingProcessor p = new RecordingProcessor("RunStatusChanged", ProcessOutcome.PROCESSED);
        RuntimeEventService svc = new RuntimeEventService(repo, List.of(p), CLOCK);
        String eventId = UUID.randomUUID().toString();
        String payload = "{\"eventType\":\"RunStatusChanged\",\"runId\":\"20001\",\"status\":\"RUNNING\",\"eventSeq\":2}";

        assertTrue(svc.register(TENANT, eventId, "1.0", payload, "python-ai-engine", null).created());
        RuntimeEventResult second = svc.register(TENANT, eventId, "1.0", payload, "python-ai-engine", null);
        assertFalse(second.created());
        assertEquals(ProcessOutcome.PROCESSED, second.outcome());
        assertEquals(1, p.seen.size(), "已 PROCESSED 的重复投递不得重复分发");
    }

    @Test
    void 同一eventId不同内容返回409幂等冲突() {
        FakeRepo repo = new FakeRepo();
        RuntimeEventService svc = new RuntimeEventService(repo, List.of(), CLOCK);
        String eventId = UUID.randomUUID().toString();

        svc.register(TENANT, eventId, "1.0", "{\"eventType\":\"RunStatusChanged\",\"eventSeq\":1}",
                "python-ai-engine", null);
        PlatformException ex = assertThrows(PlatformException.class, () ->
                svc.register(TENANT, eventId, "1.0", "{\"eventType\":\"RunStatusChanged\",\"eventSeq\":2}",
                        "python-ai-engine", null));
        assertEquals(ErrorCode.COMMON_IDEMPOTENCY_CONFLICT, ex.code());
        assertEquals(409, ex.httpStatus());
    }

    @Test
    void 未知事件类型保存并标DEAD不静默丢弃() {
        FakeRepo repo = new FakeRepo();
        RuntimeEventService svc = new RuntimeEventService(repo, List.of(), CLOCK);
        String eventId = UUID.randomUUID().toString();

        RuntimeEventResult r = svc.register(TENANT, eventId, "1.0",
                "{\"eventType\":\"SomethingUnknown\",\"x\":1}", "python-ai-engine", null);
        assertTrue(r.created());
        assertEquals(ProcessOutcome.DEAD, r.outcome());
        assertEquals("DEAD", repo.rows.get(UUID.fromString(eventId)).status());
    }

    @Test
    void RETRY_WAIT事件可重投重新处理() {
        FakeRepo repo = new FakeRepo();
        RecordingProcessor p = new RecordingProcessor("RunStatusChanged", ProcessOutcome.RETRY_WAIT);
        RuntimeEventService svc = new RuntimeEventService(repo, List.of(p), CLOCK);
        String eventId = UUID.randomUUID().toString();
        String payload = "{\"eventType\":\"RunStatusChanged\",\"runId\":\"20001\",\"status\":\"RUNNING\",\"eventSeq\":5}";

        RuntimeEventResult first = svc.register(TENANT, eventId, "1.0", payload, "python-ai-engine", null);
        assertEquals(ProcessOutcome.RETRY_WAIT, first.outcome());
        assertEquals("RETRY_WAIT", repo.rows.get(UUID.fromString(eventId)).status());

        p.outcome = ProcessOutcome.PROCESSED;
        RuntimeEventResult retry = svc.register(TENANT, eventId, "1.0", payload, "python-ai-engine", null);
        assertFalse(retry.created());
        assertEquals(ProcessOutcome.PROCESSED, retry.outcome());
        assertEquals("PROCESSED", repo.rows.get(UUID.fromString(eventId)).status());
        assertEquals(2, p.seen.size(), "RETRY_WAIT 重投应重新分发");
    }

    @Test
    void eventId非UUID返回400() {
        RuntimeEventService svc = new RuntimeEventService(new FakeRepo(), List.of(), CLOCK);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.register(TENANT, "not-a-uuid", "1.0", "{}", "p", null));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void 缺schemaVersion或payload返回400() {
        RuntimeEventService svc = new RuntimeEventService(new FakeRepo(), List.of(), CLOCK);
        String id = UUID.randomUUID().toString();
        assertThrows(PlatformException.class, () -> svc.register(TENANT, id, "", "{}", "p", null));
        assertThrows(PlatformException.class, () -> svc.register(TENANT, id, "1.0", " ", "p", null));
    }

    @Test
    void 处理器抛Schema错误时事件标记DEAD() {
        FakeRepo repo = new FakeRepo();
        RuntimeEventProcessor bad = new RuntimeEventProcessor() {
            @Override
            public boolean supports(String eventType) {
                return "RunStatusChanged".equals(eventType);
            }

            @Override
            public ProcessOutcome process(RuntimeEventEnvelope event) {
                throw new PlatformException(ErrorCode.COMMON_SCHEMA_INVALID, 422, "bad payload");
            }
        };
        RuntimeEventService svc = new RuntimeEventService(repo, List.of(bad), CLOCK);
        String eventId = UUID.randomUUID().toString();

        RuntimeEventResult r = svc.register(TENANT, eventId, "1.0",
                "{\"eventType\":\"RunStatusChanged\",\"eventSeq\":\"bad\"}", "python-ai-engine", null);
        assertEquals(ProcessOutcome.DEAD, r.outcome());
        assertEquals("DEAD", repo.rows.get(UUID.fromString(eventId)).status());
    }
}