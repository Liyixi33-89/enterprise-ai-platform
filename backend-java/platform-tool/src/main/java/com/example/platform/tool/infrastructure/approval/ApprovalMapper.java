package com.example.platform.tool.infrastructure.approval;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;

/**
 * ai_approval / ai_approval_consumption MyBatis Mapper（Infrastructure 层）。
 *
 * <p>表所有权：Tool 模块（ARCH-002 §7.2）。SQL 全部参数化。
 */
@Mapper
public interface ApprovalMapper {

    @Select("SELECT id, tenant_id, approval_code, run_id, task_id, requester_user_id, "
            + "tool_id, tool_version_id, policy_id, policy_version, action_code, input_hash, "
            + "status, expires_at, row_version "
            + "FROM ai_approval WHERE tenant_id = #{tenantId} AND id = #{approvalId} FOR UPDATE")
    ApprovalRow lockById(@Param("tenantId") long tenantId, @Param("approvalId") long approvalId);

    @Select("SELECT id, tenant_id, approval_request_id, run_id, tool_version_id, input_hash, "
            + "consumption_id, consumed_at "
            + "FROM ai_approval_consumption WHERE tenant_id = #{tenantId} "
            + "AND approval_request_id = #{approvalId}")
    ConsumptionRow findConsumptionByApproval(@Param("tenantId") long tenantId,
                                             @Param("approvalId") long approvalId);

    @Update("UPDATE ai_approval SET status = 'CONSUMED', updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{approvalId} AND status = 'APPROVED'")
    int casConsume(@Param("tenantId") long tenantId, @Param("approvalId") long approvalId);

    @Insert("INSERT INTO ai_approval "
            + "(id, tenant_id, approval_code, run_id, task_id, requester_user_id, tool_id, "
            + "tool_version_id, policy_id, policy_version, resource_scope, action_code, "
            + "input_hash, request_summary, status, expires_at) "
            + "VALUES (#{id}, #{tenantId}, #{approvalCode}, #{runId}, #{taskId}, #{requesterUserId}, "
            + "#{toolId}, #{toolVersionId}, #{policyId}, #{policyVersion}, "
            + "CAST(#{resourceScope} AS jsonb), #{actionCode}, #{inputHash}, "
            + "CAST(#{requestSummary} AS jsonb), 'PENDING', #{expiresAt})")
    int insertApproval(ApprovalInsertRow row);

    @Select("SELECT id, tenant_id, approval_code, run_id, task_id, requester_user_id, "
            + "tool_id, tool_version_id, policy_id, policy_version, action_code, input_hash, "
            + "status, expires_at, row_version "
            + "FROM ai_approval WHERE tenant_id = #{tenantId} AND id = #{approvalId}")
    ApprovalRow findById(@Param("tenantId") long tenantId, @Param("approvalId") long approvalId);

    @Select("SELECT id, tenant_id, approval_code, run_id, task_id, requester_user_id, "
            + "tool_id, tool_version_id, policy_id, policy_version, action_code, input_hash, "
            + "status, expires_at, row_version "
            + "FROM ai_approval WHERE tenant_id = #{tenantId} AND run_id = #{runId} "
            + "ORDER BY id DESC")
    java.util.List<ApprovalRow> listByRun(@Param("tenantId") long tenantId,
                                          @Param("runId") long runId);

