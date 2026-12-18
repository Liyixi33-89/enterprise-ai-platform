package com.example.platform.security.application;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.AccessTokenClaims;
import com.example.platform.security.application.session.SessionTokenService;
import com.example.platform.security.domain.AccessTokenService;
import com.example.platform.security.domain.Membership;
import com.example.platform.security.domain.PasswordHasher;
import com.example.platform.security.domain.RoleAssignment;
import com.example.platform.security.domain.SecurityRepository;
import com.example.platform.security.domain.SecurityPrincipal;
import com.example.platform.security.domain.UserAccount;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 登录认证用例（Application 层）。
 *
 * <p>设计依据：ARCH-002 §11.1；PRD-01 PRD01-007（用户状态/租户状态/成员状态）；
 * API契约 §2「/api/v1/auth/login / /api/v1/auth/me」。
 *
 * <p>规则：
 * <ul>
 *   <li>密码错误 / 用户不存在 → 统一 401 UNAUTHORIZED（不泄露存在性）；</li>
 *   <li>用户非 ACTIVE（DISABLED / LOCKED）→ 401；</li>
 *   <li>租户上下文：显式 tenantId 时必须为「用户 ACTIVE 成员 + 租户 ACTIVE」，否则 401/403；
 *       未指定时取唯一可用成员关系；无可用成员关系 → 403 ACCESS_DENIED；</li>
 *   <li>令牌中 tenantId/roles/authEpoch/authorizationEpoch 均来自服务端验证结果。</li>
 * </ul>
 */
public class AuthenticationService {

    private final SecurityRepository repository;
    private final PasswordHasher passwordHasher;
    private final AccessTokenService tokenService;
    private final java.time.Clock clock;
    private final SessionTokenService sessionTokenService;

    public AuthenticationService(SecurityRepository repository,
                                 PasswordHasher passwordHasher,
                                 AccessTokenService tokenService,
                                 java.time.Clock clock) {
        this.repository = repository;
        this.passwordHasher = passwordHasher;
        this.tokenService = tokenService;
        this.clock = clock;
        this.sessionTokenService = null;
    }

    public AuthenticationService(SecurityRepository repository,
                                 PasswordHasher passwordHasher,
                                 AccessTokenService tokenService,
                                 java.time.Clock clock,
                                 SessionTokenService sessionTokenService) {
        this.repository = repository;
        this.passwordHasher = passwordHasher;
        this.tokenService = tokenService;
        this.clock = clock;
        this.sessionTokenService = sessionTokenService;
    }

