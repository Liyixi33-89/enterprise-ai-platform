package com.example.platform.billing.domain.usage;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Usage 标准化领域规则（纯 JDK；CONTRACT-009 §4/§11；DB-008 §11）。
 */
public final class UsageNormalization {

    /** 计量来源枚举（usage-measured.schema.json usageSource）。 */
    public static final Set<String> USAGE_SOURCES = Set.of(
            "PROVIDER_RESPONSE", "ENGINE_CALCULATED", "RECONCILED");

    /** 可信度枚举（usage-measured.schema.json usageStatus）。 */
    public static final Set<String> USAGE_STATUSES = Set.of(
            "VERIFIED", "PARTIAL", "ESTIMATED", "UNKNOWN");

    /** 计量类型枚举（usage-measured.schema.json metricType）。 */
    public static final Set<String> METRIC_TYPES = Set.of(
            "CHAT_COMPLETION", "EMBEDDING", "RERANK", "EVALUATION", "IMAGE", "OTHER");

    public static final String STATUS_UNKNOWN = "UNKNOWN";
    public static final String STATUS_PARTIAL = "PARTIAL";
    public static final String STATUS_VERIFIED = "VERIFIED";

    /** 账本状态（DDL ck_ai_usage_status）。 */
    public static final String LEDGER_VALIDATED = "VALIDATED";
    public static final String LEDGER_CORRECTION_REQUIRED = "CORRECTION_REQUIRED";

    private UsageNormalization() {
    }

    /**
     * 账本 status 映射：UNKNOWN → CORRECTION_REQUIRED（不得视为零用量）；其余 → VALIDATED。
     */
    public static String ledgerStatusFor(String usageStatus) {
        return STATUS_UNKNOWN.equals(usageStatus) ? LEDGER_CORRECTION_REQUIRED : LEDGER_VALIDATED;
    }

    /**
     * 账本 quantity 计算（total tokens）：
     * <ul>
     *   <li>UNKNOWN：返回 null（不得填 0 冒充已知，CONTRACT-009 §4.4）；</li>
     *   <li>PARTIAL：仅对已知维度求和；两者皆 null 则 null；</li>
     *   <li>其余：input + output（均为 null 时 null）。</li>
     * </ul>
     */
    public static BigDecimal totalTokens(String usageStatus, Integer inputTokens, Integer outputTokens) {
        if (STATUS_UNKNOWN.equals(usageStatus)) {
            return null;
        }
        if (inputTokens == null && outputTokens == null) {
            return null;
        }
        long total = (inputTokens == null ? 0L : inputTokens) + (outputTokens == null ? 0L : outputTokens);
        return BigDecimal.valueOf(total);
    }

    /** 校验 token 维度：必须是 null 或 >= 0；UNKNOWN 时不应带数值（避免伪造用量）。 */
    public static void validateTokens(String usageStatus, Integer inputTokens, Integer outputTokens) {
        if (inputTokens != null && inputTokens < 0) {
            throw new IllegalArgumentException("inputTokens must be >= 0");
        }
        if (outputTokens != null && outputTokens < 0) {
            throw new IllegalArgumentException("outputTokens must be >= 0");
        }
        if (STATUS_UNKNOWN.equals(usageStatus) && (inputTokens != null || outputTokens != null)) {
            throw new IllegalArgumentException("UNKNOWN usage must not carry numeric token values");
        }
    }
}