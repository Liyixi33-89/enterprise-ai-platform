package com.example.platform.billing.domain.bill;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 账单导入与核对仓储端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：billing（ai_bill_import / ai_bill_record / ai_bill_reconciliation，V019）。
 */
public interface BillRepository {

    long insertImport(BillImport billImport);

    Optional<BillImport> findImport(long tenantId, long id);

    Optional<BillImport> findImportBySourceHash(long tenantId, String sourceHash);

    List<BillImport> listImports(long tenantId, int limit, int offset);

    long countImports(long tenantId);

    int updateImportCounts(long tenantId, long id, int recordCount, int matchedCount, int diffCount,
                           String status);

    long insertRecord(BillRecord record);

    List<BillRecord> listRecords(long tenantId, long billImportId);

    Optional<BillRecord> findRecordByProviderRecord(long tenantId, long providerId,
                                                    String providerRecordId);

    boolean existsReconciliation(long tenantId, long billImportId, Long billRecordId,
                                 Long usageLedgerId);

    long insertReconciliation(BillReconciliation reconciliation);

    List<BillReconciliation> listReconciliations(long tenantId, long billImportId);

    Optional<BillReconciliation> findReconciliation(long tenantId, long id);

    int resolveReconciliation(long tenantId, long id, String resolutionStatus, String note,
                              Instant resolvedAt);

    /** 平台侧候选（同 provider、同币种、期间内已计价的费用）。 */
    List<PlatformCharge> listPlatformCharges(long tenantId, long providerId, String currency,
                                             Instant from, Instant to);

    /** 编码重复（importCode / sourceHash 唯一约束转换）。 */
    final class DuplicateBillImportException extends RuntimeException {
        public DuplicateBillImportException(String message) {
            super(message);
        }
    }

    /** 供应商账单记录重复（providerRecordId 唯一约束）。 */
    final class DuplicateBillRecordException extends RuntimeException {
        public DuplicateBillRecordException(String message) {
            super(message);
        }
    }

    /** 平台侧已计价费用候选。 */
    record PlatformCharge(long usageLedgerId, long usageChargeId, Long modelId, String usageType,
                          BigDecimal quantity, BigDecimal finalAmount, String currency,
                          Instant occurredAt, BigDecimal unitPrice) {
    }
}