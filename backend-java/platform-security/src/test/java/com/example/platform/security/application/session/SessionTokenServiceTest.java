package com.example.platform.security.application.session;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.AccessTokenClaims;
import com.example.platform.security.domain.AccessTokenService;
import com.example.platform.security.domain.Membership;
import com.example.platform.security.domain.RoleAssignment;
import com.example.platform.security.domain.SecurityRepository;
import com.example.platform.security.domain.UserAccount;
import com.example.platform.security.domain.session.SessionRepository;
import com.example.platform.security.domain.session.SessionTokenCodec;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SessionTokenService 单元测试（DB-002 §4/§5）。
 *
 * <p>覆盖：登录建会话 + refresh；刷新轮换（旧 token → CONSUMED，新 token 同族）；
 * 重放检测（已 CONSUMED token 再次提交 → 撤销整族 + 撤销会话 → 401）；
 * 过期/空 token/会话不可用 → 401；并发 CAS 失败 → 重放处理。
 */
class SessionTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final long TENANT = 100001L;
    private static final long USER = 100002L;

    /** 内存版会话仓储（含 hash → tokenId 索引）。 */
    private static final class FakeSessionRepo implements SessionRepository {
        final Map<Long, SessionRecord> sessions = new LinkedHashMap<>();
        final Map<Long, RefreshTokenRecord> tokens = new LinkedHashMap<>();
        final Map<String, Long> hashIndex = new LinkedHashMap<>();
        final Map<Long, Long> parentOf = new LinkedHashMap<>();
        long sessionSeq = 1;
        long tokenSeq = 1;
        boolean casSucceeds = true;
        int familyRevokeCount;
        int sessionTokenRevokeCount;
        int sessionRevokeCount;

        @Override
        public long insertSession(SessionInsert insertion) {
            long id = sessionSeq++;
            sessions.put(id, new SessionRecord(id, insertion.tenantId(), insertion.userId(),
                    insertion.sessionKey(), "ACTIVE", insertion.expiresAt()));
            return id;
        }

        @Override
        public Optional<SessionRecord> findSessionByKey(UUID sessionKey) {
            return sessions.values().stream().filter(s -> s.sessionKey().equals(sessionKey)).findFirst();
        }

        @Override
        public Optional<SessionRecord> findSessionById(long tenantId, long sessionId) {
            return Optional.ofNullable(sessions.get(sessionId));
        }

        @Override
        public int revokeSession(long tenantId, long sessionId, String reason) {
            sessionRevokeCount++;
            SessionRecord old = sessions.get(sessionId);
            if (old != null) {
                sessions.put(sessionId, new SessionRecord(old.id(), old.tenantId(), old.userId(),
                        old.sessionKey(), "REVOKED", old.expiresAt()));
            }
            return 1;
        }

        @Override
        public int revokeSessionTokens(long tenantId, long sessionId) {
            sessionTokenRevokeCount++;
            return 1;
        }

        @Override
        public int touchSessionActive(long tenantId, long sessionId) {
            return 1;
        }

        @Override
        public long insertRefreshToken(RefreshTokenInsert insertion) {
            long id = tokenSeq++;
            tokens.put(id, new RefreshTokenRecord(id, insertion.tenantId(), insertion.sessionId(),
                    insertion.familyKey(), "ACTIVE", insertion.expiresAt()));
            hashIndex.put(HexFormat.of().formatHex(insertion.tokenHash()), id);
            parentOf.put(id, insertion.parentTokenId());
            return id;
        }

        @Override
        public Optional<RefreshTokenRecord> lockRefreshToken(long tenantId, byte[] tokenHash) {
            return lockRefreshTokenByHash(tokenHash);
        }

        @Override
        public Optional<RefreshTokenRecord> lockRefreshTokenByHash(byte[] tokenHash) {
            Long id = hashIndex.get(HexFormat.of().formatHex(tokenHash));
            return Optional.ofNullable(id == null ? null : tokens.get(id));
        }

        @Override
        public int consumeRefreshToken(long tenantId, long tokenId) {
            if (!casSucceeds) {
                return 0;
            }
            RefreshTokenRecord old = tokens.get(tokenId);
            if (old == null || !old.active()) {
                return 0;
            }
            tokens.put(tokenId, new RefreshTokenRecord(old.id(), old.tenantId(), old.sessionId(),
                    old.familyKey(), "CONSUMED", old.expiresAt()));
            return 1;
        }

        @Override
        public int revokeFamily(long tenantId, UUID familyKey) {
            familyRevokeCount++;
            return 1;
        }
    }

    private static final class FakeSecurityRepo implements SecurityRepository {
        @Override
        public Optional<UserAccount> findUserByUsername(String username) {
            return Optional.empty();
        }

        @Override
        public Optional<UserAccount> findUserById(long userId) {
            return Optional.of(new UserAccount(userId, "alice", "ACTIVE", 3L, "h"));
        }

        @Override
        public List<Membership> listMemberships(long userId) {
            return List.of(new Membership(TENANT, "acme", "ACTIVE", "ACTIVE", 12L));
        }

        @Override
        public List<RoleAssignment> listRoles(long tenantId, long userId) {
            return List.of(new RoleAssignment(11L, "TENANT_ADMIN"));
        }

        @Override
        public List<String> listPermissions(long tenantId, List<Long> roleIds) {
            return List.of("tenant:view", "agent:execute");
        }

        @Override
        public void touchLastLogin(long userId) {
        }

        @Override
        public Optional<Long> findAuthEpoch(long userId) {
            return Optional.of(3L);
        }
    }

    private static final AccessTokenService TOKENS = new AccessTokenService() {
        @Override
        public String issue(AccessTokenClaims claims) {
            return "access-" + claims.userId() + "-" + claims.tenantId();
        }

        @Override
        public AccessTokenClaims verify(String token) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long accessTokenTtlSeconds() {
            return 1800;
        }
    };

    private static SessionTokenService service(FakeSessionRepo repo) {
        return new SessionTokenService(repo, new FakeSecurityRepo(), TOKENS, CLOCK);
    }

    @Test
    void 创建会话并签发RefreshToken() {
        FakeSessionRepo repo = new FakeSessionRepo();
        SessionTokenService.IssuedSession session = service(repo).createSession(
                TENANT, USER, 3L, 12L, "PASSWORD");
        assertTrue(session.refreshToken().length() > 20);
        assertEquals(1, repo.sessions.size());
        assertEquals(1, repo.tokens.size());
        assertEquals("ACTIVE", repo.sessions.get(1L).status());
        assertTrue(repo.tokens.get(1L).expiresAt().isAfter(NOW));
    }

    @Test
    void 空或未知RefreshToken返回401() {
        SessionTokenService svc = service(new FakeSessionRepo());
        PlatformException blank = assertThrows(PlatformException.class, () -> svc.refresh(""));
        assertEquals(ErrorCode.UNAUTHORIZED, blank.code());
        PlatformException unknown = assertThrows(PlatformException.class,
                () -> svc.refresh("unknown-token"));
        assertEquals(ErrorCode.UNAUTHORIZED, unknown.code());
    }

    @Test
    void 刷新轮换旧令牌被消费新令牌同族() {
        FakeSessionRepo repo = new FakeSessionRepo();
        SessionTokenService svc = service(repo);
        SessionTokenService.IssuedSession issued = svc.createSession(TENANT, USER, 3L, 12L, "PASSWORD");

        SessionTokenService.RefreshResult result = svc.refresh(issued.refreshToken());
        assertEquals("access-100002-100001", result.accessToken());
        assertNotEquals(issued.refreshToken(), result.refreshToken());
        assertEquals("CONSUMED", repo.tokens.get(1L).status());
        assertEquals(2, repo.tokens.size(), "应新增一枚 refresh token");
        assertEquals(repo.tokens.get(1L).familyKey(), repo.tokens.get(2L).familyKey(),
                "新令牌必须同 family_key");
        assertEquals(1L, repo.parentOf.get(2L), "新令牌 parent_token_id 指向旧令牌");
        assertEquals(100002L, result.userId());
        assertEquals(100001L, result.tenantId());
        assertTrue(result.roles().contains("TENANT_ADMIN"));
        assertTrue(result.permissions().contains("agent:execute"));
    }

    @Test
    void 重放已消费令牌撤销整族与会话() {
        FakeSessionRepo repo = new FakeSessionRepo();
        SessionTokenService svc = service(repo);
        SessionTokenService.IssuedSession issued = svc.createSession(TENANT, USER, 3L, 12L, "PASSWORD");
        svc.refresh(issued.refreshToken());

        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.refresh(issued.refreshToken()));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.code());
        assertEquals(1, repo.familyRevokeCount, "应撤销整族");
        assertEquals(1, repo.sessionTokenRevokeCount);
        assertEquals(1, repo.sessionRevokeCount, "应撤销会话");
    }

    @Test
    void 过期令牌返回401() {
        FakeSessionRepo repo = new FakeSessionRepo();
        SessionTokenService svc = service(repo);
        // 绕过 createSession，直接构造过期 token
        String raw = "plain-refresh-expired";
        UUID family = UUID.randomUUID();
        repo.sessions.put(1L, new SessionRepository.SessionRecord(1L, TENANT, USER,
                UUID.randomUUID(), "ACTIVE", NOW.plusSeconds(3600)));
        repo.tokens.put(1L, new SessionRepository.RefreshTokenRecord(1L, TENANT, 1L, family,
                "ACTIVE", NOW.minusSeconds(1)));
        repo.hashIndex.put(HexFormat.of().formatHex(SessionTokenCodec.sha256(raw)), 1L);

        PlatformException ex = assertThrows(PlatformException.class, () -> svc.refresh(raw));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.code());
    }

    @Test
    void 会话被撤销后刷新返回401() {
        FakeSessionRepo repo = new FakeSessionRepo();
        SessionTokenService svc = service(repo);
        String raw = "plain-refresh-revoked-session";
        repo.sessions.put(1L, new SessionRepository.SessionRecord(1L, TENANT, USER,
                UUID.randomUUID(), "REVOKED", NOW.plusSeconds(3600)));
        repo.tokens.put(1L, new SessionRepository.RefreshTokenRecord(1L, TENANT, 1L,
                UUID.randomUUID(), "ACTIVE", NOW.plusSeconds(3600)));
        repo.hashIndex.put(HexFormat.of().formatHex(SessionTokenCodec.sha256(raw)), 1L);

        PlatformException ex = assertThrows(PlatformException.class, () -> svc.refresh(raw));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.code());
    }

    @Test
    void 并发CAS失败按重放处理() {
        FakeSessionRepo repo = new FakeSessionRepo();
        SessionTokenService svc = service(repo);
        SessionTokenService.IssuedSession issued = svc.createSession(TENANT, USER, 3L, 12L, "PASSWORD");
        repo.casSucceeds = false;

        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.refresh(issued.refreshToken()));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.code());
        assertEquals(1, repo.familyRevokeCount);
    }
}