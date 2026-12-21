package com.example.platform.billing.infrastructure.correction;

import com.example.platform.billing.domain.correction.UsageCorrection;
import com.example.platform.billing.domain.correction.UsageCorrectionRepository;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * UsageCorrectionRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class UsageCorrectionRepositoryAdapter implements UsageCorrectionRepository {

    private final UsageCorrectionMapper mapper;

    public UsageCorrectionRepositoryAdapter(UsageCorrectionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long insert(UsageCorrection c) {
        UsageCorrectionMapper.CorrectionRow row = new UsageCorrectionMapper.CorrectionRow();
        row.setId(c.id());
        row.setTenantId(c.tenantId());
        row.setCorrectionCode(c.correctionCode());
        row.setUsageLedgerId(c.usageLedgerId());
        row.setCorrectedUsageLedgerId(c.correctedUsageLedgerId());
        row.setCorrectionType(c.correctionType());
        row.setReasonCode(c.reasonCode());
        row.setReasonDescription(c.reasonDescription());
        row.setQuantityDelta(c.quantityDelta());
        row.setAmountDelta(c.amountDelta());
        row.setCurrency(c.currency());
        row.setBeforeStatus(c.beforeStatus());
        row.setAfterStatus(c.afterStatus());
        row.setCorrectedBy(c.correctedBy());
        row.setCorrectedAt(c.correctedAt());
        try {
            mapper.insert(row);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new UsageCorrectionRepository.DuplicateCorrectionCodeException(
                        "duplicate correction code");
            }
            throw ex;
        }
        return c.id();
    }

    @Override
    public Optional<UsageCorrection> findByCode(long tenantId, String correctionCode) {
        return Optional.ofNullable(mapper.findByCode(tenantId, correctionCode))
                .map(UsageCorrectionRepositoryAdapter::toView);
    }

    @Override
    public List<UsageCorrection> listByUsage(long tenantId, long usageLedgerId) {
        return mapper.listByUsage(tenantId, usageLedgerId).stream()
                .map(UsageCorrectionRepositoryAdapter::toView).toList();
    }

    private static UsageCorrection toView(UsageCorrectionMapper.CorrectionRow r) {
        return new UsageCorrection(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getCorrectionCode(),
                r.getUsageLedgerId() == null ? 0L : r.getUsageLedgerId(),
                r.getCorrectedUsageLedgerId(), r.getCorrectionType(), r.getReasonCode(),
                r.getReasonDescription(), r.getQuantityDelta(), r.getAmountDelta(), r.getCurrency(),
                r.getBeforeStatus(), r.getAfterStatus(), r.getCorrectedBy(), r.getCorrectedAt());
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