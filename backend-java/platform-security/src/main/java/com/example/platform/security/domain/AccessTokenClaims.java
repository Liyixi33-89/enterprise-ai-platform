package com.example.platform.security.domain;

import java.time.Instant;
import java.util.Set;

/**
 * 访问令牌的载荷（登录签发的短期身份凭证）。
 *
 * <p>设计依据：ARCH-002 §11.1「认证成功后建立 userId / tenantId / authEpoch /
 * permissionEpoch / principal」；契约 /auth/me 返回 userId/tenantId/roles/permissions/
 * authEpoch/authorizationEpoch。
 *
 * <p>⚠️ 令牌中的 tenantId 来自服务端会员关系校验结果，**不来自客户端自报**。
 *
 * @param authorizationEpoch 租户授权版本（sys_tenant.authorization_epoch）
 */
public record AccessTokenClaims(
        long userId,
        long tenantId,
        Set<String> roles,
        long authEpoch,
        long authorizationEpoch,
        Instant issuedAt,
        Instant expiresAt) {

    public AccessTokenClaims {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        if (userId <= 0) {
            throw new IllegalArgumentException("userId must be > 0");
        }
        if (tenantId < 0) {
            throw new IllegalArgumentException("tenantId must be >= 0");
        }
    }
}