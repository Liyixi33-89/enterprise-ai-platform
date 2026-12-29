package com.example.platform.workflow.domain;

import java.time.Instant;
import java.util.Set;

/**
 * Workflow 不可变版本（DB-006 §12；表 {@code ai_workflow_version}；M6.1）。
 *
 * <p>状态机：DRAFT → VALIDATING → VALIDATED → PUBLISHED → REVOKED / FAILED。
 * <p>⚠️ definition_json 含 nodes/edges/uiMetadata（uiMetadata 不参与 definitionHash，
 * CONTRACT-007 §3.4.5）。
 * <p>⚠️ 已发布版本不可修改：变更 = 新版本（§3.5）。
 */
public record WorkflowVersion(
        long id,
        long tenantId,
        long workflowId,
        int version,
        String versionLabel,
        String definitionJson,
        String definitionHash,
        String schemaVersion,
        String dependencyHash,
        String status,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> STATUSES =
            Set.of("DRAFT", "VALIDATING", "VALIDATED", "PUBLISHED", "REVOKED", "FAILED");
}