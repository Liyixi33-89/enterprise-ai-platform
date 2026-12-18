package com.example.platform.security.application.delegation;

import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.AclEntry;
import com.example.platform.security.domain.ActionCode;
import com.example.platform.security.domain.AuthorizationCheckRepository;
import com.example.platform.security.domain.AuthorizationPolicy;
import com.example.platform.security.domain.AuthorizationResult;
import com.example.platform.security.domain.AuthorizationStatus;
import com.example.platform.security.domain.ResourceRef;
import com.example.platform.security.domain.SecurityPrincipal;
import com.example.platform.security.domain.ReasonCode;
import com.example.platform.security.domain.delegation.DelegationActionPermissions;
import com.example.platform.security.domain.delegation.DelegationClaims;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 动态授权检查用例（CONTRACT-003 §9；AUTH-SPEC-001 §9.3 判定公式；AI-RULE-SEC-006/007）。
 *
 * <p>判定链（任一不满足 → DENY，默认拒绝）：
 * <ol>
 *   <li>Delegation 校验（签名 / iss / aud / exp / 绑定 / 范围 / 撤销）——由 {@link DelegationVerifier}；</li>
 *   <li>authEpoch：请求/Delegation 携带的 epoch 与当前主体 authEpoch 不同 → STALE（需重新签发）；</li>
 *   <li>用户状态 ACTIVE → 否则 AUTHENTICATION_REQUIRED / DENIED；</li>
 *   <li>动作 → 权限码映射（未登记 → ACTION_NOT_REGISTERED）；</li>
 *   <li>当前权限（角色→权限）与资源 ACL（显式 DENY 优先）→ {@code AuthorizationPolicy}；</li>
 *   <li>全部通过 → ALLOW / AUTHORIZED / AUTHORIZATION_VALID。</li>
 * </ol>
 *
 * <p>⚠️ 服务身份已验证 ≠ 用户已授权：本用例仍以 Delegation 代表的主体做用户级授权判断。
 */
public class AuthorizationCheckService {

    private final DelegationVerifier delegationVerifier;
    private final AuthorizationCheckRepository repository;

    public AuthorizationCheckService(DelegationVerifier delegationVerifier,
                                     AuthorizationCheckRepository repository) {
        this.delegationVerifier = Objects.requireNonNull(delegationVerifier, "delegationVerifier");
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * 动态授权检查。
     *
     * @param token   Delegation 令牌
     * @param request 请求上下文（tenant/user/run/manifest/action/resource/authEpoch）
     * @param now     当前时间
     */
    public AuthorizationResult check(String token, CheckContext request, Instant now) {
        DelegationVerifier.ExpectedContext expected = new DelegationVerifier.ExpectedContext(
                request.tenantId(), request.userId(), request.runId(), request.manifestHash(),
                request.audience(), request.action(), request.resourceType(), request.resourceId());
        DelegationClaims claims = delegationVerifier.verify(token, expected);

        long currentAuthEpoch = repository.findAuthEpoch(request.userId()).orElse(-1L);
        if (currentAuthEpoch < 0) {
            return AuthorizationResult.deny(AuthorizationStatus.DENIED,
                    ReasonCode.AUTHENTICATION_REQUIRED, Math.max(0, request.authEpoch()));
        }
        if (claims.authEpoch() != currentAuthEpoch || request.authEpoch() != currentAuthEpoch) {
            return AuthorizationResult.deny(AuthorizationStatus.STALE, ReasonCode.PERMISSION_DENIED,
                    currentAuthEpoch);
        }
        Optional<String> userStatus = repository.findUserStatus(request.userId());
        if (userStatus.isEmpty() || !"ACTIVE".equals(userStatus.get())) {
            return AuthorizationResult.deny(AuthorizationStatus.DENIED,
                    ReasonCode.AUTHENTICATION_REQUIRED, currentAuthEpoch);
        }

        Optional<String> permissionCode = DelegationActionPermissions.permissionCodeFor(request.action());
        if (permissionCode.isEmpty()) {
            return AuthorizationResult.deny(AuthorizationStatus.DENIED,
                    ReasonCode.ACTION_NOT_REGISTERED, currentAuthEpoch);
        }

        List<String> granted = repository.listEffectivePermissions(request.tenantId(), request.userId());
        List<AclEntry> acl = repository.listAcl(request.tenantId(),
                request.resourceType(), request.resourceId());

        // 用当前权限与 ACL 构造主体（permissionEpoch 与当前一致）
        SecurityPrincipal principal = new SecurityPrincipal(
                request.userId(), request.tenantId(), Set.of(), Set.of(),
                currentAuthEpoch, currentAuthEpoch);
        return AuthorizationPolicy.authorize(
                principal,
                ActionCode.of(permissionCode.get()),
                new ResourceRef(request.resourceType(), request.resourceId(),
                        request.tenantId(), null),
                Set.copyOf(granted),
                acl,
                now,
                currentAuthEpoch);
    }

    /** 授权检查上下文（服务端已验证；tenant/user 不得来自客户端自报）。 */
    public record CheckContext(
            long tenantId,
            long userId,
            long runId,
            String manifestHash,
            String audience,
            long authEpoch,
            String action,
            String resourceType,
            String resourceId) {
    }
}