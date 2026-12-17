package com.example.platform.security.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * 资源 ACL 条目（AUTH-SPEC-001 §8；sys_resource_acl）。
 *
 * <p>字段对齐 database/platform_db/ddl/02_sys_authorization.sql 的 sys_resource_acl：
 * subjectType（USER/ROLE）/ subjectId / permissionCode / effect（ALLOW/DENY）/
 * status（ACTIVE/DISABLED）/ validFrom / validUntil。
 *
 * <p>语义：{@code DENY} 优先于 {@code ALLOW}（显式拒绝优先，AUTH-SPEC-001 §7.3）；
 * {@code status=DISABLED} 或超出有效期（valid_from/valid_until）的条目视为**不存在**。
 */
public record AclEntry(
        String resourceType,
        String resourceId,
        long tenantId,
        AclSubjectType subjectType,
        long subjectId,
        String permissionCode,
        AclEffect effect,
        AclStatus status,
        Instant validFrom,
        Instant validUntil) {

    public enum AclSubjectType {USER, ROLE}

    public enum AclEffect {ALLOW, DENY}

    public enum AclStatus {ACTIVE, DISABLED}

    public AclEntry {
        Objects.requireNonNull(resourceType, "resourceType");
        Objects.requireNonNull(resourceId, "resourceId");
        Objects.requireNonNull(subjectType, "subjectType");
        Objects.requireNonNull(permissionCode, "permissionCode");
        Objects.requireNonNull(effect, "effect");
        Objects.requireNonNull(status, "status");
        if (validFrom != null && validUntil != null && !validUntil.isAfter(validFrom)) {
            throw new IllegalArgumentException("validUntil must be after validFrom");
        }
    }

    /** 条目在该时刻是否有效：ACTIVE 且落在 [validFrom, validUntil) 内。 */
    public boolean effectiveAt(Instant now) {
        if (status != AclStatus.ACTIVE) {
            return false;
        }
        if (validFrom != null && now.isBefore(validFrom)) {
            return false;
        }
        return validUntil == null || now.isBefore(validUntil);
    }

    /** 条目是否命中该主体：USER 比 userId；ROLE 比主体的 roleIds。 */
    public boolean subjectMatches(SecurityPrincipal principal) {
        if (subjectType == AclSubjectType.USER) {
            return principal.userId() == subjectId;
        }
        return principal.hasRoleId(subjectId);
    }
}