package com.example.platform.tool.domain.approval;

import java.time.Instant;

/**
 * 审批申请创建行（ai_approval 写入参数；DB-008 §8 / ADR-207 §6）。
 *
 * <p>⚠️ id 为 BIGINT PRIMARY KEY（无 Identity）→ 由应用层 IdGenerator 生成。
 */
public record ApprovalRequestRecord(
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
        String resourceScopeJson,
        String actionCode,
        String inputHash,
        String requestSummaryJson,
        Instant expiresAt) {
}