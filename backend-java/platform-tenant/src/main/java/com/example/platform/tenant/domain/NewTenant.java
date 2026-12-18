package com.example.platform.tenant.domain;

import java.util.Objects;

/**
 * 新建租户的入参（创建时初始状态固定为 {@link TenantStatus#PENDING}）。
 *
 * <p>PRD-01 PRD01-004 规则 3：新租户创建后进入待初始化/待启用状态（PENDING），不是 ACTIVE。
 */
public record NewTenant(
        String code,
        String name,
        String contactName,
        String contactEmail,
        TenantType tenantType,
        String defaultTimezone,
        long createdBy,
        String policyJson) {

    public NewTenant {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(contactName, "contactName");
        Objects.requireNonNull(contactEmail, "contactEmail");
        Objects.requireNonNull(tenantType, "tenantType");
        Objects.requireNonNull(defaultTimezone, "defaultTimezone");
        if (code.isBlank() || name.isBlank() || contactName.isBlank() || contactEmail.isBlank()
                || defaultTimezone.isBlank()) {
            throw new IllegalArgumentException("required fields must not be blank");
        }
        if (createdBy < 0) {
            throw new IllegalArgumentException("createdBy must be >= 0");
        }
        policyJson = policyJson == null || policyJson.isBlank() ? "{}" : policyJson;
    }
}