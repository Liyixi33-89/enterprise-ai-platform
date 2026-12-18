package com.example.platform.audit.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * ai_audit_log MyBatis Mapper（Infrastructure 层）。
 *
 * <p>表所有权：platform-audit（ARCH-002 §7.2 / DB-008 §18）。
 *
 * <p>⚠️ 追加写入模型：不提供 UPDATE / DELETE（DB-008 §18.6）。
 * id 为 BIGINT PRIMARY KEY（无 Identity）→ 由应用层 {@code IdGenerator} 生成。
 */
@Mapper
public interface AuditLogMapper {

    @Insert("INSERT INTO ai_audit_log "
            + "(id, tenant_id, audit_code, event_type, actor_type, actor_id, service_name, "
            + "resource_type, resource_id, action_code, result, request_id, trace_id, "
            + "metadata_json, occurred_at) "
            + "VALUES (#{id}, #{tenantId}, #{auditCode}, #{eventType}, #{actorType}, #{actorId}, "
            + "#{serviceName}, #{resourceType}, #{resourceId}, #{actionCode}, #{result}, "
            + "#{requestId}, #{traceId}, CAST(#{metadataJson} AS jsonb), #{occurredAt})")
    int insert(AuditLogRow row);

    /** ai_audit_log 插入参数。 */
    class AuditLogRow {
        private Long id;
        private Long tenantId;
        private String auditCode;
        private String eventType;
        private String actorType;
        private Long actorId;
        private String serviceName;
        private String resourceType;
        private String resourceId;
        private String actionCode;
        private String result;
        private String requestId;
        private String traceId;
        private String metadataJson;
        private java.time.Instant occurredAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getAuditCode() { return auditCode; }
        public void setAuditCode(String auditCode) { this.auditCode = auditCode; }
        public String getEventType() { return eventType; }
        public void setEventType(String eventType) { this.eventType = eventType; }
        public String getActorType() { return actorType; }
        public void setActorType(String actorType) { this.actorType = actorType; }
        public Long getActorId() { return actorId; }
        public void setActorId(Long actorId) { this.actorId = actorId; }
        public String getServiceName() { return serviceName; }
        public void setServiceName(String serviceName) { this.serviceName = serviceName; }
        public String getResourceType() { return resourceType; }
        public void setResourceType(String resourceType) { this.resourceType = resourceType; }
        public String getResourceId() { return resourceId; }
        public void setResourceId(String resourceId) { this.resourceId = resourceId; }
        public String getActionCode() { return actionCode; }
        public void setActionCode(String actionCode) { this.actionCode = actionCode; }
        public String getResult() { return result; }
        public void setResult(String result) { this.result = result; }
        public String getRequestId() { return requestId; }
        public void setRequestId(String requestId) { this.requestId = requestId; }
        public String getTraceId() { return traceId; }
        public void setTraceId(String traceId) { this.traceId = traceId; }
        public String getMetadataJson() { return metadataJson; }
        public void setMetadataJson(String metadataJson) { this.metadataJson = metadataJson; }
        public java.time.Instant getOccurredAt() { return occurredAt; }
        public void setOccurredAt(java.time.Instant occurredAt) { this.occurredAt = occurredAt; }
    }
}