package com.example.platform.security.domain;

import java.util.Objects;

/**
 * 授权判定结果（对应 SC-004 AuthorizationCheckResponse 的核心字段）。
 *
 * <p>契约真源：contracts/security/authorization-check-response.schema.json（SC-004）。
 * 字段约束（schema allOf）：
 * <ul>
 *   <li>decision=ALLOW 必须配 authorizationStatus=AUTHORIZED 且 reasonCode=AUTHORIZATION_VALID；</li>
 *   <li>decision=DENY 不得配 AUTHORIZED 或 AUTHORIZATION_VALID。</li>
 * </ul>
 *
 * <p>⚠️ {@code INDETERMINATE} 不能默认转换成 {@code ALLOW}（AUTH-SPEC-001 §9.4）。
 */
public record AuthorizationResult(
        AuthorizationDecision decision,
        AuthorizationStatus authorizationStatus,
        ReasonCode reasonCode,
        long authEpoch) {

    public AuthorizationResult {
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(authorizationStatus, "authorizationStatus");
        Objects.requireNonNull(reasonCode, "reasonCode");
        if (authEpoch < 0) {
            throw new IllegalArgumentException("authEpoch must be >= 0");
        }
        if (reasonCode.applicableDecision() != decision) {
            throw new IllegalArgumentException(
                    "reasonCode " + reasonCode + " 不适用于 decision=" + decision);
        }
        if (!reasonCode.allowedStatuses().contains(authorizationStatus)) {
            throw new IllegalArgumentException(
                    "authorizationStatus " + authorizationStatus + " 不允许配 reasonCode " + reasonCode);
        }
    }

    public static AuthorizationResult allow(long authEpoch) {
        return new AuthorizationResult(
                AuthorizationDecision.ALLOW, AuthorizationStatus.AUTHORIZED,
                ReasonCode.AUTHORIZATION_VALID, authEpoch);
    }

    public static AuthorizationResult deny(AuthorizationStatus status, ReasonCode reasonCode, long authEpoch) {
        return new AuthorizationResult(AuthorizationDecision.DENY, status, reasonCode, authEpoch);
    }

    public static AuthorizationResult deny(ReasonCode reasonCode, long authEpoch) {
        return deny(AuthorizationStatus.DENIED, reasonCode, authEpoch);
    }

    public boolean isAllowed() {
        return decision == AuthorizationDecision.ALLOW;
    }
}