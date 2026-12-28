package com.example.platform.knowledge.domain;

import java.time.Instant;
import java.util.Set;

/**
 * 文档版本（DB-005 §7；表 {@code ai_document_version}；M4.1）。
 *
 * <p>状态机：UPLOADED → SCAN_PENDING → PROCESSING → READY / FAILED → DELETING → DELETED。
 * ⚠️ READY 只表示「Python 处理完成并核验」，不等于 Generation 已激活（DB-005 AC-019）。
 * ⚠️ 文件更新必须生成新版本（AC-018）；FAILED 版本不得自动覆盖当前有效版本（AC-020）。
 */
public record DocumentVersion(
        long id,
        long tenantId,
        long documentId,
        int version,
        String objectKey,
        String sha256,
        long fileSize,
        String mime,
        String originalFilename,
        String status,
        String processingManifestHash,
        String failureCode,
        String failureMessage,
        Instant processedAt,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> STATUSES = Set.of(
            "UPLOADED", "SCAN_PENDING", "PROCESSING", "READY", "FAILED", "DELETING", "DELETED");

    /** 首版支持格式（PRD-04 §6.1）与对应 MIME 白名单。 */
    public static final Set<String> ALLOWED_MIMES = Set.of(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/msword",
            "text/plain",
            "text/markdown",
            "text/html",
            "text/csv");

    public static final long MAX_FILE_SIZE = 20L * 1024 * 1024;
}