package com.example.platform.billing.domain.budget;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 预算账户（ai_budget_account；PRD-16 FR-16-008/009）。
 *
 * <p>可用额度 = budgetLimit - reservedAmount - settledAmount；预留与实际消费严格区分
 * （PRD-16 约束：预算预留不能被误认为实际消费）。
 */
public record BudgetAccount(
        long id,
        long tenantId,
        String accountCode,
        String accountName,
        String scopeType,
        Long scopeId,
        String currency,
        String periodType,
        BigDecimal budgetLimit,
        BigDecimal reservedAmount,
        BigDecimal settledAmount,
        long rowVersion,
        String status,
        Instant createdAt,
        Instant updatedAt) {

    public BigDecimal available() {
        return budgetLimit.subtract(reservedAmount).subtract(settledAmount);
    }
}