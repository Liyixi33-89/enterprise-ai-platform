package com.example.platform.security.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 授权判定领域服务测试（AUTH-SPEC-001 §8.4 默认拒绝 / §9.3 判定流程 / SC-004 跨字段约束）。
 */
class AuthorizationPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-17T08:00:00Z");

    private static SecurityPrincipal principal(long userId, long tenantId) {
        return new SecurityPrincipal(userId, tenantId, Set.of("USER"), Set.of(10L), 3, 7);
    }

    private static ResourceRef resource(String type, String id, long tenantId) {
        return new ResourceRef(type, id, tenantId, null);
    }

    @Test
    void 全部通过则允许且reasonCode为AUTHORIZATION_VALID() {
        var result = AuthorizationPolicy.authorize(
                principal(100, 1),
                ActionCode.of("tenant:view"),
                resource("tenant", "1", 1),
                Set.of("tenant:view"),
                List.of(),
                NOW,
                7);
        assertTrue(result.isAllowed());
        assertEquals(AuthorizationDecision.ALLOW, result.decision());
        assertEquals(AuthorizationStatus.AUTHORIZED, result.authorizationStatus());
        assertEquals(ReasonCode.AUTHORIZATION_VALID, result.reasonCode());
        assertEquals(3, result.authEpoch());
    }

    @Test
    void 跨租户访问被拒且reasonCode为TENANT_MISMATCH() {
        var result = AuthorizationPolicy.authorize(
                principal(100, 1),
                ActionCode.of("tenant:view"),
                resource("tenant", "2", 2),
                Set.of("tenant:view"),
                List.of(),
                NOW,
                7);
        assertFalse(result.isAllowed());
        assertEquals(ReasonCode.TENANT_MISMATCH, result.reasonCode());
        assertEquals(AuthorizationStatus.DENIED, result.authorizationStatus());
    }

    @Test
    void 无权限默认拒绝()
    {
        var result = AuthorizationPolicy.authorize(
                principal(100, 1),
                ActionCode.of("tenant:delete"),
                resource("tenant", "1", 1),
                Set.of("tenant:view"),
                List.of(),
                NOW,
                7);
        assertFalse(result.isAllowed());
        assertEquals(ReasonCode.PERMISSION_DENIED, result.reasonCode());
    }

    @Test
    void 权限版本不一致返回STALE而非ALLOW() {
        var result = AuthorizationPolicy.authorize(
                principal(100, 1),
                ActionCode.of("tenant:view"),
                resource("tenant", "1", 1),
                Set.of("tenant:view"),
                List.of(),
                NOW,
                8); // 主体携带 7，服务端当前 8
        assertFalse(result.isAllowed());
        assertEquals(AuthorizationStatus.STALE, result.authorizationStatus());
        assertEquals(ReasonCode.PERMISSION_DENIED, result.reasonCode());
    }

    @Test
    void ACL显式DENY优先于授权集合() {
        var deny = new AclEntry("agent", "200", 1,
                AclEntry.AclSubjectType.USER, 100, "agent:view",
                AclEntry.AclEffect.DENY, AclEntry.AclStatus.ACTIVE, null, null);
        var result = AuthorizationPolicy.authorize(
                principal(100, 1),
                ActionCode.of("agent:view"),
                resource("agent", "200", 1),
                Set.of("agent:view"),
                List.of(deny),
                NOW,
                7);
        assertFalse(result.isAllowed());
        assertEquals(ReasonCode.RESOURCE_SCOPE_DENIED, result.reasonCode());
    }

    @Test
    void ACL_ALLOW可单独授权资源() {
        var allow = new AclEntry("agent", "200", 1,
                AclEntry.AclSubjectType.USER, 100, "agent:view",
                AclEntry.AclEffect.ALLOW, AclEntry.AclStatus.ACTIVE, null, null);
        var result = AuthorizationPolicy.authorize(
                principal(100, 1),
                ActionCode.of("agent:view"),
                resource("agent", "200", 1),
                Set.of(), // 无角色权限
                List.of(allow),
                NOW,
                7);
        assertTrue(result.isAllowed());
    }

    @Test
    void ACL_DISABLED与过期条目视为不存在() {
        var disabled = new AclEntry("agent", "200", 1,
                AclEntry.AclSubjectType.USER, 100, "agent:view",
                AclEntry.AclEffect.DENY, AclEntry.AclStatus.DISABLED, null, null);
        var expired = new AclEntry("agent", "200", 1,
                AclEntry.AclSubjectType.USER, 100, "agent:view",
                AclEntry.AclEffect.DENY, AclEntry.AclStatus.ACTIVE,
                NOW.minusSeconds(3600), NOW.minusSeconds(60));
        var result = AuthorizationPolicy.authorize(
                principal(100, 1),
                ActionCode.of("agent:view"),
                resource("agent", "200", 1),
                Set.of("agent:view"),
                List.of(disabled, expired),
                NOW,
                7);
        assertTrue(result.isAllowed(), "DISABLED/过期 ACL 不应拦截");
    }

    @Test
    void ACL_ROLE主体按roleIds匹配() {
        var allow = new AclEntry("agent", "200", 1,
                AclEntry.AclSubjectType.ROLE, 10L, "agent:view",
                AclEntry.AclEffect.ALLOW, AclEntry.AclStatus.ACTIVE, null, null);
        var result = AuthorizationPolicy.authorize(
                principal(100, 1),
                ActionCode.of("agent:view"),
                resource("agent", "200", 1),
                Set.of(),
                List.of(allow),
                NOW,
                7);
        assertTrue(result.isAllowed());
    }

    @Test
    void 跨租户ACL条目不生效() {
        var allow = new AclEntry("agent", "200", 2, // 别租户
                AclEntry.AclSubjectType.USER, 100, "agent:view",
                AclEntry.AclEffect.ALLOW, AclEntry.AclStatus.ACTIVE, null, null);
        var result = AuthorizationPolicy.authorize(
                principal(100, 1),
                ActionCode.of("agent:view"),
                resource("agent", "200", 1),
                Set.of(),
                List.of(allow),
                NOW,
                7);
        assertFalse(result.isAllowed());
        assertEquals(ReasonCode.PERMISSION_DENIED, result.reasonCode());
    }

    @Test
    void 结果类型强制SC004跨字段约束() {
        // ALLOW + AUTHORIZED + AUTHORIZATION_VALID 合法
        AuthorizationResult.allow(1);
        // DENY 不允许配 AUTHORIZED / AUTHORIZATION_VALID
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AuthorizationResult(AuthorizationDecision.DENY,
                        AuthorizationStatus.DENIED, ReasonCode.AUTHORIZATION_VALID, 1));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AuthorizationResult(AuthorizationDecision.DENY,
                        AuthorizationStatus.AUTHORIZED, ReasonCode.PERMISSION_DENIED, 1));
    }
}