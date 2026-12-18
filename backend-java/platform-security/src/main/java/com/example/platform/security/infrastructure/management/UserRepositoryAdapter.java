package com.example.platform.security.infrastructure.management;

import com.example.platform.security.domain.management.DuplicateUserException;
import com.example.platform.security.domain.management.UserRepository;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * UserRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class UserRepositoryAdapter implements UserRepository {

    private final UserMapper mapper;

    public UserRepositoryAdapter(UserMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean existsByUsername(String username) {
        return mapper.countByUsername(username) > 0;
    }

    @Override
    public boolean existsByEmail(String email) {
        return email != null && !email.isBlank() && mapper.countByEmail(email) > 0;
    }

    @Override
    public Optional<UserView> findById(long userId) {
        UserMapper.UserRow row = mapper.findById(userId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new UserView(
                row.getId() == null ? 0L : row.getId(), row.getUsername(), row.getDisplayName(),
                row.getEmail(), row.getStatus()));
    }

    @Override
    public Optional<MemberView> findMember(long tenantId, long userId) {
        UserMapper.MemberRow row = mapper.findMember(tenantId, userId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new MemberView(
                row.getUserId() == null ? 0L : row.getUserId(), row.getUsername(),
                row.getDisplayName(), row.getEmail(), row.getStatus()));
    }

    @Override
    public long insertUser(UserInsert insertion) {
        UserMapper.UserRow row = new UserMapper.UserRow();
        row.setUsername(insertion.username());
        row.setDisplayName(insertion.displayName());
        row.setEmail(insertion.email());
        row.setPasswordHash(insertion.passwordHash());
        try {
            mapper.insertUser(row);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new DuplicateUserException("duplicate username or email");
            }
            throw ex;
        }
        if (row.getId() == null) {
            throw new IllegalStateException("generated user id was not returned");
        }
        return row.getId();
    }

    @Override
    public void insertMember(long tenantId, long userId) {
        mapper.insertMember(tenantId, userId);
    }

    @Override
    public List<MemberView> listMembers(long tenantId, int limit, int offset) {
        return mapper.listMembers(tenantId, limit, offset).stream()
                .map(r -> new MemberView(r.getUserId() == null ? 0L : r.getUserId(),
                        r.getUsername(), r.getDisplayName(), r.getEmail(), r.getStatus()))
                .toList();
    }

    @Override
    public long countMembers(long tenantId) {
        return mapper.countMembers(tenantId);
    }

    @Override
    public List<String> listRoleCodes(long tenantId, long userId) {
        return mapper.listRoleCodes(tenantId, userId);
    }

    @Override
    public Optional<Long> findRoleIdByCode(long tenantId, String code) {
        return Optional.ofNullable(mapper.findRoleIdByCode(tenantId, code));
    }

    @Override
    public int bindRole(long tenantId, long userId, long roleId) {
        return mapper.bindRole(tenantId, userId, roleId);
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

    }