package com.example.platform.security.domain.delegation;

import java.util.Optional;

/**
 * Delegation 签发记录仓储端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：Security（auth_delegation_issuance / auth_delegation_revocation）。
 */
public interface DelegationRepository {

    /** 记录一次签发（jtiHash 为 jti 的 SHA-256 32 字节）。 */
    long insert(DelegationInsertion insertion);

    /** 按 jti 摘要查找签发记录。 */
    Optional<DelegationRecord> findByJtiHash(byte[] jtiHash);

    /** 撤销（CAS：仅 ACTIVE → REVOKED 成功），返回受影响行数。 */
    int revoke(long tenantId, long id, String reason);

    /** 是否已撤销。 */
    boolean isRevoked(long tenantId, long id);
}