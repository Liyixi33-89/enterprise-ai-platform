package com.example.platform.model.domain.secret;

/**
 * 秘密租约（响应侧；字段对齐 contracts/security/secret-lease.schema.json）。
 *
 * <p>⚠️ 响应必须 no-store；租约不是长期凭据；secretValue 只在响应中一次性出现，
 * 不得写入日志 / Checkpointer / 数据库 / MQ。
 *
 * @param leaseId          租约 ID（十进制字符串）
 * @param jti              租约唯一标识（用于撤销与审计定位）
 * @param secretValue      短期秘密明文（最小范围）
 * @param secretRef        安全引用（不透明句柄；与 secretValue 二选一）
 * @param revocable        是否可提前撤销
 */
public record SecretLease(
        String leaseId,
        String tenantId,
        String runId,
        String providerId,
        String apiKeyId,
        String modelVersionId,
        String audience,
        String purpose,
        String delegationJti,
        long issuedAt,
        long expiresAt,
        String jti,
        boolean revocable,
        String secretRef,
        String secretValue,
        String baseUrl,
        String apiProtocol) {
}