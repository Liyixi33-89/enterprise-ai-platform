package com.example.platform.billing.infrastructure.bill;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 账单导入 / 原始记录 / 核对结果 MyBatis Mapper（V019）。
 *
 * <p>表所有权：billing。SQL 全部参数化；所有查询带 tenant_id。
 */
@Mapper
public interface BillMapper {

    // ---------------------------------------------------------------- import
    @Insert("INSERT INTO ai_bill_import "
            + "(id, tenant_id, import_code, provider_id, bill_period_start, bill_period_end, "
            + "source_ref, source_hash, currency, record_count, matched_count, diff_count, status, "
            + "imported_by, imported_at) "
            + "VALUES (#{id}, #{tenantId}, #{importCode}, #{providerId}, #{billPeriodStart}, "
            + "#{billPeriodEnd}, #{sourceRef}, #{sourceHash}, #{currency}, #{recordCount}, "
            + "#{matchedCount}, #{diffCount}, #{status}, #{importedBy}, #{importedAt})")
    int insertImport(ImportRow row);

    @Select("SELECT id, tenant_id, import_code, provider_id, bill_period_start, bill_period_end, "
            + "source_ref, source_hash, currency, record_count, matched_count, diff_count, status, "
            + "imported_by, imported_at FROM ai_bill_import "
            + "WHERE tenant_id = #{tenantId} AND id = #{id}")
    ImportRow findImport(@Param("tenantId") long tenantId, @Param("id") long id);

    @Select("SELECT id, tenant_id, import_code, provider_id, bill_period_start, bill_period_end, "
            + "source_ref, source_hash, currency, record_count, matched_count, diff_count, status, "
            + "imported_by, imported_at FROM ai_bill_import "
            + "WHERE tenant_id = #{tenantId} AND source_hash = #{sourceHash}")
    ImportRow findImportBySourceHash(@Param("tenantId") long tenantId,
                                     @Param("sourceHash") String sourceHash);

