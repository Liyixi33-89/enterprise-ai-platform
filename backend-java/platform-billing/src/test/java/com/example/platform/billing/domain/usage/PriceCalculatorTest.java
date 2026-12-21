package com.example.platform.billing.domain.usage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 计价规则单测（PRD-16 FR-16-005；DB-008 §15.3）。
 */
class PriceCalculatorTest {

    private static final Instant EFFECTIVE = Instant.parse("2026-12-01T00:00:00Z");

    private static PriceVersion price(String unit, String currency, String unitPrice, String mode) {
        return new PriceVersion(11L, 100001L, "gpt-4o-input", 1L, 2L, 3L, "CHAT_COMPLETION",
                unit, currency, new BigDecimal(unitPrice), mode, 1, EFFECTIVE, null, "PUBLISHED");
    }

    @Test
    void 按token单价计算金额() {
        PriceCalculator.PricingResult r = PriceCalculator.calculate(
                new PriceCalculator.PricingInput("CHAT_COMPLETION", new BigDecimal("1500"),
                        price("TOKEN", "USD", "0.000002", "PER_UNIT"), "VERIFIED"));
        // 1500 * 0.000002 = 0.003
        assertEquals(0, new BigDecimal("0.003").compareTo(r.amount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(r.discountAmount()));
        assertEquals(0, r.amount().compareTo(r.finalAmount()));
        assertEquals("USD", r.currency());
        assertEquals(10, r.amount().scale(), "金额精度对齐 NUMERIC(24,10)");
    }

    @Test
    void 每百万token单位按单位换算() {
        PriceCalculator.PricingResult r = PriceCalculator.calculate(
                new PriceCalculator.PricingInput("CHAT_COMPLETION", new BigDecimal("1500000"),
                        price("1M_TOKENS", "USD", "2.5", "PER_UNIT"), "VERIFIED"));
        // 1,500,000 / 1,000,000 * 2.5 = 3.75
        assertEquals(0, new BigDecimal("3.75").compareTo(r.amount()));
    }

    @Test
    void 每千token单位按单位换算() {
        assertEquals(0, BigDecimal.valueOf(1000).compareTo(
                PriceCalculator.unitDivisor("1K_TOKENS")));
        assertEquals(0, BigDecimal.valueOf(1_000_000).compareTo(
                PriceCalculator.unitDivisor("MILLION_TOKENS")));
        assertEquals(0, BigDecimal.ONE.compareTo(PriceCalculator.unitDivisor("TOKEN")));
        assertEquals(0, BigDecimal.ONE.compareTo(PriceCalculator.unitDivisor(null)));
    }

    @Test
    void 快照包含价格版本与舍入规则() {
        PriceCalculator.PricingResult r = PriceCalculator.calculate(
                new PriceCalculator.PricingInput("CHAT_COMPLETION", new BigDecimal("1000"),
                        price("TOKEN", "USD", "0.000001", "PER_UNIT"), "VERIFIED"));
        assertTrue(r.snapshotJson().contains("\"priceVersionId\":11"));
        assertTrue(r.snapshotJson().contains("\"rounding\":\"HALF_UP\""));
        assertTrue(r.snapshotJson().contains("\"currency\":\"USD\""));
        assertTrue(r.snapshotJson().contains("\"finalAmount\":0.001"));
        assertTrue(r.snapshotJson().contains("\"usageStatus\":\"VERIFIED\""));
    }

    @Test
    void UNKNOWN用量不计算不记零() {
        assertNull(PriceCalculator.calculate(new PriceCalculator.PricingInput(
                "CHAT_COMPLETION", BigDecimal.TEN,
                price("TOKEN", "USD", "0.001", "PER_UNIT"), "UNKNOWN")));
    }

    @Test
    void 数量缺失不按零计费() {
        assertNull(PriceCalculator.calculate(new PriceCalculator.PricingInput(
                "CHAT_COMPLETION", null,
                price("TOKEN", "USD", "0.001", "PER_UNIT"), "VERIFIED")));
    }

    @Test
    void 价格版本生效时间判断() {
        PriceVersion p = new PriceVersion(1L, 1L, "c", 1L, null, null, "CHAT_COMPLETION", "TOKEN",
                "USD", BigDecimal.ONE, "PER_UNIT", 1, EFFECTIVE,
                Instant.parse("2027-01-01T00:00:00Z"), "PUBLISHED");
        assertTrue(p.effectiveAt(Instant.parse("2026-12-15T00:00:00Z")));
        assertTrue(!p.effectiveAt(Instant.parse("2026-11-30T00:00:00Z")));
        assertTrue(!p.effectiveAt(Instant.parse("2027-01-01T00:00:00Z")));
        assertTrue(!p.effectiveAt(null));
    }
}