package com.example.platform.tool.domain.approval;

/**
 * 审批状态（DB-008 ai_approval.status CHECK / ADR-207 §5.1）。
 *
 * <p>只有 {@link #APPROVED} 且未过期可被一次性消费。
 */
public enum ApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    EXPIRED,
    CANCELED,
    CONSUMED
}