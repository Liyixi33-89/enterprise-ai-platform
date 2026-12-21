package com.example.platform.billing.infrastructure.correction;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * ai_usage_correction MyBatis Mapper（账本更正；Infrastructure 层）。
 *
 * <p>表所有权：billing（V019）。SQL 全部参数化；所有查询带 tenant_id。
 * ⚠️ 只提供 INSERT / SELECT：更正记录 append-only，不提供 UPDATE / DELETE。
 */
@Mapper
public interface UsageCorrectionMapper {

    @Insert("INSERT INTO ai_usage_correction "
            + "(id, tenant_id, correction_code, usage_ledger_id, corrected_usage_ledger_id, "
            + "correction_type, reason_code, reason_description, quantity_delta, amount_delta, "
            + "currency, before_status, after_status, corrected_by, corrected_at) "
            + "VALUES (#{id}, #{tenantId}, #{correctionCode}, #{usageLedgerId}, "
            + "#{correctedUsageLedgerId}, #{correctionType}, #{reasonCode}, #{reasonDescription}, "
            + "#{quantityDelta}, #{amountDelta}, #{currency}, #{beforeStatus}, #{afterStatus}, "
            + "#{correctedBy}, #{correctedAt})")
    int insert(CorrectionRow row);

    @Select("SELECT id, tenant_id, correction_code, usage_ledger_id, corrected_usage_ledger_id, "
            + "correction_type, reason_code, reason_description, quantity_delta, amount_delta, "
            + "currency, before_status, after_status, corrected_by, corrected_at "
            + "FROM ai_usage_correction WHERE tenant_id = #{tenantId} AND correction_code = #{code}")
    CorrectionRow findByCode(@Param("tenantId") long tenantId, @Param("code") String code);

    @Select("SELECT id, tenant_id, correction_code, usage_ledger_id, corrected_usage_ledger_id, "
            + "correction_type, reason_code, reason_description, quantity_delta, amount_delta, "
            + "currency, before_status, after_status, corrected_by, corrected_at "
            + "FROM ai_usage_correction WHERE tenant_id = #{tenantId} AND usage_ledger_id = #{usageLedgerId} "
            + "ORDER BY corrected_at DESC, id DESC")
    List<CorrectionRow> listByUsage(@Param("tenantId") long tenantId,
                                    @Param("usageLedgerId") long usageLedgerId);

    /** ai_usage_correction 行。 */
    class CorrectionRow {
        private Long id;
        private Long tenantId;
        private String correctionCode;
        private Long usageLedgerId;
        private Long correctedUsageLedgerId;
        private String correctionType;
        private String reasonCode;
        private String reasonDescription;
        private BigDecimal quantityDelta;
        private BigDecimal amountDelta;
        private String currency;
        private String beforeStatus;
        private String afterStatus;
        private Long correctedBy;
        private Instant correctedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getCorrectionCode() { return correctionCode; }
        public void setCorrectionCode(String correctionCode) { this.correctionCode = correctionCode; }
        public Long getUsageLedgerId() { return usageLedgerId; }
        public void setUsageLedgerId(Long usageLedgerId) { this.usageLedgerId = usageLedgerId; }
        public Long getCorrectedUsageLedgerId() { return correctedUsageLedgerId; }
        public void setCorrectedUsageLedgerId(Long correctedUsageLedgerId) { this.correctedUsageLedgerId = correctedUsageLedgerId; }
        public String getCorrectionType() { return correctionType; }
        public void setCorrectionType(String correctionType) { this.correctionType = correctionType; }
        public String getReasonCode() { return reasonCode; }
        public void setReasonCode(String reasonCode) { this.reasonCode = reasonCode; }
        public String getReasonDescription() { return reasonDescription; }
        public void setReasonDescription(String reasonDescription) { this.reasonDescription = reasonDescription; }
        public BigDecimal getQuantityDelta() { return quantityDelta; }
        public void setQuantityDelta(BigDecimal quantityDelta) { this.quantityDelta = quantityDelta; }
        public BigDecimal getAmountDelta() { return amountDelta; }
        public void setAmountDelta(BigDecimal amountDelta) { this.amountDelta = amountDelta; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public String getBeforeStatus() { return beforeStatus; }
        public void setBeforeStatus(String beforeStatus) { this.beforeStatus = beforeStatus; }
        public String getAfterStatus() { return afterStatus; }
        public void setAfterStatus(String afterStatus) { this.afterStatus = afterStatus; }
        public Long getCorrectedBy() { return correctedBy; }
        public void setCorrectedBy(Long correctedBy) { this.correctedBy = correctedBy; }
        public Instant getCorrectedAt() { return correctedAt; }
        public void setCorrectedAt(Instant correctedAt) { this.correctedAt = correctedAt; }
    }
}