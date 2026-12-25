package com.example.platform.model.domain.provider;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Provider / Model / ModelVersion 配置仓储端口（domain 定义；infrastructure MyBatis 实现）。
 */
public interface ProviderRepository {

    long insertProvider(ProviderConfig provider);

    Optional<ProviderConfig> findProvider(long tenantId, long providerId);

    Optional<ProviderConfig> findProviderByCode(long tenantId, String code);

    List<ProviderConfig> listProviders(long tenantId, int limit, int offset);

    long countProviders(long tenantId);

    int updateProvider(long tenantId, long providerId, String name, String baseUrl,
                       String description, String connectionConfigJson, String egressPolicyJson,
                       String timeoutConfigJson, long expectedRowVersion);

    int updateProviderStatus(long tenantId, long providerId, String status, long expectedRowVersion);

    // ------------------------------------------------------------ model config

    long insertModel(ModelConfig model);

    Optional<ModelConfig> findModel(long tenantId, long modelId);

    Optional<ModelConfig> findModelByCode(long tenantId, long providerId, String code);

    List<ModelConfig> listModels(long tenantId, Long providerId, int limit, int offset);

    long countModels(long tenantId, Long providerId);

    int updateModelPublishedVersion(long tenantId, long modelId, long versionId, String status,
                                    long expectedRowVersion);

    // --------------------------------------------------------- model version

    long insertModelVersion(ModelVersion version);

    Optional<ModelVersion> findModelVersion(long tenantId, long versionId);

    List<ModelVersion> listModelVersions(long tenantId, long modelId);

    Optional<ModelVersion> findLatestModelVersion(long tenantId, long modelId);

    int publishModelVersion(long tenantId, long versionId, Instant publishedAt,
                            long expectedRowVersion);

    int revokeModelVersion(long tenantId, long versionId, long expectedRowVersion);
}