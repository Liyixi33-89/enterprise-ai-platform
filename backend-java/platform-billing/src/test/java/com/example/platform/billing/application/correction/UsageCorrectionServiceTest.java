package com.example.platform.billing.application.correction;

import com.example.platform.billing.domain.correction.UsageCorrection;
import com.example.platform.billing.domain.correction.UsageCorrectionRepository;
import com.example.platform.billing.domain.usage.UsageLedgerEntry;
import com.example.platform.billing.domain.usage.UsageLedgerRepository;
import com.example.platform.common.audit.AuditEvent;
import com.example.platform.common.audit.AuditSink;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * UsageCorrectionService 单测（PRD-16 FR-16-013；CONTRACT-009 §11.5）。
 */
class UsageCorrectionServiceTest {

    private static final long TENANT = 100001L;
    private static final long ACTOR = 9001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-21T03:00:00Z"), ZoneOffset.UTC);

    /** 内存更正仓储（append-only：只有 insert 与查询）。 */
    private static final class FakeCorrectionRepo implements UsageCorrectionRepository {
        final Map<Long, UsageCorrection> rows = new LinkedHashMap<>();

        @Override
        public long insert(UsageCorrection c) {
            rows.put(c.id(), c);
            return c.id();
        }

        @Override
        public Optional<UsageCorrection> findByCode(long tenantId, String correctionCode) {
            return rows.values().stream()
                    .filter(c -> c.correctionCode().equals(correctionCode)).findFirst();
        }

        @Override
        public List<UsageCorrection> listByUsage(long tenantId, long usageLedgerId) {
            return rows.values().stream().filter(c -> c.usageLedgerId() == usageLedgerId).toList();
        }
    }

    private static final class FakeLedgerRepo implements UsageLedgerRepository {
        final Map<Long, UsageLedgerEntry> rows = new LinkedHashMap<>();

        @Override public Optional<UsageLedgerEntry> findByCallAttempt(long t, String callId, int attemptNo) {
            return Optional.empty();
        }
        @Override public Optional<UsageLedgerEntry> findBySourceUsage(long t, String s, String id) {
            return Optional.empty();
        }
        @Override public boolean insertOnce(UsageLedgerEntry entry) { return false; }
        @Override public Optional<UsageLedgerEntry> findById(long tenantId, long id) {
            return Optional.ofNullable(rows.get(id));
        }
        @Override public List<UsageLedgerEntry> listUnpriced(long t, int limit) { return List.of(); }
        @Override public List<UsageLedgerEntry> list(long t, int limit, int offset) { return List.of(); }
        @Override public long count(long t) { return rows.size(); }
        @Override public long countByStatus(long t, String status) { return 0; }
        @Override public List<UsageLedgerEntry> listByRun(long t, long runId) { return List.of(); }
    }

    private static final class RecordingAudit implements AuditSink {
        final List<AuditEvent> events = new ArrayList<>();
        @Override public void record(AuditEvent event) { events.add(event); }
    }

    private static final class Seq implements com.example.platform.common.IdGenerator {
        final AtomicLong v = new AtomicLong(5000);
        @Override public long nextId() { return v.incrementAndGet(); }
    }

    private static UsageLedgerEntry ledger(long id, String status) {
        return new UsageLedgerEntry(id, TENANT, "usage-" + id, "python-ai-engine", "evt", "src",
                30001L, 40001L, "call-1", 1, "CHAT_COMPLETION", new BigDecimal("1500"), "token",
                status, CLOCK.instant(), "a".repeat(64), "{}");
    }

    @Test
    void 更正追加记录关联原账本并写审计() {
        FakeCorrectionRepo repo = new FakeCorrectionRepo();
        FakeLedgerRepo ledgerRepo = new FakeLedgerRepo();
        ledgerRepo.rows.put(100L, ledger(100L, "VALIDATED"));
        RecordingAudit audit = new RecordingAudit();
        UsageCorrectionService svc = new UsageCorrectionService(repo, ledgerRepo, audit,
                new Seq(), CLOCK);

        UsageCorrection c = svc.correct(TENANT, ACTOR, new UsageCorrectionService.CorrectCommand(
                "corr-1", 100L, null, "AMOUNT", "PRICE_FIX", "价格配置错误",
                null, new BigDecimal("-0.001"), "USD", null));
        assertEquals(100L, c.usageLedgerId());
        assertEquals(ACTOR, c.correctedBy());
        assertEquals("VALIDATED", c.beforeStatus(), "记录更正前状态");
        assertEquals("PRICE_FIX", c.reasonCode());
        assertEquals("AMOUNT", c.correctionType());
        assertEquals(1, repo.rows.size());
        assertEquals(1, audit.events.size());
        AuditEvent event = audit.events.get(0);
        assertEquals("USAGE_CORRECTION", event.eventType());
        assertEquals("usage:correct", event.actionCode());
        assertEquals(ACTOR, event.actorId());
        assertEquals("MANUAL_CORRECTION", event.metadata().get("source"));
        // 历史账本行不被改写
        assertEquals("VALIDATED", ledgerRepo.rows.get(100L).usageStatus());
        assertEquals(new BigDecimal("1500"), ledgerRepo.rows.get(100L).quantity());
    }

    @Test
    void 同更正编码幂等返回既有记录() {
        FakeCorrectionRepo repo = new FakeCorrectionRepo();
        FakeLedgerRepo ledgerRepo = new FakeLedgerRepo();
        ledgerRepo.rows.put(100L, ledger(100L, "VALIDATED"));
        RecordingAudit audit = new RecordingAudit();
        UsageCorrectionService svc = new UsageCorrectionService(repo, ledgerRepo, audit,
                new Seq(), CLOCK);
        var cmd = new UsageCorrectionService.CorrectCommand("corr-idem", 100L, null, "REFUND",
                "BILL_DIFF", null, null, new BigDecimal("0.5"), "USD", null);
        UsageCorrection first = svc.correct(TENANT, ACTOR, cmd);
        UsageCorrection second = svc.correct(TENANT, ACTOR, cmd);
        assertEquals(first.id(), second.id());
        assertEquals(1, repo.rows.size(), "幂等不重复插入");
        assertEquals(1, audit.events.size(), "幂等不重复审计");
    }

    @Test
    void 必须提供原因且账本必须存在() {
        FakeCorrectionRepo repo = new FakeCorrectionRepo();
        FakeLedgerRepo ledgerRepo = new FakeLedgerRepo();
        ledgerRepo.rows.put(100L, ledger(100L, "VALIDATED"));
        UsageCorrectionService svc = new UsageCorrectionService(repo, ledgerRepo,
                new RecordingAudit(), new Seq(), CLOCK);

        PlatformException noReason = assertThrows(PlatformException.class, () ->
                svc.correct(TENANT, ACTOR, new UsageCorrectionService.CorrectCommand(
                        "corr-2", 100L, null, "AMOUNT", " ", null,
                        null, BigDecimal.ONE, "USD", null)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, noReason.code());

        PlatformException notFound = assertThrows(PlatformException.class, () ->
                svc.correct(TENANT, ACTOR, new UsageCorrectionService.CorrectCommand(
                        "corr-3", 999L, null, "AMOUNT", "PRICE_FIX", null,
                        null, BigDecimal.ONE, "USD", null)));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, notFound.code());

        PlatformException badType = assertThrows(PlatformException.class, () ->
                svc.correct(TENANT, ACTOR, new UsageCorrectionService.CorrectCommand(
                        "corr-4", 100L, null, "DELETE", "PRICE_FIX", null,
                        null, BigDecimal.ONE, "USD", null)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, badType.code());
    }
}