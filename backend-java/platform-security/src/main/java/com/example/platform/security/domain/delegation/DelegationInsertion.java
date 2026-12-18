package com.example.platform.security.domain.delegation;

import java.util.List;

/**
 * Delegation 签发写入参数。
 *
 * @param jtiHash  jti 的 SHA-256（32 字节）
 * @param actions  allowedActions JSON 数组
 * @param resources resourceScopes JSON 数组
 */
public record DelegationInsertion(
        long tenantId,
        long userId,
        byte[] jtiHash,
        String audience,
        long runId,
        String manifestHash,
        List<String> actions,
        String resourcesJson,
        long authEpochSnapshot,
        long tenantEpochSnapshot,
        long issuedAtEpochSeconds,
        long expiresAtEpochSeconds) {
}