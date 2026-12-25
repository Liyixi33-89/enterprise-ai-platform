package com.example.platform.model.application.provider;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.model.domain.provider.ModelConfig;
import com.example.platform.model.domain.provider.ModelVersion;
import com.example.platform.model.domain.provider.ProviderConfig;
import com.example.platform.model.domain.provider.ProviderRepository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Model 与 ModelVersion 配置管理用例（CONTRACT-013 §17.1；M3.1）。
 *
 * <p>规则：
 * <ul>
 *   <li>Model 必须属于同租户的 Provider（Provider 不存在 404；属他租户 404）；</li>
 *   <li>Model code / modelCode 同 Provider 唯一（重复 409）；</li>
 *   <li>ModelVersion 不可变：创建为 DRAFT；同模型 version 自增；</li>
 *   <li>发布（PUBLISHED）后才可被 Run 的 Manifest 引用；发布写 published_version_id 并把
 *       Model 状态置 ACTIVE；</li>
 *   <li>已 PUBLISHED 版本不可原地修改；配置变更 = 新版本。</li>
 * </ul>
 */
public class ModelService {

    private final ProviderRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public ModelService(ProviderRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** 创建模型命令。 */
    public record CreateModelCommand(
            long providerId, String code, String name, String modelCode, String modelFamily,
            String modelType, String description) {
    }

    /** 创建版本命令。 */
    public record CreateVersionCommand(
            String versionLabel, String capabilitiesJson, String profileJson,
            String priceVersion, String pricingSnapshotJson) {
    }

    public ModelConfig createModel(long tenantId, CreateModelCommand command) {
        ModelConfig.validateForCreate(command.modelType(), command.code(), command.modelCode());
        repository.findProvider(tenantId, command.providerId())
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Provider not found."));
        if (repository.findModelByCode(tenantId, command.providerId(), command.code().trim())
                .isPresent()) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Model code already exists under provider.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        ModelConfig created = new ModelConfig(
                id, tenantId, command.providerId(), command.code().trim(),
                command.name() == null || command.name().isBlank()
                        ? command.code().trim() : command.name().trim(),
                command.modelCode().trim(),
                command.modelFamily() == null || command.modelFamily().isBlank()
                        ? null : command.modelFamily().trim(),
                command.modelType(), null, "DRAFT", command.description(), now, now, 0L);
        repository.insertModel(created);
        return repository.findModel(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Model was not persisted."));
    }

    public ModelConfig getModel(long tenantId, long modelId) {
        return repository.findModel(tenantId, modelId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Model not found."));
    }

    public List<ModelConfig> listModels(long tenantId, Long providerId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        return repository.listModels(tenantId, providerId, safeSize, (safePage - 1) * safeSize);
    }

    public long countModels(long tenantId, Long providerId) {
        return repository.countModels(tenantId, providerId);
    }

    public ModelVersion createVersion(long tenantId, long modelId, CreateVersionCommand command) {
        ModelConfig model = getModel(tenantId, modelId);
        ModelVersion.validateCapabilities(command.capabilitiesJson());
        if (command.profileJson() != null && !command.profileJson().isBlank()) {
            String trimmed = command.profileJson().trim();
            if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
                throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                        "profile must be a JSON object.");
            }
        }
        int nextVersion = repository.findLatestModelVersion(tenantId, modelId)
                .map(ModelVersion::version).orElse(0) + 1;
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        String capabilities = command.capabilitiesJson().trim();
        String profile = command.profileJson() == null || command.profileJson().isBlank()
                ? "{}" : command.profileJson();
        String pricing = command.pricingSnapshotJson() == null
                || command.pricingSnapshotJson().isBlank() ? "{}" : command.pricingSnapshotJson();
        ModelVersion version = new ModelVersion(
                id, tenantId, model.id(), nextVersion, command.versionLabel(),
                capabilities, profile, command.priceVersion(), pricing, 1,
                sha256(capabilities + "|" + profile + "|" + model.providerId()),
                "DRAFT", null, now, now, 0L);
        repository.insertModelVersion(version);
        return repository.findModelVersion(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Model version was not persisted."));
    }

    public ModelVersion getVersion(long tenantId, long versionId) {
        return repository.findModelVersion(tenantId, versionId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Model version not found."));
    }

    public List<ModelVersion> listVersions(long tenantId, long modelId) {
        getModel(tenantId, modelId);
        return repository.listModelVersions(tenantId, modelId);
    }

    /** 发布模型版本（DRAFT/VALIDATED → PUBLISHED；Model → ACTIVE + published_version_id）。 */
    public ModelVersion publish(long tenantId, long modelId, long versionId,
                                long expectedRowVersion) {
        ModelConfig model = getModel(tenantId, modelId);
        ModelVersion version = getVersion(tenantId, versionId);
        if (version.modelId() != model.id()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Model version does not belong to model.");
        }
        if (version.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Model version does not match.");
        }
        if (!"DRAFT".equals(version.status()) && !"VALIDATED".equals(version.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Model version cannot be published in status " + version.status());
        }
        Instant now = clock.instant();
        int updated = repository.publishModelVersion(tenantId, versionId, now, expectedRowVersion);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Model version does not match.");
        }
        repository.updateModelPublishedVersion(tenantId, modelId, versionId, "ACTIVE",
                model.rowVersion());
        return getVersion(tenantId, versionId);
    }

    public ModelVersion revoke(long tenantId, long versionId, long expectedRowVersion) {
        ModelVersion version = getVersion(tenantId, versionId);
        if (!"PUBLISHED".equals(version.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Only PUBLISHED model version can be revoked.");
        }
        int updated = repository.revokeModelVersion(tenantId, versionId, expectedRowVersion);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Model version does not match.");
        }
        return getVersion(tenantId, versionId);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}