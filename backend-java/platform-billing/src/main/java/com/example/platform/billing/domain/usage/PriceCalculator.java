package com.example.platform.billing.domain.usage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 计价领域规则（PRD-16 FR-16-005；DB-008 §15.3；CONTRACT-009 §10）。
 *
 * <p>⚠️ 金额必须用 BigDecimal（禁止 float/double）；金额精度 10 位小数（对齐 DDL
 * {@code NUMERIC(24,10)}），数量精度 8 位（{@code NUMERIC(24,8)}）。
 *
 * <p>单位换算：价格行的 {@code unit} 表达计价单位（PRD-16 FR-16-004 计价单位）：
 * <ul>
 *   <li>{@code 1M_TOKENS} / {@code MILLION_TOKENS}：单价为「每百万 token」→ 除以 1,000,000；</li>
 *   <li>{@code 1K_TOKENS} / {@code THOUSAND_TOKENS}：单价为「每千 token」→ 除以 1,000；</li>
 *   <li>其他（{@code TOKEN}/{@code REQUEST}/{@code IMAGE} 等）：除以 1。</li>
 * </ul>
 * 纯 JDK（domain 层不得依赖 Jackson 等框架）。
 */
public final class PriceCalculator {

    /** 金额精度（对齐 ai_billing_charge NUMERIC(24,10)）。 */
    public static final int AMOUNT_SCALE = 10;

    private PriceCalculator() {
    }

    /** 计价输入。 */
    public record PricingInput(
            String usageType,
            BigDecimal quantity,
            PriceVersion price,
            String usageStatus) {
    }

    /** 计价结果。 */
    public record PricingResult(
            BigDecimal quantity,
            BigDecimal unitPrice,
            BigDecimal amount,
            BigDecimal discountAmount,
            BigDecimal finalAmount,
            String currency,
            String snapshotJson) {
    }

    /**
     * 计算金额。UNKNOWN 用量不计算（返回 null，不记零）；数量缺失也返回 null（不得按 0 计费）。
     */
    public static PricingResult calculate(PricingInput input) {
        Objects.requireNonNull(input, "input");
        PriceVersion price = Objects.requireNonNull(input.price(), "price");
        if (UsageNormalization.STATUS_UNKNOWN.equals(input.usageStatus())) {
            return null;
        }
        if (input.quantity() == null) {
            return null;
        }
        BigDecimal divisor = unitDivisor(price.unit());
        BigDecimal amount = input.quantity().multiply(price.unitPrice())
                .divide(divisor, AMOUNT_SCALE, RoundingMode.HALF_UP);
        BigDecimal discount = BigDecimal.ZERO.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
        BigDecimal finalAmount = amount.subtract(discount).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
        return new PricingResult(input.quantity(), price.unitPrice(), amount, discount, finalAmount,
                price.currency(), snapshot(input, price, divisor, amount, discount, finalAmount));
    }

    /** 单位换算因子（每 N 单位）。 */
    public static BigDecimal unitDivisor(String unit) {
        if (unit == null) {
            return BigDecimal.ONE;
        }
        String u = unit.toUpperCase();
        if (u.contains("1M") || u.contains("MILLION")) {
            return BigDecimal.valueOf(1_000_000L);
        }
        if (u.contains("1K") || u.contains("THOUSAND")) {
            return BigDecimal.valueOf(1_000L);
        }
        return BigDecimal.ONE;
    }

    private static String snapshot(PricingInput input, PriceVersion price, BigDecimal divisor,
                                   BigDecimal amount, BigDecimal discount, BigDecimal finalAmount) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"usageType\":").append(q(price.usageType()));
        sb.append(",\"metricType\":").append(q(input.usageType()));
        sb.append(",\"quantity\":").append(input.quantity().stripTrailingZeros().toPlainString());
        sb.append(",\"unit\":").append(q(price.unit()));
        sb.append(",\"unitPrice\":").append(price.unitPrice().stripTrailingZeros().toPlainString());
        sb.append(",\"unitDivisor\":").append(divisor.stripTrailingZeros().toPlainString());
        sb.append(",\"currency\":").append(q(price.currency()));
        sb.append(",\"priceVersionId\":").append(price.id());
        sb.append(",\"priceCode\":").append(q(price.priceCode()));
        sb.append(",\"priceVersion\":").append(price.version());
        sb.append(",\"pricingMode\":").append(q(price.pricingMode()));
        sb.append(",\"rounding\":\"HALF_UP\"");
        sb.append(",\"amountScale\":").append(AMOUNT_SCALE);
        sb.append(",\"amount\":").append(amount.stripTrailingZeros().toPlainString());
        sb.append(",\"discountAmount\":").append(discount.stripTrailingZeros().toPlainString());
        sb.append(",\"finalAmount\":").append(finalAmount.stripTrailingZeros().toPlainString());
        sb.append(",\"usageStatus\":").append(q(input.usageStatus()));
        sb.append(",\"effectiveAt\":").append(q(price.effectiveAt() == null ? null : price.effectiveAt().toString()));
        sb.append('}');
        return sb.toString();
    }

    private static String q(String s) {
        return s == null ? "null" : "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}