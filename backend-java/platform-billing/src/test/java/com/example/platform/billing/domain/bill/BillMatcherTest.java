package com.example.platform.billing.domain.bill;

import com.example.platform.billing.domain.bill.BillMatcher.MatchOutcome;
import com.example.platform.billing.domain.bill.BillRepository.PlatformCharge;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BillMatcher 纯规则单测（PRD-16 FR-16-012）。
 */
class BillMatcherTest {

    private static final Instant T = Instant.parse("2026-12-20T01:00:00Z");

    private static BillRecord record(String id, Long modelId, String qty, String amount) {
        return new BillRecord(1L, 1L, 1L, 10L, modelId, id,
                qty == null ? null : new BigDecimal(qty), new BigDecimal(amount), "USD", T, "{}");
    }

    private static PlatformCharge charge(long usageId, Long modelId, String qty, String amount) {
        return new PlatformCharge(usageId, usageId + 500, modelId, "CHAT_COMPLETION",
                new BigDecimal(qty), new BigDecimal(amount), "USD", T, new BigDecimal("0.000002"));
    }

    @Test
    void 数量与金额一致判MATCHED() {
        List<MatchOutcome> outcomes = BillMatcher.match(
                List.of(record("p1", 7L, "1500", "0.003")),
                List.of(charge(100L, 7L, "1500", "0.003")));
        assertEquals(1, outcomes.size());
        assertEquals(BillMatcher.MATCHED, outcomes.get(0).resultCode());
        assertEquals(100L, outcomes.get(0).platformCharge().usageLedgerId());
    }

    @Test
    void 数量一致金额不同判AMOUNT_MISMATCH() {
        List<MatchOutcome> outcomes = BillMatcher.match(
                List.of(record("p1", 7L, "1500", "0.0035")),
                List.of(charge(100L, 7L, "1500", "0.003")));
        assertEquals(BillMatcher.AMOUNT_MISMATCH, outcomes.get(0).resultCode());
    }

    @Test
    void 金额一致数量不同判USAGE_MISMATCH() {
        List<MatchOutcome> outcomes = BillMatcher.match(
                List.of(record("p1", 7L, "1400", "0.003")),
                List.of(charge(100L, 7L, "1500", "0.003")));
        assertEquals(BillMatcher.USAGE_MISMATCH, outcomes.get(0).resultCode());
    }

    @Test
    void 平台独有与供应商独有分别标识() {
        List<MatchOutcome> outcomes = BillMatcher.match(
                List.of(record("p-only", 7L, "10", "0.01")),
                List.of(charge(100L, 7L, "20", "0.02")));
        assertEquals(2, outcomes.size());
        assertEquals(BillMatcher.PROVIDER_ONLY, outcomes.get(0).resultCode());
        assertEquals(BillMatcher.PLATFORM_ONLY, outcomes.get(1).resultCode());
    }

    @Test
    void 一条平台记录只能匹配一条供应商记录() {
        List<MatchOutcome> outcomes = BillMatcher.match(
                List.of(record("p1", 7L, "1500", "0.003"), record("p2", 7L, "1500", "0.003")),
                List.of(charge(100L, 7L, "1500", "0.003")));
        assertEquals(2, outcomes.size());
        assertEquals(BillMatcher.MATCHED, outcomes.get(0).resultCode());
        assertEquals(BillMatcher.PROVIDER_ONLY, outcomes.get(1).resultCode());
    }

    @Test
    void 不同模型不匹配() {
        List<MatchOutcome> outcomes = BillMatcher.match(
                List.of(record("p1", 8L, "10", "0.01")),
                List.of(charge(100L, 7L, "10", "0.01")));
        assertEquals(BillMatcher.PROVIDER_ONLY, outcomes.get(0).resultCode());
        assertEquals(BillMatcher.PLATFORM_ONLY, outcomes.get(1).resultCode());
    }
}