package com.example.platform.security.domain.delegation;

/**
 * Delegation 签发记录视图（auth_delegation_issuance 行）。
 *
 * <p>依据：DB-002 §8 auth_delegation_issuance（jti_hash / audience / run_id / manifest_hash /
 * actions_json / resources_json / auth_epoch_snapshot / tenant_epoch_snapshot /
 * issued_at / expires_at / status）。
 *
 * @param status ACTIVE / REVOKED / EXPIRED
 */
public record DelegationRecord(
        long id,
        long tenantId,
        long userId,
        String audience,
        long runId,
        String manifestHash,
        long authEpoch,
        long tenantEpoch,
        long issuedAtEpochSeconds,
        long expiresAtEpochSeconds,
        String status) {

    public boolean active() {
        return "ACTIVE".equals(status);
    }

    public boolean revoked() {
        return "REVOKED".equals(status);
    }
}