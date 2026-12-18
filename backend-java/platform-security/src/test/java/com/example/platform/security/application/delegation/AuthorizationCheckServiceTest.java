package com.example.platform.security.application.delegation;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.AclEntry;
import com.example.platform.security.domain.AuthorizationCheckRepository;
import com.example.platform.security.domain.AuthorizationResult;
import com.example.platform.security.domain.AuthorizationStatus;
import com.example.platform.security.domain.ReasonCode;
import com.example.platform.security.domain.delegation.DelegationClaims;
import com.example.platform.security.domain.delegation.DelegationInsertion;
import com.example.platform.security.domain.delegation.DelegationRecord;
import com.example.platform.security.domain.delegation.DelegationRepository;
import com.example.platform.security.domain.delegation.DelegationTokenService;
import com.example.platform.security.domain.delegation.ResourceScope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AuthorizationCheckService 测试（CONTRACT-003 §9；AUTH-SPEC-001 §9.3）。
 *
 * <p>覆盖：ALLOW（权限 + 范围命中）、无权限 DENY、ACL 显式 DENY 优先、epoch 不一致 STALE、
 * 用户停用 AUTHENTICATION_REQUIRED、未登记动作 ACTION_NOT_REGISTERED、Delegation 超范围 → 403。
 */
class AuthorizationCheckServiceTest {

    private static final String MANIFEST = "a".repeat(64);
    private static final String JTI = "jti-ok";
    private static final Instant NOW = Instant.parse("2026-12-18T03:00:00Z");
    private static final String TOKEN = "stub-token";

    private static final class StubTokenService implements DelegationTokenService {
        private final String action;
        private final String resourceType;
        private final String resourceId;

        StubTokenService() {
            this("rag.retrieve", "knowledge_base", "300001");
        }

        StubTokenService(String action, String resourceType, String resourceId) {
            this.action = action;
            this.resourceType = resourceType;
            this.resourceId = resourceId;
        }

        @Override
        public String sign(DelegationClaims claims) {
            return TOKEN;
        }

        @Override
        public DelegationClaims verify(String token) {
            return new DelegationClaims(
                    DelegationVerifier.TRUSTED_ISSUER, DelegationVerifier.EXPECTED_AUDIENCE,
                    "100002", 100001L, 100002L, 100004L, MANIFEST,
                    Set.of(action),
                    List.of(new ResourceScope(resourceType, resourceId, Set.of(action))),
                    12L, 1000L, 2000L, JTI);
        }

        @Override
        public long nowEpochSeconds() {
            return 1500L;
        }
    }

    private static final class FakeDelegationRepo implements DelegationRepository {
        final Map<String, DelegationRecord> byHash = new HashMap<>();

        FakeDelegationRepo() {
            byHash.put(Base64.getEncoder().encodeToString(DelegationVerifier.sha256(JTI)),
                    new DelegationRecord(1L, 100001L, 100002L, DelegationVerifier.EXPECTED_AUDIENCE,
                            100004L, MANIFEST, 12L, 0L, 1000L, 2000L, "ACTIVE"));
        }

        @Override
        public long insert(DelegationInsertion insertion) {
            return 1;
        }

