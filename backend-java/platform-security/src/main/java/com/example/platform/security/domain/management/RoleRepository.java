package com.example.platform.security.domain.management;

import java.util.List;
import java.util.Optional;

/**
 * 角色管理端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权 Security（sys_role / sys_role_permission；ARCH-002 §7.2）。
 * 依据：PRD-01 §4.2「角色管理｜角色创建、修改、分配、停用｜P0」；
 * AUTH-SPEC-001 §14「role:create / role:view / role:grant / role:revoke」。
 */
public interface RoleRepository {

    boolean existsByCode(long tenantId, String code);

    Optional<RoleView> findById(long tenantId, long roleId);

    List<RoleView> list(long tenantId, int limit, int offset);

    long count(long tenantId);

    /** 插入角色（is_system = FALSE），返回生成的主键。 */
    long insert(RoleInsert insertion);

    /** 角色权限码集合（sys_role_permission JOIN sys_permission，仅 ACTIVE）。 */
    List<String> listPermissions(long tenantId, long roleId);

    /** 权限码是否在租户权限目录中（ACTIVE）。 */
    boolean permissionExists(long tenantId, String code);

    /** 绑定权限（幂等：已绑定则跳过）。 */
    int grantPermission(long tenantId, long roleId, String permissionCode);

    /** 解绑权限。 */
    int revokePermission(long tenantId, long roleId, String permissionCode);

    /** 角色视图。 */
    record RoleView(long id, String code, String name, String description, String status,
                    boolean systemRole) {
    }

    /** 插入参数。 */
    record RoleInsert(long tenantId, String code, String name, String description) {
    }
}