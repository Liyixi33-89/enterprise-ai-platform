package com.example.platform.security.infrastructure;

import com.example.platform.security.domain.Membership;
import com.example.platform.security.domain.RoleAssignment;
import com.example.platform.security.domain.SecurityRepository;
import com.example.platform.security.domain.UserAccount;

import java.util.List;
import java.util.Optional;

/**
 * {@link SecurityRepository} 的 MyBatis 实现（Infrastructure 层）。
 */
public class SecurityRepositoryAdapter implements SecurityRepository {

    private final SecurityMapper mapper;

    public SecurityRepositoryAdapter(SecurityMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<UserAccount> findUserByUsername(String username) {
        return Optional.ofNullable(mapper.findUserByUsername(username))
                .map(SecurityRepositoryAdapter::toUser);
    }

    @Override
    public Optional<UserAccount> findUserById(long userId) {
        return Optional.ofNullable(mapper.findUserById(userId))
                .map(SecurityRepositoryAdapter::toUser);
    }

    @Override
    public List<Membership> listMemberships(long userId) {
        return mapper.listMemberships(userId).stream()
                .map(row -> new Membership(
                        row.getTenantId() == null ? 0L : row.getTenantId(),
                        row.getTenantCode(),
                        row.getMemberStatus(),
                        row.getTenantStatus(),
                        row.getAuthorizationEpoch() == null ? 0L : row.getAuthorizationEpoch()))
                .toList();
    }

    @Override
    public List<RoleAssignment> listRoles(long tenantId, long userId) {
        return mapper.listRoles(tenantId, userId).stream()
                .map(row -> new RoleAssignment(
                        row.getRoleId() == null ? 0L : row.getRoleId(),
                        row.getCode()))
                .toList();
    }

    @Override
    public List<String> listPermissions(long tenantId, List<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return List.of();
        }
        return mapper.listPermissions(tenantId, roleIds);
    }

    @Override
    public void touchLastLogin(long userId) {
        mapper.touchLastLogin(userId);
    }

    @Override
    public Optional<Long> findAuthEpoch(long userId) {
        return Optional.ofNullable(mapper.findAuthEpoch(userId));
    }

    private static UserAccount toUser(SecurityMapper.UserRow row) {
        return new UserAccount(
                row.getId() == null ? 0L : row.getId(),
                row.getUsername(),
                row.getStatus(),
                row.getAuthEpoch() == null ? 0L : row.getAuthEpoch(),
                row.getPasswordHash());
    }
}