package com.example.platform.security.infrastructure.acl;

import com.example.platform.security.domain.acl.ResourceAclEntry;
import com.example.platform.security.domain.acl.ResourceAclRepository;

import java.time.Instant;
import java.util.List;

/**
 * ResourceAclRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class ResourceAclRepositoryAdapter implements ResourceAclRepository {

    private final ResourceAclMapper mapper;

    public ResourceAclRepositoryAdapter(ResourceAclMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<ResourceAclEntry> list(long tenantId, String resourceType, String resourceId) {
        return mapper.list(tenantId, resourceType, resourceId).stream()
                .map(r -> new ResourceAclEntry(
                        r.getId() == null ? 0L : r.getId(),
                        r.getResourceType(),
                        r.getResourceId(),
                        r.getSubjectType(),
                        r.getSubjectId() == null ? 0L : r.getSubjectId(),
                        r.getPermissionCode(),
                        r.getEffect(),
                        r.getStatus(),
                        r.getValidFrom(),
                        r.getValidUntil(),
                        r.getRowVersion() == null ? 0L : r.getRowVersion()))
                .toList();
    }

    @Override
    public int deleteById(long tenantId, long id) {
        return mapper.deleteById(tenantId, id);
    }

    @Override
    public long insert(ResourceAclInsert insertion) {
        ResourceAclMapper.Row row = new ResourceAclMapper.Row();
        row.setTenantId(insertion.tenantId());
        row.setResourceType(insertion.resourceType());
        row.setResourceId(insertion.resourceId());
        row.setSubjectType(insertion.subjectType());
        row.setSubjectId(insertion.subjectId());
        row.setPermissionCode(insertion.permissionCode());
        row.setEffect(insertion.effect());
        row.setStatus(insertion.status());
        row.setValidFrom(insertion.validFrom());
        row.setValidUntil(insertion.validUntil());
        row.setCreatedBy(insertion.createdBy());
        mapper.insert(row);
        if (row.getId() == null) {
            throw new IllegalStateException("generated acl id was not returned");
        }
        return row.getId();
    }

    @Override
    public int update(long tenantId, long id, String effect, String status,
                      Instant validFrom, Instant validUntil) {
        return mapper.update(tenantId, id, effect, status, validFrom, validUntil);
    }

    @Override
    public boolean isTenantMember(long tenantId, long userId) {
        return mapper.countTenantMember(tenantId, userId) > 0;
    }

    @Override
    public boolean roleExists(long tenantId, long roleId) {
        return mapper.countRole(tenantId, roleId) > 0;
    }

    @Override
    public int bumpTenantAuthorizationEpoch(long tenantId) {
        return mapper.bumpTenantAuthorizationEpoch(tenantId);
    }

    @Override
    public int bumpUserAuthEpochForResource(long tenantId, String resourceType, String resourceId) {
        int direct = mapper.bumpDirectUserAuthEpoch(tenantId, resourceType, resourceId);
        int viaRole = mapper.bumpRoleMemberAuthEpoch(tenantId, resourceType, resourceId);
        return direct + viaRole;
    }
}