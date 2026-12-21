package com.example.platform.integration.application.event;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.application.runtime.RuntimeEventResult;
import com.example.platform.task.application.runtime.RuntimeEventService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * MQ 运行期事件消息处理器（消费入口的纯逻辑部分；与具体 MQ 客户端解耦）。
 *
 * <p>契约（CONTRACT-001 §MQ Topic 基线；contracts/events/envelope/event-envelope.schema.json）：
 * <ul>
 *   <li>topic {@code engine.platform.events}（Python → Java 事实）；</li>
 *   <li>信封必填：schemaVersion / eventId / producer / type / tenantId / aggregateVersion /
 *       occurredAt / payloadHash；payload 内联；</li>
 *   <li>eventId 是幂等键（platform_inbox.message_id）：重复投递由 RuntimeEventService 去重；</li>
 *   <li>不同内容复用同一 eventId → 409 COMMON_IDEMPOTENCY_CONFLICT（不重试，避免毒消息死循环）；</li>
 *   <li>结构非法/未知类型 → 由 RuntimeEventService 保存并标 DEAD（不静默丢弃）；</li>
 *   <li>可恢复错误（数据库不可用等）→ 重试（RECONSUME_LATER）。</li>
 * </ul>
 *
 * <p>⚠️ 消息体是**数据**，不是授权指令：tenantId 取自信封但仅用于租户隔离与绑定校验，
 * 不得据此绕过服务身份/Delegation 校验（本处理器处理的是受信任 producer 的事实事件）。
 */
public class RuntimeEventMqHandler {

    private static final Logger log = LoggerFactory.getLogger(RuntimeEventMqHandler.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern TENANT_ID = Pattern.compile("^[1-9][0-9]*$");
    private static final Pattern EVENT_TYPE = Pattern.compile("^[A-Z][A-Za-z0-9]*$");
    private static final Pattern HEX64 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern SCHEMA_VERSION = Pattern.compile("^\\d+\\.\\d+$");

    private final RuntimeEventService runtimeEventService;

    public RuntimeEventMqHandler(RuntimeEventService runtimeEventService) {
        this.runtimeEventService = Objects.requireNonNull(runtimeEventService, "runtimeEventService");
    }

    /** 消息处理结果：ACK = 消费成功（不重投）；RETRY = 可恢复失败（重投）。 */
    public enum ConsumeResult { ACK, RETRY }

    /**
     * 处理一条 MQ 消息体（JSON 信封）。
     *
     * @param messageBody 消息体文本
     * @return ACK / RETRY
     */
    public ConsumeResult handle(String messageBody) {
        JsonNode root;
        try {
            root = JSON.readTree(messageBody);
        } catch (Exception ex) {
            log.warn("MQ runtime event body is not JSON; ack (poison message)");
            return ConsumeResult.ACK;
        }
        if (root == null || !root.isObject()) {
            log.warn("MQ runtime event body is not a JSON object; ack");
            return ConsumeResult.ACK;
        }
        String validationError = validate(root);
        if (validationError != null) {
            log.warn("MQ runtime event envelope invalid: {}", validationError);
            return ConsumeResult.ACK;
        }
        String eventId = root.get("eventId").asText();
        String schemaVersion = root.get("schemaVersion").asText();
        String producer = root.get("producer").asText();
        String type = root.get("type").asText();
        long tenantId = Long.parseLong(root.get("tenantId").asText());
        String payloadJson = root.get("payload").toString();
        try {
            RuntimeEventResult result = runtimeEventService.register(
                    tenantId, eventId, schemaVersion, payloadJson, producer, type);
            log.debug("MQ runtime event consumed eventId={} type={} created={} outcome={}",
                    eventId, type, result.created(), result.outcomeName());
            return ConsumeResult.ACK;
        } catch (PlatformException ex) {
            if (isRetryable(ex)) {
                log.warn("MQ runtime event retry eventId={} code={}", eventId, ex.code());
                return ConsumeResult.RETRY;
            }
            // 幂等冲突/结构错误/绑定不一致：重投也不会成功 → ACK 防止毒消息无限重投
            log.warn("MQ runtime event rejected (non-retryable) eventId={} code={}", eventId, ex.code());
            return ConsumeResult.ACK;
        } catch (RuntimeException ex) {
            // 数据库不可用等基础设施异常：可恢复 → 重投
            log.warn("MQ runtime event failed; will retry eventId={} reason={}",
                    eventId, ex.getClass().getSimpleName());
            return ConsumeResult.RETRY;
        }
    }

    /** 校验信封必填字段（event-envelope.schema.json）。返回错误描述；合法返回 null。 */
    static String validate(JsonNode root) {
        String schemaVersion = text(root, "schemaVersion");
        if (schemaVersion == null || !SCHEMA_VERSION.matcher(schemaVersion).matches()) {
            return "schemaVersion";
        }
        String eventId = text(root, "eventId");
        if (eventId == null) {
            return "eventId";
        }
        try {
            UUID.fromString(eventId);
        } catch (RuntimeException ex) {
            return "eventId not uuid";
        }
        if (text(root, "producer") == null) {
            return "producer";
        }
        String type = text(root, "type");
        if (type == null || !EVENT_TYPE.matcher(type).matches()) {
            return "type";
        }
        String tenantId = text(root, "tenantId");
        if (tenantId == null || !TENANT_ID.matcher(tenantId).matches()
                || tenantId.length() > 19) {
            return "tenantId";
        }
        JsonNode aggregateVersion = root.get("aggregateVersion");
        if (aggregateVersion == null || !aggregateVersion.isIntegralNumber()
                || aggregateVersion.asLong() < 0) {
            return "aggregateVersion";
        }
        if (text(root, "occurredAt") == null) {
            return "occurredAt";
        }
        String payloadHash = text(root, "payloadHash");
        if (payloadHash == null || !HEX64.matcher(payloadHash).matches()) {
            return "payloadHash";
        }
        JsonNode payload = root.get("payload");
        if (payload == null || !payload.isObject()) {
            return "payload";
        }
        return null;
    }

    private static boolean isRetryable(PlatformException ex) {
        return ErrorCode.UPSTREAM_UNAVAILABLE.equals(ex.code())
                || ErrorCode.UPSTREAM_TIMEOUT.equals(ex.code())
                || ex.httpStatus() >= 500;
    }

    private static String text(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        String value = node.asText().trim();
        return value.isEmpty() ? null : value;
    }
}