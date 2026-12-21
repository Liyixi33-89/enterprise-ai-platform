package com.example.platform.billing.application.usage;

import com.example.platform.billing.domain.usage.UsageLedgerEntry;
import com.example.platform.billing.domain.usage.UsageLedgerRepository;
import com.example.platform.billing.domain.usage.UsageNormalization;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Usage 查询用例（CONTRACT-009 §19；M1.3 遗留补齐）。
 *
 * <p>边界（CONTRACT-009 §19.2）：查询按租户隔离；知道 runId 不等于有权读取成本信息
 * （由 Controller 层 {@code @PreAuthorize('usage:view')} 授权，本层只做租户范围查询）。
 *
 * <p>⚠️ 金额为 Decimal 字符串 + currency，不同币种不可相加；UNKNOWN 用量不计入费用。
 */
public class UsageQueryService {

    private final UsageLedgerRepository ledgerRepository;
    private final UsagePricingService pricingService;

    public UsageQueryService(UsageLedgerRepository ledgerRepository,
                             UsagePricingService pricingService) {
        this.ledgerRepository = Objects.requireNonNull(ledgerRepository, "ledgerRepository");
        this.pricingService = Objects.requireNonNull(pricingService, "pricingService");
    }

    /** 租户用量汇总（按币种分组的费用 + 账本计数）。 */
    public UsageSummary summarize(long tenantId) {
        long totalRecords = ledgerRepository.count(tenantId);
        long unknownCount = ledgerRepository.countByStatus(tenantId,
                UsageNormalization.LEDGER_CORRECTION_REQUIRED);
        long postedCount = ledgerRepository.countByStatus(tenantId,
                UsageNormalization.LEDGER_VALIDATED);
        List<UsagePricingService.CurrencyAggregate> byCurrency =
                pricingService.summarizeTenant(tenantId);
        return new UsageSummary(totalRecords, postedCount, unknownCount, byCurrency);
    }

    /** 账本分页查询。 */
    public List<UsageLedgerEntry> records(long tenantId, int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "page must be >= 1 and size in [1,100].");
        }
        return ledgerRepository.list(tenantId, size, (page - 1) * size);
    }

    /** 某 Run 的用量明细。 */
    public List<UsageLedgerEntry> runRecords(long tenantId, long runId) {
        if (runId <= 0) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "runId is required.");
        }
        return ledgerRepository.listByRun(tenantId, runId);
    }

    /** 汇总视图（金额为 Decimal 字符串）。 */
    public record UsageSummary(
            long totalRecords,
            long pricedRecords,
            long unknownRecords,
            List<UsagePricingService.CurrencyAggregate> costsByCurrency) {
    }

    /** 账本行视图（金额/数量 Decimal 字符串）。 */
    public record UsageRecordView(
            String usageId,
            String usageCode,
            String runId,
            String taskId,
            String callId,
            Integer attemptNo,
            String usageType,
            String quantity,
            String unit,
            String usageStatus,
            String occurredAt) {

        public static UsageRecordView from(UsageLedgerEntry e) {
            return new UsageRecordView(
                    String.valueOf(e.id()), e.usageCode(),
                    e.runId() == null ? null : String.valueOf(e.runId()),
                    e.taskId() == null ? null : String.valueOf(e.taskId()),
                    e.callId(), e.attemptNo(), e.usageType(),
                    decimal(e.quantity()), e.unit(), e.usageStatus(),
                    e.occurredAt() == null ? null : e.occurredAt().toString());
        }

        private static String decimal(BigDecimal value) {
            return value == null ? null : value.stripTrailingZeros().toPlainString();
        }
    }
}