package com.example.platform.integration.infrastructure.http;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.service.ServiceAssertionSigner;
import com.example.platform.task.domain.projection.ExecutionEventSource;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 执行持久事件查询适配器（infrastructure；GET /internal/v1/executions/{runId}/events）。
 *
 * <p>依据：CONTRACT-008 §16；API契约 §2「Java 代理不改 eventId/type/payload 语义」。
 * 调用 Python 内部 API（服务身份断言 java-platform；租户来自断言）。
 *
 * <p>⚠️ 状态码映射（上游失败 fail-closed 不伪造事件）：
 * <ul>
 *   <li>404 → 404 COMMON_RESOURCE_NOT_FOUND（执行不存在）；</li>
 *   <li>410 → 410 COMMON_RESOURCE_NOT_FOUND（过期游标超出保留窗口）；</li>
 *   <li>422 → 422 COMMON_INVALID_ARGUMENT（非法/未来游标）；</li>
 *   <li>403 → 403 SERVICE_IDENTITY_REJECTED；其余 → 503 UPSTREAM_UNAVAILABLE。</li>
 * </ul>
 */
public class ExecutionEventApiClient implements ExecutionEventSource {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SERVICE_ASSERTION_HEADER = "X-Service-Assertion";

    private final String baseUrl;
    private final ServiceAssertionSigner assertionSigner;
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    public ExecutionEventApiClient(String baseUrl, ServiceAssertionSigner assertionSigner) {
        this(baseUrl, assertionSigner, Duration.ofSeconds(5));
    }

    public ExecutionEventApiClient(String baseUrl, ServiceAssertionSigner assertionSigner,
                                   Duration requestTimeout) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.assertionSigner = Objects.requireNonNull(assertionSigner, "assertionSigner");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    @Override
    public EventBatch fetch(long tenantId, long runId, Long lastEventSeq, int limit) {
        String assertion = assertionSigner.sign(tenantId, 120);
        StringBuilder url = new StringBuilder(baseUrl)
                .append("/internal/v1/executions/").append(runId).append("/events")
                .append("?limit=").append(Math.max(1, Math.min(limit, 500)))
                .append("&replayOnly=true");
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url.toString()))
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header(SERVICE_ASSERTION_HEADER, assertion)
                .GET();
        if (lastEventSeq != null) {
            builder.header("Last-Event-ID", String.valueOf(lastEventSeq));
        }
        HttpResponse<String> response;
        try {
            response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (java.net.http.HttpTimeoutException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_TIMEOUT, 504, "Execution events query timed out.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Execution events query interrupted.");
        } catch (java.io.IOException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Execution events query failed.");
        }
        int status = response.statusCode();
        if (status != 200) {
            throw mapError(status);
        }
        return parse(response.body());
    }

    private static PlatformException mapError(int status) {
        return switch (status) {
            case 404 -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                    "Execution not found.");
            case 410 -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 410,
                    "Event cursor expired (retention window exceeded).");
            case 422 -> new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 422,
                    "Invalid Last-Event-ID cursor.");
            case 403 -> new PlatformException(ErrorCode.SERVICE_IDENTITY_REJECTED, 403,
                    "Service identity rejected.");
            default -> new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Execution events upstream error (status " + status + ").");
        };
    }

    private static EventBatch parse(String body) {
        try {
            if (body == null || body.isBlank()) {
                return EventBatch.empty();
            }
            JsonNode root = JSON.readTree(body);
            JsonNode eventsNode = root.get("events");
            List<ExecutionEvent> events = new ArrayList<>();
            if (eventsNode != null && eventsNode.isArray()) {
                for (JsonNode e : eventsNode) {
                    events.add(new ExecutionEvent(
                            e.path("eventSeq").asLong(),
                            e.path("eventSeq").asLong(),
                            e.path("eventType").asText(null),
                            e.path("schemaVersion").asText("1.0"),
                            e.has("payload") ? e.get("payload").toString() : "{}",
                            e.hasNonNull("occurredAt") ? e.get("occurredAt").asText() : null));
                }
            }
            long lastSeq = root.path("lastEventSequence").asLong(0);
            return new EventBatch(lastSeq, events, root.path("more").asBoolean(false));
        } catch (java.io.IOException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Execution events response is invalid.");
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

    /** 供 URL 编码使用（保留给查询参数扩展）。 */
    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}