package com.example.platform.security.infrastructure.session;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.UUID;

/**
 * auth_session / auth_refresh_token MyBatis Mapper（DB-002 §4/§5）。
 *
 * <p>表所有权 Security。SQL 全部参数化。
 * ⚠️ token_hash 只存 SHA-256 摘要（32 字节），永不存明文。
 */
@Mapper
public interface SessionMapper {

    @Insert("INSERT INTO auth_session "
            + "(tenant_id, user_id, session_key, status, auth_method, auth_epoch_snapshot, "
            + "tenant_epoch_snapshot, authenticated_at, last_active_at, expires_at) "
            + "VALUES (#{tenantId}, #{userId}, #{sessionKey}, 'ACTIVE', #{authMethod}, "
            + "#{authEpochSnapshot}, #{tenantEpochSnapshot}, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, #{expiresAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insertSession(SessionRow row);

    @Select("SELECT id, tenant_id, user_id, session_key, status, expires_at "
            + "FROM auth_session WHERE session_key = #{sessionKey}")
    SessionRow findSessionByKey(@Param("sessionKey") UUID sessionKey);

    @Update("UPDATE auth_session SET status = 'REVOKED', revoked_at = CURRENT_TIMESTAMP, "
            + "revoke_reason = #{reason}, updated_at = CURRENT_TIMESTAMP "
            + "WHERE tenant_id = #{tenantId} AND id = #{sessionId} AND status = 'ACTIVE'")
    int revokeSession(@Param("tenantId") long tenantId, @Param("sessionId") long sessionId,
                      @Param("reason") String reason);

    @Update("UPDATE auth_session SET last_active_at = CURRENT_TIMESTAMP, "
            + "updated_at = CURRENT_TIMESTAMP WHERE tenant_id = #{tenantId} AND id = #{sessionId} "
            + "AND status = 'ACTIVE'")
    int touchSessionActive(@Param("tenantId") long tenantId, @Param("sessionId") long sessionId);

    @Insert("INSERT INTO auth_refresh_token "
            + "(tenant_id, session_id, token_hash, family_key, parent_token_id, status, "
            + "issued_at, expires_at) "
            + "VALUES (#{tenantId}, #{sessionId}, #{tokenHash}, #{familyKey}, #{parentTokenId}, "
            + "'ACTIVE', #{issuedAt}, #{expiresAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insertRefreshToken(RefreshRow row);

    @Select("SELECT id, tenant_id, session_id, family_key, status, expires_at "
            + "FROM auth_refresh_token WHERE tenant_id = #{tenantId} AND token_hash = #{tokenHash} "
            + "FOR UPDATE")
    RefreshRow lockRefreshToken(@Param("tenantId") long tenantId,
                                @Param("tokenHash") byte[] tokenHash);

    @Select("SELECT id, tenant_id, session_id, family_key, status, expires_at "
            + "FROM auth_refresh_token WHERE token_hash = #{tokenHash} FOR UPDATE")
    RefreshRow lockRefreshTokenByHash(@Param("tokenHash") byte[] tokenHash);

    @Select("SELECT id, tenant_id, user_id, session_key, status, expires_at "
            + "FROM auth_session WHERE tenant_id = #{tenantId} AND id = #{sessionId}")
    SessionRow findSessionById(@Param("tenantId") long tenantId, @Param("sessionId") long sessionId);

    @Update("UPDATE auth_refresh_token SET status = 'CONSUMED', consumed_at = CURRENT_TIMESTAMP, "
            + "updated_at = CURRENT_TIMESTAMP "
            + "WHERE tenant_id = #{tenantId} AND id = #{tokenId} AND status = 'ACTIVE'")
    int consumeRefreshToken(@Param("tenantId") long tenantId, @Param("tokenId") long tokenId);

    @Update("UPDATE auth_refresh_token SET status = 'REVOKED', revoked_at = CURRENT_TIMESTAMP, "
            + "updated_at = CURRENT_TIMESTAMP "
            + "WHERE tenant_id = #{tenantId} AND family_key = #{familyKey} AND status = 'ACTIVE'")
    int revokeFamily(@Param("tenantId") long tenantId, @Param("familyKey") UUID familyKey);

    @Update("UPDATE auth_refresh_token SET status = 'REVOKED', revoked_at = CURRENT_TIMESTAMP, "
            + "updated_at = CURRENT_TIMESTAMP "
            + "WHERE tenant_id = #{tenantId} AND session_id = #{sessionId} AND status = 'ACTIVE'")
    int revokeSessionTokens(@Param("tenantId") long tenantId, @Param("sessionId") long sessionId);

    /** auth_session 行（插入时 id 回填）。 */
    class SessionRow {
        private Long id;
        private Long tenantId;
        private Long userId;
        private UUID sessionKey;
        private String authMethod;
        private Long authEpochSnapshot;
        private Long tenantEpochSnapshot;
        private String status;
        private Instant expiresAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getUserId() { return userId; }
        public void setUserId(Long userId) { this.userId = userId; }
        public UUID getSessionKey() { return sessionKey; }
        public void setSessionKey(UUID sessionKey) { this.sessionKey = sessionKey; }
        public String getAuthMethod() { return authMethod; }
        public void setAuthMethod(String authMethod) { this.authMethod = authMethod; }
        public Long getAuthEpochSnapshot() { return authEpochSnapshot; }
        public void setAuthEpochSnapshot(Long authEpochSnapshot) { this.authEpochSnapshot = authEpochSnapshot; }
        public Long getTenantEpochSnapshot() { return tenantEpochSnapshot; }
        public void setTenantEpochSnapshot(Long tenantEpochSnapshot) { this.tenantEpochSnapshot = tenantEpochSnapshot; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getExpiresAt() { return expiresAt; }
        public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    }

    /** auth_refresh_token 行（插入时 id 回填）。 */
    class RefreshRow {
        private Long id;
        private Long tenantId;
        private Long sessionId;
        private byte[] tokenHash;
        private UUID familyKey;
        private Long parentTokenId;
        private String status;
        private Instant issuedAt;
        private Instant expiresAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getSessionId() { return sessionId; }
        public void setSessionId(Long sessionId) { this.sessionId = sessionId; }
        public byte[] getTokenHash() { return tokenHash; }
        public void setTokenHash(byte[] tokenHash) { this.tokenHash = tokenHash; }
        public UUID getFamilyKey() { return familyKey; }
        public void setFamilyKey(UUID familyKey) { this.familyKey = familyKey; }
        public Long getParentTokenId() { return parentTokenId; }
        public void setParentTokenId(Long parentTokenId) { this.parentTokenId = parentTokenId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getIssuedAt() { return issuedAt; }
        public void setIssuedAt(Instant issuedAt) { this.issuedAt = issuedAt; }
        public Instant getExpiresAt() { return expiresAt; }
        public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    }
}