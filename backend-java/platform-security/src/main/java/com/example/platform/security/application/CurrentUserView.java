package com.example.platform.security.application;

import java.util.Set;

/**
 * 当前用户视图（/auth/me 响应 data）。
 *
 * <p>契约真源：contracts/openapi/java-platform/public-v1.yaml /auth/me：
 * userId/tenantId/roles/permissions/authEpoch/authorizationEpoch。
 */
public record CurrentUserView(
        String userId,
        String tenantId,
        Set<String> roles,
        Set<String> permissions,
        long authEpoch,
        long authorizationEpoch) {
}