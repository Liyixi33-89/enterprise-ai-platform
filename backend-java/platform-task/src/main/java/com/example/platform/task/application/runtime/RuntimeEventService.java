package com.example.platform.task.application.runtime;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.runtime.RuntimeEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/**
 * 运行期事件登记用例（internal-v1.yaml {@code POST /internal/v1/runtime-events}）。
 *
 * <p>契约：请求 {eventId, schemaVersion, payload}；幂等登记（eventId 为幂等键）；
 * 响应 202 已接受。eventId 必须是 UUID（platform_inbox.message_id 类型）。
 *
 * <p>⚠️ 登记到 platform_inbox（RECEIVED），仅追加；payload_hash = SHA-256(canonical JSON)。
 * 审计/投影/usage 的消费属后续（M1.3），本接口只做「受控补报登记」。
 */
public class RuntimeEventService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RuntimeEventRepository repository;

    public RuntimeEventService(RuntimeEventRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * 幂等登记。
     *
     * @return true = 新登记；false = 幂等重复（已存在）
     */
    public boolean register(long tenantId, String eventId, String schemaVersion,
                            String payloadJson, String producer) {
        UUID messageId;
        try {
            messageId = UUID.fromString(eventId);
        } catch (RuntimeException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "eventId must be a UUID.");
        }
        if (schemaVersion == null || schemaVersion.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "schemaVersion is required.");
        }
        if (payloadJson == null || payloadJson.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "payload is required.");
        }
        String producerName = producer == null || producer.isBlank() ? "python-ai-engine" : producer;
        return repository.registerOnce(new RuntimeEventRepository.RuntimeEventInsertion(
                messageId, tenantId, "RUNTIME_EVENT", schemaVersion, producerName,
                payloadJson, sha256(canonicalize(payloadJson))));
    }

    /** 规范化 JSON（解析后重序列化，字段排序），并返回 64 位小写 hex SHA-256。 */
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