package com.example.platform.security.infrastructure;

import com.example.platform.tenant.application.TenantProvisioner;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 新租户默认管理配置初始化实现（platform-security 实现 platform-tenant 定义的端口）。
 *
 * <p>设计依据：PRD-01 §5.1 PRD01-004 规则 5/6；DB-001 §6.6（tenant_id=0 平台动作模板）；
 * DB-001 §13.2（角色权限按实际权限目录通过受控初始化程序创建，不设无边界超级管理员）；
 * 权限矩阵-PRD-FIX-002 §1（7 个内置角色；PLATFORM_ADMIN 为平台级，不实例化到租户）。
 *
 * <p>步骤（同一事务）：
 * <ol>
 *   <li>把 tenant_id=0 的权限目录实例化到新租户（code 全局动作码对齐）；</li>
 *   <li>创建 6 个租户级默认角色（is_system = TRUE）；</li>
 *   <li>按最小权限集绑定角色→权限（未在权限目录的动作静默跳过）。</li>
 * </ol>
 *
 * <p>⚠️ 本实现只授予保守的最小权限集，不是完整权限矩阵；完整矩阵（L2/L3 资源/数据权限）
 * 由后续任务卡（M1.2+ 授权管理）落地。初始化失败会抛出异常 → 租户创建事务回滚（规则 6）。
 */
public class TenantProvisionerImpl implements TenantProvisioner {

    /** 租户级默认角色（PLATFORM_ADMIN 是平台角色，不随租户创建）。 */
    private static final Map<String, String> DEFAULT_ROLES = new LinkedHashMap<>();

    static {
        DEFAULT_ROLES.put("TENANT_ADMIN", "企业管理员");
        DEFAULT_ROLES.put("AI_DEVELOPER", "AI 开发者");
        DEFAULT_ROLES.put("KNOWLEDGE_ADMIN", "知识管理员");
        DEFAULT_ROLES.put("EMPLOYEE", "普通员工");
        DEFAULT_ROLES.put("OPS_OPERATOR", "运维人员");
        DEFAULT_ROLES.put("SECURITY_AUDITOR", "安全审计人员");
    }

    private static final Map<String, List<String>> ROLE_PERMISSIONS = new LinkedHashMap<>();

    static {
        ROLE_PERMISSIONS.put("TENANT_ADMIN", List.of(
                "tenant:view", "tenant:update",
                "user:view", "user:create", "user:update", "user:disable",
                "member:view", "member:invite", "member:disable", "member:remove",
                "role:view", "role:create", "role:update", "role:grant", "role:revoke",
                "permission:grant", "permission:revoke"));
        ROLE_PERMISSIONS.put("AI_DEVELOPER", List.of(
                "model:view", "model:create", "model:update", "model:use",
                "prompt:view", "prompt:create", "prompt:update", "prompt:copy", "prompt:test",
                "prompt:publish", "prompt:disable", "prompt:rollback", "prompt:use",
                "prompt:archive", "prompt:delete",
                "knowledge_base:view", "document:view", "retrieval:test"));
        ROLE_PERMISSIONS.put("KNOWLEDGE_ADMIN", List.of(
                "knowledge_base:view", "knowledge_base:create", "knowledge_base:update",
                "knowledge_base:disable", "knowledge_base:delete", "knowledge_base:manage_acl",
                "document:view", "document:upload", "document:update", "document:delete",
                "document:download", "document:reprocess", "document:view_content",
                "generation:view", "generation:build", "generation:validate",
                "generation:publish", "generation:rollback", "generation:delete",
                "retrieval:test", "retrieval:execute"));
        ROLE_PERMISSIONS.put("EMPLOYEE", List.of(
                "prompt:use", "knowledge_base:view", "document:view", "retrieval:execute",
                "run:view", "run:create", "run:cancel", "run:resume", "task:view", "evaluation:view"));
        ROLE_PERMISSIONS.put("OPS_OPERATOR", List.of(
                "alert:view", "alert:manage_rule", "alert:acknowledge", "alert:silence",
                "incident:view", "incident:manage", "slo:view", "slo:manage",
                "retention:view", "retention:manage", "monitor:query", "task:view",
                "notification:manage"));
        ROLE_PERMISSIONS.put("SECURITY_AUDITOR", List.of(
                "audit:view", "audit:export", "user:view", "role:view", "monitor:query"));
    }

    private final TenantProvisioningMapper mapper;

    public TenantProvisionerImpl(TenantProvisioningMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void provisionDefaultConfig(long tenantId, String tenantCode) {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be > 0");
        }
        mapper.instantiatePermissions(tenantId);
        for (Map.Entry<String, String> role : DEFAULT_ROLES.entrySet()) {
            mapper.insertRole(tenantId, role.getKey(), role.getValue(),
                    "系统默认角色（平台初始化实例化）");
            Long roleId = mapper.findRoleId(tenantId, role.getKey());
            if (roleId == null) {
                throw new IllegalStateException("default role not created: " + role.getKey());
            }
            for (String permission : ROLE_PERMISSIONS.getOrDefault(role.getKey(), List.of())) {
                mapper.grantPermission(tenantId, roleId, permission);
            }
        }
    }
}