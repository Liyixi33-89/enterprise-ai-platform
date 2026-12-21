package com.example.platform.billing.infrastructure.usage;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * ai_price_version MyBatis Mapper（价格版本；Infrastructure 层）。
 *
 * <p>表所有权：billing（DB-008 §13）。SQL 全部参数化；所有查询带 tenant_id。
 */
@Mapper
public interface PriceVersionMapper {

    @Select("SELECT COALESCE(MAX(version), 0) FROM ai_price_version "
            + "WHERE tenant_id = #{tenantId} AND price_code = #{priceCode}")
    int maxVersion(@Param("tenantId") long tenantId, @Param("priceCode") String priceCode);

    @Insert("INSERT INTO ai_price_version "
            + "(id, tenant_id, price_code, provider_id, model_id, model_version_id, usage_type, "
            + "unit, currency, unit_price, pricing_mode, version, effective_at, expired_at, status) "
            + "VALUES (#{id}, #{tenantId}, #{priceCode}, #{providerId}, #{modelId}, #{modelVersionId}, "
            + "#{usageType}, #{unit}, #{currency}, #{unitPrice}, #{pricingMode}, #{version}, "
            + "#{effectiveAt}, #{expiredAt}, #{status})")
    int insert(PriceRow row);

    @Select("SELECT id, tenant_id, price_code, provider_id, model_id, model_version_id, usage_type, "
            + "unit, currency, unit_price, pricing_mode, version, effective_at, expired_at, status "
            + "FROM ai_price_version WHERE tenant_id = #{tenantId} AND id = #{id}")
    PriceRow findById(@Param("tenantId") long tenantId, @Param("id") long id);

    @Select("SELECT id, tenant_id, price_code, provider_id, model_id, model_version_id, usage_type, "
            + "unit, currency, unit_price, pricing_mode, version, effective_at, expired_at, status "
            + "FROM ai_price_version WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<PriceRow> list(@Param("tenantId") long tenantId, @Param("limit") int limit,
                        @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_price_version WHERE tenant_id = #{tenantId}")
    long count(@Param("tenantId") long tenantId);

    @Update("UPDATE ai_price_version SET status = 'PUBLISHED' "
            + "WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'DRAFT'")
    int publish(@Param("tenantId") long tenantId, @Param("id") long id);

    /**
     * 选择适用价格（CONTRACT-009 §14：按 occurredAt 选生效版本）。
     * 匹配优先级：model_version_id 精确 > model_id > 通用（均为空）；同优先级取 version 最大者。
     */
    @Select("SELECT id, tenant_id, price_code, provider_id, model_id, model_version_id, usage_type, "
            + "unit, currency, unit_price, pricing_mode, version, effective_at, expired_at, status "
            + "FROM ai_price_version "
            + "WHERE tenant_id = #{tenantId} AND provider_id = #{providerId} "
            + "AND usage_type = #{usageType} AND status = 'PUBLISHED' "
            + "AND effective_at <= #{occurredAt} "
            + "AND (expired_at IS NULL OR expired_at > #{occurredAt}) "
            + "AND (model_version_id IS NULL OR model_version_id = #{modelVersionId}) "
            + "AND (model_id IS NULL OR model_id = #{modelId}) "
            + "ORDER BY (CASE WHEN model_version_id IS NOT NULL THEN 0 ELSE 1 END), "
            + "(CASE WHEN model_id IS NOT NULL THEN 0 ELSE 1 END), version DESC "
            + "LIMIT 1")
    PriceRow findApplicable(@Param("tenantId") long tenantId,
                            @Param("providerId") long providerId,
                            @Param("modelId") Long modelId,
                            @Param("modelVersionId") Long modelVersionId,
                            @Param("usageType") String usageType,
                            @Param("occurredAt") Instant occurredAt);

    /** ai_price_version 行。 */
    class PriceRow {
        private Long id;
        private Long tenantId;
        private String priceCode;
        private Long providerId;
        private Long modelId;
        private Long modelVersionId;
        private String usageType;
        private String unit;
        private String currency;
        private BigDecimal unitPrice;
        private String pricingMode;
        private Integer version;
        private Instant effectiveAt;
        private Instant expiredAt;
        private String status;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getPriceCode() { return priceCode; }
        public void setPriceCode(String priceCode) { this.priceCode = priceCode; }
        public Long getProviderId() { return providerId; }
        public void setProviderId(Long providerId) { this.providerId = providerId; }
        public Long getModelId() { return modelId; }
        public void setModelId(Long modelId) { this.modelId = modelId; }
        public Long getModelVersionId() { return modelVersionId; }
        public void setModelVersionId(Long modelVersionId) { this.modelVersionId = modelVersionId; }
        public String getUsageType() { return usageType; }
        public void setUsageType(String usageType) { this.usageType = usageType; }
        public String getUnit() { return unit; }
        public void setUnit(String unit) { this.unit = unit; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public BigDecimal getUnitPrice() { return unitPrice; }
        public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
        public String getPricingMode() { return pricingMode; }
        public void setPricingMode(String pricingMode) { this.pricingMode = pricingMode; }
        public Integer getVersion() { return version; }
        public void setVersion(Integer version) { this.version = version; }
        public Instant getEffectiveAt() { return effectiveAt; }
        public void setEffectiveAt(Instant effectiveAt) { this.effectiveAt = effectiveAt; }
        public Instant getExpiredAt() { return expiredAt; }
        public void setExpiredAt(Instant expiredAt) { this.expiredAt = expiredAt; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }
}