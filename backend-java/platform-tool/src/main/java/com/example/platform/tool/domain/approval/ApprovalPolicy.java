package com.example.platform.tool.domain.approval;

import java.time.Instant;

/**
 * 审批策略（ai_approval_policy 行；DB-008 §6）。
 *
 * <p>策略版本化：同 policy_code + policy_version 唯一；已发布（PUBLISHED）策略禁止原地修改。
 *
 * <p>approval_mode：NONE / SINGLE / MULTI / QUORUM；risk_level：LOW / MEDIUM / HIGH / CRITICAL；
 * status：DRAFT / PUBLISHED / DISABLED / REVOKED。
 */
public record ApprovalPolicy(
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
        Instant expiredAt,
        long rowVersion) {

    public boolean published() {
        return "PUBLISHED".equals(status);
    }
}