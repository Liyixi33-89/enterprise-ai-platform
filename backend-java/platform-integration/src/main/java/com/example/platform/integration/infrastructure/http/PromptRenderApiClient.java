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
 * Python Prompt 渲染客户端（infrastructure；{@code POST /internal/v1/prompt-versions/{id}/render}）。
 *
 * <p>依据：DB-004 §12（Python 负责渲染，Java 负责管理与权限）；M3.2。
 * 401/403 → SERVICE_IDENTITY_REJECTED；422 透传错误码（变量缺失/类型错/超预算）；
 * 服务身份断言由 ServiceAssertionSigner 签发。
 */
public class PromptRenderApiClient {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SERVICE_ASSERTION_HEADER = "X-Service-Assertion";

    private final String baseUrl;
    private final ServiceAssertionSigner assertionSigner;
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    public PromptRenderApiClient(String baseUrl, ServiceAssertionSigner assertionSigner) {
        this(baseUrl, assertionSigner, Duration.ofSeconds(10));
    }

    public PromptRenderApiClient(String baseUrl, ServiceAssertionSigner assertionSigner,
                                 Duration requestTimeout) {
        this.baseUrl = normalize(baseUrl);
        this.assertionSigner = java.util.Objects.requireNonNull(assertionSigner, "assertionSigner");
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    }

    /** 渲染结果（messages + renderedHash + tokenEstimate + truncation）。 */
    public record RenderOutcome(String messagesJson, String renderedHash, int tokenEstimate,
                                boolean truncated) {
    }

    /**
     * 调用 Python 渲染指定版本内容。
     *
     * @throws PlatformException 422（变量/模板/预算错误，透传上游错误码）或 503/504（上游不可用）
     */
    public RenderOutcome render(long tenantId, long versionId, String templateFormat,
                                String templateJson, String variablesJson,
                                Map<String, Object> values, Integer tokenBudget) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("templateFormat", templateFormat);
        body.put("template", templateJson);
        body.put("variables", variablesJson);
        body.put("values", values == null ? Map.of() : values);
        if (tokenBudget != null) {
            body.put("tokenBudget", tokenBudget);
        }
        String payload;
        try {
            payload = JSON.writeValueAsString(body);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Prompt render payload is invalid.");
        }
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(baseUrl + "/internal/v1/prompt-versions/" + versionId + "/render"))
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header(SERVICE_ASSERTION_HEADER, assertionSigner.sign(tenantId, 120))
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (java.net.http.HttpTimeoutException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_TIMEOUT, 504, "Prompt render timed out.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Prompt render interrupted.");
        } catch (java.io.IOException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Prompt render failed.");
        }
        if (response.statusCode() == 403) {
            throw new PlatformException(ErrorCode.SERVICE_IDENTITY_REJECTED, 403,
                    "Service identity rejected.");
        }
        if (response.statusCode() == 422) {
            throw mapUnprocessable(response.body());
        }
        if (response.statusCode() != 200) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Prompt render upstream error (status " + response.statusCode() + ").");
        }
        return parse(response.body());
    }

    private static PlatformException mapUnprocessable(String body) {
        String code = ErrorCode.COMMON_SCHEMA_INVALID;
        String message = "Prompt render validation failed.";
        try {
            JsonNode root = JSON.readTree(body);
            JsonNode error = root.get("error");
            if (error != null && error.isObject()) {
                if (error.hasNonNull("code")) {
                    code = error.get("code").asText();
                }
                if (error.hasNonNull("message")) {
                    message = error.get("message").asText();
                }
            }
        } catch (java.io.IOException ignored) {
            // 保持默认错误
        }
        return new PlatformException(code, 422, message);
    }

    private static RenderOutcome parse(String body) {
        try {
            JsonNode root = JSON.readTree(body);
            JsonNode messages = root.get("messages");
            JsonNode truncation = root.get("truncation");
            return new RenderOutcome(
                    messages == null ? "[]" : messages.toString(),
                    root.path("renderedHash").asText(""),
                    root.path("tokenEstimate").asInt(0),
                    truncation != null && truncation.path("applied").asBoolean(false));
        } catch (java.io.IOException ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "Prompt render response is invalid.");
        }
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