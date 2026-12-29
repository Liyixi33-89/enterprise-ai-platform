package com.example.platform.tool.domain.tool;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.time.Instant;
import java.util.Set;

/**
 * Tool 定义主实体（DB-006 §8；表 {@code ai_tool_config}；M5.1）。
 *
 * <p>状态机：DRAFT → PUBLISHED → DISABLED → DELETING → DELETED。
 * <p>ownership_type：PLATFORM / TENANT（平台内置 Tool 不能被租户修改定义，DB-006 §8.4）。
 * <p>⚠️ tool_type 不等于执行权限（DB-006 §8.3）：类型只表达能力类别。
 */
public record ToolConfig(
        long id,
        long tenantId,
        String code,
        String name,
        String description,
        String toolType,
        String ownershipType,
        Long publishedVersionId,
        String status,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> TOOL_TYPES = Set.of(
            "HTTP_API", "MCP", "INTERNAL_SERVICE", "DATABASE_QUERY", "KNOWLEDGE_SEARCH",
            "FILE_OPERATION");
    public static final Set<String> OWNERSHIP_TYPES = Set.of("PLATFORM", "TENANT");
    public static final Set<String> STATUSES =
            Set.of("DRAFT", "PUBLISHED", "DISABLED", "DELETING", "DELETED");

    public static void validateForCreate(String code, String name, String toolType,
                                         String ownershipType) {
        if (code == null || code.isBlank() || code.length() > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "code is required (max 100).");
        }
        if (name == null || name.isBlank() || name.length() > 200) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "name is required (max 200).");
        }
        if (toolType == null || !TOOL_TYPES.contains(toolType)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "toolType is not supported.");
        }
        if (ownershipType == null || !OWNERSHIP_TYPES.contains(ownershipType)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "ownershipType must be PLATFORM or TENANT.");
        }
    }
}