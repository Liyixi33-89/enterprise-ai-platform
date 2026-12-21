package com.example.platform.task.application.run;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.outbox.OutboxPort;
import com.example.platform.common.outbox.OutboxPort.OutboxMessage;
import com.example.platform.task.domain.projection.RunProjectionRepository;
import com.example.platform.task.domain.run.RunRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RunControlService 单测（CONTRACT-008 §7.6/§16；M2.1 控制命令）。
 *
 * <p>验证：取消为控制意图（CANCEL_REQUESTED，不直接终态）、重复取消幂等、
 * UNKNOWN 核验中拒绝取消/恢复、终态拒绝、恢复使用原 Manifest 哈希。
 */
class RunControlServiceTest {

    private static final long TENANT = 100001L;
    private static final long USER = 9001L;
    private static final long RUN = 20001L;
    private static final long TASK = 30001L;
    private static final String MANIFEST = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final class FakeProjectionRepo implements RunProjectionRepository {
        String status = "RUNNING";
        boolean reconciliationRequired = false;

        @Override public Optional<RunRef> findRun(long t, long r) {
            return Optional.of(new RunRef(RUN, TENANT, TASK, MANIFEST));
        }
        @Override public Optional<RunRef> lockRun(long t, long r) { return findRun(t, r); }
        @Override public Optional<RunProjection> lockProjection(long t, long r) {
            return Optional.of(new RunProjection(1L, TENANT, RUN, status, null, null, null,
                    null, 0L, null, null, reconciliationRequired, null, null, 40001L, null, NOW, 1L));
        }
        @Override public void insertProjection(RunProjection p) { }
        @Override public void updateProjection(RunProjection p) { status = p.status(); }
        @Override public Optional<TaskRef> lockTask(long t, long id) { return Optional.empty(); }
        @Override public Optional<TaskRef> findTask(long t, long id) { return Optional.empty(); }
        @Override public void updateTaskStatus(long t, long id, String s) { }
        @Override public List<com.example.platform.task.domain.projection.TaskStatusAggregation.RunState>
                listRunStatesByTask(long t, long id) { return List.of(); }
    }

    private static final class FakeRunRepo implements RunRepository {
        final List<String> controlIntents = new ArrayList<>();
        @Override public Optional<RunRequestRef> findRunByRequestId(long t, String r) { return Optional.empty(); }
        @Override public long insertTask(NewTask task) { return 0; }
        @Override public void insertRun(NewRun run) { }
        @Override public void insertManifest(NewManifest manifest) { }
        @Override public void insertProjection(NewProjection projection) { }
        @Override public void markRunControlIntent(long tenantId, long runId, boolean cancel, Instant at) {
            controlIntents.add((cancel ? "cancel" : "resume") + ":" + runId);
        }
    }

    private static final class FakeOutbox implements OutboxPort {
        final List<OutboxMessage> messages = new ArrayList<>();
        @Override public boolean append(OutboxMessage message) { messages.add(message); return true; }
        @Override public List<OutboxMessage> claim(int l, String o, Instant u) { return List.of(); }
        @Override public int markPublished(UUID m, long f, Instant p) { return 0; }
        @Override public boolean markFailed(UUID m, long f, String c, String msg, Instant n) { return false; }
        @Override public OutboxMessage findByMessageId(long t, UUID m) { return null; }
    }

