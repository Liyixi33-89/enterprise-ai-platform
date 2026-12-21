package com.example.platform.bootstrap.config;

import com.example.platform.billing.application.usage.UsagePricingService;
import com.example.platform.bootstrap.mq.RocketMqRuntimeEventConsumer;
import com.example.platform.integration.application.event.RuntimeEventMqHandler;
import com.example.platform.task.application.projection.ProjectionReconciliationService;
import com.example.platform.task.application.runtime.RuntimeEventService;
import com.example.platform.tenant.domain.Tenant;
import com.example.platform.tenant.domain.TenantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;

/**
 * 定时调度与 MQ 消费装配（bootstrap 组合根）。
 *
 * <p>内容：
 * <ul>
 *   <li>{@link PlatformMaintenanceSweep}：租户级维护巡检（投影缺口对账 → Inbox 待重试重投 →
 *       待计价账本补计价），由 {@code @Scheduled} 驱动；</li>
 *   <li>{@link RocketMqRuntimeEventConsumer}：RocketMQ 事实 topic 消费入口（可选）。</li>
 * </ul>
 *
 * <p>⚠️ 调度默认开启（{@code platform.scheduling.enabled}，可用环境变量
 * {@code PLATFORM_SCHEDULING_ENABLED=false} 关闭）；首次执行延迟
 * {@code platform.scheduling.initial-delay-ms}（默认 30s），避免启动即压库。
 * IT/测试上下文应显式关闭（避免与断言争用数据库）。
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "platform.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingWiring {

    private static final Logger log = LoggerFactory.getLogger(SchedulingWiring.class);

    @Bean
    public PlatformMaintenanceSweep platformMaintenanceSweep(
            TenantRepository tenantRepository,
            ProjectionReconciliationService reconciliationService,
            RuntimeEventService runtimeEventService,
            UsagePricingService usagePricingService) {
        return new PlatformMaintenanceSweep(tenantRepository, reconciliationService,
                runtimeEventService, usagePricingService);
    }

    /** 维护巡检调度（固定延迟，单实例串行）。 */
    @Bean
    public MaintenanceScheduler maintenanceScheduler(
            PlatformMaintenanceSweep sweep,
            @Value("${platform.scheduling.sweep-limit:100}") int limit) {
        return new MaintenanceScheduler(sweep, limit);
    }

    // ------------------------------------------------------------ MQ 消费入口（可选）
    @Bean
    public RuntimeEventMqHandler runtimeEventMqHandler(RuntimeEventService runtimeEventService) {
        return new RuntimeEventMqHandler(runtimeEventService);
    }

    @Bean
    @ConditionalOnProperty(name = "platform.mq.enabled", havingValue = "true")
    public RocketMqRuntimeEventConsumer rocketMqRuntimeEventConsumer(
            RuntimeEventMqHandler handler,
            @Value("${rocketmq.name-server:}") String nameServer,
            @Value("${platform.mq.topic:engine.platform.events}") String topic,
            @Value("${platform.mq.consumer-group:java-platform-runtime-events}") String consumerGroup) {
        return new RocketMqRuntimeEventConsumer(handler, nameServer, topic, consumerGroup);
    }

    /** 运维巡检任务：对账 / Inbox 重试 / 待计价补价。 */
    public static class MaintenanceScheduler {

        private static final Logger log = LoggerFactory.getLogger(MaintenanceScheduler.class);

        private final PlatformMaintenanceSweep sweep;
        private final int limit;

        public MaintenanceScheduler(PlatformMaintenanceSweep sweep, int limit) {
            this.sweep = sweep;
            this.limit = Math.max(1, Math.min(limit, 500));
        }

        @Scheduled(fixedDelayString = "${platform.scheduling.sweep-interval-ms:60000}",
                initialDelayString = "${platform.scheduling.initial-delay-ms:30000}")
        public void sweep() {
            try {
                PlatformMaintenanceSweep.SweepReport report = sweep.runOnce(limit);
                if (report.reconciled() > 0 || report.inboxRetried() > 0 || report.priced() > 0) {
                    log.info("maintenance sweep: {}", report);
                }
            } catch (RuntimeException ex) {
                // 单次失败不终止调度（下一周期重试）
                log.warn("maintenance sweep failed: {}", ex.getMessage());
            }
        }
    }
}