    /** ai_approval 插入参数。 */
    class ApprovalInsertRow {
        private Long id;
        private Long tenantId;
        private String approvalCode;
        private Long runId;
        private Long taskId;
        private Long requesterUserId;
        private Long toolId;
        private Long toolVersionId;
        private Long policyId;
        private Integer policyVersion;
        private String resourceScope;
        private String actionCode;
        private String inputHash;
        private String requestSummary;
        private java.time.Instant expiresAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getApprovalCode() { return approvalCode; }
        public void setApprovalCode(String approvalCode) { this.approvalCode = approvalCode; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public Long getTaskId() { return taskId; }
        public void setTaskId(Long taskId) { this.taskId = taskId; }
        public Long getRequesterUserId() { return requesterUserId; }
        public void setRequesterUserId(Long requesterUserId) { this.requesterUserId = requesterUserId; }
        public Long getToolId() { return toolId; }
        public void setToolId(Long toolId) { this.toolId = toolId; }
        public Long getToolVersionId() { return toolVersionId; }
        public void setToolVersionId(Long toolVersionId) { this.toolVersionId = toolVersionId; }
        public Long getPolicyId() { return policyId; }
        public void setPolicyId(Long policyId) { this.policyId = policyId; }
        public Integer getPolicyVersion() { return policyVersion; }
        public void setPolicyVersion(Integer policyVersion) { this.policyVersion = policyVersion; }
        public String getResourceScope() { return resourceScope; }
        public void setResourceScope(String resourceScope) { this.resourceScope = resourceScope; }
        public String getActionCode() { return actionCode; }
        public void setActionCode(String actionCode) { this.actionCode = actionCode; }
        public String getInputHash() { return inputHash; }
        public void setInputHash(String inputHash) { this.inputHash = inputHash; }
        public String getRequestSummary() { return requestSummary; }
        public void setRequestSummary(String requestSummary) { this.requestSummary = requestSummary; }
        public java.time.Instant getExpiresAt() { return expiresAt; }
        public void setExpiresAt(java.time.Instant expiresAt) { this.expiresAt = expiresAt; }
    }

    @Update("UPDATE ai_approval SET status = 'EXPIRED', updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{approvalId} AND status = 'APPROVED'")
    int markExpired(@Param("tenantId") long tenantId, @Param("approvalId") long approvalId);

    @Insert("INSERT INTO ai_approval_consumption "
            + "(id, tenant_id, approval_request_id, run_id, tool_version_id, input_hash, consumption_id) "
            + "VALUES (#{id}, #{tenantId}, #{approvalRequestId}, #{runId}, #{toolVersionId}, "
            + "#{inputHash}, #{consumptionId})")
    int insertConsumption(ConsumptionInsertRow row);

    // ------------------------------------------------------------------ 决策

    @Update("UPDATE ai_approval SET status = #{targetStatus}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1, "
            + "approved_at = CASE WHEN #{targetStatus} = 'APPROVED' THEN CURRENT_TIMESTAMP ELSE approved_at END, "
            + "rejected_at = CASE WHEN #{targetStatus} = 'REJECTED' THEN CURRENT_TIMESTAMP ELSE rejected_at END "
            + "WHERE tenant_id = #{tenantId} AND id = #{approvalId} AND status = 'PENDING'")
    int casDecide(@Param("tenantId") long tenantId,
                  @Param("approvalId") long approvalId,
                  @Param("targetStatus") String targetStatus);

    @Select("SELECT count(*) FROM ai_approval_decision "
            + "WHERE tenant_id = #{tenantId} AND approval_request_id = #{approvalId} "
            + "AND approver_user_id = #{approverUserId}")
    int countDecisionByApprover(@Param("tenantId") long tenantId,
                                @Param("approvalId") long approvalId,
                                @Param("approverUserId") long approverUserId);

    @Insert("INSERT INTO ai_approval_decision "
            + "(id, tenant_id, approval_request_id, approver_user_id, decision, comment) "
            + "VALUES (#{id}, #{tenantId}, #{approvalRequestId}, #{approverUserId}, #{decision}, #{comment})")
    int insertDecision(DecisionInsertRow row);

