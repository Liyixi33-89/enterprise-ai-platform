package com.example.platform.billing.domain.usage;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 用量费用（ai_billing_charge；DB-008 §15）。
 *
 * <p>公式（PRD-16 FR-16-005）：{@code amount = quantity × unitPrice}，
 * {@code finalAmount = amount - discountAmount}；金额 BigDecimal 保留精度并与 currency 绑定。
 *
 * @param id            主键
 * @param tenantId      租户
 * @param usageLedgerId 账本行 ID（ai_usage_record.id）
 * @param priceVersionId 采用的价格版本
 * @param chargeCode     费用编码（租户内唯一）
 * @param chargeType     费用类型（对应 usageType）
 * @param quantity       计费数量
 * @param unitPrice      采用单价
 * @param currency       币种
 * @param amount         原始金额
 * @param discountAmount 折扣金额
 * @param finalAmount    最终金额
 * @param snapshotJson   计费快照（usageType/quantity/unit/priceVersionId/unitPrice/currency/舍入规则/最终金额）
 * @param status         CALCULATED / POSTED / VOIDED / ADJUSTED
 * @param calculatedAt   计价时间
 */
public record BillingCharge(
        long id,
        long tenantId,
        long usageLedgerId,
        long priceVersionId,
        String chargeCode,
        String chargeType,
        BigDecimal quantity,
        BigDecimal unitPrice,
        String currency,
        BigDecimal amount,
        BigDecimal discountAmount,
        BigDecimal finalAmount,
        String snapshotJson,
        String status,
        Instant calculatedAt) {
}