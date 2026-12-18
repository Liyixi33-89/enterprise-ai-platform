package com.example.platform.security.domain;

import java.util.List;
import java.util.Optional;

/**
 * 认证与权限加载端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权（ARCH-002 §7.2）：Security 拥有 sys_user / sys_tenant_member / sys_role /
 * sys_user_role / sys_permission / sys_role_permission。
 */
public interface SecurityRepository {

    /** 按登录名（忽略大小写）找全局用户。 */
    Optional<UserAccount> findUserByUsername(String username);

    /** 按用户 ID 找全局用户（令牌校验时重新加载状态/epoch）。 */
    Optional<UserAccount> findUserById(long userId);

    /** 用户可用的租户成员关系（JOIN sys_tenant 取租户状态与 authorization_epoch）。 */
    List<Membership> listMemberships(long userId);

    /** 用户在指定租户内的角色（sys_user_role JOIN sys_role）。 */
    List<RoleAssignment> listRoles(long tenantId, long userId);

    /** 角色对应的权限码集合（sys_role_permission JOIN sys_permission，仅 ACTIVE 角色与权限）。 */
    List<String> listPermissions(long tenantId, List<Long> roleIds);

    /** 记录最近登录时间（sys_user.last_login_at）。 */
    void touchLastLogin(long userId);

    /** 主体当前 authEpoch（sys_user.auth_epoch）；不存在 → empty。 */
    Optional<Long> findAuthEpoch(long userId);
}