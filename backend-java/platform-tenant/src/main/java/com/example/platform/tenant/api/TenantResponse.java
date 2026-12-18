package com.example.platform.tenant.api;

import com.example.platform.tenant.domain.Tenant;
import com.example.platform.tenant.domain.TenantStatus;

import java.time.Instant;

/**
 * 租户响应 DTO（id 为十进制字符串，时间 UTC ISO-8601；API契约 §1 ID 规则）。
 */
public record TenantResponse(
        String tenantId,
        String code,
        String name,
        String contact,
        String contactEmail,
        String tenantType,
        String timezone,
        String status,
        long rowVersion,
        Instant createdAt) {

    public static TenantResponse from(Tenant t) {
        return new TenantResponse(
                String.valueOf(t.id()),
                t.code(),
                t.name(),
                t.contactName(),
                t.contactEmail(),
                t.tenantType().name(),
                t.defaultTimezone(),
                t.status().name(),
                t.rowVersion(),
                t.createdAt());
    }

    public static TenantResponse from(TenantStatus statusOnly, Tenant t) {
        return from(t);
    }
}