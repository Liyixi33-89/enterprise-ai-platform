package com.example.platform.billing.domain.budget;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * 预算仓储端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：billing（ai_budget_account / ai_budget_reservation / ai_budget_settlement）。
 *
 * <p>⚠️ 预留的额度占用必须是**条件原子更新**（单条 UPDATE ... WHERE 剩余额度足够），
 * 防止并发请求同时消耗同一剩余额度（PRD-16 FR-16-009 约束 7）。
 */
public interface BudgetRepository {

    long insertAccount(BudgetAccount account);

    Optional<BudgetAccount> findAccount(long tenantId, long id);

    Optional<BudgetAccount> findAccountByCode(long tenantId, String accountCode);

    List<BudgetAccount> listAccounts(long tenantId, int limit, int offset);

    long countAccounts(long tenantId);

    /**
     * 原子占用预留额度（剩余额度足够才更新）。
     *
     * @return true = 占用成功；false = 余额不足或账户非 ACTIVE
     */
    boolean reserveAmount(long tenantId, long accountId, BigDecimal amount);

    /** 结算：释放预留并累计实际消费（reserved -= reservedAmount, settled += actualAmount）。 */
    int applySettlement(long tenantId, long accountId, BigDecimal reservedAmount, BigDecimal actualAmount);

    /** 释放预留（不消费）：reserved -= amount。 */
    int releaseAmount(long tenantId, long accountId, BigDecimal amount);

    long insertReservation(BudgetReservation reservation);

    Optional<BudgetReservation> findReservation(long tenantId, long id);

    Optional<BudgetReservation> findReservationByKey(long tenantId, String reservationKey);

    int markReservationSettled(long tenantId, long id, String fromStatus, String toStatus);

    long insertSettlement(BudgetSettlement settlement);

    Optional<BudgetSettlement> findSettlementByReservation(long tenantId, long reservationId);

    List<BudgetReservation> listReservations(long tenantId, long accountId, int limit);

    /** 预算账户编码重复（infrastructure 唯一约束转换，application 映射 409）。 */
    final class DuplicateBudgetCodeException extends RuntimeException {
        public DuplicateBudgetCodeException(String message) {
            super(message);
        }
    }

    /** 预留幂等键重复（并发同 key，application 幂等返回既有预留）。 */
    final class DuplicateReservationKeyException extends RuntimeException {
        public DuplicateReservationKeyException(String message) {
            super(message);
        }
    }

    /** 同一预留重复结算（application 幂等返回既有结算）。 */
    final class DuplicateSettlementException extends RuntimeException {
        public DuplicateSettlementException(String message) {
            super(message);
        }
    }
}