package com.example.platform.tenant.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;
import java.util.List;

/**
 * sys_tenant MyBatis Mapper（Infrastructure 层）。
 *
 * <p>表所有权：仅操作本模块拥有的 {@code sys_tenant}（ARCH-002 §7.2）。
 * SQL 全部参数化（#{}），拒绝字符串拼接（ARCH-002 §7.3）。
 */
@Mapper
public interface TenantMapper {

    @Select("SELECT COUNT(*) FROM sys_tenant WHERE code = #{code}")
    long countByCode(@Param("code") String code);

    @Select("SELECT "
            + "id, code, name, contact_name, contact_email, tenant_type, default_timezone, "
            + "created_by, status, policy_json::text AS policy_json, authorization_epoch, "
            + "created_at, updated_at, row_version "
            + "FROM sys_tenant WHERE id = #{id}")
    TenantRow findById(@Param("id") long id);

    @Select("SELECT "
            + "id, code, name, contact_name, contact_email, tenant_type, default_timezone, "
            + "created_by, status, policy_json::text AS policy_json, authorization_epoch, "
            + "created_at, updated_at, row_version "
            + "FROM sys_tenant WHERE code = #{code}")
    TenantRow findByCode(@Param("code") String code);

    /** 列出业务租户（不含 id=0 平台系统租户 __SYSTEM__）。 */
    @Select("SELECT "
            + "id, code, name, contact_name, contact_email, tenant_type, default_timezone, "
            + "created_by, status, policy_json::text AS policy_json, authorization_epoch, "
            + "created_at, updated_at, row_version "
            + "FROM sys_tenant WHERE id <> 0 ORDER BY id LIMIT #{limit} OFFSET #{offset}")
    List<TenantRow> findAll(@Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT COUNT(*) FROM sys_tenant WHERE id <> 0")
    long count();

    @Insert("INSERT INTO sys_tenant (code, name, contact_name, contact_email, tenant_type, "
            + "default_timezone, created_by, status, policy_json) "
            + "VALUES (#{code}, #{name}, #{contactName}, #{contactEmail}, #{tenantType}, "
            + "#{defaultTimezone}, #{createdBy}, 'PENDING', CAST(#{policyJson} AS jsonb))")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insert(TenantInsert row);

    /** 行映射（下划线→驼峰由 mybatis map-underscore-to-camel-case 处理）。 */
    class TenantRow {
        private Long id;
        private String code;
        private String name;
        private String contactName;
        private String contactEmail;
        private String tenantType;
        private String defaultTimezone;
        private Long createdBy;
        private String status;
        private String policyJson;
        private Long authorizationEpoch;
        private Instant createdAt;
        private Instant updatedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getContactName() { return contactName; }
        public void setContactName(String contactName) { this.contactName = contactName; }
        public String getContactEmail() { return contactEmail; }
        public void setContactEmail(String contactEmail) { this.contactEmail = contactEmail; }
        public String getTenantType() { return tenantType; }
        public void setTenantType(String tenantType) { this.tenantType = tenantType; }
        public String getDefaultTimezone() { return defaultTimezone; }
        public void setDefaultTimezone(String defaultTimezone) { this.defaultTimezone = defaultTimezone; }
        public Long getCreatedBy() { return createdBy; }
        public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getPolicyJson() { return policyJson; }
        public void setPolicyJson(String policyJson) { this.policyJson = policyJson; }
        public Long getAuthorizationEpoch() { return authorizationEpoch; }
        public void setAuthorizationEpoch(Long authorizationEpoch) { this.authorizationEpoch = authorizationEpoch; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }

    /** 插入参数（id 由 Identity 生成后回填）。 */
    class TenantInsert {
        private Long id;
        private String code;
        private String name;
        private String contactName;
        private String contactEmail;
        private String tenantType;
        private String defaultTimezone;
        private Long createdBy;
        private String policyJson;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getContactName() { return contactName; }
        public void setContactName(String contactName) { this.contactName = contactName; }
        public String getContactEmail() { return contactEmail; }
        public void setContactEmail(String contactEmail) { this.contactEmail = contactEmail; }
        public String getTenantType() { return tenantType; }
        public void setTenantType(String tenantType) { this.tenantType = tenantType; }
        public String getDefaultTimezone() { return defaultTimezone; }
        public void setDefaultTimezone(String defaultTimezone) { this.defaultTimezone = defaultTimezone; }
        public Long getCreatedBy() { return createdBy; }
        public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
        public String getPolicyJson() { return policyJson; }
        public void setPolicyJson(String policyJson) { this.policyJson = policyJson; }
    }
}