package com.example.platform.security.application;

import java.util.Set;

/**
 * 登录成功结果（/auth/login 响应 data）。
 *
 * <p>契约：{data:{accessToken, refreshToken, user:{userId, tenantId, roles}}}。
 * refreshToken 为占位（M1.2 尚未实现 refresh 轮换；显式返回空串以避免前端误用）。
 */
public record LoginResult(
        String accessToken,
        String refreshToken,
        long expiresInSeconds,
        UserView user) {

    public record UserView(
            String userId,
            String tenantId,
            Set<String> roles,
            Set<String> permissions,
            long authEpoch,
            long authorizationEpoch) {
    }
}