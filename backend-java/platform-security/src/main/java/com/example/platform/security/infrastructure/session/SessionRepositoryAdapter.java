package com.example.platform.security.infrastructure.session;

import com.example.platform.security.domain.session.SessionRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * SessionRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class SessionRepositoryAdapter implements SessionRepository {

    private final SessionMapper mapper;

    public SessionRepositoryAdapter(SessionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long insertSession(SessionInsert insertion) {
        SessionMapper.SessionRow row = new SessionMapper.SessionRow();
        row.setTenantId(insertion.tenantId());
        row.setUserId(insertion.userId());
        row.setSessionKey(insertion.sessionKey());
        row.setAuthMethod(insertion.authMethod());
        row.setAuthEpochSnapshot(insertion.authEpochSnapshot());
        row.setTenantEpochSnapshot(insertion.tenantEpochSnapshot());
        row.setExpiresAt(insertion.expiresAt());
        mapper.insertSession(row);
        if (row.getId() == null) {
            throw new IllegalStateException("generated session id was not returned");
        }
        return row.getId();
    }

    @Override
    public Optional<SessionRecord> findSessionByKey(UUID sessionKey) {
        SessionMapper.SessionRow row = mapper.findSessionByKey(sessionKey);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new SessionRecord(
                row.getId() == null ? 0L : row.getId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getUserId() == null ? 0L : row.getUserId(),
                row.getSessionKey(), row.getStatus(), row.getExpiresAt()));
    }

    @Override
    public int revokeSession(long tenantId, long sessionId, String reason) {
        return mapper.revokeSession(tenantId, sessionId, reason);
    }

    @Override
    public int touchSessionActive(long tenantId, long sessionId) {
        return mapper.touchSessionActive(tenantId, sessionId);
    }

    @Override
    public long insertRefreshToken(RefreshTokenInsert insertion) {
        SessionMapper.RefreshRow row = new SessionMapper.RefreshRow();
        row.setTenantId(insertion.tenantId());
        row.setSessionId(insertion.sessionId());
        row.setTokenHash(insertion.tokenHash());
        row.setFamilyKey(insertion.familyKey());
        row.setParentTokenId(insertion.parentTokenId());
        row.setIssuedAt(insertion.issuedAt());
        row.setExpiresAt(insertion.expiresAt());
        mapper.insertRefreshToken(row);
        if (row.getId() == null) {
            throw new IllegalStateException("generated refresh token id was not returned");
        }
        return row.getId();
    }

    @Override
    public Optional<RefreshTokenRecord> lockRefreshToken(long tenantId, byte[] tokenHash) {
        SessionMapper.RefreshRow row = mapper.lockRefreshToken(tenantId, tokenHash);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new RefreshTokenRecord(
                row.getId() == null ? 0L : row.getId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getSessionId() == null ? 0L : row.getSessionId(),
                row.getFamilyKey(), row.getStatus(), row.getExpiresAt()));
    }

    @Override
    public Optional<RefreshTokenRecord> lockRefreshTokenByHash(byte[] tokenHash) {
        SessionMapper.RefreshRow row = mapper.lockRefreshTokenByHash(tokenHash);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new RefreshTokenRecord(
                row.getId() == null ? 0L : row.getId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getSessionId() == null ? 0L : row.getSessionId(),
                row.getFamilyKey(), row.getStatus(), row.getExpiresAt()));
    }

    @Override
    public Optional<SessionRecord> findSessionById(long tenantId, long sessionId) {
        SessionMapper.SessionRow row = mapper.findSessionById(tenantId, sessionId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new SessionRecord(
                row.getId() == null ? 0L : row.getId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getUserId() == null ? 0L : row.getUserId(),
                row.getSessionKey(), row.getStatus(), row.getExpiresAt()));
    }

    @Override
    public int consumeRefreshToken(long tenantId, long tokenId) {
        return mapper.consumeRefreshToken(tenantId, tokenId);
    }

    @Override
    public int revokeFamily(long tenantId, UUID familyKey) {
        return mapper.revokeFamily(tenantId, familyKey);
    }

    @Override
    public int revokeSessionTokens(long tenantId, long sessionId) {
        return mapper.revokeSessionTokens(tenantId, sessionId);
    }
}