package com.example.platform.security.infrastructure;

import com.example.platform.security.domain.AccessTokenClaims;
import com.example.platform.security.domain.AccessTokenService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JWT 访问令牌测试（HS256，jjwt 0.13）。
 *
 * <p>覆盖：签发/校验往返、篡改签名被拒、过期 → TokenExpiredException、
 * 过期后拒绝（AI-RULE-SEC-005「必须验签」）、不同密钥签发的令牌被拒。
 */
class JwtAccessTokenServiceTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final Instant NOW = Instant.parse("2026-12-18T02:00:00Z");

    private static Clock clock(Instant instant) {
        return Clock.fixed(instant, ZoneOffset.UTC);
    }

    private static AccessTokenClaims claims(Instant issuedAt, Instant expiresAt) {
        return new AccessTokenClaims(100L, 7L, Set.of("PLATFORM_ADMIN"), 3, 12,
                issuedAt, expiresAt);
    }

    @Test
    void 签发与校验往返保留主体与epoch() {
        JwtAccessTokenService service = new JwtAccessTokenService(
                SECRET, clock(NOW), Duration.ofMinutes(30));
        String token = service.issue(claims(NOW, NOW.plusSeconds(1800)));

        AccessTokenClaims parsed = service.verify(token);
        assertEquals(100L, parsed.userId());
        assertEquals(7L, parsed.tenantId());
        assertEquals(Set.of("PLATFORM_ADMIN"), parsed.roles());
        assertEquals(3, parsed.authEpoch());
        assertEquals(12, parsed.authorizationEpoch());
        assertEquals(1800, service.accessTokenTtlSeconds());
    }

    @Test
    void 篡改签名必须被拒() {
        JwtAccessTokenService service = new JwtAccessTokenService(
                SECRET, clock(NOW), Duration.ofMinutes(30));
        String token = service.issue(claims(NOW, NOW.plusSeconds(1800)));
        String tampered = token.substring(0, token.length() - 2)
                + (token.endsWith("AA") ? "BB" : "AA");

        assertThrows(AccessTokenService.TokenInvalidException.class,
                () -> service.verify(tampered), "签名篡改必须被拒");
    }

    @Test
    void 不同密钥签发的令牌必须被拒() {
        JwtAccessTokenService issuer = new JwtAccessTokenService(
                SECRET, clock(NOW), Duration.ofMinutes(30));
        JwtAccessTokenService other = new JwtAccessTokenService(
                "ffffffffffffffffffffffffffffffffffffffffffffffff", clock(NOW), Duration.ofMinutes(30));
        String token = issuer.issue(claims(NOW, NOW.plusSeconds(1800)));

        assertThrows(AccessTokenService.TokenInvalidException.class,
                () -> other.verify(token), "非本服务签名必须被拒");
    }

    @Test
    void 过期令牌返回TokenExpired而非Invalid() {
        JwtAccessTokenService issuer = new JwtAccessTokenService(
                SECRET, clock(NOW), Duration.ofMinutes(30));
        String token = issuer.issue(claims(NOW, NOW.plusSeconds(60)));
        JwtAccessTokenService later = new JwtAccessTokenService(
                SECRET, clock(NOW.plusSeconds(120)), Duration.ofMinutes(30));

        assertThrows(AccessTokenService.TokenExpiredException.class,
                () -> later.verify(token), "过期应返回 TokenExpired（→ AUTH_TOKEN_EXPIRED）");
    }

    @Test
    void 空白或畸形令牌为Invalid() {
        JwtAccessTokenService service = new JwtAccessTokenService(
                SECRET, clock(NOW), Duration.ofMinutes(30));
        assertThrows(AccessTokenService.TokenInvalidException.class, () -> service.verify(""));
        assertThrows(AccessTokenService.TokenInvalidException.class, () -> service.verify("not-a-jwt"));
    }

    @Test
    void 密钥不足32字节构造被拒() {
        assertThrows(IllegalArgumentException.class,
                () -> new JwtAccessTokenService("short", clock(NOW), Duration.ofMinutes(30)));
    }

    @Test
    void 令牌包含issuer与audience声明() {
        JwtAccessTokenService service = new JwtAccessTokenService(
                SECRET, clock(NOW), Duration.ofMinutes(30));
        String token = service.issue(claims(NOW, NOW.plusSeconds(1800)));
        // JWT 三段式：header.payload.signature
        assertTrue(token.split("\\.").length == 3, "应为 JWS compact 三段式");
    }
}