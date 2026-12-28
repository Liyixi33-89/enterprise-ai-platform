package com.example.platform.knowledge.domain;

import java.time.Instant;
import java.util.Set;

/**
 * 文档主实体（DB-005 §6；表 {@code ai_document}；M4.1）。
 *
 * <p>状态机：PENDING → ACTIVE → FAILED / DELETING → DELETED。
 * ⚠️ DELETING / DELETED 必须带 {@code deleted_at}（DB 约束）；
 * DELETING 起立即从检索授权集合移除（DB-005 §12：Java 先撤权，Python 再清理）。
 */
public record DocumentRecord(
        long id,
        long tenantId,
        long kbId,
        String name,
        String description,
        Long activeVersionId,
        String status,
        Instant deletedAt,
        String metadataJson,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> STATUSES =
            Set.of("PENDING", "ACTIVE", "FAILED", "DELETING", "DELETED");
}