package com.example.platform.task.application.projection;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.application.projection.ProjectionReconciliationService.Report;
import com.example.platform.task.domain.projection.ProjectionReconciliationRepository;
import com.example.platform.task.domain.projection.ProjectionReconciliationRepository.ReconciliationCandidate;
import com.example.platform.task.domain.projection.ReconciliationFactSource;
import com.example.platform.task.domain.projection.ReconciliationFactSource.EventFact;
import com.example.platform.task.domain.projection.ReconciliationFactSource.ExecutionFact;
import com.example.platform.task.domain.projection.ReconciliationFactSource.ReconciliationFacts;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ProjectionReconciliationService 单测（CONTRACT-008 §18）。
 */
class ProjectionReconciliationServiceTest {

    private static final long TENANT = 100001L;
    private static final long RUN = 20001L;
    private static final long TASK = 30001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-21T02:00:00Z"), ZoneOffset.UTC);

    /** 内存对账仓储。 */
    private static final class FakeReconRepo implements ProjectionReconciliationRepository {
        List<ReconciliationCandidate> candidates = new ArrayList<>();
        List<String> stateUpdates = new ArrayList<>();
        boolean lastRequired;
        String lastReason;

        @Override
        public List<ReconciliationCandidate> listReconciliationRequired(long tenantId, int limit) {
            return candidates;
        }

        @Override
        public void updateReconciliationState(long tenantId, long runId,
                                              boolean reconciliationRequired,
                                              String reconciliationReason, Long pendingGapSequence) {
            lastRequired = reconciliationRequired;
            lastReason = reconciliationReason;
            stateUpdates.add(runId + ":" + reconciliationRequired + ":" + reconciliationReason);
        }
    }

    /** 内存投影处理记录器（不真正走投影服务，只记录收到的事件信封）。 */
    private static final class RecordingProjection extends RunStatusProjectionService {
        List<Map<String, Object>> payloads = new ArrayList<>();

        RecordingProjection() {
            super(new com.example.platform.task.domain.projection.RunProjectionRepository() {
                @Override
                public java.util.Optional<RunRef> findRun(long t, long r) {
                    return java.util.Optional.empty();
                }

                @Override
                public java.util.Optional<RunRef> lockRun(long t, long r) {
                    return java.util.Optional.empty();
                }

                @Override
                public java.util.Optional<RunProjection> lockProjection(long t, long r) {
                    return java.util.Optional.empty();
                }

                @Override
                public void insertProjection(RunProjection p) {
                }

                @Override
                public void updateProjection(RunProjection p) {
                }

                @Override
                public java.util.Optional<TaskRef> lockTask(long t, long id) {
                    return java.util.Optional.empty();
                }

                @Override
                public java.util.Optional<TaskRef> findTask(long t, long id) {
                    return java.util.Optional.empty();
                }

                @Override
                public void updateTaskStatus(long t, long id, String status) {
                }

                @Override
                public java.util.List<com.example.platform.task.domain.projection.TaskStatusAggregation.RunState>
                        listRunStatesByTask(long t, long id) {
                    return java.util.List.of();
                }
            }, () -> 1L, CLOCK);
        }

        @Override
        public com.example.platform.task.domain.runtime.ProcessOutcome process(
                com.example.platform.task.domain.runtime.RuntimeEventEnvelope event) {
            payloads.add(event.payload());
            return com.example.platform.task.domain.runtime.ProcessOutcome.PROCESSED;
        }
    }

    private static ReconciliationCandidate candidate(long lastSeq) {
        return new ReconciliationCandidate(RUN, TASK, "RUNNING", lastSeq, 3L, "EVENT_SEQUENCE_GAP",
                40001L, "a".repeat(64));
    }

    private static EventFact event(long seq, String type, String payloadJson) {
        return new EventFact("e-" + seq, 40001L, seq, type, "1.0", payloadJson,
                Instant.parse("2026-12-21T01:59:00Z"));
    }

    private static ExecutionFact execution(long lastSeq, String status) {
        return new ExecutionFact(40001L, RUN, TASK, status, lastSeq, "a".repeat(64), null,
                null, null);
    }

