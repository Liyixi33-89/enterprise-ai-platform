package com.example.platform.security.domain.delegation;

import java.util.List;
import java.util.Set;

/**
 * Delegation 逻辑 Claims（字段对齐 contracts/security/delegation.schema.json）。
 *
 * <p>设计依据：CONTRACT-003 §4.3；ADR-206 §8.1。字段命名采用 camelCase（契约唯一命名，
 * Token 内部 snake_case 映射由基础设施层负责，DEC-AUTH-002）。
 *
 * <p>⚠️ 交叉约束（contracts 语义规则）：
 * <ul>
 *   <li>{@code sub == userId}；</li>
 *   <li>{@code exp > iat}（Unix NumericDate，秒）；</li>
 *   <li>{@code resourceScopes[*].actions ⊆ allowedActions}；</li>
 *   <li>{@code allowedActions} 非空且不含通配。</li>
 * </ul>
 */
public record DelegationClaims(
        String iss,
        String aud,
        String sub,
        long tenantId,
        long userId,
        long runId,
        String manifestHash,
        Set<String> allowedActions,
        List<ResourceScope> resourceScopes,
        long authEpoch,
        long iat,
        long exp,
        String jti) {

    public DelegationClaims {
        if (iss == null || iss.isBlank()) {
            throw new IllegalArgumentException("iss must not be blank");
        }
        if (aud == null || aud.isBlank()) {
            throw new IllegalArgumentException("aud must not be blank");
        }
        if (sub == null || sub.isBlank()) {
            throw new IllegalArgumentException("sub must not be blank");
        }
        if (tenantId <= 0 || userId <= 0 || runId <= 0) {
            throw new IllegalArgumentException("tenantId/userId/runId must be > 0");
        }
        if (manifestHash == null || !manifestHash.matches("^[0-9a-f]{64}$")) {
            throw new IllegalArgumentException("manifestHash must be 64 lowercase hex");
        }
        if (allowedActions == null || allowedActions.isEmpty()
                || allowedActions.contains("*")) {
            throw new IllegalArgumentException("allowedActions must be non-empty without wildcard");
        }
        if (resourceScopes == null || resourceScopes.isEmpty()) {
            throw new IllegalArgumentException("resourceScopes must not be empty");
        }
        for (ResourceScope scope : resourceScopes) {
            for (String action : scope.actions()) {
                if (!allowedActions.contains(action)) {
                    throw new IllegalArgumentException(
                            "resourceScopes action not subset of allowedActions: " + action);
                }
            }
        }
        if (!sub.equals(String.valueOf(userId))) {
            throw new IllegalArgumentException("sub must equal userId");
        }
        if (exp <= iat) {
            throw new IllegalArgumentException("exp must be after iat");
        }
        if (jti == null || jti.isBlank()) {
            throw new IllegalArgumentException("jti must not be blank");
        }
        allowedActions = Set.copyOf(allowedActions);
        resourceScopes = List.copyOf(resourceScopes);
    }

    /** 是否存在覆盖 (resourceType, resourceId, action) 的范围。 */
    public boolean scopeCovers(String resourceType, String resourceId, String action) {
        return resourceScopes.stream()
                .anyMatch(scope -> scope.covers(resourceType, resourceId, action));
    }
}