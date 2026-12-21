package com.example.platform.outbox.application;

import com.example.platform.common.outbox.MessagePublisher;
import com.example.platform.common.outbox.OutboxPort;
import com.example.platform.common.outbox.OutboxPort.OutboxMessage;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Java Outbox Relay（ARCH-005 §4 / ADR-208 §6.3；M2.1）。
 *
 * <p>职责：抢占 Outbox 可投递消息 → 经 {@link MessagePublisher} 投递 → 成功标记 PUBLISHED /
 * 失败按退避重试或转 DEAD。
 *
 * <p>可靠性语义：
 * <ul>
 *   <li><b>Relay 崩溃</b>：抢占带租约（lease_owner / lease_until / fencing_token）；租约到期后
 *       其他 Relay 可抢占并递增 fencing_token，旧 Relay 提交时 CAS 失败（被拒），消息不会丢；</li>
 *   <li><b>重复投递</b>：投递成功但标记 PUBLISHED 前崩溃 → 租约到期重投 → 接收方
 *       commandId/Inbox 去重（至少一次语义，不承诺 exactly-once）；</li>
 *   <li><b>Broker 不可用</b>：{@link MessagePublisher#available()} 为 false 时本轮不抢占，
 *       Outbox 消息保留 PENDING，恢复后继续投递；</li>
 *   <li><b>毒消息</b>：attempt_count 达 max_attempts → DEAD（保留可查，不静默丢弃）。</li>
 * </ul>
 *
 * <p>⚠️ Relay 只发布 Java 自己产生的消息（ARCH-005 §3.3）。
 */
public class OutboxRelay {

    private static final int DEFAULT_LEASE_SECONDS = 30;
    private static final Duration BASE_BACKOFF = Duration.ofSeconds(5);
    private static final Duration MAX_BACKOFF = Duration.ofSeconds(300);

    private final OutboxPort outbox;
    private final MessagePublisher publisher;
    private final Clock clock;
    private final String relayId;
    private final Duration leaseDuration;

    public OutboxRelay(OutboxPort outbox, MessagePublisher publisher, Clock clock, String relayId) {
        this(outbox, publisher, clock, relayId, Duration.ofSeconds(DEFAULT_LEASE_SECONDS));
    }

    public OutboxRelay(OutboxPort outbox, MessagePublisher publisher, Clock clock, String relayId,
                       Duration leaseDuration) {
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.relayId = Objects.requireNonNull(relayId, "relayId");
        this.leaseDuration = Objects.requireNonNull(leaseDuration, "leaseDuration");
    }

    /** 单轮投递结果。 */
    public record Report(int claimed, int published, int failed, int dead) {
    }

    /**
     * 执行一轮 Outbox 投递。
     *
     * @param limit 本轮最多抢占条数（1..200）
     */
    public Report runOnce(int limit) {
        if (!publisher.available()) {
            return new Report(0, 0, 0, 0);
        }
        int bounded = Math.max(1, Math.min(limit, 200));
        Instant now = clock.instant();
        List<OutboxMessage> claimed = outbox.claim(bounded, relayId, now.plus(leaseDuration));
        int published = 0;
        int failed = 0;
        int dead = 0;
        for (OutboxMessage message : claimed) {
            try {
                publisher.publish(message.topicCode(), message.partitionKey(), message.payloadJson());
                if (outbox.markPublished(message.messageId(), message.fencingToken(), clock.instant()) == 1) {
                    published++;
                }
                // 0 行 = fencing 不匹配（租约已被其他 Relay 抢占）→ 不覆盖，下一轮由新 owner 处理
            } catch (RuntimeException ex) {
                Instant nextRetryAt = clock.instant().plus(backoff(message.attemptCount()));
                boolean nowDead = outbox.markFailed(message.messageId(), message.fencingToken(),
                        "PUBLISH_FAILED", truncate(ex.getMessage()), nextRetryAt);
                if (nowDead) {
                    dead++;
                } else {
                    failed++;
                }
            }
        }
        return new Report(claimed.size(), published, failed, dead);
    }

    /** 指数退避（5s → 10s → 20s … 上限 300s）。 */
    static Duration backoff(int attemptCount) {
        int shift = Math.max(0, Math.min(attemptCount - 1, 6));
        Duration d = BASE_BACKOFF.multipliedBy(1L << shift);
        return d.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : d;
    }

    private static String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
    }
}