package com.example.platform.security.domain;

/**
 * 用户在租户内的成员关系视图（sys_tenant_member JOIN sys_tenant）。
 *
 * @param tenantId         租户 ID
 * @param tenantCode       租户编码
 * @param memberStatus     ACTIVE / SUSPENDED / REMOVED
 * @param tenantStatus     PENDING / ACTIVE / SUSPENDED / DELETING / DELETED
 * @param authorizationEpoch 租户授权版本（sys_tenant.authorization_epoch）
 */
public record Membership(
        long tenantId,
        String tenantCode,
        String memberStatus,
        String tenantStatus,
        long authorizationEpoch) {

    /** 可作为登录/授权上下文：成员 ACTIVE 且租户 ACTIVE。 */
    public boolean usable() {
        return "ACTIVE".equals(memberStatus) && "ACTIVE".equals(tenantStatus);
    }
}