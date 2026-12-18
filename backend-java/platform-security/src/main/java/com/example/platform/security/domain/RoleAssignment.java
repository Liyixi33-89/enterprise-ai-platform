package com.example.platform.security.domain;

/**
 * 用户在某租户内的角色（sys_user_role JOIN sys_role）。
 *
 * @param roleId 角色 ID
 * @param code   角色编码（如 PLATFORM_ADMIN / TENANT_ADMIN）
 */
public record RoleAssignment(long roleId, String code) {
}