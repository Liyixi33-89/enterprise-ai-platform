package com.example.platform.task.application.runtime;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.runtime.RuntimeEventRepository;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RuntimeEventService 单元测试（internal-v1.yaml /runtime-events）。
 */
class RuntimeEventServiceTest {

    private static final long TENANT = 100001L;

    private static final class FakeRepo implements RuntimeEventRepository {
        final Set<UUID> seen = new HashSet<>();
        RuntimeEventInsertion last;

        @Override
        public boolean registerOnce(RuntimeEventInsertion insertion) {
            last = insertion;
            return seen.add(insertion.messageId());
        }

        @Override
        public boolean exists(UUID messageId) {
            return seen.contains(messageId);
        }
    }

    @Test
    void 首次登记返回true重复登记返回false幂等() {
        FakeRepo repo = new FakeRepo();
        RuntimeEventService svc = new RuntimeEventService(repo);
        String eventId = UUID.randomUUID().toString();

        assertTrue(svc.register(TENANT, eventId, "1.0", "{\"b\":1,\"a\":2}", "python-ai-engine"));
        assertFalse(svc.register(TENANT, eventId, "1.0", "{\"b\":1,\"a\":2}", "python-ai-engine"));
        assertEquals(64, repo.last.payloadHash().length(), "payload_hash 应为 SHA-256 hex");
    }

    @Test
    void eventId非UUID返回400() {
        RuntimeEventService svc = new RuntimeEventService(new FakeRepo());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.register(TENANT, "not-a-uuid", "1.0", "{}", "p"));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void 缺schemaVersion或payload返回400() {
        RuntimeEventService svc = new RuntimeEventService(new FakeRepo());
        String id = UUID.randomUUID().toString();
        assertThrows(PlatformException.class, () -> svc.register(TENANT, id, "", "{}", "p"));
        assertThrows(PlatformException.class, () -> svc.register(TENANT, id, "1.0", " ", "p"));
    }
}