    @Test
    void 取消记录意图并追加CancelRun命令且重复取消幂等() {
        FakeProjectionRepo projection = new FakeProjectionRepo();
        projection.status = "RUNNING";
        FakeRunRepo runRepo = new FakeRunRepo();
        FakeOutbox outbox = new FakeOutbox();
        RunControlService svc = new RunControlService(runRepo, projection, outbox, CLOCK);

        RunControlService.ControlResult result = svc.cancel(TENANT, USER, RUN, "USER_REQUEST");
        assertEquals("CANCEL_REQUESTED", result.status());
        assertTrue(runRepo.controlIntents.contains("cancel:" + RUN));
        assertEquals(1, outbox.messages.size());
        OutboxMessage msg = outbox.messages.get(0);
        assertEquals("CancelRun", msg.messageType());
        assertTrue(msg.payloadJson().contains("\"type\":\"CancelRun\""));
        assertTrue(msg.payloadJson().contains("\"reason\":\"USER_REQUEST\""));

        // 已请求取消（投影 CANCEL_REQUESTED）→ 重复取消幂等，不追加新命令
        projection.status = "CANCEL_REQUESTED";
        RunControlService.ControlResult again = svc.cancel(TENANT, USER, RUN, "USER_REQUEST");
        assertEquals("CANCEL_REQUESTED", again.status());
        assertEquals(1, outbox.messages.size(), "重复取消不得追加新命令");
    }

    @Test
    void UNKNOWN核验中的Run拒绝取消与恢复() {
        FakeProjectionRepo projection = new FakeProjectionRepo();
        projection.status = "WAITING";
        projection.reconciliationRequired = true;
        RunControlService svc = new RunControlService(
                new FakeRunRepo(), projection, new FakeOutbox(), CLOCK);

        PlatformException cancel = assertThrows(PlatformException.class,
                () -> svc.cancel(TENANT, USER, RUN, "USER_REQUEST"));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, cancel.code());
        PlatformException resume = assertThrows(PlatformException.class,
                () -> svc.resume(TENANT, USER, RUN, "checkpoint://run/1"));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, resume.code());
    }

    @Test
    void 终态Run拒绝取消恢复() {
        for (String terminal : new String[]{"SUCCEEDED", "FAILED", "CANCELED", "TIMED_OUT", "REJECTED"}) {
            FakeProjectionRepo projection = new FakeProjectionRepo();
            projection.status = terminal;
            RunControlService svc = new RunControlService(
                    new FakeRunRepo(), projection, new FakeOutbox(), CLOCK);
            PlatformException cancel = assertThrows(PlatformException.class,
                    () -> svc.cancel(TENANT, USER, RUN, "USER_REQUEST"));
            assertEquals(ErrorCode.COMMON_STATE_CONFLICT, cancel.code(), terminal);
            PlatformException resume = assertThrows(PlatformException.class,
                    () -> svc.resume(TENANT, USER, RUN, null));
            assertEquals(ErrorCode.COMMON_STATE_CONFLICT, resume.code(), terminal);
        }
    }

    @Test
    void 恢复使用原Manifest哈希并追加ResumeRun命令() {
        FakeProjectionRepo projection = new FakeProjectionRepo();
        projection.status = "WAITING";
        FakeOutbox outbox = new FakeOutbox();
        RunControlService svc = new RunControlService(
                new FakeRunRepo(), projection, outbox, CLOCK);

        RunControlService.ControlResult result = svc.resume(TENANT, USER, RUN, "checkpoint://run/1/ckpt-3");
        assertEquals("RESUME_REQUESTED", result.status());
        OutboxMessage msg = outbox.messages.get(0);
        assertEquals("ResumeRun", msg.messageType());
        assertTrue(msg.payloadJson().contains("\"manifestHash\":\"" + MANIFEST + "\""));
        assertTrue(msg.payloadJson().contains("\"checkpointRef\":\"checkpoint://run/1/ckpt-3\""));
        assertTrue(msg.payloadJson().contains("\"executionId\":\"40001\""));
    }

    @Test
    void 取消中的Run拒绝恢复() {
        FakeProjectionRepo projection = new FakeProjectionRepo();
        projection.status = "CANCEL_REQUESTED";
        RunControlService svc = new RunControlService(
                new FakeRunRepo(), projection, new FakeOutbox(), CLOCK);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.resume(TENANT, USER, RUN, null));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, ex.code());
    }
}