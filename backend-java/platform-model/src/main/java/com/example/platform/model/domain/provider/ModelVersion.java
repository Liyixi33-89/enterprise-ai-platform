package com.example.platform.model.domain.provider;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.time.Instant;
import java.util.Set;

/**
 * 模型不可变版本（DB-003 §5 / CONTRACT-013 §3.3；表 {@code ai_model_version}）。
 *
 * <p>状态机：DRAFT → VALIDATING → VALIDATED → PUBLISHED → DEPRECATED → REVOKED。
 * ⚠️ 已 PUBLISHED 版本不可原地修改（配置变更 = 新版本）；发布后才能被 Run 的 Manifest 引用。
 */
public record ModelVersion(
        long id,
        long tenantId,
        long modelId,
        int version,
        String versionLabel,
        String capabilitiesJson,
        String profileJson,
        String priceVersion,
        String pricingSnapshotJson,
        int schemaVersion,
        String definitionHash,
        String status,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> CAPABILITY_KEYS = Set.of(
            "supportsTools", "supportsStreaming", "supportsStructuredOutput", "supportsVision",
            "maxContextTokens", "maxOutputTokens");

    public static void validateCapabilities(String capabilitiesJson) {
        if (capabilitiesJson == null || capabilitiesJson.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "capabilities is required.");
        }
        // 仅做 JSON 对象浅校验（详细结构由 Python 侧 validate 接口校验）
        String trimmed = capabilitiesJson.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "capabilities must be a JSON object.");
        }
    }
}