package com.example.platform.tool.infrastructure.tool;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * ai_tool_config / ai_tool_version 两表 MyBatis Mapper（M5.1）。
 *
 * <p>SQL 全部参数化；所有查询/更新带 tenant_id。
 * ⚠️ JSONB 列写入用 CAST(... AS jsonb)，读取用 ::text 保持文本。
 */
@Mapper
public interface ToolMapper {

    // ------------------------------------------------------------------ config

    @Insert("INSERT INTO ai_tool_config (id, tenant_id, code, name, description, tool_type, "
            + "ownership_type, published_version_id, status, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{code}, #{name}, #{description}, #{toolType}, "
            + "#{ownershipType}, #{publishedVersionId}, #{status}, #{createdAt}, #{updatedAt}, 0)")
    int insertTool(ToolRow row);

    @Select("SELECT id, tenant_id, code, name, description, tool_type, ownership_type, "
            + "published_version_id, status, created_at, updated_at, row_version "
            + "FROM ai_tool_config WHERE tenant_id = #{tenantId} AND id = #{toolId}")
    ToolRow findTool(@Param("tenantId") long tenantId, @Param("toolId") long toolId);

    @Select("SELECT id, tenant_id, code, name, description, tool_type, ownership_type, "
            + "published_version_id, status, created_at, updated_at, row_version "
            + "FROM ai_tool_config WHERE tenant_id = #{tenantId} AND code = #{code}")
    ToolRow findToolByCode(@Param("tenantId") long tenantId, @Param("code") String code);

    @Select("SELECT id, tenant_id, code, name, description, tool_type, ownership_type, "
            + "published_version_id, status, created_at, updated_at, row_version "
            + "FROM ai_tool_config WHERE tenant_id = #{tenantId} ORDER BY id DESC "
            + "LIMIT #{limit} OFFSET #{offset}")
    List<ToolRow> listTools(@Param("tenantId") long tenantId, @Param("limit") int limit,
                            @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_tool_config WHERE tenant_id = #{tenantId}")
    long countTools(@Param("tenantId") long tenantId);

    @Update("UPDATE ai_tool_config SET published_version_id = #{versionId}, status = #{status}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{toolId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateToolPublished(@Param("tenantId") long tenantId, @Param("toolId") long toolId,
                            @Param("versionId") long versionId, @Param("status") String status,
                            @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_tool_config SET status = #{status}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{toolId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateToolStatus(@Param("tenantId") long tenantId, @Param("toolId") long toolId,
                         @Param("status") String status,
                         @Param("expectedRowVersion") long expectedRowVersion);

    // ----------------------------------------------------------------- version

    @Insert("INSERT INTO ai_tool_version (id, tenant_id, tool_id, version, version_label, "
            + "input_schema, output_schema, execution_config, security_policy, risk_level, "
            + "definition_hash, schema_version, status, published_at, created_at, updated_at, "
            + "row_version) VALUES (#{id}, #{tenantId}, #{toolId}, #{version}, #{versionLabel}, "
            + "CAST(#{inputSchemaJson} AS jsonb), CAST(#{outputSchemaJson} AS jsonb), "
            + "CAST(#{executionConfigJson} AS jsonb), CAST(#{securityPolicyJson} AS jsonb), "
            + "#{riskLevel}, #{definitionHash}, #{schemaVersion}, #{status}, #{publishedAt}, "
            + "#{createdAt}, #{updatedAt}, 0)")
    int insertVersion(ToolVersionRow row);

    @Select("SELECT id, tenant_id, tool_id, version, version_label, "
            + "input_schema::text AS input_schema_json, output_schema::text AS output_schema_json, "
            + "execution_config::text AS execution_config_json, "
            + "security_policy::text AS security_policy_json, risk_level, definition_hash, "
            + "schema_version, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_tool_version WHERE tenant_id = #{tenantId} AND id = #{versionId}")
    ToolVersionRow findVersion(@Param("tenantId") long tenantId,
                               @Param("versionId") long versionId);

    @Select("SELECT id, tenant_id, tool_id, version, version_label, "
            + "input_schema::text AS input_schema_json, output_schema::text AS output_schema_json, "
            + "execution_config::text AS execution_config_json, "
            + "security_policy::text AS security_policy_json, risk_level, definition_hash, "
            + "schema_version, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_tool_version WHERE tenant_id = #{tenantId} AND tool_id = #{toolId} "
            + "AND id = #{versionId}")
    ToolVersionRow findVersionOwned(@Param("tenantId") long tenantId,
                                    @Param("toolId") long toolId,
                                    @Param("versionId") long versionId);

    @Select("SELECT id, tenant_id, tool_id, version, version_label, "
            + "input_schema::text AS input_schema_json, output_schema::text AS output_schema_json, "
            + "execution_config::text AS execution_config_json, "
            + "security_policy::text AS security_policy_json, risk_level, definition_hash, "
            + "schema_version, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_tool_version WHERE tenant_id = #{tenantId} AND tool_id = #{toolId} "
            + "ORDER BY version DESC")
    List<ToolVersionRow> listVersions(@Param("tenantId") long tenantId,
                                      @Param("toolId") long toolId);

    @Select("SELECT id, tenant_id, tool_id, version, version_label, "
            + "input_schema::text AS input_schema_json, output_schema::text AS output_schema_json, "
            + "execution_config::text AS execution_config_json, "
            + "security_policy::text AS security_policy_json, risk_level, definition_hash, "
            + "schema_version, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_tool_version WHERE tenant_id = #{tenantId} AND tool_id = #{toolId} "
            + "ORDER BY version DESC LIMIT 1")
    ToolVersionRow findLatestVersion(@Param("tenantId") long tenantId,
                                     @Param("toolId") long toolId);

    @Update("UPDATE ai_tool_version SET status = 'PUBLISHED', published_at = #{publishedAt}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND status IN ('DRAFT', 'VALIDATED') AND row_version = #{expectedRowVersion}")
    int publishVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                       @Param("publishedAt") Instant publishedAt,
                       @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_tool_version SET status = 'REVOKED', updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND status = 'PUBLISHED' AND row_version = #{expectedRowVersion}")
    int revokeVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                      @Param("expectedRowVersion") long expectedRowVersion);

