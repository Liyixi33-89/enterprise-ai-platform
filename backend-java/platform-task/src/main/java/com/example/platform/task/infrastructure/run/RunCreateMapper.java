package com.example.platform.task.infrastructure.run;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.UUID;

/**
 * Run/Task 创建 MyBatis Mapper（platform_task / platform_run / ai_manifest / platform_run_projection）。
 *
 * <p>表所有权：task（ARCH-002 §7.2）。SQL 全部参数化；所有查询带 tenant_id。
 */
@Mapper
public interface RunCreateMapper {

    @Select("SELECT id, task_id FROM platform_run "
            + "WHERE tenant_id = #{tenantId} AND request_id = #{requestId}")
    RunRequestRow findRunByRequestId(@Param("tenantId") long tenantId,
                                     @Param("requestId") String requestId);

    @Insert("INSERT INTO platform_task "
            + "(id, tenant_id, task_code, owner_user_id, task_type, title, status) "
            + "VALUES (#{id}, #{tenantId}, #{taskCode}, #{ownerUserId}, #{taskType}, #{title}, #{status})")
    int insertTask(TaskInsert row);

    @Insert("INSERT INTO platform_run "
            + "(id, tenant_id, run_code, task_id, owner_user_id, run_type, target_id, "
            + "target_version_id, manifest_id, manifest_hash, request_id, deadline_at) "
            + "VALUES (#{id}, #{tenantId}, #{runCode}, #{taskId}, #{ownerUserId}, #{runType}, "
            + "#{targetId}, #{targetVersionId}, #{manifestId}, #{manifestHash}, #{requestId}, #{deadlineAt})")
    int insertRun(RunInsert row);

    @Insert("INSERT INTO ai_manifest "
            + "(id, tenant_id, run_id, manifest_hash, schema_version, content, entry_type, "
            + "entry_version_id, dependency_count, dependency_hash, deadline_at) "
            + "VALUES (#{id}, #{tenantId}, #{runId}, #{manifestHash}, #{schemaVersion}, "
            + "CAST(#{contentJson} AS jsonb), #{entryType}, #{entryVersionId}, #{dependencyCount}, "
            + "#{dependencyHash}, #{deadlineAt})")
    int insertManifest(ManifestInsert row);

    @Insert("INSERT INTO platform_run_projection "
            + "(id, tenant_id, run_id, status, last_event_sequence, reconciliation_required, projected_at) "
            + "VALUES (#{id}, #{tenantId}, #{runId}, #{status}, 0, FALSE, #{projectedAt})")
    int insertProjection(ProjectionInsert row);

    @Update("UPDATE platform_run SET cancel_requested_at = COALESCE(cancel_requested_at, #{at}), "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{runId}")
    int markCancelIntent(@Param("tenantId") long tenantId, @Param("runId") long runId,
                         @Param("at") Instant at);

    @Update("UPDATE platform_run SET resume_requested_at = #{at}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{runId}")
    int markResumeIntent(@Param("tenantId") long tenantId, @Param("runId") long runId,
                         @Param("at") Instant at);

    /** platform_run 幂等查询行。 */
    class RunRequestRow {
        private Long id;
        private Long taskId;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTaskId() { return taskId; }
        public void setTaskId(Long taskId) { this.taskId = taskId; }
    }

    /** platform_task 插入行。 */
    class TaskInsert {
        private Long id;
        private Long tenantId;
        private String taskCode;
        private Long ownerUserId;
        private String taskType;
        private String title;
        private String status;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getTaskCode() { return taskCode; }
        public void setTaskCode(String taskCode) { this.taskCode = taskCode; }
        public Long getOwnerUserId() { return ownerUserId; }
        public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
        public String getTaskType() { return taskType; }
        public void setTaskType(String taskType) { this.taskType = taskType; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
    }

    /** platform_run 插入行。 */
    class RunInsert {
        private Long id;
        private Long tenantId;
        private String runCode;
        private Long taskId;
        private Long ownerUserId;
        private String runType;
        private Long targetId;
        private Long targetVersionId;
        private String manifestId;
        private String manifestHash;
        private String requestId;
        private Instant deadlineAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getRunCode() { return runCode; }
        public void setRunCode(String runCode) { this.runCode = runCode; }
        public Long getTaskId() { return taskId; }
        public void setTaskId(Long taskId) { this.taskId = taskId; }
        public Long getOwnerUserId() { return ownerUserId; }
        public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
        public String getRunType() { return runType; }
        public void setRunType(String runType) { this.runType = runType; }
        public Long getTargetId() { return targetId; }
        public void setTargetId(Long targetId) { this.targetId = targetId; }
        public Long getTargetVersionId() { return targetVersionId; }
        public void setTargetVersionId(Long targetVersionId) { this.targetVersionId = targetVersionId; }
        public String getManifestId() { return manifestId; }
        public void setManifestId(String manifestId) { this.manifestId = manifestId; }
        public String getManifestHash() { return manifestHash; }
        public void setManifestHash(String manifestHash) { this.manifestHash = manifestHash; }
        public String getRequestId() { return requestId; }
        public void setRequestId(String requestId) { this.requestId = requestId; }
        public Instant getDeadlineAt() { return deadlineAt; }
        public void setDeadlineAt(Instant deadlineAt) { this.deadlineAt = deadlineAt; }
    }

    /** ai_manifest 插入行。 */
    class ManifestInsert {
        private Long id;
        private Long tenantId;
        private Long runId;
        private String manifestHash;
        private String schemaVersion;
        private String contentJson;
        private String entryType;
        private Long entryVersionId;
        private Integer dependencyCount;
        private String dependencyHash;
        private Instant deadlineAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public String getManifestHash() { return manifestHash; }
        public void setManifestHash(String manifestHash) { this.manifestHash = manifestHash; }
        public String getSchemaVersion() { return schemaVersion; }
        public void setSchemaVersion(String schemaVersion) { this.schemaVersion = schemaVersion; }
        public String getContentJson() { return contentJson; }
        public void setContentJson(String contentJson) { this.contentJson = contentJson; }
        public String getEntryType() { return entryType; }
        public void setEntryType(String entryType) { this.entryType = entryType; }
        public Long getEntryVersionId() { return entryVersionId; }
        public void setEntryVersionId(Long entryVersionId) { this.entryVersionId = entryVersionId; }
        public Integer getDependencyCount() { return dependencyCount; }
        public void setDependencyCount(Integer dependencyCount) { this.dependencyCount = dependencyCount; }
        public String getDependencyHash() { return dependencyHash; }
        public void setDependencyHash(String dependencyHash) { this.dependencyHash = dependencyHash; }
        public Instant getDeadlineAt() { return deadlineAt; }
        public void setDeadlineAt(Instant deadlineAt) { this.deadlineAt = deadlineAt; }
    }

    /** platform_run_projection 插入行。 */
    class ProjectionInsert {
        private Long id;
        private Long tenantId;
        private Long runId;
        private String status;
        private Instant projectedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getProjectedAt() { return projectedAt; }
        public void setProjectedAt(Instant projectedAt) { this.projectedAt = projectedAt; }
    }
}