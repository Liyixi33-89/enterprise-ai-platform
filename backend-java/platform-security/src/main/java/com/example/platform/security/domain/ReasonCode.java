package com.example.platform.security.domain;

import java.util.Set;

/**
 * 授权判定 reasonCode 词表（17 个，SC-016）。
 *
 * <p>真源：contracts/security/auth-reason-codes.yaml（DEC-API-008）；消费 Schema：
 * contracts/security/authorization-check-response.schema.json（SC-004）。
 *
 * <p>⚠️ 这是「授权判定 reasonCode / 审计 reason_code」词汇表，**不是** HTTP error.code
 * （后者真源为 contracts/errors/error-catalog.yaml）。
 */
public enum ReasonCode {

    AUTHORIZATION_VALID(AuthorizationDecision.ALLOW, Set.of(AuthorizationStatus.AUTHORIZED)),
    AUTHENTICATION_REQUIRED(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.DENIED)),
    TENANT_MISMATCH(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.DENIED)),
    ACTION_NOT_REGISTERED(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.DENIED)),
    ACTION_DISABLED(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.DENIED)),
    PERMISSION_DENIED(AuthorizationDecision.DENY,
            Set.of(AuthorizationStatus.DENIED, AuthorizationStatus.STALE)),
    RESOURCE_SCOPE_DENIED(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.DENIED)),
    RESOURCE_ACCESS_REVOKED(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.REVOKED)),
    POLICY_DENIED(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.DENIED)),
    APPROVAL_REQUIRED(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.DENIED)),
    APPROVAL_INVALID(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.DENIED)),
    APPROVAL_EXPIRED(AuthorizationDecision.DENY,
            Set.of(AuthorizationStatus.EXPIRED, AuthorizationStatus.DENIED)),
    APPROVAL_REPLAYED(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.DENIED)),
    DELEGATION_INVALID(AuthorizationDecision.DENY,
            Set.of(AuthorizationStatus.DENIED, AuthorizationStatus.STALE)),
    DELEGATION_EXPIRED(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.EXPIRED)),
    DELEGATION_SCOPE_MISMATCH(AuthorizationDecision.DENY, Set.of(AuthorizationStatus.DENIED)),
    AUTHORIZATION_UNAVAILABLE(AuthorizationDecision.DENY,
            Set.of(AuthorizationStatus.DENIED, AuthorizationStatus.STALE));

    private final AuthorizationDecision applicableDecision;
    private final Set<AuthorizationStatus> allowedStatuses;

    ReasonCode(AuthorizationDecision applicableDecision, Set<AuthorizationStatus> allowedStatuses) {
        this.applicableDecision = applicableDecision;
        this.allowedStatuses = allowedStatuses;
    }

    public AuthorizationDecision applicableDecision() {
        return applicableDecision;
    }

    public Set<AuthorizationStatus> allowedStatuses() {
        return allowedStatuses;
    }
}