package com.example.platform.billing.domain.usage;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 价格版本（ai_price_version；DB-008 §13；PRD-16 FR-16-004）。
 *
 * <p>价格版本发布后不可原地修改；新价格 = 新版本。按 Usage 实际发生时间选择生效中的版本
 * （CONTRACT-009 §14.1/§14.3：迟到事件仍按 occurredAt 选价，不得用「当前最新」）。
 *
 * @param id             主键
 * @param tenantId       租户
 * @param priceCode      价格编码
 * @param providerId     Provider
 * @param modelId        Model（可空）
 * @param modelVersionId Model Version（可空）
 * @param usageType      计价项目（对应 Usage metricType 粒度：CHAT_COMPLETION 等）
 * @param unit           计价单位
 * @param currency       币种（ISO 4217 3 字母）
 * @param unitPrice      单价（每单位；单位语义见 priceConfig）
 * @param pricingMode    PER_UNIT / TIERED / FIXED_REQUEST
 * @param version        版本号
 * @param effectiveAt    生效时间
 * @param expiredAt      失效时间（可空）
 * @param status         DRAFT / PUBLISHED / EXPIRED / REVOKED
 */
public record PriceVersion(
        long id,
        long tenantId,
        String priceCode,
        long providerId,
        Long modelId,
        Long modelVersionId,
        String usageType,
        String unit,
        String currency,
        BigDecimal unitPrice,
        String pricingMode,
        int version,
        Instant effectiveAt,
        Instant expiredAt,
        String status) {

    public boolean effectiveAt(Instant occurredAt) {
        if (occurredAt == null) {
            return false;
        }
        if (occurredAt.isBefore(effectiveAt)) {
            return false;
        }
        return expiredAt == null || occurredAt.isBefore(expiredAt);
    }
}