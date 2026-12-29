package com.example.platform.tool.domain.approval;

import java.util.Optional;

/**
 * 审批仓储端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：Tool 模块拥有 ai_approval / ai_approval_consumption（ARCH-002 §7.2）。
 */
public interface ApprovalRepository {

    /** 加行锁读取审批申请（SELECT ... FOR UPDATE），用于消费事务。 */
    Optional<ApprovalRecord> lockById(long tenantId, long approvalId);

    /** 读取消费记录（按 approval 唯一）。 */
    Optional<ApprovalConsumption> findConsumptionByApproval(long tenantId, long approvalId);

    /**
     * CAS：仅当 status=APPROVED 且未过期时置为 CONSUMED。
     *
     * @return 受影响行数（1 成功，0 表示状态已变/并发失败）
     */
    int casConsume(long tenantId, long approvalId);

    /** 插入消费记录；唯一冲突（同 approval 或同幂等键）抛 {@link ConsumptionConflictException}。 */
    void insertConsumption(ApprovalConsumptionInsert insertion);

    /** 将已过期的 APPROVED 审批标记为 EXPIRED（可选清理）。 */
    int markExpired(long tenantId, long approvalId);

    /** 消费记录插入参数（id 由应用层生成）。 */
    record ApprovalConsumptionInsert(
            long id,
            long tenantId,
            long approvalRequestId,
            long runId,
            long toolVersionId,
            String inputHash,
            String consumptionId) {
    }

    /** 消费记录唯一冲突。 */
    final class ConsumptionConflictException extends RuntimeException {
        public ConsumptionConflictException(String message) {
            super(message);
        }
    }

    // ------------------------------------------------------------------ 决策（审批决策端点）

    /**
     * CAS：PENDING → APPROVED / REJECTED（仅当当前为 PENDING 且未过期）。
     *
     * @param targetStatus APPROVED 或 REJECTED
     * @return 受影响行数（1 成功，0 表示状态已变/并发失败）
     */
    int casDecide(long tenantId, long approvalId, String targetStatus);

    /** 插入审批决策记录（append-only）；同一审批人重复决策抛 {@link DecisionDuplicateException}。 */
    void insertDecision(ApprovalDecisionInsert insertion);

    /** 审批人是否已对该审批提交过决策。 */
    boolean hasDecision(long tenantId, long approvalId, long approverUserId);

    /** 决策记录插入参数（id 由应用层生成）。 */
    record ApprovalDecisionInsert(
            long id,
            long tenantId,
            long approvalRequestId,
            long approverUserId,
            String decision,
            String comment) {
    }

    /** 同一审批人重复决策。 */
    final class DecisionDuplicateException extends RuntimeException {
        public DecisionDuplicateException(String message) {
            super(message);
        }
    }

    // ------------------------------------------------------------------ 创建（内部 API）

    /**
     * 插入审批申请（PENDING）。id 由应用层 IdGenerator 生成。
     * 同 (tenant_id, approval_code) 唯一。
     */
    void insertApproval(ApprovalRequestRecord record);

    /** 按 id 读取审批（不锁）。 */
    Optional<ApprovalRecord> findById(long tenantId, long approvalId);

    /** 列出某 Run 下的全部审批（Python 恢复前查询权威状态；M6.2）。 */
    java.util.List<ApprovalRecord> listByRun(long tenantId, long runId);
}