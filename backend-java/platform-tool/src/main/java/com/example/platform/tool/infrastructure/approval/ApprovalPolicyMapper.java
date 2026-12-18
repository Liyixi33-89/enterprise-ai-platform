package com.example.platform.tool.infrastructure.approval;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * ai_approval_policy MyBatis Mapper（审批策略 CRUD）。
 *
 * <p>表所有权 Tool（ARCH-002 §7.2）。SQL 全部参数化。
 */
@Mapper
public interface ApprovalPolicyMapper {

    @Select("SELECT id, tenant_id, policy_code, policy_name, policy_version, risk_level, "
            + "approval_mode, approval_config::text AS approval_config, status, "
            + "effective_at, expired_at, row_version "
            + "FROM ai_approval_policy WHERE tenant_id = #{tenantId} AND id = #{policyId}")
    PolicyRow findById(@Param("tenantId") long tenantId, @Param("policyId") long policyId);

    @Select("SELECT id, tenant_id, policy_code, policy_name, policy_version, risk_level, "
            + "approval_mode, approval_config::text AS approval_config, status, "
            + "effective_at, expired_at, row_version "
            + "FROM ai_approval_policy WHERE tenant_id = #{tenantId} ORDER BY id "
            + "LIMIT #{limit} OFFSET #{offset}")
    List<PolicyRow> list(@Param("tenantId") long tenantId,
                         @Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_approval_policy WHERE tenant_id = #{tenantId}")
    long count(@Param("tenantId") long tenantId);

    @Select("SELECT id, tenant_id, policy_code, policy_name, policy_version, risk_level, "
            + "approval_mode, approval_config::text AS approval_config, status, "
            + "effective_at, expired_at, row_version "
            + "FROM ai_approval_policy WHERE tenant_id = #{tenantId} AND policy_code = #{code} "
            + "AND status = 'PUBLISHED' ORDER BY policy_version DESC LIMIT 1")
    PolicyRow findLatestPublished(@Param("tenantId") long tenantId, @Param("code") String code);

    @Select("SELECT COALESCE(MAX(policy_version), 0) FROM ai_approval_policy "
            + "WHERE tenant_id = #{tenantId} AND policy_code = #{code}")
    int maxVersion(@Param("tenantId") long tenantId, @Param("code") String code);

    @Insert("INSERT INTO ai_approval_policy "
            + "(id, tenant_id, policy_code, policy_name, policy_version, risk_level, "
            + "approval_mode, approval_config, status, effective_at, expired_at) "
            + "VALUES (#{id}, #{tenantId}, #{policyCode}, #{policyName}, #{policyVersion}, "
            + "#{riskLevel}, #{approvalMode}, CAST(#{approvalConfig} AS jsonb), #{status}, "
            + "#{effectiveAt}, #{expiredAt})")
    int insert(PolicyRow row);

    @Update("UPDATE ai_approval_policy SET status = #{newStatus}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{policyId} "
            + "AND status = #{expectedStatus}")
    int updateStatus(@Param("tenantId") long tenantId, @Param("policyId") long policyId,
                     @Param("expectedStatus") String expectedStatus,
                     @Param("newStatus") String newStatus);

    /** ai_approval_policy 行。 */
    class PolicyRow {
        private Long id;
        private Long tenantId;
        private String policyCode;
        private String policyName;
        private Integer policyVersion;
        private String riskLevel;
        private String approvalMode;
        private String approvalConfig;
        private String status;
        private Instant effectiveAt;
        private Instant expiredAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getPolicyCode() { return policyCode; }
        public void setPolicyCode(String policyCode) { this.policyCode = policyCode; }
        public String getPolicyName() { return policyName; }
        public void setPolicyName(String policyName) { this.policyName = policyName; }
        public Integer getPolicyVersion() { return policyVersion; }
        public void setPolicyVersion(Integer policyVersion) { this.policyVersion = policyVersion; }
        public String getRiskLevel() { return riskLevel; }
        public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }
        public String getApprovalMode() { return approvalMode; }
        public void setApprovalMode(String approvalMode) { this.approvalMode = approvalMode; }
        public String getApprovalConfig() { return approvalConfig; }
        public void setApprovalConfig(String approvalConfig) { this.approvalConfig = approvalConfig; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getEffectiveAt() { return effectiveAt; }
        public void setEffectiveAt(Instant effectiveAt) { this.effectiveAt = effectiveAt; }
        public Instant getExpiredAt() { return expiredAt; }
        public void setExpiredAt(Instant expiredAt) { this.expiredAt = expiredAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }
}