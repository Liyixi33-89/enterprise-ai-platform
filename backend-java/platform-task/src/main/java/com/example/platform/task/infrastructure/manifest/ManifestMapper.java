package com.example.platform.task.infrastructure.manifest;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;

/**
 * ai_manifest MyBatis Mapper（读取冻结快照）。
 *
 * <p>表所有权：task（ARCH-002 §7.2）。SQL 参数化。
 */
@Mapper
public interface ManifestMapper {

    @Select("SELECT id, tenant_id, run_id, manifest_hash, schema_version, content::text AS content, "
            + "entry_type, entry_version_id, dependency_count, dependency_hash, resource_hash, "
            + "deadline_at, created_at "
            + "FROM ai_manifest WHERE tenant_id = #{tenantId} AND run_id = #{runId}")
    ManifestRow findByRun(@Param("tenantId") long tenantId, @Param("runId") long runId);

    /** ai_manifest 行。 */
    class ManifestRow {
        private Long id;
        private Long tenantId;
        private Long runId;
        private String manifestHash;
        private String schemaVersion;
        private String content;
        private String entryType;
        private Long entryVersionId;
        private Integer dependencyCount;
        private String dependencyHash;
        private String resourceHash;
        private Instant deadlineAt;
        private Instant createdAt;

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
        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
        public String getEntryType() { return entryType; }
        public void setEntryType(String entryType) { this.entryType = entryType; }
        public Long getEntryVersionId() { return entryVersionId; }
        public void setEntryVersionId(Long entryVersionId) { this.entryVersionId = entryVersionId; }
        public Integer getDependencyCount() { return dependencyCount; }
        public void setDependencyCount(Integer dependencyCount) { this.dependencyCount = dependencyCount; }
        public String getDependencyHash() { return dependencyHash; }
        public void setDependencyHash(String dependencyHash) { this.dependencyHash = dependencyHash; }
        public String getResourceHash() { return resourceHash; }
        public void setResourceHash(String resourceHash) { this.resourceHash = resourceHash; }
        public Instant getDeadlineAt() { return deadlineAt; }
        public void setDeadlineAt(Instant deadlineAt) { this.deadlineAt = deadlineAt; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    }
}