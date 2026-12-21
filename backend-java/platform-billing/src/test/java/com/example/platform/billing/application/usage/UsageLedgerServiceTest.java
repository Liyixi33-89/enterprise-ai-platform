package com.example.platform.billing.application.usage;

import com.example.platform.billing.application.usage.UsageLedgerService.UsageFact;
import com.example.platform.billing.domain.usage.UsageLedgerEntry;
import com.example.platform.billing.domain.usage.UsageLedgerRepository;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UsageLedgerService 单测（CONTRACT-009 §12；M1.3）。
 */
class UsageLedgerServiceTest {

    private static final long TENANT = 100001L;
    private static final Instant NOW = Instant.parse("2026-12-18T09:40:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    /** 内存账本：同时按业务键 (callId,attemptNo) 与来源键 (sourceUsageId) 去重。 */
    private static final class FakeRepo implements UsageLedgerRepository {
        final Map<String, UsageLedgerEntry> byCall = new LinkedHashMap<>();
        final Map<String, UsageLedgerEntry> bySource = new LinkedHashMap<>();
        final AtomicLong seq = new AtomicLong(1);

        @Override
        public Optional<UsageLedgerEntry> findByCallAttempt(long tenantId, String callId, int attemptNo) {
            return Optional.ofNullable(byCall.get(callId + "#" + attemptNo));
        }

        @Override
        public Optional<UsageLedgerEntry> findBySourceUsage(long tenantId, String sourceSystem,
                                                           String sourceUsageId) {
            return Optional.ofNullable(bySource.get(sourceSystem + "|" + sourceUsageId));
        }

        @Override
        public boolean insertOnce(UsageLedgerEntry e) {
            String callKey = e.callId() + "#" + e.attemptNo();
            String sourceKey = e.sourceSystem() + "|" + e.sourceUsageId();
            if (byCall.containsKey(callKey) || bySource.containsKey(sourceKey)) {
                return false;
            }
            byCall.put(callKey, e);
            bySource.put(sourceKey, e);
            return true;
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

    private static UsageFact fact(String callId, int attemptNo, String usageStatus,
                                  Integer input, Integer output) {
        return new UsageFact("evt-1", null, null, 20001L, 30001L, callId, attemptNo,
                "CHAT_COMPLETION", null, "token", usageStatus,
                Instant.parse("2026-12-18T09:00:00Z"), null, input, output,
                10, null, "provider-1", "mv-1", "req-1", "PROVIDER_RESPONSE", "{}");
    }

    @Test
    void 首次入账写入账本并按callId加attemptNo去重() {
        FakeRepo repo = new FakeRepo();
        UsageLedgerService svc = new UsageLedgerService(repo, repo.seq::getAndIncrement, CLOCK);

        assertTrue(svc.record(TENANT, fact("call-1", 1, "VERIFIED", 1200, 300)));
        UsageLedgerEntry row = repo.findByCallAttempt(TENANT, "call-1", 1).orElseThrow();
        assertEquals(new BigDecimal("1500"), row.quantity());
        assertEquals("VALIDATED", row.usageStatus());
        assertEquals("CHAT_COMPLETION", row.usageType());
        assertEquals(64, row.rawUsageHash().length());

        // 同 callId + attemptNo 重放 → 不重复入账
        assertFalse(svc.record(TENANT, fact("call-1", 1, "VERIFIED", 1200, 300)));
        assertEquals(1, repo.byCall.size());
    }

    @Test
    void 同callId不同attemptNo分别入账() {
        FakeRepo repo = new FakeRepo();
        UsageLedgerService svc = new UsageLedgerService(repo, repo.seq::getAndIncrement, CLOCK);
        assertTrue(svc.record(TENANT, fact("call-1", 1, "VERIFIED", 100, null)));
        assertTrue(svc.record(TENANT, fact("call-1", 2, "VERIFIED", 200, 50)));
        assertEquals(2, repo.byCall.size(), "重试 attempt 不得被丢弃");
    }

    @Test
    void UNKNOWN入账quantity为null且状态CORRECTION_REQUIRED() {
        FakeRepo repo = new FakeRepo();
        UsageLedgerService svc = new UsageLedgerService(repo, repo.seq::getAndIncrement, CLOCK);
        assertTrue(svc.record(TENANT, fact("call-2", 1, "UNKNOWN", null, null)));
        UsageLedgerEntry row = repo.findByCallAttempt(TENANT, "call-2", 1).orElseThrow();
        assertNull(row.quantity(), "UNKNOWN 不得写 0 冒充已知用量");
        assertEquals("CORRECTION_REQUIRED", row.usageStatus());
    }

    @Test
    void UNKNOWN携带数值token被拒绝() {
        FakeRepo repo = new FakeRepo();
        UsageLedgerService svc = new UsageLedgerService(repo, repo.seq::getAndIncrement, CLOCK);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.record(TENANT, fact("call-3", 1, "UNKNOWN", 100, null)));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, ex.code());
        assertEquals(422, ex.httpStatus());
    }

    @Test
    void 非法枚举与缺失字段返回422() {
        FakeRepo repo = new FakeRepo();
        UsageLedgerService svc = new UsageLedgerService(repo, repo.seq::getAndIncrement, CLOCK);
        PlatformException badSource = assertThrows(PlatformException.class,
                () -> svc.record(TENANT, new UsageFact("e", null, null, null, null, "c", 1,
                        "CHAT_COMPLETION", null, "token", "VERIFIED", NOW, null, 1, 2, null, null,
                        "p", "m", null, "NOPE", "{}")));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, badSource.code());
        PlatformException badAttempt = assertThrows(PlatformException.class,
                () -> svc.record(TENANT, fact("c", 0, "VERIFIED", 1, 2)));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, badAttempt.code());
    }

    @Test
    void 来源事实重复也视为幂等() {
        FakeRepo repo = new FakeRepo();
        UsageLedgerService svc = new UsageLedgerService(repo, repo.seq::getAndIncrement, CLOCK);
        UsageFact base = fact("call-9", 1, "VERIFIED", 10, 20);
        // 第一次：默认 sourceUsageId = call:call-9:attempt:1
        assertTrue(svc.record(TENANT, base));
        // 换 callId 但显式相同 sourceUsageId → 来源事实重复，拒绝入账
        UsageFact sameSource = new UsageFact("evt-2", "call:call-9:attempt:1", null, 20001L, 30001L,
                "call-10", 1, "CHAT_COMPLETION", null, "token", "VERIFIED",
                Instant.parse("2026-12-18T09:00:00Z"), null, 10, 20, null, null,
                "provider-1", "mv-1", null, "PROVIDER_RESPONSE", "{}");
        assertFalse(svc.record(TENANT, sameSource));
    }
}