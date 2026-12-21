package com.example.platform.task.infrastructure.projection;

import com.example.platform.task.domain.projection.RunProjectionRepository;
import com.example.platform.task.domain.projection.TaskStatusAggregation;

import java.util.Optional;

/**
 * RunProjectionRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class RunProjectionRepositoryAdapter implements RunProjectionRepository {

    private final RunProjectionMapper mapper;

    public RunProjectionRepositoryAdapter(RunProjectionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<RunRef> findRun(long tenantId, long runId) {
        return toRunRef(mapper.findRun(tenantId, runId));
    }

    @Override
    public Optional<RunRef> lockRun(long tenantId, long runId) {
        return toRunRef(mapper.lockRun(tenantId, runId));
    }

    @Override
    public Optional<RunProjection> lockProjection(long tenantId, long runId) {
        return Optional.ofNullable(mapper.lockProjection(tenantId, runId))
                .map(RunProjectionRepositoryAdapter::toView);
    }

    @Override
    public void insertProjection(RunProjection projection) {
        mapper.insertProjection(toRow(projection));
    }

    @Override
    public void updateProjection(RunProjection projection) {
        mapper.updateProjection(toRow(projection));
    }

    @Override
    public Optional<TaskRef> lockTask(long tenantId, long taskId) {
        return toTaskRef(mapper.lockTask(tenantId, taskId));
    }

    @Override
    public Optional<TaskRef> findTask(long tenantId, long taskId) {
        return toTaskRef(mapper.findTask(tenantId, taskId));
    }

    @Override
    public void updateTaskStatus(long tenantId, long taskId, String status) {
        mapper.updateTaskStatus(tenantId, taskId, status);
    }

    @Override
    public java.util.List<TaskStatusAggregation.RunState> listRunStatesByTask(long tenantId,
                                                                             long taskId) {
        return mapper.listRunStatesByTask(tenantId, taskId).stream()
                .map(r -> new TaskStatusAggregation.RunState(
                        r.getStatus(), Boolean.TRUE.equals(r.getReconciliationRequired()),
                        r.getWaitingReason()))
                .toList();
    }

    private static Optional<RunRef> toRunRef(RunProjectionMapper.RunRow row) {
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new RunRef(
                row.getId() == null ? 0L : row.getId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getTaskId(),
                row.getManifestHash()));
    }

    private static Optional<TaskRef> toTaskRef(RunProjectionMapper.TaskRow row) {
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new TaskRef(row.getId() == null ? 0L : row.getId(), row.getStatus()));
    }

    private static RunProjection toView(RunProjectionMapper.ProjectionRow r) {
        return new RunProjection(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getRunId() == null ? 0L : r.getRunId(),
                r.getStatus(),
                r.getProgressPercent(),
                r.getCurrentStage(),
                r.getStatusMessage(),
                r.getLastEventId(),
                r.getLastEventSequence(),
                r.getWaitingReason(),
                r.getErrorCode(),
                Boolean.TRUE.equals(r.getReconciliationRequired()),
                r.getReconciliationReason(),
                r.getPendingGapSequence(),
                r.getCurrentExecutionId(),
                r.getSourceUpdatedAt(),
                r.getProjectedAt(),
                r.getRowVersion() == null ? 0L : r.getRowVersion());
    }

    private static RunProjectionMapper.ProjectionRow toRow(RunProjection p) {
        RunProjectionMapper.ProjectionRow r = new RunProjectionMapper.ProjectionRow();
        r.setId(p.id());
        r.setTenantId(p.tenantId());
        r.setRunId(p.runId());
        r.setStatus(p.status());
        r.setProgressPercent(p.progressPercent());
        r.setCurrentStage(p.currentStage());
        r.setStatusMessage(p.statusMessage());
        r.setLastEventId(p.lastEventId());
        r.setLastEventSequence(p.lastEventSequence());
        r.setWaitingReason(p.waitingReason());
        r.setErrorCode(p.errorCode());
        r.setReconciliationRequired(p.reconciliationRequired());
        r.setReconciliationReason(p.reconciliationReason());
        r.setPendingGapSequence(p.pendingGapSequence());
        r.setCurrentExecutionId(p.currentExecutionId());
        r.setSourceUpdatedAt(p.sourceUpdatedAt());
        r.setProjectedAt(p.projectedAt());
        r.setRowVersion(p.rowVersion());
        return r;
    }
}