package com.example.platform.security.infrastructure.management;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * sys_user / sys_tenant_member / sys_user_role 管理 Mapper。
 *
 * <p>表所有权 Security。SQL 全部参数化。
 */
@Mapper
public interface UserMapper {

    @Select("SELECT count(*) FROM sys_user WHERE LOWER(username) = LOWER(#{username})")
    int countByUsername(@Param("username") String username);

    @Select("SELECT count(*) FROM sys_user WHERE email IS NOT NULL AND LOWER(email) = LOWER(#{email})")
    int countByEmail(@Param("email") String email);

    @Select("SELECT id, username, display_name, email, status FROM sys_user WHERE id = #{userId}")
    UserRow findById(@Param("userId") long userId);

    @Select("SELECT su.id AS user_id, su.username, su.display_name, su.email, tm.status "
            + "FROM sys_tenant_member tm JOIN sys_user su ON su.id = tm.user_id "
            + "WHERE tm.tenant_id = #{tenantId} AND tm.user_id = #{userId}")
    MemberRow findMember(@Param("tenantId") long tenantId, @Param("userId") long userId);

    @Insert("INSERT INTO sys_user (username, display_name, email, password_hash, status) "
            + "VALUES (#{username}, #{displayName}, #{email}, #{passwordHash}, 'ACTIVE')")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insertUser(UserRow row);

    @Insert("INSERT INTO sys_tenant_member (tenant_id, user_id, status) "
            + "VALUES (#{tenantId}, #{userId}, 'ACTIVE') "
            + "ON CONFLICT (tenant_id, user_id) DO UPDATE SET status = 'ACTIVE'")
    int insertMember(@Param("tenantId") long tenantId, @Param("userId") long userId);

    @Select("SELECT su.id AS user_id, su.username, su.display_name, su.email, tm.status "
            + "FROM sys_tenant_member tm JOIN sys_user su ON su.id = tm.user_id "
            + "WHERE tm.tenant_id = #{tenantId} ORDER BY tm.user_id LIMIT #{limit} OFFSET #{offset}")
    List<MemberRow> listMembers(@Param("tenantId") long tenantId,
                                @Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT count(*) FROM sys_tenant_member WHERE tenant_id = #{tenantId}")
    long countMembers(@Param("tenantId") long tenantId);

    @Select("SELECT r.code FROM sys_user_role ur "
            + "JOIN sys_role r ON r.tenant_id = ur.tenant_id AND r.id = ur.role_id "
            + "WHERE ur.tenant_id = #{tenantId} AND ur.user_id = #{userId} "
            + "AND r.status = 'ACTIVE' ORDER BY r.code")
    List<String> listRoleCodes(@Param("tenantId") long tenantId, @Param("userId") long userId);

    @Select("SELECT id FROM sys_role WHERE tenant_id = #{tenantId} AND code = #{code} "
            + "AND status = 'ACTIVE'")
    Long findRoleIdByCode(@Param("tenantId") long tenantId, @Param("code") String code);

    @Insert("INSERT INTO sys_user_role (tenant_id, user_id, role_id) "
            + "VALUES (#{tenantId}, #{userId}, #{roleId}) "
            + "ON CONFLICT (tenant_id, user_id, role_id) DO NOTHING")
    int bindRole(@Param("tenantId") long tenantId, @Param("userId") long userId,
                 @Param("roleId") long roleId);

    /** sys_user 行（插入时 id 回填）。 */
    class UserRow {
        private Long id;
        private String username;
        private String displayName;
        private String email;
        private String passwordHash;
        private String status;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getPasswordHash() { return passwordHash; }
        public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }

    /** 成员行（JOIN sys_user 资料）。 */
    class MemberRow {
        private Long userId;
        private String username;
        private String displayName;
        private String email;
        private String status;

        public Long getUserId() { return userId; }
        public void setUserId(Long userId) { this.userId = userId; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }
}