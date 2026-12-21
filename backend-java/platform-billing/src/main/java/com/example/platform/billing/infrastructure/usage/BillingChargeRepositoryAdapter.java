package com.example.platform.billing.infrastructure.usage;

import com.example.platform.billing.domain.usage.BillingCharge;
import com.example.platform.billing.domain.usage.BillingChargeRepository;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * BillingChargeRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class BillingChargeRepositoryAdapter implements BillingChargeRepository {

    private final BillingChargeMapper mapper;

    public BillingChargeRepositoryAdapter(BillingChargeMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<BillingCharge> findByUsageAndType(long tenantId, long usageLedgerId,
                                                      String chargeType) {
        return Optional.ofNullable(mapper.findByUsageAndType(tenantId, usageLedgerId, chargeType))
                .map(BillingChargeRepositoryAdapter::toView);
    }

    @Override
    public boolean insertOnce(BillingCharge charge) {
        BillingChargeMapper.ChargeRow row = new BillingChargeMapper.ChargeRow();
        row.setId(charge.id());
        row.setTenantId(charge.tenantId());
        row.setUsageLedgerId(charge.usageLedgerId());
        row.setPriceVersionId(charge.priceVersionId());
        row.setChargeCode(charge.chargeCode());
        row.setChargeType(charge.chargeType());
        row.setQuantity(charge.quantity());
        row.setUnitPrice(charge.unitPrice());
        row.setCurrency(charge.currency());
        row.setAmount(charge.amount());
        row.setDiscountAmount(charge.discountAmount());
        row.setFinalAmount(charge.finalAmount());
        row.setCalculationSnapshot(charge.snapshotJson());
        row.setStatus(charge.status());
        row.setCalculatedAt(charge.calculatedAt());
        try {
            mapper.insert(row);
            return true;
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                return false;
            }
            throw ex;
        }
    }

    @Override
    public List<CurrencySum> sumByUsage(long tenantId, long usageLedgerId) {
        return mapper.sumByUsage(tenantId, usageLedgerId).stream()
                .map(r -> new CurrencySum(r.getCurrency(), r.getFinalAmount(),
                        r.getChargeCount() == null ? 0L : r.getChargeCount()))
                .toList();
    }

    @Override
    public List<CurrencySum> sumByTenant(long tenantId) {
        return mapper.sumByTenant(tenantId).stream()
                .map(r -> new CurrencySum(r.getCurrency(), r.getFinalAmount(),
                        r.getChargeCount() == null ? 0L : r.getChargeCount()))
                .toList();
    }

    private static BillingCharge toView(BillingChargeMapper.ChargeRow r) {
        return new BillingCharge(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getUsageLedgerId() == null ? 0L : r.getUsageLedgerId(),
                r.getPriceVersionId() == null ? 0L : r.getPriceVersionId(),
                r.getChargeCode(), r.getChargeType(), r.getQuantity(), r.getUnitPrice(),
                r.getCurrency(), r.getAmount(), r.getDiscountAmount(), r.getFinalAmount(),
                r.getCalculationSnapshot(), r.getStatus(), r.getCalculatedAt());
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