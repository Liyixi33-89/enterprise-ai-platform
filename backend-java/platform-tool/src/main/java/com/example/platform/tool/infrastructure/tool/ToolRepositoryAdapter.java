package com.example.platform.tool.infrastructure.tool;

import com.example.platform.tool.domain.tool.ToolConfig;
import com.example.platform.tool.domain.tool.ToolRepository;
import com.example.platform.tool.domain.tool.ToolVersion;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * ToolRepository 的 MyBatis 实现（infrastructure 层；M5.1）。
 */
public class ToolRepositoryAdapter implements ToolRepository {

    private final ToolMapper mapper;

    public ToolRepositoryAdapter(ToolMapper mapper) {
        this.mapper = mapper;
    }

    // ---------------------------------------------------------------- config

    @Override
    public long insertTool(ToolConfig tool) {
        ToolMapper.ToolRow row = new ToolMapper.ToolRow();
        row.setId(tool.id());
        row.setTenantId(tool.tenantId());
        row.setCode(tool.code());
        row.setName(tool.name());
        row.setDescription(tool.description());
        row.setToolType(tool.toolType());
        row.setOwnershipType(tool.ownershipType());
        row.setPublishedVersionId(tool.publishedVersionId());
        row.setStatus(tool.status());
        row.setCreatedAt(tool.createdAt());
        row.setUpdatedAt(tool.updatedAt());
        mapper.insertTool(row);
        return tool.id();
    }

    @Override
    public Optional<ToolConfig> findTool(long tenantId, long toolId) {
        return Optional.ofNullable(mapper.findTool(tenantId, toolId)).map(this::toTool);
    }

    @Override
    public Optional<ToolConfig> findToolByCode(long tenantId, String code) {
        return Optional.ofNullable(mapper.findToolByCode(tenantId, code)).map(this::toTool);
    }

    @Override
    public List<ToolConfig> listTools(long tenantId, int limit, int offset) {
        return mapper.listTools(tenantId, limit, offset).stream().map(this::toTool).toList();
    }

    @Override
    public long countTools(long tenantId) {
        return mapper.countTools(tenantId);
    }

    @Override
    public int updateToolPublished(long tenantId, long toolId, long versionId, String status,
                                   long expectedRowVersion) {
        return mapper.updateToolPublished(tenantId, toolId, versionId, status, expectedRowVersion);
    }

    @Override
    public int updateToolStatus(long tenantId, long toolId, String status,
                                long expectedRowVersion) {
        return mapper.updateToolStatus(tenantId, toolId, status, expectedRowVersion);
    }

    // --------------------------------------------------------------- version

    @Override
    public long insertVersion(ToolVersion v) {
        ToolMapper.ToolVersionRow row = new ToolMapper.ToolVersionRow();
        row.setId(v.id());
        row.setTenantId(v.tenantId());
        row.setToolId(v.toolId());
        row.setVersion(v.version());
        row.setVersionLabel(v.versionLabel());
        row.setInputSchemaJson(v.inputSchemaJson());
        row.setOutputSchemaJson(v.outputSchemaJson());
        row.setExecutionConfigJson(v.executionConfigJson());
        row.setSecurityPolicyJson(v.securityPolicyJson());
        row.setRiskLevel(v.riskLevel());
        row.setDefinitionHash(v.definitionHash());
        row.setSchemaVersion(v.schemaVersion());
        row.setStatus(v.status());
        row.setPublishedAt(v.publishedAt());
        row.setCreatedAt(v.createdAt());
        row.setUpdatedAt(v.updatedAt());
        mapper.insertVersion(row);
        return v.id();
    }

    @Override
    public Optional<ToolVersion> findVersion(long tenantId, long versionId) {
        return Optional.ofNullable(mapper.findVersion(tenantId, versionId)).map(this::toVersion);
    }

    @Override
    public Optional<ToolVersion> findVersionOwned(long tenantId, long toolId, long versionId) {
        return Optional.ofNullable(mapper.findVersionOwned(tenantId, toolId, versionId))
                .map(this::toVersion);
    }

    @Override
    public List<ToolVersion> listVersions(long tenantId, long toolId) {
        return mapper.listVersions(tenantId, toolId).stream().map(this::toVersion).toList();
    }

    @Override
    public Optional<ToolVersion> findLatestVersion(long tenantId, long toolId) {
        return Optional.ofNullable(mapper.findLatestVersion(tenantId, toolId))
                .map(this::toVersion);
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

    // --------------------------------------------------------------- mapping

    private ToolConfig toTool(ToolMapper.ToolRow r) {
        return new ToolConfig(orZero(r.getId()), orZero(r.getTenantId()), r.getCode(), r.getName(),
                r.getDescription(), r.getToolType(), r.getOwnershipType(), r.getPublishedVersionId(),
                r.getStatus(), r.getCreatedAt(), r.getUpdatedAt(), orZero(r.getRowVersion()));
    }

    private ToolVersion toVersion(ToolMapper.ToolVersionRow r) {
        return new ToolVersion(orZero(r.getId()), orZero(r.getTenantId()), orZero(r.getToolId()),
                r.getVersion() == null ? 0 : r.getVersion(), r.getVersionLabel(),
                r.getInputSchemaJson(), r.getOutputSchemaJson(), r.getExecutionConfigJson(),
                r.getSecurityPolicyJson(), r.getRiskLevel(), r.getDefinitionHash(),
                r.getSchemaVersion(), r.getStatus(), r.getPublishedAt(), r.getCreatedAt(),
                r.getUpdatedAt(), orZero(r.getRowVersion()));
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }
}