    @Test
    void 重放缺失事件并清空核验标记() {
        FakeReconRepo repo = new FakeReconRepo();
        repo.candidates.add(candidate(1L));
        RecordingProjection projection = new RecordingProjection();
        ReconciliationFactSource source = (t, r, after, limit) -> new ReconciliationFacts(
                execution(3L, "SUCCESS"),
                List.of(event(2L, "ExecutionProgressed", "{\"status\":\"RUNNING\"}"),
                        event(3L, "ExecutionSucceeded", "{\"status\":\"SUCCEEDED\"}")),
                null);
        ProjectionReconciliationService svc = new ProjectionReconciliationService(
                repo, source, projection, CLOCK);

        Report report = svc.reconcileTenant(TENANT, 10);

        assertEquals(1, report.candidates());
        assertEquals(1, report.reconciled());
        assertEquals(0, report.stillPending());
        assertEquals(0, report.failed());
        assertEquals(2, projection.payloads.size(), "只重放缺口之后的事件（seq 2、3）");
        assertEquals("SUCCEEDED", projection.payloads.get(1).get("status"));
        assertEquals("RUNNING", projection.payloads.get(0).get("status"));
        assertTrue(!repo.lastRequired, "重放补齐后清空 reconciliation_required");
        assertEquals("RECONCILED", repo.lastReason);
    }

    @Test
    void Python无执行事实时保持核验标记() {
        FakeReconRepo repo = new FakeReconRepo();
        repo.candidates.add(candidate(1L));
        RecordingProjection projection = new RecordingProjection();
        ReconciliationFactSource source = (t, r, after, limit) ->
                new ReconciliationFacts(null, List.of(), null);
        ProjectionReconciliationService svc = new ProjectionReconciliationService(
                repo, source, projection, CLOCK);

        Report report = svc.reconcileTenant(TENANT, 10);
        assertEquals(0, report.reconciled());
        assertTrue(repo.lastRequired);
        assertEquals("NO_EXECUTION_FACT", repo.lastReason);
        assertEquals(0, projection.payloads.size());
    }

    @Test
    void 上游不可用时保持核验标记failClosed() {
        FakeReconRepo repo = new FakeReconRepo();
        repo.candidates.add(candidate(1L));
        RecordingProjection projection = new RecordingProjection();
        ReconciliationFactSource source = (t, r, after, limit) -> {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503, "down");
        };
        ProjectionReconciliationService svc = new ProjectionReconciliationService(
                repo, source, projection, CLOCK);

        Report report = svc.reconcileTenant(TENANT, 10);
        assertEquals(1, report.failed());
        assertEquals(0, report.reconciled());
        // 未调用 update 清核验标记
        assertTrue(repo.stateUpdates.isEmpty());
    }

    @Test
    void UNKNOWN执行事实映射为WAITING且带核验标记() {
        FakeReconRepo repo = new FakeReconRepo();
        repo.candidates.add(candidate(1L));
        RecordingProjection projection = new RecordingProjection();
        ReconciliationFactSource source = (t, r, after, limit) -> new ReconciliationFacts(
                execution(2L, "UNKNOWN"),
                List.of(event(2L, "ExecutionOutcomeUnknown", "{}")),
                null);
        ProjectionReconciliationService svc = new ProjectionReconciliationService(
                repo, source, projection, CLOCK);

        svc.reconcileTenant(TENANT, 10);
        assertEquals(1, projection.payloads.size());
        assertEquals("WAITING", projection.payloads.get(0).get("status"),
                "UNKNOWN 不得折叠为 FAILED");
        assertEquals(true, projection.payloads.get(0).get("reconciliationRequired"));
    }

    @Test
    void 重放后仍落后于执行事实时保持核验() {
        FakeReconRepo repo = new FakeReconRepo();
        repo.candidates.add(candidate(1L));
        RecordingProjection projection = new RecordingProjection();
        // 事件只到 seq 2，但执行事实 lastEventSequence=5 → 仍落后
        ReconciliationFactSource source = (t, r, after, limit) -> new ReconciliationFacts(
                execution(5L, "SUCCESS"),
                List.of(event(2L, "ExecutionProgressed", "{\"status\":\"RUNNING\"}")),
                null);
        ProjectionReconciliationService svc = new ProjectionReconciliationService(
                repo, source, projection, CLOCK);

        Report report = svc.reconcileTenant(TENANT, 10);
        assertEquals(1, report.stillPending());
        assertTrue(repo.lastRequired);
    }

    @Test
    void 无候选时直接返回零报告() {
        FakeReconRepo repo = new FakeReconRepo();
        ProjectionReconciliationService svc = new ProjectionReconciliationService(
                repo, (t, r, after, limit) -> new ReconciliationFacts(null, List.of(), null),
                new RecordingProjection(), CLOCK);
        Report report = svc.reconcileTenant(TENANT, 10);
        assertEquals(0, report.candidates());
        assertEquals(0, report.reconciled());
    }
}