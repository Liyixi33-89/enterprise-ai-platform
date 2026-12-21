package com.example.platform.billing.infrastructure.budget;

import com.example.platform.billing.domain.budget.BudgetAccount;
import com.example.platform.billing.domain.budget.BudgetRepository;
import com.example.platform.billing.domain.budget.BudgetReservation;
import com.example.platform.billing.domain.budget.BudgetSettlement;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * BudgetRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class BudgetRepositoryAdapter implements BudgetRepository {

    private final BudgetMapper mapper;

    public BudgetRepositoryAdapter(BudgetMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long insertAccount(BudgetAccount a) {
        BudgetMapper.AccountRow r = new BudgetMapper.AccountRow();
        r.setId(a.id());
        r.setTenantId(a.tenantId());
        r.setAccountCode(a.accountCode());
        r.setAccountName(a.accountName());
        r.setScopeType(a.scopeType());
        r.setScopeId(a.scopeId());
        r.setCurrency(a.currency());
        r.setPeriodType(a.periodType());
        r.setBudgetLimit(a.budgetLimit());
        r.setReservedAmount(a.reservedAmount());
        r.setSettledAmount(a.settledAmount());
        r.setStatus(a.status());
        r.setCreatedAt(a.createdAt());
        r.setUpdatedAt(a.updatedAt());
        try {
            mapper.insertAccount(r);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new BudgetRepository.DuplicateBudgetCodeException("duplicate budget account code");
            }
            throw ex;
        }
        return a.id();
    }

    @Override
    public Optional<BudgetAccount> findAccount(long tenantId, long id) {
        return Optional.ofNullable(mapper.findAccount(tenantId, id))
                .map(BudgetRepositoryAdapter::toAccount);
    }

    @Override
    public Optional<BudgetAccount> findAccountByCode(long tenantId, String accountCode) {
        return Optional.ofNullable(mapper.findAccountByCode(tenantId, accountCode))
                .map(BudgetRepositoryAdapter::toAccount);
    }

    @Override
    public List<BudgetAccount> listAccounts(long tenantId, int limit, int offset) {
        return mapper.listAccounts(tenantId, limit, offset).stream()
                .map(BudgetRepositoryAdapter::toAccount).toList();
    }

    @Override
    public long countAccounts(long tenantId) {
        return mapper.countAccounts(tenantId);
    }

    @Override
    public boolean reserveAmount(long tenantId, long accountId, BigDecimal amount) {
        return mapper.reserveAmount(tenantId, accountId, amount) == 1;
    }

    @Override
    public int applySettlement(long tenantId, long accountId, BigDecimal reservedAmount,
                               BigDecimal actualAmount) {
        return mapper.applySettlement(tenantId, accountId, reservedAmount, actualAmount);
    }

    @Override
    public int releaseAmount(long tenantId, long accountId, BigDecimal amount) {
        return mapper.releaseAmount(tenantId, accountId, amount);
    }

    @Override
    public long insertReservation(BudgetReservation r) {
        BudgetMapper.ReservationRow row = new BudgetMapper.ReservationRow();
        row.setId(r.id());
        row.setTenantId(r.tenantId());
        row.setBudgetAccountId(r.budgetAccountId());
        row.setRunId(r.runId());
        row.setUserId(r.userId());
        row.setReservationKey(r.reservationKey());
        row.setAmount(r.amount());
        row.setCurrency(r.currency());
        row.setStatus(r.status());
        row.setReservedAt(r.reservedAt());
        row.setExpiresAt(r.expiresAt());
        try {
            mapper.insertReservation(row);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new BudgetRepository.DuplicateReservationKeyException("duplicate reservation key");
            }
            throw ex;
        }
        return r.id();
    }

    @Override
    public Optional<BudgetReservation> findReservation(long tenantId, long id) {
        return Optional.ofNullable(mapper.findReservation(tenantId, id))
                .map(BudgetRepositoryAdapter::toReservation);
    }

    @Override
    public Optional<BudgetReservation> findReservationByKey(long tenantId, String reservationKey) {
        return Optional.ofNullable(mapper.findReservationByKey(tenantId, reservationKey))
                .map(BudgetRepositoryAdapter::toReservation);
    }

    @Override
    public int markReservationSettled(long tenantId, long id, String fromStatus, String toStatus) {
        return mapper.markReservation(tenantId, id, fromStatus, toStatus);
    }

    @Override
    public long insertSettlement(BudgetSettlement s) {
        BudgetMapper.SettlementRow row = new BudgetMapper.SettlementRow();
        row.setId(s.id());
        row.setTenantId(s.tenantId());
        row.setReservationId(s.reservationId());
        row.setUsageLedgerId(s.usageLedgerId());
        row.setReservedAmount(s.reservedAmount());
        row.setActualAmount(s.actualAmount());
        row.setDifferenceAmount(s.differenceAmount());
        row.setCurrency(s.currency());
        row.setStatus(s.status());
        row.setSettledAt(s.settledAt());
        try {
            mapper.insertSettlement(row);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new DuplicateSettlementException("reservation already settled");
            }
            throw ex;
        }
        return s.id();
    }

    @Override
    public Optional<BudgetSettlement> findSettlementByReservation(long tenantId, long reservationId) {
        return Optional.ofNullable(mapper.findSettlementByReservation(tenantId, reservationId))
                .map(r -> new BudgetSettlement(
                        r.getId() == null ? 0L : r.getId(),
                        r.getTenantId() == null ? 0L : r.getTenantId(),
                        r.getReservationId() == null ? 0L : r.getReservationId(),
                        r.getUsageLedgerId(), r.getReservedAmount(), r.getActualAmount(),
                        r.getDifferenceAmount(), r.getCurrency(), r.getStatus(), r.getSettledAt()));
    }

    @Override
    public List<BudgetReservation> listReservations(long tenantId, long accountId, int limit) {
        return mapper.listReservations(tenantId, accountId, limit).stream()
                .map(BudgetRepositoryAdapter::toReservation).toList();
    }

    private static BudgetAccount toAccount(BudgetMapper.AccountRow r) {
        return new BudgetAccount(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getAccountCode(), r.getAccountName(), r.getScopeType(), r.getScopeId(),
                r.getCurrency(), r.getPeriodType(), r.getBudgetLimit(), r.getReservedAmount(),
                r.getSettledAmount(), r.getRowVersion() == null ? 0L : r.getRowVersion(),
                r.getStatus(), r.getCreatedAt(), r.getUpdatedAt());
    }

    private static BudgetReservation toReservation(BudgetMapper.ReservationRow r) {
        return new BudgetReservation(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getBudgetAccountId() == null ? 0L : r.getBudgetAccountId(),
                r.getRunId() == null ? 0L : r.getRunId(),
                r.getUserId(), r.getReservationKey(), r.getAmount(), r.getCurrency(),
                r.getStatus(), r.getReservedAt(), r.getExpiresAt());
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