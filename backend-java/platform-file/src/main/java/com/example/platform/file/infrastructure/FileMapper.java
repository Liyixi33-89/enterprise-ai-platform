package com.example.platform.file.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

/**
 * platform_storage_policy / platform_file / platform_file_deletion_job 三表 MyBatis Mapper（M6.2）。
 *
 * <p>SQL 全部参数化；所有查询/更新带 tenant_id（租户隔离）。
 */
@Mapper
public interface FileMapper {

    // ------------------------------------------------------- storage policy

    @Insert("INSERT INTO platform_storage_policy (id, tenant_id, policy_code, policy_name, "
            + "file_category, retention_days, legal_hold_allowed, encryption_required, "
            + "malware_scan_required, max_file_size, storage_class, enabled) "
            + "VALUES (#{id}, #{tenantId}, #{policyCode}, #{policyName}, #{fileCategory}, "
            + "#{retentionDays}, #{legalHoldAllowed}, #{encryptionRequired}, "
            + "#{malwareScanRequired}, #{maxFileSize}, #{storageClass}, #{enabled})")
    int insertPolicy(PolicyRow row);

    @Select("SELECT id, tenant_id, policy_code, policy_name, file_category, retention_days, "
            + "legal_hold_allowed, encryption_required, malware_scan_required, max_file_size, "
            + "storage_class, enabled, created_at, updated_at FROM platform_storage_policy "
            + "WHERE tenant_id = #{tenantId} AND id = #{policyId}")
    PolicyRow findPolicy(@Param("tenantId") long tenantId, @Param("policyId") long policyId);

    @Select("SELECT id, tenant_id, policy_code, policy_name, file_category, retention_days, "
            + "legal_hold_allowed, encryption_required, malware_scan_required, max_file_size, "
            + "storage_class, enabled, created_at, updated_at FROM platform_storage_policy "
            + "WHERE tenant_id = #{tenantId} AND policy_code = #{policyCode}")
    PolicyRow findPolicyByCode(@Param("tenantId") long tenantId,
                               @Param("policyCode") String policyCode);

    @Select("SELECT id, tenant_id, policy_code, policy_name, file_category, retention_days, "
            + "legal_hold_allowed, encryption_required, malware_scan_required, max_file_size, "
            + "storage_class, enabled, created_at, updated_at FROM platform_storage_policy "
            + "WHERE tenant_id = #{tenantId} ORDER BY id DESC")
    List<PolicyRow> listPolicies(@Param("tenantId") long tenantId);

    @Update("UPDATE platform_storage_policy SET enabled = #{enabled}, "
            + "updated_at = CURRENT_TIMESTAMP WHERE tenant_id = #{tenantId} "
            + "AND id = #{policyId}")
    int updatePolicyEnabled(@Param("tenantId") long tenantId, @Param("policyId") long policyId,
                            @Param("enabled") boolean enabled);

    // ---------------------------------------------------------------- file

    @Insert("INSERT INTO platform_file (id, tenant_id, file_code, file_name, original_file_name, "
            + "file_category, source_type, owner_user_id, storage_policy_id, current_version_id, "
            + "status, legal_hold, retention_until) VALUES (#{id}, #{tenantId}, #{fileCode}, "
            + "#{fileName}, #{fileName}, #{fileCategory}, #{sourceType}, #{ownerUserId}, "
            + "#{storagePolicyId}, #{currentVersionId}, #{status}, #{legalHold}, "
            + "#{retentionUntil})")
    int insertFile(FileRow row);

    @Select("SELECT id, tenant_id, file_code, file_name, file_category, owner_user_id, "
            + "storage_policy_id, current_version_id, status, legal_hold, retention_until, "
            + "deleted_at, created_at, updated_at, row_version FROM platform_file "
            + "WHERE tenant_id = #{tenantId} AND id = #{fileId}")
    FileRow findFile(@Param("tenantId") long tenantId, @Param("fileId") long fileId);

