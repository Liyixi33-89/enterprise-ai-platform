package com.example.platform.model.infrastructure.secret;

import com.example.platform.model.domain.secret.SecretLeaseRepository;

import java.time.Instant;
import java.util.Optional;

/**
 * SecretLeaseRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class SecretLeaseRepositoryAdapter implements SecretLeaseRepository {

    private final SecretLeaseMapper mapper;

    public SecretLeaseRepositoryAdapter(SecretLeaseMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ProviderView> findActiveProvider(long tenantId, long providerId) {
        SecretLeaseMapper.ProviderRow row = mapper.findProvider(tenantId, providerId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new ProviderView(row.getId() == null ? 0L : row.getId(),
                row.getCode(), row.getStatus(), row.getBaseUrl(), row.getApiProtocol()));
    }

    @Override
    public Optional<ModelVersionView> findModelVersion(long tenantId, long modelVersionId) {
        SecretLeaseMapper.ModelVersionRow row = mapper.findModelVersion(tenantId, modelVersionId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new ModelVersionView(
                row.getId() == null ? 0L : row.getId(),
                row.getModelId() == null ? 0L : row.getModelId(),
                row.getProviderId() == null ? 0L : row.getProviderId(),
                row.getStatus()));
    }

    @Override
    public Optional<ApiKeyView> findActiveApiKey(long tenantId, long providerId, String keyPurpose) {
        SecretLeaseMapper.ApiKeyRow row = mapper.findActiveApiKey(tenantId, providerId, keyPurpose);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new ApiKeyView(
                row.getId() == null ? 0L : row.getId(),
                row.getStatus(), row.getPurpose(), row.getCiphertext(), row.getNonce(),
                row.getWrappedDek(), row.getKekVersion(), row.getEncryptionAlgorithm()));
    }

    @Override
    public boolean isDelegationValid(long tenantId, long runId, byte[] jtiHash) {
        return mapper.countValidDelegation(tenantId, runId, jtiHash, Instant.now()) > 0;
    }
}