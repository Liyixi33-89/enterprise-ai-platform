package com.example.platform.billing.domain.correction;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 账本更正记录（ai_usage_correction；PRD-16 FR-16-013；CONTRACT-009 §11）。
 *
 * <p>append-only：不得改写历史账本行；每条更正显式关联原账本与更正后账本行，
 * 并保留操作人、时间、原因（无审计的删除/覆盖被禁止）。
 *
 * @param correctionType QUANTITY / AMOUNT / REFUND / DUPLICATE / LATE_USAGE / PRICE_FIX
 */
public record UsageCorrection(
        long id,
        long tenantId,
        String correctionCode,
        long usageLedgerId,
        Long correctedUsageLedgerId,
        String correctionType,
        String reasonCode,
        String reasonDescription,
        BigDecimal quantityDelta,
        BigDecimal amountDelta,
        String currency,
        String beforeStatus,
        String afterStatus,
        Long correctedBy,
        Instant correctedAt) {
}