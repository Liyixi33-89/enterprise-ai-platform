package com.example.platform.security.domain.acl;

import java.util.List;

/**
 * 资源 ACL 管理端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权 Security（sys_resource_acl；ARCH-006 §8.2 多态 ACL，Security 不认业务语义）。
 */
public interface ResourceAclRepository {

    /** 读取某资源的全部 ACL 条目（含 DISABLED，按 id 升序）。 */
    List<ResourceAclEntry> list(long tenantId, String resourceType, String resourceId);

    /** 删除指定条目。 */
    int deleteById(long tenantId, long id);

    /** 插入新条目（返回生成的主键）。 */
    long insert(ResourceAclInsert insertion);

    /** 更新已有条目的 effect/status/validFrom/validUntil 并递增 row_version。 */
    int update(long tenantId, long id, String effect, String status,
               java.time.Instant validFrom, java.time.Instant validUntil);

    /** 同租户用户是否存在（且为租户成员）。 */
    boolean isTenantMember(long tenantId, long userId);

    /** 同租户角色是否存在（ACTIVE）。 */
    boolean roleExists(long tenantId, long roleId);

    /** 租户授权版本递增（sys_tenant.authorization_epoch + 1）。 */
    int bumpTenantAuthorizationEpoch(long tenantId);

    /**
     * 资源 ACL 变更后受影响用户 auth_epoch 递增：直接 USER 主体 + 经 ROLE 主体关联的用户
     * （ARCH-006 §7.1：auth_epoch 在资源 ACL 变更时递增，旧 Delegation 立即失效）。
     */
    int bumpUserAuthEpochForResource(long tenantId, String resourceType, String resourceId);

    /** 插入参数。 */
    record ResourceAclInsert(
            long tenantId,
            String resourceType,
            String resourceId,
            String subjectType,
            long subjectId,
            String permissionCode,
            String effect,
            String status,
            java.time.Instant validFrom,
            java.time.Instant validUntil,
            long createdBy) {
    }
}