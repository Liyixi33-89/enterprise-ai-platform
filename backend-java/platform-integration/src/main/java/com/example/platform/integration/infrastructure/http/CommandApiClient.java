package com.example.platform.integration.infrastructure.http;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.outbox.MessagePublisher;
import com.example.platform.common.service.ServiceAssertionSigner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;

/**
 * 命令消息的受控 HTTP 投递实现（{@link MessagePublisher}；调用 Python 内部 API）。
 *
 * <p>MQ 不可用时的受控投递路径（PRD-16 §9.4「MQ 不可用时有明确补报路径」；API契约 §3）：
 * 按信封 type 映射到 Python internal-v1 端点：
 * <ul>
 *   <li>{@code ExecuteRun} → {@code POST /internal/v1/executions}；</li>
 *   <li>{@code CancelRun} → {@code POST /internal/v1/executions/{runId}/cancel}；</li>
 *   <li>{@code ResumeRun} → {@code POST /internal/v1/executions/{runId}/resume}。</li>
 * </ul>
 *
 * <p>⚠️ 服务身份断言由 {@link ServiceAssertionSigner} 签发（java-platform 身份）；租户来自信封。
 * 投递至少一次：重复投递由 Python 侧 commandId 去重（Inbox）。
 */
public class CommandApiClient implements MessagePublisher {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SERVICE_ASSERTION_HEADER = "X-Service-Assertion";

    private final String baseUrl;
    private final ServiceAssertionSigner assertionSigner;
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    public CommandApiClient(String baseUrl, ServiceAssertionSigner assertionSigner) {
        this(baseUrl, assertionSigner, Duration.ofSeconds(5));
    }

    public CommandApiClient(String baseUrl, ServiceAssertionSigner assertionSigner,
                            Duration requestTimeout) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.assertionSigner = Objects.requireNonNull(assertionSigner, "assertionSigner");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public void publish(String topic, String partitionKey, String payloadJson) {
        // payloadJson 为信封 JSON（event-envelope.schema.json 字段 + payload 内联）
        Envelope envelope = parseEnvelope(payloadJson);
        String path = switch (envelope.type()) {
            case "ExecuteRun" -> "/internal/v1/executions";
            case "CancelRun" -> "/internal/v1/executions/" + envelope.runId() + "/cancel";
            case "ResumeRun" -> "/internal/v1/executions/" + envelope.runId() + "/resume";
            default -> throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Unsupported command type: " + envelope.type());
        };
        long tenantId = envelope.tenantId();
        String assertion = assertionSigner.sign(tenantId, 120);
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header(SERVICE_ASSERTION_HEADER, assertion)
                    .POST(HttpRequest.BodyPublishers.ofString(payloadJson))
                    .build();
        } catch (RuntimeException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Command endpoint configuration is invalid.");
        }
        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (java.net.http.HttpTimeoutException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_TIMEOUT, 504, "Command publish timed out.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Command publish interrupted.");
        } catch (java.io.IOException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503, "Command publish failed.");
        }
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            throw new PlatformException(
                    status == 403 ? ErrorCode.SERVICE_IDENTITY_REJECTED : ErrorCode.UPSTREAM_UNAVAILABLE,
                    status == 403 ? 403 : 503,
                    "Command rejected (status " + status + ").");
        }
    }

    private static Envelope parseEnvelope(String payloadJson) {
        try {
            JsonNode root = JSON.readTree(payloadJson);
            String type = root.path("type").asText(null);
            long tenantId = root.path("tenantId").asLong(-1);
            String runId = root.path("runId").asText(null);
            if (type == null || tenantId < 0 || runId == null) {
                throw new IllegalArgumentException("missing envelope fields");
            }
            return new Envelope(type, tenantId, runId);
        } catch (RuntimeException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Command envelope is invalid.");
        } catch (java.io.IOException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Command envelope is invalid.");
        }
    }

    private static String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("python engine baseUrl is required");
        }
        String trimmed = baseUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private record Envelope(String type, long tenantId, String runId) {
    }
}