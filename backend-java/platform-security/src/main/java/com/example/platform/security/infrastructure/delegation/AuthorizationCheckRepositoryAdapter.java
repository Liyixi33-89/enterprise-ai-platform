package com.example.platform.security.infrastructure.delegation;

import com.example.platform.security.domain.AclEntry;
import com.example.platform.security.domain.AuthorizationCheckRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * AuthorizationCheckRepository 的 MyBatis 实现（Infrastructure 层）。
 *
 * <p>列表/ACL 行转换为 domain 类型；subject_type = USER/ROLE，effect = ALLOW/DENY，status = ACTIVE/DISABLED。
 */
public class AuthorizationCheckRepositoryAdapter implements AuthorizationCheckRepository {

    private final AuthorizationCheckMapper mapper;

    public AuthorizationCheckRepositoryAdapter(AuthorizationCheckMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<String> findUserStatus(long userId) {
        return Optional.ofNullable(mapper.findUserStatus(userId));
    }

    @Override
    public List<String> listEffectivePermissions(long tenantId, long userId) {
        return mapper.listEffectivePermissions(tenantId, userId);
    }

    @Override
    public List<AclEntry> listAcl(long tenantId, String resourceType, String resourceId) {
        return mapper.listAcl(tenantId, resourceType, resourceId).stream()
                .map(row -> new AclEntry(
                        row.getResourceType(),
                        row.getResourceId(),
                        row.getTenantId() == null ? 0L : row.getTenantId(),
                        AclEntry.AclSubjectType.valueOf(row.getSubjectType()),
                        row.getSubjectId() == null ? 0L : row.getSubjectId(),
                        row.getPermissionCode(),
                        AclEntry.AclEffect.valueOf(row.getEffect()),
                        AclEntry.AclStatus.valueOf(row.getStatus()),
                        row.getValidFrom(),
                        row.getValidUntil()))
                .toList();
    }

    @Override
    public Optional<Long> findAuthEpoch(long userId) {
        return Optional.ofNullable(mapper.findAuthEpoch(userId));
    }
}