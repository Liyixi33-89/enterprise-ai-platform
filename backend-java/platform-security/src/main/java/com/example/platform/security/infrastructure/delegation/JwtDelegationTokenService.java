package com.example.platform.security.infrastructure.delegation;

import com.example.platform.security.domain.delegation.DelegationClaims;
import com.example.platform.security.domain.delegation.DelegationTokenService;
import com.example.platform.security.domain.delegation.ResourceScope;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Delegation 令牌 JWT ES256 实现（jjwt 0.13）。
 *
 * <p>⚠️ 安全要求（CONTRACT-003 §4.2 / AI-RULE-SEC-003/005）：
 * <ul>
 *   <li>**非对称签名 ES256**（P-256 / SHA-256）——不接受 HMAC 或 {@code alg:none}；</li>
 *   <li>验证使用固定的公钥（可信密钥注册表），不从 Token 自带 URL 取钥；</li>
 *   <li>严格校验 exp（当前时间 ≥ exp → 拒绝）；</li>
 *   <li>Token 内部声明使用 snake_case；传输层 camelCase 映射在 Claims 记录完成。</li>
 * </ul>
 */
public class JwtDelegationTokenService implements DelegationTokenService {

    private static final String CLAIM_TENANT_ID = "tenant_id";
    private static final String CLAIM_USER_ID = "user_id";
    private static final String CLAIM_RUN_ID = "run_id";
    private static final String CLAIM_MANIFEST_HASH = "manifest_hash";
    private static final String CLAIM_ALLOWED_ACTIONS = "allowed_actions";
    private static final String CLAIM_RESOURCE_SCOPES = "resource_scopes";
    private static final String CLAIM_AUTH_EPOCH = "auth_epoch";

    private final PrivateKey privateKey;
    private final PublicKey publicKey;
    private final Clock clock;

    public JwtDelegationTokenService(PrivateKey privateKey, PublicKey publicKey, Clock clock) {
        this.privateKey = privateKey;
        this.publicKey = publicKey == null ? null : publicKey;
        this.clock = clock;
    }

    @Override
    public String sign(DelegationClaims claims) {
        if (privateKey == null) {
            throw new DelegationTokenInvalidException("delegation signing key not configured");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("iss", claims.iss());
        payload.put("aud", claims.aud());
        payload.put("sub", claims.sub());
        payload.put(CLAIM_TENANT_ID, claims.tenantId());
        payload.put(CLAIM_USER_ID, claims.userId());
        payload.put(CLAIM_RUN_ID, claims.runId());
        payload.put(CLAIM_MANIFEST_HASH, claims.manifestHash());
        payload.put(CLAIM_ALLOWED_ACTIONS, new ArrayList<>(claims.allowedActions()));
        List<Map<String, Object>> scopes = new ArrayList<>();
        for (ResourceScope scope : claims.resourceScopes()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("resourceType", scope.resourceType());
            item.put("resourceId", scope.resourceId());
            item.put("actions", new ArrayList<>(scope.actions()));
            scopes.add(item);
        }
        payload.put(CLAIM_RESOURCE_SCOPES, scopes);
        payload.put(CLAIM_AUTH_EPOCH, claims.authEpoch());
        payload.put("iat", claims.iat());
        payload.put("exp", claims.exp());
        payload.put("jti", claims.jti());
        return Jwts.builder()
                .claims(payload)
                .signWith(privateKey, Jwts.SIG.ES256)
                .compact();
    }

    @Override
    public DelegationClaims verify(String token) {
        if (token == null || token.isBlank()) {
            throw new DelegationTokenInvalidException("token is blank");
        }
        if (publicKey == null) {
            throw new DelegationTokenInvalidException("delegation verify key not configured");
        }
        Claims claims;
        try {
            Jws<Claims> jws = Jwts.parser()
                    .verifyWith(publicKey)
                    .clock(() -> java.util.Date.from(Instant.ofEpochSecond(nowEpochSeconds())))
                    .build()
                    .parseSignedClaims(token);
            if ("none".equalsIgnoreCase(jws.getHeader().getAlgorithm())) {
                throw new DelegationTokenInvalidException("alg none rejected");
            }
            claims = jws.getPayload();
        } catch (ExpiredJwtException ex) {
            throw new DelegationTokenExpiredException("delegation expired");
        } catch (JwtException | IllegalArgumentException ex) {
            throw new DelegationTokenInvalidException("delegation invalid");
        }
        try {
            Map<?, ?> raw = claims;
            long tenantId = number(claims.get(CLAIM_TENANT_ID));
            long userId = number(claims.get(CLAIM_USER_ID));
            long runId = number(claims.get(CLAIM_RUN_ID));
            String manifestHash = String.valueOf(claims.get(CLAIM_MANIFEST_HASH));
            long authEpoch = number(claims.get(CLAIM_AUTH_EPOCH));
            long iat = number(claims.getIssuedAt() == null ? claims.get("iat") : claims.getIssuedAt().getTime() / 1000);
            long exp = number(claims.getExpiration() == null ? claims.get("exp") : claims.getExpiration().getTime() / 1000);
            Set<String> allowedActions = stringSet(claims.get(CLAIM_ALLOWED_ACTIONS));
            List<ResourceScope> scopes = resourceScopes(claims.get(CLAIM_RESOURCE_SCOPES));
            return new DelegationClaims(
                    claims.getIssuer(),
                    claims.getAudience() == null || claims.getAudience().isEmpty()
                            ? null : claims.getAudience().iterator().next(),
                    claims.getSubject(),
                    tenantId,
                    userId,
                    runId,
                    manifestHash,
                    allowedActions,
                    scopes,
                    authEpoch,
                    iat,
                    exp,
                    claims.getId());
        } catch (RuntimeException ex) {
            if (ex instanceof DelegationTokenInvalidException invalid) {
                throw invalid;
            }
            throw new DelegationTokenInvalidException("delegation claims invalid");
        }
    }

    @Override
    public long nowEpochSeconds() {
        return clock.instant().getEpochSecond();
    }

    private static long number(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        throw new DelegationTokenInvalidException("claim is not a number");
    }

    private static Set<String> stringSet(Object value) {
        if (value instanceof Iterable<?> items) {
            Set<String> out = new LinkedHashSet<>();
            for (Object item : items) {
                if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
            return out;
        }
        throw new DelegationTokenInvalidException("claim is not an array");
    }

    private static List<ResourceScope> resourceScopes(Object value) {
        if (!(value instanceof Iterable<?> items)) {
            throw new DelegationTokenInvalidException("resource_scopes is not an array");
        }
        List<ResourceScope> out = new ArrayList<>();
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new DelegationTokenInvalidException("resource scope is not an object");
            }
            out.add(new ResourceScope(
                    String.valueOf(map.get("resourceType")),
                    String.valueOf(map.get("resourceId")),
                    stringSet(map.get("actions"))));
        }
        return out;
    }
}