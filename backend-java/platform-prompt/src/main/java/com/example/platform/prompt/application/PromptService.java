package com.example.platform.prompt.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.prompt.domain.prompt.PromptConfig;
import com.example.platform.prompt.domain.prompt.PromptRepository;
import com.example.platform.prompt.application.PromptTemplateValidator.ValidationResult;
import com.example.platform.prompt.domain.prompt.PromptVersion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Prompt 配置管理用例（DB-004；API契约 §2「POST / GET /api/v1/prompts」；M3.2）。
 *
 * <p>规则：
 * <ul>
 *   <li>Prompt 创建默认 DRAFT，同租户 code 唯一（409）；</li>
 *   <li>版本创建：template_format 仅允许 CHAT_MESSAGES_JSON；template + variables_json 经
 *       {@link PromptTemplateValidator} 校验（422 COMMON_SCHEMA_INVALID）；版本号自增且不可变；</li>
 *   <li>发布（DRAFT → PUBLISHED）：写 ai_prompt.published_version_id 并把 Prompt 置 ACTIVE；
 *       发布门禁：校验不通过不可发布（422）；</li>
 *   <li>回滚：把 published_version_id 指回既有 PUBLISHED 版本（不新增版本）；</li>
 *   <li>停用：ACTIVE → DISABLED。</li>
 * </ul>
 *
 * <p>⚠️ Python 只按版本号渲染，不读取本表（DB-004 §2.1「Python 不允许直接访问 ai_prompt」）。
 */
public class PromptService {

