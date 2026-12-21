package com.example.platform.billing.domain.budget;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Run 预算预留（ai_budget_reservation；PRD-16 FR-16-008）。
 *
 * <p>状态：RESERVED / SETTLEMENT_PENDING / SETTLED / RELEASED / EXPIRED / FAILED。
 */
public record BudgetReservation(
        long id,
        long tenantId,
        long budgetAccountId,
        long runId,
        Long userId,
        String reservationKey,
        BigDecimal amount,
        String currency,
        String status,
        Instant reservedAt,
        Instant expiresAt) {
}