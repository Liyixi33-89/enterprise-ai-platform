package com.example.platform.model.infrastructure.provider;

import com.example.platform.model.domain.provider.ModelConfig;
import com.example.platform.model.domain.provider.ModelVersion;
import com.example.platform.model.domain.provider.ProviderConfig;
import com.example.platform.model.domain.provider.ProviderRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * ProviderRepository 的 MyBatis 实现（infrastructure 层）。
 */
public class ProviderRepositoryAdapter implements ProviderRepository {

    private final ProviderMapper mapper;

    public ProviderRepositoryAdapter(ProviderMapper mapper) {
        this.mapper = mapper;
    }

    // ---------------------------------------------------------------- provider

    @Override
    public long insertProvider(ProviderConfig p) {
        ProviderMapper.ProviderRow row = toRow(p);
        mapper.insertProvider(row);
        return p.id();
    }

    @Override
    public Optional<ProviderConfig> findProvider(long tenantId, long providerId) {
        return Optional.ofNullable(mapper.findProvider(tenantId, providerId)).map(this::toDomain);
    }

    @Override
    public Optional<ProviderConfig> findProviderByCode(long tenantId, String code) {
        return Optional.ofNullable(mapper.findProviderByCode(tenantId, code)).map(this::toDomain);
    }

    @Override
    public List<ProviderConfig> listProviders(long tenantId, int limit, int offset) {
        return mapper.listProviders(tenantId, limit, offset).stream().map(this::toDomain).toList();
    }

    @Override
    public long countProviders(long tenantId) {
        return mapper.countProviders(tenantId);
    }

    @Override
    public int updateProvider(long tenantId, long providerId, String name, String baseUrl,
                              String description, String connectionConfigJson,
                              String egressPolicyJson, String timeoutConfigJson,
                              long expectedRowVersion) {
        return mapper.updateProvider(tenantId, providerId, name, baseUrl, description,
                connectionConfigJson, egressPolicyJson, timeoutConfigJson, Instant.now(),
                expectedRowVersion);
    }

    @Override
    public int updateProviderStatus(long tenantId, long providerId, String status,
                                   long expectedRowVersion) {
        return mapper.updateProviderStatus(tenantId, providerId, status, expectedRowVersion);
    }

    // ------------------------------------------------------------ model config

    @Override
    public long insertModel(ModelConfig m) {
        ProviderMapper.ModelRow row = new ProviderMapper.ModelRow();
        row.setId(m.id());
        row.setTenantId(m.tenantId());
        row.setProviderId(m.providerId());
        row.setCode(m.code());
        row.setName(m.name());
        row.setModelCode(m.modelCode());
        row.setModelFamily(m.modelFamily());
        row.setModelType(m.modelType());
        row.setStatus(m.status());
        row.setDescription(m.description());
        row.setCreatedAt(m.createdAt());
        row.setUpdatedAt(m.updatedAt());
        mapper.insertModel(row);
        return m.id();
    }

    @Override
    public Optional<ModelConfig> findModel(long tenantId, long modelId) {
        return Optional.ofNullable(mapper.findModel(tenantId, modelId)).map(this::toDomain);
    }

    @Override
    public Optional<ModelConfig> findModelByCode(long tenantId, long providerId, String code) {
        return Optional.ofNullable(mapper.findModelByCode(tenantId, providerId, code))
                .map(this::toDomain);
    }

    @Override
    public List<ModelConfig> listModels(long tenantId, Long providerId, int limit, int offset) {
        return mapper.listModels(tenantId, providerId, limit, offset).stream()
                .map(this::toDomain).toList();
    }

    @Override
    public long countModels(long tenantId, Long providerId) {
        return mapper.countModels(tenantId, providerId);
    }

    @Override
    public int updateModelPublishedVersion(long tenantId, long modelId, long versionId,
                                           String status, long expectedRowVersion) {
        return mapper.updateModelPublishedVersion(tenantId, modelId, versionId, status,
                expectedRowVersion);
    }

    // --------------------------------------------------------- model version

