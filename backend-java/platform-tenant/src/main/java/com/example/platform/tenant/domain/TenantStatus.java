package com.example.platform.tenant.domain;

/**
 * 租户状态（5 态）。
 *
 * <p>真源：DEC-DB-002（租户状态枚举裁定）与 database/platform_db/ddl 的
 * {@code sys_tenant.status} CHECK 约束。领域层只依赖 JDK 与本模块 domain 类型。
 */
public enum TenantStatus {
    PENDING,
    ACTIVE,
    SUSPENDED,
    DELETING,
    DELETED
}