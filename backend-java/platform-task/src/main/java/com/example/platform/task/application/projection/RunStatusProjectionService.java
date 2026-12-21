package com.example.platform.task.application.projection;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.projection.ProjectionApplyDecision;
import com.example.platform.task.domain.projection.RunProjectionRepository;
import com.example.platform.task.domain.projection.RunProjectionRepository.RunProjection;
import com.example.platform.task.domain.projection.RunProjectionRepository.RunRef;
import com.example.platform.task.domain.projection.RunProjectionRepository.TaskRef;
import com.example.platform.task.domain.runtime.ProcessOutcome;
import com.example.platform.task.domain.runtime.RunStatus;
import com.example.platform.task.domain.runtime.RuntimeEventEnvelope;
import com.example.platform.task.domain.runtime.RuntimeEventProcessor;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * RunStatusChanged 事件消费 → Run/Task 状态投影（CONTRACT-008 §8 / §14；M1.3）。
 *
 * <p>处理顺序（CONTRACT-008 §8.3）：
 * 租户来自服务身份 → Run 存在与 taskId 绑定校验 → 行锁（Run → Task → 投影）→ 事件序号判定
 * （重复/旧事件忽略、缺口暂缓并标核验、终态保护）→ 更新投影与 Task 状态。
 *
 * <p>⚠️ 投影不是执行事实的替代品：本类只依据已校验的 Python 事件更新 Java 侧视图。
 */
public class RunStatusProjectionService implements RuntimeEventProcessor {

    public static final String EVENT_TYPE = "RunStatusChanged";

