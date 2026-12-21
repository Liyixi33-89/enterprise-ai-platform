package com.example.platform.billing.infrastructure.bill;

import com.example.platform.billing.domain.bill.BillImport;
import com.example.platform.billing.domain.bill.BillReconciliation;
import com.example.platform.billing.domain.bill.BillRecord;
import com.example.platform.billing.domain.bill.BillRepository;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * BillRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class BillRepositoryAdapter implements BillRepository {

    private final BillMapper mapper;

    public BillRepositoryAdapter(BillMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long insertImport(BillImport b) {
        BillMapper.ImportRow r = new BillMapper.ImportRow();
        r.setId(b.id());
        r.setTenantId(b.tenantId());
        r.setImportCode(b.importCode());
        r.setProviderId(b.providerId());
        r.setBillPeriodStart(b.billPeriodStart());
        r.setBillPeriodEnd(b.billPeriodEnd());
        r.setSourceRef(b.sourceRef());
        r.setSourceHash(b.sourceHash());
        r.setCurrency(b.currency());
        r.setRecordCount(b.recordCount());
        r.setMatchedCount(b.matchedCount());
        r.setDiffCount(b.diffCount());
        r.setStatus(b.status());
        r.setImportedBy(b.importedBy());
        r.setImportedAt(b.importedAt());
        try {
            mapper.insertImport(r);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new DuplicateBillImportException("duplicate bill import");
            }
            throw ex;
        }
        return b.id();
    }

    @Override
    public Optional<BillImport> findImport(long tenantId, long id) {
        return Optional.ofNullable(mapper.findImport(tenantId, id))
                .map(BillRepositoryAdapter::toImport);
    }

    @Override
    public Optional<BillImport> findImportBySourceHash(long tenantId, String sourceHash) {
        return Optional.ofNullable(mapper.findImportBySourceHash(tenantId, sourceHash))
                .map(BillRepositoryAdapter::toImport);
    }

    @Override
    public List<BillImport> listImports(long tenantId, int limit, int offset) {
        return mapper.listImports(tenantId, limit, offset).stream()
                .map(BillRepositoryAdapter::toImport).toList();
    }

    @Override
    public long countImports(long tenantId) {
        return mapper.countImports(tenantId);
    }

    @Override
    public int updateImportCounts(long tenantId, long id, int recordCount, int matchedCount,
                                  int diffCount, String status) {
        return mapper.updateImportCounts(tenantId, id, recordCount, matchedCount, diffCount, status);
    }

    @Override
    public long insertRecord(BillRecord b) {
        BillMapper.RecordRow r = new BillMapper.RecordRow();
        r.setId(b.id());
        r.setTenantId(b.tenantId());
        r.setBillImportId(b.billImportId());
        r.setProviderId(b.providerId());
        r.setModelId(b.modelId());
        r.setProviderRecordId(b.providerRecordId());
        r.setUsageQuantity(b.usageQuantity());
        r.setAmount(b.amount());
        r.setCurrency(b.currency());
        r.setOccurredAt(b.occurredAt());
        r.setRawJson(b.rawJson() == null ? "{}" : b.rawJson());
        try {
            mapper.insertRecord(r);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new DuplicateBillRecordException("duplicate provider bill record");
            }
            throw ex;
        }
        return b.id();
    }

    @Override
    public List<BillRecord> listRecords(long tenantId, long billImportId) {
        return mapper.listRecords(tenantId, billImportId).stream()
                .map(r -> new BillRecord(
                        r.getId() == null ? 0L : r.getId(),
                        r.getTenantId() == null ? 0L : r.getTenantId(),
                        r.getBillImportId() == null ? 0L : r.getBillImportId(),
                        r.getProviderId() == null ? 0L : r.getProviderId(),
                        r.getModelId(), r.getProviderRecordId(), r.getUsageQuantity(),
                        r.getAmount(), r.getCurrency(), r.getOccurredAt(), r.getRawJson()))
                .toList();
    }

    @Override
    public Optional<BillRecord> findRecordByProviderRecord(long tenantId, long providerId,
                                                           String providerRecordId) {
        BillMapper.RecordRow r = mapper.findRecordByProviderRecord(tenantId, providerId, providerRecordId);
        if (r == null) {
            return Optional.empty();
        }
        return Optional.of(new BillRecord(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getBillImportId() == null ? 0L : r.getBillImportId(),
                r.getProviderId() == null ? 0L : r.getProviderId(),
                r.getModelId(), r.getProviderRecordId(), r.getUsageQuantity(),
                r.getAmount(), r.getCurrency(), r.getOccurredAt(), r.getRawJson()));
    }

    @Override
    public boolean existsReconciliation(long tenantId, long billImportId, Long billRecordId,
                                        Long usageLedgerId) {
        return mapper.countReconciliation(tenantId, billImportId, billRecordId, usageLedgerId) > 0;
    }

    @Override
    public long insertReconciliation(BillReconciliation b) {
        BillMapper.ReconciliationRow r = new BillMapper.ReconciliationRow();
        r.setId(b.id());
        r.setTenantId(b.tenantId());
        r.setBillImportId(b.billImportId());
        r.setBillRecordId(b.billRecordId());
        r.setUsageLedgerId(b.usageLedgerId());
        r.setUsageChargeId(b.usageChargeId());
        r.setProviderId(b.providerId());
        r.setModelId(b.modelId());
        r.setResultCode(b.resultCode());
        r.setPlatformAmount(b.platformAmount());
        r.setProviderAmount(b.providerAmount());
        r.setAmountDifference(b.amountDifference());
        r.setPlatformQuantity(b.platformQuantity());
        r.setProviderQuantity(b.providerQuantity());
        r.setCurrency(b.currency());
        r.setResolutionStatus(b.resolutionStatus());
        r.setResolutionNote(b.resolutionNote());
        r.setResolvedAt(b.resolvedAt());
        mapper.insertReconciliation(r);
        return b.id();
    }

    @Override
    public List<BillReconciliation> listReconciliations(long tenantId, long billImportId) {
        return mapper.listReconciliations(tenantId, billImportId).stream()
                .map(BillRepositoryAdapter::toReconciliation).toList();
    }

    @Override
    public Optional<BillReconciliation> findReconciliation(long tenantId, long id) {
        return Optional.ofNullable(mapper.findReconciliation(tenantId, id))
                .map(BillRepositoryAdapter::toReconciliation);
    }

    private static BillReconciliation toReconciliation(BillMapper.ReconciliationRow r) {
        return new BillReconciliation(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getBillImportId() == null ? 0L : r.getBillImportId(),
                r.getBillRecordId(), r.getUsageLedgerId(), r.getUsageChargeId(),
                r.getProviderId() == null ? 0L : r.getProviderId(), r.getModelId(),
                r.getResultCode(), r.getPlatformAmount(), r.getProviderAmount(),
                r.getAmountDifference(), r.getPlatformQuantity(), r.getProviderQuantity(),
                r.getCurrency(), r.getResolutionStatus(), r.getResolutionNote(),
                r.getResolvedAt(), r.getRowVersion() == null ? 0L : r.getRowVersion());
    }

    @Override
    public int resolveReconciliation(long tenantId, long id, String resolutionStatus, String note,
                                     Instant resolvedAt) {
        return mapper.resolve(tenantId, id, resolutionStatus, note, resolvedAt);
    }

    @Override
    public List<PlatformCharge> listPlatformCharges(long tenantId, long providerId, String currency,
                                                    Instant from, Instant to) {
        return mapper.listPlatformCharges(tenantId, providerId, currency, from, to).stream()
                .map(r -> new PlatformCharge(
                        r.getUsageLedgerId() == null ? 0L : r.getUsageLedgerId(),
                        r.getUsageChargeId() == null ? 0L : r.getUsageChargeId(),
                        r.getModelId(), r.getUsageType(), r.getQuantity(), r.getFinalAmount(),
                        r.getCurrency(), r.getOccurredAt(), r.getUnitPrice()))
                .toList();
    }

    private static BillImport toImport(BillMapper.ImportRow r) {
        return new BillImport(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getImportCode(), r.getProviderId() == null ? 0L : r.getProviderId(),
                r.getBillPeriodStart(), r.getBillPeriodEnd(), r.getSourceRef(), r.getSourceHash(),
                r.getCurrency(), r.getRecordCount() == null ? 0 : r.getRecordCount(),
                r.getMatchedCount() == null ? 0 : r.getMatchedCount(),
                r.getDiffCount() == null ? 0 : r.getDiffCount(), r.getStatus(),
                r.getImportedBy(), r.getImportedAt());
    }

    private static boolean isUniqueViolation(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}