package com.example.platform.knowledge.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * ai_knowledge_base / ai_document / ai_document_version 三表 MyBatis Mapper（M4.1）。
 *
 * <p>SQL 全部参数化；所有查询/更新带 tenant_id（DB-005 §15 租户隔离）。
 * ⚠️ {@code active_generation_id} 为跨库弱引用，不建外键（DB-005 AC-005）。
 */
@Mapper
public interface KnowledgeMapper {

    // ------------------------------------------------------------------- KB

    @Insert("INSERT INTO ai_knowledge_base (id, tenant_id, code, name, description, "
            + "profile_version, profile_hash, active_generation_id, status, generation_revision, "
            + "metadata_json, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{code}, #{name}, #{description}, #{profileVersion}, "
            + "#{profileHash}, #{activeGenerationId}, #{status}, #{generationRevision}, "
            + "CAST(#{metadataJson} AS jsonb), #{createdAt}, #{updatedAt}, 0)")
    int insertKnowledgeBase(KbRow row);

    @Select("SELECT id, tenant_id, code, name, description, profile_version, profile_hash, "
            + "active_generation_id, status, generation_revision, metadata_json::text AS metadata_json, "
            + "created_at, updated_at, row_version FROM ai_knowledge_base "
            + "WHERE tenant_id = #{tenantId} AND id = #{kbId}")
    KbRow findKnowledgeBase(@Param("tenantId") long tenantId, @Param("kbId") long kbId);

    @Select("SELECT id, tenant_id, code, name, description, profile_version, profile_hash, "
            + "active_generation_id, status, generation_revision, metadata_json::text AS metadata_json, "
            + "created_at, updated_at, row_version FROM ai_knowledge_base "
            + "WHERE tenant_id = #{tenantId} AND code = #{code}")
    KbRow findKnowledgeBaseByCode(@Param("tenantId") long tenantId, @Param("code") String code);

