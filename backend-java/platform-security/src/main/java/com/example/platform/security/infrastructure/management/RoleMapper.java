package com.example.platform.security.infrastructure.management;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * sys_role / sys_role_permission 管理 Mapper（角色 CRUD 与权限授予）。
 *
 * <p>表所有权 Security。SQL 全部参数化。
 */
@Mapper
public interface RoleMapper {

    @Select("SELECT count(*) FROM sys_role WHERE tenant_id = #{tenantId} AND code = #{code}")
    int countByCode(@Param("tenantId") long tenantId, @Param("code") String code);

    @Select("SELECT id, code, name, description, status, is_system "
            + "FROM sys_role WHERE tenant_id = #{tenantId} AND id = #{roleId}")
    RoleRow findById(@Param("tenantId") long tenantId, @Param("roleId") long roleId);

    @Select("SELECT id, code, name, description, status, is_system FROM sys_role "
            + "WHERE tenant_id = #{tenantId} ORDER BY id LIMIT #{limit} OFFSET #{offset}")
    List<RoleRow> list(@Param("tenantId") long tenantId,
                       @Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT count(*) FROM sys_role WHERE tenant_id = #{tenantId}")
    long count(@Param("tenantId") long tenantId);

    @Insert("INSERT INTO sys_role (tenant_id, code, name, description, status, is_system) "
            + "VALUES (#{tenantId}, #{code}, #{name}, #{description}, 'ACTIVE', FALSE)")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insert(RoleRow row);

    @Select("SELECT p.code FROM sys_role_permission rp "
            + "JOIN sys_permission p ON p.tenant_id = rp.tenant_id AND p.id = rp.permission_id "
            + "WHERE rp.tenant_id = #{tenantId} AND rp.role_id = #{roleId} "
            + "AND p.status = 'ACTIVE' ORDER BY p.code")
    List<String> listPermissions(@Param("tenantId") long tenantId, @Param("roleId") long roleId);

    @Select("SELECT count(*) FROM sys_permission WHERE tenant_id = #{tenantId} "
            + "AND code = #{code} AND status = 'ACTIVE'")
    int countPermission(@Param("tenantId") long tenantId, @Param("code") String code);

    @Insert("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) "
            + "SELECT p.tenant_id, #{roleId}, p.id FROM sys_permission p "
            + "WHERE p.tenant_id = #{tenantId} AND p.code = #{code} AND p.status = 'ACTIVE' "
            + "ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING")
    int grantPermission(@Param("tenantId") long tenantId, @Param("roleId") long roleId,
                        @Param("code") String code);

    @Delete("DELETE FROM sys_role_permission rp USING sys_permission p "
            + "WHERE rp.tenant_id = #{tenantId} AND rp.role_id = #{roleId} "
            + "AND p.tenant_id = rp.tenant_id AND p.id = rp.permission_id AND p.code = #{code}")
    int revokePermission(@Param("tenantId") long tenantId, @Param("roleId") long roleId,
                         @Param("code") String code);

    /** sys_role 行（插入时 id 回填）。 */
    class RoleRow {
        private Long id;
        private Long tenantId;
        private String code;
        private String name;
        private String description;
        private String status;
        private Boolean isSystem;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Boolean getIsSystem() { return isSystem; }
        public void setIsSystem(Boolean isSystem) { this.isSystem = isSystem; }
    }
}