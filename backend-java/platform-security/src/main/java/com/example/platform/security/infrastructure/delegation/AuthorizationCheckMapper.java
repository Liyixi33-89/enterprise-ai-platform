package com.example.platform.security.infrastructure.delegation;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;
import java.util.List;

/**
 * 动态授权检查加载 Mapper（sys_user / sys_user_role / sys_role_permission / sys_resource_acl）。
 *
 * <p>表所有权 Security（ARCH-002 §7.2）。SQL 全部参数化。
 */
@Mapper
public interface AuthorizationCheckMapper {

    @Select("SELECT status FROM sys_user WHERE id = #{userId}")
    String findUserStatus(@Param("userId") long userId);

    @Select("SELECT auth_epoch FROM sys_user WHERE id = #{userId}")
    Long findAuthEpoch(@Param("userId") long userId);

    @Select("SELECT DISTINCT p.code FROM sys_user_role ur "
            + "JOIN sys_role r ON r.tenant_id = ur.tenant_id AND r.id = ur.role_id "
            + "JOIN sys_role_permission rp ON rp.tenant_id = ur.tenant_id AND rp.role_id = r.id "
            + "JOIN sys_permission p ON p.tenant_id = rp.tenant_id AND p.id = rp.permission_id "
            + "WHERE ur.tenant_id = #{tenantId} AND ur.user_id = #{userId} "
            + "AND r.status = 'ACTIVE' AND p.status = 'ACTIVE'")
    List<String> listEffectivePermissions(@Param("tenantId") long tenantId, @Param("userId") long userId);

    @Select("SELECT resource_type, resource_id, tenant_id, subject_type, subject_id, permission_code, "
            + "effect, status, valid_from, valid_until "
            + "FROM sys_resource_acl WHERE tenant_id = #{tenantId} "
            + "AND resource_type = #{resourceType} AND resource_id = #{resourceId} "
            + "AND status = 'ACTIVE'")
    List<AclRow> listAcl(@Param("tenantId") long tenantId,
                         @Param("resourceType") String resourceType,
                         @Param("resourceId") String resourceId);

    /** sys_resource_acl 行。 */
    class AclRow {
        private String resourceType;
        private String resourceId;
        private Long tenantId;
        private String subjectType;
        private Long subjectId;
        private String permissionCode;
        private String effect;
        private String status;
        private Instant validFrom;
        private Instant validUntil;

        public String getResourceType() { return resourceType; }
        public void setResourceType(String resourceType) { this.resourceType = resourceType; }
        public String getResourceId() { return resourceId; }
        public void setResourceId(String resourceId) { this.resourceId = resourceId; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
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
    }
}