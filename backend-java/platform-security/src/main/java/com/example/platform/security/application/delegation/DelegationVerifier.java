package com.example.platform.security.application.delegation;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.delegation.DelegationClaims;
import com.example.platform.security.domain.delegation.DelegationRecord;
import com.example.platform.security.domain.delegation.DelegationRepository;
import com.example.platform.security.domain.delegation.DelegationTokenService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/**
 * Delegation 校验用例（CONTRACT-003 §5/§6/§12；AI-RULE-SEC-003/005/008）。
 *
 * <p>校验流程（默认拒绝，任一不满足即抛 {@link PlatformException}）：
 * <ol>
 *   <li>签名与算法（{@link DelegationTokenService}：不接受 alg:none / HMAC）；</li>
 *   <li>iss 必须为可信 Java Platform Issuer；aud 必须精确匹配目标服务；</li>
 *   <li>exp：当前时间 ≥ exp → 过期（不得当作可重试，SEC-005/008）；</li>
 *   <li>sub == userId（DelegationClaims 构造已约束）；</li>
 *   <li>runId / manifestHash / tenantId / userId 与期望上下文一致；</li>
 *   <li>action ∈ allowedActions 且存在覆盖 (resourceType, resourceId, action) 的 resourceScope；</li>
 *   <li>签发记录存在且未撤销（auth_delegation_issuance.status）；</li>
 *   <li>authEpoch 与当前主体授权版本一致（变化 → 需重新签发 / 403）。</li>
 * </ol>
 */
public final class DelegationVerifier {

    public static final String TRUSTED_ISSUER = "https://platform.internal";
    public static final String EXPECTED_AUDIENCE = "python-ai-engine";

    private final DelegationTokenService tokenService;
    private final DelegationRepository repository;

    public DelegationVerifier(DelegationTokenService tokenService, DelegationRepository repository) {
        this.tokenService = Objects.requireNonNull(tokenService, "tokenService");
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * 完整校验（令牌 → 上下文绑定 → 范围 → 签发记录 → epoch）。
     */
    public DelegationClaims verify(String token, ExpectedContext expected) {
        DelegationClaims claims;
        try {
            claims = tokenService.verify(token);
        } catch (DelegationTokenService.DelegationTokenExpiredException ex) {
            throw new PlatformException(ErrorCode.DELEGATION_EXPIRED, 403, "Delegation expired.");
        } catch (DelegationTokenService.DelegationTokenInvalidException ex) {
            throw new PlatformException(ErrorCode.DELEGATION_INVALID, 403, "Delegation invalid.");
        }

        if (!TRUSTED_ISSUER.equals(claims.iss())) {
            throw new PlatformException(ErrorCode.DELEGATION_INVALID, 403, "Delegation invalid.");
        }
        if (!expected.audience().equals(claims.aud())) {
            throw new PlatformException(ErrorCode.DELEGATION_INVALID, 403, "Delegation invalid.");
        }
        if (tokenService.nowEpochSeconds() >= claims.exp()) {
            // 双保险：即使解析器宽容，也不得放行过期令牌（SEC-005）
            throw new PlatformException(ErrorCode.DELEGATION_EXPIRED, 403, "Delegation expired.");
        }
        if (expected.tenantId() != claims.tenantId()
                || expected.userId() != claims.userId()
                || expected.runId() != claims.runId()
                || !expected.manifestHash().equals(claims.manifestHash())) {
            throw new PlatformException(ErrorCode.DELEGATION_INVALID, 403, "Delegation invalid.");
        }

        // 动作与资源范围（必须同时命中 allowedActions 与 resourceScopes）
        if (!claims.allowedActions().contains(expected.action())
                || !claims.scopeCovers(expected.resourceType(), expected.resourceId(), expected.action())) {
            throw new PlatformException(ErrorCode.DELEGATION_SCOPE_EXCEEDED, 403,
                    "Operation exceeds delegation scope.");
        }

        // 签发记录与撤销状态
        DelegationRecord record = repository.findByJtiHash(sha256(claims.jti()))
                .orElseThrow(() -> new PlatformException(ErrorCode.DELEGATION_INVALID, 403,
                        "Delegation invalid."));
        if (record.revoked()) {
            throw new PlatformException(ErrorCode.SEC_DELEGATION_REVOKED, 403, "Delegation revoked.");
        }
        if (!record.active()) {
            throw new PlatformException(ErrorCode.DELEGATION_EXPIRED, 403, "Delegation expired.");
        }
        if (record.expiresAtEpochSeconds() <= tokenService.nowEpochSeconds()) {
            throw new PlatformException(ErrorCode.DELEGATION_EXPIRED, 403, "Delegation expired.");
        }
        if (record.tenantId() != expected.tenantId() || record.userId() != expected.userId()
                || record.runId() != expected.runId()) {
            throw new PlatformException(ErrorCode.DELEGATION_INVALID, 403, "Delegation invalid.");
        }
        return claims;
    }

    /** 校验 authEpoch 是否与当前主体版本一致（不一致要求重新签发）。 */
    public void requireEpochCurrent(DelegationClaims claims, long currentAuthEpoch) {
        if (claims.authEpoch() != currentAuthEpoch) {
            throw new PlatformException(ErrorCode.SEC_AUTHORIZATION_STALE, 403,
                    "Authorization context is stale.");
        }
    }

    public static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /**
     * 期望上下文（来自服务端已知的 Run/Manifest/用户/租户，**不来自请求体自报**）。
     */
    public record ExpectedContext(
            long tenantId,
            long userId,
            long runId,
            String manifestHash,
            String audience,
            String action,
            String resourceType,
            String resourceId) {
    }
}