package com.example.platform.security.infrastructure;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 认证/权限加载 MyBatis Mapper（Infrastructure 层）。
 *
 * <p>表所有权（ARCH-002 §7.2）：sys_user / sys_tenant_member / sys_tenant / sys_role /
 * sys_user_role / sys_permission / sys_role_permission。
 *
 * <p>⚠️ 所有查询按 tenant_id 约束（除全局用户表 sys_user）；全部参数化，无字符串拼接。
 */
@Mapper
public interface SecurityMapper {

    @Select("SELECT id, username, status, auth_epoch, password_hash "
            + "FROM sys_user WHERE LOWER(username) = LOWER(#{username})")
    UserRow findUserByUsername(@Param("username") String username);

    @Select("SELECT id, username, status, auth_epoch, password_hash "
            + "FROM sys_user WHERE id = #{userId}")
    UserRow findUserById(@Param("userId") long userId);

    @Select("SELECT tm.tenant_id, t.code AS tenant_code, tm.status AS member_status, "
            + "t.status AS tenant_status, t.authorization_epoch "
            + "FROM sys_tenant_member tm JOIN sys_tenant t ON t.id = tm.tenant_id "
            + "WHERE tm.user_id = #{userId} ORDER BY tm.tenant_id")
    List<MembershipRow> listMemberships(@Param("userId") long userId);

    @Select("SELECT r.id AS role_id, r.code "
            + "FROM sys_user_role ur JOIN sys_role r "
            + "ON r.tenant_id = ur.tenant_id AND r.id = ur.role_id "
            + "WHERE ur.tenant_id = #{tenantId} AND ur.user_id = #{userId} "
            + "AND r.status = 'ACTIVE' ORDER BY r.id")
    List<RoleRow> listRoles(@Param("tenantId") long tenantId, @Param("userId") long userId);

    /**
     * 角色权限码集合（仅 ACTIVE 角色 + ACTIVE 权限）。
     *
     * <p>租户自己的权限目录（tenant_id = 租户）与平台内置动作模板（tenant_id = 0）都被视为有效；
     * 角色权限绑定本身必须在同租户（sys_role_permission 的复合 FK 保证）。
     */
    @Select("<script>"
            + "SELECT DISTINCT p.code FROM sys_role_permission rp "
            + "JOIN sys_permission p ON p.tenant_id = rp.tenant_id AND p.id = rp.permission_id "
            + "WHERE rp.tenant_id = #{tenantId} AND p.status = 'ACTIVE' "
            + "AND rp.role_id IN "
            + "<foreach collection='roleIds' item='rid' open='(' separator=',' close=')'>#{rid}</foreach>"
            + " ORDER BY p.code"
            + "</script>")
    List<String> listPermissions(@Param("tenantId") long tenantId,
                                 @Param("roleIds") List<Long> roleIds);

    @Update("UPDATE sys_user SET last_login_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP "
            + "WHERE id = #{userId}")
    int touchLastLogin(@Param("userId") long userId);

    @Select("SELECT auth_epoch FROM sys_user WHERE id = #{userId}")
    Long findAuthEpoch(@Param("userId") long userId);

    /** sys_user 行。 */
    class UserRow {
        private Long id;
        private String username;
        private String status;
        private Long authEpoch;
        private String passwordHash;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Long getAuthEpoch() { return authEpoch; }
        public void setAuthEpoch(Long authEpoch) { this.authEpoch = authEpoch; }
        public String getPasswordHash() { return passwordHash; }
        public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    }

    /** 成员关系 + 租户状态行。 */
    class MembershipRow {
        private Long tenantId;
        private String tenantCode;
        private String memberStatus;
        private String tenantStatus;
        private Long authorizationEpoch;

        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getTenantCode() { return tenantCode; }
        public void setTenantCode(String tenantCode) { this.tenantCode = tenantCode; }
        public String getMemberStatus() { return memberStatus; }
        public void setMemberStatus(String memberStatus) { this.memberStatus = memberStatus; }
        public String getTenantStatus() { return tenantStatus; }
        public void setTenantStatus(String tenantStatus) { this.tenantStatus = tenantStatus; }
        public Long getAuthorizationEpoch() { return authorizationEpoch; }
        public void setAuthorizationEpoch(Long authorizationEpoch) { this.authorizationEpoch = authorizationEpoch; }
    }

    /** 角色行。 */
    class RoleRow {
        private Long roleId;
        private String code;

        public Long getRoleId() { return roleId; }
        public void setRoleId(Long roleId) { this.roleId = roleId; }
        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
    }
}