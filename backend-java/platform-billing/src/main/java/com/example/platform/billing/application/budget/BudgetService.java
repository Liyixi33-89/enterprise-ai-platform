package com.example.platform.billing.application.budget;

import com.example.platform.billing.domain.budget.BudgetAccount;
import com.example.platform.billing.domain.budget.BudgetRepository;
import com.example.platform.billing.domain.budget.BudgetReservation;
import com.example.platform.billing.domain.budget.BudgetRepository.DuplicateBudgetCodeException;
import com.example.platform.billing.domain.budget.BudgetRepository.DuplicateReservationKeyException;
import com.example.platform.billing.domain.budget.BudgetRepository.DuplicateSettlementException;
import com.example.platform.billing.domain.budget.BudgetSettlement;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 预算账户 / 预留 / 结算用例（PRD-16 FR-16-008/009）。
 *
 * <p>关键规则：
 * <ul>
 *   <li>预留在创建 Run 前发生：可用额度不足 → 拒绝（429 RUN_BUDGET_EXCEEDED），不得继续启动；</li>
 *   <li>重复创建请求不得重复预留：reservationKey（tenant 内唯一）幂等返回既有预留；</li>
 *   <li>额度占用是单条条件 UPDATE（防并发超额）；</li>
 *   <li>结算保留实际费用与预留的差异（difference 可为负）；</li>
 *   <li>预算预留 ≠ 实际消费（reserved 与 settled 分列，查询分别返回）。</li>
 * </ul>
 */
public class BudgetService {

    private static final Set<String> SCOPE_TYPES = Set.of("TENANT", "USER", "APPLICATION", "DEPARTMENT");
    private static final Set<String> PERIOD_TYPES =
            Set.of("DAILY", "WEEKLY", "MONTHLY", "QUARTERLY", "YEARLY", "TOTAL");

    private final BudgetRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public BudgetService(BudgetRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ---------------------------------------------------------------- account

    @Transactional
    public BudgetAccount createAccount(long tenantId, CreateAccountCommand c) {
        validateAccount(c);
        Instant now = clock.instant();
        BudgetAccount account = new BudgetAccount(
                idGenerator.nextId(), tenantId, c.accountCode().trim(), c.accountName().trim(),
                c.scopeType(), c.scopeType().equals("TENANT") ? null : c.scopeId(),
                c.currency(), c.periodType() == null ? "MONTHLY" : c.periodType(),
                c.budgetLimit(), BigDecimal.ZERO, BigDecimal.ZERO, 0L, "ACTIVE", now, now);
        try {
            repository.insertAccount(account);
        } catch (DuplicateBudgetCodeException ex) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Budget account code already exists.");
        }
        return repository.findAccount(tenantId, account.id()).orElse(account);
    }

    public BudgetAccount getAccount(long tenantId, long accountId) {
        return repository.findAccount(tenantId, accountId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Budget account not found."));
    }

    public List<BudgetAccount> listAccounts(long tenantId, int page, int size) {
        validatePage(page, size);
        return repository.listAccounts(tenantId, size, (page - 1) * size);
    }

    public long countAccounts(long tenantId) {
        return repository.countAccounts(tenantId);
    }

    // ------------------------------------------------------------- reservation

    /**
     * 预留预算（幂等：同 reservationKey 返回既有预留，不重复占用额度）。
     *
     * @throws PlatformException 429 RUN_BUDGET_EXCEEDED（额度不足）
     */
    @Transactional
    public BudgetReservation reserve(long tenantId, ReserveCommand c) {
        if (c.reservationKey() == null || c.reservationKey().isBlank()
                || c.reservationKey().length() > 150) {
            throw invalid("reservationKey is required and <= 150 chars.");
        }
        if (c.budgetAccountId() == null || c.budgetAccountId() <= 0) {
            throw invalid("budgetAccountId is required.");
        }
        if (c.runId() == null || c.runId() <= 0) {
            throw invalid("runId is required.");
        }
        if (c.amount() == null || c.amount().signum() < 0) {
            throw invalid("amount must be >= 0.");
        }
        var existing = repository.findReservationByKey(tenantId, c.reservationKey());
        if (existing.isPresent()) {
            return existing.get();
        }
        BudgetAccount account = getAccount(tenantId, c.budgetAccountId());
        if (!"ACTIVE".equals(account.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Budget account is not active.");
        }
        if (!repository.reserveAmount(tenantId, c.budgetAccountId(), c.amount())) {
            // 预留失败时不得继续启动受预算控制的运行（PRD-16 FR-16-008）
            throw new PlatformException(ErrorCode.RUN_BUDGET_EXCEEDED, 429,
                    "Insufficient budget available.");
        }
        BudgetReservation reservation = new BudgetReservation(
                idGenerator.nextId(), tenantId, c.budgetAccountId(), c.runId(), c.userId(),
                c.reservationKey().trim(), c.amount(), account.currency(), "RESERVED",
                clock.instant(), c.expiresAt());
        try {
            repository.insertReservation(reservation);
        } catch (DuplicateReservationKeyException ex) {
            // 并发同 key：本事务已占用额度必须显式释放（异常被捕获不回滚事务）
            repository.releaseAmount(tenantId, c.budgetAccountId(), c.amount());
            return repository.findReservationByKey(tenantId, c.reservationKey())
                    .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_IDEMPOTENCY_CONFLICT,
                            409, "Reservation key conflict."));
        }
        return reservation;
    }

