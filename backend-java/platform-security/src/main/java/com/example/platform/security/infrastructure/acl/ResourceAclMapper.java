package com.example.platform.security.infrastructure.acl;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * sys_resource_acl 管理 Mapper（Infrastructure 层）。
 *
 * <p>表所有权 Security（ARCH-006 §8.2 多态 ACL）。SQL 全部参数化。
 */
@Mapper
public interface ResourceAclMapper {

    @Select("SELECT id, resource_type, resource_id, subject_type, subject_id, permission_code, "
            + "effect, status, valid_from, valid_until, row_version "
            + "FROM sys_resource_acl WHERE tenant_id = #{tenantId} "
            + "AND resource_type = #{resourceType} AND resource_id = #{resourceId} ORDER BY id")
    List<Row> list(@Param("tenantId") long tenantId,
                   @Param("resourceType") String resourceType,
                   @Param("resourceId") String resourceId);

    @Delete("DELETE FROM sys_resource_acl WHERE tenant_id = #{tenantId} AND id = #{id}")
    int deleteById(@Param("tenantId") long tenantId, @Param("id") long id);

    @Insert("INSERT INTO sys_resource_acl "
            + "(tenant_id, resource_type, resource_id, subject_type, subject_id, permission_code, "
            + "effect, status, valid_from, valid_until, created_by) "
            + "VALUES (#{tenantId}, #{resourceType}, #{resourceId}, #{subjectType}, #{subjectId}, "
            + "#{permissionCode}, #{effect}, #{status}, #{validFrom}, #{validUntil}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insert(Row row);

    @Update("UPDATE sys_resource_acl SET effect = #{effect}, status = #{status}, "
            + "valid_from = #{validFrom}, valid_until = #{validUntil}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{id}")
    int update(@Param("tenantId") long tenantId, @Param("id") long id,
               @Param("effect") String effect, @Param("status") String status,
               @Param("validFrom") Instant validFrom, @Param("validUntil") Instant validUntil);

    @Select("SELECT count(*) FROM sys_tenant_member WHERE tenant_id = #{tenantId} "
            + "AND user_id = #{userId} AND status = 'ACTIVE'")
    int countTenantMember(@Param("tenantId") long tenantId, @Param("userId") long userId);

    @Select("SELECT count(*) FROM sys_role WHERE tenant_id = #{tenantId} AND id = #{roleId} "
            + "AND status = 'ACTIVE'")
    int countRole(@Param("tenantId") long tenantId, @Param("roleId") long roleId);

    @Update("UPDATE sys_tenant SET authorization_epoch = authorization_epoch + 1 "
            + "WHERE id = #{tenantId}")
    int bumpTenantAuthorizationEpoch(@Param("tenantId") long tenantId);

    @Update("UPDATE sys_user SET auth_epoch = auth_epoch + 1 "
            + "WHERE id IN (SELECT subject_id FROM sys_resource_acl "
            + "WHERE tenant_id = #{tenantId} AND resource_type = #{resourceType} "
            + "AND resource_id = #{resourceId} AND subject_type = 'USER')")
    int bumpDirectUserAuthEpoch(@Param("tenantId") long tenantId,
                                @Param("resourceType") String resourceType,
                                @Param("resourceId") String resourceId);

    @Update("UPDATE sys_user SET auth_epoch = auth_epoch + 1 "
            + "WHERE id IN (SELECT ur.user_id FROM sys_user_role ur "
            + "JOIN sys_resource_acl a ON a.subject_type = 'ROLE' AND a.subject_id = ur.role_id "
            + "WHERE a.tenant_id = #{tenantId} AND a.resource_type = #{resourceType} "
            + "AND a.resource_id = #{resourceId} AND ur.tenant_id = #{tenantId})")
    int bumpRoleMemberAuthEpoch(@Param("tenantId") long tenantId,
                                @Param("resourceType") String resourceType,
                                @Param("resourceId") String resourceId);

    /** sys_resource_acl 行（插入时 id 回填）。 */
    class Row {
        private Long id;
        private Long tenantId;
        private String resourceType;
        private String resourceId;
        private String subjectType;
        private Long subjectId;
        private String permissionCode;
        private String effect;
        private String status;
        private Instant validFrom;
        private Instant validUntil;
        private Long createdBy;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getResourceType() { return resourceType; }
        public void setResourceType(String resourceType) { this.resourceType = resourceType; }
        public String getResourceId() { return resourceId; }
        public void setResourceId(String resourceId) { this.resourceId = resourceId; }
        public String getSubjectType() { return subjectType; }
        public void setSubjectType(String subjectType) { this.subjectType = subjectType; }
        public Long getSubjectId() { return subjectId; }
        public void setSubjectId(Long subjectId) { this.subjectId = subjectId; }
        public String getPermissionCode() { return permissionCode; }
        public void setPermissionCode(String permissionCode) { this.permissionCode = permissionCode; }
        public String getEffect() { return effect; }
        public void setEffect(String effect) { this.effect = effect; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getValidFrom() { return validFrom; }
        public void setValidFrom(Instant validFrom) { this.validFrom = validFrom; }
        public Instant getValidUntil() { return validUntil; }
        public void setValidUntil(Instant validUntil) { this.validUntil = validUntil; }
        public Long getCreatedBy() { return createdBy; }
        public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }
}