        @Override
        public Optional<DelegationRecord> findByJtiHash(byte[] jtiHash) {
            return Optional.ofNullable(byHash.get(Base64.getEncoder().encodeToString(jtiHash)));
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

    private static final class FakeCheckRepo implements AuthorizationCheckRepository {
        String userStatus = "ACTIVE";
        long authEpoch = 12L;
        boolean userExists = true;
        List<String> permissions = List.of("retrieval:execute");
        List<AclEntry> acl = List.of();

        @Override
        public Optional<String> findUserStatus(long userId) {
            return Optional.ofNullable(userStatus);
        }

        @Override
        public List<String> listEffectivePermissions(long tenantId, long userId) {
            return permissions;
        }

        @Override
        public List<AclEntry> listAcl(long tenantId, String resourceType, String resourceId) {
            return acl;
        }

        @Override
        public Optional<Long> findAuthEpoch(long userId) {
            return userExists ? Optional.of(authEpoch) : Optional.empty();
        }
    }

    private static AuthorizationCheckService service(FakeCheckRepo repo) {
        DelegationVerifier verifier = new DelegationVerifier(new StubTokenService(), new FakeDelegationRepo());
        return new AuthorizationCheckService(verifier, repo);
    }

    private static AuthorizationCheckService.CheckContext ctx(String action, long epoch) {
        return new AuthorizationCheckService.CheckContext(
                100001L, 100002L, 100004L, MANIFEST, DelegationVerifier.EXPECTED_AUDIENCE,
                epoch, action, "knowledge_base", "300001");
    }

    @Test
    void 权限与范围命中时ALLOW() {
        AuthorizationResult result = service(new FakeCheckRepo())
                .check(TOKEN, ctx("rag.retrieve", 12L), NOW);
        assertTrue(result.isAllowed());
        assertEquals(AuthorizationStatus.AUTHORIZED, result.authorizationStatus());
        assertEquals(ReasonCode.AUTHORIZATION_VALID, result.reasonCode());
    }

    @Test
    void 无有效权限时DENY() {
        FakeCheckRepo repo = new FakeCheckRepo();
        repo.permissions = List.of("model:use");
        AuthorizationResult result = service(repo).check(TOKEN, ctx("rag.retrieve", 12L), NOW);
        assertFalse(result.isAllowed());
        assertEquals(AuthorizationStatus.DENIED, result.authorizationStatus());
        assertEquals(ReasonCode.PERMISSION_DENIED, result.reasonCode());
    }

    @Test
    void 资源ACL显式DENY优先于权限() {
        FakeCheckRepo repo = new FakeCheckRepo();
        repo.acl = List.of(new AclEntry("knowledge_base", "300001", 100001L,
                AclEntry.AclSubjectType.USER, 100002L, "retrieval:execute",
                AclEntry.AclEffect.DENY, AclEntry.AclStatus.ACTIVE, null, null));
        AuthorizationResult result = service(repo).check(TOKEN, ctx("rag.retrieve", 12L), NOW);
        assertFalse(result.isAllowed());
        assertEquals(ReasonCode.RESOURCE_SCOPE_DENIED, result.reasonCode());
    }

    @Test
    void epoch不一致返回STALE() {
        FakeCheckRepo repo = new FakeCheckRepo();
        repo.authEpoch = 13L;
        AuthorizationResult result = service(repo).check(TOKEN, ctx("rag.retrieve", 13L), NOW);
        assertFalse(result.isAllowed());
        assertEquals(AuthorizationStatus.STALE, result.authorizationStatus());
        assertEquals(13L, result.authEpoch());
    }

    @Test
    void 用户停用返回AUTHENTICATION_REQUIRED() {
        FakeCheckRepo repo = new FakeCheckRepo();
        repo.userStatus = "DISABLED";
        AuthorizationResult result = service(repo).check(TOKEN, ctx("rag.retrieve", 12L), NOW);
        assertFalse(result.isAllowed());
        assertEquals(ReasonCode.AUTHENTICATION_REQUIRED, result.reasonCode());
    }

    @Test
    void 未登记委派动作返回ACTION_NOT_REGISTERED() {
        FakeCheckRepo repo = new FakeCheckRepo();
        // memory.read 在委派动作枚举中存在且 Delegation 范围覆盖，但权限码映射未登记
        //（种子权限目录无 memory 权限码，AUTH-SPEC §14/§15 未列）→ ACTION_NOT_REGISTERED
        DelegationVerifier verifier = new DelegationVerifier(
                new StubTokenService("memory.read", "memory", "60001"), new FakeDelegationRepo());
        AuthorizationCheckService svc = new AuthorizationCheckService(verifier, repo);
        AuthorizationCheckService.CheckContext c = new AuthorizationCheckService.CheckContext(
                100001L, 100002L, 100004L, MANIFEST, DelegationVerifier.EXPECTED_AUDIENCE,
                12L, "memory.read", "memory", "60001");
        AuthorizationResult result = svc.check(TOKEN, c, NOW);
        assertFalse(result.isAllowed());
        assertEquals(ReasonCode.ACTION_NOT_REGISTERED, result.reasonCode());
    }

    @Test
    void tool调用映射到tool执行权限() {
        FakeCheckRepo repo = new FakeCheckRepo();
        repo.permissions = List.of("tool:execute");
        DelegationVerifier verifier = new DelegationVerifier(
                new StubTokenService("tool.invoke", "tool", "50002"), new FakeDelegationRepo());
        AuthorizationCheckService svc = new AuthorizationCheckService(verifier, repo);
        AuthorizationCheckService.CheckContext c = new AuthorizationCheckService.CheckContext(
                100001L, 100002L, 100004L, MANIFEST, DelegationVerifier.EXPECTED_AUDIENCE,
                12L, "tool.invoke", "tool", "50002");
        AuthorizationResult result = svc.check(TOKEN, c, NOW);
        assertTrue(result.isAllowed());
        assertEquals(ReasonCode.AUTHORIZATION_VALID, result.reasonCode());
    }

    @Test
    void Delegation范围不覆盖时抛403() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(new FakeCheckRepo()).check(TOKEN, ctx("model.invoke", 12L), NOW));
        assertEquals(ErrorCode.DELEGATION_SCOPE_EXCEEDED, ex.code());
    }

    @Test
    void 用户不存在返回AUTHENTICATION_REQUIRED() {
        FakeCheckRepo repo = new FakeCheckRepo();
        repo.userExists = false;
        AuthorizationResult result = service(repo).check(TOKEN, ctx("rag.retrieve", 12L), NOW);
        assertFalse(result.isAllowed());
        assertEquals(ReasonCode.AUTHENTICATION_REQUIRED, result.reasonCode());
    }
}