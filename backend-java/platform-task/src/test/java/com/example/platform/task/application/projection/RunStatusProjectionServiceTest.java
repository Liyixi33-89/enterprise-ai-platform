package com.example.platform.task.application.projection;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.projection.RunProjectionRepository;
import com.example.platform.task.domain.runtime.ProcessOutcome;
import com.example.platform.task.domain.runtime.RuntimeEventEnvelope;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RunStatusProjectionService 单测（CONTRACT-008 §8；M1.3）。
 */
class RunStatusProjectionServiceTest {

    private static final long TENANT = 100001L;
    private static final long RUN = 100004L;
    private static final long TASK = 100005L;
    private static final Instant NOW = Instant.parse("2026-12-18T09:30:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final class FakeRepo implements RunProjectionRepository {
        RunRef run = new RunRef(RUN, TENANT, TASK, "a".repeat(64));
        RunProjection projection;
        TaskRef task = new TaskRef(TASK, "CREATED");
        int updates;
        int taskUpdates;
        boolean missing;
        java.util.List<com.example.platform.task.domain.projection.TaskStatusAggregation.RunState>
                runStates = null;

        @Override
        public Optional<RunRef> findRun(long tenantId, long runId) {
            return !missing && runId == RUN ? Optional.of(run) : Optional.empty();
        }

        @Override
        public Optional<RunRef> lockRun(long tenantId, long runId) {
            return findRun(tenantId, runId);
        }

        @Override
        public Optional<RunProjection> lockProjection(long tenantId, long runId) {
            return Optional.ofNullable(projection);
        }

        @Override
        public void insertProjection(RunProjection p) {
            projection = p;
        }

        @Override
        public void updateProjection(RunProjection p) {
            projection = p;
            updates++;
        }

        @Override
        public Optional<TaskRef> lockTask(long tenantId, long taskId) {
            return Optional.of(task);
        }

        @Override
        public Optional<TaskRef> findTask(long tenantId, long taskId) {
            return Optional.of(task);
        }

        @Override
        public void updateTaskStatus(long tenantId, long taskId, String status) {
            task = new TaskRef(taskId, status);
            taskUpdates++;
        }

        @Override
        public java.util.List<com.example.platform.task.domain.projection.TaskStatusAggregation.RunState>
                listRunStatesByTask(long tenantId, long taskId) {
            if (runStates != null) {
                return runStates;
            }
            return java.util.List.of(new com.example.platform.task.domain.projection.TaskStatusAggregation.RunState(
                    projection == null ? "ACCEPTED" : projection.status(),
                    projection != null && projection.reconciliationRequired(),
                    projection == null ? null : projection.waitingReason()));
        }
    }

