package com.example.platform.workflow.domain;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.time.Instant;
import java.util.Set;

/**
 * Workflow 主实体（DB-006 §11；表 {@code ai_workflow_config}；M6.1）。
 *
 * <p>状态机：DRAFT → PUBLISHED → DISABLED → DELETING → DELETED。
 * <p>⚠️ workflow_type 只表达用途分类，不代表权限。
 */
public record WorkflowConfig(
        long id,
        long tenantId,
        String code,
        String name,
        String description,
        String workflowType,
        Long publishedVersionId,
        String status,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> WORKFLOW_TYPES = Set.of(
            "GENERAL", "RAG", "TOOL", "APPROVAL", "DATA_PIPELINE");
    public static final Set<String> STATUSES =
            Set.of("DRAFT", "PUBLISHED", "DISABLED", "DELETING", "DELETED");

    public static void validateForCreate(String code, String name, String workflowType) {
        if (code == null || code.isBlank() || code.length() > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "code is required (max 100).");
        }
        if (name == null || name.isBlank() || name.length() > 200) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "name is required (max 200).");
        }
        if (workflowType == null || !WORKFLOW_TYPES.contains(workflowType)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "workflowType is not supported.");
        }
    }
}