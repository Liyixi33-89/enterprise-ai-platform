package com.example.platform.workflow.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * ai_workflow_config / ai_workflow_version 两表 MyBatis Mapper（M6.1）。
 *
 * <p>SQL 全部参数化；所有查询/更新带 tenant_id。
 */
@Mapper
public interface WorkflowMapper {

    // ---------------------------------------------------------------- config

    @Insert("INSERT INTO ai_workflow_config (id, tenant_id, code, name, description, "
            + "workflow_type, published_version_id, status, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{code}, #{name}, #{description}, #{workflowType}, "
            + "#{publishedVersionId}, #{status}, #{createdAt}, #{updatedAt}, 0)")
    int insertWorkflow(WorkflowRow row);

    @Select("SELECT id, tenant_id, code, name, description, workflow_type, published_version_id, "
            + "status, created_at, updated_at, row_version FROM ai_workflow_config "
            + "WHERE tenant_id = #{tenantId} AND id = #{workflowId}")
    WorkflowRow findWorkflow(@Param("tenantId") long tenantId,
                             @Param("workflowId") long workflowId);

    @Select("SELECT id, tenant_id, code, name, description, workflow_type, published_version_id, "
            + "status, created_at, updated_at, row_version FROM ai_workflow_config "
            + "WHERE tenant_id = #{tenantId} AND code = #{code}")
    WorkflowRow findByCode(@Param("tenantId") long tenantId, @Param("code") String code);

    @Select("SELECT id, tenant_id, code, name, description, workflow_type, published_version_id, "
            + "status, created_at, updated_at, row_version FROM ai_workflow_config "
            + "WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<WorkflowRow> listWorkflows(@Param("tenantId") long tenantId, @Param("limit") int limit,
                                    @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_workflow_config WHERE tenant_id = #{tenantId}")
    long countWorkflows(@Param("tenantId") long tenantId);

    @Update("UPDATE ai_workflow_config SET published_version_id = #{versionId}, "
            + "status = #{status}, updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{workflowId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateWorkflowPublished(@Param("tenantId") long tenantId,
                                @Param("workflowId") long workflowId,
                                @Param("versionId") long versionId,
                                @Param("status") String status,
                                @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_workflow_config SET status = #{status}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{workflowId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateWorkflowStatus(@Param("tenantId") long tenantId,
                             @Param("workflowId") long workflowId,
                             @Param("status") String status,
                             @Param("expectedRowVersion") long expectedRowVersion);

    // --------------------------------------------------------------- version

    @Insert("INSERT INTO ai_workflow_version (id, tenant_id, workflow_id, version, version_label, "
            + "definition_json, definition_hash, schema_version, dependency_hash, status, "
            + "published_at, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{workflowId}, #{version}, #{versionLabel}, "
            + "CAST(#{definitionJson} AS jsonb), #{definitionHash}, #{schemaVersion}, "
            + "#{dependencyHash}, #{status}, #{publishedAt}, #{createdAt}, #{updatedAt}, 0)")
    int insertVersion(WorkflowVersionRow row);

    @Select("SELECT id, tenant_id, workflow_id, version, version_label, "
            + "definition_json::text AS definition_json, definition_hash, schema_version, "
            + "dependency_hash, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_workflow_version WHERE tenant_id = #{tenantId} AND id = #{versionId}")
    WorkflowVersionRow findVersion(@Param("tenantId") long tenantId,
                                   @Param("versionId") long versionId);

    @Select("SELECT id, tenant_id, workflow_id, version, version_label, "
            + "definition_json::text AS definition_json, definition_hash, schema_version, "
            + "dependency_hash, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_workflow_version WHERE tenant_id = #{tenantId} AND workflow_id = #{workflowId} "
            + "AND id = #{versionId}")
    WorkflowVersionRow findVersionOwned(@Param("tenantId") long tenantId,
                                        @Param("workflowId") long workflowId,
                                        @Param("versionId") long versionId);

    @Select("SELECT id, tenant_id, workflow_id, version, version_label, "
            + "definition_json::text AS definition_json, definition_hash, schema_version, "
            + "dependency_hash, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_workflow_version WHERE tenant_id = #{tenantId} AND workflow_id = #{workflowId} "
            + "ORDER BY version DESC")
    List<WorkflowVersionRow> listVersions(@Param("tenantId") long tenantId,
                                          @Param("workflowId") long workflowId);

    @Select("SELECT id, tenant_id, workflow_id, version, version_label, "
            + "definition_json::text AS definition_json, definition_hash, schema_version, "
            + "dependency_hash, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_workflow_version WHERE tenant_id = #{tenantId} AND workflow_id = #{workflowId} "
            + "ORDER BY version DESC LIMIT 1")
    WorkflowVersionRow findLatestVersion(@Param("tenantId") long tenantId,
                                         @Param("workflowId") long workflowId);

    @Update("UPDATE ai_workflow_version SET status = 'PUBLISHED', published_at = #{publishedAt}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND status IN ('DRAFT', 'VALIDATED') AND row_version = #{expectedRowVersion}")
    int publishVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                       @Param("publishedAt") Instant publishedAt,
                       @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_workflow_version SET status = 'REVOKED', updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND status = 'PUBLISHED' AND row_version = #{expectedRowVersion}")
    int revokeVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                      @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_workflow_version SET status = #{status}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND row_version = #{expectedRowVersion}")
    int markValidated(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                      @Param("status") String status,
                      @Param("expectedRowVersion") long expectedRowVersion);

    // ------------------------------------------------------------------- rows

    /** ai_workflow_config 行。 */
    class WorkflowRow {
        private Long id;
        private Long tenantId;
        private String code;
        private String name;
        private String description;
        private String workflowType;
        private Long publishedVersionId;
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
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getWorkflowType() { return workflowType; }
        public void setWorkflowType(String workflowType) { this.workflowType = workflowType; }
        public Long getPublishedVersionId() { return publishedVersionId; }
        public void setPublishedVersionId(Long publishedVersionId) { this.publishedVersionId = publishedVersionId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }

    /** ai_workflow_version 行。 */
    class WorkflowVersionRow {
        private Long id;
        private Long tenantId;
        private Long workflowId;
        private Integer version;
        private String versionLabel;
        private String definitionJson;
        private String definitionHash;
        private String schemaVersion;
        private String dependencyHash;
        private String status;
        private Instant publishedAt;
        private Instant createdAt;
        private Instant updatedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getWorkflowId() { return workflowId; }
        public void setWorkflowId(Long workflowId) { this.workflowId = workflowId; }
        public Integer getVersion() { return version; }
        public void setVersion(Integer version) { this.version = version; }
        public String getVersionLabel() { return versionLabel; }
        public void setVersionLabel(String versionLabel) { this.versionLabel = versionLabel; }
        public String getDefinitionJson() { return definitionJson; }
        public void setDefinitionJson(String definitionJson) { this.definitionJson = definitionJson; }
        public String getDefinitionHash() { return definitionHash; }
        public void setDefinitionHash(String definitionHash) { this.definitionHash = definitionHash; }
        public String getSchemaVersion() { return schemaVersion; }
        public void setSchemaVersion(String schemaVersion) { this.schemaVersion = schemaVersion; }
        public String getDependencyHash() { return dependencyHash; }
        public void setDependencyHash(String dependencyHash) { this.dependencyHash = dependencyHash; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getPublishedAt() { return publishedAt; }
        public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }
}