package com.example.platform.integration.infrastructure.http;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.service.ServiceAssertionSigner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Python 检索客户端（infrastructure；CONTRACT-012；M4.2）。
 *
 * <p>端点：{@code POST /internal/v1/retrievals}、
 * {@code GET /internal/v1/retrievals/{runId}}、
 * {@code POST /internal/v1/retrievals/{runId}/verify}。
 *
 * <p>错误码透传：403 → SERVICE_IDENTITY_REJECTED 或 403 上游（如 EMPTY_AUTHORIZATION）；
 * 422/409 → 透传错误码；其他 → UPSTREAM_UNAVAILABLE。
 */
public class RetrievalApiClient {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SERVICE_ASSERTION_HEADER = "X-Service-Assertion";

    private final String baseUrl;
    private final ServiceAssertionSigner assertionSigner;
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    public RetrievalApiClient(String baseUrl, ServiceAssertionSigner assertionSigner) {
        this(baseUrl, assertionSigner, Duration.ofSeconds(15));
    }

    public RetrievalApiClient(String baseUrl, ServiceAssertionSigner assertionSigner,
                              Duration requestTimeout) {
        this.baseUrl = normalize(baseUrl);
        this.assertionSigner = java.util.Objects.requireNonNull(assertionSigner, "assertionSigner");
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    }

    public Map<String, Object> retrieve(long tenantId, Map<String, Object> request) {
        return post(tenantId, "/internal/v1/retrievals", request, Map.class);
    }

    public Map<String, Object> getRetrieval(long tenantId, String retrievalRunId) {
        return get(tenantId, "/internal/v1/retrievals/" + retrievalRunId, Map.class);
    }

    public Map<String, Object> verifyCitations(long tenantId, String retrievalRunId,
                                               List<Map<String, Object>> citations) {
        return post(tenantId, "/internal/v1/retrievals/" + retrievalRunId + "/verify",
                Map.of("citations", citations), Map.class);
    }

    private Map<String, Object> post(long tenantId, String path, Object body,
                                     Class<Map> responseType) {
        String payload;
        try {
            payload = JSON.writeValueAsString(body);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Retrieval payload is invalid.");
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header(SERVICE_ASSERTION_HEADER, assertionSigner.sign(tenantId, 120))
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        return send(request, responseType);
    }

    private Map<String, Object> get(long tenantId, String path, Class<Map> responseType) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(requestTimeout)
                .header(SERVICE_ASSERTION_HEADER, assertionSigner.sign(tenantId, 120))
                .GET()
                .build();
        return send(request, responseType);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> send(HttpRequest request, Class<Map> responseType) {
        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (java.net.http.HttpTimeoutException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_TIMEOUT, 504,
                    "Retrieval request timed out.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Retrieval request interrupted.");
        } catch (java.io.IOException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Retrieval request failed.");
        }
        int status = response.statusCode();
        if (status == 200) {
            try {
                JsonNode node = JSON.readTree(response.body());
                Object raw = JSON.convertValue(node, responseType);
                return (Map<String, Object>) raw;
            } catch (java.io.IOException ex) {
                throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                        "Retrieval response is invalid.");
            }
        }
        if (status == 403 || status == 409 || status == 422) {
            throw mapUpstreamError(status, response.body());
        }
        throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                "Retrieval upstream error (status " + status + ").");
    }

    private static PlatformException mapUpstreamError(int status, String body) {
        String code = switch (status) {
            case 403 -> ErrorCode.SERVICE_IDENTITY_REJECTED;
            case 409 -> ErrorCode.COMMON_STATE_CONFLICT;
            default -> ErrorCode.COMMON_SCHEMA_INVALID;
        };
        String message = "Retrieval upstream error.";
        try {
            JsonNode error = JSON.readTree(body).get("error");
            if (error != null && error.isObject()) {
                if (error.hasNonNull("code")) {
                    code = error.get("code").asText();
                }
                if (error.hasNonNull("message")) {
                    message = error.get("message").asText();
                }
            }
        } catch (java.io.IOException ignored) {
            // 保持默认
        }
        return new PlatformException(code, status, message);
    }

    private static String normalize(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("python engine baseUrl is required");
        }
        String trimmed = baseUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}