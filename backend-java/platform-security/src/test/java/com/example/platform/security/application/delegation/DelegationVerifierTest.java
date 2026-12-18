package com.example.platform.security.application.delegation;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.delegation.DelegationClaims;
import com.example.platform.security.domain.delegation.DelegationInsertion;
import com.example.platform.security.domain.delegation.DelegationRecord;
import com.example.platform.security.domain.delegation.DelegationRepository;
import com.example.platform.security.domain.delegation.DelegationTokenService;
import com.example.platform.security.domain.delegation.ResourceScope;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * DelegationVerifier 负例测试（CONTRACT-003 §5/§6/§12；AI-RULE-SEC-003/005/008）。
 *
 * <p>覆盖：issuer 不符、audience 不符、过期、runId/manifestHash 不符、动作/资源超范围、
 * 签发记录缺失、已撤销、epoch 过期（STALE）。全部按契约错误码拒绝。
 */
class DelegationVerifierTest {

    private static final String MANIFEST = "a".repeat(64);
    private static final String TOKEN = "token";

    /** 测试替身：令牌服务返回固定 claims（verify 直接返回）。 */
    private static final class StubTokenService implements DelegationTokenService {
        DelegationClaims claims;
        long now;

        @Override
        public String sign(DelegationClaims claims) {
            return TOKEN;
        }

        @Override
        public DelegationClaims verify(String token) {
            return claims;
        }

        @Override
        public long nowEpochSeconds() {
            return now;
        }
    }

    /** 内存仓储。 */
    private static final class FakeRepo implements DelegationRepository {
        final Map<String, DelegationRecord> byJti = new HashMap<>();

        void put(String jti, DelegationRecord record) {
            byJti.put(java.util.Base64.getEncoder().encodeToString(
                    DelegationVerifier.sha256(jti)), record);
        }

        @Override
        public long insert(DelegationInsertion insertion) {
            return 1;
        }

        @Override
        public Optional<DelegationRecord> findByJtiHash(byte[] jtiHash) {
            // 以 base64 字符串为键
            return Optional.ofNullable(byJti.get(java.util.Base64.getEncoder().encodeToString(jtiHash)));
        }

        @Override
        public int revoke(long tenantId, long id, String reason) {
            return 0;
        }

        @Override
        public boolean isRevoked(long tenantId, long id) {
            return false;
        }
    }

    private static DelegationClaims validClaims(long exp, long authEpoch) {
        return new DelegationClaims(
                DelegationVerifier.TRUSTED_ISSUER, DelegationVerifier.EXPECTED_AUDIENCE, "100002",
                100001L, 100002L, 100004L, MANIFEST,
                Set.of("rag.retrieve"),
                List.of(new ResourceScope("knowledge_base", "300001", Set.of("rag.retrieve"))),
                authEpoch, 1000L, exp, "jti-ok");
    }

    private static DelegationVerifier.ExpectedContext expected() {
        return new DelegationVerifier.ExpectedContext(
                100001L, 100002L, 100004L, MANIFEST,
                DelegationVerifier.EXPECTED_AUDIENCE, "rag.retrieve", "knowledge_base", "300001");
    }

    private static DelegationRecord activeRecord() {
        return new DelegationRecord(1L, 100001L, 100002L, DelegationVerifier.EXPECTED_AUDIENCE,
                100004L, MANIFEST, 12L, 0L, 1000L, 2000L, "ACTIVE");
    }

    private static PlatformException expectDeny(StubTokenService tokens, FakeRepo repo,
                                                DelegationVerifier.ExpectedContext ctx) {
        DelegationVerifier verifier = new DelegationVerifier(tokens, repo);
        return assertThrows(PlatformException.class, () -> verifier.verify(TOKEN, ctx));
    }

    private static StubTokenService tokens(DelegationClaims claims) {
        StubTokenService t = new StubTokenService();
        t.claims = claims;
        t.now = 1500L;
        return t;
    }

    @Test
    void 合法Delegation通过校验() {
        StubTokenService t = tokens(validClaims(2000L, 12L));
        FakeRepo repo = new FakeRepo();
        repo.put("jti-ok", activeRecord());

        DelegationClaims result = new DelegationVerifier(t, repo).verify(TOKEN, expected());
        assertEquals("jti-ok", result.jti());
    }

    @Test
    void issuer不符被拒() {
        DelegationClaims c = new DelegationClaims("https://evil.example", "python-ai-engine", "100002",
                100001L, 100002L, 100004L, MANIFEST, Set.of("rag.retrieve"),
                List.of(new ResourceScope("knowledge_base", "300001", Set.of("rag.retrieve"))),
                12L, 1000L, 2000L, "jti-ok");
        PlatformException ex = expectDeny(tokens(c), new FakeRepo(), expected());
        assertEquals(ErrorCode.DELEGATION_INVALID, ex.code());
    }

    @Test
    void audience不符被拒() {
        DelegationClaims c = new DelegationClaims(DelegationVerifier.TRUSTED_ISSUER, "other-service", "100002",
                100001L, 100002L, 100004L, MANIFEST, Set.of("rag.retrieve"),
                List.of(new ResourceScope("knowledge_base", "300001", Set.of("rag.retrieve"))),
                12L, 1000L, 2000L, "jti-ok");
        PlatformException ex = expectDeny(tokens(c), new FakeRepo(), expected());
        assertEquals(ErrorCode.DELEGATION_INVALID, ex.code());
    }

