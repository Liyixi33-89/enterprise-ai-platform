package com.example.platform.security.domain.management;

import java.util.List;
import java.util.Optional;

/**
 * 用户管理端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权 Security（sys_user / sys_tenant_member / sys_user_role；ARCH-002 §7.2）。
 * 依据：PRD-01 §4.1「用户管理｜用户创建、资料、账号状态｜P0」；DEC-DB-003（全局身份 sys_user
 * 与租户成员关系 sys_tenant_member 拆表）。
 */
public interface UserRepository {

    /** 用户名（忽略大小写）是否已存在（全局唯一）。 */
    boolean existsByUsername(String username);

    /** 邮箱（忽略大小写，非空）是否已存在（全局唯一）。 */
    boolean existsByEmail(String email);

    /** 全局用户是否已存在（按 id）。 */
    Optional<UserView> findById(long userId);

    /** 用户在指定租户的成员关系。 */
    Optional<MemberView> findMember(long tenantId, long userId);

    /** 插入全局用户（password_hash 必填），返回主键。 */
    long insertUser(UserInsert insertion);

    /** 建立租户成员关系（ACTIVE）。 */
    void insertMember(long tenantId, long userId);

    /** 列出租户内成员（JOIN sys_user）。 */
    List<MemberView> listMembers(long tenantId, int limit, int offset);

    long countMembers(long tenantId);

    /** 成员角色码集合。 */
    List<String> listRoleCodes(long tenantId, long userId);

    /** 租户内按角色码找角色 id。 */
    Optional<Long> findRoleIdByCode(long tenantId, String code);

    /** 绑定用户角色（幂等）。 */
    int bindRole(long tenantId, long userId, long roleId);

    /** 用户成员视图（含全局用户资料）。 */
    record UserView(long userId, String username, String displayName, String email, String status) {
    }

    /** 成员视图（租户内）。 */
    record MemberView(long userId, String username, String displayName, String email, String status) {
    }

    /** 插入参数。 */
    record UserInsert(String username, String displayName, String email, String passwordHash) {
    }
}