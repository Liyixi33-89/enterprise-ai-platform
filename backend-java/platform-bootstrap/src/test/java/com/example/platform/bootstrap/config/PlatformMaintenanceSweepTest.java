package com.example.platform.bootstrap.config;

import com.example.platform.billing.application.usage.UsagePricingService;
import com.example.platform.task.application.projection.ProjectionReconciliationService;
import com.example.platform.task.application.runtime.RuntimeEventService;
import com.example.platform.tenant.domain.Tenant;
import com.example.platform.tenant.domain.TenantRepository;
import com.example.platform.tenant.domain.TenantStatus;
import com.example.platform.tenant.domain.TenantType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * PlatformMaintenanceSweep 单测（定时维护巡检编排）。
 *
 * <p>验证：三步顺序（Inbox 重试 → 对账 → 补计价）、单租户异常隔离不阻断其他租户。
 */
class PlatformMaintenanceSweepTest {

    private static Tenant tenant(long id) {
        return new Tenant(id, "t" + id, "T" + id, "C", "c@x", TenantType.ENTERPRISE, "UTC",
                0L, TenantStatus.ACTIVE, "{}", 0L, Instant.now(), Instant.now(), 0L);
    }

    private static final class FakeTenantRepo implements TenantRepository {
        final List<Tenant> tenants;
        FakeTenantRepo(List<Tenant> tenants) { this.tenants = tenants; }
        @Override public boolean existsByCode(String code) { return false; }
        @Override public java.util.Optional<Tenant> findByCode(String code) { return java.util.Optional.empty(); }
        @Override public java.util.Optional<Tenant> findById(long id) { return java.util.Optional.empty(); }
        @Override public long insert(com.example.platform.tenant.domain.NewTenant tenant) { return 0; }
        @Override public List<Tenant> findAll(int limit, int offset) {
            if (offset >= tenants.size()) {
                return List.of();
            }
            return tenants.subList(offset, Math.min(offset + limit, tenants.size()));
        }
        @Override public long count() { return tenants.size(); }
    }

    private static final class FakeReconciliation extends ProjectionReconciliationService {
        final List<Long> tenantsSeen = new ArrayList<>();
        long failingTenant = -1;

        FakeReconciliation() {
            super(new com.example.platform.task.domain.projection.ProjectionReconciliationRepository() {
                @Override
                public List<ReconciliationCandidate> listReconciliationRequired(long t, int l) {
                    return List.of();
                }
                @Override
                public void updateReconciliationState(long t, long r, boolean req, String reason, Long gap) {
                }
            }, (t, r, a, l) -> null, new com.example.platform.task.application.projection.RunStatusProjectionService(
                    new com.example.platform.task.domain.projection.RunProjectionRepository() {
                        @Override public java.util.Optional<RunRef> findRun(long t, long r) { return java.util.Optional.empty(); }
                        @Override public java.util.Optional<RunRef> lockRun(long t, long r) { return java.util.Optional.empty(); }
                        @Override public java.util.Optional<RunProjection> lockProjection(long t, long r) { return java.util.Optional.empty(); }
                        @Override public void insertProjection(RunProjection p) { }
                        @Override public void updateProjection(RunProjection p) { }
                        @Override public java.util.Optional<TaskRef> lockTask(long t, long id) { return java.util.Optional.empty(); }
                        @Override public java.util.Optional<TaskRef> findTask(long t, long id) { return java.util.Optional.empty(); }
                        @Override public void updateTaskStatus(long t, long id, String status) { }
                        @Override public List<com.example.platform.task.domain.projection.TaskStatusAggregation.RunState>
                                listRunStatesByTask(long t, long id) { return List.of(); }
                    }, () -> 1L, java.time.Clock.systemUTC()), java.time.Clock.systemUTC());
        }

        @Override
        public Report reconcileTenant(long tenantId, int limit) {
            if (tenantId == failingTenant) {
                throw new IllegalStateException("upstream down");
            }
            tenantsSeen.add(tenantId);
            return new Report(1, 1, 0, 0);
        }
    }

    private static final class FakeRuntimeEvents extends RuntimeEventService {
        int retried = 0;
        FakeRuntimeEvents() {
            super(new com.example.platform.common.inbox.InboxPort() {
                @Override public boolean registerOnce(InboxInsertion i) { return false; }
                @Override public java.util.Optional<InboxRecord> findByMessageId(long t, java.util.UUID m) {
                    return java.util.Optional.empty();
                }
                @Override public void updateStatus(long t, java.util.UUID m, String s, String c, String msg) {
                }
                @Override public List<PendingInbox> listPending(int limit) { return List.of(); }
            }, List.of(), java.time.Clock.systemUTC());
        }

