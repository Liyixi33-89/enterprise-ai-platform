package com.example.platform.task.application.run;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.outbox.OutboxPort;
import com.example.platform.task.domain.manifest.ManifestRepository;
import com.example.platform.task.domain.run.RunRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RunCreateService 单测（CONTRACT-008 §3.5；API契约 §2；M2.1）。
 *
 * <p>验证：幂等键绑定（同键同内容返回既有 / 同键不同内容 409）、
 * Task+Run+Manifest+投影+Outbox 同一事务、ExecuteRun 信封与 payload 字段。
 */
class RunCreateServiceTest {

    private static final long TENANT = 100001L;
    private static final long USER = 9001L;
    private static final Instant NOW = Instant.parse("2026-12-21T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final class FakeRunRepo implements RunRepository {
        final Map<Long, NewRun> runs = new LinkedHashMap<>();
        final Map<Long, NewTask> tasks = new LinkedHashMap<>();
        final Map<Long, NewManifest> manifests = new LinkedHashMap<>();
        final List<NewProjection> projections = new ArrayList<>();

        @Override
        public Optional<RunRequestRef> findRunByRequestId(long tenantId, String requestId) {
            return runs.values().stream()
                    .filter(r -> r.requestId().equals(requestId))
                    .findFirst()
                    .map(r -> new RunRequestRef(r.id(), r.taskId()));
        }

        @Override
        public long insertTask(NewTask task) {
            tasks.put(task.id(), task);
            return task.id();
        }

        @Override
        public void insertRun(NewRun run) {
            runs.put(run.id(), run);
        }

        @Override
        public void insertManifest(NewManifest manifest) {
            manifests.put(manifest.runId(), manifest);
        }

        @Override
        public void insertProjection(NewProjection projection) {
            projections.add(projection);
        }

        @Override
        public void markRunControlIntent(long tenantId, long runId, boolean cancel, Instant at) {
        }
    }

    private static final class FakeManifestRepo implements ManifestRepository {
        final FakeRunRepo runRepo;
        FakeManifestRepo(FakeRunRepo runRepo) { this.runRepo = runRepo; }

        @Override
        public Optional<ManifestSnapshot> findByRun(long tenantId, long runId) {
            RunRepository.NewManifest m = runRepo.manifests.get(runId);
            if (m == null) {
                return Optional.empty();
            }
            return Optional.of(new ManifestSnapshot(m.id(), tenantId, runId, m.manifestHash(),
                    m.schemaVersion(), m.contentJson(), m.entryType(), m.entryVersionId(),
                    0, m.dependencyHash(), null, m.deadlineAt(), NOW));
        }
    }

    private static final class FakeOutbox implements OutboxPort {
        final List<OutboxMessage> appended = new ArrayList<>();
        @Override
        public boolean append(OutboxMessage message) { appended.add(message); return true; }
        @Override public List<OutboxMessage> claim(int l, String o, Instant u) { return List.of(); }
        @Override public int markPublished(UUID m, long f, Instant p) { return 0; }
        @Override public boolean markFailed(UUID m, long f, String c, String msg, Instant n) { return false; }
        @Override public OutboxMessage findByMessageId(long t, UUID m) { return null; }
    }

    private static final class Seq implements com.example.platform.common.IdGenerator {
        final AtomicLong v = new AtomicLong(1000);
        @Override public long nextId() { return v.incrementAndGet(); }
    }

    private static RunCreateService service(FakeRunRepo repo, FakeManifestRepo manifestRepo,
                                            FakeOutbox outbox) {
        return new RunCreateService(repo, manifestRepo, outbox, new Seq(), CLOCK);
    }

