package com.example.platform.tool.domain.approval;

import java.time.Instant;

/**
 * 审批消费记录（ai_approval_consumption 行）。
 *
 * @param consumptionId 幂等键（Idempotency-Key）；同一 approval 只能有一条消费记录
 * @param inputHash     消费时绑定的参数哈希
 */
public record ApprovalConsumption(
        long id,
        long tenantId,
        long approvalRequestId,
        long runId,
        long toolVersionId,
        String inputHash,
        String consumptionId,
        Instant consumedAt) {
}