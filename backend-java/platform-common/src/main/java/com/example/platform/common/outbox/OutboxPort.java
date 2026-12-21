package com.example.platform.common.outbox;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Java Outbox 端口（common 契约；由基础设施组件 {@code platform-outbox} 实现，bootstrap 装配）。
 *
 * <p>设计依据：
 * <ul>
 *   <li>ARCH-005 §3.1 / ARCH-002 §7.2：{@code platform_outbox} 物理表由 {@code platform-outbox}
 *       基础设施组件唯一维护，不归任何业务模块；业务模块经本端口写入，禁止直接操作表；</li>
 *   <li>COMM-004 本地事务原则：Outbox 与本地业务数据在同一数据库事务内提交；</li>
 *   <li>COMM-002：Outbox 随产生方业务事实归属（Java 只发 Java 产生的命令/事实）。</li>
 * </ul>
 *
 * <p>状态机（DB-011 / ADR-208）：PENDING → CLAIMED → PUBLISHING → PUBLISHED；
 * 失败 → RETRY_WAIT（带 next_retry_at）或 DEAD（达到 max_attempts）；CANCELED 为主动取消。
 * 抢占带租约：lease_owner / lease_until / fencing_token。
 */
public interface OutboxPort {

    /** 写入待投递消息（与业务数据同事务；message_id 唯一，重复写入幂等返回 false）。 */
    boolean append(OutboxMessage message);

    /**
     * 抢占一批可投递消息（Relay 用）。
     *
     * <p>可抢占：PENDING；RETRY_WAIT 且 next_retry_at 已到；CLAIMED/PUBLISHING 且租约已过期。
     * 抢占时 fencing_token + 1、attempt_count + 1、状态置 CLAIMED、写入 lease_owner/lease_until。
     *
     * @param limit 最大条数（1..200）
     */
    List<OutboxMessage> claim(int limit, String leaseOwner, Instant leaseUntil);

    /** 投递成功：CLAIMED/PUBLISHING → PUBLISHED（按 messageId + fencingToken CAS）。 */
    int markPublished(UUID messageId, long fencingToken, Instant publishedAt);

    /**
     * 投递失败：attempt_count >= max_attempts → DEAD；否则 → RETRY_WAIT（next_retry_at 延后）。
     *
     * @return true = 已转入 DEAD
     */
    boolean markFailed(UUID messageId, long fencingToken, String errorCode, String errorMessage,
                       Instant nextRetryAt);

    /** 按 messageId 查询（测试/运维排查用）。 */
    OutboxMessage findByMessageId(long tenantId, UUID messageId);

    /** 占位常量：本端口不使用租户过滤的扫描（Relay 跨租户内部状态索引）。 */
    String TOPIC_COMMANDS = "platform.ai.commands";

    /** Outbox 消息（platform_outbox 行）。 */
    record OutboxMessage(
            UUID messageId,
            long tenantId,
            String messageType,
            String messageKind,
            String schemaVersion,
            String producer,
            String consumer,
            String aggregateType,
            String aggregateId,
            Long aggregateSequence,
            UUID commandId,
            UUID correlationId,
            UUID causationId,
            String payloadJson,
            String payloadHash,
            String topicCode,
            String partitionKey,
            int priority,
            String status,
            int attemptCount,
            int maxAttempts,
            Instant nextRetryAt,
            String leaseOwner,
            Instant leaseUntil,
            long fencingToken,
            String lastErrorCode,
            String lastErrorMessage,
            Instant occurredAt,
            Instant publishedAt) {
    }
}