    @Select("SELECT id, tenant_id, file_code, file_name, file_category, owner_user_id, "
            + "storage_policy_id, current_version_id, status, legal_hold, retention_until, "
            + "deleted_at, created_at, updated_at, row_version FROM platform_file "
            + "WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<FileRow> listFiles(@Param("tenantId") long tenantId, @Param("limit") int limit,
                            @Param("offset") int offset);

    @Select("SELECT id, tenant_id, file_code, file_name, file_category, owner_user_id, "
            + "storage_policy_id, current_version_id, status, legal_hold, retention_until, "
            + "deleted_at, created_at, updated_at, row_version FROM platform_file "
            + "WHERE tenant_id = #{tenantId} AND status = 'AVAILABLE' AND legal_hold = FALSE "
            + "AND (retention_until IS NULL OR retention_until <= #{now}) "
            + "ORDER BY id LIMIT #{limit}")
    List<FileRow> findRetentionExpired(@Param("tenantId") long tenantId,
                                       @Param("now") Instant now, @Param("limit") int limit);

    @Update("UPDATE platform_file SET status = 'DELETING', deleted_at = #{deletedAt}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{fileId} "
            + "AND row_version = #{expectedRowVersion} "
            + "AND status NOT IN ('DELETING', 'DELETED')")
    int markFileDeleting(@Param("tenantId") long tenantId, @Param("fileId") long fileId,
                         @Param("deletedAt") Instant deletedAt,
                         @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE platform_file SET status = 'DELETED', updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 WHERE tenant_id = #{tenantId} AND id = #{fileId} "
            + "AND status = 'DELETING' AND row_version = #{expectedRowVersion}")
    int markFileDeleted(@Param("tenantId") long tenantId, @Param("fileId") long fileId,
                        @Param("expectedRowVersion") long expectedRowVersion);

    @Update("UPDATE platform_file SET legal_hold = #{legalHold}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{fileId} "
            + "AND row_version = #{expectedRowVersion}")
    int updateLegalHold(@Param("tenantId") long tenantId, @Param("fileId") long fileId,
                        @Param("legalHold") boolean legalHold,
                        @Param("expectedRowVersion") long expectedRowVersion);

    // ---------------------------------------------------------- deletion job

    @Insert("INSERT INTO platform_file_deletion_job (id, tenant_id, file_id, deletion_type, "
            + "status, reason, requested_by, requested_at, retention_check_at, "
            + "engine_cleanup_status, storage_cleanup_status, retry_count, next_retry_at, "
            + "last_error_code, last_error_message, completed_at, created_at, updated_at) "
            + "VALUES (#{id}, #{tenantId}, #{fileId}, #{deletionType}, #{status}, #{reason}, "
            + "#{requestedBy}, #{requestedAt}, #{retentionCheckAt}, #{engineCleanupStatus}, "
            + "#{storageCleanupStatus}, #{retryCount}, #{nextRetryAt}, #{lastErrorCode}, "
            + "#{lastErrorMessage}, #{completedAt}, #{createdAt}, #{updatedAt})")
    int insertDeletionJob(DeletionJobRow row);

    @Select("SELECT id, tenant_id, file_id, deletion_type, status, reason, requested_by, "
            + "requested_at, retention_check_at, engine_cleanup_status, storage_cleanup_status, "
            + "retry_count, next_retry_at, last_error_code, last_error_message, completed_at, "
            + "created_at, updated_at FROM platform_file_deletion_job "
            + "WHERE tenant_id = #{tenantId} AND id = #{jobId}")
    DeletionJobRow findDeletionJob(@Param("tenantId") long tenantId, @Param("jobId") long jobId);

    @Select("SELECT id, tenant_id, file_id, deletion_type, status, reason, requested_by, "
            + "requested_at, retention_check_at, engine_cleanup_status, storage_cleanup_status, "
            + "retry_count, next_retry_at, last_error_code, last_error_message, completed_at, "
            + "created_at, updated_at FROM platform_file_deletion_job "
            + "WHERE tenant_id = #{tenantId} AND file_id = #{fileId} ORDER BY id DESC")
    List<DeletionJobRow> listDeletionJobsByFile(@Param("tenantId") long tenantId,
                                               @Param("fileId") long fileId);

