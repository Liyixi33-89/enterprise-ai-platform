package com.example.platform.security.infrastructure.management;

import com.example.platform.security.domain.management.DuplicateRoleCodeException;
import com.example.platform.security.domain.management.RoleRepository;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * RoleRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class RoleRepositoryAdapter implements RoleRepository {

    private final RoleMapper mapper;

    public RoleRepositoryAdapter(RoleMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean existsByCode(long tenantId, String code) {
        return mapper.countByCode(tenantId, code) > 0;
    }

    @Override
    public Optional<RoleView> findById(long tenantId, long roleId) {
        return Optional.ofNullable(mapper.findById(tenantId, roleId)).map(RoleRepositoryAdapter::toView);
    }

    @Override
    public List<RoleView> list(long tenantId, int limit, int offset) {
        return mapper.list(tenantId, limit, offset).stream()
                .map(RoleRepositoryAdapter::toView).toList();
    }

    @Override
    public long count(long tenantId) {
        return mapper.count(tenantId);
    }

    @Override
    public long insert(RoleInsert insertion) {
        RoleMapper.RoleRow row = new RoleMapper.RoleRow();
        row.setTenantId(insertion.tenantId());
        row.setCode(insertion.code());
        row.setName(insertion.name());
        row.setDescription(insertion.description());
        try {
            mapper.insert(row);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new DuplicateRoleCodeException("duplicate role code: " + insertion.code());
            }
            throw ex;
        }
        if (row.getId() == null) {
            throw new IllegalStateException("generated role id was not returned");
        }
        return row.getId();
    }

    @Override
    public List<String> listPermissions(long tenantId, long roleId) {
        return mapper.listPermissions(tenantId, roleId);
    }

    @Override
    public boolean permissionExists(long tenantId, String code) {
        return mapper.countPermission(tenantId, code) > 0;
    }

    @Override
    public int grantPermission(long tenantId, long roleId, String permissionCode) {
        return mapper.grantPermission(tenantId, roleId, permissionCode);
    }

    @Override
    public int revokePermission(long tenantId, long roleId, String permissionCode) {
        return mapper.revokePermission(tenantId, roleId, permissionCode);
    }

    private static boolean isUniqueViolation(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private static RoleView toView(RoleMapper.RoleRow r) {
        return new RoleView(r.getId() == null ? 0L : r.getId(), r.getCode(), r.getName(),
                r.getDescription(), r.getStatus(), Boolean.TRUE.equals(r.getIsSystem()));
    }
}