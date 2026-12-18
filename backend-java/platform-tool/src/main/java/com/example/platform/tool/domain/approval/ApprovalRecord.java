package com.example.platform.tool.domain.approval;

import java.time.Instant;

/**
 * 审批申请视图（ai_approval 行，ADR-207 / DB-008 §8）。
 *
 * <p>绑定字段（消费时必须逐项匹配）：
 * requesterUserId / runId / toolVersionId / actionCode / inputHash（argsHash）。
 */
public record ApprovalRecord(
        long id,
        long tenantId,
        String approvalCode,
        long runId,
        Long taskId,
        long requesterUserId,
        long toolId,
        long toolVersionId,
        long policyId,
        int policyVersion,
        String actionCode,
        String inputHash,
        ApprovalStatus status,
        Instant expiresAt,
        long rowVersion) {

    public boolean approved() {
        return status == ApprovalStatus.APPROVED;
    }

    public boolean expiredAt(Instant now) {
        return !expiresAt.isAfter(now);
    }
}