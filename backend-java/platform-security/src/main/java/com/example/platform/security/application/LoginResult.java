package com.example.platform.security.application;

import java.util.Set;

/**
 * 登录成功结果（/auth/login 响应 data）。
 *
 * <p>契约：{data:{accessToken, refreshToken, expiresIn, user:{userId, tenantId, roles, permissions,
 * authEpoch, authorizationEpoch}}}。refreshToken 明文只在此响应中一次性返回（服务端仅存 SHA-256）。
 */
public record LoginResult(
        String accessToken,
        String refreshToken,
        long expiresInSeconds,
        UserView user,
        String sessionKey) {

    public record UserView(
            String userId,
            String tenantId,
            Set<String> roles,
            Set<String> permissions,
            long authEpoch,
            long authorizationEpoch) {
    }
}