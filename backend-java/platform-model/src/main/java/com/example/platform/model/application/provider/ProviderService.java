package com.example.platform.model.application.provider;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.model.domain.provider.ProviderConfig;
import com.example.platform.model.domain.provider.ProviderRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Provider 配置管理用例（GET/POST/PUT /api/v1/providers；CONTRACT-013 §17.1；M3.1）。
 *
 * <p>规则：
 * <ul>
 *   <li>创建默认 DRAFT（需显式启用）；同租户 code 唯一（重复 409）；</li>
 *   <li>baseUrl 必填且通过出口策略校验（禁止私网/回环/链路本地）；</li>
 *   <li>更新带 If-Match（rowVersion）；不匹配 412；不存在 404；</li>
 *   <li>启停状态变更：DRAFT→ACTIVE / ACTIVE→DISABLED / DISABLED→ACTIVE；</li>
 *   <li>⚠️ 不返回任何密钥材料；密钥由 ai_api_key 独立管理（provider:manage_secret）。</li>
 * </ul>
 */
public class ProviderService {

    private final ProviderRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public ProviderService(ProviderRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** 创建命令。 */
    public record CreateProviderCommand(
            String code, String name, String providerType, String baseUrl, String apiProtocol,
            String authType, String connectionConfigJson, String egressPolicyJson,
            String timeoutConfigJson, String description) {
    }

    public ProviderConfig create(long tenantId, CreateProviderCommand command) {
        if (command.code() == null || command.code().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, "code is required.");
        }
        if (command.name() == null || command.name().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, "name is required.");
        }
        ProviderConfig.validateForCreate(command.providerType(), command.apiProtocol(),
                command.authType());
        ProviderConfig.validateBaseUrl(command.baseUrl());
        if (repository.findProviderByCode(tenantId, command.code()).isPresent()) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Provider code already exists.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        ProviderConfig created = new ProviderConfig(
                id, tenantId, command.code().trim(), command.name().trim(),
                command.providerType(), trimToNull(command.baseUrl()), command.apiProtocol(),
                command.authType(),
                defaultJson(command.connectionConfigJson()),
                defaultJson(command.egressPolicyJson()),
                defaultJson(command.timeoutConfigJson()),
                "DRAFT", command.description(), now, now, 0L);
        repository.insertProvider(created);
        return repository.findProvider(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Provider was not persisted."));
    }

    public ProviderConfig get(long tenantId, long providerId) {
        return repository.findProvider(tenantId, providerId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Provider not found."));
    }

    public List<ProviderConfig> list(long tenantId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        return repository.listProviders(tenantId, safeSize, (safePage - 1) * safeSize);
    }

    public long count(long tenantId) {
        return repository.countProviders(tenantId);
    }

    /** 更新（If-Match → expectedRowVersion）。 */
    public ProviderConfig update(long tenantId, long providerId, long expectedRowVersion,
                                 String name, String baseUrl, String description,
                                 String connectionConfigJson, String egressPolicyJson,
                                 String timeoutConfigJson) {
        ProviderConfig current = get(tenantId, providerId);
        if (current.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Provider version does not match.");
        }
        ProviderConfig.validateBaseUrl(baseUrl);
        int updated = repository.updateProvider(tenantId, providerId,
                name == null || name.isBlank() ? current.name() : name.trim(),
                baseUrl == null ? current.baseUrl() : trimToNull(baseUrl), description,
                connectionConfigJson == null ? current.connectionConfigJson()
                        : defaultJson(connectionConfigJson),
                egressPolicyJson == null ? current.egressPolicyJson()
                        : defaultJson(egressPolicyJson),
                timeoutConfigJson == null ? current.timeoutConfigJson()
                        : defaultJson(timeoutConfigJson),
                expectedRowVersion);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Provider version does not match.");
        }
        return get(tenantId, providerId);
    }

    /** 状态变更（DRAFT→ACTIVE / ACTIVE→DISABLED / DISABLED→ACTIVE）。 */
    public ProviderConfig changeStatus(long tenantId, long providerId, long expectedRowVersion,
                                       String targetStatus) {
        ProviderConfig current = get(tenantId, providerId);
        if (current.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Provider version does not match.");
        }
        if (!ProviderConfig.STATUSES.contains(targetStatus)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "status is not supported.");
        }
        boolean allowed = switch (current.status()) {
            case "DRAFT" -> "ACTIVE".equals(targetStatus) || "DISABLED".equals(targetStatus);
            case "ACTIVE" -> "DISABLED".equals(targetStatus);
            case "DISABLED" -> "ACTIVE".equals(targetStatus) || "DELETED".equals(targetStatus);
            case "ERROR" -> "ACTIVE".equals(targetStatus) || "DISABLED".equals(targetStatus);
            default -> false;
        };
        if (!allowed) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Provider status transition is not allowed: " + current.status() + " -> "
                            + targetStatus);
        }
        int updated = repository.updateProviderStatus(tenantId, providerId, targetStatus,
                expectedRowVersion);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Provider version does not match.");
        }
        return get(tenantId, providerId);
    }

    private static String defaultJson(String json) {
        if (json == null || json.isBlank()) {
            return "{}";
        }
        String trimmed = json.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "JSON config must be an object.");
        }
        return json;
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}