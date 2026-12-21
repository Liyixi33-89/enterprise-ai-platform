package com.example.platform.integration.infrastructure.http;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.service.ServiceAssertionSigner;
import com.example.platform.task.domain.projection.ReconciliationFactSource;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Python 对账事实查询适配器（infrastructure；GET /internal/v1/reconciliation）。
 *
 * <p>依据：CONTRACT-008 §18.2/§18.5（对账必须服务身份、不绕过租户隔离）；
 * API契约 §3（GET /internal/v1/reconciliation，有界 cursor/runId）。
 *
 * <p>⚠️ 只读、受控：Java 不直连 Python 数据库；调用失败时抛出 PlatformException
 * （UPSTREAM_UNAVAILABLE / UPSTREAM_TIMEOUT），由调用方保留 reconciliationRequired。
 * 服务身份断言由 {@link ServiceAssertionSigner} 签发（java-platform 身份）。
 */
public class ReconciliationApiClient implements ReconciliationFactSource {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SERVICE_ASSERTION_HEADER = "X-Service-Assertion";

    private final String baseUrl;
    private final ServiceAssertionSigner assertionSigner;
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    public ReconciliationApiClient(String baseUrl, ServiceAssertionSigner assertionSigner) {
        this(baseUrl, assertionSigner, Duration.ofSeconds(5));
    }

    public ReconciliationApiClient(String baseUrl, ServiceAssertionSigner assertionSigner,
                                   Duration requestTimeout) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.assertionSigner = Objects.requireNonNull(assertionSigner, "assertionSigner");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    @Override
    public ReconciliationFacts fetch(long tenantId, long runId, Long afterEventSeq, int limit) {
        String assertion = assertionSigner.sign(tenantId, 120);
        StringBuilder url = new StringBuilder(baseUrl)
                .append("/internal/v1/reconciliation?runId=").append(runId)
                .append("&limit=").append(Math.max(1, Math.min(limit, 200)));
        if (afterEventSeq != null) {
            url.append("&cursor=").append(afterEventSeq);
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url.toString()))
                    .timeout(requestTimeout)
                    .header("Accept", "application/json")
                    .header(SERVICE_ASSERTION_HEADER, assertion)
                    .GET()
                    .build();
        } catch (RuntimeException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Reconciliation endpoint configuration is invalid.");
        }
        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (java.net.http.HttpTimeoutException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_TIMEOUT, 504,
                    "Reconciliation query timed out.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Reconciliation query interrupted.");
        } catch (java.io.IOException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Reconciliation query failed.");
        }
        if (response.statusCode() != 200) {
            throw new PlatformException(
                    response.statusCode() == 403 ? ErrorCode.SERVICE_IDENTITY_REJECTED
                            : ErrorCode.UPSTREAM_UNAVAILABLE,
                    response.statusCode() == 403 ? 403 : 503,
                    "Reconciliation query rejected (status " + response.statusCode() + ").");
        }
        return parse(response.body());
    }

    private static ReconciliationFacts parse(String body) {
        try {
            JsonNode root = JSON.readTree(body);
            JsonNode execNode = root.get("execution");
            ExecutionFact execution = null;
            if (execNode != null && !execNode.isNull()) {
                execution = new ExecutionFact(
                        execNode.path("executionId").asLong(),
                        execNode.path("platformRunId").asLong(),
                        execNode.hasNonNull("platformTaskId")
                                ? execNode.get("platformTaskId").asLong() : null,
                        execNode.path("status").asText(null),
                        execNode.path("lastEventSequence").asLong(0),
                        execNode.path("manifestHash").asText(null),
                        execNode.hasNonNull("errorCode") ? execNode.get("errorCode").asText() : null,
                        execNode.hasNonNull("startedAt") ? execNode.get("startedAt").asText() : null,
                        execNode.hasNonNull("finishedAt") ? execNode.get("finishedAt").asText() : null);
            }
            List<EventFact> events = new ArrayList<>();
            JsonNode eventsNode = root.get("events");
            if (eventsNode != null && eventsNode.isArray()) {
                for (JsonNode e : eventsNode) {
                    events.add(new EventFact(
                            e.path("eventId").asText(null),
                            e.path("executionId").asLong(),
                            e.path("eventSeq").asLong(),
                            e.path("eventType").asText(null),
                            e.path("schemaVersion").asText(null),
                            e.hasNonNull("payload") ? e.get("payload").toString() : "{}",
                            parseInstant(e.hasNonNull("occurredAt")
                                    ? e.get("occurredAt").asText() : null)));
                }
            }
            String nextCursor = root.hasNonNull("nextCursor") ? root.get("nextCursor").asText() : null;
            return new ReconciliationFacts(execution, events, nextCursor);
        } catch (java.io.IOException | RuntimeException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Reconciliation response is not valid JSON.");
        }
    }

    private static Instant parseInstant(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(text);
        } catch (RuntimeException ex) {
            try {
                return OffsetDateTime.parse(text).toInstant();
            } catch (RuntimeException ignored) {
                return null;
            }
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

    /** URL 编码工具（保留给未来 query 参数扩展）。 */
    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}