    public LoginResult login(String username, String password, Long requestedTenantId) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "username and password are required.");
        }
        UserAccount user = repository.findUserByUsername(username.trim())
                .orElseThrow(AuthenticationService::badCredentials);
        if (!user.active() || !passwordHasher.matches(password, user.passwordHash())) {
            throw badCredentials();
        }

        Membership membership = selectMembership(user.userId(), requestedTenantId);
        List<RoleAssignment> roleAssignments = repository.listRoles(membership.tenantId(), user.userId());
        Set<String> roles = new LinkedHashSet<>();
        List<Long> roleIds = roleAssignments.stream().map(RoleAssignment::roleId).toList();
        for (RoleAssignment r : roleAssignments) {
            roles.add(r.code());
        }
        List<String> permissionList = roleIds.isEmpty()
                ? List.of()
                : repository.listPermissions(membership.tenantId(), roleIds);
        Set<String> permissions = new LinkedHashSet<>(permissionList);

        Instant now = clock.instant();
        AccessTokenClaims claims = new AccessTokenClaims(
                user.userId(),
                membership.tenantId(),
                roles,
                user.authEpoch(),
                membership.authorizationEpoch(),
                now,
                now.plusSeconds(tokenService.accessTokenTtlSeconds()));
        String accessToken = tokenService.issue(claims);
        repository.touchLastLogin(user.userId());

        String refreshToken = "";
        String sessionKey = "";
        if (sessionTokenService != null) {
            SessionTokenService.IssuedSession session = sessionTokenService.createSession(
                    membership.tenantId(), user.userId(), user.authEpoch(),
                    membership.authorizationEpoch(), "PASSWORD");
            refreshToken = session.refreshToken();
            sessionKey = session.sessionKey();
        }

        return new LoginResult(
                accessToken,
                refreshToken,
                tokenService.accessTokenTtlSeconds(),
                new LoginResult.UserView(
                        String.valueOf(user.userId()),
                        String.valueOf(membership.tenantId()),
                        Set.copyOf(roles),
                        Set.copyOf(permissions),
                        user.authEpoch(),
                        membership.authorizationEpoch()),
                sessionKey);
    }

    /** 以令牌声明建立当前用户视图（/auth/me；权限从当前 DB 角色重新计算）。 */
    public CurrentUserView currentUser(SecurityPrincipal principal) {
        List<RoleAssignment> roleAssignments = repository.listRoles(principal.tenantId(), principal.userId());
        List<Long> roleIds = roleAssignments.stream().map(RoleAssignment::roleId).toList();
        Set<String> permissions = new LinkedHashSet<>(roleIds.isEmpty()
                ? List.of()
                : repository.listPermissions(principal.tenantId(), roleIds));
        return new CurrentUserView(
                String.valueOf(principal.userId()),
                String.valueOf(principal.tenantId()),
                principal.roles(),
                Set.copyOf(permissions),
                principal.authEpoch(),
                principal.permissionEpoch());
    }

    /** 主体当前权限码集合（每次请求从 DB 重新计算，不信任令牌内角色快照以外的任何自报）。 */
    public Set<String> permissionsOf(SecurityPrincipal principal) {
        List<RoleAssignment> roleAssignments = repository.listRoles(principal.tenantId(), principal.userId());
        List<Long> roleIds = roleAssignments.stream().map(RoleAssignment::roleId).toList();
        if (roleIds.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(repository.listPermissions(principal.tenantId(), roleIds));
    }

    /** 为已认证令牌重新加载主体（每次请求校验用户/成员/租户状态与 epoch）。 */
    public Optional<SecurityPrincipal> loadPrincipal(AccessTokenClaims claims) {
        Optional<UserAccount> userOpt = repository.findUserById(claims.userId());
        if (userOpt.isEmpty() || !userOpt.get().active()) {
            return Optional.empty();
        }
        UserAccount user = userOpt.get();
        if (user.authEpoch() != claims.authEpoch()) {
            return Optional.empty();
        }
        Optional<Membership> membershipOpt = repository.listMemberships(user.userId()).stream()
                .filter(m -> m.tenantId() == claims.tenantId() && m.usable())
                .findFirst();
        if (membershipOpt.isEmpty()) {
            return Optional.empty();
        }
        Membership membership = membershipOpt.get();
        List<RoleAssignment> roleAssignments = repository.listRoles(membership.tenantId(), user.userId());
        Set<Long> roleIds = new LinkedHashSet<>();
        Set<String> roles = new LinkedHashSet<>();
        for (RoleAssignment r : roleAssignments) {
            roleIds.add(r.roleId());
            roles.add(r.code());
        }
        return Optional.of(new SecurityPrincipal(
                user.userId(),
                membership.tenantId(),
                roles,
                roleIds,
                user.authEpoch(),
                membership.authorizationEpoch()));
    }

    private Membership selectMembership(long userId, Long requestedTenantId) {
        List<Membership> memberships = repository.listMemberships(userId).stream()
                .filter(Membership::usable)
                .toList();
        if (requestedTenantId != null) {
            return memberships.stream()
                    .filter(m -> m.tenantId() == requestedTenantId)
                    .findFirst()
                    .orElseThrow(() -> new PlatformException(ErrorCode.ACCESS_DENIED, 403,
                            "Access denied."));
        }
        if (memberships.isEmpty()) {
            throw new PlatformException(ErrorCode.ACCESS_DENIED, 403, "Access denied.");
        }
        if (memberships.size() > 1) {
            throw new PlatformException(ErrorCode.TENANT_CONTEXT_MISMATCH, 403,
                    "Multiple tenants available; specify tenantId.");
        }
        return memberships.get(0);
    }

    private static PlatformException badCredentials() {
        return new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
    }
}