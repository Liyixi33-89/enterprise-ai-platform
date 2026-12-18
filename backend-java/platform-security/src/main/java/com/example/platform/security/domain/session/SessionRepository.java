package com.example.platform.security.domain.session;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 会话与 Refresh Token 仓储端口（DB-002 §4/§5）。
 *
 * <p>表所有权 Security：auth_session / auth_refresh_token。
 * ⚠️ 只存 Refresh Token 的 SHA-256 摘要（32 字节），不存明文。
 */
public interface SessionRepository {

    /** 创建会话（ACTIVE），返回会话 id。 */
    long insertSession(SessionInsert insertion);

    /** 按 session_key 找会话（含状态与过期时间）。 */
    Optional<SessionRecord> findSessionByKey(UUID sessionKey);

    /** 撤销会话（ACTIVE → REVOKED；记录原因与时间）。 */
    int revokeSession(long tenantId, long sessionId, String reason);

    /** 插入 Refresh Token 记录（ACTIVE），返回主键。 */
    long insertRefreshToken(RefreshTokenInsert insertion);

    /**
     * 行锁查找 Refresh Token（SELECT ... FOR UPDATE）+ 重新检查状态与过期。
     */
    Optional<RefreshTokenRecord> lockRefreshToken(long tenantId, byte[] tokenHash);

    /**
     * 按 token_hash（全局唯一）行锁查找 Refresh Token（调用方此时还不知道 tenant_id）。
     */
    Optional<RefreshTokenRecord> lockRefreshTokenByHash(byte[] tokenHash);

    /** 按会话 id 查会话。 */
    Optional<SessionRecord> findSessionById(long tenantId, long sessionId);

    /**
     * CAS：仅 ACTIVE 的 Refresh Token 置为 CONSUMED。
     *
     * @return 受影响行数（1 成功，0 表示已被消费/撤销/过期）
     */
    int consumeRefreshToken(long tenantId, long tokenId);

    /** 撤销整族（按 family_key）：仍 ACTIVE 的 Token → REVOKED。 */
    int revokeFamily(long tenantId, UUID familyKey);

    /** 撤销会话时一并撤销该会话下所有 ACTIVE Refresh Token。 */
    int revokeSessionTokens(long tenantId, long sessionId);

    /** 刷新会话最近活跃时间。 */
    int touchSessionActive(long tenantId, long sessionId);

    /** 会话插入参数。 */
    record SessionInsert(
            long tenantId,
            long userId,
            UUID sessionKey,
            String authMethod,
            long authEpochSnapshot,
            long tenantEpochSnapshot,
            Instant expiresAt) {
    }

    /** Refresh Token 插入参数（tokenHash = SHA-256 32 字节）。 */
    record RefreshTokenInsert(
            long tenantId,
            long sessionId,
            byte[] tokenHash,
            UUID familyKey,
            Long parentTokenId,
            Instant issuedAt,
            Instant expiresAt) {
    }

    /** 会话记录。 */
    record SessionRecord(long id, long tenantId, long userId, UUID sessionKey, String status,
                         Instant expiresAt) {
        public boolean active() {
            return "ACTIVE".equals(status);
        }
    }

    /** Refresh Token 记录。 */
    record RefreshTokenRecord(long id, long tenantId, long sessionId, UUID familyKey,
                              String status, Instant expiresAt) {
        public boolean active() {
            return "ACTIVE".equals(status);
        }
    }
}