    @Update("UPDATE platform_file_deletion_job SET engine_cleanup_status = #{status}, "
            + "updated_at = CURRENT_TIMESTAMP WHERE tenant_id = #{tenantId} AND id = #{jobId}")
    int updateEngineCleanup(@Param("tenantId") long tenantId, @Param("jobId") long jobId,
                            @Param("status") String status);

    @Update("UPDATE platform_file_deletion_job SET storage_cleanup_status = #{status}, "
            + "updated_at = CURRENT_TIMESTAMP WHERE tenant_id = #{tenantId} AND id = #{jobId}")
    int updateStorageCleanup(@Param("tenantId") long tenantId, @Param("jobId") long jobId,
                             @Param("status") String status);

    @Update("UPDATE platform_file_deletion_job SET status = #{targetStatus}, "
            + "last_error_code = #{lastErrorCode}, last_error_message = #{lastErrorMessage}, "
            + "updated_at = CURRENT_TIMESTAMP WHERE tenant_id = #{tenantId} AND id = #{jobId} "
            + "AND status = #{fromStatus}")
    int transitionJob(@Param("tenantId") long tenantId, @Param("jobId") long jobId,
                      @Param("fromStatus") String fromStatus,
                      @Param("targetStatus") String targetStatus,
                      @Param("lastErrorCode") String lastErrorCode,
                      @Param("lastErrorMessage") String lastErrorMessage);

    @Update("UPDATE platform_file_deletion_job SET status = 'RETRY_WAIT', "
            + "retry_count = retry_count + 1, next_retry_at = #{nextRetryAt}, "
            + "updated_at = CURRENT_TIMESTAMP WHERE tenant_id = #{tenantId} AND id = #{jobId}")
    int scheduleRetry(@Param("tenantId") long tenantId, @Param("jobId") long jobId,
                      @Param("nextRetryAt") Instant nextRetryAt);

    // ------------------------------------------------------------- row types

    /** platform_storage_policy 行。 */
    class PolicyRow {
        private Long id;
        private Long tenantId;
        private String policyCode;
        private String policyName;
        private String fileCategory;
        private Integer retentionDays;
        private Boolean legalHoldAllowed;
        private Boolean encryptionRequired;
        private Boolean malwareScanRequired;
        private Long maxFileSize;
        private String storageClass;
        private Boolean enabled;
        private Instant createdAt;
        private Instant updatedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getPolicyCode() { return policyCode; }
        public void setPolicyCode(String policyCode) { this.policyCode = policyCode; }
        public String getPolicyName() { return policyName; }
        public void setPolicyName(String policyName) { this.policyName = policyName; }
        public String getFileCategory() { return fileCategory; }
        public void setFileCategory(String fileCategory) { this.fileCategory = fileCategory; }
        public Integer getRetentionDays() { return retentionDays; }
        public void setRetentionDays(Integer retentionDays) { this.retentionDays = retentionDays; }
        public Boolean getLegalHoldAllowed() { return legalHoldAllowed; }
        public void setLegalHoldAllowed(Boolean legalHoldAllowed) { this.legalHoldAllowed = legalHoldAllowed; }
        public Boolean getEncryptionRequired() { return encryptionRequired; }
        public void setEncryptionRequired(Boolean encryptionRequired) { this.encryptionRequired = encryptionRequired; }
        public Boolean getMalwareScanRequired() { return malwareScanRequired; }
        public void setMalwareScanRequired(Boolean malwareScanRequired) { this.malwareScanRequired = malwareScanRequired; }
        public Long getMaxFileSize() { return maxFileSize; }
        public void setMaxFileSize(Long maxFileSize) { this.maxFileSize = maxFileSize; }
        public String getStorageClass() { return storageClass; }
        public void setStorageClass(String storageClass) { this.storageClass = storageClass; }
        public Boolean getEnabled() { return enabled; }
        public void setEnabled(Boolean enabled) { this.enabled = enabled; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    }