    @Test
    void 过期Delegation被拒() {
        StubTokenService t = tokens(validClaims(1500L, 12L)); // now >= exp
        PlatformException ex = expectDeny(t, new FakeRepo(), expected());
        assertEquals(ErrorCode.DELEGATION_EXPIRED, ex.code());
    }

    @Test
    void runId不符被拒() {
        StubTokenService t = tokens(validClaims(2000L, 12L));
        DelegationVerifier.ExpectedContext ctx = new DelegationVerifier.ExpectedContext(
                100001L, 100002L, 100005L, MANIFEST, DelegationVerifier.EXPECTED_AUDIENCE,
                "rag.retrieve", "knowledge_base", "300001");
        PlatformException ex = expectDeny(t, new FakeRepo(), ctx);
        assertEquals(ErrorCode.DELEGATION_INVALID, ex.code());
    }

    @Test
    void manifestHash不符被拒() {
        StubTokenService t = tokens(validClaims(2000L, 12L));
        DelegationVerifier.ExpectedContext ctx = new DelegationVerifier.ExpectedContext(
                100001L, 100002L, 100004L, "b".repeat(64), DelegationVerifier.EXPECTED_AUDIENCE,
                "rag.retrieve", "knowledge_base", "300001");
        PlatformException ex = expectDeny(t, new FakeRepo(), ctx);
        assertEquals(ErrorCode.DELEGATION_INVALID, ex.code());
    }

    @Test
    void 动作超范围被拒() {
        StubTokenService t = tokens(validClaims(2000L, 12L));
        DelegationVerifier.ExpectedContext ctx = new DelegationVerifier.ExpectedContext(
                100001L, 100002L, 100004L, MANIFEST, DelegationVerifier.EXPECTED_AUDIENCE,
                "tool.invoke", "knowledge_base", "300001");
        PlatformException ex = expectDeny(t, new FakeRepo(), ctx);
        assertEquals(ErrorCode.DELEGATION_SCOPE_EXCEEDED, ex.code());
    }

    @Test
    void 资源ID超范围被拒() {
        StubTokenService t = tokens(validClaims(2000L, 12L));
        DelegationVerifier.ExpectedContext ctx = new DelegationVerifier.ExpectedContext(
                100001L, 100002L, 100004L, MANIFEST, DelegationVerifier.EXPECTED_AUDIENCE,
                "rag.retrieve", "knowledge_base", "300002");
        PlatformException ex = expectDeny(t, new FakeRepo(), ctx);
        assertEquals(ErrorCode.DELEGATION_SCOPE_EXCEEDED, ex.code());
    }

    @Test
    void 签发记录缺失被拒() {
        StubTokenService t = tokens(validClaims(2000L, 12L));
        PlatformException ex = expectDeny(t, new FakeRepo(), expected());
        assertEquals(ErrorCode.DELEGATION_INVALID, ex.code());
    }

    @Test
    void 已撤销Delegation被拒() {
        StubTokenService t = tokens(validClaims(2000L, 12L));
        FakeRepo repo = new FakeRepo();
        repo.put("jti-ok", new DelegationRecord(1L, 100001L, 100002L,
                DelegationVerifier.EXPECTED_AUDIENCE, 100004L, MANIFEST, 12L, 0L,
                1000L, 2000L, "REVOKED"));
        PlatformException ex = expectDeny(t, repo, expected());
        assertEquals(ErrorCode.SEC_DELEGATION_REVOKED, ex.code());
    }

    @Test
    void epoch不一致要求重新签发() {
        StubTokenService t = tokens(validClaims(2000L, 12L));
        FakeRepo repo = new FakeRepo();
        repo.put("jti-ok", activeRecord());
        DelegationVerifier verifier = new DelegationVerifier(t, repo);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> verifier.requireEpochCurrent(validClaims(2000L, 12L), 13L));
        assertEquals(ErrorCode.SEC_AUTHORIZATION_STALE, ex.code());
    }

    @Test
    void 令牌过期异常映射为DELEGATION_EXPIRED() {
        DelegationTokenService expired = new DelegationTokenService() {
            @Override
            public String sign(DelegationClaims claims) {
                return TOKEN;
            }

            @Override
            public DelegationClaims verify(String token) {
                throw new DelegationTokenExpiredException("expired");
            }

            @Override
            public long nowEpochSeconds() {
                return 1500L;
            }
        };
        PlatformException ex = assertThrows(PlatformException.class,
                () -> new DelegationVerifier(expired, new FakeRepo()).verify(TOKEN, expected()));
        assertEquals(ErrorCode.DELEGATION_EXPIRED, ex.code());
    }

    @Test
    void 令牌非法异常映射为DELEGATION_INVALID() {
        DelegationTokenService invalid = new DelegationTokenService() {
            @Override
            public String sign(DelegationClaims claims) {
                return TOKEN;
            }

            @Override
            public DelegationClaims verify(String token) {
                throw new DelegationTokenInvalidException("bad sig");
            }

            @Override
            public long nowEpochSeconds() {
                return 1500L;
            }
        };
        PlatformException ex = assertThrows(PlatformException.class,
                () -> new DelegationVerifier(invalid, new FakeRepo()).verify(TOKEN, expected()));
        assertEquals(ErrorCode.DELEGATION_INVALID, ex.code());
    }
}