package com.example.platform.common.audit;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * 平台业务审计事件（通用元数据；真源：DB-008 §18 ai_audit_log / DEC-DB-005）。
 *
 * <p>字段对齐 {@code ai_audit_log}：
 * tenantId / eventType / actorType / actorId / serviceName / resourceType / resourceId /
 * actionCode / result / requestId / traceId / metadata / occurredAt。
 *
 * <p>⚠️ metadata 不得包含密钥、Token、完整敏感正文（DB-008 §18.5）。
 *
 * <p>为什么在 common：由各业务模块（tenant 等）产生，由 platform-audit 持久化；
 * 放在 common 避免业务模块反向依赖 audit 模块。
 */
public record AuditEvent(
        long tenantId,
        String eventType,
        String actorType,
        long actorId,
        String serviceName,
        String resourceType,
        String resourceId,
        String actionCode,
        String result,
        String requestId,
        String traceId,
        Map<String, Object> metadata,
        Instant occurredAt) {

    public AuditEvent {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(actorType, "actorType");
        Objects.requireNonNull(resourceType, "resourceType");
        Objects.requireNonNull(actionCode, "actionCode");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(occurredAt, "occurredAt");
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }
}