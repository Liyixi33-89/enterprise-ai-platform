package com.example.platform.security.domain;

import com.example.platform.common.identity.AuthenticatedActor;

import java.util.Objects;
import java.util.Set;

/**
 * 已认证的用户主体（Java 授权权威上下文）。
 *
 * <p>设计依据：ARCH-002 §11.1「认证成功后建立 userId / tenantId / authEpoch /
 * permissionEpoch / principal」。
 *
 * <p>⚠️ tenantId 必须来自已验证身份或可信服务上下文，**不得**来自客户端自报
 * （ARCH-002 §11.1；安全设计 §1）。
 *
 * <p>⚠️ {@code tenantId == 0} 仅表示「平台系统租户」（{@code __SYSTEM__}，DB-001 §6.6），
 * 用于承载 {@code PLATFORM_ADMIN} 的平台级管理动作；平台租户对业务租户资源的访问
 * 仍会被 {@link AuthorizationPolicy} 以 {@code TENANT_MISMATCH} 拒绝（不天然拥有租户数据访问权）。
 *
 * @param roles   角色编码（如 {@code PLATFORM_ADMIN} / {@code USER}）——用于展示与角色名判断
 * @param roleIds 角色 ID（sys_role.id）——用于资源 ACL 的 ROLE 主体匹配
 */
public record SecurityPrincipal(
        long userId,
        long tenantId,
        Set<String> roles,
        Set<Long> roleIds,
        long authEpoch,
        long permissionEpoch) implements AuthenticatedActor {

    public SecurityPrincipal {
        Objects.requireNonNull(roles, "roles");
        Objects.requireNonNull(roleIds, "roleIds");
        roles = Set.copyOf(roles);
        roleIds = Set.copyOf(roleIds);
        if (userId <= 0) {
            throw new IllegalArgumentException("userId must be > 0");
        }
        if (tenantId < 0) {
            throw new IllegalArgumentException("tenantId must be >= 0");
        }
        if (authEpoch < 0 || permissionEpoch < 0) {
            throw new IllegalArgumentException("epoch must be >= 0");
        }
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }

    public boolean hasRoleId(long roleId) {
        return roleIds.contains(roleId);
    }
}