    @Select("SELECT id, tenant_id, code, name, description, profile_version, profile_hash, "
            + "active_generation_id, status, generation_revision, metadata_json::text AS metadata_json, "
            + "created_at, updated_at, row_version FROM ai_knowledge_base "
            + "WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<KbRow> listKnowledgeBases(@Param("tenantId") long tenantId, @Param("limit") int limit,
                                   @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_knowledge_base WHERE tenant_id = #{tenantId}")
    long countKnowledgeBases(@Param("tenantId") long tenantId);

    @Update("UPDATE ai_knowledge_base SET updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{kbId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateKbRowVersion(@Param("tenantId") long tenantId, @Param("kbId") long kbId,
                           @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_knowledge_base SET status = #{status}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{kbId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateKbStatus(@Param("tenantId") long tenantId, @Param("kbId") long kbId,
                       @Param("status") String status,
                       @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_knowledge_base SET active_generation_id = #{generationId}, "
            + "generation_revision = generation_revision + 1, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{kbId} "
            + "AND generation_revision = #{expectedRevision} "
            + "AND status IN ('ACTIVE', 'BUILDING')")
    int activateGeneration(@Param("tenantId") long tenantId, @Param("kbId") long kbId,
                           @Param("generationId") String generationId,
                           @Param("expectedRevision") long expectedRevision);

    // ------------------------------------------------------------ document

    @Insert("INSERT INTO ai_document (id, tenant_id, kb_id, name, description, active_version_id, "
            + "status, deleted_at, metadata_json, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{kbId}, #{name}, #{description}, #{activeVersionId}, "
            + "#{status}, #{deletedAt}, CAST(#{metadataJson} AS jsonb), #{createdAt}, #{updatedAt}, 0)")
    int insertDocument(DocumentRow row);

    @Select("SELECT id, tenant_id, kb_id, name, description, active_version_id, status, "
            + "deleted_at, metadata_json::text AS metadata_json, created_at, updated_at, row_version "
            + "FROM ai_document WHERE tenant_id = #{tenantId} AND id = #{documentId}")
    DocumentRow findDocument(@Param("tenantId") long tenantId,
                             @Param("documentId") long documentId);

    @Select("SELECT id, tenant_id, kb_id, name, description, active_version_id, status, "
            + "deleted_at, metadata_json::text AS metadata_json, created_at, updated_at, row_version "
            + "FROM ai_document WHERE tenant_id = #{tenantId} AND kb_id = #{kbId} "
            + "ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<DocumentRow> listDocuments(@Param("tenantId") long tenantId, @Param("kbId") long kbId,
                                    @Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_document WHERE tenant_id = #{tenantId} AND kb_id = #{kbId}")
    long countDocuments(@Param("tenantId") long tenantId, @Param("kbId") long kbId);

    @Update("UPDATE ai_document SET status = #{status}, deleted_at = #{deletedAt}, "
            + "active_version_id = #{activeVersionId}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{documentId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateDocumentStatus(@Param("tenantId") long tenantId, @Param("documentId") long documentId,
                             @Param("status") String status, @Param("deletedAt") Instant deletedAt,
                             @Param("activeVersionId") Long activeVersionId,
                             @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE ai_document SET active_version_id = #{versionId}, status = #{status}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{documentId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateDocumentActiveVersion(@Param("tenantId") long tenantId,
                                    @Param("documentId") long documentId,
                                    @Param("versionId") long versionId, @Param("status") String status,
                                    @Param("expectedRowVersion") long expectedRowVersion);

    // ------------------------------------------------------------- version

    @Insert("INSERT INTO ai_document_version (id, tenant_id, document_id, version, object_key, "
            + "sha256, file_size, mime, original_filename, status, processing_manifest_hash, "
            + "failure_code, failure_message, processed_at, created_at, updated_at, row_version) "
            + "VALUES (#{id}, #{tenantId}, #{documentId}, #{version}, #{objectKey}, #{sha256}, "
            + "#{fileSize}, #{mime}, #{originalFilename}, #{status}, #{processingManifestHash}, "
            + "#{failureCode}, #{failureMessage}, #{processedAt}, #{createdAt}, #{updatedAt}, 0)")
    int insertVersion(VersionRow row);

    @Select("SELECT id, tenant_id, document_id, version, object_key, sha256, file_size, mime, "
            + "original_filename, status, processing_manifest_hash, failure_code, failure_message, "
            + "processed_at, created_at, updated_at, row_version FROM ai_document_version "
            + "WHERE tenant_id = #{tenantId} AND id = #{versionId}")
    VersionRow findVersion(@Param("tenantId") long tenantId, @Param("versionId") long versionId);

    @Select("SELECT id, tenant_id, document_id, version, object_key, sha256, file_size, mime, "
            + "original_filename, status, processing_manifest_hash, failure_code, failure_message, "
            + "processed_at, created_at, updated_at, row_version FROM ai_document_version "
            + "WHERE tenant_id = #{tenantId} AND document_id = #{documentId} ORDER BY version DESC")
    List<VersionRow> listVersions(@Param("tenantId") long tenantId,
                                  @Param("documentId") long documentId);

    @Select("SELECT id, tenant_id, document_id, version, object_key, sha256, file_size, mime, "
            + "original_filename, status, processing_manifest_hash, failure_code, failure_message, "
            + "processed_at, created_at, updated_at, row_version FROM ai_document_version "
            + "WHERE tenant_id = #{tenantId} AND document_id = #{documentId} "
            + "ORDER BY version DESC LIMIT 1")
    VersionRow findLatestVersion(@Param("tenantId") long tenantId,
                                 @Param("documentId") long documentId);

    @Update("UPDATE ai_document_version SET status = #{status}, failure_code = #{failureCode}, "
            + "failure_message = #{failureMessage}, "
            + "processing_manifest_hash = #{processingManifestHash}, processed_at = #{processedAt}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{versionId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateVersionStatus(@Param("tenantId") long tenantId, @Param("versionId") long versionId,
                            @Param("status") String status,
                            @Param("failureCode") String failureCode,
                            @Param("failureMessage") String failureMessage,
                            @Param("processingManifestHash") String processingManifestHash,
                            @Param("processedAt") Instant processedAt,
                            @Param("expectedRowVersion") long expectedRowVersion);

    // --------------------------------------------------------------- rows

    /** ai_knowledge_base 行。 */
    class KbRow {
        private Long id;
        private Long tenantId;
        private String code;
        private String name;
        private String description;
        private String profileVersion;
        private String profileHash;
        private String activeGenerationId;
        private String status;
        private Long generationRevision;
        private String metadataJson;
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
        public String getProfileVersion() { return profileVersion; }
        public void setProfileVersion(String profileVersion) { this.profileVersion = profileVersion; }
        public String getProfileHash() { return profileHash; }
        public void setProfileHash(String profileHash) { this.profileHash = profileHash; }
        public String getActiveGenerationId() { return activeGenerationId; }
        public void setActiveGenerationId(String activeGenerationId) { this.activeGenerationId = activeGenerationId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Long getGenerationRevision() { return generationRevision; }
        public void setGenerationRevision(Long generationRevision) { this.generationRevision = generationRevision; }
        public String getMetadataJson() { return metadataJson; }
        public void setMetadataJson(String metadataJson) { this.metadataJson = metadataJson; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }

    /** ai_document 行。 */
    class DocumentRow {
        private Long id;
        private Long tenantId;
        private Long kbId;
        private String name;
        private String description;
        private Long activeVersionId;
        private String status;
        private Instant deletedAt;
        private String metadataJson;
        private Instant createdAt;
        private Instant updatedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getKbId() { return kbId; }
        public void setKbId(Long kbId) { this.kbId = kbId; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public Long getActiveVersionId() { return activeVersionId; }
        public void setActiveVersionId(Long activeVersionId) { this.activeVersionId = activeVersionId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getDeletedAt() { return deletedAt; }
        public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }
        public String getMetadataJson() { return metadataJson; }
        public void setMetadataJson(String metadataJson) { this.metadataJson = metadataJson; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }

    /** ai_document_version 行。 */
    class VersionRow {
        private Long id;
        private Long tenantId;
        private Long documentId;
        private Integer version;
        private String objectKey;
        private String sha256;
        private Long fileSize;
        private String mime;
        private String originalFilename;
        private String status;
        private String processingManifestHash;
        private String failureCode;
        private String failureMessage;
        private Instant processedAt;
        private Instant createdAt;
        private Instant updatedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getDocumentId() { return documentId; }
        public void setDocumentId(Long documentId) { this.documentId = documentId; }
        public Integer getVersion() { return version; }
        public void setVersion(Integer version) { this.version = version; }
        public String getObjectKey() { return objectKey; }
        public void setObjectKey(String objectKey) { this.objectKey = objectKey; }
        public String getSha256() { return sha256; }
        public void setSha256(String sha256) { this.sha256 = sha256; }
        public Long getFileSize() { return fileSize; }
        public void setFileSize(Long fileSize) { this.fileSize = fileSize; }
        public String getMime() { return mime; }
        public void setMime(String mime) { this.mime = mime; }
        public String getOriginalFilename() { return originalFilename; }
        public void setOriginalFilename(String originalFilename) { this.originalFilename = originalFilename; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getProcessingManifestHash() { return processingManifestHash; }
        public void setProcessingManifestHash(String processingManifestHash) { this.processingManifestHash = processingManifestHash; }
        public String getFailureCode() { return failureCode; }
        public void setFailureCode(String failureCode) { this.failureCode = failureCode; }
        public String getFailureMessage() { return failureMessage; }
        public void setFailureMessage(String failureMessage) { this.failureMessage = failureMessage; }
        public Instant getProcessedAt() { return processedAt; }
        public void setProcessedAt(Instant processedAt) { this.processedAt = processedAt; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }
}