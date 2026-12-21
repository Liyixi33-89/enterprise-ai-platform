package com.example.platform.task.infrastructure.projection;

import com.example.platform.task.domain.projection.ProjectionReconciliationRepository;

import java.util.List;

/**
 * ProjectionReconciliationRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class ProjectionReconciliationAdapter implements ProjectionReconciliationRepository {

    private final com.example.platform.task.infrastructure.projection.RunProjectionMapper mapper;

    public ProjectionReconciliationAdapter(
            com.example.platform.task.infrastructure.projection.RunProjectionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<ReconciliationCandidate> listReconciliationRequired(long tenantId, int limit) {
        return mapper.listReconciliationRequired(tenantId, limit).stream()
                .map(r -> new ReconciliationCandidate(
                        r.getRunId() == null ? 0L : r.getRunId(), r.getTaskId(), r.getStatus(),
                        r.getLastEventSequence(), r.getPendingGapSequence(),
                        r.getReconciliationReason(), r.getCurrentExecutionId(), r.getManifestHash()))
                .toList();
    }

    @Override
    public void updateReconciliationState(long tenantId, long runId,
                                          boolean reconciliationRequired,
                                          String reconciliationReason, Long pendingGapSequence) {
        mapper.updateReconciliationState(tenantId, runId, reconciliationRequired,
                reconciliationReason, pendingGapSequence);
    }
}