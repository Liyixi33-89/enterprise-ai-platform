package com.example.platform.security.domain.acl;

import java.time.Instant;

/**
 * 资源 ACL 持久化视图（sys_resource_acl 行）。
 *
 * <p>字段对齐 database/platform_db/ddl/02_sys_authorization.sql：
 * id / subject_type / subject_id / permission_code / effect / status /
 * valid_from / valid_until / row_version。
 */
public record ResourceAclEntry(
        long id,
        String resourceType,
        String resourceId,
        String subjectType,
        long subjectId,
        String permissionCode,
        String effect,
        String status,
        Instant validFrom,
        Instant validUntil,
        long rowVersion) {
}