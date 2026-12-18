package com.example.platform.security.application;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.AccessTokenClaims;
import com.example.platform.security.domain.AccessTokenService;
import com.example.platform.security.domain.Membership;
import com.example.platform.security.domain.PasswordHasher;
import com.example.platform.security.domain.RoleAssignment;
import com.example.platform.security.domain.SecurityPrincipal;
import com.example.platform.security.domain.SecurityRepository;
import com.example.platform.security.domain.UserAccount;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 登录认证用例测试（AuthenticationService）。
 *
 * <p>覆盖：正确凭据登录（令牌 + 角色 + 权限 + epoch）、密码错误/用户不存在 → 401、
 * 停用用户 → 401、非成员租户 → 403、多租户未指定 tenantId → 403、
 * 令牌声明过期 epoch → 主体重新加载失败。
 */
class AuthenticationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T02:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    /** 内存版 SecurityRepository（测试替身）。 */
    private static final class FakeRepo implements SecurityRepository {
        UserAccount user;
        List<Membership> memberships = new ArrayList<>();
        List<RoleAssignment> roles = new ArrayList<>();
        List<String> permissions = new ArrayList<>();
        long lastLoginUser;

        @Override
        public Optional<UserAccount> findUserByUsername(String username) {
            return user != null && user.username().equalsIgnoreCase(username)
                    ? Optional.of(user) : Optional.empty();
        }

        @Override
        public Optional<UserAccount> findUserById(long userId) {
            return user != null && user.userId() == userId ? Optional.of(user) : Optional.empty();
        }

        @Override
        public List<Membership> listMemberships(long userId) {
            return memberships;
        }

        @Override
        public List<RoleAssignment> listRoles(long tenantId, long userId) {
            return roles;
        }

        @Override
        public List<String> listPermissions(long tenantId, List<Long> roleIds) {
            return permissions;
        }

        @Override
        public void touchLastLogin(long userId) {
            lastLoginUser = userId;
        }

        @Override
        public Optional<Long> findAuthEpoch(long userId) {
            return user != null && user.userId() == userId ? Optional.of(user.authEpoch())
                    : Optional.empty();
        }
    }

    private static final PasswordHasher HASHER = new PasswordHasher() {
        @Override
        public boolean matches(String rawPassword, String passwordHash) {
            return ("hash:" + rawPassword).equals(passwordHash);
        }

        @Override
        public String hash(String rawPassword) {
            return "hash:" + rawPassword;
        }
    };

    private static final AccessTokenService TOKENS = new AccessTokenService() {
        @Override
        public String issue(AccessTokenClaims claims) {
            return "token-" + claims.userId() + "-" + claims.tenantId();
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

    private static FakeRepo repo() {
        FakeRepo repo = new FakeRepo();
        repo.user = new UserAccount(100L, "alice", "ACTIVE", 3L, "hash:secret");
        repo.memberships.add(new Membership(7L, "acme-a", "ACTIVE", "ACTIVE", 12L));
        repo.roles.add(new RoleAssignment(11L, "TENANT_ADMIN"));
        repo.permissions.add("tenant:view");
        repo.permissions.add("tenant:update");
        return repo;
    }

    @Test
    void 正确凭据登录返回令牌与权限() {
        FakeRepo repo = repo();
        var service = new AuthenticationService(repo, HASHER, TOKENS, CLOCK);

        LoginResult result = service.login("alice", "secret", null);

        assertEquals("token-100-7", result.accessToken());
        assertEquals(100L, repo.lastLoginUser);
        assertEquals("100", result.user().userId());
        assertEquals("7", result.user().tenantId());
        assertEquals(Set.of("TENANT_ADMIN"), result.user().roles());
        assertEquals(Set.of("tenant:view", "tenant:update"), result.user().permissions());
        assertEquals(3, result.user().authEpoch());
        assertEquals(12, result.user().authorizationEpoch());
    }

    @Test
    void 密码错误与用户不存在均为401() {
        FakeRepo repo = repo();
        var service = new AuthenticationService(repo, HASHER, TOKENS, CLOCK);

        PlatformException wrongPass = assertThrows(PlatformException.class,
                () -> service.login("alice", "wrong", null));
        assertEquals(ErrorCode.UNAUTHORIZED, wrongPass.code());
        assertEquals(401, wrongPass.httpStatus());

        PlatformException noUser = assertThrows(PlatformException.class,
                () -> service.login("nobody", "secret", null));
        assertEquals(ErrorCode.UNAUTHORIZED, noUser.code());
    }

    @Test
    void 停用用户登录被拒() {
        FakeRepo repo = repo();
        repo.user = new UserAccount(100L, "alice", "DISABLED", 3L, "hash:secret");
        var service = new AuthenticationService(repo, HASHER, TOKENS, CLOCK);

        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.login("alice", "secret", null));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.code());
    }

    @Test
    void 非成员租户被拒为403() {
        FakeRepo repo = repo();
        var service = new AuthenticationService(repo, HASHER, TOKENS, CLOCK);

        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.login("alice", "secret", 999L));
        assertEquals(ErrorCode.ACCESS_DENIED, ex.code());
        assertEquals(403, ex.httpStatus());
    }

    @Test
    void 多租户未指定tenantId被拒() {
        FakeRepo repo = repo();
        repo.memberships.add(new Membership(8L, "acme-b", "ACTIVE", "ACTIVE", 0L));
        var service = new AuthenticationService(repo, HASHER, TOKENS, CLOCK);

        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.login("alice", "secret", null));
        assertEquals(ErrorCode.TENANT_CONTEXT_MISMATCH, ex.code());
    }

    @Test
    void 未激活租户或成员不可登录() {
        FakeRepo repo = new FakeRepo();
        repo.user = new UserAccount(100L, "alice", "ACTIVE", 3L, "hash:secret");
        repo.memberships.add(new Membership(7L, "acme-a", "ACTIVE", "PENDING", 0L));
        var service = new AuthenticationService(repo, HASHER, TOKENS, CLOCK);

        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.login("alice", "secret", null));
        assertEquals(ErrorCode.ACCESS_DENIED, ex.code());
    }

    @Test
    void 令牌epoch过期时主体重新加载失败() {
        FakeRepo repo = repo();
        var service = new AuthenticationService(repo, HASHER, TOKENS, CLOCK);
        AccessTokenClaims stale = new AccessTokenClaims(
                100L, 7L, Set.of("TENANT_ADMIN"), 2, 12, NOW, NOW.plusSeconds(1800));

        assertTrue(service.loadPrincipal(stale).isEmpty(), "authEpoch 变化后旧令牌必须失效");
    }

    @Test
    void 令牌有效时重新加载主体包含角色与权限版本() {
        FakeRepo repo = repo();
        var service = new AuthenticationService(repo, HASHER, TOKENS, CLOCK);
        AccessTokenClaims valid = new AccessTokenClaims(
                100L, 7L, Set.of("TENANT_ADMIN"), 3, 12, NOW, NOW.plusSeconds(1800));

        Optional<SecurityPrincipal> loaded = service.loadPrincipal(valid);
        assertTrue(loaded.isPresent());
        assertEquals(100L, loaded.get().userId());
        assertEquals(7L, loaded.get().tenantId());
        assertEquals(Set.of("TENANT_ADMIN"), loaded.get().roles());
        assertTrue(loaded.get().hasRoleId(11L));
        assertEquals(3, loaded.get().authEpoch());
        assertEquals(12, loaded.get().permissionEpoch());
        assertEquals(Set.of("tenant:view", "tenant:update"), service.permissionsOf(loaded.get()));
    }

    @Test
    void 当前用户视图来自数据库重新计算() {
        FakeRepo repo = repo();
        var service = new AuthenticationService(repo, HASHER, TOKENS, CLOCK);
        SecurityPrincipal principal = new SecurityPrincipal(
                100L, 7L, Set.of("TENANT_ADMIN"), Set.of(11L), 3, 12);

        CurrentUserView view = service.currentUser(principal);
        assertNotNull(view);
        assertEquals("100", view.userId());
        assertEquals("7", view.tenantId());
        assertEquals(Set.of("tenant:view", "tenant:update"), view.permissions());
    }
}