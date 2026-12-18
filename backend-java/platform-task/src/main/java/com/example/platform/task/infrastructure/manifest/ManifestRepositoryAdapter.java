package com.example.platform.task.infrastructure.manifest;

import com.example.platform.task.domain.manifest.ManifestRepository;

import java.util.Optional;

/**
 * ManifestRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class ManifestRepositoryAdapter implements ManifestRepository {

    private final ManifestMapper mapper;

    public ManifestRepositoryAdapter(ManifestMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ManifestSnapshot> findByRun(long tenantId, long runId) {
        ManifestMapper.ManifestRow row = mapper.findByRun(tenantId, runId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new ManifestSnapshot(
                row.getId() == null ? 0L : row.getId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getRunId() == null ? 0L : row.getRunId(),
                row.getManifestHash(), row.getSchemaVersion(), row.getContent(),
                row.getEntryType(),
                row.getEntryVersionId() == null ? 0L : row.getEntryVersionId(),
                row.getDependencyCount() == null ? 0 : row.getDependencyCount(),
                row.getDependencyHash(), row.getResourceHash(),
                row.getDeadlineAt(), row.getCreatedAt()));
    }
}