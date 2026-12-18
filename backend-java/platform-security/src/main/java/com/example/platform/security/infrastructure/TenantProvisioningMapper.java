package com.example.platform.security.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 新租户默认管理配置初始化 Mapper（sys_permission / sys_role / sys_role_permission）。
 *
 * <p>表所有权：这些表归 Security 模块（ARCH-002 §7.2），故由本模块实现
 * {@code TenantProvisioner} 端口，租户模块不直接访问。
 *
 * <p>依据：PRD-01 PRD01-004 规则 5「创建租户时必须初始化默认管理配置」；
 * DB-001 §6.6「tenant_id = 0 为平台内置动作模板」；DB-001 §13.2「角色权限根据实际权限目录通过受控初始化程序创建」。
 */
@Mapper
public interface TenantProvisioningMapper {

    /** 把平台内置权限模板（tenant_id = 0）实例化到新租户（tenant_id = #{tenantId}）。 */
    @Insert("INSERT INTO sys_permission "
            + "(tenant_id, code, name, action, resource_type, risk_level, description, status) "
            + "SELECT #{tenantId}, code, name, action, resource_type, risk_level, description, status "
            + "FROM sys_permission WHERE tenant_id = 0 "
            + "ON CONFLICT (tenant_id, code) DO NOTHING")
    int instantiatePermissions(@Param("tenantId") long tenantId);

    /** 插入租户默认角色（幂等：同租户同 code 已存在则跳过）。 */
    @Insert("INSERT INTO sys_role (tenant_id, code, name, description, status, is_system) "
            + "VALUES (#{tenantId}, #{code}, #{name}, #{description}, 'ACTIVE', TRUE) "
            + "ON CONFLICT (tenant_id, code) DO NOTHING")
    int insertRole(@Param("tenantId") long tenantId,
                   @Param("code") String code,
                   @Param("name") String name,
                   @Param("description") String description);

    @Select("SELECT id FROM sys_role WHERE tenant_id = #{tenantId} AND code = #{code}")
    Long findRoleId(@Param("tenantId") long tenantId, @Param("code") String code);

    /**
     * 把指定动作码绑定到角色（权限取本租户实例化后的 sys_permission；
     * 若某个动作码在权限目录缺失，则静默跳过——不授予不存在的权限）。
     */
    @Insert("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) "
            + "SELECT p.tenant_id, #{roleId}, p.id FROM sys_permission p "
            + "WHERE p.tenant_id = #{tenantId} AND p.code = #{code} AND p.status = 'ACTIVE' "
            + "ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING")
    int grantPermission(@Param("tenantId") long tenantId,
                        @Param("roleId") long roleId,
                        @Param("code") String code);
}