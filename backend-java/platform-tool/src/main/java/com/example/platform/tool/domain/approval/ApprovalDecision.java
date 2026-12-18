package com.example.platform.tool.domain.approval;

import java.time.Instant;

/**
 * 审批决策记录（ai_approval_decision 行，append-only；DB-008 §8）。
 *
 * <p>每个审批人对同一申请只能产生一条决策（uk_ai_approval_decision_actor）。
 */
public record ApprovalDecision(
        long id,
        long tenantId,
        long approvalRequestId,
        long approverUserId,
        String decision,
        String comment,
        Instant decidedAt) {

    public static final String APPROVE = "APPROVE";
    public static final String REJECT = "REJECT";
    public static final String ABSTAIN = "ABSTAIN";

    public boolean approve() {
        return APPROVE.equals(decision);
    }
}