    @Override
    public long insertModelVersion(ModelVersion v) {
        ProviderMapper.ModelVersionRow row = new ProviderMapper.ModelVersionRow();
        row.setId(v.id());
        row.setTenantId(v.tenantId());
        row.setModelId(v.modelId());
        row.setVersion(v.version());
        row.setVersionLabel(v.versionLabel());
        row.setCapabilitiesJson(v.capabilitiesJson());
        row.setProfileJson(v.profileJson());
        row.setPriceVersion(v.priceVersion());
        row.setPricingSnapshotJson(v.pricingSnapshotJson());
        row.setSchemaVersion(v.schemaVersion());
        row.setDefinitionHash(v.definitionHash());
        row.setStatus(v.status());
        row.setPublishedAt(v.publishedAt());
        row.setCreatedAt(v.createdAt());
        row.setUpdatedAt(v.updatedAt());
        mapper.insertModelVersion(row);
        return v.id();
    }

    @Override
    public Optional<ModelVersion> findModelVersion(long tenantId, long versionId) {
        return Optional.ofNullable(mapper.findModelVersion(tenantId, versionId))
                .map(this::toDomain);
    }

    @Override
    public List<ModelVersion> listModelVersions(long tenantId, long modelId) {
        return mapper.listModelVersions(tenantId, modelId).stream().map(this::toDomain).toList();
    }

    @Override
    public Optional<ModelVersion> findLatestModelVersion(long tenantId, long modelId) {
        return Optional.ofNullable(mapper.findLatestModelVersion(tenantId, modelId))
                .map(this::toDomain);
    }

    @Override
    public int publishModelVersion(long tenantId, long versionId, Instant publishedAt,
                                   long expectedRowVersion) {
        return mapper.publishModelVersion(tenantId, versionId, publishedAt, expectedRowVersion);
    }

    @Override
    public int revokeModelVersion(long tenantId, long versionId, long expectedRowVersion) {
        return mapper.revokeModelVersion(tenantId, versionId, expectedRowVersion);
    }

    // ---------------------------------------------------------------- mapping

    private ProviderConfig toDomain(ProviderMapper.ProviderRow row) {
        return new ProviderConfig(
                orZero(row.getId()), orZero(row.getTenantId()), row.getCode(), row.getName(),
                row.getProviderType(), row.getBaseUrl(), row.getApiProtocol(), row.getAuthType(),
                row.getConnectionConfig(), row.getEgressPolicy(), row.getTimeoutConfig(),
                row.getStatus(), row.getDescription(), row.getCreatedAt(), row.getUpdatedAt(),
                orZero(row.getRowVersion()));
    }

    private ProviderMapper.ProviderRow toRow(ProviderConfig p) {
        ProviderMapper.ProviderRow row = new ProviderMapper.ProviderRow();
        row.setId(p.id());
        row.setTenantId(p.tenantId());
        row.setCode(p.code());
        row.setName(p.name());
        row.setProviderType(p.providerType());
        row.setBaseUrl(p.baseUrl());
        row.setApiProtocol(p.apiProtocol());
        row.setAuthType(p.authType());
        row.setConnectionConfig(p.connectionConfigJson());
        row.setEgressPolicy(p.egressPolicyJson());
        row.setTimeoutConfig(p.timeoutConfigJson());
        row.setStatus(p.status());
        row.setDescription(p.description());
        row.setCreatedAt(p.createdAt());
        row.setUpdatedAt(p.updatedAt());
        return row;
    }

    private ModelConfig toDomain(ProviderMapper.ModelRow row) {
        return new ModelConfig(
                orZero(row.getId()), orZero(row.getTenantId()), orZero(row.getProviderId()),
                row.getCode(), row.getName(), row.getModelCode(), row.getModelFamily(),
                row.getModelType(), row.getPublishedVersionId(), row.getStatus(),
                row.getDescription(), row.getCreatedAt(), row.getUpdatedAt(),
                orZero(row.getRowVersion()));
    }

    private ModelVersion toDomain(ProviderMapper.ModelVersionRow row) {
        return new ModelVersion(
                orZero(row.getId()), orZero(row.getTenantId()), orZero(row.getModelId()),
                row.getVersion() == null ? 0 : row.getVersion(), row.getVersionLabel(),
                row.getCapabilitiesJson(), row.getProfileJson(), row.getPriceVersion(),
                row.getPricingSnapshotJson(),
                row.getSchemaVersion() == null ? 1 : row.getSchemaVersion(),
                row.getDefinitionHash(), row.getStatus(), row.getPublishedAt(),
                row.getCreatedAt(), row.getUpdatedAt(), orZero(row.getRowVersion()));
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }
}