package com.example.platform.tenant.domain;

/**
 * 租户业务类型（DEC-DB-004 / DEC-DB-005；PRD-01 PRD01-004）。
 *
 * <p>与 database/platform_db/ddl/01_sys_identity.sql 的 ck_sys_tenant_type 一致：
 * {@code ENTERPRISE} / {@code TEAM} / {@code TRIAL}。
 */
public enum TenantType {
    ENTERPRISE,
    TEAM,
    TRIAL
}