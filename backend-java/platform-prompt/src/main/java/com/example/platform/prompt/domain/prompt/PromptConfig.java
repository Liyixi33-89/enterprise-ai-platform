package com.example.platform.prompt.domain.prompt;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.time.Instant;
import java.util.Set;

/**
 * Prompt 模板主实体（DB-004 §4；表 {@code ai_prompt}；M3.2）。
 *
 * <p>只保存稳定身份与发布指针；模板正文在 {@link PromptVersion}（不可变）。
 * 状态机：DRAFT → ACTIVE（发布后）→ DISABLED / DEPRECATED / DELETED。
 *
 * <p>⚠️ Prompt 类型不授予权限（PRD-03）：类型只表达用途分类。
 */
public record PromptConfig(
        long id,
        long tenantId,
        String code,
        String name,
        String promptType,
        Long publishedVersionId,
        String status,
        String description,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> PROMPT_TYPES = Set.of(
            "SYSTEM", "USER", "AGENT", "RAG", "WORKFLOW", "TOOL", "EVALUATION");
    public static final Set<String> STATUSES = Set.of(
            "DRAFT", "ACTIVE", "DISABLED", "DEPRECATED", "DELETED");

    public static void validateForCreate(String code, String name, String promptType) {
        if (code == null || code.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, "code is required.");
        }
        if (code.length() > 64) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "code must be at most 64 characters.");
        }
        if (name == null || name.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, "name is required.");
        }
        if (promptType == null || !PROMPT_TYPES.contains(promptType)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "promptType is not supported.");
        }
    }
}