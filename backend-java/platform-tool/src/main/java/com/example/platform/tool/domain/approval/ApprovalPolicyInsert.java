package com.example.platform.tool.domain.approval;

import java.time.Instant;

/**
 * 审批策略写入参数（ai_approval_policy）。
 */
public record ApprovalPolicyInsert(
        long id,
        long tenantId,
        String policyCode,
        String policyName,
        int policyVersion,
        String riskLevel,
        String approvalMode,
        String approvalConfigJson,
        String status,
        Instant effectiveAt,
        Instant expiredAt) {
}