package com.example.platform.billing.application.usage;

import com.example.platform.billing.domain.usage.UsageLedgerEntry;
import com.example.platform.billing.domain.usage.UsageLedgerRepository;
import com.example.platform.billing.domain.usage.UsageNormalization;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Usage 入账用例（Java 唯一 Usage 账本；CONTRACT-009 §12；DB-008 §11；M1.3）。
 *
 * <p>幂等与去重（CONTRACT-009 §12.4）：
 * <ul>
 *   <li>eventId → platform_inbox.message_id（事件级，由调用方登记）；</li>
 *   <li>tenantId + callId + attemptNo → 账本业务幂等键（重复入账返回既存记录，不重复写入）；</li>
 *   <li>tenantId + sourceSystem + sourceUsageId → 来源事实级（冲突也视为重复）；</li>
 * </ul>
 *
 * <p>⚠️ UNKNOWN 不等于零：usageStatus=UNKNOWN 时 quantity=null、账本状态 CORRECTION_REQUIRED，
 * 不计算成本（CONTRACT-009 §4.4 / §11.2；DEC-API-003 §2.5）。
 */
public class UsageLedgerService {

    public static final String SOURCE_SYSTEM = "python-ai-engine";
    public static final String EVENT_TYPE = "UsageMeasured";

