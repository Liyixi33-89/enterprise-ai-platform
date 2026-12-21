package com.example.platform.task.infrastructure.projection;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;

/**
 * platform_run / platform_run_projection / platform_task MyBatis Mapper（Infrastructure 层）。
 *
 * <p>表所有权：task（ARCH-002 §7.2）。SQL 全部参数化；所有查询带 tenant_id。
 */
@Mapper
public interface RunProjectionMapper {

    @Select("SELECT id, tenant_id, task_id, manifest_hash FROM platform_run "
            + "WHERE tenant_id = #{tenantId} AND id = #{runId}")
    RunRow findRun(@Param("tenantId") long tenantId, @Param("runId") long runId);

    @Select("SELECT id, tenant_id, task_id, manifest_hash FROM platform_run "
            + "WHERE tenant_id = #{tenantId} AND id = #{runId} FOR UPDATE")
    RunRow lockRun(@Param("tenantId") long tenantId, @Param("runId") long runId);

    @Select("SELECT id, tenant_id, run_id, status, progress_percent, current_stage, status_message, "
            + "last_event_id, last_event_sequence, waiting_reason, error_code, "
            + "reconciliation_required, reconciliation_reason, pending_gap_sequence, "
            + "current_execution_id, source_updated_at, projected_at, row_version "
            + "FROM platform_run_projection "
            + "WHERE tenant_id = #{tenantId} AND run_id = #{runId} FOR UPDATE")
    ProjectionRow lockProjection(@Param("tenantId") long tenantId, @Param("runId") long runId);

    @Insert("INSERT INTO platform_run_projection "
            + "(id, tenant_id, run_id, status, last_event_sequence, reconciliation_required, projected_at) "
            + "VALUES (#{id}, #{tenantId}, #{runId}, #{status}, #{lastEventSequence}, #{reconciliationRequired}, #{projectedAt})")
    int insertProjection(ProjectionRow row);

    @Update("UPDATE platform_run_projection SET status = #{status}, "
            + "last_event_id = #{lastEventId}, last_event_sequence = #{lastEventSequence}, "
            + "waiting_reason = #{waitingReason}, error_code = #{errorCode}, "
            + "reconciliation_required = #{reconciliationRequired}, "
            + "reconciliation_reason = #{reconciliationReason}, "
            + "pending_gap_sequence = #{pendingGapSequence}, "
            + "current_execution_id = #{currentExecutionId}, "
            + "source_updated_at = #{sourceUpdatedAt}, projected_at = #{projectedAt}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND run_id = #{runId}")
    int updateProjection(ProjectionRow row);

    @Select("SELECT id, tenant_id, status FROM platform_task "
            + "WHERE tenant_id = #{tenantId} AND id = #{taskId} FOR UPDATE")
    TaskRow lockTask(@Param("tenantId") long tenantId, @Param("taskId") long taskId);

    @Select("SELECT id, tenant_id, status FROM platform_task "
            + "WHERE tenant_id = #{tenantId} AND id = #{taskId}")
    TaskRow findTask(@Param("tenantId") long tenantId, @Param("taskId") long taskId);

    @Update("UPDATE platform_task SET status = #{status}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{taskId}")
    int updateTaskStatus(@Param("tenantId") long tenantId, @Param("taskId") long taskId,
                         @Param("status") String status);

    @Select("SELECT r.id AS run_id, p.status AS status, "
            + "COALESCE(p.reconciliation_required, FALSE) AS reconciliation_required, "
            + "p.waiting_reason AS waiting_reason "
            + "FROM platform_run r LEFT JOIN platform_run_projection p "
            + "ON p.tenant_id = r.tenant_id AND p.run_id = r.id "
            + "WHERE r.tenant_id = #{tenantId} AND r.task_id = #{taskId} ORDER BY r.id")
    java.util.List<RunStateRow> listRunStatesByTask(@Param("tenantId") long tenantId,
                                                    @Param("taskId") long taskId);

    @Select("SELECT r.id AS run_id, r.task_id, p.status AS status, "
            + "p.last_event_sequence AS last_event_sequence, "
            + "p.pending_gap_sequence AS pending_gap_sequence, "
            + "p.reconciliation_reason AS reconciliation_reason, "
            + "p.current_execution_id AS current_execution_id, r.manifest_hash AS manifest_hash "
            + "FROM platform_run r JOIN platform_run_projection p "
            + "ON p.tenant_id = r.tenant_id AND p.run_id = r.id "
            + "WHERE r.tenant_id = #{tenantId} AND p.reconciliation_required = TRUE "
            + "ORDER BY p.projected_at ASC LIMIT #{limit}")
    java.util.List<ReconciliationRow> listReconciliationRequired(@Param("tenantId") long tenantId,
                                                               @Param("limit") int limit);

    @Update("UPDATE platform_run_projection SET reconciliation_required = #{required}, "
            + "reconciliation_reason = #{reason}, pending_gap_sequence = #{pendingGapSequence}, "
            + "projected_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND run_id = #{runId}")
    int updateReconciliationState(@Param("tenantId") long tenantId, @Param("runId") long runId,
                                  @Param("required") boolean required,
                                  @Param("reason") String reason,
                                  @Param("pendingGapSequence") Long pendingGapSequence);

