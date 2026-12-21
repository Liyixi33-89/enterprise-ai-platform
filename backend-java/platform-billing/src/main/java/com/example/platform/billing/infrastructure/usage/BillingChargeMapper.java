package com.example.platform.billing.infrastructure.usage;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * ai_billing_charge MyBatis Mapper（用量费用；Infrastructure 层）。
 *
 * <p>表所有权：billing（DB-008 §15）。SQL 全部参数化；所有查询带 tenant_id。
 */
@Mapper
public interface BillingChargeMapper {

    @Select("SELECT id, tenant_id, usage_ledger_id, price_version_id, charge_code, charge_type, "
            + "quantity, unit_price, currency, amount, discount_amount, final_amount, "
            + "calculation_snapshot::text AS calculation_snapshot, status, calculated_at "
            + "FROM ai_billing_charge "
            + "WHERE tenant_id = #{tenantId} AND usage_ledger_id = #{usageLedgerId} "
            + "AND charge_type = #{chargeType}")
    ChargeRow findByUsageAndType(@Param("tenantId") long tenantId,
                                 @Param("usageLedgerId") long usageLedgerId,
                                 @Param("chargeType") String chargeType);

    @Insert("INSERT INTO ai_billing_charge "
            + "(id, tenant_id, usage_ledger_id, price_version_id, billing_plan_id, charge_code, "
            + "charge_type, quantity, unit_price, currency, amount, discount_amount, final_amount, "
            + "calculation_snapshot, status, calculated_at) "
            + "VALUES (#{id}, #{tenantId}, #{usageLedgerId}, #{priceVersionId}, #{billingPlanId}, "
            + "#{chargeCode}, #{chargeType}, #{quantity}, #{unitPrice}, #{currency}, #{amount}, "
            + "#{discountAmount}, #{finalAmount}, CAST(#{calculationSnapshot} AS jsonb), #{status}, "
            + "#{calculatedAt})")
    int insert(ChargeRow row);

    @Select("SELECT currency, COALESCE(SUM(final_amount), 0) AS final_amount, COUNT(*) AS charge_count "
            + "FROM ai_billing_charge WHERE tenant_id = #{tenantId} AND usage_ledger_id = #{usageLedgerId} "
            + "AND status <> 'VOIDED' GROUP BY currency ORDER BY currency")
    List<SumRow> sumByUsage(@Param("tenantId") long tenantId,
                            @Param("usageLedgerId") long usageLedgerId);

    @Select("SELECT currency, COALESCE(SUM(final_amount), 0) AS final_amount, COUNT(*) AS charge_count "
            + "FROM ai_billing_charge WHERE tenant_id = #{tenantId} AND status <> 'VOIDED' "
            + "GROUP BY currency ORDER BY currency")
    List<SumRow> sumByTenant(@Param("tenantId") long tenantId);

    /** ai_billing_charge 行。 */
    class ChargeRow {
        private Long id;
        private Long tenantId;
        private Long usageLedgerId;
        private Long priceVersionId;
        private Long billingPlanId;
        private String chargeCode;
        private String chargeType;
        private BigDecimal quantity;
        private BigDecimal unitPrice;
        private String currency;
        private BigDecimal amount;
        private BigDecimal discountAmount;
        private BigDecimal finalAmount;
        private String calculationSnapshot;
        private String status;
        private Instant calculatedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getUsageLedgerId() { return usageLedgerId; }
        public void setUsageLedgerId(Long usageLedgerId) { this.usageLedgerId = usageLedgerId; }
        public Long getPriceVersionId() { return priceVersionId; }
        public void setPriceVersionId(Long priceVersionId) { this.priceVersionId = priceVersionId; }
        public Long getBillingPlanId() { return billingPlanId; }
        public void setBillingPlanId(Long billingPlanId) { this.billingPlanId = billingPlanId; }
        public String getChargeCode() { return chargeCode; }
        public void setChargeCode(String chargeCode) { this.chargeCode = chargeCode; }
        public String getChargeType() { return chargeType; }
        public void setChargeType(String chargeType) { this.chargeType = chargeType; }
        public BigDecimal getQuantity() { return quantity; }
        public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
        public BigDecimal getUnitPrice() { return unitPrice; }
        public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public BigDecimal getAmount() { return amount; }
        public void setAmount(BigDecimal amount) { this.amount = amount; }
        public BigDecimal getDiscountAmount() { return discountAmount; }
        public void setDiscountAmount(BigDecimal discountAmount) { this.discountAmount = discountAmount; }
        public BigDecimal getFinalAmount() { return finalAmount; }
        public void setFinalAmount(BigDecimal finalAmount) { this.finalAmount = finalAmount; }
        public String getCalculationSnapshot() { return calculationSnapshot; }
        public void setCalculationSnapshot(String calculationSnapshot) { this.calculationSnapshot = calculationSnapshot; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getCalculatedAt() { return calculatedAt; }
        public void setCalculatedAt(Instant calculatedAt) { this.calculatedAt = calculatedAt; }
    }

    /** 币种汇总行。 */
    class SumRow {
        private String currency;
        private BigDecimal finalAmount;
        private Long chargeCount;

        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public BigDecimal getFinalAmount() { return finalAmount; }
        public void setFinalAmount(BigDecimal finalAmount) { this.finalAmount = finalAmount; }
        public Long getChargeCount() { return chargeCount; }
        public void setChargeCount(Long chargeCount) { this.chargeCount = chargeCount; }
    }
}