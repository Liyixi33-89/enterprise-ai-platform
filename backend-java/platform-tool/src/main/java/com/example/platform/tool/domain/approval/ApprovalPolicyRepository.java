package com.example.platform.tool.domain.approval;

import java.util.List;
import java.util.Optional;

/**
 * 审批策略仓储端口（domain 定义，infrastructure 用 MyBatis 实现；ai_approval_policy）。
 */
public interface ApprovalPolicyRepository {

    Optional<ApprovalPolicy> findById(long tenantId, long policyId);

    List<ApprovalPolicy> list(long tenantId, int limit, int offset);

    long count(long tenantId);

    /** 按 policy_code 查找已发布（PUBLISHED）的最新版本。 */
    Optional<ApprovalPolicy> findLatestPublished(long tenantId, String policyCode);

    /** 同 policy_code 的当前最大版本号（无 → 0）。 */
    int maxVersion(long tenantId, String policyCode);

    long insert(ApprovalPolicyInsert insertion);

    /** 更新状态（CAS：DRAFT → PUBLISHED / DISABLED / REVOKED）。 */
    int updateStatus(long tenantId, long policyId, String expectedStatus, String newStatus);
}