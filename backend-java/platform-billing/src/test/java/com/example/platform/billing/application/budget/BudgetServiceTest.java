package com.example.platform.billing.application.budget;

import com.example.platform.billing.domain.budget.BudgetAccount;
import com.example.platform.billing.domain.budget.BudgetRepository;
import com.example.platform.billing.domain.budget.BudgetReservation;
import com.example.platform.billing.domain.budget.BudgetSettlement;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BudgetService 单测（PRD-16 FR-16-008/009）。
 */
class BudgetServiceTest {

    private static final long TENANT = 100001L;
    private static final long RUN = 20001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-21T02:00:00Z"), ZoneOffset.UTC);

    /** 内存预算仓储（条件占用语义与 SQL 一致）。 */
    private static final class FakeBudgetRepo implements BudgetRepository {
        final Map<Long, BudgetAccount> accounts = new LinkedHashMap<>();
        final Map<Long, BudgetReservation> reservations = new LinkedHashMap<>();
        final Map<Long, BudgetSettlement> settlements = new LinkedHashMap<>();
        final List<BudgetReservation> settlementCalls = new ArrayList<>();
        boolean failNextInsert = false;

        @Override
        public long insertAccount(BudgetAccount a) {
            if (accounts.values().stream().anyMatch(x -> x.accountCode().equals(a.accountCode()))) {
                throw new DuplicateBudgetCodeException("dup");
            }
            accounts.put(a.id(), a);
            return a.id();
        }

        @Override
        public Optional<BudgetAccount> findAccount(long tenantId, long id) {
            return Optional.ofNullable(accounts.get(id));
        }

        @Override
        public Optional<BudgetAccount> findAccountByCode(long tenantId, String accountCode) {
            return accounts.values().stream()
                    .filter(a -> a.accountCode().equals(accountCode)).findFirst();
        }

        @Override
        public List<BudgetAccount> listAccounts(long tenantId, int limit, int offset) {
            return new ArrayList<>(accounts.values());
        }

        @Override
        public long countAccounts(long tenantId) {
            return accounts.size();
        }

        @Override
        public boolean reserveAmount(long tenantId, long accountId, BigDecimal amount) {
            BudgetAccount a = accounts.get(accountId);
            if (a == null || !"ACTIVE".equals(a.status()) || a.available().compareTo(amount) < 0) {
                return false;
            }
            accounts.put(accountId, withAmounts(a, a.reservedAmount().add(amount), a.settledAmount()));
            return true;
        }

        @Override
        public int applySettlement(long tenantId, long accountId, BigDecimal reservedAmount,
                                   BigDecimal actualAmount) {
            BudgetAccount a = accounts.get(accountId);
            if (a == null || a.reservedAmount().compareTo(reservedAmount) < 0) {
                return 0;
            }
            accounts.put(accountId, withAmounts(a, a.reservedAmount().subtract(reservedAmount),
                    a.settledAmount().add(actualAmount)));
            return 1;
        }

        @Override
        public int releaseAmount(long tenantId, long accountId, BigDecimal amount) {
            BudgetAccount a = accounts.get(accountId);
            if (a == null || a.reservedAmount().compareTo(amount) < 0) {
                return 0;
            }
            accounts.put(accountId, withAmounts(a, a.reservedAmount().subtract(amount), a.settledAmount()));
            return 1;
        }

        @Override
        public long insertReservation(BudgetReservation r) {
            if (reservations.values().stream()
                    .anyMatch(x -> x.reservationKey().equals(r.reservationKey()))) {
                throw new DuplicateReservationKeyException("dup");
            }
            reservations.put(r.id(), r);
            return r.id();
        }

        @Override
        public Optional<BudgetReservation> findReservation(long tenantId, long id) {
            return Optional.ofNullable(reservations.get(id));
        }

        @Override
        public Optional<BudgetReservation> findReservationByKey(long tenantId, String reservationKey) {
            return reservations.values().stream()
                    .filter(r -> r.reservationKey().equals(reservationKey)).findFirst();
        }

        @Override
        public int markReservationSettled(long tenantId, long id, String fromStatus, String toStatus) {
            BudgetReservation r = reservations.get(id);
            if (r == null || !r.status().equals(fromStatus)) {
                return 0;
            }
            reservations.put(id, new BudgetReservation(r.id(), r.tenantId(), r.budgetAccountId(),
                    r.runId(), r.userId(), r.reservationKey(), r.amount(), r.currency(), toStatus,
                    r.reservedAt(), r.expiresAt()));
            return 1;
        }

        @Override
        public long insertSettlement(BudgetSettlement s) {
            if (settlements.values().stream().anyMatch(x -> x.reservationId() == s.reservationId())) {
                throw new DuplicateSettlementException("dup");
            }
            settlements.put(s.id(), s);
            return s.id();
        }

        @Override
        public Optional<BudgetSettlement> findSettlementByReservation(long tenantId, long reservationId) {
            return settlements.values().stream()
                    .filter(s -> s.reservationId() == reservationId).findFirst();
        }

        @Override
        public List<BudgetReservation> listReservations(long tenantId, long accountId, int limit) {
            return new ArrayList<>(reservations.values());
        }

        private static BudgetAccount withAmounts(BudgetAccount a, BigDecimal reserved, BigDecimal settled) {
            return new BudgetAccount(a.id(), a.tenantId(), a.accountCode(), a.accountName(),
                    a.scopeType(), a.scopeId(), a.currency(), a.periodType(), a.budgetLimit(),
                    reserved, settled, a.rowVersion() + 1, a.status(), a.createdAt(), a.updatedAt());
        }
    }

    private static final class Seq implements com.example.platform.common.IdGenerator {
        final AtomicLong v = new AtomicLong(1000);
        @Override
        public long nextId() { return v.incrementAndGet(); }
    }

