package com.example.platform.security.domain;

import java.util.List;
import java.util.Objects;

/**
 * 授权判定领域服务（AUTH-SPEC-001 §9.3 Authorize 流程的精简实现）。
 *
 * <p>判定流水线（顺序固定，默认拒绝）：
 * <ol>
 *   <li>主体已认证（非空）→ 否则 {@code AUTHENTICATION_REQUIRED} / DENIED；</li>
 *   <li>租户一致：资源 tenantId == 主体 tenantId → 否则 {@code TENANT_MISMATCH} / DENIED；</li>
 *   <li>资源 ACL：显式 DENY 优先 → {@code RESOURCE_SCOPE_DENIED} / DENIED；
 *       未命中任何 DENY/ALLOW 且无角色权限 → 拒；</li>
 *   <li>角色/直接授权（动作码 ∈ 主体被授予的权限集合）→ 否则 {@code PERMISSION_DENIED} / DENIED；</li>
 *   <li>权限版本（permissionEpoch）过期 → {@code PERMISSION_DENIED} / STALE；</li>
 *   <li>全部通过 → {@code ALLOW} / AUTHORIZED / {@code AUTHORIZATION_VALID}。</li>
 * </ol>
 *
 * <p>⚠️ 本类只覆盖「租户 + 资源 ACL + 权限 + epoch」四段（M1.1 范围）；
 * Action Registry 状态（DISABLED）、风险审批（APPROVAL_*）、Delegation 校验
 * 由 M1.2 接入（见 AUTH-SPEC-001 §9.3 第 3/8/9 步）。
 */
public final class AuthorizationPolicy {

    private AuthorizationPolicy() {
    }

    /**
     * @param principal          已认证主体
     * @param action             请求的动作码（如 tenant:view）
     * @param resource           目标资源
     * @param grantedPermissions 主体被授予的权限集合（直接授权 + 角色继承后的权限码）
     * @param acl                该资源的 ACL 条目（多态 resource_type + resource_id）
     * @param now                当前时刻（用于 ACL 有效期判定）
     * @param expectedPermissionEpoch 服务端当前 permissionEpoch（与主体携带值比对）
     */
    public static AuthorizationResult authorize(
            SecurityPrincipal principal,
            ActionCode action,
            ResourceRef resource,
            java.util.Set<String> grantedPermissions,
            List<AclEntry> acl,
            java.time.Instant now,
            long expectedPermissionEpoch) {

        Objects.requireNonNull(principal, "principal");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(grantedPermissions, "grantedPermissions");
        List<AclEntry> entries = acl == null ? List.of() : acl;

        long epoch = principal.authEpoch();

        // 1) 租户一致（资源归属必须与主体租户一致）
        if (resource.tenantId() != principal.tenantId()) {
            return AuthorizationResult.deny(ReasonCode.TENANT_MISMATCH, epoch);
        }

        // 权限版本过期：先判 STALE（授权缓存失效，需重新检查）
        if (principal.permissionEpoch() != expectedPermissionEpoch) {
            return AuthorizationResult.deny(AuthorizationStatus.STALE,
                    ReasonCode.PERMISSION_DENIED, epoch);
        }

        // 2) 资源 ACL：只看命中当前资源 + 当前主体的有效条目
        boolean aclAllow = false;
        boolean aclDeny = false;
        for (AclEntry e : entries) {
            if (e.tenantId() != resource.tenantId()) {
                continue;
            }
            if (!e.resourceType().equals(resource.resourceType())
                    || !e.resourceId().equals(resource.resourceId())) {
                continue;
            }
            if (!e.permissionCode().equals(action.value())) {
                continue;
            }
            if (!e.subjectMatches(principal)) {
                continue;
            }
            if (!e.effectiveAt(now)) {
                continue;
            }
            if (e.effect() == AclEntry.AclEffect.DENY) {
                aclDeny = true;
            } else {
                aclAllow = true;
            }
        }
        // 显式拒绝优先
        if (aclDeny) {
            return AuthorizationResult.deny(AuthorizationStatus.DENIED,
                    ReasonCode.RESOURCE_SCOPE_DENIED, epoch);
        }

        // 3) 角色/直接授权（权限码集合）或资源 ACL 显式 ALLOW
        boolean granted = grantedPermissions.contains(action.value());
        if (granted || aclAllow) {
            return AuthorizationResult.allow(epoch);
        }

        // 4) 默认拒绝
        return AuthorizationResult.deny(ReasonCode.PERMISSION_DENIED, epoch);
    }
}