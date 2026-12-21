package com.example.platform.task.application.runtime;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.inbox.InboxPort;
import com.example.platform.common.inbox.InboxPort.InboxInsertion;
import com.example.platform.common.inbox.InboxPort.InboxRecord;
import com.example.platform.common.inbox.InboxPort.PendingInbox;
import com.example.platform.task.domain.runtime.ProcessOutcome;
import com.example.platform.task.domain.runtime.RuntimeEventEnvelope;
import com.example.platform.task.domain.runtime.RuntimeEventProcessor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 运行期事件登记与消费用例（internal-v1.yaml {@code POST /internal/v1/runtime-events}；M1.3）。
 *
 * <p>契约与设计：
 * <ul>
 *   <li>请求 {eventId, schemaVersion, payload, eventType?}；eventId 为幂等键（platform_inbox.message_id）；</li>
 *   <li><b>不同内容复用同一 eventId</b> → 409 COMMON_IDEMPOTENCY_CONFLICT（ARCH-002 §8.3）；</li>
 *   <li>已 PROCESSED / IGNORED / DEAD → 幂等跳过（不再处理）；</li>
 *   <li>RECEIVED / RETRY_WAIT / PROCESSING → 重新分发处理（重投可恢复）；</li>
 *   <li>未知事件类型 → 保存并标 DEAD（DB-011 §14.3：不静默丢弃）。</li>
 * </ul>
 *
 * <p>⚠️ 本类不直接操作 {@code platform_inbox}：经 common 端口 {@link InboxPort} 访问，
 * 物理表由基础设施组件 {@code platform-inbox} 唯一维护（ARCH-002 §7.2 / ARCH-005 §3.1）。
 *
 * <p>消费者按事件类型分发到 {@link RuntimeEventProcessor}（task 自身处理 RunStatusChanged；
 * integration 适配 UsageMeasured 到 billing 账本）。登记、业务变更与消费状态在同一本地事务提交
 * （DB-011 §10.1）——事务边界只在本方法；处理器不得自开事务后抛异常再被本方法捕获
 * （否则提交时 UnexpectedRollbackException）。
 */
