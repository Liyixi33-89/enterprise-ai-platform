package com.example.platform.tenant.application;

/**
 * 新租户默认管理配置初始化端口（PRD-01 PRD01-004 规则 5/6）。
 *
 * <p>PRD01-004 规则 5：创建租户时必须初始化默认管理配置；
 * 规则 6：初始化失败时不得把不完整租户标记为正常可用（本方法失败→事务回滚，
 * 租户行不会留存，符合「不能留下状态不一致的可用租户」）。
 *
 * <p>⚠️ 默认角色/权限数据属 Security 模块表（sys_role / sys_permission / sys_role_permission），
 * 租户模块不直接访问；由 platform-security 实现本端口（模块依赖表允许 security → tenant），
 * 在 bootstrap 装配。
 */
public interface TenantProvisioner {

    /**
     * 为新租户初始化默认管理配置：实例化权限目录 + 创建默认角色 + 绑定最小权限集。
     *
     * @param tenantId   新租户 ID
     * @param tenantCode 新租户编码（用于日志/审计）
     */
    void provisionDefaultConfig(long tenantId, String tenantCode);
}