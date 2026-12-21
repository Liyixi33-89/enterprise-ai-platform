package com.example.platform.task.application.projection;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.projection.ExecutionEventSource;
import com.example.platform.task.domain.projection.ExecutionEventSource.EventBatch;
import com.example.platform.task.domain.projection.ExecutionEventSource.ExecutionEvent;
import com.example.platform.task.domain.projection.RunProjectionRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RunEventProxyService 单测（CONTRACT-008 §16；M2.2 SSE 代理规则）。
 */
class RunEventProxyServiceTest {

    private static final long TENANT = 10001L;
    private static final long RUN = 20001L;

    private static final class FakeProjectionRepo implements RunProjectionRepository {
        String status = "RUNNING";
        boolean exists = true;

        @Override public Optional<RunRef> findRun(long t, long r) {
            return exists ? Optional.of(new RunRef(RUN, TENANT, 30001L, "a".repeat(64)))
                    : Optional.empty();
        }
        @Override public Optional<RunRef> lockRun(long t, long r) { return findRun(t, r); }
        @Override public Optional<RunProjection> lockProjection(long t, long r) {
            if (!exists) {
                return Optional.empty();
            }
            return Optional.of(new RunProjection(1L, TENANT, RUN, status, null, null, null, null,
                    3L, null, null, false, null, null, 40001L, null, Instant.now(), 1L));
        }
        @Override public void insertProjection(RunProjection p) { }
        @Override public void updateProjection(RunProjection p) { }
        @Override public Optional<TaskRef> lockTask(long t, long id) { return Optional.empty(); }
        @Override public Optional<TaskRef> findTask(long t, long id) { return Optional.empty(); }
        @Override public void updateTaskStatus(long t, long id, String s) { }
        @Override public List<com.example.platform.task.domain.projection.TaskStatusAggregation.RunState>
                listRunStatesByTask(long t, long id) { return List.of(); }
    }

    private static final class FakeEventSource implements ExecutionEventSource {
        Long seenCursor;
        int limit = 200;

        @Override
        public EventBatch fetch(long tenantId, long runId, Long lastEventSeq, int limit) {
            this.seenCursor = lastEventSeq;
            this.limit = limit;
            List<ExecutionEvent> events = List.of(
                    new ExecutionEvent(1L, 2L, "ExecutionStarted", "1.0",
                            "{\"status\":\"RUNNING\"}", "2026-12-21T09:00:00Z"),
                    new ExecutionEvent(2L, 3L, "ExecutionProgressed", "1.0",
                            "{\"status\":\"RUNNING\"}", "2026-12-21T09:01:00Z"));
            return new EventBatch(3L, events, false);
        }
    }

    @Test
    void 代理透传事件为SSE帧不改语义() {
        FakeProjectionRepo repo = new FakeProjectionRepo();
        FakeEventSource source = new FakeEventSource();
        RunEventProxyService service = new RunEventProxyService(repo, source);

        var result = service.replay(TENANT, RUN, null, true);
        assertEquals(3L, result.lastEventSequence());
        assertEquals(2, result.frames().size());
        String first = result.frames().get(0);
        assertTrue(first.startsWith("id: 2\n"), first);
        assertTrue(first.contains("event: ExecutionStarted\n"), first);
        assertTrue(first.contains("\"eventId\":\"1\""), first);
        assertTrue(first.contains("\"eventSeq\":2"), first);
        assertTrue(first.contains("{\"status\":\"RUNNING\"}"), first);
        assertFalse(result.terminal(), "RUNNING 不是终态");
        assertEquals(null, source.seenCursor, "无游标从头重放");
    }

    @Test
    void 携带LastEventID游标只重放之后事件() {
        FakeProjectionRepo repo = new FakeProjectionRepo();
        FakeEventSource source = new FakeEventSource();
        RunEventProxyService service = new RunEventProxyService(repo, source);
        service.replay(TENANT, RUN, "2", true);
        assertEquals(2L, source.seenCursor);
    }

    @Test
    void 终态投影标记流结束() {
        FakeProjectionRepo repo = new FakeProjectionRepo();
        repo.status = "SUCCEEDED";
        RunEventProxyService service = new RunEventProxyService(repo, new FakeEventSource());
        assertTrue(service.replay(TENANT, RUN, null, true).terminal());
    }

    @Test
    void 撤权或跨租户返回404不泄露存在性() {
        FakeProjectionRepo repo = new FakeProjectionRepo();
        RunEventProxyService service = new RunEventProxyService(repo, new FakeEventSource());

        PlatformException revoked = assertThrows(PlatformException.class,
                () -> service.replay(TENANT, RUN, null, false));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, revoked.code());
        assertEquals(404, revoked.httpStatus());

        repo.exists = false;
        PlatformException missing = assertThrows(PlatformException.class,
                () -> service.replay(TENANT, RUN, null, true));
        assertEquals(404, missing.httpStatus());
    }

    @Test
    void 非法LastEventID返回422() {
        assertThrows(PlatformException.class, () -> RunEventProxyService.parseCursor("abc"));
        PlatformException negative = assertThrows(PlatformException.class,
                () -> RunEventProxyService.parseCursor("-1"));
        assertEquals(422, negative.httpStatus());
        assertEquals(422, new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 422, "x").httpStatus());
        assertEquals(null, RunEventProxyService.parseCursor(null));
        assertEquals(0L, RunEventProxyService.parseCursor("0"));
    }
}