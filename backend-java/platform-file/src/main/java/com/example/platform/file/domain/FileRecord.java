package com.example.platform.file.domain;

import java.time.Instant;
import java.util.Set;

/**
 * 平台文件（DB-012；表 {@code platform_file}；M6.2）。
 *
 * <p>生命周期状态：UPLOADING → QUARANTINED/SCANNING → AVAILABLE / REJECTED / DELETING / DELETED / FAILED。
 * <p>⚠️ 删除必须先 DELETING（立即撤权），等 Python ACK + 对象存储清理完成才 DELETED。
 * <p>⚠️ {@code legalHold=true} 或 {@code retentionUntil > now} 时**禁止删除**（法律保留/保留期）。
 */
public record FileRecord(
        long id,
        long tenantId,
        String fileCode,
        String fileName,
        String fileCategory,
        Long ownerUserId,
        long storagePolicyId,
        Long currentVersionId,
        String status,
        boolean legalHold,
        Instant retentionUntil,
        Instant deletedAt,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> STATUSES = Set.of(
            "UPLOADING", "QUARANTINED", "SCANNING", "AVAILABLE", "REJECTED",
            "DELETING", "DELETED", "FAILED");

    public boolean deletingOrDeleted() {
        return "DELETING".equals(status) || "DELETED".equals(status);
    }
}