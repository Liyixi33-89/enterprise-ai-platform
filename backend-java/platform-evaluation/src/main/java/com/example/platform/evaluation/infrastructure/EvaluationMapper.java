package com.example.platform.evaluation.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * ai_evaluation_dataset / ai_evaluation_job 两表 MyBatis Mapper（M7.1）。
 *
 * <p>SQL 全部参数化；所有查询/更新带 tenant_id（租户隔离）。
 */
@Mapper
public interface EvaluationMapper {

    // ------------------------------------------------------------- dataset

    @Insert("INSERT INTO ai_evaluation_dataset (id, tenant_id, code, version, sample_object_ref, "
            + "source_policy, acl_policy, hash, status, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{code}, #{version}, #{sampleObjectRef}, "
            + "CAST(#{sourcePolicyJson} AS jsonb), CAST(#{aclPolicyJson} AS jsonb), #{hash}, "
            + "#{status}, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)")
    int insertDataset(DatasetRow row);

    @Select("SELECT id, tenant_id, code, version, sample_object_ref, hash, status, created_at, "
            + "updated_at, row_version FROM ai_evaluation_dataset "
            + "WHERE tenant_id = #{tenantId} AND id = #{datasetId}")
    DatasetRow findDataset(@Param("tenantId") long tenantId, @Param("datasetId") long datasetId);

    @Select("SELECT id, tenant_id, code, version, sample_object_ref, hash, status, created_at, "
            + "updated_at, row_version FROM ai_evaluation_dataset "
            + "WHERE tenant_id = #{tenantId} AND code = #{code} AND version = #{version}")
    DatasetRow findByCodeAndVersion(@Param("tenantId") long tenantId,
                                    @Param("code") String code,
                                    @Param("version") int version);

    @Select("SELECT id, tenant_id, code, version, sample_object_ref, hash, status, created_at, "
            + "updated_at, row_version FROM ai_evaluation_dataset "
            + "WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<DatasetRow> listDatasets(@Param("tenantId") long tenantId, @Param("limit") int limit,
                                  @Param("offset") int offset);

    @Update("UPDATE ai_evaluation_dataset SET status = 'ACTIVE', "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{datasetId} "
            + "AND status = 'DRAFT' AND row_version = #{expectedRowVersion}")
    int publishDataset(@Param("tenantId") long tenantId, @Param("datasetId") long datasetId,
                       @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_evaluation_dataset SET status = 'ARCHIVED', "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{datasetId} "
            + "AND status = 'ACTIVE' AND row_version = #{expectedRowVersion}")
    int archiveDataset(@Param("tenantId") long tenantId, @Param("datasetId") long datasetId,
                       @Param("expectedRowVersion") long expectedRowVersion);

    // ----------------------------------------------------------------- job

    @Insert("INSERT INTO ai_evaluation_job (id, tenant_id, task_id, dataset_id, dataset_version, "
            + "config_json, status_projection, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{taskId}, #{datasetId}, #{datasetVersion}, "
            + "CAST(#{configJson} AS jsonb), #{statusProjection}, CURRENT_TIMESTAMP, "
            + "CURRENT_TIMESTAMP, 0)")
    int insertJob(JobRow row);

    @Select("SELECT id, tenant_id, task_id, dataset_id, dataset_version, config_json::text AS "
            + "config_json, status_projection, created_at, updated_at, row_version "
            + "FROM ai_evaluation_job WHERE tenant_id = #{tenantId} AND id = #{jobId}")
    JobRow findJob(@Param("tenantId") long tenantId, @Param("jobId") long jobId);

    @Select("SELECT id, tenant_id, task_id, dataset_id, dataset_version, config_json::text AS "
            + "config_json, status_projection, created_at, updated_at, row_version "
            + "FROM ai_evaluation_job WHERE tenant_id = #{tenantId} ORDER BY id DESC "
            + "LIMIT #{limit} OFFSET #{offset}")
    List<JobRow> listJobs(@Param("tenantId") long tenantId, @Param("limit") int limit,
                          @Param("offset") int offset);

    @Update("UPDATE ai_evaluation_job SET status_projection = #{targetStatus}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{jobId} "
            + "AND status_projection = #{fromStatus}")
    int transitionJob(@Param("tenantId") long tenantId, @Param("jobId") long jobId,
                      @Param("fromStatus") String fromStatus,
                      @Param("targetStatus") String targetStatus);

    // ------------------------------------------------------------ row types

    /** ai_evaluation_dataset 行。 */
    class DatasetRow {
        private Long id;
        private Long tenantId;
        private String code;
        private Integer version;
        private String sampleObjectRef;
        private String sourcePolicyJson;
        private String aclPolicyJson;
        private String hash;
        private String status;
        private Instant createdAt;
        private Instant updatedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public Integer getVersion() { return version; }
        public void setVersion(Integer version) { this.version = version; }
        public String getSampleObjectRef() { return sampleObjectRef; }
        public void setSampleObjectRef(String sampleObjectRef) { this.sampleObjectRef = sampleObjectRef; }
        public String getSourcePolicyJson() { return sourcePolicyJson; }
        public void setSourcePolicyJson(String sourcePolicyJson) { this.sourcePolicyJson = sourcePolicyJson; }
        public String getAclPolicyJson() { return aclPolicyJson; }
        public void setAclPolicyJson(String aclPolicyJson) { this.aclPolicyJson = aclPolicyJson; }
        public String getHash() { return hash; }
        public void setHash(String hash) { this.hash = hash; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }

    /** ai_evaluation_job 行。 */
    class JobRow {
        private Long id;
        private Long tenantId;
        private Long taskId;
        private Long datasetId;
        private Integer datasetVersion;
        private String configJson;
        private String statusProjection;
        private Instant createdAt;
        private Instant updatedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getTaskId() { return taskId; }
        public void setTaskId(Long taskId) { this.taskId = taskId; }
        public Long getDatasetId() { return datasetId; }
        public void setDatasetId(Long datasetId) { this.datasetId = datasetId; }
        public Integer getDatasetVersion() { return datasetVersion; }
        public void setDatasetVersion(Integer datasetVersion) { this.datasetVersion = datasetVersion; }
        public String getConfigJson() { return configJson; }
        public void setConfigJson(String configJson) { this.configJson = configJson; }
        public String getStatusProjection() { return statusProjection; }
        public void setStatusProjection(String statusProjection) { this.statusProjection = statusProjection; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }
}