package com.example.platform.model.infrastructure.provider;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * ai_api_key MyBatis Mapper（infrastructure；表所有权 model）。
 */
@Mapper
public interface ApiKeyMapper {

    @Insert("INSERT INTO ai_api_key "
            + "(id, tenant_id, provider_id, key_name, purpose, ciphertext, nonce, wrapped_dek, "
            + "kek_version, encryption_algorithm, fingerprint, masked_value, status, expires_at, "
            + "created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{providerId}, #{keyName}, #{purpose}, #{ciphertext}, "
            + "#{nonce}, #{wrappedDek}, #{kekVersion}, #{encryptionAlgorithm}, #{fingerprint}, "
            + "#{maskedValue}, #{status}, #{expiresAt}, #{createdAt}, #{createdAt}, 0)")
    int insert(ApiKeyRow row);

    @Select("SELECT id, tenant_id, provider_id, key_name, purpose, ciphertext, nonce, wrapped_dek, "
            + "kek_version, encryption_algorithm, fingerprint, masked_value, status, expires_at, "
            + "created_at, row_version FROM ai_api_key "
            + "WHERE tenant_id = #{tenantId} AND id = #{apiKeyId}")
    ApiKeyRow findById(@Param("tenantId") long tenantId, @Param("apiKeyId") long apiKeyId);

    @Select("SELECT id, tenant_id, provider_id, key_name, purpose, ciphertext, nonce, wrapped_dek, "
            + "kek_version, encryption_algorithm, fingerprint, masked_value, status, expires_at, "
            + "created_at, row_version FROM ai_api_key "
            + "WHERE tenant_id = #{tenantId} AND provider_id = #{providerId} ORDER BY id DESC")
    List<ApiKeyRow> listByProvider(@Param("tenantId") long tenantId,
                                   @Param("providerId") long providerId);

    @Select("SELECT id, tenant_id, provider_id, key_name, purpose, ciphertext, nonce, wrapped_dek, "
            + "kek_version, encryption_algorithm, fingerprint, masked_value, status, expires_at, "
            + "created_at, row_version FROM ai_api_key "
            + "WHERE tenant_id = #{tenantId} AND provider_id = #{providerId} AND status = 'ACTIVE' "
            + "AND purpose IN (#{purpose}, 'GENERAL') "
            + "ORDER BY CASE WHEN purpose = #{purpose} THEN 0 ELSE 1 END, id LIMIT 1")
    ApiKeyRow findActive(@Param("tenantId") long tenantId, @Param("providerId") long providerId,
                         @Param("purpose") String purpose);

    @Update("UPDATE ai_api_key SET status = #{status}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{apiKeyId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateStatus(@Param("tenantId") long tenantId, @Param("apiKeyId") long apiKeyId,
                     @Param("status") String status,
                     @Param("expectedRowVersion") long expectedRowVersion);

    /** ai_api_key 行。 */
    class ApiKeyRow {
        private Long id;
        private Long tenantId;
        private Long providerId;
        private String keyName;
        private String purpose;
        private byte[] ciphertext;
        private byte[] nonce;
        private byte[] wrappedDek;
        private String kekVersion;
        private String encryptionAlgorithm;
        private String fingerprint;
        private String maskedValue;
        private String status;
        private Instant expiresAt;
        private Instant createdAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getProviderId() { return providerId; }
        public void setProviderId(Long providerId) { this.providerId = providerId; }
        public String getKeyName() { return keyName; }
        public void setKeyName(String keyName) { this.keyName = keyName; }
        public String getPurpose() { return purpose; }
        public void setPurpose(String purpose) { this.purpose = purpose; }
        public byte[] getCiphertext() { return ciphertext; }
        public void setCiphertext(byte[] ciphertext) { this.ciphertext = ciphertext; }
        public byte[] getNonce() { return nonce; }
        public void setNonce(byte[] nonce) { this.nonce = nonce; }
        public byte[] getWrappedDek() { return wrappedDek; }
        public void setWrappedDek(byte[] wrappedDek) { this.wrappedDek = wrappedDek; }
        public String getKekVersion() { return kekVersion; }
        public void setKekVersion(String kekVersion) { this.kekVersion = kekVersion; }
        public String getEncryptionAlgorithm() { return encryptionAlgorithm; }
        public void setEncryptionAlgorithm(String encryptionAlgorithm) { this.encryptionAlgorithm = encryptionAlgorithm; }
        public String getFingerprint() { return fingerprint; }
        public void setFingerprint(String fingerprint) { this.fingerprint = fingerprint; }
        public String getMaskedValue() { return maskedValue; }
        public void setMaskedValue(String maskedValue) { this.maskedValue = maskedValue; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getExpiresAt() { return expiresAt; }
        public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }
}