package com.example.platform.security.application.service;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.service.ServiceIdentity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Set;

/**
 * 服务身份断言校验（内部 API 入口；CONTRACT-003 §10 / AI-RULE-SEC-002/004）。
 *
 * <p>格式与 Python 侧 {@code sign_assertion} 对齐：{@code base64url(json).hex(hmac_sha256)}，
 * 载荷字段：{@code serviceId / serviceType / environment / tenantId / exp}。
 *
 * <p>⚠️ 这是 **mTLS 未落地前的受控过渡方案**（共享密钥 HMAC 断言）：
 * <ul>
 *   <li>必须同时校验签名、时间窗（|now - exp| ≤ maxSkew）、服务白名单、环境一致；</li>
 *   <li>失败一律 403 SERVICE_IDENTITY_REJECTED（fail-closed）；</li>
 *   <li>密钥未配置时拒绝一切内部请求；</li>
 *   <li>服务身份只证明「谁在调用」，**不替代**用户级 Delegation 授权（§10.4）。</li>
 * </ul>
 *
 * <p>接入真实 mTLS 后，本类由证书身份提取替代，断言校验作为附加防线保留。
 */
public class ServiceIdentityVerifier {

    public static final String ASSERTION_HEADER = "X-Service-Assertion";
    /** 可信服务白名单（§10.1）。 */
    public static final Set<String> TRUSTED_SERVICES = Set.of("python-ai-engine");
    public static final Set<String> ALLOWED_ENVIRONMENTS = Set.of("production", "staging", "test", "local");

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String sharedSecret;
    private final String environment;
    private final Clock clock;
    private final long maxSkewSeconds;

    public ServiceIdentityVerifier(String sharedSecret, String environment, Clock clock, long maxSkewSeconds) {
        this.sharedSecret = sharedSecret == null ? "" : sharedSecret;
        this.environment = environment == null ? "local" : environment;
        this.clock = clock;
        this.maxSkewSeconds = maxSkewSeconds;
    }

    /**
     * 校验服务身份断言。
     *
     * @throws PlatformException 403 SERVICE_IDENTITY_REJECTED（任何失败）
     */
    public ServiceIdentity verify(String assertion) {
        if (sharedSecret.isBlank()) {
            throw rejected("service identity secret not configured");
        }
        if (assertion == null || assertion.isBlank()) {
            throw rejected("missing service assertion");
        }
        String encoded;
        String signature;
        int dot = assertion.lastIndexOf('.');
        if (dot <= 0 || dot == assertion.length() - 1) {
            throw rejected("malformed assertion");
        }
        encoded = assertion.substring(0, dot);
        signature = assertion.substring(dot + 1);

        byte[] body;
        try {
            body = Base64.getUrlDecoder().decode(encoded);
        } catch (IllegalArgumentException ex) {
            throw rejected("malformed assertion body");
        }
        String expected = hmacHex(body);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8))) {
            throw rejected("signature mismatch");
        }

        JsonNode payload;
        try {
            payload = JSON.readTree(body);
        } catch (Exception ex) {
            throw rejected("malformed assertion payload");
        }
        String serviceId = payload.path("serviceId").asText(null);
        String serviceType = payload.path("serviceType").asText(null);
        String env = payload.path("environment").asText(null);
        long exp = payload.path("exp").asLong(Long.MIN_VALUE);
        long tenantId = payload.path("tenantId").asLong(-1);

        if (serviceId == null || !TRUSTED_SERVICES.contains(serviceId)) {
            throw rejected("untrusted service");
        }
        if (!"internal-service".equals(serviceType)) {
            throw rejected("invalid service type");
        }
        if (env == null || !ALLOWED_ENVIRONMENTS.contains(env) || !environment.equals(env)) {
            throw rejected("environment mismatch");
        }
        if (exp == Long.MIN_VALUE) {
            throw rejected("missing expiry");
        }
        long now = clock.instant().getEpochSecond();
        if (now > exp || Math.abs(now - exp) > maxSkewSeconds + 60) {
            throw rejected("assertion expired");
        }
        if (tenantId < 0) {
            throw rejected("tenant context missing");
        }
        return new ServiceIdentity(serviceId, serviceType, env, tenantId);
    }

    /** 生成断言（测试与受控本地调用用；生产由部署侧签发）。 */
    public String sign(String serviceId, long tenantId, long ttlSeconds) {
        if (sharedSecret.isBlank()) {
            throw new IllegalStateException("service identity secret not configured");
        }
        long exp = clock.instant().getEpochSecond() + ttlSeconds;
        String json = "{\"serviceId\":\"" + serviceId + "\",\"serviceType\":\"internal-service\","
                + "\"environment\":\"" + environment + "\",\"tenantId\":" + tenantId
                + ",\"exp\":" + exp + "}";
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(body);
        return encoded + "." + hmacHex(body);
    }

    private String hmacHex(byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(sharedSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC unavailable", ex);
        }
    }

    private static PlatformException rejected(String reason) {
        return new PlatformException(ErrorCode.SERVICE_IDENTITY_REJECTED, 403, "Service identity rejected.");
    }

    /** 当前时间。 */
    public Instant now() {
        return clock.instant();
    }
}