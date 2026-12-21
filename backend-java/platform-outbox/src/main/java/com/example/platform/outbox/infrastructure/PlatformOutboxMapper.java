package com.example.platform.outbox.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * platform_outbox MyBatis Mapper（Outbox 基础设施组件唯一维护；ARCH-002 §7.2 / ARCH-005 §3.1）。
 *
 * <p>SQL 全部参数化。状态枚举与 DDL ck_platform_outbox_status 一致：
 * PENDING / CLAIMED / PUBLISHING / PUBLISHED / RETRY_WAIT / DEAD / CANCELED。
 */
@Mapper
public interface PlatformOutboxMapper {

    String COLUMNS = "message_id, tenant_id, message_type, message_kind, schema_version, producer, "
            + "consumer, aggregate_type, aggregate_id, aggregate_sequence, command_id, correlation_id, "
            + "causation_id, payload_json::text AS payload_json, payload_hash, topic_code, "
            + "partition_key, priority, status, attempt_count, max_attempts, next_retry_at, "
            + "lease_owner, lease_until, fencing_token, last_error_code, last_error_message, "
            + "occurred_at, published_at";

    @Insert("INSERT INTO platform_outbox "
            + "(message_id, tenant_id, message_type, message_kind, schema_version, producer, consumer, "
            + "aggregate_type, aggregate_id, aggregate_sequence, command_id, correlation_id, causation_id, "
            + "payload_json, payload_hash, topic_code, partition_key, priority, status, attempt_count, "
            + "max_attempts, occurred_at) "
            + "VALUES (#{messageId}, #{tenantId}, #{messageType}, #{messageKind}, #{schemaVersion}, "
            + "#{producer}, #{consumer}, #{aggregateType}, #{aggregateId}, #{aggregateSequence}, "
            + "#{commandId}, #{correlationId}, #{causationId}, CAST(#{payloadJson} AS jsonb), "
            + "#{payloadHash}, #{topicCode}, #{partitionKey}, #{priority}, 'PENDING', 0, "
            + "#{maxAttempts}, #{occurredAt}) "
            + "ON CONFLICT (message_id) DO NOTHING")
    int insert(OutboxRow row);

    @Select("SELECT " + COLUMNS + " FROM platform_outbox "
            + "WHERE tenant_id = #{tenantId} AND message_id = #{messageId}")
    OutboxRow findByMessageId(@Param("tenantId") long tenantId, @Param("messageId") UUID messageId);

    /** 按 message_id 读取（message_id 全局唯一；Relay 抢占后内部读取用）。 */
    @Select("SELECT " + COLUMNS + " FROM platform_outbox WHERE message_id = #{messageId}")
    OutboxRow selectByMessageId(@Param("messageId") UUID messageId);

    /** 统计可抢占条数（单测/运维观测用；抢占本身用条件 UPDATE）。 */
    @Select("SELECT count(*) FROM platform_outbox WHERE status = 'PENDING' "
            + "OR (status = 'RETRY_WAIT' AND (next_retry_at IS NULL OR next_retry_at <= #{now})) "
            + "OR (status IN ('CLAIMED','PUBLISHING') AND lease_until IS NOT NULL AND lease_until <= #{now})")
    long countClaimable(@Param("now") Instant now);

    /**
     * 抢占一个可投递消息（原子条件 UPDATE：fencing_token + 1、attempt_count + 1、租约写入）。
     *
     * <p>可抢占：PENDING；RETRY_WAIT 且 next_retry_at 已到/为空；CLAIMED/PUBLISHING 且租约过期
     * （Relay 崩溃恢复：租约到期后其他 Relay 可抢占）。条件含可抢占断言，防止并发重复抢占。
     */
    @Update("UPDATE platform_outbox SET status = 'CLAIMED', lease_owner = #{leaseOwner}, "
            + "lease_until = #{leaseUntil}, fencing_token = fencing_token + 1, "
            + "attempt_count = attempt_count + 1, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 "
            + "WHERE message_id = #{messageId} "
            + "AND ((status = 'PENDING') "
            + "  OR (status = 'RETRY_WAIT' AND (next_retry_at IS NULL OR next_retry_at <= #{now})) "
            + "  OR (status IN ('CLAIMED','PUBLISHING') AND lease_until IS NOT NULL AND lease_until <= #{now}))")
    int claimOne(@Param("messageId") UUID messageId, @Param("leaseOwner") String leaseOwner,
                 @Param("leaseUntil") Instant leaseUntil, @Param("now") Instant now);

    /** 候选 message_id 列表（按 priority 升序、occurred_at 升序、id 升序）。 */
    @Select("SELECT message_id FROM platform_outbox "
            + "WHERE status = 'PENDING' "
            + "OR (status = 'RETRY_WAIT' AND (next_retry_at IS NULL OR next_retry_at <= #{now})) "
            + "OR (status IN ('CLAIMED','PUBLISHING') AND lease_until IS NOT NULL AND lease_until <= #{now}) "
            + "ORDER BY priority ASC, occurred_at ASC, id ASC LIMIT #{limit}")
    List<UUID> listClaimableIds(@Param("limit") int limit, @Param("now") Instant now);

    /** 投递成功（按 messageId + fencingToken CAS；fencing 不匹配说明租约已被抢占，拒绝写入）。 */
    @Update("UPDATE platform_outbox SET status = 'PUBLISHED', published_at = #{publishedAt}, "
            + "last_error_code = NULL, last_error_message = NULL, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 "
            + "WHERE message_id = #{messageId} AND fencing_token = #{fencingToken} "
            + "AND status IN ('CLAIMED','PUBLISHING')")
    int markPublished(@Param("messageId") UUID messageId, @Param("fencingToken") long fencingToken,
                      @Param("publishedAt") Instant publishedAt);

