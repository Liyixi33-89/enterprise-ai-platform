package com.example.platform.model.infrastructure.provider;

import com.example.platform.model.domain.provider.ApiKeyRepository;

import java.util.List;
import java.util.Optional;

/**
 * ApiKeyRepository 的 MyBatis 实现（infrastructure 层）。
 */
public class ApiKeyRepositoryAdapter implements ApiKeyRepository {

    private final ApiKeyMapper mapper;

    public ApiKeyRepositoryAdapter(ApiKeyMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long insert(ApiKeyRecord key) {
        ApiKeyMapper.ApiKeyRow row = new ApiKeyMapper.ApiKeyRow();
        row.setId(key.id());
        row.setTenantId(key.tenantId());
        row.setProviderId(key.providerId());
        row.setKeyName(key.keyName());
        row.setPurpose(key.purpose());
        row.setCiphertext(key.ciphertext());
        row.setNonce(key.nonce());
        row.setWrappedDek(key.wrappedDek());
        row.setKekVersion(key.kekVersion());
        row.setEncryptionAlgorithm(key.encryptionAlgorithm());
        row.setFingerprint(key.fingerprint());
        row.setMaskedValue(key.maskedValue());
        row.setStatus(key.status());
        row.setExpiresAt(key.expiresAt());
        row.setCreatedAt(key.createdAt());
        mapper.insert(row);
        return key.id();
    }

    @Override
    public Optional<ApiKeyRecord> findById(long tenantId, long apiKeyId) {
        return Optional.ofNullable(mapper.findById(tenantId, apiKeyId)).map(this::toDomain);
    }

    @Override
    public List<ApiKeyRecord> listByProvider(long tenantId, long providerId) {
        return mapper.listByProvider(tenantId, providerId).stream().map(this::toDomain).toList();
    }

    @Override
    public Optional<ApiKeyRecord> findActive(long tenantId, long providerId, String purpose) {
        return Optional.ofNullable(mapper.findActive(tenantId, providerId, purpose))
                .map(this::toDomain);
    }

    @Override
    public int updateStatus(long tenantId, long apiKeyId, String status, long expectedRowVersion) {
        return mapper.updateStatus(tenantId, apiKeyId, status, expectedRowVersion);
    }

    private ApiKeyRecord toDomain(ApiKeyMapper.ApiKeyRow row) {
        return new ApiKeyRecord(
                row.getId() == null ? 0L : row.getId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getProviderId() == null ? 0L : row.getProviderId(),
                row.getKeyName(), row.getPurpose(), row.getCiphertext(), row.getNonce(),
                row.getWrappedDek(), row.getKekVersion(), row.getEncryptionAlgorithm(),
                row.getFingerprint(), row.getMaskedValue(), row.getStatus(), row.getExpiresAt(),
                row.getCreatedAt(), row.getRowVersion() == null ? 0L : row.getRowVersion());
    }
}