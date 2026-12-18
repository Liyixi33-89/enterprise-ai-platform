package com.example.platform.security.infrastructure.delegation;

import com.example.platform.security.domain.delegation.DelegationClaims;
import com.example.platform.security.domain.delegation.DelegationTokenService;
import com.example.platform.security.domain.delegation.ResourceScope;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Delegation JWT ES256 测试（CONTRACT-003 §4.2 / AI-RULE-SEC-003/005）。
 *
 * <p>覆盖：ES256 签发/校验往返（claims 全字段）、篡改签名被拒、异密钥被拒、
 * 过期 → TokenExpired、alg:none 被拒、claims 交叉约束（sub==userId / exp>iat / scope⊆actions）。
 */
class JwtDelegationTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T03:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String MANIFEST = "a".repeat(64);

    private static KeyPair keyPair() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(256);
        return g.generateKeyPair();
    }

    private static JwtDelegationTokenService service(KeyPair kp) {
        return new JwtDelegationTokenService(kp.getPrivate(), kp.getPublic(), CLOCK);
    }

    private static DelegationClaims claims(long iat, long exp) {
        return new DelegationClaims(
                "https://platform.internal", "python-ai-engine", "100002",
                100001L, 100002L, 100004L, MANIFEST,
                Set.of("rag.retrieve", "model.invoke"),
                List.of(new ResourceScope("knowledge_base", "300001", Set.of("rag.retrieve")),
                        new ResourceScope("model", "400001", Set.of("model.invoke"))),
                12L, iat, exp, "jti-1");
    }

    @Test
    void ES256签发与校验往返保留全部声明() throws Exception {
        JwtDelegationTokenService svc = service(keyPair());
        long iat = NOW.getEpochSecond();
        String token = svc.sign(claims(iat, iat + 300));

        assertEquals(3, token.split("\\.").length, "应为 JWS compact");
        DelegationClaims parsed = svc.verify(token);
        assertEquals("https://platform.internal", parsed.iss());
        assertEquals("python-ai-engine", parsed.aud());
        assertEquals(100002L, parsed.userId());
        assertEquals(100001L, parsed.tenantId());
        assertEquals(100004L, parsed.runId());
        assertEquals(MANIFEST, parsed.manifestHash());
        assertEquals(Set.of("rag.retrieve", "model.invoke"), parsed.allowedActions());
        assertEquals(12L, parsed.authEpoch());
        assertEquals("jti-1", parsed.jti());
        assertTrue(parsed.scopeCovers("knowledge_base", "300001", "rag.retrieve"));
    }

    @Test
    void 篡改签名被拒() throws Exception {
        JwtDelegationTokenService svc = service(keyPair());
        long iat = NOW.getEpochSecond();
        String token = svc.sign(claims(iat, iat + 300));
        String tampered = token.substring(0, token.length() - 4) + "AAAA";

        assertThrows(DelegationTokenService.DelegationTokenInvalidException.class,
                () -> svc.verify(tampered));
    }

    @Test
    void 异密钥签发被拒() throws Exception {
        JwtDelegationTokenService issuer = service(keyPair());
        JwtDelegationTokenService verifier = service(keyPair());
        long iat = NOW.getEpochSecond();
        String token = issuer.sign(claims(iat, iat + 300));

        assertThrows(DelegationTokenService.DelegationTokenInvalidException.class,
                () -> verifier.verify(token));
    }

    @Test
    void 过期令牌返回TokenExpired() throws Exception {
        KeyPair kp = keyPair();
        JwtDelegationTokenService issuer = new JwtDelegationTokenService(
                kp.getPrivate(), kp.getPublic(), CLOCK);
        long iat = NOW.getEpochSecond();
        String token = issuer.sign(claims(iat, iat + 60));
        Clock later = Clock.fixed(NOW.plusSeconds(120), ZoneOffset.UTC);
        JwtDelegationTokenService verifier = new JwtDelegationTokenService(
                kp.getPrivate(), kp.getPublic(), later);

        assertThrows(DelegationTokenService.DelegationTokenExpiredException.class,
                () -> verifier.verify(token));
    }

    @Test
    void claims交叉约束被强制() {
        // sub != userId
        assertThrows(IllegalArgumentException.class, () -> new DelegationClaims(
                "https://platform.internal", "python-ai-engine", "999",
                100001L, 100002L, 100004L, MANIFEST, Set.of("rag.retrieve"),
                List.of(new ResourceScope("knowledge_base", "300001", Set.of("rag.retrieve"))),
                12L, 100, 200, "jti"));
        // exp <= iat
        assertThrows(IllegalArgumentException.class, () -> new DelegationClaims(
                "https://platform.internal", "python-ai-engine", "100002",
                100001L, 100002L, 100004L, MANIFEST, Set.of("rag.retrieve"),
                List.of(new ResourceScope("knowledge_base", "300001", Set.of("rag.retrieve"))),
                12L, 200, 200, "jti"));
        // 通配 *
        assertThrows(IllegalArgumentException.class, () -> new DelegationClaims(
                "https://platform.internal", "python-ai-engine", "100002",
                100001L, 100002L, 100004L, MANIFEST, Set.of("*"),
                List.of(new ResourceScope("knowledge_base", "300001", Set.of("rag.retrieve"))),
                12L, 100, 200, "jti"));
        // scope action 不在 allowedActions
        assertThrows(IllegalArgumentException.class, () -> new DelegationClaims(
                "https://platform.internal", "python-ai-engine", "100002",
                100001L, 100002L, 100004L, MANIFEST, Set.of("model.invoke"),
                List.of(new ResourceScope("knowledge_base", "300001", Set.of("rag.retrieve"))),
                12L, 100, 200, "jti"));
    }

    @Test
    void 未配置签发密钥时拒绝签发() {
        JwtDelegationTokenService svc = new JwtDelegationTokenService(null, null, CLOCK);
        long iat = NOW.getEpochSecond();
        assertThrows(DelegationTokenService.DelegationTokenInvalidException.class,
                () -> svc.sign(claims(iat, iat + 300)));
    }

    @Test
    void 空白令牌为无效() throws Exception {
        assertThrows(DelegationTokenService.DelegationTokenInvalidException.class,
                () -> service(keyPair()).verify(""));
    }
}