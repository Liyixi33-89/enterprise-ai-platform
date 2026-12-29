package com.example.platform.agent.infrastructure;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * ai_agent_config / ai_agent_version / ai_agent_tool 三表 MyBatis Mapper（M5.1）。
 *
 * <p>SQL 全部参数化；所有查询/更新带 tenant_id。
 */
@Mapper
public interface AgentMapper {

    // ------------------------------------------------------------------ agent

    @Insert("INSERT INTO ai_agent_config (id, tenant_id, code, name, description, agent_type, "
            + "published_version_id, status, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{code}, #{name}, #{description}, #{agentType}, "
            + "#{publishedVersionId}, #{status}, #{createdAt}, #{updatedAt}, 0)")
    int insertAgent(AgentRow row);

    @Select("SELECT id, tenant_id, code, name, description, agent_type, published_version_id, "
            + "status, created_at, updated_at, row_version FROM ai_agent_config "
            + "WHERE tenant_id = #{tenantId} AND id = #{agentId}")
    AgentRow findAgent(@Param("tenantId") long tenantId, @Param("agentId") long agentId);

    @Select("SELECT id, tenant_id, code, name, description, agent_type, published_version_id, "
            + "status, created_at, updated_at, row_version FROM ai_agent_config "
            + "WHERE tenant_id = #{tenantId} AND code = #{code}")
    AgentRow findAgentByCode(@Param("tenantId") long tenantId, @Param("code") String code);

    @Select("SELECT id, tenant_id, code, name, description, agent_type, published_version_id, "
            + "status, created_at, updated_at, row_version FROM ai_agent_config "
            + "WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<AgentRow> listAgents(@Param("tenantId") long tenantId, @Param("limit") int limit,
                              @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_agent_config WHERE tenant_id = #{tenantId}")
    long countAgents(@Param("tenantId") long tenantId);

    @Update("UPDATE ai_agent_config SET published_version_id = #{versionId}, status = #{status}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{agentId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateAgentPublished(@Param("tenantId") long tenantId, @Param("agentId") long agentId,
                             @Param("versionId") long versionId, @Param("status") String status,
                             @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_agent_config SET status = #{status}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{agentId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateAgentStatus(@Param("tenantId") long tenantId, @Param("agentId") long agentId,
                          @Param("status") String status,
                          @Param("expectedRowVersion") long expectedRowVersion);

    // ---------------------------------------------------------------- version

    @Insert("INSERT INTO ai_agent_version (id, tenant_id, agent_id, version, version_label, "
            + "definition_json, definition_hash, schema_version, dependency_hash, status, "
            + "published_at, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{agentId}, #{version}, #{versionLabel}, "
            + "CAST(#{definitionJson} AS jsonb), #{definitionHash}, #{schemaVersion}, "
            + "#{dependencyHash}, #{status}, #{publishedAt}, #{createdAt}, #{updatedAt}, 0)")
    int insertVersion(AgentVersionRow row);

    @Select("SELECT id, tenant_id, agent_id, version, version_label, "
            + "definition_json::text AS definition_json, definition_hash, schema_version, "
            + "dependency_hash, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_agent_version WHERE tenant_id = #{tenantId} AND id = #{versionId}")
    AgentVersionRow findVersion(@Param("tenantId") long tenantId,
                                @Param("versionId") long versionId);

    @Select("SELECT id, tenant_id, agent_id, version, version_label, "
            + "definition_json::text AS definition_json, definition_hash, schema_version, "
            + "dependency_hash, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_agent_version WHERE tenant_id = #{tenantId} AND agent_id = #{agentId} "
            + "AND id = #{versionId}")
    AgentVersionRow findVersionOwned(@Param("tenantId") long tenantId,
                                     @Param("agentId") long agentId,
                                     @Param("versionId") long versionId);

    @Select("SELECT id, tenant_id, agent_id, version, version_label, "
            + "definition_json::text AS definition_json, definition_hash, schema_version, "
            + "dependency_hash, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_agent_version WHERE tenant_id = #{tenantId} AND agent_id = #{agentId} "
            + "ORDER BY version DESC")
    List<AgentVersionRow> listVersions(@Param("tenantId") long tenantId,
                                       @Param("agentId") long agentId);

    @Select("SELECT id, tenant_id, agent_id, version, version_label, "
            + "definition_json::text AS definition_json, definition_hash, schema_version, "
            + "dependency_hash, status, published_at, created_at, updated_at, row_version "
            + "FROM ai_agent_version WHERE tenant_id = #{tenantId} AND agent_id = #{agentId} "
            + "ORDER BY version DESC LIMIT 1")
    AgentVersionRow findLatestVersion(@Param("tenantId") long tenantId,
                                      @Param("agentId") long agentId);

    @Update("UPDATE ai_agent_version SET status = 'PUBLISHED', published_at = #{publishedAt}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND status IN ('DRAFT', 'VALIDATED') AND row_version = #{expectedRowVersion}")
    int publishVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                       @Param("publishedAt") Instant publishedAt,
                       @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_agent_version SET status = 'REVOKED', updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND status = 'PUBLISHED' AND row_version = #{expectedRowVersion}")
    int revokeVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                      @Param("expectedRowVersion") long expectedRowVersion);

