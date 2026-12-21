package com.example.platform.billing.domain.usage;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Usage 唯一账本行视图（ai_usage_record；DB-008 §11）。
 *
 * <p>⚠️ UNKNOWN 不等于零：{@code usageStatus} 为 UNKNOWN 时 {@code quantity} 为 null
 * 且 {@code usageStatus} 账本状态为 CORRECTION_REQUIRED（CONTRACT-009 §4.4 / §11）。
 *
 * @param id              账本行 ID
 * @param tenantId        租户
 * @param usageCode       账本编码（租户内唯一）
 * @param sourceSystem    来源系统
 * @param sourceEventId   来源事件 ID
 * @param sourceUsageId   来源 Usage ID
 * @param runId           关联 Run（可空）
 * @param taskId          关联 Task（可空）
 * @param callId          逻辑调用标识（与 attemptNo 构成业务幂等键）
 * @param attemptNo       调用尝试序号（≥1）
 * @param usageType       计量类型（metricType）
 * @param quantity        计量数量（UNKNOWN 时为 null，不得填 0）
 * @param unit            计量单位
 * @param usageStatus     账本状态（VALIDATED / CORRECTION_REQUIRED 等）
 * @param occurredAt      实际发生时间
 * @param rawUsageHash    原始事实 SHA-256
 * @param metadataJson    非敏感补充信息（JSON）
 */
public record UsageLedgerEntry(
        long id,
        long tenantId,
        String usageCode,
        String sourceSystem,
        String sourceEventId,
        String sourceUsageId,
        Long runId,
        Long taskId,
        String callId,
        Integer attemptNo,
        String usageType,
        BigDecimal quantity,
        String unit,
        String usageStatus,
        Instant occurredAt,
        String rawUsageHash,
        String metadataJson) {
}