    @Test
    void 创建Run同事务写TaskManifest投影与Outbox命令() {
        FakeRunRepo repo = new FakeRunRepo();
        FakeOutbox outbox = new FakeOutbox();
        RunCreateService svc = service(repo, new FakeManifestRepo(repo), outbox);

        RunCreateService.CreateResult result = svc.create(TENANT, USER, "idem-key-1",
                new RunCreateService.CreateRunCommand(5001L, null, null, null, null));
        assertFalse(result.idempotentHit());
        assertEquals("/api/v1/ai/runs/" + result.runId() + "/events", result.eventsUrl());
        assertEquals(1, repo.tasks.size());
        assertEquals(1, repo.runs.size());
        assertEquals(1, repo.manifests.size());
        assertEquals(1, repo.projections.size());
        assertEquals("ACCEPTED", repo.projections.get(0).status());
        assertEquals("CREATED", repo.tasks.values().iterator().next().status());

        // Outbox：ExecuteRun 命令信封
        assertEquals(1, outbox.appended.size());
        OutboxPort.OutboxMessage msg = outbox.appended.get(0);
        assertEquals("ExecuteRun", msg.messageType());
        assertEquals("COMMAND", msg.messageKind());
        assertEquals("java-platform", msg.producer());
        assertEquals(OutboxPort.TOPIC_COMMANDS, msg.topicCode());
        assertEquals("RUN", msg.aggregateType());
        assertNotNull(msg.commandId());
        assertTrue(msg.payloadJson().contains("\"type\":\"ExecuteRun\""));
        assertTrue(msg.payloadJson().contains("\"agentVersionId\":\"5001\""));
        assertTrue(msg.payloadJson().contains("\"manifestHash\":\"" + repo.runs.values().iterator()
                .next().manifestHash() + "\""));
    }

    @Test
    void 重复提交同幂等键同内容返回既有Run不再写Outbox() {
        FakeRunRepo repo = new FakeRunRepo();
        FakeOutbox outbox = new FakeOutbox();
        RunCreateService svc = service(repo, new FakeManifestRepo(repo), outbox);
        var cmd = new RunCreateService.CreateRunCommand(5001L, null, null, null, null);

        RunCreateService.CreateResult first = svc.create(TENANT, USER, "idem-key-2", cmd);
        RunCreateService.CreateResult second = svc.create(TENANT, USER, "idem-key-2", cmd);
        assertTrue(second.idempotentHit());
        assertEquals(first.runId(), second.runId());
        assertEquals(first.taskId(), second.taskId());
        assertEquals(1, repo.runs.size(), "不得重复创建 Run");
        assertEquals(1, outbox.appended.size(), "不得重复追加命令");
    }

    @Test
    void 同幂等键不同内容返回409幂等冲突() {
        FakeRunRepo repo = new FakeRunRepo();
        FakeOutbox outbox = new FakeOutbox();
        RunCreateService svc = service(repo, new FakeManifestRepo(repo), outbox);
        svc.create(TENANT, USER, "idem-key-3",
                new RunCreateService.CreateRunCommand(5001L, null, null, null, null));

        PlatformException ex = assertThrows(PlatformException.class, () ->
                svc.create(TENANT, USER, "idem-key-3",
                        new RunCreateService.CreateRunCommand(9999L, null, null, null, null)));
        assertEquals(ErrorCode.COMMON_IDEMPOTENCY_CONFLICT, ex.code());
        assertEquals(409, ex.httpStatus());
    }

    @Test
    void 缺少幂等键或版本二选一不成立时返回400() {
        FakeRunRepo repo = new FakeRunRepo();
        FakeOutbox outbox = new FakeOutbox();
        RunCreateService svc = service(repo, new FakeManifestRepo(repo), outbox);

        PlatformException noKey = assertThrows(PlatformException.class, () ->
                svc.create(TENANT, USER, " ", new RunCreateService.CreateRunCommand(
                        5001L, null, null, null, null)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, noKey.code());

        PlatformException both = assertThrows(PlatformException.class, () ->
                svc.create(TENANT, USER, "idem-key-4", new RunCreateService.CreateRunCommand(
                        5001L, 6001L, null, null, null)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, both.code());

        PlatformException none = assertThrows(PlatformException.class, () ->
                svc.create(TENANT, USER, "idem-key-5", new RunCreateService.CreateRunCommand(
                        null, null, null, null, null)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, none.code());
        assertEquals(0, outbox.appended.size());
    }

    @Test
    void WorkflowRun类型写入Manifest与Outbox为workflowVersionId() {
        FakeRunRepo repo = new FakeRunRepo();
        FakeOutbox outbox = new FakeOutbox();
        RunCreateService svc = service(repo, new FakeManifestRepo(repo), outbox);
        svc.create(TENANT, USER, "idem-key-6",
                new RunCreateService.CreateRunCommand(null, 7001L, null, "obj://input", null));
        RunRepository.NewRun run = repo.runs.values().iterator().next();
        assertEquals("WORKFLOW", run.runType());
        assertEquals(7001L, run.targetVersionId());
        String payload = outbox.appended.get(0).payloadJson();
        assertTrue(payload.contains("\"workflowVersionId\":\"7001\""));
        assertFalse(payload.contains("\"agentVersionId\""));
    }
}