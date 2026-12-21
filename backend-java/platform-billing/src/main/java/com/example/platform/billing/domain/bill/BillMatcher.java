package com.example.platform.billing.domain.bill;

import com.example.platform.billing.domain.bill.BillRepository.PlatformCharge;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 平台费用与供应商账单记录的纯匹配规则（PRD-16 FR-16-012；纯 JDK，domain 层）。
 *
 * <p>只在**同币种 + 同 provider + 同账单周期**内比较（不同币种/周期不能直接比较）。
 *
 * <p>匹配优先级（每条供应商记录贪心选最合适的一条平台记录，匹配后消耗）：
 * <ol>
 *   <li>数量与金额均一致 → MATCHED；</li>
 *   <li>数量一致、金额不同 → AMOUNT_MISMATCH；</li>
 *   <li>金额一致、数量不同 → USAGE_MISMATCH；</li>
 *   <li>无候选 → PROVIDER_ONLY。</li>
 * </ol>
 * 未匹配的平台记录 → PLATFORM_ONLY。同一 model（双方均有 modelId 时必须相等）。
 */
public final class BillMatcher {

    public static final String MATCHED = "MATCHED";
    public static final String PLATFORM_ONLY = "PLATFORM_ONLY";
    public static final String PROVIDER_ONLY = "PROVIDER_ONLY";
    public static final String AMOUNT_MISMATCH = "AMOUNT_MISMATCH";
    public static final String USAGE_MISMATCH = "USAGE_MISMATCH";

    private BillMatcher() {
    }

    /** 匹配结果（一条供应商记录 ↔ 可选平台记录）。 */
    public record MatchOutcome(BillRecord providerRecord, PlatformCharge platformCharge,
                               String resultCode) {
    }

    /**
     * 执行匹配。
     *
     * @param providerRecords 本次导入的供应商记录（币种已与 import 一致）
     * @param platformCharges 平台侧候选（同 provider + 同币种 + 同周期）
     */
    public static List<MatchOutcome> match(List<BillRecord> providerRecords,
                                           List<PlatformCharge> platformCharges) {
        List<PlatformCharge> remaining = new ArrayList<>(platformCharges);
        List<MatchOutcome> outcomes = new ArrayList<>();
        for (BillRecord provider : providerRecords) {
            PlatformCharge exact = null;
            PlatformCharge sameQty = null;
            PlatformCharge sameAmount = null;
            for (PlatformCharge candidate : remaining) {
                if (!sameModel(provider.modelId(), candidate.modelId())) {
                    continue;
                }
                boolean amountEq = amountEquals(provider.amount(), candidate.finalAmount());
                boolean qtyEq = quantityEquals(provider.usageQuantity(), candidate.quantity());
                if (amountEq && qtyEq) {
                    exact = candidate;
                    break;
                }
                if (qtyEq && sameQty == null) {
                    sameQty = candidate;
                }
                if (amountEq && sameAmount == null) {
                    sameAmount = candidate;
                }
            }
            if (exact != null) {
                remaining.remove(exact);
                outcomes.add(new MatchOutcome(provider, exact, MATCHED));
            } else if (sameQty != null) {
                remaining.remove(sameQty);
                outcomes.add(new MatchOutcome(provider, sameQty, AMOUNT_MISMATCH));
            } else if (sameAmount != null) {
                remaining.remove(sameAmount);
                outcomes.add(new MatchOutcome(provider, sameAmount, USAGE_MISMATCH));
            } else {
                outcomes.add(new MatchOutcome(provider, null, PROVIDER_ONLY));
            }
        }
        for (PlatformCharge leftover : remaining) {
            outcomes.add(new MatchOutcome(null, leftover, PLATFORM_ONLY));
        }
        return outcomes;
    }

    private static boolean sameModel(Long providerModelId, Long platformModelId) {
        if (providerModelId == null || platformModelId == null) {
            return true;
        }
        return providerModelId.equals(platformModelId);
    }

    private static boolean amountEquals(BigDecimal a, BigDecimal b) {
        return a != null && b != null && a.compareTo(b) == 0;
    }

    private static boolean quantityEquals(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) {
            return false;
        }
        return a.compareTo(b) == 0;
    }
}