package com.example.platform.inbox.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.UUID;

/**
 * platform_inbox MyBatis Mapper（Inbox 基础设施组件唯一维护；表所有权见 ARCH-002 §7.2 / ARCH-005 §3.1）。
 *
 * <p>SQL 全部参数化；所有查询带 tenant_id。消费状态枚举与 DDL ck_platform_inbox_status 一致。
 */
@Mapper
public interface PlatformInboxMapper {

    @Select("SELECT count(*) FROM platform_inbox WHERE tenant_id = #{tenantId} AND message_id = #{messageId}")
    int countByMessageId(@Param("tenantId") long tenantId, @Param("messageId") UUID messageId);

    @Select("SELECT message_id, tenant_id, message_type, schema_version, producer, payload_hash, "
            + "status, retry_count FROM platform_inbox "
            + "WHERE tenant_id = #{tenantId} AND message_id = #{messageId}")
    InboxRow findByMessageId(@Param("tenantId") long tenantId, @Param("messageId") UUID messageId);

    @Insert("INSERT INTO platform_inbox "
            + "(message_id, tenant_id, message_type, message_kind, schema_version, producer, "
            + "payload_json, payload_hash, status) "
            + "VALUES (#{messageId}, #{tenantId}, #{messageType}, 'EVENT', #{schemaVersion}, "
            + "#{producer}, CAST(#{payloadJson} AS jsonb), #{payloadHash}, 'RECEIVED')")
    int insert(InboxRow row);

    @Update("UPDATE platform_inbox SET status = #{status}, error_code = #{errorCode}, "
            + "error_message = #{errorMessage}, "
            + "processing_started_at = CASE WHEN processing_started_at IS NULL THEN CURRENT_TIMESTAMP "
            + "ELSE processing_started_at END, "
            + "processed_at = CASE WHEN #{status} IN ('PROCESSED','IGNORED','DEAD') "
            + "THEN CURRENT_TIMESTAMP ELSE processed_at END, "
            + "retry_count = CASE WHEN #{status} = 'RETRY_WAIT' THEN retry_count + 1 ELSE retry_count END, "
            + "updated_at = CURRENT_TIMESTAMP "
            + "WHERE tenant_id = #{tenantId} AND message_id = #{messageId}")
    int updateStatus(@Param("tenantId") long tenantId, @Param("messageId") UUID messageId,
                     @Param("status") String status, @Param("errorCode") String errorCode,
                     @Param("errorMessage") String errorMessage);

    @Select("SELECT message_id, tenant_id, message_type, schema_version, producer, "
            + "payload_json::text AS payload_json, payload_hash, status, retry_count "
            + "FROM platform_inbox WHERE status IN ('RECEIVED', 'RETRY_WAIT') "
            + "ORDER BY received_at ASC, id ASC LIMIT #{limit}")
    java.util.List<PendingRow> listPending(@Param("limit") int limit);

    /** 待重试行（含 payload）。 */
    class PendingRow {
        private UUID messageId;
        private Long tenantId;
        private String messageType;
        private String schemaVersion;
        private String producer;
        private String payloadJson;
        private String payloadHash;
        private String status;
        private Integer retryCount;

        public UUID getMessageId() { return messageId; }
        public void setMessageId(UUID messageId) { this.messageId = messageId; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getMessageType() { return messageType; }
        public void setMessageType(String messageType) { this.messageType = messageType; }
        public String getSchemaVersion() { return schemaVersion; }
        public void setSchemaVersion(String schemaVersion) { this.schemaVersion = schemaVersion; }
        public String getProducer() { return producer; }
        public void setProducer(String producer) { this.producer = producer; }
        public String getPayloadJson() { return payloadJson; }
        public void setPayloadJson(String payloadJson) { this.payloadJson = payloadJson; }
        public String getPayloadHash() { return payloadHash; }
        public void setPayloadHash(String payloadHash) { this.payloadHash = payloadHash; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Integer getRetryCount() { return retryCount; }
        public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    }

    /** platform_inbox 行（插入与读取共用）。 */
    class InboxRow {
        private UUID messageId;
        private Long tenantId;
        private String messageType;
        private String schemaVersion;
        private String producer;
        private String payloadJson;
        private String payloadHash;
        private String status;
        private Integer retryCount;

        public UUID getMessageId() { return messageId; }
        public void setMessageId(UUID messageId) { this.messageId = messageId; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getMessageType() { return messageType; }
        public void setMessageType(String messageType) { this.messageType = messageType; }
        public String getSchemaVersion() { return schemaVersion; }
        public void setSchemaVersion(String schemaVersion) { this.schemaVersion = schemaVersion; }
        public String getProducer() { return producer; }
        public void setProducer(String producer) { this.producer = producer; }
        public String getPayloadJson() { return payloadJson; }
        public void setPayloadJson(String payloadJson) { this.payloadJson = payloadJson; }
        public String getPayloadHash() { return payloadHash; }
        public void setPayloadHash(String payloadHash) { this.payloadHash = payloadHash; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Integer getRetryCount() { return retryCount; }
        public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    }
}