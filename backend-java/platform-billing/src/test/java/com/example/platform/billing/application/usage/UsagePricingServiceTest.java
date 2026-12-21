package com.example.platform.billing.application.usage;

import com.example.platform.billing.domain.usage.BillingCharge;
import com.example.platform.billing.domain.usage.BillingChargeRepository;
import com.example.platform.billing.domain.usage.PriceVersion;
import com.example.platform.billing.domain.usage.PriceVersionRepository;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UsagePricingService 单测（PRD-16 FR-16-004/005；CONTRACT-009 §14）。
 */
class UsagePricingServiceTest {

    private static final long TENANT = 100001L;
    private static final Instant NOW = Instant.parse("2026-12-20T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Instant EFFECTIVE = Instant.parse("2026-12-01T00:00:00Z");

    private static final class FakePrices implements PriceVersionRepository {
        PriceVersion applicable;
        Long requestedModelVersionId;
        Instant requestedOccurredAt;

        @Override
        public int maxVersion(long tenantId, String priceCode) {
            return 0;
        }

        @Override
        public long insert(PriceVersion version) {
            return version.id();
        }

        @Override
        public Optional<PriceVersion> findById(long tenantId, long id) {
            return Optional.empty();
        }

        @Override
        public List<PriceVersion> list(long tenantId, int limit, int offset) {
            return List.of();
        }

        @Override
        public long count(long tenantId) {
            return 0;
        }

        @Override
        public int publish(long tenantId, long id) {
            return 0;
        }

        @Override
        public Optional<PriceVersion> findApplicable(long tenantId, long providerId, Long modelId,
                                                     Long modelVersionId, String usageType,
                                                     Instant occurredAt) {
            requestedModelVersionId = modelVersionId;
            requestedOccurredAt = occurredAt;
            return Optional.ofNullable(applicable);
        }
    }

    private static final class FakeCharges implements BillingChargeRepository {
        final Map<String, BillingCharge> rows = new LinkedHashMap<>();

        @Override
        public Optional<BillingCharge> findByUsageAndType(long tenantId, long usageLedgerId,
                                                          String chargeType) {
            return Optional.ofNullable(rows.get(usageLedgerId + "#" + chargeType));
        }

        @Override
        public boolean insertOnce(BillingCharge charge) {
            return rows.putIfAbsent(charge.usageLedgerId() + "#" + charge.chargeType(), charge) == null;
        }

        @Override
        public List<CurrencySum> sumByUsage(long tenantId, long usageLedgerId) {
            return List.of();
        }

        @Override
        public List<CurrencySum> sumByTenant(long tenantId) {
            return rows.values().stream()
                    .map(c -> new CurrencySum(c.currency(), c.finalAmount(), 1))
                    .toList();
        }
    }

    private static final class FakeLedger implements UsageLedgerRepository {
        final Map<Long, UsageLedgerEntry> rows = new LinkedHashMap<>();

        @Override
        public Optional<UsageLedgerEntry> findByCallAttempt(long tenantId, String callId, int attemptNo) {
            return Optional.empty();
        }

        @Override
        public Optional<UsageLedgerEntry> findBySourceUsage(long tenantId, String sourceSystem,
                                                           String sourceUsageId) {
            return Optional.empty();
        }

        @Override
        public boolean insertOnce(UsageLedgerEntry entry) {
            return rows.putIfAbsent(entry.id(), entry) == null;
        }

        @Override
        public Optional<UsageLedgerEntry> findById(long tenantId, long id) {
            return Optional.ofNullable(rows.get(id));
        }

        @Override
        public List<UsageLedgerEntry> listUnpriced(long tenantId, int limit) {
            return List.copyOf(rows.values());
        }

        @Override
        public List<UsageLedgerEntry> list(long tenantId, int limit, int offset) {
            return List.copyOf(rows.values());
        }

        @Override
        public long count(long tenantId) {
            return rows.size();
        }

        @Override
        public long countByStatus(long tenantId, String usageStatus) {
            return rows.values().stream().filter(r -> usageStatus.equals(r.usageStatus())).count();
        }

        @Override
        public List<UsageLedgerEntry> listByRun(long tenantId, long runId) {
            return rows.values().stream().filter(r -> Long.valueOf(runId).equals(r.runId())).toList();
        }
    }

    private static PriceVersion price() {
        return new PriceVersion(11L, TENANT, "gpt-4o", 1L, 2L, 3L, "CHAT_COMPLETION", "TOKEN",
                "USD", new BigDecimal("0.000002"), "PER_UNIT", 1, EFFECTIVE, null, "PUBLISHED");
    }

    private static UsageLedgerEntry ledger(long id, String status, BigDecimal qty, String metadata) {
        return new UsageLedgerEntry(id, TENANT, "usage-" + id, "python-ai-engine", "evt", "src",
                20001L, 30001L, "call-" + id, 1, "CHAT_COMPLETION", qty, "token", status,
                Instant.parse("2026-12-18T09:00:00Z"), "a".repeat(64), metadata);
    }

    private static UsagePricingService svc(FakePrices prices, FakeCharges charges, FakeLedger ledger) {
        AtomicLong seq = new AtomicLong(900);
        return new UsagePricingService(prices, charges, ledger, seq::getAndIncrement, CLOCK);
    }

    @Test
    void 按实际发生时间选价并生成费用与快照() {
        FakePrices prices = new FakePrices();
        prices.applicable = price();
        FakeCharges charges = new FakeCharges();
        FakeLedger ledger = new FakeLedger();
        ledger.rows.put(1L, ledger(1L, "VALIDATED", new BigDecimal("1500"),
                "{\"providerId\":\"1\",\"modelVersionId\":\"3\",\"inputTokens\":1200,\"outputTokens\":300}"));

        Optional<BillingCharge> result = svc(prices, charges, ledger).priceUsage(TENANT, 1L);
        assertTrue(result.isPresent());
        BillingCharge charge = result.get();
        assertEquals(0, new BigDecimal("0.003").compareTo(charge.amount()));
        assertEquals(0, new BigDecimal("0.003").compareTo(charge.finalAmount()));
        assertEquals("USD", charge.currency());
        assertEquals(11L, charge.priceVersionId());
        assertEquals("CALCULATED", charge.status());
        assertEquals(3L, prices.requestedModelVersionId);
        assertEquals(Instant.parse("2026-12-18T09:00:00Z"), prices.requestedOccurredAt,
                "选价依据 Usage 实际发生时间，不是到达时间/当前时间");
        assertTrue(charge.snapshotJson().contains("\"priceVersionId\":11"));
    }

    @Test
    void 同账本行重复计价幂等() {
        FakePrices prices = new FakePrices();
        prices.applicable = price();
        FakeCharges charges = new FakeCharges();
        FakeLedger ledger = new FakeLedger();
        ledger.rows.put(1L, ledger(1L, "VALIDATED", new BigDecimal("1000"),
                "{\"providerId\":\"1\",\"modelVersionId\":\"3\"}"));
        UsagePricingService svc = svc(prices, charges, ledger);

        BillingCharge first = svc.priceUsage(TENANT, 1L).orElseThrow();
        BillingCharge second = svc.priceUsage(TENANT, 1L).orElseThrow();
        assertEquals(first.id(), second.id());
        assertEquals(1, charges.rows.size());
    }

    @Test
    void UNKNOWN用量不计价不记零() {
        FakePrices prices = new FakePrices();
        prices.applicable = price();
        FakeCharges charges = new FakeCharges();
        FakeLedger ledger = new FakeLedger();
        ledger.rows.put(1L, ledger(1L, "CORRECTION_REQUIRED", null,
                "{\"providerId\":\"1\",\"modelVersionId\":\"3\"}"));
        assertTrue(svc(prices, charges, ledger).priceUsage(TENANT, 1L).isEmpty());
        assertTrue(charges.rows.isEmpty(), "UNKNOWN 不得生成 0 元费用");
    }

    @Test
    void 缺价格不计价不套用其他模型价格() {
        FakePrices prices = new FakePrices();
        prices.applicable = null;
        FakeCharges charges = new FakeCharges();
        FakeLedger ledger = new FakeLedger();
        ledger.rows.put(1L, ledger(1L, "VALIDATED", new BigDecimal("1000"),
                "{\"providerId\":\"1\",\"modelVersionId\":\"3\"}"));
        assertTrue(svc(prices, charges, ledger).priceUsage(TENANT, 1L).isEmpty());
        assertTrue(charges.rows.isEmpty());
    }

    @Test
    void 缺provider绑定时不擅自套价() {
        FakePrices prices = new FakePrices();
        prices.applicable = price();
        FakeCharges charges = new FakeCharges();
        FakeLedger ledger = new FakeLedger();
        ledger.rows.put(1L, ledger(1L, "VALIDATED", new BigDecimal("1000"), "{}"));
        assertTrue(svc(prices, charges, ledger).priceUsage(TENANT, 1L).isEmpty());
    }

    @Test
    void 账本不存在返回404() {
        UsagePricingService svc = svc(new FakePrices(), new FakeCharges(), new FakeLedger());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.priceUsage(TENANT, 999L));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, ex.code());
        assertEquals(404, ex.httpStatus());
    }

    @Test
    void 批量计价待处理账本行() {
        FakePrices prices = new FakePrices();
        prices.applicable = price();
        FakeCharges charges = new FakeCharges();
        FakeLedger ledger = new FakeLedger();
        ledger.rows.put(1L, ledger(1L, "VALIDATED", new BigDecimal("1000"),
                "{\"providerId\":\"1\",\"modelVersionId\":\"3\"}"));
        ledger.rows.put(2L, ledger(2L, "VALIDATED", new BigDecimal("2000"),
                "{\"providerId\":\"1\",\"modelVersionId\":\"3\"}"));
        int n = svc(prices, charges, ledger).pricePending(TENANT, 10);
        assertEquals(2, n);
        assertEquals(2, charges.rows.size());
    }
}