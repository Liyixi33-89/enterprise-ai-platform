package com.example.platform.security.application.session;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.AccessTokenClaims;
import com.example.platform.security.domain.AccessTokenService;
import com.example.platform.security.domain.Membership;
import com.example.platform.security.domain.RoleAssignment;
import com.example.platform.security.domain.SecurityRepository;
import com.example.platform.security.domain.session.SessionRepository;
import com.example.platform.security.domain.session.SessionTokenCodec;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 会话与 Refresh Token 轮换用例（DB-002 §4/§5；ARCH-002 §11）。
 *
 * <p>协议（/api/v1/auth/login 签发会话 + /api/v1/auth/refresh 轮换）：
 * <ul>
 *   <li>登录：创建 auth_session（ACTIVE，TTL 7 天）+ 插入 auth_refresh_token（ACTIVE，存 SHA-256）；
 *       refresh token 明文只在响应中一次性返回；</li>
 *   <li>刷新：按 token_hash 行锁查找（{@code SELECT ... FOR UPDATE}）→ 校验状态/过期/会话；
 *       原子消费（ACTIVE → CONSUMED）+ 同事务签发新 token（同 family_key，parent_token_id 指向旧）；</li>
 *   <li>重放检测：已 CONSUMED 的 token 再次提交 → 撤销整族 + 撤销会话 + 403（要求重新登录）；</li>
 *   <li>会话过期（expires_at ≤ now）→ 拒绝（401）。</li>
 * </ul>
 *
 * <p>⚠️ 并发刷新由行锁 + CAS（{@code WHERE status='ACTIVE'}）保证只成功一次。
 */
public class SessionTokenService {

    /** 会话 TTL（7 天）。 */
    public static final Duration SESSION_TTL = Duration.ofDays(7);
    /** Refresh Token TTL（与会话一致）。 */
    public static final Duration REFRESH_TOKEN_TTL = Duration.ofDays(7);

    private final SessionRepository sessionRepository;
    private final SecurityRepository securityRepository;
    private final AccessTokenService accessTokenService;
    private final Clock clock;
    /** 撤销整族/会话需独立提交（REQUIRES_NEW）；null 时直接调用（单元测试无 Spring 事务）。 */
    private final org.springframework.transaction.support.TransactionTemplate revokeTxTemplate;

    public SessionTokenService(SessionRepository sessionRepository,
                               SecurityRepository securityRepository,
                               AccessTokenService accessTokenService,
                               Clock clock) {
        this(sessionRepository, securityRepository, accessTokenService, clock, null);
    }