public class RuntimeEventService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };

    /** 已完结的 Inbox 状态：重投直接幂等跳过。 */
    private static final Set<String> FINAL_STATUSES = Set.of("PROCESSED", "IGNORED", "DEAD");

    private final InboxPort inbox;
    private final List<RuntimeEventProcessor> processors;
    private final Clock clock;

    public RuntimeEventService(InboxPort inbox,
                               List<RuntimeEventProcessor> processors,
                               Clock clock) {
        this.inbox = Objects.requireNonNull(inbox, "inbox");
        this.processors = processors == null ? List.of() : List.copyOf(processors);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * 幂等登记并分发处理。
     *
     * @param tenantId      租户（来自已认证服务身份）
     * @param eventId       事件 ID（UUID）
     * @param schemaVersion 事件 Schema 版本
     * @param payloadJson   payload JSON
     * @param producer      生产方
     * @param eventTypeHint 可选事件类型（请求体显式给出时优先；否则取 payload 的 eventType/type）
     */
    @Transactional
    public RuntimeEventResult register(long tenantId, String eventId, String schemaVersion,
                                       String payloadJson, String producer, String eventTypeHint) {
        UUID messageId = parseUuid(eventId);
        if (schemaVersion == null || schemaVersion.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "schemaVersion is required.");
        }
        if (payloadJson == null || payloadJson.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "payload is required.");
        }
        Map<String, Object> payload = parsePayload(payloadJson);
        String eventType = resolveEventType(eventTypeHint, payload);
        String producerName = producer == null || producer.isBlank() ? "python-ai-engine" : producer;
        String payloadHash = sha256(canonicalize(payloadJson));

        Optional<InboxRecord> existing = inbox.findByMessageId(tenantId, messageId);
        boolean created;
        if (existing.isPresent()) {
            if (!existing.get().payloadHash().equals(payloadHash)) {
                // 不同内容复用同一事件 ID：必须拒绝（ARCH-002 §8.3）
                throw new PlatformException(ErrorCode.COMMON_IDEMPOTENCY_CONFLICT, 409,
                        "eventId already exists with different payload.");
            }
            if (FINAL_STATUSES.contains(existing.get().status())) {
                return new RuntimeEventResult(eventId, false,
                        outcomeOfStatus(existing.get().status()));
            }
            created = false;
        } else {
            created = inbox.registerOnce(new InboxInsertion(
                    messageId, tenantId, eventType == null ? "RUNTIME_EVENT" : eventType,
                    schemaVersion, producerName, payloadJson, payloadHash));
            if (!created) {
                // 并发登记：重新读取，按既有记录处理（同内容则走下方分发）
                InboxRecord concurrent = inbox.findByMessageId(tenantId, messageId)
                        .orElseThrow(() -> new IllegalStateException("inbox registration raced"));
                if (!concurrent.payloadHash().equals(payloadHash)) {
                    throw new PlatformException(ErrorCode.COMMON_IDEMPOTENCY_CONFLICT, 409,
                            "eventId already exists with different payload.");
                }
                if (FINAL_STATUSES.contains(concurrent.status())) {
                    return new RuntimeEventResult(eventId, false, outcomeOfStatus(concurrent.status()));
                }
            }
        }

        ProcessOutcome outcome = dispatch(tenantId, messageId, eventType, schemaVersion,
                producerName, payload);
        inbox.updateStatus(tenantId, messageId, outcome.inboxStatus(),
                outcome == ProcessOutcome.DEAD ? "UNSUPPORTED_EVENT" : null,
                outcome == ProcessOutcome.DEAD ? "No processor or invalid event: " + eventType : null);
        return new RuntimeEventResult(eventId, created, outcome);
    }

    /**
     * 重试待处理/待重试的 Inbox 记录（RECEIVED / RETRY_WAIT）。
     *
     * <p>供 MQ 消费入口与定时重试调度调用：缺口 RETRY_WAIT 的事件在补报或对账后
     * 重新分发；成功后状态推进为 PROCESSED/IGNORED。
     *
     * @return 本次处理成功的条数
     */
    @Transactional
    public int retryPending(int limit) {
        int bounded = Math.max(1, Math.min(limit, 200));
        int processed = 0;
        for (PendingInbox row : inbox.listPending(bounded)) {
            Map<String, Object> payload;
            try {
                payload = parsePayload(row.payloadJson());
            } catch (PlatformException ex) {
                inbox.updateStatus(row.tenantId(), row.messageId(), ProcessOutcome.DEAD.inboxStatus(),
                        "UNSUPPORTED_EVENT", "Invalid payload on retry");
                continue;
            }
            String eventType = resolveEventType(null, payload);
            if (eventType == null || eventType.isBlank()) {
                eventType = row.messageType();
            }
            ProcessOutcome outcome = dispatch(row.tenantId(), row.messageId(), eventType,
                    row.schemaVersion(), row.producer(), payload);
            inbox.updateStatus(row.tenantId(), row.messageId(), outcome.inboxStatus(),
                    outcome == ProcessOutcome.DEAD ? "UNSUPPORTED_EVENT" : null,
                    outcome == ProcessOutcome.DEAD ? "No processor or invalid event: " + eventType : null);
            if (outcome == ProcessOutcome.PROCESSED || outcome == ProcessOutcome.IGNORED) {
                processed++;
            }
        }
        return processed;
    }

    /** 分发到已注册处理器；未知类型保存为 DEAD（不静默丢弃）。 */
    private ProcessOutcome dispatch(long tenantId, UUID messageId, String eventType,
                                    String schemaVersion, String producer,
                                    Map<String, Object> payload) {
        if (eventType == null || eventType.isBlank()) {
            return ProcessOutcome.DEAD;
        }
        RuntimeEventProcessor processor = processors.stream()
                .filter(p -> p.supports(eventType))
                .findFirst()
                .orElse(null);
        if (processor == null) {
            return ProcessOutcome.DEAD;
        }
        try {
            RuntimeEventEnvelope envelope = new RuntimeEventEnvelope(
                    messageId, tenantId, eventType, schemaVersion, producer, payload, clock.instant());
            ProcessOutcome outcome = processor.process(envelope);
            return outcome == null ? ProcessOutcome.PROCESSED : outcome;
        } catch (PlatformException ex) {
            if (isSchemaError(ex)) {
                // 事件结构非法：已保存并标记 DEAD（DB-011 §14.3/§10.2）
                return ProcessOutcome.DEAD;
            }
            throw ex;
        }
    }

    private static boolean isSchemaError(PlatformException ex) {
        return ErrorCode.COMMON_SCHEMA_INVALID.equals(ex.code())
                || ErrorCode.COMMON_INVALID_ARGUMENT.equals(ex.code());
    }

    private static ProcessOutcome outcomeOfStatus(String status) {
        return switch (status) {
            case "PROCESSED" -> ProcessOutcome.PROCESSED;
            case "IGNORED" -> ProcessOutcome.IGNORED;
            case "DEAD" -> ProcessOutcome.DEAD;
            default -> ProcessOutcome.RETRY_WAIT;
        };
    }

    private static UUID parseUuid(String eventId) {
        try {
            return UUID.fromString(eventId);
        } catch (RuntimeException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "eventId must be a UUID.");
        }
    }

    private static Map<String, Object> parsePayload(String payloadJson) {
        try {
            Map<String, Object> parsed = JSON.readValue(payloadJson, MAP_TYPE);
            return parsed == null ? Map.of() : parsed;
        } catch (JsonProcessingException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "payload is not a JSON object.");
        }
    }

    private static String resolveEventType(String hint, Map<String, Object> payload) {
        if (hint != null && !hint.isBlank()) {
            return hint.trim();
        }
        for (String key : new String[]{"eventType", "type", "messageType"}) {
            Object v = payload.get(key);
            if (v != null && !String.valueOf(v).isBlank()) {
                return String.valueOf(v).trim();
            }
        }
        return null;
    }

    /** 规范化 JSON（解析后重序列化）字符串。 */
    private static String canonicalize(String payloadJson) {
        try {
            Object tree = JSON.readValue(payloadJson, Object.class);
            return JSON.writeValueAsString(tree);
        } catch (JsonProcessingException ex) {
            return payloadJson;
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}