    private final PromptRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public PromptService(PromptRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** 创建 Prompt 命令。 */
    public record CreatePromptCommand(String code, String name, String promptType,
                                      String description) {
    }

    /** 创建版本命令。 */
    public record CreateVersionCommand(String templateFormat, String templateJson,
                                       String variablesJson, String versionLabel) {
    }

    // ------------------------------------------------------------------ prompt

    public PromptConfig create(long tenantId, CreatePromptCommand command) {
        PromptConfig.validateForCreate(command.code(), command.name(), command.promptType());
        if (repository.findPromptByCode(tenantId, command.code().trim()).isPresent()) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Prompt code already exists.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        PromptConfig created = new PromptConfig(
                id, tenantId, command.code().trim(), command.name().trim(), command.promptType(),
                null, "DRAFT", command.description(), now, now, 0L);
        repository.insertPrompt(created);
        return repository.findPrompt(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Prompt was not persisted."));
    }

    public PromptConfig get(long tenantId, long promptId) {
        return repository.findPrompt(tenantId, promptId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Prompt not found."));
    }

    public List<PromptConfig> list(long tenantId, String promptType, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        return repository.listPrompts(tenantId, promptType, safeSize, (safePage - 1) * safeSize);
    }

    public long count(long tenantId, String promptType) {
        return repository.countPrompts(tenantId, promptType);
    }

    // ----------------------------------------------------------------- versions

    /** 创建不可变版本（DRAFT）；模板与变量 Schema 校验不通过 → 422。 */
    public PromptVersion createVersion(long tenantId, long promptId, CreateVersionCommand command) {
        PromptConfig prompt = get(tenantId, promptId);
        String format = command.templateFormat() == null || command.templateFormat().isBlank()
                ? PromptVersion.TEMPLATE_FORMAT_CHAT_MESSAGES_JSON : command.templateFormat().trim();
        if (!PromptVersion.TEMPLATE_FORMATS.contains(format)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "templateFormat is not supported.");
        }
        ValidationResult validated = PromptTemplateValidator.validate(
                command.templateJson(), command.variablesJson());
        String variables = command.variablesJson() == null || command.variablesJson().isBlank()
                ? "{}" : command.variablesJson();
        // 内容未变化（与最新版本 hash 相同）→ 409（管理不双写/不重复版本）
        String definitionHash = definitionHash(format, validated.normalizedTemplateJson(), variables);
        repository.findLatestVersion(tenantId, promptId).ifPresent(latest -> {
            if (definitionHash.equals(latest.definitionHash())) {
                throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                        "Prompt version content is unchanged.");
            }
        });
        int nextVersion = repository.findLatestVersion(tenantId, promptId)
                .map(PromptVersion::version).orElse(0) + 1;
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        PromptVersion version = new PromptVersion(
                id, tenantId, prompt.id(), nextVersion, command.versionLabel(), format,
                validated.normalizedTemplateJson(), variables, 1, definitionHash, "DRAFT",
                null, now, now, 0L);
        repository.insertVersion(version);
        return repository.findVersion(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Prompt version was not persisted."));
    }

    public PromptVersion getVersion(long tenantId, long versionId) {
        return repository.findVersion(tenantId, versionId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Prompt version not found."));
    }

    public List<PromptVersion> listVersions(long tenantId, long promptId) {
        get(tenantId, promptId);
        return repository.listVersions(tenantId, promptId);
    }

    /** 发布版本（DRAFT/VALIDATED → PUBLISHED；Prompt → ACTIVE + published_version_id）。 */
    public PromptVersion publish(long tenantId, long promptId, long versionId,
                                 long expectedRowVersion) {
        PromptConfig prompt = get(tenantId, promptId);
        PromptVersion version = getVersion(tenantId, versionId);
        if (version.promptId() != prompt.id()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Prompt version does not belong to prompt.");
        }
        if (version.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Prompt version does not match.");
        }
        if (!"DRAFT".equals(version.status()) && !"VALIDATED".equals(version.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Prompt version cannot be published in status " + version.status());
        }
        // 发布门禁：模板与变量再次校验（防绕过/防历史脏数据）
        PromptTemplateValidator.validate(version.templateJson(), version.variablesJson());
        Instant now = clock.instant();
        int updated = repository.publishVersion(tenantId, versionId, now, expectedRowVersion);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Prompt version does not match.");
        }
        repository.updatePromptPublished(tenantId, promptId, versionId, "ACTIVE",
                prompt.rowVersion());
        return getVersion(tenantId, versionId);
    }

    /** 回滚发布指针到指定既有 PUBLISHED 版本（不新增版本）。 */
    public PromptConfig rollback(long tenantId, long promptId, long versionId,
                                 long expectedRowVersion) {
        PromptConfig prompt = get(tenantId, promptId);
        if (prompt.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Prompt does not match.");
        }
        PromptVersion version = getVersion(tenantId, versionId);
        if (version.promptId() != prompt.id()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Prompt version does not belong to prompt.");
        }
        if (!"PUBLISHED".equals(version.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Only PUBLISHED prompt version can be rollback target.");
        }
        int updated = repository.updatePromptPublished(tenantId, promptId, versionId, "ACTIVE",
                expectedRowVersion);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Prompt does not match.");
        }
        return get(tenantId, promptId);
    }

    /** 停用 Prompt（ACTIVE → DISABLED）。 */
    public PromptConfig disable(long tenantId, long promptId, long expectedRowVersion) {
        PromptConfig prompt = get(tenantId, promptId);
        if (prompt.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Prompt does not match.");
        }
        if (!"ACTIVE".equals(prompt.status()) && !"DRAFT".equals(prompt.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Prompt cannot be disabled in status " + prompt.status());
        }
        int updated = repository.updatePromptStatus(tenantId, promptId, "DISABLED",
                expectedRowVersion);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Prompt does not match.");
        }
        return get(tenantId, promptId);
    }

    /** 撤销已发布版本（PUBLISHED → REVOKED）。 */
    public PromptVersion revokeVersion(long tenantId, long promptId, long versionId,
                                       long expectedRowVersion) {
        PromptConfig prompt = get(tenantId, promptId);
        PromptVersion version = getVersion(tenantId, versionId);
        if (version.promptId() != prompt.id()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Prompt version does not belong to prompt.");
        }
        if (!"PUBLISHED".equals(version.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Only PUBLISHED prompt version can be revoked.");
        }
        if (version.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Prompt version does not match.");
        }
        int updated = repository.revokeVersion(tenantId, versionId, expectedRowVersion);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Prompt version does not match.");
        }
        return getVersion(tenantId, versionId);
    }

    /** 定义 Hash：sha256(format | template | variables)（双端一致：Python 渲染时校验）。 */
    public static String definitionHash(String templateFormat, String templateJson,
                                        String variablesJson) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    (templateFormat + "|" + templateJson + "|" + variablesJson)
                            .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}