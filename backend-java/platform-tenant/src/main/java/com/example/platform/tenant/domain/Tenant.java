package com.example.platform.tenant.domain;

import java.time.Instant;

/**
 * 租户聚合（sys_tenant 领域视图）。
 *
 * <p>设计依据：DB-001 §6.1 / DEC-DB-004 / DEC-DB-005；PRD-01 §5.1 PRD01-004。
 *
 * <p>字段与 DDL 对齐：
 * {@code code, name, contact_name, contact_email, tenant_type, default_timezone,
 * created_by, status, policy_json, authorization_epoch, created_at, updated_at, row_version}。
 */
public record Tenant(
        long id,
        String code,
        String name,
        String contactName,
        String contactEmail,
        TenantType tenantType,
        String defaultTimezone,
        long createdBy,
        TenantStatus status,
        String policyJson,
        long authorizationEpoch,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public Tenant {
        // id = 0 为平台系统租户（__SYSTEM__，DB-001 §6.6），承载平台内置动作模板，不是业务租户
        if (id < 0) {
            throw new IllegalArgumentException("id must be >= 0");
        }
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (status == null) {
            throw new IllegalArgumentException("status must not be null");
        }
        if (tenantType == null) {
            throw new IllegalArgumentException("tenantType must not be null");
        }
        if (authorizationEpoch < 0 || rowVersion < 0) {
            throw new IllegalArgumentException("epoch/rowVersion must be >= 0");
        }
    }
}