package com.example.platform.integration.application.event;

import com.example.platform.billing.application.usage.UsageLedgerService;
import com.example.platform.billing.application.usage.UsageLedgerService.UsageFact;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.application.runtime.RunBindingQuery;
import com.example.platform.task.application.runtime.RunBindingQuery.RunBinding;
import com.example.platform.task.domain.runtime.ProcessOutcome;
import com.example.platform.task.domain.runtime.RuntimeEventEnvelope;
import com.example.platform.task.domain.runtime.RuntimeEventProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * UsageMeasured 事件 → Billing Usage 账本适配器（integration 模块，M1.3）。
 *
 * <p>职责：消费 Python 上报的 {@code UsageMeasured}（契约：contracts/events/messages/usage-measured.schema.json），
 * 校验 Run 绑定与 manifestHash 后写入 Java 唯一 Usage 账本（CONTRACT-009 §12）。
 *
 * <p>⚠️ 适配层不建立第二套字段定义：payload 直接按 usage-measured.schema.json 解析。
 * ⚠️ UNKNOWN 不等于零：usageStatus=UNKNOWN 时账本 quantity=null、状态 CORRECTION_REQUIRED。
 */
public class UsageMeasuredEventAdapter implements RuntimeEventProcessor {

    public static final String EVENT_TYPE = "UsageMeasured";

    private static final Logger log = LoggerFactory.getLogger(UsageMeasuredEventAdapter.class);

    private final UsageLedgerService usageLedgerService;
    private final RunBindingQuery runBindingQuery;
    private final com.example.platform.billing.application.usage.UsagePricingService pricingService;

    public UsageMeasuredEventAdapter(UsageLedgerService usageLedgerService,
                                     RunBindingQuery runBindingQuery) {
        this(usageLedgerService, runBindingQuery, null);
    }

    public UsageMeasuredEventAdapter(UsageLedgerService usageLedgerService,
                                     RunBindingQuery runBindingQuery,
                                     com.example.platform.billing.application.usage.UsagePricingService pricingService) {
        this.usageLedgerService = Objects.requireNonNull(usageLedgerService, "usageLedgerService");
        this.runBindingQuery = Objects.requireNonNull(runBindingQuery, "runBindingQuery");
        this.pricingService = pricingService;
    }

    @Override
    public boolean supports(String eventType) {
        return EVENT_TYPE.equals(eventType);
    }

    /** 在调用方事务内执行（RuntimeEventService.register 统一事务边界）。 */
    @Override
    public ProcessOutcome process(RuntimeEventEnvelope event) {
        Map<String, Object> payload = event.payload();
        if (payload == null) {
            throw schema("usage payload is required.");
        }
        String callId = requireText(payload.get("callId"), "callId");
        Object attemptNoRaw = payload.get("attemptNo");
        if (attemptNoRaw == null) {
            throw schema("attemptNo is required.");
        }
        int attemptNo;
        try {
            attemptNo = Integer.parseInt(String.valueOf(attemptNoRaw));
        } catch (NumberFormatException ex) {
            throw schema("attemptNo must be an integer.");
        }
        Map<String, Object> usage = asMap(payload.get("usage"));
        if (usage == null) {
            throw schema("usage object is required.");
        }
        Long runId = optionalLong(payload.get("runId"));
        Long taskId = optionalLong(payload.get("taskId"));
        String manifestHash = optionalText(payload.get("manifestHash"));

        if (runId != null) {
            RunBinding binding = runBindingQuery.find(event.tenantId(), runId)
                    .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                            "Run not found."));
            if (manifestHash != null && binding.manifestHash() != null
                    && !manifestHash.equals(binding.manifestHash())) {
                throw new PlatformException(ErrorCode.SEC_MANIFEST_HASH_MISMATCH, 403,
                        "Manifest hash does not match run binding.");
            }
            if (taskId != null && binding.taskId() != null && !taskId.equals(binding.taskId())) {
                throw new PlatformException(ErrorCode.SEC_RUN_BINDING_MISMATCH, 403,
                        "Usage taskId does not match run binding.");
            }
        }

        UsageFact fact = new UsageFact(
                event.messageId().toString(),
                optionalText(payload.get("usageId")),
                null,
                runId,
                taskId,
                callId,
                attemptNo,
                requireText(usage.get("metricType"), "metricType"),
                null,
                "token",
                requireText(usage.get("usageStatus"), "usageStatus"),
                parseInstant(requireText(usage.get("occurredAt"), "occurredAt")),
                null,
                optionalInt(usage.get("inputTokens")),
                optionalInt(usage.get("outputTokens")),
                optionalInt(usage.get("cachedInputTokens")),
                optionalInt(usage.get("reasoningTokens")),
                optionalText(usage.get("providerId")),
                optionalText(usage.get("modelVersionId")),
                optionalText(usage.get("providerRequestId")),
                requireText(usage.get("usageSource"), "usageSource"),
                event.payload().toString());
        java.util.Optional<com.example.platform.billing.domain.usage.UsageLedgerEntry> inserted =
                usageLedgerService.recordEntry(event.tenantId(), fact);
        if (inserted.isEmpty()) {
            log.debug("Usage duplicate ignored tenant={} callId={} attemptNo={}",
                    event.tenantId(), callId, attemptNo);
            return ProcessOutcome.IGNORED;
        }
        if (pricingService != null) {
            // 入账后立即计价（无价格/UNKNOWN 时返回 empty，不记零费用）
            pricingService.priceUsage(event.tenantId(), inserted.get().id());
        }
        return ProcessOutcome.PROCESSED;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
    }

    private static PlatformException schema(String message) {
        return new PlatformException(ErrorCode.COMMON_SCHEMA_INVALID, 422, message);
    }

    private static String requireText(Object value, String field) {
        String text = optionalText(value);
        if (text == null) {
            throw schema(field + " is required.");
        }
        return text;
    }

    private static String optionalText(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private static Long optionalLong(Object value) {
        String text = optionalText(value);
        if (text == null) {
            return null;
        }
        try {
            long parsed = Long.parseLong(text);
            if (parsed <= 0) {
                throw schema("id must be a positive integer.");
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw schema("id must be an integer.");
        }
    }

    private static Integer optionalInt(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(String.valueOf(value));
        } catch (NumberFormatException ex) {
            throw schema("token value must be an integer.");
        }
    }

    private static Instant parseInstant(String text) {
        try {
            return Instant.parse(text);
        } catch (RuntimeException ex) {
            throw schema("occurredAt must be ISO-8601 instant.");
        }
    }
}