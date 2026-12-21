package com.example.platform.billing.domain.bill;

import java.time.Instant;

/**
 * 供应商账单导入批次（ai_bill_import；PRD-16 FR-16-012）。
 */
public record BillImport(
        long id,
        long tenantId,
        String importCode,
        long providerId,
        Instant billPeriodStart,
        Instant billPeriodEnd,
        String sourceRef,
        String sourceHash,
        String currency,
        int recordCount,
        int matchedCount,
        int diffCount,
        String status,
        Long importedBy,
        Instant importedAt) {
}