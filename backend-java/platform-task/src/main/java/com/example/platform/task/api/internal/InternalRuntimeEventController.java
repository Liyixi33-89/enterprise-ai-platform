package com.example.platform.task.api.internal;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.application.service.ServiceIdentityContext;
import com.example.platform.task.application.runtime.RuntimeEventResult;
import com.example.platform.task.application.runtime.RuntimeEventService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Java 内部 API：登记运行期事件（internal-v1.yaml {@code POST /internal/v1/runtime-events}）。
 *
 * <p>契约：请求 {eventId, schemaVersion, payload}（可选 eventType）；幂等登记并分发
 * （RunStatusChanged → 状态投影；UsageMeasured → Usage 账本）；响应 202 已接受
 * （MQ 不可用时可作为受控补报）。租户取自已验证的服务身份。
 */
@RestController
@RequestMapping("/internal/v1/runtime-events")
public class InternalRuntimeEventController {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RuntimeEventService service;

    public InternalRuntimeEventController(RuntimeEventService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<Ack> report(@Valid @RequestBody RuntimeEventBody request) {
        long tenantId = ServiceIdentityContext.require().tenantId();
        String payloadJson;
        try {
            payloadJson = JSON.writeValueAsString(request.payload());
        } catch (JsonProcessingException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "payload is not valid JSON.");
        }
        RuntimeEventResult result = service.register(tenantId, request.eventId(),
                request.schemaVersion(), payloadJson, request.producer(), request.eventType());
        return ResponseEntity.accepted().body(new Ack(request.eventId(), result.created(),
                result.outcomeName()));
    }

    /** 事件上报请求体（与 internal-v1.yaml 对齐）。 */
    public record RuntimeEventBody(
            @NotBlank String eventId,
            @NotBlank String schemaVersion,
            Map<String, Object> payload,
            String producer,
            String eventType) {
    }

    /** 202 回执：created=是否新登记；outcome=处理结果（PROCESSED/IGNORED/RETRY_WAIT/DEAD）。 */
    public record Ack(String eventId, boolean created, String outcome) {
    }
}