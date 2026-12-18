package com.example.platform.task.domain.manifest;

import java.time.Instant;
import java.util.Optional;

/**
 * 运行 Manifest 仓储端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：task 模块拥有 ai_manifest（ARCH-002 §7.2 / DB-016）。
 * 依据：CONTRACT-004（Manifest 冻结配置不冻结授权）；ADR-205；DB-016 §4.
 */
public interface ManifestRepository {

    /** 按租户 + run 读取冻结 Manifest（创建时冻结的那一份；不提供「最新」替换）。 */
    Optional<ManifestSnapshot> findByRun(long tenantId, long runId);

    /** Manifest 视图（ai_manifest 行）。 */
    record ManifestSnapshot(
            long id,
            long tenantId,
            long runId,
            String manifestHash,
            String schemaVersion,
            String contentJson,
            String entryType,
            long entryVersionId,
            int dependencyCount,
            String dependencyHash,
            String resourceHash,
            Instant deadlineAt,
            Instant createdAt) {
    }
}