    /**
     * 投递失败：达到 max_attempts → DEAD；否则 → RETRY_WAIT（next_retry_at 延后）。
     * 同样按 fencingToken CAS：租约已被抢占的旧 Relay 不得改写状态。
     */
    @Update("UPDATE platform_outbox SET status = CASE WHEN attempt_count >= max_attempts "
            + "THEN 'DEAD' ELSE 'RETRY_WAIT' END, "
            + "next_retry_at = CASE WHEN attempt_count >= max_attempts THEN next_retry_at "
            + "ELSE #{nextRetryAt} END, "
            + "last_error_code = #{errorCode}, last_error_message = #{errorMessage}, "
            + "lease_owner = NULL, lease_until = NULL, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE message_id = #{messageId} AND fencing_token = #{fencingToken} "
            + "AND status IN ('CLAIMED','PUBLISHING')")
    int markFailed(@Param("messageId") UUID messageId, @Param("fencingToken") long fencingToken,
                   @Param("errorCode") String errorCode, @Param("errorMessage") String errorMessage,
                   @Param("nextRetryAt") Instant nextRetryAt);

    /** platform_outbox 行。 */
    class OutboxRow {
        private UUID messageId;
        private Long tenantId;
        private String messageType;
        private String messageKind;
        private String schemaVersion;
        private String producer;
        private String consumer;
        private String aggregateType;
        private String aggregateId;
        private Long aggregateSequence;
        private UUID commandId;
        private UUID correlationId;
        private UUID causationId;
        private String payloadJson;
        private String payloadHash;
        private String topicCode;
        private String partitionKey;
        private Integer priority;
        private String status;
        private Integer attemptCount;
        private Integer maxAttempts;
        private Instant nextRetryAt;
        private String leaseOwner;
        private Instant leaseUntil;
        private Long fencingToken;
        private String lastErrorCode;
        private String lastErrorMessage;
        private Instant occurredAt;
        private Instant publishedAt;

        public UUID getMessageId() { return messageId; }
        public void setMessageId(UUID messageId) { this.messageId = messageId; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getMessageType() { return messageType; }
        public void setMessageType(String messageType) { this.messageType = messageType; }
        public String getMessageKind() { return messageKind; }
        public void setMessageKind(String messageKind) { this.messageKind = messageKind; }
        public String getSchemaVersion() { return schemaVersion; }
        public void setSchemaVersion(String schemaVersion) { this.schemaVersion = schemaVersion; }
        public String getProducer() { return producer; }
        public void setProducer(String producer) { this.producer = producer; }
        public String getConsumer() { return consumer; }
        public void setConsumer(String consumer) { this.consumer = consumer; }
        public String getAggregateType() { return aggregateType; }
        public void setAggregateType(String aggregateType) { this.aggregateType = aggregateType; }
        public String getAggregateId() { return aggregateId; }
        public void setAggregateId(String aggregateId) { this.aggregateId = aggregateId; }
        public Long getAggregateSequence() { return aggregateSequence; }
        public void setAggregateSequence(Long aggregateSequence) { this.aggregateSequence = aggregateSequence; }
        public UUID getCommandId() { return commandId; }
        public void setCommandId(UUID commandId) { this.commandId = commandId; }
        public UUID getCorrelationId() { return correlationId; }
        public void setCorrelationId(UUID correlationId) { this.correlationId = correlationId; }
        public UUID getCausationId() { return causationId; }
        public void setCausationId(UUID causationId) { this.causationId = causationId; }
        public String getPayloadJson() { return payloadJson; }
        public void setPayloadJson(String payloadJson) { this.payloadJson = payloadJson; }
        public String getPayloadHash() { return payloadHash; }
        public void setPayloadHash(String payloadHash) { this.payloadHash = payloadHash; }
        public String getTopicCode() { return topicCode; }
        public void setTopicCode(String topicCode) { this.topicCode = topicCode; }
        public String getPartitionKey() { return partitionKey; }
        public void setPartitionKey(String partitionKey) { this.partitionKey = partitionKey; }
        public Integer getPriority() { return priority; }
        public void setPriority(Integer priority) { this.priority = priority; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Integer getAttemptCount() { return attemptCount; }
        public void setAttemptCount(Integer attemptCount) { this.attemptCount = attemptCount; }
        public Integer getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(Integer maxAttempts) { this.maxAttempts = maxAttempts; }
        public Instant getNextRetryAt() { return nextRetryAt; }
        public void setNextRetryAt(Instant nextRetryAt) { this.nextRetryAt = nextRetryAt; }
        public String getLeaseOwner() { return leaseOwner; }
        public void setLeaseOwner(String leaseOwner) { this.leaseOwner = leaseOwner; }
        public Instant getLeaseUntil() { return leaseUntil; }
        public void setLeaseUntil(Instant leaseUntil) { this.leaseUntil = leaseUntil; }
        public Long getFencingToken() { return fencingToken; }
        public void setFencingToken(Long fencingToken) { this.fencingToken = fencingToken; }
        public String getLastErrorCode() { return lastErrorCode; }
        public void setLastErrorCode(String lastErrorCode) { this.lastErrorCode = lastErrorCode; }
        public String getLastErrorMessage() { return lastErrorMessage; }
        public void setLastErrorMessage(String lastErrorMessage) { this.lastErrorMessage = lastErrorMessage; }
        public Instant getOccurredAt() { return occurredAt; }
        public void setOccurredAt(Instant occurredAt) { this.occurredAt = occurredAt; }
        public Instant getPublishedAt() { return publishedAt; }
        public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }
    }
}