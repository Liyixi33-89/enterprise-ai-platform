package com.example.platform.model.domain.secret;

import java.util.Optional;

/**
 * 秘密租约所需的 Provider/Model/Key 加载端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：model 模块拥有 ai_provider_config / ai_model_config / ai_model_version / ai_api_key
 * （ARCH-002 §7.2）；另需查询 auth_delegation_issuance（只读校验 jti 是否有效）。
 */
public interface SecretLeaseRepository {

    /** Provider 是否存在且 ACTIVE（同租户）。 */
    Optional<ProviderView> findActiveProvider(long tenantId, long providerId);

    /** Model Version 是否存在且属于该 Provider（同租户）。 */
    Optional<ModelVersionView> findModelVersion(long tenantId, long modelVersionId);

    /** Provider 下指定用途的 ACTIVE Key（优先精确 purpose，否则 GENERAL）。 */
    Optional<ApiKeyView> findActiveApiKey(long tenantId, long providerId, String keyPurpose);

    /** Delegation jti 是否有效（同租户、同 run、ACTIVE 且未过期；jti_hash = SHA-256(jti)）。 */
    boolean isDelegationValid(long tenantId, long runId, byte[] jtiHash);

    /** Provider 视图。 */
    record ProviderView(long id, String code, String status, String baseUrl, String apiProtocol) {
        public ProviderView(long id, String code, String status) {
            this(id, code, status, null, null);
        }
    }

    /** Model Version 视图。 */
    record ModelVersionView(long id, long modelId, long providerId, String status) {
    }

    /** API Key 视图（含加密材料；不在此处解密）。 */
    record ApiKeyView(long id, String status, String purpose, byte[] ciphertext, byte[] nonce,
                      byte[] wrappedDek, String kekVersion, String encryptionAlgorithm) {
    }
}