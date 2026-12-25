package com.example.platform.model.domain.provider;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Provider API Key 仓储端口（domain；infrastructure MyBatis 实现）。
 *
 * <p>⚠️ 只存密文（ciphertext/nonce/wrapped_dek）与掩码；明文永不落库、永不返回。
 */
public interface ApiKeyRepository {

    long insert(ApiKeyRecord key);

    Optional<ApiKeyRecord> findById(long tenantId, long apiKeyId);

    List<ApiKeyRecord> listByProvider(long tenantId, long providerId);

    Optional<ApiKeyRecord> findActive(long tenantId, long providerId, String purpose);

    int updateStatus(long tenantId, long apiKeyId, String status, long expectedRowVersion);

    /** API Key 记录（密文材料 + 掩码；不含明文）。 */
    record ApiKeyRecord(
            long id,
            long tenantId,
            long providerId,
            String keyName,
            String purpose,
            byte[] ciphertext,
            byte[] nonce,
            byte[] wrappedDek,
            String kekVersion,
            String encryptionAlgorithm,
            String fingerprint,
            String maskedValue,
            String status,
            Instant expiresAt,
            Instant createdAt,
            long rowVersion) {
    }
}