    private static BudgetService service(FakeBudgetRepo repo) {
        return new BudgetService(repo, new Seq(), CLOCK);
    }

    @Test
    void 创建预算账户并按可用额度预留与结算() {
        FakeBudgetRepo repo = new FakeBudgetRepo();
        BudgetService svc = service(repo);
        BudgetAccount account = svc.createAccount(TENANT, new BudgetService.CreateAccountCommand(
                "bud-main", "主预算", "TENANT", null, "USD", "MONTHLY", new BigDecimal("100.00")));
        assertEquals("ACTIVE", account.status());
        assertEquals(new BigDecimal("100.00"), account.available());

        BudgetReservation r = svc.reserve(TENANT, new BudgetService.ReserveCommand(
                account.id(), RUN, 1L, "reserve:run:" + RUN, new BigDecimal("30.00"), null));
        assertEquals("RESERVED", r.status());
        // 预留占用可用额度（预留 ≠ 实际消费）
        BudgetAccount afterReserve = svc.getAccount(TENANT, account.id());
        assertEquals(new BigDecimal("30.00"), afterReserve.reservedAmount());
        assertEquals(0, afterReserve.settledAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("70.00"), afterReserve.available());

        BudgetSettlement settlement = svc.settle(TENANT, r.id(), new BigDecimal("12.50"), 99L);
        assertEquals(new BigDecimal("17.50"), settlement.differenceAmount(), "保留实际与预留差异");
        BudgetAccount afterSettle = svc.getAccount(TENANT, account.id());
        assertEquals(0, afterSettle.reservedAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("12.50"), afterSettle.settledAmount());
        assertEquals(new BigDecimal("87.50"), afterSettle.available());
        // 重复结算幂等（同一结算记录）
        BudgetSettlement again = svc.settle(TENANT, r.id(), new BigDecimal("999"), 99L);
        assertEquals(settlement.id(), again.id());
    }

    @Test
    void 重复预留同幂等键不重复占用额度() {
        FakeBudgetRepo repo = new FakeBudgetRepo();
        BudgetService svc = service(repo);
        BudgetAccount account = svc.createAccount(TENANT, new BudgetService.CreateAccountCommand(
                "bud-idem", "幂等预算", "TENANT", null, "USD", "MONTHLY", new BigDecimal("50.00")));
        BudgetService.ReserveCommand cmd = new BudgetService.ReserveCommand(
                account.id(), RUN, 1L, "reserve:run:idem", new BigDecimal("20.00"), null);
        BudgetReservation first = svc.reserve(TENANT, cmd);
        BudgetReservation second = svc.reserve(TENANT, cmd);
        assertEquals(first.id(), second.id());
        assertEquals(new BigDecimal("20.00"), svc.getAccount(TENANT, account.id()).reservedAmount(),
                "重复创建请求不得重复预留");
    }

    @Test
    void 余额不足拒绝预留并返回429预算超限() {
        FakeBudgetRepo repo = new FakeBudgetRepo();
        BudgetService svc = service(repo);
        BudgetAccount account = svc.createAccount(TENANT, new BudgetService.CreateAccountCommand(
                "bud-small", "小预算", "TENANT", null, "USD", "MONTHLY", new BigDecimal("10.00")));
        PlatformException ex = assertThrows(PlatformException.class, () ->
                svc.reserve(TENANT, new BudgetService.ReserveCommand(
                        account.id(), RUN, 1L, "reserve:over", new BigDecimal("10.01"), null)));
        assertEquals(ErrorCode.RUN_BUDGET_EXCEEDED, ex.code());
        assertEquals(429, ex.httpStatus());
        assertEquals(0, svc.getAccount(TENANT, account.id()).reservedAmount().compareTo(BigDecimal.ZERO));
    }

    @Test
    void 释放预留不计入实际消费() {
        FakeBudgetRepo repo = new FakeBudgetRepo();
        BudgetService svc = service(repo);
        BudgetAccount account = svc.createAccount(TENANT, new BudgetService.CreateAccountCommand(
                "bud-release", "释放预算", "TENANT", null, "USD", "MONTHLY", new BigDecimal("40.00")));
        BudgetReservation r = svc.reserve(TENANT, new BudgetService.ReserveCommand(
                account.id(), RUN, 1L, "reserve:release", new BigDecimal("25.00"), null));
        BudgetReservation released = svc.release(TENANT, r.id());
        assertEquals("RELEASED", released.status());
        BudgetAccount after = svc.getAccount(TENANT, account.id());
        assertEquals(0, after.reservedAmount().compareTo(BigDecimal.ZERO));
        assertEquals(0, after.settledAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("40.00"), after.available());
    }

    @Test
    void 账户编码重复返回409且非租户范围必须带scopeId() {
        FakeBudgetRepo repo = new FakeBudgetRepo();
        BudgetService svc = service(repo);
        svc.createAccount(TENANT, new BudgetService.CreateAccountCommand(
                "bud-dup", "A", "TENANT", null, "USD", "MONTHLY", BigDecimal.TEN));
        PlatformException dup = assertThrows(PlatformException.class, () ->
                svc.createAccount(TENANT, new BudgetService.CreateAccountCommand(
                        "bud-dup", "B", "TENANT", null, "USD", "MONTHLY", BigDecimal.TEN)));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, dup.code());
        assertEquals(409, dup.httpStatus());
        PlatformException invalid = assertThrows(PlatformException.class, () ->
                svc.createAccount(TENANT, new BudgetService.CreateAccountCommand(
                        "bud-user", "U", "USER", null, "USD", "MONTHLY", BigDecimal.TEN)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, invalid.code());
        assertTrue(dup.getMessage() != null);
    }
}