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
import java.util.Map;

/**
 * Python 评测执行客户端（infrastructure；CONTRACT-014 §15.2；M7.1）。
 *
 * <p>端点：
 * <ul>
 *   <li>{@code POST /internal/v1/evaluations/run}（样本 → 指标计算 → evaluation_result 落库）</li>
 *   <li>{@code GET /internal/v1/evaluations/{jobId}/results}（结果查询）</li>
 * </ul>
 *
 * <p>错误码透传：403 → 上游（服务身份/权限）；422/409 → 透传错误码；其他 → UPSTREAM_UNAVAILABLE。
 */
public class EvaluationApiClient {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SERVICE_ASSERTION_HEADER = "X-Service-Assertion";

    private final String baseUrl;
    private final ServiceAssertionSigner assertionSigner;
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    public EvaluationApiClient(String baseUrl, ServiceAssertionSigner assertionSigner) {
        this(baseUrl, assertionSigner, Duration.ofSeconds(30));
    }

    public EvaluationApiClient(String baseUrl, ServiceAssertionSigner assertionSigner,
                               Duration requestTimeout) {
        this.baseUrl = normalize(baseUrl);
        this.assertionSigner = java.util.Objects.requireNonNull(assertionSigner, "assertionSigner");
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    }

    public Map<String, Object> runEvaluation(long tenantId, Map<String, Object> request) {
        return post(tenantId, "/internal/v1/evaluations/run", request);
    }

    public Map<String, Object> getResults(long tenantId, String jobId) {
        return get(tenantId, "/internal/v1/evaluations/" + jobId + "/results");
    }

    // --------------------------------------------------------------- internals

    private Map<String, Object> post(long tenantId, String path, Object body) {
        String payload;
        try {
            payload = JSON.writeValueAsString(body);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Evaluation payload is invalid.");
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header(SERVICE_ASSERTION_HEADER, assertionSigner.sign(tenantId, 120))
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        return send(request);
    }

    private Map<String, Object> get(long tenantId, String path) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(requestTimeout)
                .header(SERVICE_ASSERTION_HEADER, assertionSigner.sign(tenantId, 120))
                .GET()
                .build();
        return send(request);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> send(HttpRequest request) {
        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (java.io.IOException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Python evaluation service is unavailable.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Python evaluation call was interrupted.");
        }
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            try {
                Map<String, Object> result = JSON.readValue(response.body(), Map.class);
                return result == null ? new LinkedHashMap<>() : result;
            } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
                throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                        "Python evaluation returned an invalid body.");
            }
        }
        throw mapError(status, response.body());
    }

    private static PlatformException mapError(int status, String body) {
        String code = null;
        String message = null;
        try {
            JsonNode root = JSON.readTree(body == null || body.isBlank() ? "{}" : body);
            JsonNode error = root == null ? null : root.get("error");
            if (error != null) {
                if (error.hasNonNull("code")) {
                    code = error.get("code").asText();
                }
                if (error.hasNonNull("message")) {
                    message = error.get("message").asText();
                }
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
            // 非法错误体按上游不可用处理
        }
        if (status == 403 || status == 401) {
            throw new PlatformException(
                    code == null ? ErrorCode.SERVICE_IDENTITY_REJECTED : code, status,
                    message == null ? "Python evaluation rejected the service identity." : message);
        }
        if (status == 422 || status == 409 || status == 404) {
            throw new PlatformException(code == null ? ErrorCode.COMMON_INVALID_ARGUMENT : code,
                    status, message == null ? "Python evaluation rejected the request." : message);
        }
        throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                "Python evaluation failed with status " + status + ".");
    }

    private static String normalize(String baseUrl) {
        String trimmed = baseUrl == null ? "" : baseUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}