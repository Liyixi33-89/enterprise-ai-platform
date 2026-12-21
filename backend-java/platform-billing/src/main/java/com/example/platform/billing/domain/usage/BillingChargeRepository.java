package com.example.platform.billing.domain.usage;

import java.util.Optional;

/**
 * 用量费用仓储端口（ai_billing_charge；DB-008 §15）。
 */
public interface BillingChargeRepository {

    /** 按账本行查找已有费用（同一账本行 + 同 chargeType 幂等）。 */
    Optional<BillingCharge> findByUsageAndType(long tenantId, long usageLedgerId, String chargeType);

    /**
     * 插入费用记录。
     *
     * @return true = 新建；false = 唯一约束冲突（幂等）
     */
    boolean insertOnce(BillingCharge charge);

    /** 按账本行汇总费用（同币种）。 */
    java.util.List<CurrencySum> sumByUsage(long tenantId, long usageLedgerId);

    /** 按租户 + 币种汇总（仅 CALCULATED/POSTED/ADJUSTED，排除 VOIDED）。 */
    java.util.List<CurrencySum> sumByTenant(long tenantId);

    /** 按账本行/币种汇总结果。 */
    record CurrencySum(String currency, java.math.BigDecimal finalAmount, long chargeCount) {
    }
}