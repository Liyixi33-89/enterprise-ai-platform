package com.example.platform.security.domain;

import java.util.Objects;

/**
 * 资源引用（授权判定的对象）。
 *
 * <p>设计依据：ARCH-002 §7.3「资源 ID 只能用于定位，不能证明访问权限」；
 * 资源总是带 tenantId —— 跨租户访问必须被拒。
 *
 * @param resourceType 资源类型（如 {@code tenant} / {@code agent} / {@code document}）
 * @param resourceId   资源 ID（十进制字符串或数字）
 * @param tenantId     资源所属租户（用于租户一致性校验）
 * @param ownerUserId  资源所有者用户 ID（可为 null：无属主概念的资源，如租户）
 */
public record ResourceRef(String resourceType, String resourceId, long tenantId, Long ownerUserId) {

    public ResourceRef {
        Objects.requireNonNull(resourceType, "resourceType");
        Objects.requireNonNull(resourceId, "resourceId");
        if (resourceType.isBlank() || resourceId.isBlank()) {
            throw new IllegalArgumentException("resourceType/resourceId must not be blank");
        }
        if (tenantId < 0) {
            throw new IllegalArgumentException("tenantId must be >= 0");
        }
    }
}