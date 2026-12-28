package com.example.platform.prompt.infrastructure.prompt;

import com.example.platform.prompt.domain.prompt.PromptConfig;
import com.example.platform.prompt.domain.prompt.PromptRepository;
import com.example.platform.prompt.domain.prompt.PromptVersion;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * PromptRepository 的 MyBatis 实现（infrastructure 层）。
 */
public class PromptRepositoryAdapter implements PromptRepository {

    private final PromptMapper mapper;

    public PromptRepositoryAdapter(PromptMapper mapper) {
        this.mapper = mapper;
    }

    // ------------------------------------------------------------------ prompt

    @Override
    public long insertPrompt(PromptConfig p) {
        PromptMapper.PromptRow row = new PromptMapper.PromptRow();
        row.setId(p.id());
        row.setTenantId(p.tenantId());
        row.setCode(p.code());
        row.setName(p.name());
        row.setPromptType(p.promptType());
        row.setPublishedVersionId(p.publishedVersionId());
        row.setStatus(p.status());
        row.setDescription(p.description());
        row.setCreatedAt(p.createdAt());
        row.setUpdatedAt(p.updatedAt());
        mapper.insertPrompt(row);
        return p.id();
    }

    @Override
    public Optional<PromptConfig> findPrompt(long tenantId, long promptId) {
        return Optional.ofNullable(mapper.findPrompt(tenantId, promptId)).map(this::toDomain);
    }

    @Override
    public Optional<PromptConfig> findPromptByCode(long tenantId, String code) {
        return Optional.ofNullable(mapper.findPromptByCode(tenantId, code)).map(this::toDomain);
    }

    @Override
    public List<PromptConfig> listPrompts(long tenantId, String promptType, int limit, int offset) {
        return mapper.listPrompts(tenantId, promptType, limit, offset).stream()
                .map(this::toDomain).toList();
    }

    @Override
    public long countPrompts(long tenantId, String promptType) {
        return mapper.countPrompts(tenantId, promptType);
    }

    @Override
    public int updatePromptPublished(long tenantId, long promptId, long versionId, String status,
                                     long expectedRowVersion) {
        return mapper.updatePromptPublished(tenantId, promptId, versionId, status,
                expectedRowVersion);
    }

    @Override
    public int updatePromptStatus(long tenantId, long promptId, String status,
                                  long expectedRowVersion) {
        return mapper.updatePromptStatus(tenantId, promptId, status, expectedRowVersion);
    }

    // ----------------------------------------------------------------- version

    @Override
    public long insertVersion(PromptVersion v) {
        PromptMapper.PromptVersionRow row = new PromptMapper.PromptVersionRow();
        row.setId(v.id());
        row.setTenantId(v.tenantId());
        row.setPromptId(v.promptId());
        row.setVersion(v.version());
        row.setVersionLabel(v.versionLabel());
        row.setTemplateFormat(v.templateFormat());
        row.setTemplateJson(v.templateJson());
        row.setVariablesJson(v.variablesJson());
        row.setSchemaVersion(v.schemaVersion());
        row.setDefinitionHash(v.definitionHash());
        row.setStatus(v.status());
        row.setPublishedAt(v.publishedAt());
        row.setCreatedAt(v.createdAt());
        row.setUpdatedAt(v.updatedAt());
        mapper.insertVersion(row);
        return v.id();
    }

    @Override
    public Optional<PromptVersion> findVersion(long tenantId, long versionId) {
        return Optional.ofNullable(mapper.findVersion(tenantId, versionId)).map(this::toDomain);
    }

    @Override
    public List<PromptVersion> listVersions(long tenantId, long promptId) {
        return mapper.listVersions(tenantId, promptId).stream().map(this::toDomain).toList();
    }

    @Override
    public Optional<PromptVersion> findLatestVersion(long tenantId, long promptId) {
        return Optional.ofNullable(mapper.findLatestVersion(tenantId, promptId))
                .map(this::toDomain);
    }

    @Override
    public int publishVersion(long tenantId, long versionId, Instant publishedAt,
                              long expectedRowVersion) {
        return mapper.publishVersion(tenantId, versionId, publishedAt, expectedRowVersion);
    }

    @Override
    public int revokeVersion(long tenantId, long versionId, long expectedRowVersion) {
        return mapper.revokeVersion(tenantId, versionId, expectedRowVersion);
    }

    // ---------------------------------------------------------------- mapping

    private PromptConfig toDomain(PromptMapper.PromptRow row) {
        return new PromptConfig(
                orZero(row.getId()), orZero(row.getTenantId()), row.getCode(), row.getName(),
                row.getPromptType(), row.getPublishedVersionId(), row.getStatus(),
                row.getDescription(), row.getCreatedAt(), row.getUpdatedAt(),
                orZero(row.getRowVersion()));
    }

    private PromptVersion toDomain(PromptMapper.PromptVersionRow row) {
        return new PromptVersion(
                orZero(row.getId()), orZero(row.getTenantId()), orZero(row.getPromptId()),
                row.getVersion() == null ? 0 : row.getVersion(), row.getVersionLabel(),
                row.getTemplateFormat(), row.getTemplateJson(), row.getVariablesJson(),
                row.getSchemaVersion() == null ? 1 : row.getSchemaVersion(),
                row.getDefinitionHash(), row.getStatus(), row.getPublishedAt(),
                row.getCreatedAt(), row.getUpdatedAt(), orZero(row.getRowVersion()));
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }
}