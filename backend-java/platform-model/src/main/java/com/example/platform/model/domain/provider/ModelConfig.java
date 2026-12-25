package com.example.platform.model.domain.provider;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.time.Instant;
import java.util.Set;

/**
 * 模型配置（DB-003 §4 / CONTRACT-013 §3.2；表 {@code ai_model_config}）。
 *
 * <p>状态机：DRAFT → ACTIVE（发布版本后）→ DISABLED → DEPRECATED → DELETED。
 * 模型必须属于同租户的 Provider。
 */
public record ModelConfig(
        long id,
        long tenantId,
        long providerId,
        String code,
        String name,
        String modelCode,
        String modelFamily,
        String modelType,
        Long publishedVersionId,
        String status,
        String description,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> MODEL_TYPES = Set.of(
            "CHAT", "EMBEDDING", "RERANK", "VISION", "AUDIO", "MULTIMODAL", "IMAGE_GENERATION");
    public static final Set<String> STATUSES = Set.of(
            "DRAFT", "ACTIVE", "DISABLED", "DEPRECATED", "DELETED");

    public static void validateForCreate(String modelType, String code, String modelCode) {
        if (code == null || code.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, "code is required.");
        }
        if (modelCode == null || modelCode.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "modelCode is required.");
        }
        if (modelType == null || !MODEL_TYPES.contains(modelType)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "modelType is not supported.");
        }
    }
}