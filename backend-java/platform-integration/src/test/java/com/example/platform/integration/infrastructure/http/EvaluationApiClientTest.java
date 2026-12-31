package com.example.platform.integration.infrastructure.http;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.service.ServiceAssertionSigner;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EvaluationApiClient 单测（M7.1：Java → Python 评测执行调用与错误映射）。
 */
class EvaluationApiClientTest {

    private static final long TENANT = 10001L;
    /** 测试用签名器（真实实现由 bootstrap 装配）。 */
    private static final ServiceAssertionSigner SIGNER =
            (tenantId, ttlSeconds) -> "assertion-" + tenantId + "-" + ttlSeconds;

    private HttpServer server;
    private int port;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private EvaluationApiClient client() {
        return new EvaluationApiClient("http://127.0.0.1:" + port + "/", SIGNER);
    }

    private void respond(int status, String body, String... capture) {
        server.createContext("/internal/v1/evaluations/run", exchange -> {
            if (capture.length > 0) {
                capture[0] = exchange.getRequestHeaders().getFirst("X-Service-Assertion");
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @Test
    void runEvaluationReturnsPythonResultAndSendsServiceAssertion() {
        String[] captured = new String[1];
        respond(200, "{\"evaluationJobId\":\"70001\",\"results\":[],\"summary\":{\"recall\":1.0}}",
                captured);
        Map<String, Object> out = client().runEvaluation(TENANT, Map.of(
                "evaluationJobId", "70001", "executionId", "1",
                "samples", List.of()));
        assertEquals("70001", out.get("evaluationJobId"));
        assertTrue(captured[0] != null && !captured[0].isBlank(),
                "必须携带 X-Service-Assertion 服务身份断言");
    }

    @Test
    void python422IsPropagatedWithItsErrorCode() {
        respond(422, "{\"error\":{\"code\":\"EVAL_SAMPLE_INVALID\",\"message\":\"bad sample\"}}");
        PlatformException ex = assertThrows(PlatformException.class,
                () -> client().runEvaluation(TENANT, Map.of("samples", List.of())));
        assertEquals(ErrorCode.EVAL_SAMPLE_INVALID, ex.code());
        assertEquals(422, ex.httpStatus());
    }

    @Test
    void python403MapsToServiceIdentityRejected() {
        respond(403, "{\"error\":{\"code\":\"SERVICE_IDENTITY_REJECTED\",\"message\":\"no\"}}");
        PlatformException ex = assertThrows(PlatformException.class,
                () -> client().runEvaluation(TENANT, Map.of("samples", List.of())));
        assertEquals(ErrorCode.SERVICE_IDENTITY_REJECTED, ex.code());
        assertEquals(403, ex.httpStatus());
    }

    @Test
    void python500MapsToUpstreamUnavailable() {
        respond(500, "{\"error\":{\"code\":\"BOOM\",\"message\":\"x\"}}");
        PlatformException ex = assertThrows(PlatformException.class,
                () -> client().runEvaluation(TENANT, Map.of("samples", List.of())));
        assertEquals(ErrorCode.UPSTREAM_UNAVAILABLE, ex.code());
        assertEquals(503, ex.httpStatus());
    }

    @Test
    void unreachablePythonMapsToUpstreamUnavailable() {
        EvaluationApiClient dead = new EvaluationApiClient(
                "http://127.0.0.1:1", SIGNER);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> dead.runEvaluation(TENANT, Map.of("samples", List.of())));
        assertEquals(ErrorCode.UPSTREAM_UNAVAILABLE, ex.code());
    }
}