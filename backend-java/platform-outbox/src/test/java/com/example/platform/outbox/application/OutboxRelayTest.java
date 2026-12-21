package com.example.platform.outbox.application;

import com.example.platform.common.outbox.MessagePublisher;
import com.example.platform.common.outbox.OutboxPort;
import com.example.platform.common.outbox.OutboxPort.OutboxMessage;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OutboxRelay 单测（ARCH-005 §4 / ADR-208 §6.3；M2.1 验收：Relay 崩溃恢复 / 失败退避 / DEAD）。
 */
class OutboxRelayTest {

    private static final Instant NOW = Instant.parse("2026-12-21T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    /** 内存 Outbox（条件抢占语义与 SQL 一致：租约过期可重抢、fencing 校验 CAS）。 */
    private static final class FakeOutbox implements OutboxPort {
        final Map<UUID, OutboxMessage> rows = new LinkedHashMap<>();
        int claimCount = 0;

        void put(OutboxMessage m) {
            rows.put(m.messageId(), m);
        }

        @Override
        public boolean append(OutboxMessage message) {
            if (rows.containsKey(message.messageId())) {
                return false;
            }
            rows.put(message.messageId(), message);
            return true;
        }

        @Override
        public List<OutboxMessage> claim(int limit, String leaseOwner, Instant leaseUntil) {
            claimCount++;
            List<OutboxMessage> claimed = new ArrayList<>();
            for (OutboxMessage m : rows.values()) {
                if (claimed.size() >= limit) {
                    break;
                }
                boolean eligible = "PENDING".equals(m.status())
                        || ("RETRY_WAIT".equals(m.status())
                        && (m.nextRetryAt() == null || !m.nextRetryAt().isAfter(NOW)))
                        || (("CLAIMED".equals(m.status()) || "PUBLISHING".equals(m.status()))
                        && m.leaseUntil() != null && !m.leaseUntil().isAfter(NOW));
                if (!eligible) {
                    continue;
                }
                OutboxMessage updated = new OutboxMessage(
                        m.messageId(), m.tenantId(), m.messageType(), m.messageKind(),
                        m.schemaVersion(), m.producer(), m.consumer(), m.aggregateType(),
                        m.aggregateId(), m.aggregateSequence(), m.commandId(), m.correlationId(),
                        m.causationId(), m.payloadJson(), m.payloadHash(), m.topicCode(),
                        m.partitionKey(), m.priority(), "CLAIMED", m.attemptCount() + 1,
                        m.maxAttempts(), m.nextRetryAt(), leaseOwner, leaseUntil,
                        m.fencingToken() + 1, null, null, m.occurredAt(), m.publishedAt());
                rows.put(m.messageId(), updated);
                claimed.add(updated);
            }
            return claimed;
        }

        @Override
        public int markPublished(UUID messageId, long fencingToken, Instant publishedAt) {
            OutboxMessage m = rows.get(messageId);
            if (m == null || m.fencingToken() != fencingToken
                    || !("CLAIMED".equals(m.status()) || "PUBLISHING".equals(m.status()))) {
                return 0;
            }
            rows.put(messageId, new OutboxMessage(
                    m.messageId(), m.tenantId(), m.messageType(), m.messageKind(), m.schemaVersion(),
                    m.producer(), m.consumer(), m.aggregateType(), m.aggregateId(),
                    m.aggregateSequence(), m.commandId(), m.correlationId(), m.causationId(),
                    m.payloadJson(), m.payloadHash(), m.topicCode(), m.partitionKey(), m.priority(),
                    "PUBLISHED", m.attemptCount(), m.maxAttempts(), m.nextRetryAt(), null, null,
                    m.fencingToken(), null, null, m.occurredAt(), publishedAt));
            return 1;
        }

        @Override
        public boolean markFailed(UUID messageId, long fencingToken, String errorCode,
                                  String errorMessage, Instant nextRetryAt) {
            OutboxMessage m = rows.get(messageId);
            if (m == null || m.fencingToken() != fencingToken
                    || !("CLAIMED".equals(m.status()) || "PUBLISHING".equals(m.status()))) {
                return false;
            }
            String status = m.attemptCount() >= m.maxAttempts() ? "DEAD" : "RETRY_WAIT";
            rows.put(messageId, new OutboxMessage(
                    m.messageId(), m.tenantId(), m.messageType(), m.messageKind(), m.schemaVersion(),
                    m.producer(), m.consumer(), m.aggregateType(), m.aggregateId(),
                    m.aggregateSequence(), m.commandId(), m.correlationId(), m.causationId(),
                    m.payloadJson(), m.payloadHash(), m.topicCode(), m.partitionKey(), m.priority(),
                    status, m.attemptCount(), m.maxAttempts(),
                    "DEAD".equals(status) ? null : nextRetryAt,
                    null, null, m.fencingToken(), errorCode, errorMessage, m.occurredAt(),
                    m.publishedAt()));
            return "DEAD".equals(status);
        }

        @Override
        public OutboxMessage findByMessageId(long tenantId, UUID messageId) {
            return rows.get(messageId);
        }
    }

    private static final class FakePublisher implements MessagePublisher {
        boolean available = true;
        boolean fail = false;
        final List<OutboxMessage> published = new ArrayList<>();

        @Override
        public void publish(String topic, String partitionKey, String payloadJson) {
            if (fail) {
                throw new IllegalStateException("broker down");
            }
            published.add(null);
        }

        @Override
        public boolean available() {
            return available;
        }
    }

    private static OutboxMessage message(UUID id, int attemptCount, int maxAttempts) {
        return new OutboxMessage(id, 10001L, "ExecuteRun", "COMMAND", "1.0", "java-platform",
                "python-ai-engine", "RUN", "run:1", null, id, id, null, "{}", "a".repeat(64),
                OutboxPort.TOPIC_COMMANDS, "1", 5, "PENDING", attemptCount, maxAttempts,
                null, null, null, 0L, null, null, NOW, null);
    }

    @Test
    void 抢占成功投递后标记PUBLISHED() {
        FakeOutbox outbox = new FakeOutbox();
        UUID id = UUID.randomUUID();
        outbox.put(message(id, 0, 20));
        FakePublisher publisher = new FakePublisher();
        OutboxRelay relay = new OutboxRelay(outbox, publisher, CLOCK, "relay-1");

        OutboxRelay.Report report = relay.runOnce(10);
        assertEquals(1, report.claimed());
        assertEquals(1, report.published());
        assertEquals(0, report.failed());
        assertEquals("PUBLISHED", outbox.rows.get(id).status());
        assertEquals(null, outbox.rows.get(id).leaseOwner(), "发布成功后租约清理");
        assertEquals(1, outbox.rows.get(id).fencingToken(), "每次抢占 fencing_token 递增");
    }

    @Test
    void 投递失败进入RETRY_WAIT且达到maxAttempts转DEAD() {
        FakeOutbox outbox = new FakeOutbox();
        UUID id = UUID.randomUUID();
        outbox.put(message(id, 0, 1));
        FakePublisher publisher = new FakePublisher();
        publisher.fail = true;
        OutboxRelay relay = new OutboxRelay(outbox, publisher, CLOCK, "relay-1");

        OutboxRelay.Report report = relay.runOnce(10);
        assertEquals(1, report.dead(), "maxAttempts=1 一次失败即 DEAD");
        assertEquals("DEAD", outbox.rows.get(id).status());
        assertEquals("PUBLISH_FAILED", outbox.rows.get(id).lastErrorCode());
    }

    @Test
    void Broker不可用时不抢占Outbox消息保留PENDING() {
        FakeOutbox outbox = new FakeOutbox();
        UUID id = UUID.randomUUID();
        outbox.put(message(id, 0, 20));
        FakePublisher publisher = new FakePublisher();
        publisher.available = false;
        OutboxRelay relay = new OutboxRelay(outbox, publisher, CLOCK, "relay-1");

        OutboxRelay.Report report = relay.runOnce(10);
        assertEquals(0, report.claimed());
        assertEquals(0, outbox.claimCount, "不可用时不抢占（不消耗 attempt_count）");
        assertEquals("PENDING", outbox.rows.get(id).status());
    }

    @Test
    void Relay崩溃后租约过期可被另一个Relay抢占且旧fencing提交被拒() {
        FakeOutbox outbox = new FakeOutbox();
        UUID id = UUID.randomUUID();
        outbox.put(message(id, 0, 20));
        // 模拟 relay-1 已抢占（租约在 NOW 之前过期）但崩溃未提交
        OutboxMessage stuck = outbox.rows.get(id);
        outbox.put(new OutboxMessage(stuck.messageId(), stuck.tenantId(), stuck.messageType(),
                stuck.messageKind(), stuck.schemaVersion(), stuck.producer(), stuck.consumer(),
                stuck.aggregateType(), stuck.aggregateId(), stuck.aggregateSequence(),
                stuck.commandId(), stuck.correlationId(), stuck.causationId(), stuck.payloadJson(),
                stuck.payloadHash(), stuck.topicCode(), stuck.partitionKey(), stuck.priority(),
                "CLAIMED", 1, 20, null, "relay-1", NOW.minusSeconds(1), 1L, null, null,
                stuck.occurredAt(), null));

        // relay-2 抢占（租约到期）
        FakePublisher publisher = new FakePublisher();
        OutboxRelay relay2 = new OutboxRelay(outbox, publisher, CLOCK, "relay-2");
        OutboxRelay.Report report = relay2.runOnce(10);
        assertEquals(1, report.published(), "租约过期后 relay-2 可抢占并投递");
        assertEquals(null, outbox.rows.get(id).leaseOwner(), "投递成功后租约清理");
        long newFence = outbox.rows.get(id).fencingToken();
        assertEquals(2L, newFence, "重抢后 fencing_token 递增到 2");

        // 旧 relay-1 复活：用旧 fencing=1 提交 → 被拒（0 行）
        assertEquals(0, outbox.markPublished(id, 1L, NOW), "旧 fencing 提交必须被拒");
        assertEquals("PUBLISHED", outbox.rows.get(id).status(), "状态保持 PUBLISHED 不被旧 Relay 覆盖");
        assertTrue(publisher.published.size() == 1);
    }
}