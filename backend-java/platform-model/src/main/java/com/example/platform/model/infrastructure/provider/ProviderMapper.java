package com.example.platform.model.infrastructure.provider;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * Provider / Model / ModelVersion 三表 MyBatis Mapper（infrastructure；表所有权 model）。
 *
 * <p>SQL 全部参数化；所有查询/更新带 tenant_id。
 */
@Mapper
public interface ProviderMapper {

    // ---------------------------------------------------------------- provider

    @Insert("INSERT INTO ai_provider_config "
            + "(id, tenant_id, code, name, provider_type, base_url, api_protocol, auth_type, "
            + "connection_config, egress_policy, timeout_config, status, description, "
            + "created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{code}, #{name}, #{providerType}, #{baseUrl}, "
            + "#{apiProtocol}, #{authType}, CAST(#{connectionConfig} AS jsonb), "
            + "CAST(#{egressPolicy} AS jsonb), CAST(#{timeoutConfig} AS jsonb), #{status}, "
            + "#{description}, #{createdAt}, #{updatedAt}, 0)")
    int insertProvider(ProviderRow row);

    @Select("SELECT id, tenant_id, code, name, provider_type, base_url, api_protocol, auth_type, "
            + "connection_config::text AS connection_config, egress_policy::text AS egress_policy, "
            + "timeout_config::text AS timeout_config, status, description, created_at, updated_at, "
            + "row_version FROM ai_provider_config "
            + "WHERE tenant_id = #{tenantId} AND id = #{providerId}")
    ProviderRow findProvider(@Param("tenantId") long tenantId, @Param("providerId") long providerId);

    @Select("SELECT id, tenant_id, code, name, provider_type, base_url, api_protocol, auth_type, "
            + "connection_config::text AS connection_config, egress_policy::text AS egress_policy, "
            + "timeout_config::text AS timeout_config, status, description, created_at, updated_at, "
            + "row_version FROM ai_provider_config "
            + "WHERE tenant_id = #{tenantId} AND code = #{code}")
    ProviderRow findProviderByCode(@Param("tenantId") long tenantId, @Param("code") String code);