    @Select("SELECT id, tenant_id, import_code, provider_id, bill_period_start, bill_period_end, "
            + "source_ref, source_hash, currency, record_count, matched_count, diff_count, status, "
            + "imported_by, imported_at FROM ai_bill_import "
            + "WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<ImportRow> listImports(@Param("tenantId") long tenantId, @Param("limit") int limit,
                                @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_bill_import WHERE tenant_id = #{tenantId}")
    long countImports(@Param("tenantId") long tenantId);

    @Update("UPDATE ai_bill_import SET record_count = #{recordCount}, matched_count = #{matchedCount}, "
            + "diff_count = #{diffCount}, status = #{status} "
            + "WHERE tenant_id = #{tenantId} AND id = #{id}")
    int updateImportCounts(@Param("tenantId") long tenantId, @Param("id") long id,
                           @Param("recordCount") int recordCount, @Param("matchedCount") int matchedCount,
                           @Param("diffCount") int diffCount, @Param("status") String status);

    // ---------------------------------------------------------------- record
    @Insert("INSERT INTO ai_bill_record "
            + "(id, tenant_id, bill_import_id, provider_id, model_id, provider_record_id, "
            + "usage_quantity, amount, currency, occurred_at, raw_json) "
            + "VALUES (#{id}, #{tenantId}, #{billImportId}, #{providerId}, #{modelId}, "
            + "#{providerRecordId}, #{usageQuantity}, #{amount}, #{currency}, #{occurredAt}, "
            + "CAST(#{rawJson} AS jsonb))")
    int insertRecord(RecordRow row);

    @Select("SELECT id, tenant_id, bill_import_id, provider_id, model_id, provider_record_id, "
            + "usage_quantity, amount, currency, occurred_at, raw_json::text AS raw_json "
            + "FROM ai_bill_record WHERE tenant_id = #{tenantId} AND bill_import_id = #{billImportId} "
            + "ORDER BY id")
    List<RecordRow> listRecords(@Param("tenantId") long tenantId,
                                @Param("billImportId") long billImportId);

    @Select("SELECT id, tenant_id, bill_import_id, provider_id, model_id, provider_record_id, "
            + "usage_quantity, amount, currency, occurred_at, raw_json::text AS raw_json "
            + "FROM ai_bill_record WHERE tenant_id = #{tenantId} AND provider_id = #{providerId} "
            + "AND provider_record_id = #{providerRecordId}")
    RecordRow findRecordByProviderRecord(@Param("tenantId") long tenantId,
                                         @Param("providerId") long providerId,
                                         @Param("providerRecordId") String providerRecordId);

    // -------------------------------------------------------- reconciliation
    @Select("SELECT count(*) FROM ai_bill_reconciliation "
            + "WHERE tenant_id = #{tenantId} AND bill_import_id = #{billImportId} "
            + "AND bill_record_id IS NOT DISTINCT FROM #{billRecordId} "
            + "AND usage_ledger_id IS NOT DISTINCT FROM #{usageLedgerId}")
    int countReconciliation(@Param("tenantId") long tenantId,
                            @Param("billImportId") long billImportId,
                            @Param("billRecordId") Long billRecordId,
                            @Param("usageLedgerId") Long usageLedgerId);

    @Insert("INSERT INTO ai_bill_reconciliation "
            + "(id, tenant_id, bill_import_id, bill_record_id, usage_ledger_id, usage_charge_id, "
            + "provider_id, model_id, result_code, platform_amount, provider_amount, "
            + "amount_difference, platform_quantity, provider_quantity, currency, resolution_status, "
            + "resolution_note, resolved_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{billImportId}, #{billRecordId}, #{usageLedgerId}, "
            + "#{usageChargeId}, #{providerId}, #{modelId}, #{resultCode}, #{platformAmount}, "
            + "#{providerAmount}, #{amountDifference}, #{platformQuantity}, #{providerQuantity}, "
            + "#{currency}, #{resolutionStatus}, #{resolutionNote}, #{resolvedAt}, 0)")
    int insertReconciliation(ReconciliationRow row);

    @Select("SELECT id, tenant_id, bill_import_id, bill_record_id, usage_ledger_id, usage_charge_id, "
            + "provider_id, model_id, result_code, platform_amount, provider_amount, "
            + "amount_difference, platform_quantity, provider_quantity, currency, resolution_status, "
            + "resolution_note, resolved_at, row_version FROM ai_bill_reconciliation "
            + "WHERE tenant_id = #{tenantId} AND bill_import_id = #{billImportId} ORDER BY id")
    List<ReconciliationRow> listReconciliations(@Param("tenantId") long tenantId,
                                                @Param("billImportId") long billImportId);

    @Select("SELECT id, tenant_id, bill_import_id, bill_record_id, usage_ledger_id, usage_charge_id, "
            + "provider_id, model_id, result_code, platform_amount, provider_amount, "
            + "amount_difference, platform_quantity, provider_quantity, currency, resolution_status, "
            + "resolution_note, resolved_at, row_version FROM ai_bill_reconciliation "
            + "WHERE tenant_id = #{tenantId} AND id = #{id}")
    ReconciliationRow findReconciliation(@Param("tenantId") long tenantId, @Param("id") long id);

    @Update("UPDATE ai_bill_reconciliation SET resolution_status = #{resolutionStatus}, "
            + "resolution_note = #{note}, resolved_at = #{resolvedAt}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{id} AND resolution_status = 'OPEN'")
    int resolve(@Param("tenantId") long tenantId, @Param("id") long id,
                @Param("resolutionStatus") String resolutionStatus, @Param("note") String note,
                @Param("resolvedAt") Instant resolvedAt);

    /**
     * 平台侧已计价费用候选（同 provider + 币种 + 期间）。
     * 只读 JOIN ai_billing_charge / ai_usage_record / ai_price_version（均为 billing 模块拥有表）。
     */
    @Select("SELECT u.id AS usage_ledger_id, c.id AS usage_charge_id, "
            + "p.model_id AS model_id, c.charge_type AS usage_type, c.quantity AS quantity, "
            + "c.final_amount AS final_amount, c.currency AS currency, u.occurred_at AS occurred_at, "
            + "c.unit_price AS unit_price "
            + "FROM ai_billing_charge c "
            + "JOIN ai_usage_record u ON u.tenant_id = c.tenant_id AND u.id = c.usage_ledger_id "
            + "JOIN ai_price_version p ON p.tenant_id = c.tenant_id AND p.id = c.price_version_id "
            + "WHERE c.tenant_id = #{tenantId} AND p.provider_id = #{providerId} "
            + "AND c.currency = #{currency} AND c.status <> 'VOIDED' "
            + "AND u.occurred_at >= #{from} AND u.occurred_at < #{to} "
            + "ORDER BY u.id")
    List<PlatformChargeRow> listPlatformCharges(@Param("tenantId") long tenantId,
                                                @Param("providerId") long providerId,
                                                @Param("currency") String currency,
                                                @Param("from") Instant from,
                                                @Param("to") Instant to);

    /** ai_bill_import 行。 */
    class ImportRow {
        private Long id;
        private Long tenantId;
        private String importCode;
        private Long providerId;
        private Instant billPeriodStart;
        private Instant billPeriodEnd;
        private String sourceRef;
        private String sourceHash;
        private String currency;
        private Integer recordCount;
        private Integer matchedCount;
        private Integer diffCount;
        private String status;
        private Long importedBy;
        private Instant importedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getImportCode() { return importCode; }
        public void setImportCode(String importCode) { this.importCode = importCode; }
        public Long getProviderId() { return providerId; }
        public void setProviderId(Long providerId) { this.providerId = providerId; }
        public Instant getBillPeriodStart() { return billPeriodStart; }
        public void setBillPeriodStart(Instant billPeriodStart) { this.billPeriodStart = billPeriodStart; }
        public Instant getBillPeriodEnd() { return billPeriodEnd; }
        public void setBillPeriodEnd(Instant billPeriodEnd) { this.billPeriodEnd = billPeriodEnd; }
        public String getSourceRef() { return sourceRef; }
        public void setSourceRef(String sourceRef) { this.sourceRef = sourceRef; }
        public String getSourceHash() { return sourceHash; }
        public void setSourceHash(String sourceHash) { this.sourceHash = sourceHash; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public Integer getRecordCount() { return recordCount; }
        public void setRecordCount(Integer recordCount) { this.recordCount = recordCount; }
        public Integer getMatchedCount() { return matchedCount; }
        public void setMatchedCount(Integer matchedCount) { this.matchedCount = matchedCount; }
        public Integer getDiffCount() { return diffCount; }
        public void setDiffCount(Integer diffCount) { this.diffCount = diffCount; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Long getImportedBy() { return importedBy; }
        public void setImportedBy(Long importedBy) { this.importedBy = importedBy; }
        public Instant getImportedAt() { return importedAt; }
        public void setImportedAt(Instant importedAt) { this.importedAt = importedAt; }
    }

    /** ai_bill_record 行。 */
    class RecordRow {
        private Long id;
        private Long tenantId;
        private Long billImportId;
        private Long providerId;
        private Long modelId;
        private String providerRecordId;
        private BigDecimal usageQuantity;
        private BigDecimal amount;
        private String currency;
        private Instant occurredAt;
        private String rawJson;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getBillImportId() { return billImportId; }
        public void setBillImportId(Long billImportId) { this.billImportId = billImportId; }
        public Long getProviderId() { return providerId; }
        public void setProviderId(Long providerId) { this.providerId = providerId; }
        public Long getModelId() { return modelId; }
        public void setModelId(Long modelId) { this.modelId = modelId; }
        public String getProviderRecordId() { return providerRecordId; }
        public void setProviderRecordId(String providerRecordId) { this.providerRecordId = providerRecordId; }
        public BigDecimal getUsageQuantity() { return usageQuantity; }
        public void setUsageQuantity(BigDecimal usageQuantity) { this.usageQuantity = usageQuantity; }
        public BigDecimal getAmount() { return amount; }
        public void setAmount(BigDecimal amount) { this.amount = amount; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public Instant getOccurredAt() { return occurredAt; }
        public void setOccurredAt(Instant occurredAt) { this.occurredAt = occurredAt; }
        public String getRawJson() { return rawJson; }
        public void setRawJson(String rawJson) { this.rawJson = rawJson; }
    }

    /** ai_bill_reconciliation 行。 */
    class ReconciliationRow {
        private Long id;
        private Long tenantId;
        private Long billImportId;
        private Long billRecordId;
        private Long usageLedgerId;
        private Long usageChargeId;
        private Long providerId;
        private Long modelId;
        private String resultCode;
        private BigDecimal platformAmount;
        private BigDecimal providerAmount;
        private BigDecimal amountDifference;
        private BigDecimal platformQuantity;
        private BigDecimal providerQuantity;
        private String currency;
        private String resolutionStatus;
        private String resolutionNote;
        private Instant resolvedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getBillImportId() { return billImportId; }
        public void setBillImportId(Long billImportId) { this.billImportId = billImportId; }
        public Long getBillRecordId() { return billRecordId; }
        public void setBillRecordId(Long billRecordId) { this.billRecordId = billRecordId; }
        public Long getUsageLedgerId() { return usageLedgerId; }
        public void setUsageLedgerId(Long usageLedgerId) { this.usageLedgerId = usageLedgerId; }
        public Long getUsageChargeId() { return usageChargeId; }
        public void setUsageChargeId(Long usageChargeId) { this.usageChargeId = usageChargeId; }
        public Long getProviderId() { return providerId; }
        public void setProviderId(Long providerId) { this.providerId = providerId; }
        public Long getModelId() { return modelId; }
        public void setModelId(Long modelId) { this.modelId = modelId; }
        public String getResultCode() { return resultCode; }
        public void setResultCode(String resultCode) { this.resultCode = resultCode; }
        public BigDecimal getPlatformAmount() { return platformAmount; }
        public void setPlatformAmount(BigDecimal platformAmount) { this.platformAmount = platformAmount; }
        public BigDecimal getProviderAmount() { return providerAmount; }
        public void setProviderAmount(BigDecimal providerAmount) { this.providerAmount = providerAmount; }
        public BigDecimal getAmountDifference() { return amountDifference; }
        public void setAmountDifference(BigDecimal amountDifference) { this.amountDifference = amountDifference; }
        public BigDecimal getPlatformQuantity() { return platformQuantity; }
        public void setPlatformQuantity(BigDecimal platformQuantity) { this.platformQuantity = platformQuantity; }
        public BigDecimal getProviderQuantity() { return providerQuantity; }
        public void setProviderQuantity(BigDecimal providerQuantity) { this.providerQuantity = providerQuantity; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public String getResolutionStatus() { return resolutionStatus; }
        public void setResolutionStatus(String resolutionStatus) { this.resolutionStatus = resolutionStatus; }
        public String getResolutionNote() { return resolutionNote; }
        public void setResolutionNote(String resolutionNote) { this.resolutionNote = resolutionNote; }
        public Instant getResolvedAt() { return resolvedAt; }
        public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }

    /** 平台侧计费候选行。 */
    class PlatformChargeRow {
        private Long usageLedgerId;
        private Long usageChargeId;
        private Long modelId;
        private String usageType;
        private BigDecimal quantity;
        private BigDecimal finalAmount;
        private String currency;
        private Instant occurredAt;
        private BigDecimal unitPrice;

        public Long getUsageLedgerId() { return usageLedgerId; }
        public void setUsageLedgerId(Long usageLedgerId) { this.usageLedgerId = usageLedgerId; }
        public Long getUsageChargeId() { return usageChargeId; }
        public void setUsageChargeId(Long usageChargeId) { this.usageChargeId = usageChargeId; }
        public Long getModelId() { return modelId; }
        public void setModelId(Long modelId) { this.modelId = modelId; }
        public String getUsageType() { return usageType; }
        public void setUsageType(String usageType) { this.usageType = usageType; }
        public BigDecimal getQuantity() { return quantity; }
        public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
        public BigDecimal getFinalAmount() { return finalAmount; }
        public void setFinalAmount(BigDecimal finalAmount) { this.finalAmount = finalAmount; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public Instant getOccurredAt() { return occurredAt; }
        public void setOccurredAt(Instant occurredAt) { this.occurredAt = occurredAt; }
        public BigDecimal getUnitPrice() { return unitPrice; }
        public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
    }
}