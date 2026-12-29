package com.example.platform.file.domain;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.time.Instant;

/**
 * 存储策略（DB-012 §4.2；表 {@code platform_storage_policy}；M6.2）。
 *
 * <p>保留策略：{@code retentionDays} 表示从文件创建起的最低保留天数（null = 不限制）。
 * {@code legalHoldAllowed} 控制是否允许对该策略下的文件设置法律保留。
 */
public record StoragePolicy(
        long id,
        long tenantId,
        String policyCode,
        String policyName,
        String fileCategory,
        Integer retentionDays,
        boolean legalHoldAllowed,
        boolean encryptionRequired,
        boolean malwareScanRequired,
        Long maxFileSize,
        String storageClass,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt) {

    public static final int MAX_RETENTION_DAYS = 3650;

    public static void validateRetentionDays(Integer retentionDays) {
        if (retentionDays == null) {
            return;
        }
        if (retentionDays < 0 || retentionDays > MAX_RETENTION_DAYS) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "retentionDays must be between 0 and " + MAX_RETENTION_DAYS + ".");
        }
    }

    /** 根据策略计算保留到期时间（createdAt + retentionDays）；无策略或 0 天 → null。 */
    public Instant retentionUntil(Instant createdAt) {
        if (retentionDays == null || retentionDays <= 0 || createdAt == null) {
            return null;
        }
        return createdAt.plusSeconds(retentionDays * 86400L);
    }
}