    /** ai_approval_decision 插入参数。 */
    class DecisionInsertRow {
        private Long id;
        private Long tenantId;
        private Long approvalRequestId;
        private Long approverUserId;
        private String decision;
        private String comment;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getApprovalRequestId() { return approvalRequestId; }
        public void setApprovalRequestId(Long approvalRequestId) { this.approvalRequestId = approvalRequestId; }
        public Long getApproverUserId() { return approverUserId; }
        public void setApproverUserId(Long approverUserId) { this.approverUserId = approverUserId; }
        public String getDecision() { return decision; }
        public void setDecision(String decision) { this.decision = decision; }
        public String getComment() { return comment; }
        public void setComment(String comment) { this.comment = comment; }
    }

    /** ai_approval 行映射。 */
    class ApprovalRow {
        private Long id;
        private Long tenantId;
        private String approvalCode;
        private Long runId;
        private Long taskId;
        private Long requesterUserId;
        private Long toolId;
        private Long toolVersionId;
        private Long policyId;
        private Integer policyVersion;
        private String actionCode;
        private String inputHash;
        private String status;
        private Instant expiresAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getApprovalCode() { return approvalCode; }
        public void setApprovalCode(String approvalCode) { this.approvalCode = approvalCode; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public Long getTaskId() { return taskId; }
        public void setTaskId(Long taskId) { this.taskId = taskId; }
        public Long getRequesterUserId() { return requesterUserId; }
        public void setRequesterUserId(Long requesterUserId) { this.requesterUserId = requesterUserId; }
        public Long getToolId() { return toolId; }
        public void setToolId(Long toolId) { this.toolId = toolId; }
        public Long getToolVersionId() { return toolVersionId; }
        public void setToolVersionId(Long toolVersionId) { this.toolVersionId = toolVersionId; }
        public Long getPolicyId() { return policyId; }
        public void setPolicyId(Long policyId) { this.policyId = policyId; }
        public Integer getPolicyVersion() { return policyVersion; }
        public void setPolicyVersion(Integer policyVersion) { this.policyVersion = policyVersion; }
        public String getActionCode() { return actionCode; }
        public void setActionCode(String actionCode) { this.actionCode = actionCode; }
        public String getInputHash() { return inputHash; }
        public void setInputHash(String inputHash) { this.inputHash = inputHash; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getExpiresAt() { return expiresAt; }
        public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }

    /** ai_approval_consumption 行映射。 */
    class ConsumptionRow {
        private Long id;
        private Long tenantId;
        private Long approvalRequestId;
        private Long runId;
        private Long toolVersionId;
        private String inputHash;
        private String consumptionId;
        private Instant consumedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getApprovalRequestId() { return approvalRequestId; }
        public void setApprovalRequestId(Long approvalRequestId) { this.approvalRequestId = approvalRequestId; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public Long getToolVersionId() { return toolVersionId; }
        public void setToolVersionId(Long toolVersionId) { this.toolVersionId = toolVersionId; }
        public String getInputHash() { return inputHash; }
        public void setInputHash(String inputHash) { this.inputHash = inputHash; }
        public String getConsumptionId() { return consumptionId; }
        public void setConsumptionId(String consumptionId) { this.consumptionId = consumptionId; }
        public Instant getConsumedAt() { return consumedAt; }
        public void setConsumedAt(Instant consumedAt) { this.consumedAt = consumedAt; }
    }

    /** 消费记录插入参数。 */
    class ConsumptionInsertRow {
        private Long id;
        private Long tenantId;
        private Long approvalRequestId;
        private Long runId;
        private Long toolVersionId;
        private String inputHash;
        private String consumptionId;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getApprovalRequestId() { return approvalRequestId; }
        public void setApprovalRequestId(Long approvalRequestId) { this.approvalRequestId = approvalRequestId; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public Long getToolVersionId() { return toolVersionId; }
        public void setToolVersionId(Long toolVersionId) { this.toolVersionId = toolVersionId; }
        public String getInputHash() { return inputHash; }
        public void setInputHash(String inputHash) { this.inputHash = inputHash; }
        public String getConsumptionId() { return consumptionId; }
        public void setConsumptionId(String consumptionId) { this.consumptionId = consumptionId; }
    }
}