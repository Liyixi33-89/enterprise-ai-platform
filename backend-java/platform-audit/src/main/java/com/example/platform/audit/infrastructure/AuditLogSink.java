package com.example.platform.audit.infrastructure;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.audit.AuditEvent;
import com.example.platform.common.audit.AuditSink;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.UUID;

/**
 * {@link AuditSink} 的 ai_audit_log 实现（追加写入）。
 *
 * <p>⚠️ metadata 不得含密钥/Token/完整敏感正文（DB-008 §18.5）；调用方只放低敏元数据。
 * audit_code 全局唯一（uk_ai_audit_log_code 为 (tenant_id, audit_code)），使用 UUID 保证唯一。
 */
public class AuditLogSink implements AuditSink {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final AuditLogMapper mapper;
    private final IdGenerator idGenerator;

    public AuditLogSink(AuditLogMapper mapper, IdGenerator idGenerator) {
        this.mapper = mapper;
        this.idGenerator = idGenerator;
    }

    @Override
    public void record(AuditEvent event) {
        AuditLogMapper.AuditLogRow row = new AuditLogMapper.AuditLogRow();
        row.setId(idGenerator.nextId());
        row.setTenantId(event.tenantId());
        row.setAuditCode("audit-" + UUID.randomUUID());
        row.setEventType(event.eventType());
        row.setActorType(event.actorType());
        row.setActorId(event.actorId());
        row.setServiceName(event.serviceName());
        row.setResourceType(event.resourceType());
        row.setResourceId(event.resourceId());
        row.setActionCode(event.actionCode());
        row.setResult(event.result());
        row.setRequestId(event.requestId());
        row.setTraceId(event.traceId());
        row.setMetadataJson(toJson(event.metadata()));
        row.setOccurredAt(event.occurredAt());
        mapper.insert(row);
    }

    private static String toJson(java.util.Map<String, Object> metadata) {
        try {
            return JSON.writeValueAsString(metadata == null ? java.util.Map.of() : metadata);
        } catch (JsonProcessingException ex) {
            return "{}";
        }
    }
}