    private final RunProjectionRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public RunStatusProjectionService(RunProjectionRepository repository, IdGenerator idGenerator,
                                      Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public boolean supports(String eventType) {
        return EVENT_TYPE.equals(eventType);
    }

    /**
     * {@inheritDoc}
     *
     * <p>⚠️ 不开独立事务：由 {@code RuntimeEventService#register} 统一事务边界
     * （Inbox 登记 + 投影变更 + 消费状态同事务提交，DB-011 §10.1）。
     * 若本方法自开 REQUIRED 事务并在校验失败时抛出，外层捕获后会因 rollback-only
     * 标记在提交时抛 UnexpectedRollbackException。
     */
    @Override
    public ProcessOutcome process(RuntimeEventEnvelope event) {
        Map<String, Object> payload = event.payload();
        if (payload == null) {
            throw invalid("payload is required.");
        }
        long runId = requireLong(payload.get("runId"), "runId");
        long executionId = requireLong(payload.get("executionId"), "executionId");
        long eventSeq = requireLong(payload.get("eventSeq"), "eventSeq");
        if (eventSeq < 1) {
            throw invalid("eventSeq must be >= 1.");
        }
        String statusCode = requireText(payload.get("status"), "status");
        RunStatus status = RunStatus.fromCode(statusCode).orElseThrow(() -> invalid(
                "status is not a Run projection status (DEC-API-003)."));
        Long taskId = optionalLong(payload.get("taskId"), "taskId");
        String waitingReason = optionalText(payload.get("waitingReason"));
        String errorCode = optionalText(payload.get("errorCode"));
        boolean reconciliationRequired = optionalBoolean(payload.get("reconciliationRequired"));
        Instant occurredAt = parseInstant(optionalText(payload.get("occurredAt")));
        if (status == RunStatus.CANCEL_REQUESTED && optionalText(payload.get("finishedAt")) != null) {
            throw invalid("CANCEL_REQUESTED must not carry finishedAt (CONTRACT-008 §7.6).");
        }

        long tenantId = event.tenantId();
        RunRef run = repository.lockRun(tenantId, runId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Run not found."));
        // 绑定校验：payload.taskId 必须与 Run 绑定一致（存在时）
        if (taskId != null && run.taskId() != null && !taskId.equals(run.taskId())) {
            throw new PlatformException(ErrorCode.SEC_RUN_BINDING_MISMATCH, 403,
                    "Event taskId does not match run binding.");
        }
        Long boundTaskId = run.taskId();
        Optional<TaskRef> task = boundTaskId == null
                ? Optional.empty()
                : repository.lockTask(tenantId, boundTaskId);

        Instant now = clock.instant();
        RunProjection current = repository.lockProjection(tenantId, runId).orElse(null);
        if (current == null) {
            current = new RunProjection(idGenerator.nextId(), tenantId, runId, RunStatus.ACCEPTED.name(),
                    null, null, null, null, 0L, null, null, false, null, null, null,
                    null, now, 0L);
            repository.insertProjection(current);
        }

        ProjectionApplyDecision.Current view = new ProjectionApplyDecision.Current(
                current.status(), current.lastEventSequence(), current.pendingGapSequence());
        ProjectionApplyDecision.Incoming incoming = new ProjectionApplyDecision.Incoming(
                eventSeq, event.messageId().toString(), status, waitingReason, errorCode,
                reconciliationRequired, executionId, occurredAt == null ? now : occurredAt);
        ProjectionApplyDecision.Decision decision = ProjectionApplyDecision.decide(view, incoming);

        switch (decision.outcome()) {
            case STALE_IGNORED, TERMINAL_IGNORED -> {
                return ProcessOutcome.IGNORED;
            }
            case GAP_DEFERRED -> {
                // 缺口：不推进状态/序号，只登记待补序号与核验标记（CONTRACT-008 §8.4/§8.5）
                RunProjection pending = new RunProjection(current.id(), current.tenantId(),
                        current.runId(), current.status(), current.progressPercent(),
                        current.currentStage(), current.statusMessage(), current.lastEventId(),
                        current.lastEventSequence(), current.waitingReason(), current.errorCode(),
                        true, decision.reconciliationReason(), decision.pendingGapSequence(),
                        current.currentExecutionId(), current.sourceUpdatedAt(), now,
                        current.rowVersion());
                repository.updateProjection(pending);
                return ProcessOutcome.RETRY_WAIT;
            }
            case APPLIED -> {
                // 事件序号推进；WAITING 且无原因时按 reconciliationRequired/缺省补 reason
                RunProjection updated = new RunProjection(current.id(), current.tenantId(),
                        current.runId(), status.name(), current.progressPercent(),
                        current.currentStage(), current.statusMessage(), event.messageId().toString(),
                        eventSeq, decision.waitingReason(), errorCode, decision.reconciliationRequired(),
                        decision.reconciliationReason(), decision.pendingGapSequence(),
                        executionId, occurredAt == null ? now : occurredAt, now, current.rowVersion());
                repository.updateProjection(updated);

                if (task.isPresent()) {
                    // 多 Run 聚合（DB-007 §17 / state-projection.yaml aggregateRules）；
                    // 单 Run 时退化为同名映射（结果与 ProjectionMapping.toTaskStatus 一致）
                    java.util.List<com.example.platform.task.domain.projection.TaskStatusAggregation.RunState> runStates =
                            repository.listRunStatesByTask(tenantId, boundTaskId);
                    String newTaskStatus = runStates.isEmpty()
                            ? ProjectionApplyDecision.taskStatusFor(status).name()
                            : com.example.platform.task.domain.projection.TaskStatusAggregation
                                    .aggregate(runStates).name();
                    String oldTaskStatus = task.get().status();
                    if (!newTaskStatus.equals(oldTaskStatus)) {
                        repository.updateTaskStatus(tenantId, boundTaskId, newTaskStatus);
                    }
                }
                return ProcessOutcome.PROCESSED;
            }
            default -> throw new IllegalStateException("unexpected projection outcome: " + decision.outcome());
        }
    }

    private static PlatformException invalid(String message) {
        return new PlatformException(ErrorCode.COMMON_SCHEMA_INVALID, 422, message);
    }

    private static String requireText(Object value, String field) {
        String text = optionalText(value);
        if (text == null) {
            throw invalid(field + " is required.");
        }
        return text;
    }

    private static String optionalText(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private static long requireLong(Object value, String field) {
        Long parsed = optionalLong(value, field);
        if (parsed == null) {
            throw invalid(field + " is required.");
        }
        return parsed;
    }

    private static Long optionalLong(Object value, String field) {
        String text = optionalText(value);
        if (text == null) {
            return null;
        }
        try {
            long parsed = Long.parseLong(text);
            if (parsed <= 0) {
                throw invalid(field + " must be a positive integer.");
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw invalid(field + " must be an integer.");
        }
    }

    private static boolean optionalBoolean(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }

    private static Instant parseInstant(String text) {
        if (text == null) {
            return null;
        }
        try {
            return Instant.parse(text);
        } catch (RuntimeException ex) {
            throw invalid("occurredAt must be ISO-8601 instant.");
        }
    }
}