package com.example.platform.billing.application.usage;

import com.example.platform.billing.domain.usage.BillingCharge;
import com.example.platform.billing.domain.usage.BillingChargeRepository;
import com.example.platform.billing.domain.usage.PriceCalculator;
import com.example.platform.billing.domain.usage.PriceVersion;
import com.example.platform.billing.domain.usage.PriceVersionRepository;
import com.example.platform.billing.domain.usage.UsageLedgerEntry;
import com.example.platform.billing.domain.usage.UsageLedgerRepository;
import com.example.platform.billing.domain.usage.UsageNormalization;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Usage 计价用例（PRD-16 FR-16-004/005；CONTRACT-009 §14；DB-008 §13~§15；M1.3 遗留补齐）。
 *
 * <p>规则：
 * <ul>
 *   <li>价格选择以 Usage 的 {@code occurredAt}（实际发生时间）为准，不用「当前最新」；</li>
 *   <li>价格版本必须 PUBLISHED 且生效；缺失 → 不计算（返回 empty），不得擅自用其他模型价格；</li>
 *   <li>UNKNOWN 用量不计算（不得记零费用）；</li>
 *   <li>同账本行 + 同 chargeType 幂等；已入账金额不得因后续价格变更被改（新价格只影响新计算）；</li>
 *   <li>金额 BigDecimal + currency；快照记录 quantity/unitPrice/priceVersion/舍入规则/最终金额。</li>
 * </ul>
 */
public class UsagePricingService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final PriceVersionRepository priceRepository;
    private final BillingChargeRepository chargeRepository;
    private final UsageLedgerRepository ledgerRepository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public UsagePricingService(PriceVersionRepository priceRepository,
                               BillingChargeRepository chargeRepository,
                               UsageLedgerRepository ledgerRepository,
                               IdGenerator idGenerator,
                               Clock clock) {
        this.priceRepository = Objects.requireNonNull(priceRepository, "priceRepository");
        this.chargeRepository = Objects.requireNonNull(chargeRepository, "chargeRepository");
        this.ledgerRepository = Objects.requireNonNull(ledgerRepository, "ledgerRepository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * 对一条账本记录计价（幂等）。
     *
     * @return 新生成或既有的费用记录；无法计价（UNKNOWN / 缺价格）返回 empty
     */
    @Transactional
    public Optional<BillingCharge> priceUsage(long tenantId, long usageLedgerId) {
        if (usageLedgerId <= 0) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "usageLedgerId is required.");
        }
        UsageLedgerEntry entry = ledgerRepository.findById(tenantId, usageLedgerId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Usage ledger record not found."));
        if (UsageNormalization.STATUS_UNKNOWN.equals(entry.usageStatus())
                || UsageNormalization.LEDGER_CORRECTION_REQUIRED.equals(entry.usageStatus())) {
            // UNKNOWN 不得计费为 0；待补账后重新计价（CONTRACT-009 §11）
            return Optional.empty();
        }
        Optional<BillingCharge> existing = chargeRepository.findByUsageAndType(
                tenantId, usageLedgerId, entry.usageType());
        if (existing.isPresent()) {
            return existing;
        }
        JsonNode meta = readMeta(entry.metadataJson());
        Long providerId = longField(meta, "providerId");
        Long modelVersionId = longField(meta, "modelVersionId");
        Long modelId = longField(meta, "modelId");
        // 价格选择：provider + (modelVersionId / modelId 可空) + usageType；
        // providerId 缺失时无法安全选价 → 不擅自套价（PRD-16 FR-16-004 约束 7）
        if (providerId == null) {
            return Optional.empty();
        }
        Optional<PriceVersion> price = priceRepository.findApplicable(
                tenantId, providerId, modelId, modelVersionId, entry.usageType(), entry.occurredAt());
        if (price.isEmpty() || !price.get().effectiveAt(entry.occurredAt())) {
            // 价格缺失 → 不计算（PENDING_PRICING），不得用其他模型价格
            return Optional.empty();
        }
        PriceCalculator.PricingResult result = PriceCalculator.calculate(
                new PriceCalculator.PricingInput(
                        entry.usageType(), entry.quantity(), price.get(), entry.usageStatus()));
        if (result == null) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        BillingCharge charge = new BillingCharge(
                idGenerator.nextId(), tenantId, usageLedgerId, price.get().id(),
                "charge-" + usageLedgerId + "-" + entry.usageType(), entry.usageType(),
                result.quantity(), result.unitPrice(), result.currency(), result.amount(),
                result.discountAmount(), result.finalAmount(), result.snapshotJson(),
                "CALCULATED", now);
        if (!chargeRepository.insertOnce(charge)) {
            return chargeRepository.findByUsageAndType(tenantId, usageLedgerId, entry.usageType());
        }
        return Optional.of(charge);
    }

    /** 对租户下全部待计价账本行批量计价（幂等；供补账/定时任务调用）。 */
    @Transactional
    public int pricePending(long tenantId, int limit) {
        int bounded = Math.max(1, Math.min(limit, 200));
        List<UsageLedgerEntry> pending = ledgerRepository.listUnpriced(tenantId, bounded);
        int calculated = 0;
        for (UsageLedgerEntry entry : pending) {
            if (priceUsage(tenantId, entry.id()).isPresent()) {
                calculated++;
            }
        }
        return calculated;
    }

    /** 按租户 + 币种汇总（金额 Decimal 字符串，不同币种不相加）。 */
    public List<CurrencyAggregate> summarizeTenant(long tenantId) {
        return chargeRepository.sumByTenant(tenantId).stream()
                .map(s -> new CurrencyAggregate(s.currency(), s.finalAmount().toPlainString(),
                        s.chargeCount()))
                .toList();
    }

    /** 租户按币种汇总。 */
    public record CurrencyAggregate(String currency, String finalAmount, long chargeCount) {
    }

    private static JsonNode readMeta(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return JSON.readTree(json);
        } catch (Exception ex) {
            return null;
        }
    }

    private static Long longField(JsonNode node, String field) {
        if (node == null || !node.has(field) || node.get(field).isNull()) {
            return null;
        }
        try {
            return Long.parseLong(node.get(field).asText());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}