    /**
     * 预算结算：按实际费用结算预留，释放差额。
     *
     * <p>UNKNOWN/不完整用量由调用方保持 SETTLEMENT_PENDING（不静默清零）：
     * 本方法只做「已知实际费用」的结算；重复结算幂等返回既有结算记录。
     */
    @Transactional
    public BudgetSettlement settle(long tenantId, long reservationId,
                                   BigDecimal actualAmount, Long usageLedgerId) {
        if (reservationId <= 0) {
            throw invalid("reservationId is required.");
        }
        if (actualAmount == null || actualAmount.signum() < 0) {
            throw invalid("actualAmount must be >= 0.");
        }
        BudgetReservation reservation = repository.findReservation(tenantId, reservationId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Budget reservation not found."));
        var existing = repository.findSettlementByReservation(tenantId, reservationId);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (!"RESERVED".equals(reservation.status())
                && !"SETTLEMENT_PENDING".equals(reservation.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Budget reservation state does not allow settlement.");
        }
        if (repository.markReservationSettled(tenantId, reservationId, reservation.status(),
                "SETTLED") != 1) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Budget reservation state does not allow settlement.");
        }
        if (repository.applySettlement(tenantId, reservation.budgetAccountId(),
                reservation.amount(), actualAmount) != 1) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Budget account cannot apply settlement.");
        }
        BigDecimal difference = reservation.amount().subtract(actualAmount);
        BudgetSettlement settlement = new BudgetSettlement(
                idGenerator.nextId(), tenantId, reservationId, usageLedgerId,
                reservation.amount(), actualAmount, difference, reservation.currency(),
                "SETTLED", clock.instant());
        try {
            repository.insertSettlement(settlement);
        } catch (DuplicateSettlementException ex) {
            return repository.findSettlementByReservation(tenantId, reservationId).orElse(settlement);
        }
        return settlement;
    }

    /** 释放预留（不消费）：用于取消/失败且确认未产生费用的场景。 */
    @Transactional
    public BudgetReservation release(long tenantId, long reservationId) {
        BudgetReservation reservation = repository.findReservation(tenantId, reservationId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Budget reservation not found."));
        if ("RELEASED".equals(reservation.status()) || "SETTLED".equals(reservation.status())) {
            return reservation;
        }
        if (repository.markReservationSettled(tenantId, reservationId, reservation.status(),
                "RELEASED") != 1) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Budget reservation state does not allow release.");
        }
        repository.releaseAmount(tenantId, reservation.budgetAccountId(), reservation.amount());
        return repository.findReservation(tenantId, reservationId).orElse(reservation);
    }

    public List<BudgetReservation> listReservations(long tenantId, long accountId, int limit) {
        int bounded = Math.max(1, Math.min(limit, 200));
        return repository.listReservations(tenantId, accountId, bounded);
    }

    public BudgetSettlement findSettlement(long tenantId, long reservationId) {
        return repository.findSettlementByReservation(tenantId, reservationId).orElse(null);
    }

    private static void validateAccount(CreateAccountCommand c) {
        if (c.accountCode() == null || c.accountCode().isBlank() || c.accountCode().length() > 100) {
            throw invalid("accountCode is required and <= 100 chars.");
        }
        if (c.accountName() == null || c.accountName().isBlank() || c.accountName().length() > 200) {
            throw invalid("accountName is required and <= 200 chars.");
        }
        if (c.scopeType() == null || !SCOPE_TYPES.contains(c.scopeType())) {
            throw invalid("scopeType must be TENANT/USER/APPLICATION/DEPARTMENT.");
        }
        if (!"TENANT".equals(c.scopeType()) && (c.scopeId() == null || c.scopeId() <= 0)) {
            throw invalid("scopeId is required for non-TENANT scope.");
        }
        if (c.currency() == null || !c.currency().matches("^[A-Z]{3}$")) {
            throw invalid("currency must be 3 uppercase letters.");
        }
        if (c.periodType() != null && !PERIOD_TYPES.contains(c.periodType())) {
            throw invalid("periodType is invalid.");
        }
        if (c.budgetLimit() == null || c.budgetLimit().signum() < 0) {
            throw invalid("budgetLimit must be >= 0.");
        }
    }

    private static void validatePage(int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "page must be >= 1 and size in [1,100].");
        }
    }

    private static PlatformException invalid(String message) {
        return new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, message);
    }

    public record CreateAccountCommand(String accountCode, String accountName, String scopeType,
                                       Long scopeId, String currency, String periodType,
                                       BigDecimal budgetLimit) {
    }

    public record ReserveCommand(Long budgetAccountId, Long runId, Long userId,
                                 String reservationKey, BigDecimal amount, Instant expiresAt) {
    }
}