package com.example.platform.bootstrap.config;

import com.example.platform.billing.application.usage.UsagePricingService;
import com.example.platform.task.application.projection.ProjectionReconciliationService;
import com.example.platform.task.application.runtime.RuntimeEventService;
import com.example.platform.tenant.domain.Tenant;
import com.example.platform.tenant.domain.TenantRepository;

import java.util.List;
import java.util.Objects;

/**
 * 平台维护巡检（单次执行的纯编排；由 {@link SchedulingWiring.MaintenanceScheduler} 周期触发，
 * 也可由测试或运维手动调用）。
 *
 * <p>三步（顺序有依赖）：
 * <ol>
 *   <li><b>Inbox 待重试重投</b>：缺口 RETRY_WAIT / RECEIVED 的事件重新分发（补齐后投影可推进）；</li>
 *   <li><b>投影缺口对账</b>：对 {@code reconciliation_required=TRUE} 的投影拉权威事实重放；</li>
 *   <li><b>待计价账本补计价</b>：缺价格/迟到的已验证账本行在价格发布后补算费用。</li>
 * </ol>
 *
 * <p>⚠️ 单个租户失败不影响其他租户（隔离异常并计入 failedTenants）。
 */
public class PlatformMaintenanceSweep {

    private static final int TENANT_PAGE = 100;

    private final TenantRepository tenantRepository;
    private final ProjectionReconciliationService reconciliationService;
    private final RuntimeEventService runtimeEventService;
    private final UsagePricingService usagePricingService;

    public PlatformMaintenanceSweep(TenantRepository tenantRepository,
                                    ProjectionReconciliationService reconciliationService,
                                    RuntimeEventService runtimeEventService,
                                    UsagePricingService usagePricingService) {
        this.tenantRepository = Objects.requireNonNull(tenantRepository, "tenantRepository");
        this.reconciliationService = Objects.requireNonNull(reconciliationService, "reconciliationService");
        this.runtimeEventService = Objects.requireNonNull(runtimeEventService, "runtimeEventService");
        this.usagePricingService = Objects.requireNonNull(usagePricingService, "usagePricingService");
    }

    /** 单次巡检汇总。 */
    public record SweepReport(int tenants, int inboxRetried, int reconciled, int priced,
                              int failedTenants) {
    }

    /**
     * 执行一次巡检。
     *
     * @param perTenantLimit 每租户每步最多处理条数（1..200）
     */
    public SweepReport runOnce(int perTenantLimit) {
        int limit = Math.max(1, Math.min(perTenantLimit, 200));
        int inboxRetried = 0;
        try {
            inboxRetried = runtimeEventService.retryPending(limit);
        } catch (RuntimeException ex) {
            // Inbox 重试失败不阻断后续对账
            inboxRetried = 0;
        }
        int tenants = 0;
        int reconciled = 0;
        int priced = 0;
        int failedTenants = 0;
        int offset = 0;
        while (true) {
            List<Tenant> page = tenantRepository.findAll(TENANT_PAGE, offset);
            if (page == null || page.isEmpty()) {
                break;
            }
            for (Tenant tenant : page) {
                tenants++;
                try {
                    ProjectionReconciliationService.Report report =
                            reconciliationService.reconcileTenant(tenant.id(), limit);
                    reconciled += report.reconciled();
                    priced += usagePricingService.pricePending(tenant.id(), limit);
                } catch (RuntimeException ex) {
                    failedTenants++;
                }
            }
            if (page.size() < TENANT_PAGE) {
                break;
            }
            offset += TENANT_PAGE;
        }
        return new SweepReport(tenants, inboxRetried, reconciled, priced, failedTenants);
    }
}