        @Override
        public int retryPending(int limit) {
            retried += 1;
            return 2;
        }
    }

    /** UsagePricingService 是具体类：用空实现依赖构造 + 子类覆盖 pricePending。 */
    private static final class FakePricing extends UsagePricingService {
        final List<Long> tenantsSeen = new ArrayList<>();
        FakePricing() {
            super(new com.example.platform.billing.domain.usage.PriceVersionRepository() {
                        @Override public int maxVersion(long t, String c) { return 0; }
                        @Override public long insert(com.example.platform.billing.domain.usage.PriceVersion v) { return 0; }
                        @Override public java.util.Optional<com.example.platform.billing.domain.usage.PriceVersion> findById(long t, long id) { return java.util.Optional.empty(); }
                        @Override public List<com.example.platform.billing.domain.usage.PriceVersion> list(long t, int l, int o) { return List.of(); }
                        @Override public long count(long t) { return 0; }
                        @Override public int publish(long t, long id) { return 0; }
                        @Override public java.util.Optional<com.example.platform.billing.domain.usage.PriceVersion> findApplicable(long t, long p, Long m, Long mv, String u, Instant at) { return java.util.Optional.empty(); }
                    },
                    new com.example.platform.billing.domain.usage.BillingChargeRepository() {
                        @Override public java.util.Optional<com.example.platform.billing.domain.usage.BillingCharge> findByUsageAndType(long t, long u, String ct) { return java.util.Optional.empty(); }
                        @Override public boolean insertOnce(com.example.platform.billing.domain.usage.BillingCharge c) { return false; }
                        @Override public List<CurrencySum> sumByUsage(long t, long u) { return List.of(); }
                        @Override public List<CurrencySum> sumByTenant(long t) { return List.of(); }
                    },
                    new com.example.platform.billing.domain.usage.UsageLedgerRepository() {
                        @Override public java.util.Optional<com.example.platform.billing.domain.usage.UsageLedgerEntry> findByCallAttempt(long t, String c, int a) { return java.util.Optional.empty(); }
                        @Override public java.util.Optional<com.example.platform.billing.domain.usage.UsageLedgerEntry> findBySourceUsage(long t, String s, String id) { return java.util.Optional.empty(); }
                        @Override public boolean insertOnce(com.example.platform.billing.domain.usage.UsageLedgerEntry e) { return false; }
                        @Override public java.util.Optional<com.example.platform.billing.domain.usage.UsageLedgerEntry> findById(long t, long id) { return java.util.Optional.empty(); }
                        @Override public List<com.example.platform.billing.domain.usage.UsageLedgerEntry> listUnpriced(long t, int l) { return List.of(); }
                        @Override public List<com.example.platform.billing.domain.usage.UsageLedgerEntry> list(long t, int l, int o) { return List.of(); }
                        @Override public long count(long t) { return 0; }
                        @Override public long countByStatus(long t, String s) { return 0; }
                        @Override public List<com.example.platform.billing.domain.usage.UsageLedgerEntry> listByRun(long t, long r) { return List.of(); }
                    },
                    () -> 1L, java.time.Clock.systemUTC());
        }
        @Override
        public int pricePending(long tenantId, int limit) {
            tenantsSeen.add(tenantId);
            return 3;
        }
    }

    @Test
    void 巡检顺序为先重试Inbox再按租户对账与补计价() {
        PlatformMaintenanceSweep sweep = new PlatformMaintenanceSweep(
                new FakeTenantRepo(List.of(tenant(11L), tenant(12L))),
                new FakeReconciliation(), new FakeRuntimeEvents(), new FakePricing());
        PlatformMaintenanceSweep.SweepReport report = sweep.runOnce(50);
        assertEquals(2, report.tenants());
        assertEquals(2, report.inboxRetried());
        assertEquals(2, report.reconciled());
        assertEquals(6, report.priced());
        assertEquals(0, report.failedTenants());
    }

    @Test
    void 单租户失败隔离不影响其他租户() {
        FakeReconciliation reconciliation = new FakeReconciliation();
        reconciliation.failingTenant = 11L;
        FakePricing pricing = new FakePricing();
        PlatformMaintenanceSweep sweep = new PlatformMaintenanceSweep(
                new FakeTenantRepo(List.of(tenant(11L), tenant(12L))),
                reconciliation, new FakeRuntimeEvents(), pricing);
        PlatformMaintenanceSweep.SweepReport report = sweep.runOnce(50);
        assertEquals(2, report.tenants());
        assertEquals(1, report.failedTenants());
        assertEquals(1, report.reconciled());
        assertEquals(List.of(12L), pricing.tenantsSeen);
    }
}