    /** platform_file 行。 */
    class FileRow {
        private Long id;
        private Long tenantId;
        private String fileCode;
        private String fileName;
        private String sourceType;
        private String fileCategory;
        private Long ownerUserId;
        private Long storagePolicyId;
        private Long currentVersionId;
        private String status;
        private Boolean legalHold;
        private Instant retentionUntil;
        private Instant deletedAt;
        private Instant createdAt;
        private Instant updatedAt;
        private Long rowVersion;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getFileCode() { return fileCode; }
        public void setFileCode(String fileCode) { this.fileCode = fileCode; }
        public String getFileName() { return fileName; }
        public void setFileName(String fileName) { this.fileName = fileName; }
        public String getSourceType() { return sourceType; }
        public void setSourceType(String sourceType) { this.sourceType = sourceType; }
        public String getFileCategory() { return fileCategory; }
        public void setFileCategory(String fileCategory) { this.fileCategory = fileCategory; }
        public Long getOwnerUserId() { return ownerUserId; }
        public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
        public Long getStoragePolicyId() { return storagePolicyId; }
        public void setStoragePolicyId(Long storagePolicyId) { this.storagePolicyId = storagePolicyId; }
        public Long getCurrentVersionId() { return currentVersionId; }
        public void setCurrentVersionId(Long currentVersionId) { this.currentVersionId = currentVersionId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Boolean getLegalHold() { return legalHold; }
        public void setLegalHold(Boolean legalHold) { this.legalHold = legalHold; }
        public Instant getRetentionUntil() { return retentionUntil; }
        public void setRetentionUntil(Instant retentionUntil) { this.retentionUntil = retentionUntil; }
        public Instant getDeletedAt() { return deletedAt; }
        public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
    }

    /** platform_file_deletion_job 行。 */
    class DeletionJobRow {
        private Long id;
        private Long tenantId;
        private Long fileId;
        private String deletionType;
        private String status;
        private String reason;
        private Long requestedBy;
        private Instant requestedAt;
        private Instant retentionCheckAt;
        private String engineCleanupStatus;
        private String storageCleanupStatus;
        private Integer retryCount;
        private Instant nextRetryAt;
        private String lastErrorCode;
        private String lastErrorMessage;
        private Instant completedAt;
        private Instant createdAt;
        private Instant updatedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getFileId() { return fileId; }
        public void setFileId(Long fileId) { this.fileId = fileId; }
        public String getDeletionType() { return deletionType; }
        public void setDeletionType(String deletionType) { this.deletionType = deletionType; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getReason() { return reason; }
        public void setReason(String reason) { this.reason = reason; }
        public Long getRequestedBy() { return requestedBy; }
        public void setRequestedBy(Long requestedBy) { this.requestedBy = requestedBy; }
        public Instant getRequestedAt() { return requestedAt; }
        public void setRequestedAt(Instant requestedAt) { this.requestedAt = requestedAt; }
        public Instant getRetentionCheckAt() { return retentionCheckAt; }
        public void setRetentionCheckAt(Instant retentionCheckAt) { this.retentionCheckAt = retentionCheckAt; }
        public String getEngineCleanupStatus() { return engineCleanupStatus; }
        public void setEngineCleanupStatus(String engineCleanupStatus) { this.engineCleanupStatus = engineCleanupStatus; }
        public String getStorageCleanupStatus() { return storageCleanupStatus; }
        public void setStorageCleanupStatus(String storageCleanupStatus) { this.storageCleanupStatus = storageCleanupStatus; }
        public Integer getRetryCount() { return retryCount; }
        public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
        public Instant getNextRetryAt() { return nextRetryAt; }
        public void setNextRetryAt(Instant nextRetryAt) { this.nextRetryAt = nextRetryAt; }
        public String getLastErrorCode() { return lastErrorCode; }
        public void setLastErrorCode(String lastErrorCode) { this.lastErrorCode = lastErrorCode; }
        public String getLastErrorMessage() { return lastErrorMessage; }
        public void setLastErrorMessage(String lastErrorMessage) { this.lastErrorMessage = lastErrorMessage; }
        public Instant getCompletedAt() { return completedAt; }
        public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    }
}