    private static RuntimeEventEnvelope event(long seq, String status, Map<String, Object> extra) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId", String.valueOf(RUN));
        payload.put("taskId", String.valueOf(TASK));
        payload.put("executionId", "40001");
        payload.put("status", status);
        payload.put("eventSeq", seq);
        payload.put("occurredAt", "2026-12-18T09:29:00Z");
        payload.putAll(extra);
        return new RuntimeEventEnvelope(UUID.randomUUID(), TENANT,
                RunStatusProjectionService.EVENT_TYPE, "1.0", "python-ai-engine", payload, NOW);
    }

    @Test
    void 首次事件创建投影并推进Task状态() {
        FakeRepo repo = new FakeRepo();
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);

        ProcessOutcome out = svc.process(event(1, "RUNNING", Map.of()));
        assertEquals(ProcessOutcome.PROCESSED, out);
        assertEquals("RUNNING", repo.projection.status());
        assertEquals(1L, repo.projection.lastEventSequence());
        assertEquals(40001L, repo.projection.currentExecutionId());
        assertEquals("RUNNING", repo.task.status());
        assertEquals(1, repo.taskUpdates);
    }

    @Test
    void 重复事件幂等忽略() {
        FakeRepo repo = new FakeRepo();
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);
        svc.process(event(1, "RUNNING", Map.of()));
        int before = repo.updates;
        int taskBefore = repo.taskUpdates;

        ProcessOutcome out = svc.process(event(1, "FAILED", Map.of()));
        assertEquals(ProcessOutcome.IGNORED, out);
        assertEquals(before, repo.updates, "重复事件不得改写投影");
        assertEquals(taskBefore, repo.taskUpdates);
    }

    @Test
    void 乱序旧事件不得回退状态() {
        FakeRepo repo = new FakeRepo();
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);
        svc.process(event(1, "RUNNING", Map.of()));
        svc.process(event(2, "SUCCEEDED", Map.of()));
        ProcessOutcome out = svc.process(event(2, "RUNNING", Map.of()));
        assertEquals(ProcessOutcome.IGNORED, out);
        assertEquals("SUCCEEDED", repo.projection.status());
    }

    @Test
    void 事件缺口标核验且返回RETRY_WAIT不推进序号() {
        FakeRepo repo = new FakeRepo();
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);
        svc.process(event(1, "RUNNING", Map.of()));
        ProcessOutcome out = svc.process(event(4, "SUCCEEDED", Map.of()));
        assertEquals(ProcessOutcome.RETRY_WAIT, out);
        assertEquals(1L, repo.projection.lastEventSequence(), "缺口事件不得推进序号");
        assertEquals("RUNNING", repo.projection.status());
        assertTrue(repo.projection.reconciliationRequired());
        assertEquals(4L, repo.projection.pendingGapSequence());
    }

    @Test
    void UNKNOWN投影为WAITING且需核验不折叠失败() {
        FakeRepo repo = new FakeRepo();
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);
        svc.process(event(1, "RUNNING", Map.of()));
        ProcessOutcome out = svc.process(event(2, "WAITING",
                Map.of("waitingReason", "RECONCILIATION", "reconciliationRequired", true,
                        "errorCode", "TOOL_RESULT_UNKNOWN")));
        assertEquals(ProcessOutcome.PROCESSED, out);
        assertEquals("WAITING", repo.projection.status());
        assertEquals("RECONCILIATION", repo.projection.waitingReason());
        assertTrue(repo.projection.reconciliationRequired());
        assertEquals("TOOL_RESULT_UNKNOWN", repo.projection.reconciliationReason());
        assertEquals("WAITING", repo.task.status());
    }

    @Test
    void 终态保护后不同状态事件被忽略() {
        FakeRepo repo = new FakeRepo();
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);
        svc.process(event(1, "RUNNING", Map.of()));
        svc.process(event(2, "SUCCEEDED", Map.of()));
        ProcessOutcome out = svc.process(event(3, "FAILED", Map.of()));
        assertEquals(ProcessOutcome.IGNORED, out);
        assertEquals("SUCCEEDED", repo.projection.status());
        assertEquals("SUCCEEDED", repo.task.status());
    }

    @Test
    void 执行层SUCCESS投影值被拒绝() {
        FakeRepo repo = new FakeRepo();
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.process(event(1, "SUCCESS", Map.of())));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, ex.code());
        assertEquals(422, ex.httpStatus());
    }

    @Test
    void CANCEL_REQUESTED带finishedAt被拒绝() {
        FakeRepo repo = new FakeRepo();
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.process(event(1, "CANCEL_REQUESTED",
                        Map.of("finishedAt", "2026-12-18T09:29:00Z"))));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, ex.code());
    }

    @Test
    void 绑定taskId不一致返回403() {
        FakeRepo repo = new FakeRepo();
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId", String.valueOf(RUN));
        payload.put("taskId", "999999");
        payload.put("executionId", "40001");
        payload.put("status", "RUNNING");
        payload.put("eventSeq", 1);
        RuntimeEventEnvelope e = new RuntimeEventEnvelope(UUID.randomUUID(), TENANT,
                RunStatusProjectionService.EVENT_TYPE, "1.0", "python-ai-engine", payload, NOW);
        PlatformException ex = assertThrows(PlatformException.class, () -> svc.process(e));
        assertEquals(ErrorCode.SEC_RUN_BINDING_MISMATCH, ex.code());
    }

    @Test
    void 多Run聚合Task状态按优先级() {
        FakeRepo repo = new FakeRepo();
        // 两个 Run：一个 SUCCEEDED、一个 RUNNING → Task=RUNNING
        repo.runStates = java.util.List.of(
                new com.example.platform.task.domain.projection.TaskStatusAggregation.RunState("SUCCEEDED", false, null),
                new com.example.platform.task.domain.projection.TaskStatusAggregation.RunState("RUNNING", false, null));
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);
        svc.process(event(1, "RUNNING", Map.of()));
        assertEquals("RUNNING", repo.task.status());

        // 任一 Run 需要核验 → Task=WAITING（不得宣告终态）
        repo.runStates = java.util.List.of(
                new com.example.platform.task.domain.projection.TaskStatusAggregation.RunState("SUCCEEDED", false, null),
                new com.example.platform.task.domain.projection.TaskStatusAggregation.RunState("WAITING", true, "RECONCILIATION"));
        svc.process(event(2, "SUCCEEDED", Map.of()));
        assertEquals("WAITING", repo.task.status());

        // 全部成功 → Task=SUCCEEDED
        repo.runStates = java.util.List.of(
                new com.example.platform.task.domain.projection.TaskStatusAggregation.RunState("SUCCEEDED", false, null),
                new com.example.platform.task.domain.projection.TaskStatusAggregation.RunState("SUCCEEDED", false, null));
        FakeRepo repo2 = new FakeRepo();
        repo2.runStates = repo.runStates;
        RunStatusProjectionService svc2 = new RunStatusProjectionService(repo2, () -> 900L, CLOCK);
        svc2.process(event(1, "SUCCEEDED", Map.of()));
        assertEquals("SUCCEEDED", repo2.task.status());
    }

    @Test
    void Run不存在返回404() {
        FakeRepo repo = new FakeRepo();
        repo.missing = true;
        RunStatusProjectionService svc = new RunStatusProjectionService(repo, () -> 900L, CLOCK);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.process(event(1, "RUNNING", Map.of())));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, ex.code());
        assertNull(repo.projection);
    }
}