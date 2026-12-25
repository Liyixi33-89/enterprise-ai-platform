package com.example.platform.model.infrastructure.secret;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;

/**
 * 秘密租约所需的 Provider / Model / ApiKey / Delegation 查询 Mapper。
 *
 * <p>表所有权：model（ai_provider_config / ai_model_config / ai_model_version / ai_api_key）；
 * 只读查询 auth_delegation_issuance（security）。
 */
@Mapper
public interface SecretLeaseMapper {

    @Select("SELECT id, code, status, base_url, api_protocol FROM ai_provider_config "
            + "WHERE tenant_id = #{tenantId} AND id = #{providerId}")
    ProviderRow findProvider(@Param("tenantId") long tenantId, @Param("providerId") long providerId);

    @Select("SELECT mv.id, mv.model_id, m.provider_id, mv.status "
            + "FROM ai_model_version mv JOIN ai_model_config m "
            + "ON m.tenant_id = mv.tenant_id AND m.id = mv.model_id "
            + "WHERE mv.tenant_id = #{tenantId} AND mv.id = #{modelVersionId}")
    ModelVersionRow findModelVersion(@Param("tenantId") long tenantId,
                                     @Param("modelVersionId") long modelVersionId);

    @Select("SELECT id, status, purpose, ciphertext, nonce, wrapped_dek, kek_version, "
            + "encryption_algorithm FROM ai_api_key "
            + "WHERE tenant_id = #{tenantId} AND provider_id = #{providerId} "
            + "AND status = 'ACTIVE' AND purpose IN (#{purpose}, 'GENERAL') "
            + "ORDER BY CASE WHEN purpose = #{purpose} THEN 0 ELSE 1 END, id LIMIT 1")
    ApiKeyRow findActiveApiKey(@Param("tenantId") long tenantId,
                               @Param("providerId") long providerId,
                               @Param("purpose") String purpose);

    @Select("SELECT count(*) FROM auth_delegation_issuance "
            + "WHERE tenant_id = #{tenantId} AND run_id = #{runId} AND jti_hash = #{jtiHash} "
            + "AND status = 'ACTIVE' AND expires_at > #{now}")
    int countValidDelegation(@Param("tenantId") long tenantId, @Param("runId") long runId,
                             @Param("jtiHash") byte[] jtiHash, @Param("now") Instant now);

    /** Provider 行。 */
    class ProviderRow {
        private Long id;
        private String code;
        private String status;
        private String baseUrl;
        private String apiProtocol;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getApiProtocol() { return apiProtocol; }
        public void setApiProtocol(String apiProtocol) { this.apiProtocol = apiProtocol; }
    }

    /** Model Version 行。 */
    class ModelVersionRow {
        private Long id;
        private Long modelId;
        private Long providerId;
        private String status;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getModelId() { return modelId; }
        public void setModelId(Long modelId) { this.modelId = modelId; }
        public Long getProviderId() { return providerId; }
        public void setProviderId(Long providerId) { this.providerId = providerId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }

    /** ApiKey 行。 */
    class ApiKeyRow {
        private Long id;
        private String status;
        private String purpose;
        private byte[] ciphertext;
        private byte[] nonce;
        private byte[] wrappedDek;
        private String kekVersion;
        private String encryptionAlgorithm;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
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
    }
}