    private final UsageLedgerRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public UsageLedgerService(UsageLedgerRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * 入账（幂等）。
     *
     * <p>⚠️ 不开独立事务：由调用方（{@code RuntimeEventService#register}）承担事务边界，
     * 与 Inbox 登记/消费状态同事务提交（DB-011 §10.1）。
     *
     * @return true = 新入账；false = 重复（业务键命中）
     */
    public boolean record(long tenantId, UsageFact fact) {
        return recordEntry(tenantId, fact).isPresent();
    }

    /**
     * 入账并返回新入账的账本行（重复时为 empty）。
     * 供调用方在入账后立即触发计价（M1.3 遗留补齐：UsageMeasured → 账本 → 计价）。
     */
    public Optional<UsageLedgerEntry> recordEntry(long tenantId, UsageFact fact) {
        UsageFact normalized = normalize(tenantId, fact);
        // 1) 业务幂等键（tenant + callId + attemptNo）
        Optional<UsageLedgerEntry> byCall = repository.findByCallAttempt(
                tenantId, normalized.callId(), normalized.attemptNo());
        if (byCall.isPresent()) {
            return Optional.empty();
        }
        // 2) 来源事实幂等
        if (normalized.sourceUsageId() != null
                && repository.findBySourceUsage(tenantId, SOURCE_SYSTEM, normalized.sourceUsageId())
                        .isPresent()) {
            return Optional.empty();
        }
        long id = idGenerator.nextId();
        Instant occurredAt = normalized.occurredAt() == null ? clock.instant() : normalized.occurredAt();
        UsageLedgerEntry entry = new UsageLedgerEntry(
                id, tenantId, normalized.usageCode(), SOURCE_SYSTEM, normalized.sourceEventId(),
                normalized.sourceUsageId(), normalized.runId(), normalized.taskId(),
                normalized.callId(), normalized.attemptNo(), normalized.metricType(),
                normalized.quantity(), normalized.unit(),
                UsageNormalization.ledgerStatusFor(normalized.usageStatus()),
                occurredAt, sha256(normalized.rawPayloadJson()), normalized.metadataJson());
        return repository.insertOnce(entry) ? Optional.of(entry) : Optional.empty();
    }

    /** 校验并标准化。 */
    private UsageFact normalize(long tenantId, UsageFact fact) {
        if (fact == null) {
            throw invalid("usage fact is required.");
        }
        if (tenantId <= 0) {
            throw invalid("tenantId is required.");
        }
        String callId = requireText(fact.callId(), "callId", 128);
        int attemptNo = fact.attemptNo() == null ? 0 : fact.attemptNo();
        if (attemptNo < 1) {
            throw invalid("attemptNo must be >= 1.");
        }
        String usageSource = requireText(fact.usageSource(), "usageSource", 64);
        if (!UsageNormalization.USAGE_SOURCES.contains(usageSource)) {
            throw invalid("usageSource is not a registered value.");
        }
        String usageStatus = requireText(fact.usageStatus(), "usageStatus", 32);
        if (!UsageNormalization.USAGE_STATUSES.contains(usageStatus)) {
            throw invalid("usageStatus is not a registered value.");
        }
        String metricType = requireText(fact.metricType(), "metricType", 64);
        if (!UsageNormalization.METRIC_TYPES.contains(metricType)) {
            throw invalid("metricType is not a registered value.");
        }
        try {
            UsageNormalization.validateTokens(usageStatus, fact.inputTokens(), fact.outputTokens());
        } catch (IllegalArgumentException ex) {
            throw invalid(ex.getMessage());
        }
        if (fact.occurredAt() == null) {
            throw invalid("occurredAt is required.");
        }
        BigDecimal quantity = UsageNormalization.totalTokens(
                usageStatus, fact.inputTokens(), fact.outputTokens());
        String metadata = metadataJson(fact.inputTokens(), fact.outputTokens(),
                fact.cachedInputTokens(), fact.reasoningTokens(), fact.providerId(),
                fact.modelVersionId(), fact.providerRequestId(), usageSource);
        String sourceUsageId = fact.sourceUsageId() == null || fact.sourceUsageId().isBlank()
                ? "call:" + callId + ":attempt:" + attemptNo : fact.sourceUsageId().trim();
        return new UsageFact(fact.sourceEventId(), sourceUsageId, "usage-" + UUID.randomUUID(),
                fact.runId(), fact.taskId(), callId, attemptNo, metricType, quantity,
                "token", usageStatus, fact.occurredAt(), metadata,
                fact.inputTokens(), fact.outputTokens(), fact.cachedInputTokens(),
                fact.reasoningTokens(), fact.providerId(), fact.modelVersionId(),
                fact.providerRequestId(), usageSource, fact.rawPayloadJson());
    }

    private static String metadataJson(Integer inputTokens, Integer outputTokens,
                                       Integer cachedInputTokens, Integer reasoningTokens,
                                       String providerId, String modelVersionId,
                                       String providerRequestId, String usageSource) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"usageSource\":\"").append(escape(usageSource)).append('"');
        sb.append(",\"inputTokens\":").append(inputTokens);
        sb.append(",\"outputTokens\":").append(outputTokens);
        sb.append(",\"cachedInputTokens\":").append(cachedInputTokens);
        sb.append(",\"reasoningTokens\":").append(reasoningTokens);
        sb.append(",\"providerId\":").append(quote(providerId));
        sb.append(",\"modelVersionId\":").append(quote(modelVersionId));
        sb.append(",\"providerRequestId\":").append(quote(providerRequestId));
        sb.append('}');
        return sb.toString();
    }

    private static String quote(String s) {
        return s == null ? "null" : "\"" + escape(s) + "\"";
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String requireText(String value, String field, int maxLen) {
        if (value == null || value.isBlank()) {
            throw invalid(field + " is required.");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLen) {
            throw invalid(field + " exceeds " + maxLen + " chars.");
        }
        return trimmed;
    }

    private static PlatformException invalid(String message) {
        return new PlatformException(ErrorCode.COMMON_SCHEMA_INVALID, 422, message);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /** 入账原始事实（来自 usage-measured.schema.json payload.usage）。 */
    public record UsageFact(
            String sourceEventId,
            String sourceUsageId,
            String usageCode,
            Long runId,
            Long taskId,
            String callId,
            Integer attemptNo,
            String metricType,
            BigDecimal quantity,
            String unit,
            String usageStatus,
            Instant occurredAt,
            String metadataJson,
            Integer inputTokens,
            Integer outputTokens,
            Integer cachedInputTokens,
            Integer reasoningTokens,
            String providerId,
            String modelVersionId,
            String providerRequestId,
            String usageSource,
            String rawPayloadJson) {
    }
}