    public SessionTokenService(SessionRepository sessionRepository,
                               SecurityRepository securityRepository,
                               AccessTokenService accessTokenService,
                               Clock clock,
                               org.springframework.transaction.support.TransactionTemplate revokeTxTemplate) {
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "sessionRepository");
        this.securityRepository = Objects.requireNonNull(securityRepository, "securityRepository");
        this.accessTokenService = Objects.requireNonNull(accessTokenService, "accessTokenService");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.revokeTxTemplate = revokeTxTemplate;
    }

    /**
     * 重放处理：撤销整族 + 撤销会话下所有 token + 撤销会话。
     *
     * <p>⚠️ 必须在**独立事务**（REQUIRES_NEW）中提交：调用方随后抛出 401 会让当前事务回滚，
     * 若撤销写在当前事务里会被一并回滚 → 会话仍然有效（安全漏洞）。
     */
    private void revokeForReplay(SessionRepository.RefreshTokenRecord token) {
        Runnable work = () -> {
            sessionRepository.revokeFamily(token.tenantId(), token.familyKey());
            sessionRepository.revokeSessionTokens(token.tenantId(), token.sessionId());
            sessionRepository.revokeSession(token.tenantId(), token.sessionId(), "REFRESH_REPLAY");
        };
        if (revokeTxTemplate == null) {
            work.run();
        } else {
            revokeTxTemplate.executeWithoutResult(status -> work.run());
        }
    }

    /**
     * 登录成功后建立会话并签发 refresh token。
     *
     * @return refreshToken 明文 + sessionKey + 过期时间
     */
    @Transactional
    public IssuedSession createSession(long tenantId, long userId, long authEpoch,
                                       long tenantEpoch, String authMethod) {
        Instant now = clock.instant();
        Instant sessionExpiry = now.plus(SESSION_TTL);
        String sessionKey = java.util.UUID.randomUUID().toString();
        long sessionId = sessionRepository.insertSession(new SessionRepository.SessionInsert(
                tenantId, userId, java.util.UUID.fromString(sessionKey), authMethod,
                authEpoch, tenantEpoch, sessionExpiry));
        String refreshPlaintext = SessionTokenCodec.newTokenPlaintext();
        sessionRepository.insertRefreshToken(new SessionRepository.RefreshTokenInsert(
                tenantId, sessionId, SessionTokenCodec.sha256(refreshPlaintext),
                java.util.UUID.randomUUID(), null, now, now.plus(REFRESH_TOKEN_TTL)));
        return new IssuedSession(sessionKey, refreshPlaintext, sessionExpiry);
    }

    /**
     * 用 refresh token 轮换：原子消费旧 token + 签发新 token + 新 access token。
     *
     * @throws PlatformException 401 UNAUTHORIZED（无效/过期/重放）、403 ACCESS_DENIED（会话/成员不可用）
     */
    @Transactional
    public RefreshResult refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        byte[] tokenHash = SessionTokenCodec.sha256(refreshToken);
        // 行锁查找：需要先知道 tenant_id；token_hash 全局唯一 → 先用不带租户的查询不行，改为按 hash 全表锁
        // （token_hash 有唯一索引；实现上以 hash 查找得到 tenant 后再锁）
        java.util.Optional<SessionRepository.RefreshTokenRecord> found =
                sessionRepository.lockRefreshTokenByHash(tokenHash);
        if (found.isEmpty()) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        SessionRepository.RefreshTokenRecord token = found.get();
        Instant now = clock.instant();

        // 重放检测：已 CONSUMED 的 token 再次提交 → 撤销整族 + 撤销会话（独立事务提交后再抛 401）
        if ("CONSUMED".equals(token.status())) {
            revokeForReplay(token);
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        if (!token.active()) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        if (!token.expiresAt().isAfter(now)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }

        // 会话必须仍 ACTIVE 且未过期
        SessionRepository.SessionRecord session = sessionRepository
                .findSessionById(token.tenantId(), token.sessionId())
                .orElseThrow(() -> new PlatformException(ErrorCode.UNAUTHORIZED, 401,
                        "Authentication required."));
        if (!session.active() || !session.expiresAt().isAfter(now)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }

        // 原子消费旧 token（CAS：仅 ACTIVE → CONSUMED）
        if (sessionRepository.consumeRefreshToken(token.tenantId(), token.id()) != 1) {
            // 并发下另一请求先消费 → 按重放处理（独立事务撤销后再抛 401）
            revokeForReplay(token);
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }

        // 同事务签发新 refresh token（同 family_key，parent 指向旧 token）
        String newRefreshPlaintext = SessionTokenCodec.newTokenPlaintext();
        sessionRepository.insertRefreshToken(new SessionRepository.RefreshTokenInsert(
                token.tenantId(), token.sessionId(), SessionTokenCodec.sha256(newRefreshPlaintext),
                token.familyKey(), token.id(), now, now.plus(REFRESH_TOKEN_TTL)));
        sessionRepository.touchSessionActive(token.tenantId(), token.sessionId());

        // 重新加载主体状态与权限（用户/成员/租户必须仍 ACTIVE）
        Instant accessExpiry = now.plusSeconds(accessTokenService.accessTokenTtlSeconds());
        RebuiltActor actor = rebuildActor(session, now, accessExpiry);
        String accessToken = accessTokenService.issue(actor.claims());
        return new RefreshResult(accessToken, newRefreshPlaintext,
                accessTokenService.accessTokenTtlSeconds(), session.sessionKey().toString(),
                session.userId(), session.tenantId(), actor.roles(), actor.permissions(),
                actor.authEpoch(), actor.authorizationEpoch());
    }

    private RebuiltActor rebuildActor(SessionRepository.SessionRecord session,
                                      Instant now, Instant accessExpiry) {
        long userId = session.userId();
        long tenantId = session.tenantId();
        List<RoleAssignment> roles = securityRepository.listRoles(tenantId, userId);
        Set<String> roleCodes = new LinkedHashSet<>();
        List<Long> roleIds = roles.stream().map(RoleAssignment::roleId).toList();
        for (RoleAssignment r : roles) {
            roleCodes.add(r.code());
        }
        Set<String> permissions = new LinkedHashSet<>(roleIds.isEmpty()
                ? List.of()
                : securityRepository.listPermissions(tenantId, roleIds));
        Optional<Membership> membership = securityRepository.listMemberships(userId).stream()
                .filter(m -> m.tenantId() == tenantId && m.usable())
                .findFirst();
        if (membership.isEmpty()) {
            throw new PlatformException(ErrorCode.ACCESS_DENIED, 403, "Session is no longer valid.");
        }
        long authEpoch = securityRepository.findAuthEpoch(userId).orElse(0L);
        long authorizationEpoch = membership.get().authorizationEpoch();
        AccessTokenClaims claims = new AccessTokenClaims(userId, tenantId, roleCodes, authEpoch,
                authorizationEpoch, now, accessExpiry);
        return new RebuiltActor(claims, Set.copyOf(roleCodes), Set.copyOf(permissions),
                authEpoch, authorizationEpoch);
    }

    private record RebuiltActor(AccessTokenClaims claims, Set<String> roles,
                                Set<String> permissions, long authEpoch,
                                long authorizationEpoch) {
    }

    /** 签发结果（登录）。 */
    public record IssuedSession(String sessionKey, String refreshToken, Instant expiresAt) {
    }

    /** 刷新结果。 */
    public record RefreshResult(String accessToken, String refreshToken, long expiresInSeconds,
                                String sessionKey, long userId, long tenantId,
                                java.util.Set<String> roles, java.util.Set<String> permissions,
                                long authEpoch, long authorizationEpoch) {
    }
}