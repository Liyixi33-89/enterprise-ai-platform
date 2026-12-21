package com.example.platform.billing.domain.bill;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 平台与供应商账单核对结果（ai_bill_reconciliation；PRD-16 FR-16-012）。
 *
 * <p>结果至少区分：MATCHED / PLATFORM_ONLY / PROVIDER_ONLY / AMOUNT_MISMATCH /
 * USAGE_MISMATCH / PENDING / UNKNOWN（另含 DUPLICATE 标识重复导入）。
 *
 * <p>⚠️ 账单差异不得直接覆盖正式 Usage Ledger（PRD-16 FR-16-012 约束 4）。
 */
public record BillReconciliation(
        long id,
        long tenantId,
        long billImportId,
        Long billRecordId,
        Long usageLedgerId,
        Long usageChargeId,
        long providerId,
        Long modelId,
        String resultCode,
        BigDecimal platformAmount,
        BigDecimal providerAmount,
        BigDecimal amountDifference,
        BigDecimal platformQuantity,
        BigDecimal providerQuantity,
        String currency,
        String resolutionStatus,
        String resolutionNote,
        Instant resolvedAt,
        long rowVersion) {
}