package com.example.platform.security.domain.delegation;

import java.util.Set;

/**
 * Delegation 资源范围（CONTRACT-003 §6 / delegation.schema.json $defs.ResourceScope）。
 *
 * <p>⚠️ 资源类型必须限定到具体 resourceId；不允许只限定 resourceType 不限定 ID（§6.5）。
 *
 * @param resourceType 资源类型（agent/workflow/tool/knowledge_base/document/model/prompt/conversation/file/business_resource）
 * @param resourceId   资源 ID（十进制字符串）
 * @param actions      该资源上允许的动作子集
 */
public record ResourceScope(String resourceType, String resourceId, Set<String> actions) {

    public ResourceScope {
        if (resourceType == null || resourceType.isBlank()) {
            throw new IllegalArgumentException("resourceType must not be blank");
        }
        if (resourceId == null || resourceId.isBlank()) {
            throw new IllegalArgumentException("resourceId must not be blank");
        }
        if (actions == null || actions.isEmpty()) {
            throw new IllegalArgumentException("actions must not be empty");
        }
        actions = Set.copyOf(actions);
    }

    /** 该范围是否覆盖 (resourceType, resourceId, action)。 */
    public boolean covers(String type, String id, String action) {
        return resourceType.equals(type) && resourceId.equals(id) && actions.contains(action);
    }
}