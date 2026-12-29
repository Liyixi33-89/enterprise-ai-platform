package com.example.platform.file.domain;

import java.time.Instant;
import java.util.Set;

/**
 * 文件删除任务（DB-012 §6；表 {@code platform_file_deletion_job}；M6.2）。
 *
 * <p>状态机（DB-012 / ARCH-012 §14）：
 * <pre>
 * REQUESTED → ACCESS_REVOKED → WAITING_ENGINE → WAITING_STORAGE → DELETING
 *          → COMPLETED | RETRY_WAIT | BLOCKED | FAILED
 * </pre>
 *
 * <p>⚠️ DELETING 不是最终状态：必须等 Python 清理 ACK（{@code engineCleanupStatus=COMPLETED}）
 * 与对象存储清理确认（{@code storageCleanupStatus=COMPLETED}）都完成，才能 COMPLETED。
 * <p>⚠️ **法律保留（legal_hold=true）或保留期未到（retention_until &gt; now）必须拒删**（BLOCKED）。
 */
public record FileDeletionJob(
        long id,
        long tenantId,
        long fileId,
        String deletionType,
        String status,
        String reason,
        Long requestedBy,
        Instant requestedAt,
        Instant retentionCheckAt,
        String engineCleanupStatus,
        String storageCleanupStatus,
        int retryCount,
        Instant nextRetryAt,
        String lastErrorCode,
        String lastErrorMessage,
        Instant completedAt,
        Instant createdAt,
        Instant updatedAt) {

    public static final Set<String> STATUSES = Set.of(
            "REQUESTED", "ACCESS_REVOKED", "WAITING_ENGINE", "WAITING_STORAGE",
            "DELETING", "RETRY_WAIT", "COMPLETED", "BLOCKED", "FAILED");
    public static final Set<String> CLEANUP_STATUSES =
            Set.of("PENDING", "IN_PROGRESS", "COMPLETED", "FAILED");

    /** 终态判定：COMPLETED 是唯一成功终态；FAILED 需人工处置。 */
    public boolean completed() {
        return "COMPLETED".equals(status);
    }

    /** 两个清理侧都确认完成才允许最终删除（CONTRACT-011 §12.9）。 */
    public boolean readyForFinalDelete() {
        return "COMPLETED".equals(engineCleanupStatus)
                && "COMPLETED".equals(storageCleanupStatus);
    }
}