package com.example.platform.security.domain;

/**
 * 授权状态（AUTH-SPEC-001 / CONTRACT-003 §9.6）。
 *
 * <p>契约真源：contracts/security/authorization-check-response.schema.json（SC-004）的
 * {@code authorizationStatus} 字段。与 {@link AuthorizationDecision} 是两个维度：
 * decision 回答「这次动作允不允许」，status 回答「授权处于什么状态」。
 */
public enum AuthorizationStatus {
    AUTHORIZED,
    DENIED,
    REVOKED,
    EXPIRED,
    STALE
}