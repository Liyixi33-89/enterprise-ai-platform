package com.example.platform.task.infrastructure.runtime;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.UUID;

/**
 * platform_inbox MyBatis Mapper（运行期事件幂等登记）。
 *
 * <p>table ownership：task 模块使用 platform_inbox 承载 Python 上报的运行事件（幂等键 message_id）。
 * 注意：platform_inbox 是共享表（DB-011），此处仅追加写入（RECEIVED），不更新状态。
 */
@Mapper
public interface RuntimeEventMapper {

    @Select("SELECT count(*) FROM platform_inbox WHERE message_id = #{messageId}")
    int countByMessageId(@Param("messageId") UUID messageId);

    @Insert("INSERT INTO platform_inbox "
            + "(message_id, tenant_id, message_type, message_kind, schema_version, producer, "
            + "payload_json, payload_hash, status) "
            + "VALUES (#{messageId}, #{tenantId}, #{messageType}, 'EVENT', #{schemaVersion}, "
            + "#{producer}, CAST(#{payloadJson} AS jsonb), #{payloadHash}, 'RECEIVED')")
    int insert(RuntimeEventRow row);

    /** platform_inbox 插入参数。 */
    class RuntimeEventRow {
        private UUID messageId;
        private Long tenantId;
        private String messageType;
        private String schemaVersion;
        private String producer;
        private String payloadJson;
        private String payloadHash;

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
    }
}