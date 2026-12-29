package com.example.platform.workflow.infrastructure;

import com.example.platform.workflow.domain.WorkflowConfig;
import com.example.platform.workflow.domain.WorkflowRepository;
import com.example.platform.workflow.domain.WorkflowVersion;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * WorkflowRepository 的 MyBatis 实现（infrastructure 层；M6.1）。
 */
public class WorkflowRepositoryAdapter implements WorkflowRepository {

    private final WorkflowMapper mapper;

    public WorkflowRepositoryAdapter(WorkflowMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long insertWorkflow(WorkflowConfig w) {
        WorkflowMapper.WorkflowRow row = new WorkflowMapper.WorkflowRow();
        row.setId(w.id());
        row.setTenantId(w.tenantId());
        row.setCode(w.code());
        row.setName(w.name());
        row.setDescription(w.description());
        row.setWorkflowType(w.workflowType());
        row.setPublishedVersionId(w.publishedVersionId());
        row.setStatus(w.status());
        row.setCreatedAt(w.createdAt());
        row.setUpdatedAt(w.updatedAt());
        mapper.insertWorkflow(row);
        return w.id();
    }

    @Override
    public Optional<WorkflowConfig> findWorkflow(long tenantId, long workflowId) {
        return Optional.ofNullable(mapper.findWorkflow(tenantId, workflowId)).map(this::toConfig);
    }

    @Override
    public Optional<WorkflowConfig> findByCode(long tenantId, String code) {
        return Optional.ofNullable(mapper.findByCode(tenantId, code)).map(this::toConfig);
    }

    @Override
    public List<WorkflowConfig> listWorkflows(long tenantId, int limit, int offset) {
        return mapper.listWorkflows(tenantId, limit, offset).stream().map(this::toConfig).toList();
    }

    @Override
    public long countWorkflows(long tenantId) {
        return mapper.countWorkflows(tenantId);
    }

    @Override
    public int updateWorkflowPublished(long tenantId, long workflowId, long versionId,
                                       String status, long expectedRowVersion) {
        return mapper.updateWorkflowPublished(tenantId, workflowId, versionId, status,
                expectedRowVersion);
    }

    @Override
    public int updateWorkflowStatus(long tenantId, long workflowId, String status,
                                    long expectedRowVersion) {
        return mapper.updateWorkflowStatus(tenantId, workflowId, status, expectedRowVersion);
    }

    @Override
    public long insertVersion(WorkflowVersion v) {
        WorkflowMapper.WorkflowVersionRow row = new WorkflowMapper.WorkflowVersionRow();
        row.setId(v.id());
        row.setTenantId(v.tenantId());
        row.setWorkflowId(v.workflowId());
        row.setVersion(v.version());
        row.setVersionLabel(v.versionLabel());
        row.setDefinitionJson(v.definitionJson());
        row.setDefinitionHash(v.definitionHash());
        row.setSchemaVersion(v.schemaVersion());
        row.setDependencyHash(v.dependencyHash());
        row.setStatus(v.status());
        row.setPublishedAt(v.publishedAt());
        row.setCreatedAt(v.createdAt());
        row.setUpdatedAt(v.updatedAt());
        mapper.insertVersion(row);
        return v.id();
    }

    @Override
    public Optional<WorkflowVersion> findVersion(long tenantId, long versionId) {
        return Optional.ofNullable(mapper.findVersion(tenantId, versionId)).map(this::toVersion);
    }

    @Override
    public Optional<WorkflowVersion> findVersionOwned(long tenantId, long workflowId,
                                                      long versionId) {
        return Optional.ofNullable(mapper.findVersionOwned(tenantId, workflowId, versionId))
                .map(this::toVersion);
    }

    @Override
    public List<WorkflowVersion> listVersions(long tenantId, long workflowId) {
        return mapper.listVersions(tenantId, workflowId).stream().map(this::toVersion).toList();
    }

    @Override
    public Optional<WorkflowVersion> findLatestVersion(long tenantId, long workflowId) {
        return Optional.ofNullable(mapper.findLatestVersion(tenantId, workflowId))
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

    @Override
    public int markValidated(long tenantId, long versionId, String status,
                             long expectedRowVersion) {
        return mapper.markValidated(tenantId, versionId, status, expectedRowVersion);
    }

    private WorkflowConfig toConfig(WorkflowMapper.WorkflowRow r) {
        return new WorkflowConfig(orZero(r.getId()), orZero(r.getTenantId()), r.getCode(),
                r.getName(), r.getDescription(), r.getWorkflowType(), r.getPublishedVersionId(),
                r.getStatus(), r.getCreatedAt(), r.getUpdatedAt(), orZero(r.getRowVersion()));
    }

    private WorkflowVersion toVersion(WorkflowMapper.WorkflowVersionRow r) {
        return new WorkflowVersion(orZero(r.getId()), orZero(r.getTenantId()),
                orZero(r.getWorkflowId()), r.getVersion() == null ? 0 : r.getVersion(),
                r.getVersionLabel(), r.getDefinitionJson(), r.getDefinitionHash(),
                r.getSchemaVersion(), r.getDependencyHash(), r.getStatus(), r.getPublishedAt(),
                r.getCreatedAt(), r.getUpdatedAt(), orZero(r.getRowVersion()));
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }
}