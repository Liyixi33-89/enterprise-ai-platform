package com.example.platform.common.identity;

import java.util.Set;

/**
 * 已认证操作者的最小身份视图（跨模块共享的只读契约）。
 *
 * <p>设计依据：ARCH-002 §11.1「认证成功后建立 userId / tenantId / authEpoch /
 * permissionEpoch / principal」；AUTH-SPEC-001「默认拒绝」。
 *
 * <p>为什么放在 common：租户/配置等业务模块需要在 Controller 层拿到「谁在请求」，
 * 但**不得**依赖 platform-security（模块依赖表禁止反向依赖），故以 common 中的
 * 只读接口作为双方共享契约；{@code platform-security} 的 {@code SecurityPrincipal}
 * 实现本接口。
 *
 * <p>⚠️ tenantId 必须来自已验证身份，**不得**来自客户端自报（ARCH-002 §11.1）。
 */
public interface AuthenticatedActor {

    long userId();

    long tenantId();

    Set<String> roles();

    default boolean hasRole(String role) {
        return roles().contains(role);
    }
}