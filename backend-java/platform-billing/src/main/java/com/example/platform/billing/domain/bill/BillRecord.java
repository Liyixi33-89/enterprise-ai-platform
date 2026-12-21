package com.example.platform.billing.domain.bill;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 供应商账单原始记录（ai_bill_record；PRD-16 FR-16-012）。
 */
public record BillRecord(
        long id,
        long tenantId,
        long billImportId,
        long providerId,
        Long modelId,
        String providerRecordId,
        BigDecimal usageQuantity,
        BigDecimal amount,
        String currency,
        Instant occurredAt,
        String rawJson) {
}