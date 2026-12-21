package com.example.platform.billing.domain.budget;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 预算结算（ai_budget_settlement；PRD-16 FR-16-008）。
 *
 * <p>保留实际费用与预留金额的差异（differenceAmount 可为负）。
 */
public record BudgetSettlement(
        long id,
        long tenantId,
        long reservationId,
        Long usageLedgerId,
        BigDecimal reservedAmount,
        BigDecimal actualAmount,
        BigDecimal differenceAmount,
        String currency,
        String status,
        Instant settledAt) {
}