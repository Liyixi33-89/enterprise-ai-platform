package com.example.platform.task.infrastructure.run;

import com.example.platform.task.domain.run.RunRepository;

import java.time.Instant;
import java.util.Optional;

/**
 * {@link RunRepository} 的 MyBatis 实现（Infrastructure 层）。
 *
 * <p>⚠️ 幂等键冲突（tenant_id + request_id 唯一）由调用方在事务内预检 + 唯一约束兜底：
 * 这里不吞异常，交由 application 层按「已有 Run 返回 202」语义处理。
 */
public class RunRepositoryAdapter implements RunRepository {

    private final RunCreateMapper mapper;

    public RunRepositoryAdapter(RunCreateMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<RunRequestRef> findRunByRequestId(long tenantId, String requestId) {
        RunCreateMapper.RunRequestRow row = mapper.findRunByRequestId(tenantId, requestId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new RunRequestRef(
                row.getId() == null ? 0L : row.getId(),
                row.getTaskId() == null ? 0L : row.getTaskId()));
    }

    @Override
    public long insertTask(NewTask task) {
        RunCreateMapper.TaskInsert row = new RunCreateMapper.TaskInsert();
        row.setId(task.id());
        row.setTenantId(task.tenantId());
        row.setTaskCode(task.taskCode());
        row.setOwnerUserId(task.ownerUserId());
        row.setTaskType(task.taskType());
        row.setTitle(task.title());
        row.setStatus(task.status());
        mapper.insertTask(row);
        return task.id();
    }

    @Override
    public void insertRun(NewRun run) {
        RunCreateMapper.RunInsert row = new RunCreateMapper.RunInsert();
        row.setId(run.id());
        row.setTenantId(run.tenantId());
        row.setRunCode(run.runCode());
        row.setTaskId(run.taskId());
        row.setOwnerUserId(run.ownerUserId());
        row.setRunType(run.runType());
        row.setTargetId(run.targetId());
        row.setTargetVersionId(run.targetVersionId());
        row.setManifestId(run.manifestId());
        row.setManifestHash(run.manifestHash());
        row.setRequestId(run.requestId());
        row.setDeadlineAt(run.deadlineAt());
        mapper.insertRun(row);
    }

    @Override
    public void insertManifest(NewManifest manifest) {
        RunCreateMapper.ManifestInsert row = new RunCreateMapper.ManifestInsert();
        row.setId(manifest.id());
        row.setTenantId(manifest.tenantId());
        row.setRunId(manifest.runId());
        row.setManifestHash(manifest.manifestHash());
        row.setSchemaVersion(manifest.schemaVersion());
        row.setContentJson(manifest.contentJson());
        row.setEntryType(manifest.entryType());
        row.setEntryVersionId(manifest.entryVersionId());
        row.setDependencyCount(0);
        row.setDependencyHash(manifest.dependencyHash());
        row.setDeadlineAt(manifest.deadlineAt());
        mapper.insertManifest(row);
    }

    @Override
    public void insertProjection(NewProjection projection) {
        RunCreateMapper.ProjectionInsert row = new RunCreateMapper.ProjectionInsert();
        row.setId(projection.id());
        row.setTenantId(projection.tenantId());
        row.setRunId(projection.runId());
        row.setStatus(projection.status());
        row.setProjectedAt(projection.projectedAt());
        mapper.insertProjection(row);
    }

    @Override
    public void markRunControlIntent(long tenantId, long runId, boolean cancel, Instant at) {
        if (cancel) {
            mapper.markCancelIntent(tenantId, runId, at);
        } else {
            mapper.markResumeIntent(tenantId, runId, at);
        }
    }
}