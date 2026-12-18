package com.example.platform.security.infrastructure.delegation;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;

/**
 * auth_delegation_issuance / auth_delegation_revocation MyBatis Mapper。
 *
 * <p>表所有权：Security（ARCH-002 §7.2）。SQL 全部参数化。
 */
@Mapper
public interface DelegationMapper {

    @Insert("INSERT INTO auth_delegation_issuance "
            + "(tenant_id, user_id, jti_hash, audience, run_id, manifest_hash, "
            + "actions_json, resources_json, auth_epoch_snapshot, tenant_epoch_snapshot, "
            + "issued_at, expires_at, status) "
            + "VALUES (#{tenantId}, #{userId}, #{jtiHash}, #{audience}, #{runId}, #{manifestHash}, "
            + "CAST(#{actionsJson} AS jsonb), CAST(#{resourcesJson} AS jsonb), "
            + "#{authEpochSnapshot}, #{tenantEpochSnapshot}, #{issuedAt}, #{expiresAt}, 'ACTIVE')")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insert(DelegationInsertRow row);

    @Select("SELECT id, tenant_id, user_id, audience, run_id, manifest_hash, "
            + "auth_epoch_snapshot, tenant_epoch_snapshot, "
            + "extract(epoch from issued_at)::bigint AS issued_epoch, "
            + "extract(epoch from expires_at)::bigint AS expires_epoch, status "
            + "FROM auth_delegation_issuance WHERE jti_hash = #{jtiHash}")
    DelegationRow findByJtiHash(@Param("jtiHash") byte[] jtiHash);

    @Select("SELECT jti_hash FROM auth_delegation_issuance "
            + "WHERE tenant_id = #{tenantId} AND id = #{id}")
    byte[] findJtiHash(@Param("tenantId") long tenantId, @Param("id") long id);

    @Update("UPDATE auth_delegation_issuance SET status = 'REVOKED' "
            + "WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'ACTIVE'")
    int revoke(@Param("tenantId") long tenantId, @Param("id") long id);

    @Select("SELECT count(*) FROM auth_delegation_revocation WHERE tenant_id = #{tenantId} AND issuance_id = #{id}")
    int countRevocation(@Param("tenantId") long tenantId, @Param("id") long id);

    @Insert("INSERT INTO auth_delegation_revocation "
            + "(tenant_id, issuance_id, jti_hash, revoke_reason, retain_until) "
            + "VALUES (#{tenantId}, #{issuanceId}, #{jtiHash}, #{reason}, #{retainUntil})")
    int insertRevocation(@Param("tenantId") long tenantId,
                         @Param("issuanceId") long issuanceId,
                         @Param("jtiHash") byte[] jtiHash,
                         @Param("reason") String reason,
                         @Param("retainUntil") Instant retainUntil);

    /** 插入参数。 */
    class DelegationInsertRow {
        private Long id;
        private Long tenantId;
        private Long userId;
        private byte[] jtiHash;
        private String audience;
        private Long runId;
        private String manifestHash;
        private String actionsJson;
        private String resourcesJson;
        private Long authEpochSnapshot;
        private Long tenantEpochSnapshot;
        private Instant issuedAt;
        private Instant expiresAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getUserId() { return userId; }
        public void setUserId(Long userId) { this.userId = userId; }
        public byte[] getJtiHash() { return jtiHash; }
        public void setJtiHash(byte[] jtiHash) { this.jtiHash = jtiHash; }
        public String getAudience() { return audience; }
        public void setAudience(String audience) { this.audience = audience; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public String getManifestHash() { return manifestHash; }
        public void setManifestHash(String manifestHash) { this.manifestHash = manifestHash; }
        public String getActionsJson() { return actionsJson; }
        public void setActionsJson(String actionsJson) { this.actionsJson = actionsJson; }
        public String getResourcesJson() { return resourcesJson; }
        public void setResourcesJson(String resourcesJson) { this.resourcesJson = resourcesJson; }
        public Long getAuthEpochSnapshot() { return authEpochSnapshot; }
        public void setAuthEpochSnapshot(Long authEpochSnapshot) { this.authEpochSnapshot = authEpochSnapshot; }
        public Long getTenantEpochSnapshot() { return tenantEpochSnapshot; }
        public void setTenantEpochSnapshot(Long tenantEpochSnapshot) { this.tenantEpochSnapshot = tenantEpochSnapshot; }
        public Instant getIssuedAt() { return issuedAt; }
        public void setIssuedAt(Instant issuedAt) { this.issuedAt = issuedAt; }
        public Instant getExpiresAt() { return expiresAt; }
        public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    }

    /** 查询结果行。 */
    class DelegationRow {
        private Long id;
        private Long tenantId;
        private Long userId;
        private String audience;
        private Long runId;
        private String manifestHash;
        private Long authEpochSnapshot;
        private Long tenantEpochSnapshot;
        private Long issuedEpoch;
        private Long expiresEpoch;
        private String status;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getUserId() { return userId; }
        public void setUserId(Long userId) { this.userId = userId; }
        public String getAudience() { return audience; }
        public void setAudience(String audience) { this.audience = audience; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public String getManifestHash() { return manifestHash; }
        public void setManifestHash(String manifestHash) { this.manifestHash = manifestHash; }
        public Long getAuthEpochSnapshot() { return authEpochSnapshot; }
        public void setAuthEpochSnapshot(Long authEpochSnapshot) { this.authEpochSnapshot = authEpochSnapshot; }
        public Long getTenantEpochSnapshot() { return tenantEpochSnapshot; }
        public void setTenantEpochSnapshot(Long tenantEpochSnapshot) { this.tenantEpochSnapshot = tenantEpochSnapshot; }
        public Long getIssuedEpoch() { return issuedEpoch; }
        public void setIssuedEpoch(Long issuedEpoch) { this.issuedEpoch = issuedEpoch; }
        public Long getExpiresEpoch() { return expiresEpoch; }
        public void setExpiresEpoch(Long expiresEpoch) { this.expiresEpoch = expiresEpoch; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }
}