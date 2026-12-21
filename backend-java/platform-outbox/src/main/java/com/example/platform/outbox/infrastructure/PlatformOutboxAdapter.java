package com.example.platform.outbox.infrastructure;

import com.example.platform.common.outbox.OutboxPort;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * {@link OutboxPort} 的 MyBatis 实现（platform_outbox 唯一写方）。
 *
 * <p>抢占语义：候选 message_id 列表 → 逐条原子条件 UPDATE（fencing_token+1/attempt+1/写租约）；
 * 被并发抢占的候选 UPDATE 返回 0 → 跳过。
 */
public class PlatformOutboxAdapter implements OutboxPort {

    private final PlatformOutboxMapper mapper;

    public PlatformOutboxAdapter(PlatformOutboxMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean append(OutboxMessage message) {
        PlatformOutboxMapper.OutboxRow row = new PlatformOutboxMapper.OutboxRow();
        row.setMessageId(message.messageId());
        row.setTenantId(message.tenantId());
        row.setMessageType(message.messageType());
        row.setMessageKind(message.messageKind());
        row.setSchemaVersion(message.schemaVersion());
        row.setProducer(message.producer());
        row.setConsumer(message.consumer());
        row.setAggregateType(message.aggregateType());
        row.setAggregateId(message.aggregateId());
        row.setAggregateSequence(message.aggregateSequence());
        row.setCommandId(message.commandId());
        row.setCorrelationId(message.correlationId());
        row.setCausationId(message.causationId());
        row.setPayloadJson(message.payloadJson() == null ? "{}" : message.payloadJson());
        row.setPayloadHash(message.payloadHash());
        row.setTopicCode(message.topicCode());
        row.setPartitionKey(message.partitionKey());
        row.setPriority(message.priority());
        row.setMaxAttempts(message.maxAttempts());
        row.setOccurredAt(message.occurredAt());
        return mapper.insert(row) == 1;
    }

    @Override
    public List<OutboxMessage> claim(int limit, String leaseOwner, Instant leaseUntil) {
        int bounded = Math.max(1, Math.min(limit, 200));
        Instant now = Instant.now();
        List<OutboxMessage> claimed = new ArrayList<>();
        for (UUID messageId : mapper.listClaimableIds(bounded, now)) {
            if (mapper.claimOne(messageId, leaseOwner, leaseUntil, now) == 1) {
                OutboxMessage row = findById(messageId);
                if (row != null) {
                    claimed.add(row);
                }
            }
        }
        return claimed;
    }

    @Override
    public int markPublished(UUID messageId, long fencingToken, Instant publishedAt) {
        return mapper.markPublished(messageId, fencingToken, publishedAt);
    }

    @Override
    public boolean markFailed(UUID messageId, long fencingToken, String errorCode,
                              String errorMessage, Instant nextRetryAt) {
        int updated = mapper.markFailed(messageId, fencingToken, errorCode, errorMessage, nextRetryAt);
        if (updated != 1) {
            return false;
        }
        OutboxMessage row = findById(messageId);
        return row != null && "DEAD".equals(row.status());
    }

    @Override
    public OutboxMessage findByMessageId(long tenantId, UUID messageId) {
        PlatformOutboxMapper.OutboxRow r = mapper.findByMessageId(tenantId, messageId);
        return r == null ? null : toMessage(r);
    }

    private OutboxMessage findById(UUID messageId) {
        // 抢占后按 message_id 读取（message_id 全局唯一；tenant 仅用于业务查询隔离）
        PlatformOutboxMapper.OutboxRow r = mapper.selectByMessageId(messageId);
        return r == null ? null : toMessage(r);
    }

    private static OutboxMessage toMessage(PlatformOutboxMapper.OutboxRow r) {
        return new OutboxMessage(
                r.getMessageId(), r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getMessageType(), r.getMessageKind(), r.getSchemaVersion(), r.getProducer(),
                r.getConsumer(), r.getAggregateType(), r.getAggregateId(), r.getAggregateSequence(),
                r.getCommandId(), r.getCorrelationId(), r.getCausationId(), r.getPayloadJson(),
                r.getPayloadHash(), r.getTopicCode(), r.getPartitionKey(),
                r.getPriority() == null ? 5 : r.getPriority(),
                r.getStatus(), r.getAttemptCount() == null ? 0 : r.getAttemptCount(),
                r.getMaxAttempts() == null ? 20 : r.getMaxAttempts(), r.getNextRetryAt(),
                r.getLeaseOwner(), r.getLeaseUntil(),
                r.getFencingToken() == null ? 0L : r.getFencingToken(),
                r.getLastErrorCode(), r.getLastErrorMessage(), r.getOccurredAt(),
                r.getPublishedAt());
    }
}