package com.example.platform.security.domain.acl;

import java.time.Instant;

/**
 * 设置资源 ACL 的条目入参（PUT body 的 entries[]）。
 *
 * <p>约束（DB-002 §6.3/§6.5/§6.6；AclEntry 同义）：
 * subjectType ∈ USER/ROLE；effect ∈ ALLOW/DENY；status ∈ ACTIVE/DISABLED；
 * validUntil > validFrom（两者都给时）。
 */
public record AclEntryCommand(
        String subjectType,
        long subjectId,
        String permissionCode,
        String effect,
        String status,
        Instant validFrom,
        Instant validUntil) {

    public AclEntryCommand {
        if (subjectType == null || !(subjectType.equals("USER") || subjectType.equals("ROLE"))) {
            throw new IllegalArgumentException("subjectType must be USER or ROLE");
        }
        if (subjectId <= 0) {
            throw new IllegalArgumentException("subjectId must be > 0");
        }
        if (permissionCode == null || permissionCode.isBlank()) {
            throw new IllegalArgumentException("permissionCode must not be blank");
        }
        if (effect == null || !(effect.equals("ALLOW") || effect.equals("DENY"))) {
            throw new IllegalArgumentException("effect must be ALLOW or DENY");
        }
        String normalizedStatus = status == null ? "ACTIVE" : status;
        if (!(normalizedStatus.equals("ACTIVE") || normalizedStatus.equals("DISABLED"))) {
            throw new IllegalArgumentException("status must be ACTIVE or DISABLED");
        }
        if (validFrom != null && validUntil != null && !validUntil.isAfter(validFrom)) {
            throw new IllegalArgumentException("validUntil must be after validFrom");
        }
    }

    /** 去重键：同租户同资源同主体同权限码只能有一条绑定（uk_sys_resource_acl_binding）。 */
    public String bindingKey() {
        return subjectType + ":" + subjectId + ":" + permissionCode;
    }

    public String normalizedStatus() {
        return status == null ? "ACTIVE" : status;
    }
}