    // ------------------------------------------------------------------- rows

    /** ai_tool_config 行。 */
    class ToolRow {
        private Long id;
        private Long tenantId;
        private String code;
        private String name;
        private String description;
        private String toolType;
        private String ownershipType;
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
        public String getToolType() { return toolType; }
        public void setToolType(String toolType) { this.toolType = toolType; }
        public String getOwnershipType() { return ownershipType; }
        public void setOwnershipType(String ownershipType) { this.ownershipType = ownershipType; }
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

    /** ai_tool_version 行。 */
    class ToolVersionRow {
        private Long id;
        private Long tenantId;
        private Long toolId;
        private Integer version;
        private String versionLabel;
        private String inputSchemaJson;
        private String outputSchemaJson;
        private String executionConfigJson;
        private String securityPolicyJson;
        private String riskLevel;
        private String definitionHash;
        private String schemaVersion;
        private String status;
        private Instant publishedAt;
        private Instant createdAt;
        private Instant updatedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getToolId() { return toolId; }
        public void setToolId(Long toolId) { this.toolId = toolId; }
        public Integer getVersion() { return version; }
        public void setVersion(Integer version) { this.version = version; }
        public String getVersionLabel() { return versionLabel; }
        public void setVersionLabel(String versionLabel) { this.versionLabel = versionLabel; }
        public String getInputSchemaJson() { return inputSchemaJson; }
        public void setInputSchemaJson(String inputSchemaJson) { this.inputSchemaJson = inputSchemaJson; }
        public String getOutputSchemaJson() { return outputSchemaJson; }
        public void setOutputSchemaJson(String outputSchemaJson) { this.outputSchemaJson = outputSchemaJson; }
        public String getExecutionConfigJson() { return executionConfigJson; }
        public void setExecutionConfigJson(String executionConfigJson) { this.executionConfigJson = executionConfigJson; }
        public String getSecurityPolicyJson() { return securityPolicyJson; }
        public void setSecurityPolicyJson(String securityPolicyJson) { this.securityPolicyJson = securityPolicyJson; }
        public String getRiskLevel() { return riskLevel; }
        public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }
        public String getDefinitionHash() { return definitionHash; }
        public void setDefinitionHash(String definitionHash) { this.definitionHash = definitionHash; }
        public String getSchemaVersion() { return schemaVersion; }
        public void setSchemaVersion(String schemaVersion) { this.schemaVersion = schemaVersion; }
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