package com.example.platform.model.domain.secret;

/**
 * 秘密租约申请（请求侧；字段对齐 contracts/security/secret-lease-request.schema.json）。
 *
 * <p>⚠️ 请求侧不含任何秘密字段（additionalProperties: false；没有 secretValue/apiKey）。
 */
public record SecretLeaseRequest(
        long tenantId,
        long runId,
        long providerId,
        long modelVersionId,
        String purpose,
        String delegationJti,
        String requestId,
        Long requestedTtlSeconds) {
}