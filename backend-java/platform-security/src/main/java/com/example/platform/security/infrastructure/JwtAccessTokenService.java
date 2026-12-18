package com.example.platform.security.infrastructure;

import com.example.platform.security.domain.AccessTokenClaims;
import com.example.platform.security.domain.AccessTokenService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * JWT 访问令牌实现（HS256；jjwt 0.13）。
 *
 * <p>⚠️ 安全要求：
 * <ul>
 *   <li>必须校验签名（{@code verifyWith}）——禁止不验签解码（AI-RULE-SEC-005）；</li>
 *   <li>必须校验 issuer / audience / 有效期（ARCH-002 §11.1）；</li>
 *   <li>密钥由配置注入（≥32 字节），不得硬编码在代码/仓库中（AI-RULE-SEC-018）。</li>
 * </ul>
 *
 * <p>令牌内字段使用 snake_case（tenant_id / auth_epoch / authorization_epoch），
 * 传输层 camelCase 映射在 API DTO 完成（DEC-AUTH-002）。
 */
public class JwtAccessTokenService implements AccessTokenService {

    public static final String ISSUER = "https://platform.internal";
    public static final String AUDIENCE = "java-platform-public";
    private static final String CLAIM_TENANT_ID = "tenant_id";
    private static final String CLAIM_ROLES = "roles";
    private static final String CLAIM_AUTH_EPOCH = "auth_epoch";
    private static final String CLAIM_AUTHORIZATION_EPOCH = "authorization_epoch";

    private final SecretKey key;
    private final Clock clock;
    private final Duration ttl;

    public JwtAccessTokenService(String secret, Clock clock, Duration ttl) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT secret must be at least 32 bytes");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.clock = clock;
        this.ttl = ttl == null ? AccessTokenService.DEFAULT_ACCESS_TOKEN_TTL : ttl;
    }

    @Override
    public String issue(AccessTokenClaims claims) {
        return Jwts.builder()
                .issuer(ISSUER)
                .audience().single(AUDIENCE)
                .subject(String.valueOf(claims.userId()))
                .issuedAt(Date.from(claims.issuedAt()))
                .expiration(Date.from(claims.expiresAt()))
                .claim(CLAIM_TENANT_ID, claims.tenantId())
                .claim(CLAIM_ROLES, claims.roles())
                .claim(CLAIM_AUTH_EPOCH, claims.authEpoch())
                .claim(CLAIM_AUTHORIZATION_EPOCH, claims.authorizationEpoch())
                .signWith(key)
                .compact();
    }

    @Override
    public AccessTokenClaims verify(String token) {
        if (token == null || token.isBlank()) {
            throw new TokenInvalidException("token is blank");
        }
        Claims claims;
        try {
            claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(ISSUER)
                    .requireAudience(AUDIENCE)
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (ExpiredJwtException ex) {
            throw new TokenExpiredException("token expired");
        } catch (JwtException | IllegalArgumentException ex) {
            throw new TokenInvalidException("token invalid");
        }
        try {
            long userId = Long.parseLong(claims.getSubject());
            long tenantId = numberClaim(claims, CLAIM_TENANT_ID);
            long authEpoch = numberClaim(claims, CLAIM_AUTH_EPOCH);
            long authorizationEpoch = numberClaim(claims, CLAIM_AUTHORIZATION_EPOCH);
            Set<String> roles = stringSetClaim(claims, CLAIM_ROLES);
            return new AccessTokenClaims(
                    userId,
                    tenantId,
                    roles,
                    authEpoch,
                    authorizationEpoch,
                    claims.getIssuedAt().toInstant(),
                    claims.getExpiration().toInstant());
        } catch (RuntimeException ex) {
            throw new TokenInvalidException("token claims invalid");
        }
    }

    @Override
    public long accessTokenTtlSeconds() {
        return ttl.toSeconds();
    }

    private static long numberClaim(Claims claims, String name) {
        Object value = claims.get(name);
        if (value instanceof Number n) {
            return n.longValue();
        }
        throw new TokenInvalidException("claim " + name + " is not a number");
    }

    @SuppressWarnings("unchecked")
    private static Set<String> stringSetClaim(Claims claims, String name) {
        Object value = claims.get(name);
        if (value instanceof java.util.Collection<?> c) {
            Set<String> out = new LinkedHashSet<>();
            for (Object item : c) {
                if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
            return out;
        }
        return Set.of();
    }
}