    // ---------------------------------------------------------------- binding

    @Insert("INSERT INTO ai_agent_tool (id, tenant_id, agent_id, agent_version_id, tool_id, "
            + "tool_version_id, binding_code, binding_config, enabled, created_at, updated_at, "
            + "row_version) VALUES (#{id}, #{tenantId}, #{agentId}, #{agentVersionId}, #{toolId}, "
            + "#{toolVersionId}, #{bindingCode}, CAST(#{bindingConfigJson} AS jsonb), "
            + "#{enabled}, #{createdAt}, #{updatedAt}, 0)")
    int insertBinding(BindingRow row);

    @Select("SELECT id, tenant_id, agent_id, agent_version_id, tool_id, tool_version_id, "
            + "binding_code, binding_config::text AS binding_config_json, enabled, "
            + "created_at, updated_at, row_version FROM ai_agent_tool "
            + "WHERE tenant_id = #{tenantId} AND agent_version_id = #{agentVersionId} "
            + "ORDER BY id")
    List<BindingRow> listBindings(@Param("tenantId") long tenantId,
                                  @Param("agentVersionId") long agentVersionId);

    @Select("SELECT id, tenant_id, agent_id, agent_version_id, tool_id, tool_version_id, "
            + "binding_code, binding_config::text AS binding_config_json, enabled, "
            + "created_at, updated_at, row_version FROM ai_agent_tool "
            + "WHERE tenant_id = #{tenantId} AND agent_version_id = #{agentVersionId} "
            + "AND binding_code = #{code}")
    BindingRow findBindingByCode(@Param("tenantId") long tenantId,
                                 @Param("agentVersionId") long agentVersionId,
                                 @Param("code") String code);

    @Delete("DELETE FROM ai_agent_tool WHERE tenant_id = #{tenantId} AND id = #{bindingId}")
    int deleteBinding(@Param("tenantId") long tenantId, @Param("bindingId") long bindingId);

    @Update("UPDATE ai_agent_tool SET enabled = #{enabled}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{bindingId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateBindingEnabled(@Param("tenantId") long tenantId, @Param("bindingId") long bindingId,
                             @Param("enabled") boolean enabled,
                             @Param("expectedRowVersion") long expectedRowVersion);

    // ------------------------------------------------------------------- rows

    /** ai_agent_config 行。 */
    class AgentRow {
        private Long id;
        private Long tenantId;
        private String code;
        private String name;
        private String description;
        private String agentType;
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
        public String getAgentType() { return agentType; }
        public void setAgentType(String agentType) { this.agentType = agentType; }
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

    /** ai_agent_version 行。 */
    class AgentVersionRow {
        private Long id;
        private Long tenantId;
        private Long agentId;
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
        public Long getAgentId() { return agentId; }
        public void setAgentId(Long agentId) { this.agentId = agentId; }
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

    /** ai_agent_tool 行。 */
    class BindingRow {
        private Long id;
        private Long tenantId;
        private Long agentId;
        private Long agentVersionId;
        private Long toolId;
        private Long toolVersionId;
        private String bindingCode;
        private String bindingConfigJson;
        private Boolean enabled;
        private Instant createdAt;
        private Instant updatedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getAgentId() { return agentId; }
        public void setAgentId(Long agentId) { this.agentId = agentId; }
        public Long getAgentVersionId() { return agentVersionId; }
        public void setAgentVersionId(Long agentVersionId) { this.agentVersionId = agentVersionId; }
        public Long getToolId() { return toolId; }
        public void setToolId(Long toolId) { this.toolId = toolId; }
        public Long getToolVersionId() { return toolVersionId; }
        public void setToolVersionId(Long toolVersionId) { this.toolVersionId = toolVersionId; }
        public String getBindingCode() { return bindingCode; }
        public void setBindingCode(String bindingCode) { this.bindingCode = bindingCode; }
        public String getBindingConfigJson() { return bindingConfigJson; }
        public void setBindingConfigJson(String bindingConfigJson) { this.bindingConfigJson = bindingConfigJson; }
        public Boolean getEnabled() { return enabled; }
        public void setEnabled(Boolean enabled) { this.enabled = enabled; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }
}