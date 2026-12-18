package com.example.platform.security.api;

/**
 * 登录/当前用户的响应 DTO（id 为十进制字符串）。
 */
public final class AuthResponse {

    private AuthResponse() {
    }

    /** /auth/login 响应 data。 */
    public record LoginData(
            String accessToken,
            String refreshToken,
            long expiresIn,
            UserData user) {
    }

    /** 用户信息（登录响应 user 与 /auth/me 复用字段）。 */
    public record UserData(
            String userId,
            String tenantId,
            java.util.Set<String> roles,
            java.util.Set<String> permissions,
            long authEpoch,
            long authorizationEpoch) {
    }
}