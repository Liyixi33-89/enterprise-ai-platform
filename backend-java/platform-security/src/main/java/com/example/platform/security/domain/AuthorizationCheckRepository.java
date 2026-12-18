package com.example.platform.security.domain;

import java.util.List;
import java.util.Optional;

/**
 * 动态授权检查所需的加载端口（ACL / 用户状态 / 权限）。
 *
 * <p>表所有权 Security：sys_resource_acl / sys_user / sys_user_role / sys_role_permission。
 */
public interface AuthorizationCheckRepository {

    /** 用户当前状态（ACTIVE / DISABLED / LOCKED）；不存在 → empty。 */
    Optional<String> findUserStatus(long userId);

    /** 主体在租户内的当前权限码（角色 → 权限，仅 ACTIVE）。 */
    List<String> listEffectivePermissions(long tenantId, long userId);

    /** 目标资源的 ACL 条目（含显式 DENY / ALLOW / 有效期）。 */
    List<AclEntry> listAcl(long tenantId, String resourceType, String resourceId);

    /** 主体当前 authEpoch（sys_user.auth_epoch）；不存在 → empty。 */
    Optional<Long> findAuthEpoch(long userId);
}