    @Select("SELECT id, tenant_id, code, name, provider_type, base_url, api_protocol, auth_type, "
            + "connection_config::text AS connection_config, egress_policy::text AS egress_policy, "
            + "timeout_config::text AS timeout_config, status, description, created_at, updated_at, "
            + "row_version FROM ai_provider_config "
            + "WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<ProviderRow> listProviders(@Param("tenantId") long tenantId, @Param("limit") int limit,
                                    @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_provider_config WHERE tenant_id = #{tenantId}")
    long countProviders(@Param("tenantId") long tenantId);

    @Update("UPDATE ai_provider_config SET name = #{name}, base_url = #{baseUrl}, "
            + "description = #{description}, connection_config = CAST(#{connectionConfig} AS jsonb), "
            + "egress_policy = CAST(#{egressPolicy} AS jsonb), "
            + "timeout_config = CAST(#{timeoutConfig} AS jsonb), "
            + "updated_at = #{updatedAt}, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{providerId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateProvider(@Param("tenantId") long tenantId, @Param("providerId") long providerId,
                       @Param("name") String name, @Param("baseUrl") String baseUrl,
                       @Param("description") String description,
                       @Param("connectionConfig") String connectionConfig,
                       @Param("egressPolicy") String egressPolicy,
                       @Param("timeoutConfig") String timeoutConfig,
                       @Param("updatedAt") Instant updatedAt,
                       @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_provider_config SET status = #{status}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{providerId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateProviderStatus(@Param("tenantId") long tenantId, @Param("providerId") long providerId,
                             @Param("status") String status,
                             @Param("expectedRowVersion") long expectedRowVersion);

    // ------------------------------------------------------------ model config

    @Insert("INSERT INTO ai_model_config "
            + "(id, tenant_id, provider_id, code, name, model_code, model_family, model_type, "
            + "status, description, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{providerId}, #{code}, #{name}, #{modelCode}, "
            + "#{modelFamily}, #{modelType}, #{status}, #{description}, #{createdAt}, #{updatedAt}, 0)")
    int insertModel(ModelRow row);

    @Select("SELECT id, tenant_id, provider_id, code, name, model_code, model_family, model_type, "
            + "published_version_id, status, description, created_at, updated_at, row_version "
            + "FROM ai_model_config WHERE tenant_id = #{tenantId} AND id = #{modelId}")
    ModelRow findModel(@Param("tenantId") long tenantId, @Param("modelId") long modelId);

    @Select("SELECT id, tenant_id, provider_id, code, name, model_code, model_family, model_type, "
            + "published_version_id, status, description, created_at, updated_at, row_version "
            + "FROM ai_model_config WHERE tenant_id = #{tenantId} AND provider_id = #{providerId} "
            + "AND code = #{code}")
    ModelRow findModelByCode(@Param("tenantId") long tenantId,
                             @Param("providerId") long providerId, @Param("code") String code);

    @Select("<script>SELECT id, tenant_id, provider_id, code, name, model_code, model_family, "
            + "model_type, published_version_id, status, description, created_at, updated_at, "
            + "row_version FROM ai_model_config WHERE tenant_id = #{tenantId} "
            + "<if test='providerId != null'>AND provider_id = #{providerId} </if>"
            + "ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<ModelRow> listModels(@Param("tenantId") long tenantId,
                              @Param("providerId") Long providerId,
                              @Param("limit") int limit, @Param("offset") int offset);

    @Select("<script>SELECT count(*) FROM ai_model_config WHERE tenant_id = #{tenantId} "
            + "<if test='providerId != null'>AND provider_id = #{providerId} </if></script>")
    long countModels(@Param("tenantId") long tenantId, @Param("providerId") Long providerId);

    @Update("UPDATE ai_model_config SET published_version_id = #{versionId}, status = #{status}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{modelId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateModelPublishedVersion(@Param("tenantId") long tenantId, @Param("modelId") long modelId,
                                    @Param("versionId") long versionId, @Param("status") String status,
                                    @Param("expectedRowVersion") long expectedRowVersion);

    // --------------------------------------------------------- model version

    @Insert("INSERT INTO ai_model_version "
            + "(id, tenant_id, model_id, version, version_label, capabilities_json, profile_json, "
            + "price_version, pricing_snapshot, schema_version, definition_hash, status, "
            + "published_at, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{modelId}, #{version}, #{versionLabel}, "
            + "CAST(#{capabilitiesJson} AS jsonb), CAST(#{profileJson} AS jsonb), #{priceVersion}, "
            + "CAST(#{pricingSnapshotJson} AS jsonb), #{schemaVersion}, #{definitionHash}, "
            + "#{status}, #{publishedAt}, #{createdAt}, #{updatedAt}, 0)")
    int insertModelVersion(ModelVersionRow row);

    @Select("SELECT id, tenant_id, model_id, version, version_label, capabilities_json::text AS "
            + "capabilities_json, profile_json::text AS profile_json, price_version, "
            + "pricing_snapshot::text AS pricing_snapshot_json, schema_version, definition_hash, "
            + "status, published_at, created_at, updated_at, row_version "
            + "FROM ai_model_version WHERE tenant_id = #{tenantId} AND id = #{versionId}")
    ModelVersionRow findModelVersion(@Param("tenantId") long tenantId,
                                     @Param("versionId") long versionId);

    @Select("SELECT id, tenant_id, model_id, version, version_label, capabilities_json::text AS "
            + "capabilities_json, profile_json::text AS profile_json, price_version, "
            + "pricing_snapshot::text AS pricing_snapshot_json, schema_version, definition_hash, "
            + "status, published_at, created_at, updated_at, row_version "
            + "FROM ai_model_version WHERE tenant_id = #{tenantId} AND model_id = #{modelId} "
            + "ORDER BY version DESC")
    List<ModelVersionRow> listModelVersions(@Param("tenantId") long tenantId,
                                            @Param("modelId") long modelId);

    @Select("SELECT id, tenant_id, model_id, version, version_label, capabilities_json::text AS "
            + "capabilities_json, profile_json::text AS profile_json, price_version, "
            + "pricing_snapshot::text AS pricing_snapshot_json, schema_version, definition_hash, "
            + "status, published_at, created_at, updated_at, row_version "
            + "FROM ai_model_version WHERE tenant_id = #{tenantId} AND model_id = #{modelId} "
            + "ORDER BY version DESC LIMIT 1")
    ModelVersionRow findLatestModelVersion(@Param("tenantId") long tenantId,
                                           @Param("modelId") long modelId);

    @Update("UPDATE ai_model_version SET status = 'PUBLISHED', published_at = #{publishedAt}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND status IN ('DRAFT', 'VALIDATED') AND row_version = #{expectedRowVersion}")
    int publishModelVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                            @Param("publishedAt") Instant publishedAt,
                            @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_model_version SET status = 'REVOKED', "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{versionId} AND status = 'PUBLISHED' "
            + "AND row_version = #{expectedRowVersion}")
    int revokeModelVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                           @Param("expectedRowVersion") long expectedRowVersion);

    /** Provider 行。 */
    class ProviderRow {
        private Long id;
        private Long tenantId;
        private String code;
        private String name;
        private String providerType;
        private String baseUrl;
        private String apiProtocol;
        private String authType;
        private String connectionConfig;
        private String egressPolicy;
        private String timeoutConfig;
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
        public String getProviderType() { return providerType; }
        public void setProviderType(String providerType) { this.providerType = providerType; }
        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getApiProtocol() { return apiProtocol; }
        public void setApiProtocol(String apiProtocol) { this.apiProtocol = apiProtocol; }
        public String getAuthType() { return authType; }
        public void setAuthType(String authType) { this.authType = authType; }
        public String getConnectionConfig() { return connectionConfig; }
        public void setConnectionConfig(String connectionConfig) { this.connectionConfig = connectionConfig; }
        public String getEgressPolicy() { return egressPolicy; }
        public void setEgressPolicy(String egressPolicy) { this.egressPolicy = egressPolicy; }
        public String getTimeoutConfig() { return timeoutConfig; }
        public void setTimeoutConfig(String timeoutConfig) { this.timeoutConfig = timeoutConfig; }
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

    /** Model 行。 */
    class ModelRow {
        private Long id;
        private Long tenantId;
        private Long providerId;
        private String code;
        private String name;
        private String modelCode;
        private String modelFamily;
        private String modelType;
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
        public Long getProviderId() { return providerId; }
        public void setProviderId(Long providerId) { this.providerId = providerId; }
        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getModelCode() { return modelCode; }
        public void setModelCode(String modelCode) { this.modelCode = modelCode; }
        public String getModelFamily() { return modelFamily; }
        public void setModelFamily(String modelFamily) { this.modelFamily = modelFamily; }
        public String getModelType() { return modelType; }
        public void setModelType(String modelType) { this.modelType = modelType; }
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

    /** ModelVersion 行。 */
    class ModelVersionRow {
        private Long id;
        private Long tenantId;
        private Long modelId;
        private Integer version;
        private String versionLabel;
        private String capabilitiesJson;
        private String profileJson;
        private String priceVersion;
        private String pricingSnapshotJson;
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
        public Long getModelId() { return modelId; }
        public void setModelId(Long modelId) { this.modelId = modelId; }
        public Integer getVersion() { return version; }
        public void setVersion(Integer version) { this.version = version; }
        public String getVersionLabel() { return versionLabel; }
        public void setVersionLabel(String versionLabel) { this.versionLabel = versionLabel; }
        public String getCapabilitiesJson() { return capabilitiesJson; }
        public void setCapabilitiesJson(String capabilitiesJson) { this.capabilitiesJson = capabilitiesJson; }
        public String getProfileJson() { return profileJson; }
        public void setProfileJson(String profileJson) { this.profileJson = profileJson; }
        public String getPriceVersion() { return priceVersion; }
        public void setPriceVersion(String priceVersion) { this.priceVersion = priceVersion; }
        public String getPricingSnapshotJson() { return pricingSnapshotJson; }
        public void setPricingSnapshotJson(String pricingSnapshotJson) { this.pricingSnapshotJson = pricingSnapshotJson; }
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