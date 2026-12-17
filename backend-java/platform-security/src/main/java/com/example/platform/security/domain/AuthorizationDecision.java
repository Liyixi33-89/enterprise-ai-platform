package com.example.platform.security.domain;

/**
 * 授权判定结果（AUTH-SPEC-001 §9.4）。
 *
 * <p>契约真源：contracts/security/authorization-check-response.schema.json（SC-004）的
 * {@code decision} 字段。
 */
public enum AuthorizationDecision {
    ALLOW,
    DENY
}