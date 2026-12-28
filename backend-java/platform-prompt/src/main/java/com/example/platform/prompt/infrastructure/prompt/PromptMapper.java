package com.example.platform.prompt.infrastructure.prompt;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * ai_prompt / ai_prompt_version 两表 MyBatis Mapper（infrastructure；表所有权 prompt）。
 *
 * <p>SQL 全部参数化；所有查询/更新带 tenant_id。
 */
@Mapper
public interface PromptMapper {

    // ------------------------------------------------------------------ prompt

    @Insert("INSERT INTO ai_prompt (id, tenant_id, code, name, prompt_type, status, description, "
            + "created_at, updated_at, row_version) VALUES (#{id}, #{tenantId}, #{code}, #{name}, "
            + "#{promptType}, #{status}, #{description}, #{createdAt}, #{updatedAt}, 0)")
    int insertPrompt(PromptRow row);

    @Select("SELECT id, tenant_id, code, name, prompt_type, published_version_id, status, "
            + "description, created_at, updated_at, row_version FROM ai_prompt "
            + "WHERE tenant_id = #{tenantId} AND id = #{promptId}")
    PromptRow findPrompt(@Param("tenantId") long tenantId, @Param("promptId") long promptId);

    @Select("SELECT id, tenant_id, code, name, prompt_type, published_version_id, status, "
            + "description, created_at, updated_at, row_version FROM ai_prompt "
            + "WHERE tenant_id = #{tenantId} AND code = #{code}")
    PromptRow findPromptByCode(@Param("tenantId") long tenantId, @Param("code") String code);

    @Select("<script>SELECT id, tenant_id, code, name, prompt_type, published_version_id, status, "
            + "description, created_at, updated_at, row_version FROM ai_prompt "
            + "WHERE tenant_id = #{tenantId} "
            + "<if test='promptType != null'>AND prompt_type = #{promptType} </if>"
            + "ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<PromptRow> listPrompts(@Param("tenantId") long tenantId,
                                @Param("promptType") String promptType,
                                @Param("limit") int limit, @Param("offset") int offset);

    @Select("<script>SELECT count(*) FROM ai_prompt WHERE tenant_id = #{tenantId} "
            + "<if test='promptType != null'>AND prompt_type = #{promptType} </if></script>")
    long countPrompts(@Param("tenantId") long tenantId, @Param("promptType") String promptType);

    @Update("UPDATE ai_prompt SET published_version_id = #{versionId}, status = #{status}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{promptId} "
            + "AND row_version = #{expectedRowVersion}")
    int updatePromptPublished(@Param("tenantId") long tenantId, @Param("promptId") long promptId,
                              @Param("versionId") long versionId, @Param("status") String status,
                              @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_prompt SET status = #{status}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{promptId} "
            + "AND row_version = #{expectedRowVersion}")
    int updatePromptStatus(@Param("tenantId") long tenantId, @Param("promptId") long promptId,
                           @Param("status") String status,
                           @Param("expectedRowVersion") long expectedRowVersion);

    // ----------------------------------------------------------------- version

    @Insert("INSERT INTO ai_prompt_version (id, tenant_id, prompt_id, version, version_label, "
            + "template_format, template, variables_json, schema_version, definition_hash, status, "
            + "published_at, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{promptId}, #{version}, #{versionLabel}, "
            + "#{templateFormat}, CAST(#{templateJson} AS jsonb), "
            + "CAST(#{variablesJson} AS jsonb), #{schemaVersion}, #{definitionHash}, #{status}, "
            + "#{publishedAt}, #{createdAt}, #{updatedAt}, 0)")
    int insertVersion(PromptVersionRow row);

    @Select("SELECT id, tenant_id, prompt_id, version, version_label, template_format, "
            + "template::text AS template_json, variables_json::text AS variables_json, "
            + "schema_version, definition_hash, status, published_at, created_at, updated_at, "
            + "row_version FROM ai_prompt_version WHERE tenant_id = #{tenantId} AND id = #{versionId}")
    PromptVersionRow findVersion(@Param("tenantId") long tenantId,
                                 @Param("versionId") long versionId);

    @Select("SELECT id, tenant_id, prompt_id, version, version_label, template_format, "
            + "template::text AS template_json, variables_json::text AS variables_json, "
            + "schema_version, definition_hash, status, published_at, created_at, updated_at, "
            + "row_version FROM ai_prompt_version WHERE tenant_id = #{tenantId} "
            + "AND prompt_id = #{promptId} ORDER BY version DESC")
    List<PromptVersionRow> listVersions(@Param("tenantId") long tenantId,
                                        @Param("promptId") long promptId);

    @Select("SELECT id, tenant_id, prompt_id, version, version_label, template_format, "
            + "template::text AS template_json, variables_json::text AS variables_json, "
            + "schema_version, definition_hash, status, published_at, created_at, updated_at, "
            + "row_version FROM ai_prompt_version WHERE tenant_id = #{tenantId} "
            + "AND prompt_id = #{promptId} ORDER BY version DESC LIMIT 1")
    PromptVersionRow findLatestVersion(@Param("tenantId") long tenantId,
                                       @Param("promptId") long promptId);

    @Update("UPDATE ai_prompt_version SET status = 'PUBLISHED', published_at = #{publishedAt}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND status IN ('DRAFT', 'VALIDATED') AND row_version = #{expectedRowVersion}")
    int publishVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                       @Param("publishedAt") Instant publishedAt,
                       @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_prompt_version SET status = 'REVOKED', updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND status = 'PUBLISHED' AND row_version = #{expectedRowVersion}")
    int revokeVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                      @Param("expectedRowVersion") long expectedRowVersion);

    /** ai_prompt 行。 */
    class PromptRow {
        private Long id;
        private Long tenantId;
        private String code;
        private String name;
        private String promptType;
        private Long publishedVersionId;
        private String status;
        private String description;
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
        public String getPromptType() { return promptType; }
        public void setPromptType(String promptType) { this.promptType = promptType; }
        public Long getPublishedVersionId() { return publishedVersionId; }
        public void setPublishedVersionId(Long publishedVersionId) { this.publishedVersionId = publishedVersionId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }

    /** ai_prompt_version 行。 */
    class PromptVersionRow {
        private Long id;
        private Long tenantId;
        private Long promptId;
        private Integer version;
        private String versionLabel;
        private String templateFormat;
        private String templateJson;
        private String variablesJson;
        private Integer schemaVersion;
        private String definitionHash;
        private String status;
        private Instant publishedAt;
        private Instant createdAt;
        private Instant updatedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getPromptId() { return promptId; }
        public void setPromptId(Long promptId) { this.promptId = promptId; }
        public Integer getVersion() { return version; }
        public void setVersion(Integer version) { this.version = version; }
        public String getVersionLabel() { return versionLabel; }
        public void setVersionLabel(String versionLabel) { this.versionLabel = versionLabel; }
        public String getTemplateFormat() { return templateFormat; }
        public void setTemplateFormat(String templateFormat) { this.templateFormat = templateFormat; }
        public String getTemplateJson() { return templateJson; }
        public void setTemplateJson(String templateJson) { this.templateJson = templateJson; }
        public String getVariablesJson() { return variablesJson; }
        public void setVariablesJson(String variablesJson) { this.variablesJson = variablesJson; }
        public Integer getSchemaVersion() { return schemaVersion; }
        public void setSchemaVersion(Integer schemaVersion) { this.schemaVersion = schemaVersion; }
        public String getDefinitionHash() { return definitionHash; }
        public void setDefinitionHash(String definitionHash) { this.definitionHash = definitionHash; }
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