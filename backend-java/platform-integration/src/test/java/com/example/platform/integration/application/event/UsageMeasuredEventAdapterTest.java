package com.example.platform.integration.application.event;

import com.example.platform.billing.application.usage.UsageLedgerService;
import com.example.platform.billing.domain.usage.UsageLedgerEntry;
import com.example.platform.billing.domain.usage.UsageLedgerRepository;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.application.runtime.RunBindingQuery;
import com.example.platform.task.domain.runtime.ProcessOutcome;
import com.example.platform.task.domain.runtime.RuntimeEventEnvelope;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * UsageMeasuredEventAdapter 单测（usage-measured.schema.json；CONTRACT-009 §12；M1.3）。
 */
class UsageMeasuredEventAdapterTest {

    private static final long TENANT = 100001L;
    private static final long RUN = 20001L;
    private static final long TASK = 30001L;
    private static final String MANIFEST = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final class FakeLedger implements UsageLedgerRepository {
        final Map<String, UsageLedgerEntry> byCall = new LinkedHashMap<>();
        final AtomicLong seq = new AtomicLong(1);

        @Override
        public Optional<UsageLedgerEntry> findByCallAttempt(long tenantId, String callId, int attemptNo) {
            return Optional.ofNullable(byCall.get(callId + "#" + attemptNo));
        }

        @Override
        public Optional<UsageLedgerEntry> findBySourceUsage(long tenantId, String sourceSystem,
                                                           String sourceUsageId) {
            return Optional.empty();
        }

        @Override
        public boolean insertOnce(UsageLedgerEntry e) {
            return byCall.putIfAbsent(e.callId() + "#" + e.attemptNo(), e) == null;
        }

        @Override
        public Optional<UsageLedgerEntry> findById(long tenantId, long id) {
            return byCall.values().stream().filter(r -> r.id() == id).findFirst();
        }

        @Override
        public java.util.List<UsageLedgerEntry> listUnpriced(long tenantId, int limit) {
            return java.util.List.copyOf(byCall.values());
        }

        @Override
        public java.util.List<UsageLedgerEntry> list(long tenantId, int limit, int offset) {
            return java.util.List.copyOf(byCall.values());
        }

        @Override
        public long count(long tenantId) {
            return byCall.size();
        }

        @Override
        public long countByStatus(long tenantId, String usageStatus) {
            return byCall.values().stream().filter(r -> usageStatus.equals(r.usageStatus())).count();
        }

        @Override
        public java.util.List<UsageLedgerEntry> listByRun(long tenantId, long runId) {
            return byCall.values().stream().filter(r -> Long.valueOf(runId).equals(r.runId())).toList();
        }
    }

    private static RunBindingQuery binding(Long taskId, String manifestHash) {
        return (tenantId, runId) -> runId == RUN
                ? Optional.of(new RunBindingQuery.RunBinding(RUN, taskId, manifestHash))
                : Optional.empty();
    }

    private static RuntimeEventEnvelope usageEvent(Map<String, Object> overrides) {
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("providerId", "provider-1");
        usage.put("modelVersionId", "mv-1");
        usage.put("providerRequestId", "req-1");
        usage.put("usageSource", "PROVIDER_RESPONSE");
        usage.put("usageStatus", "VERIFIED");
        usage.put("metricType", "CHAT_COMPLETION");
        usage.put("inputTokens", 1200);
        usage.put("outputTokens", 300);
        usage.put("cachedInputTokens", 200);
        usage.put("reasoningTokens", null);
        usage.put("occurredAt", "2026-12-18T09:00:00Z");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("usageId", "usage-1001");
        payload.put("runId", String.valueOf(RUN));
        payload.put("taskId", String.valueOf(TASK));
        payload.put("executionId", "40001");
        payload.put("manifestHash", MANIFEST);
        payload.put("callId", "call-1001");
        payload.put("attemptNo", 1);
        payload.put("usage", usage);
        payload.putAll(overrides);
        return new RuntimeEventEnvelope(UUID.randomUUID(), TENANT,
                UsageMeasuredEventAdapter.EVENT_TYPE, "1.0", "python-ai-engine", payload, NOW);
    }

    private static UsageMeasuredEventAdapter adapter(FakeLedger ledger, RunBindingQuery query) {
        UsageLedgerService svc = new UsageLedgerService(ledger, ledger.seq::getAndIncrement, CLOCK);
        return new UsageMeasuredEventAdapter(svc, query);
    }

    @Test
    void 合法UsageMeasured写入账本并返回PROCESSED() {
        FakeLedger ledger = new FakeLedger();
        UsageMeasuredEventAdapter a = adapter(ledger, binding(TASK, MANIFEST));

        assertEquals(ProcessOutcome.PROCESSED, a.process(usageEvent(Map.of())));
        UsageLedgerEntry row = ledger.findByCallAttempt(TENANT, "call-1001", 1).orElseThrow();
        assertEquals(new BigDecimal("1500"), row.quantity());
        assertEquals("VALIDATED", row.usageStatus());
        assertEquals(64, row.rawUsageHash().length());
        assertEquals(RUN, row.runId());
        assertEquals(TASK, row.taskId());
    }

    @Test
    void UNKNOWN写入账本quantity为null且CORRECTION_REQUIRED() {
        FakeLedger ledger = new FakeLedger();
        UsageMeasuredEventAdapter a = adapter(ledger, binding(TASK, MANIFEST));
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("providerId", "provider-1");
        usage.put("modelVersionId", "mv-1");
        usage.put("usageSource", "ENGINE_CALCULATED");
        usage.put("usageStatus", "UNKNOWN");
        usage.put("metricType", "CHAT_COMPLETION");
        usage.put("inputTokens", null);
        usage.put("outputTokens", null);
        usage.put("occurredAt", "2026-12-18T09:00:00Z");

        assertEquals(ProcessOutcome.PROCESSED, a.process(usageEvent(Map.of("usage", usage))));
        UsageLedgerEntry row = ledger.findByCallAttempt(TENANT, "call-1001", 1).orElseThrow();
        assertNull(row.quantity(), "UNKNOWN 不得写 0");
        assertEquals("CORRECTION_REQUIRED", row.usageStatus());
    }

    @Test
    void manifestHash不匹配返回403() {
        FakeLedger ledger = new FakeLedger();
        UsageMeasuredEventAdapter a = adapter(ledger, binding(TASK, "b".repeat(64)));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> a.process(usageEvent(Map.of())));
        assertEquals(ErrorCode.SEC_MANIFEST_HASH_MISMATCH, ex.code());
        assertEquals(403, ex.httpStatus());
    }

    @Test
    void taskId与Run绑定不一致返回403() {
        FakeLedger ledger = new FakeLedger();
        UsageMeasuredEventAdapter a = adapter(ledger, binding(TASK, MANIFEST));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> a.process(usageEvent(Map.of("taskId", "99999"))));
        assertEquals(ErrorCode.SEC_RUN_BINDING_MISMATCH, ex.code());
    }

    @Test
    void Run不存在返回404() {
        FakeLedger ledger = new FakeLedger();
        UsageMeasuredEventAdapter a = adapter(ledger, (t, r) -> Optional.empty());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> a.process(usageEvent(Map.of())));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, ex.code());
    }

    @Test
    void 缺usage对象返回422() {
        FakeLedger ledger = new FakeLedger();
        UsageMeasuredEventAdapter a = adapter(ledger, binding(TASK, MANIFEST));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> a.process(usageEvent(Map.of("usage", "not-an-object"))));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, ex.code());
        assertEquals(422, ex.httpStatus());
    }
}