    /** 对账候选行（投影 + Run 绑定）。 */
    class ReconciliationRow {
        private Long runId;
        private Long taskId;
        private String status;
        private Long lastEventSequence;
        private Long pendingGapSequence;
        private String reconciliationReason;
        private Long currentExecutionId;
        private String manifestHash;

        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public Long getTaskId() { return taskId; }
        public void setTaskId(Long taskId) { this.taskId = taskId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Long getLastEventSequence() { return lastEventSequence; }
        public void setLastEventSequence(Long lastEventSequence) { this.lastEventSequence = lastEventSequence; }
        public Long getPendingGapSequence() { return pendingGapSequence; }
        public void setPendingGapSequence(Long pendingGapSequence) { this.pendingGapSequence = pendingGapSequence; }
        public String getReconciliationReason() { return reconciliationReason; }
        public void setReconciliationReason(String reconciliationReason) { this.reconciliationReason = reconciliationReason; }
        public Long getCurrentExecutionId() { return currentExecutionId; }
        public void setCurrentExecutionId(Long currentExecutionId) { this.currentExecutionId = currentExecutionId; }
        public String getManifestHash() { return manifestHash; }
        public void setManifestHash(String manifestHash) { this.manifestHash = manifestHash; }
    }

    /** 多 Run 聚合查询行。 */
    class RunStateRow {
        private Long runId;
        private String status;
        private Boolean reconciliationRequired;
        private String waitingReason;

        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Boolean getReconciliationRequired() { return reconciliationRequired; }
        public void setReconciliationRequired(Boolean reconciliationRequired) { this.reconciliationRequired = reconciliationRequired; }
        public String getWaitingReason() { return waitingReason; }
        public void setWaitingReason(String waitingReason) { this.waitingReason = waitingReason; }
    }

    /** platform_run 行。 */
    class RunRow {
        private Long id;
        private Long tenantId;
        private Long taskId;
        private String manifestHash;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getTaskId() { return taskId; }
        public void setTaskId(Long taskId) { this.taskId = taskId; }
        public String getManifestHash() { return manifestHash; }
        public void setManifestHash(String manifestHash) { this.manifestHash = manifestHash; }
    }

    /** platform_task 行。 */
    class TaskRow {
        private Long id;
        private Long tenantId;
        private String status;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }

    /** platform_run_projection 行。 */
    class ProjectionRow {
        private Long id;
        private Long tenantId;
        private Long runId;
        private String status;
        private Integer progressPercent;
        private String currentStage;
        private String statusMessage;
        private String lastEventId;
        private Long lastEventSequence;
        private String waitingReason;
        private String errorCode;
        private Boolean reconciliationRequired;
        private String reconciliationReason;
        private Long pendingGapSequence;
        private Long currentExecutionId;
        private Instant sourceUpdatedAt;
        private Instant projectedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Integer getProgressPercent() { return progressPercent; }
        public void setProgressPercent(Integer progressPercent) { this.progressPercent = progressPercent; }
        public String getCurrentStage() { return currentStage; }
        public void setCurrentStage(String currentStage) { this.currentStage = currentStage; }
        public String getStatusMessage() { return statusMessage; }
        public void setStatusMessage(String statusMessage) { this.statusMessage = statusMessage; }
        public String getLastEventId() { return lastEventId; }
        public void setLastEventId(String lastEventId) { this.lastEventId = lastEventId; }
        public Long getLastEventSequence() { return lastEventSequence; }
        public void setLastEventSequence(Long lastEventSequence) { this.lastEventSequence = lastEventSequence; }
        public String getWaitingReason() { return waitingReason; }
        public void setWaitingReason(String waitingReason) { this.waitingReason = waitingReason; }
        public String getErrorCode() { return errorCode; }
        public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
        public Boolean getReconciliationRequired() { return reconciliationRequired; }
        public void setReconciliationRequired(Boolean reconciliationRequired) { this.reconciliationRequired = reconciliationRequired; }
        public String getReconciliationReason() { return reconciliationReason; }
        public void setReconciliationReason(String reconciliationReason) { this.reconciliationReason = reconciliationReason; }
        public Long getPendingGapSequence() { return pendingGapSequence; }
        public void setPendingGapSequence(Long pendingGapSequence) { this.pendingGapSequence = pendingGapSequence; }
        public Long getCurrentExecutionId() { return currentExecutionId; }
        public void setCurrentExecutionId(Long currentExecutionId) { this.currentExecutionId = currentExecutionId; }
        public Instant getSourceUpdatedAt() { return sourceUpdatedAt; }
        public void setSourceUpdatedAt(Instant sourceUpdatedAt) { this.sourceUpdatedAt = sourceUpdatedAt; }
        public Instant getProjectedAt() { return projectedAt; }
        public void setProjectedAt(Instant projectedAt) { this.projectedAt = projectedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }
}