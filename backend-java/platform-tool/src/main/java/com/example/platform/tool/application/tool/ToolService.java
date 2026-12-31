package com.example.platform.tool.application.tool;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.tool.ToolConfig;
import com.example.platform.tool.domain.tool.ToolRepository;
import com.example.platform.tool.domain.tool.ToolVersion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Tool 配置管理用例（DB-006 §8/§9；M5.1）。
 *
 * <p>规则：
 * <ul>
 *   <li>创建 Tool 默认 DRAFT；同租户 code 唯一（409 AGENT_TOOL_CODE_CONFLICT）；</li>
 *   <li>版本创建：input/output schema 校验（422 AGENT_TOOL_CONFIG_INVALID）、execution/security
 *       配置校验、禁止密钥形态；版本号自增且不可变；definitionHash 去重（409）；</li>
 *   <li>发布：DRAFT/VALIDATED → PUBLISHED，并把 Tool 置 PUBLISHED + published_version_id；</li>
 *   <li>撤销：PUBLISHED → REVOKED；停用：PUBLISHED/DRAFT → DISABLED；</li>
 *   <li>⚠️ Tool 类型不等于执行权限（DB-006 §8.3）；不保存 API Key（§9.5）。</li>
 * </ul>
 */
public class ToolService {

    private final ToolRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public ToolService(ToolRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public record CreateToolCommand(String code, String name, String description, String toolType,
                                    String ownershipType) {
    }

    public record CreateToolVersionCommand(String versionLabel, String inputSchemaJson,
                                           String outputSchemaJson, String executionConfigJson,
                                           String securityPolicyJson, String riskLevel,
                                           String schemaVersion) {
    }

    // ---------------------------------------------------------------- tool

    public ToolConfig create(long tenantId, CreateToolCommand command) {
        ToolConfig.validateForCreate(command.code(), command.name(), command.toolType(),
                command.ownershipType());
        // P1 禁入口（M7.1 / P0范围边界-PRD-FIX-004）：MCP 与只读 SQL 模板（DATABASE_QUERY）
        // 尚未交付，未交付前不得创建入口，也不得静默降级为普通工具。
        if (ToolConfig.P1_PENDING_TOOL_TYPES.contains(command.toolType())) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_TYPE_NOT_AVAILABLE, 422,
                    "Tool type is not available yet: " + command.toolType());
        }
        if (repository.findToolByCode(tenantId, command.code().trim()).isPresent()) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_CODE_CONFLICT, 409,
                    "Tool code already exists.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        ToolConfig created = new ToolConfig(id, tenantId, command.code().trim(),
                command.name().trim(), command.description(), command.toolType(),
                command.ownershipType(), null, "DRAFT", now, now, 0L);
        repository.insertTool(created);
        return repository.findTool(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Tool was not persisted."));
    }

    public ToolConfig get(long tenantId, long toolId) {
        return repository.findTool(tenantId, toolId)
                .orElseThrow(() -> new PlatformException(ErrorCode.AGENT_TOOL_NOT_FOUND, 404,
                        "Tool not found."));
    }

    public List<ToolConfig> list(long tenantId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        return repository.listTools(tenantId, safeSize, (safePage - 1) * safeSize);
    }

    public long count(long tenantId) {
        return repository.countTools(tenantId);
    }

    /** 停用 Tool（PUBLISHED/DRAFT → DISABLED）。 */
    public ToolConfig disable(long tenantId, long toolId, long expectedRowVersion) {
        ToolConfig tool = get(tenantId, toolId);
        if (tool.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Tool version does not match.");
        }
        if (!"PUBLISHED".equals(tool.status()) && !"DRAFT".equals(tool.status())) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_STATE_CONFLICT, 409,
                    "Tool cannot be disabled in status " + tool.status());
        }
        if (repository.updateToolStatus(tenantId, toolId, "DISABLED", expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Tool version does not match.");
        }
        return get(tenantId, toolId);
    }

    // ------------------------------------------------------------ versions

    public ToolVersion createVersion(long tenantId, long toolId, CreateToolVersionCommand command) {
        ToolConfig tool = get(tenantId, toolId);
        String inputSchema = defaultJson(command.inputSchemaJson());
        String outputSchema = defaultJson(command.outputSchemaJson());
        String executionConfig = defaultJson(command.executionConfigJson());
        String securityPolicy = defaultJson(command.securityPolicyJson());
        String riskLevel = command.riskLevel() == null ? "MEDIUM" : command.riskLevel().trim();
        if (!ToolVersion.RISK_LEVELS.contains(riskLevel)) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_CONFIG_INVALID, 422,
                    "riskLevel is not supported.");
        }
        ToolSchemaValidator.validateSchemas(inputSchema, outputSchema);
        ToolSchemaValidator.validateExecutionConfig(executionConfig);
        ToolSchemaValidator.validateSecurityPolicy(securityPolicy);

        String definitionHash = definitionHash(inputSchema, outputSchema, executionConfig,
                securityPolicy, riskLevel);
        repository.findLatestVersion(tenantId, toolId).ifPresent(latest -> {
            if (definitionHash.equals(latest.definitionHash())) {
                throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                        "Tool version content is unchanged.");
            }
        });
        int nextVersion = repository.findLatestVersion(tenantId, toolId)
                .map(ToolVersion::version).orElse(0) + 1;
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        ToolVersion version = new ToolVersion(id, tenantId, tool.id(), nextVersion,
                command.versionLabel(), inputSchema, outputSchema, executionConfig, securityPolicy,
                riskLevel, definitionHash,
                command.schemaVersion() == null || command.schemaVersion().isBlank()
                        ? "1.0" : command.schemaVersion().trim(),
                "DRAFT", null, now, now, 0L);
        repository.insertVersion(version);
        return repository.findVersion(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Tool version was not persisted."));
    }

    public ToolVersion getVersion(long tenantId, long versionId) {
        return repository.findVersion(tenantId, versionId)
                .orElseThrow(() -> new PlatformException(ErrorCode.AGENT_TOOL_VERSION_NOT_FOUND,
                        404, "Tool version not found."));
    }

    public List<ToolVersion> listVersions(long tenantId, long toolId) {
        get(tenantId, toolId);
        return repository.listVersions(tenantId, toolId);
    }

    /** 发布版本（DRAFT/VALIDATED → PUBLISHED；Tool → PUBLISHED + published_version_id）。 */
    public ToolVersion publish(long tenantId, long toolId, long versionId,
                               long expectedRowVersion) {
        ToolConfig tool = get(tenantId, toolId);
        ToolVersion version = getVersion(tenantId, versionId);
        if (version.toolId() != tool.id()) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_VERSION_NOT_FOUND, 404,
                    "Tool version not found.");
        }
        if (version.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Tool version does not match.");
        }
        if (!"DRAFT".equals(version.status()) && !"VALIDATED".equals(version.status())) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_STATE_CONFLICT, 409,
                    "Tool version cannot be published in status " + version.status());
        }
        // 发布门禁：重新校验配置（防绕过）
        ToolSchemaValidator.validateSchemas(version.inputSchemaJson(), version.outputSchemaJson());
        ToolSchemaValidator.validateExecutionConfig(version.executionConfigJson());
        ToolSchemaValidator.validateSecurityPolicy(version.securityPolicyJson());
        Instant now = clock.instant();
        if (repository.publishVersion(tenantId, versionId, now, expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Tool version does not match.");
        }
        if (repository.updateToolPublished(tenantId, toolId, versionId, "PUBLISHED",
                tool.rowVersion()) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Tool version does not match.");
        }
        return getVersion(tenantId, versionId);
    }

    /** 撤销已发布版本（PUBLISHED → REVOKED）。 */
    public ToolVersion revokeVersion(long tenantId, long toolId, long versionId,
                                     long expectedRowVersion) {
        ToolConfig tool = get(tenantId, toolId);
        ToolVersion version = getVersion(tenantId, versionId);
        if (version.toolId() != tool.id()) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_VERSION_NOT_FOUND, 404,
                    "Tool version not found.");
        }
        if (!"PUBLISHED".equals(version.status())) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_STATE_CONFLICT, 409,
                    "Only PUBLISHED tool version can be revoked.");
        }
        if (version.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Tool version does not match.");
        }
        if (repository.revokeVersion(tenantId, versionId, expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Tool version does not match.");
        }
        return getVersion(tenantId, versionId);
    }

    // --------------------------------------------------------------- helpers

    private static String defaultJson(String raw) {
        return raw == null || raw.isBlank() ? "{}" : raw;
    }

    /** definitionHash = sha256(input|output|execution|security|risk)（与 Python 校验同构）。 */
    public static String definitionHash(String inputSchema, String outputSchema,
                                        String executionConfig, String securityPolicy,
                                        String riskLevel) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    (inputSchema + "|" + outputSchema + "|" + executionConfig + "|"
                            + securityPolicy + "|" + riskLevel).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}