package com.example.platform.file.domain;

import java.util.List;
import java.util.Optional;

/**
 * 文件与生命周期仓储端口（domain 定义；infrastructure MyBatis 实现；M6.2）。
 *
 * <p>表所有权：platform-file 拥有 {@code platform_file} / {@code platform_storage_policy} /
 * {@code platform_file_deletion_job}。
 */
public interface FileRepository {

    // ------------------------------------------------------------ storage policy

    /** 创建存储策略（policyCode 同租户唯一）。 */
    long insertPolicy(StoragePolicy policy);

    Optional<StoragePolicy> findPolicy(long tenantId, long policyId);

    Optional<StoragePolicy> findPolicyByCode(long tenantId, String policyCode);

    List<StoragePolicy> listPolicies(long tenantId);

    /** 停用/启用存储策略。 */
    int updatePolicyEnabled(long tenantId, long policyId, boolean enabled);

    // ------------------------------------------------------------------- file

    long insertFile(FileRecord file);

    Optional<FileRecord> findFile(long tenantId, long fileId);

    List<FileRecord> listFiles(long tenantId, int limit, int offset);

    /** AVAILABLE 且 legal_hold=false 且 retention_until 已到期（或 NULL）的文件（到期识别）。 */
    List<FileRecord> findRetentionExpired(long tenantId, int limit);

    /** 发起删除：状态 → DELETING，deleted_at 置位（立即撤权）。 */
    int markFileDeleting(long tenantId, long fileId, java.time.Instant deletedAt,
                         long expectedRowVersion);

    /** 清理完成：DELETING → DELETED。 */
    int markFileDeleted(long tenantId, long fileId, long expectedRowVersion);

    /** 设置/解除法律保留（legal_hold）；法律保留期间禁止删除。 */
    int updateLegalHold(long tenantId, long fileId, boolean legalHold,
                        long expectedRowVersion);

    // ------------------------------------------------------------- deletion job

    long insertDeletionJob(FileDeletionJob job);

    Optional<FileDeletionJob> findDeletionJob(long tenantId, long jobId);

    List<FileDeletionJob> listDeletionJobsByFile(long tenantId, long fileId);

    /** Python 清理 ACK：更新 engine_cleanup_status（PENDING/IN_PROGRESS/COMPLETED/FAILED）。 */
    int updateEngineCleanup(long tenantId, long jobId, String engineCleanupStatus);

    /** 对象存储清理状态：更新 storage_cleanup_status。 */
    int updateStorageCleanup(long tenantId, long jobId, String storageCleanupStatus);

    /** 状态迁移（CAS：仅当当前状态在 allowedFrom 中）。 */
    int transitionJob(long tenantId, long jobId, String fromStatus, String targetStatus,
                      String lastErrorCode, String lastErrorMessage);

    /** 重试计数 +1 并进入 RETRY_WAIT（next_retry_at）。 */
    int scheduleRetry(long tenantId, long jobId, java.time.Instant nextRetryAt);
}