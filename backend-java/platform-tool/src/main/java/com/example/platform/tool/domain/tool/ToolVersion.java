package com.example.platform.tool.domain.tool;

import java.time.Instant;
import java.util.Set;

/**
 * Tool 不可变版本（DB-006 §9；表 {@code ai_tool_version}；M5.1）。
 *
 * <p>状态机：DRAFT → VALIDATING → VALIDATED → PUBLISHED → REVOKED / FAILED。
 * <p>risk_level：LOW / MEDIUM / HIGH / CRITICAL（平台策略管理，不能仅由 LLM 声明）。
 * <p>⚠️ 不保存 API Key / Secret / 任意 URL / 任意 Shell（DB-006 §9.5）。
 * <p>⚠️ security_policy 必须由 Python Runtime 强制执行，不能被 Agent 配置覆盖（§9.6）。
 */
public record ToolVersion(
        long id,
        long tenantId,
        long toolId,
        int version,
        String versionLabel,
        String inputSchemaJson,
        String outputSchemaJson,
        String executionConfigJson,
        String securityPolicyJson,
        String riskLevel,
        String definitionHash,
        String schemaVersion,
        String status,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");
    public static final Set<String> STATUSES =
            Set.of("DRAFT", "VALIDATING", "VALIDATED", "PUBLISHED", "REVOKED", "FAILED");
    /** 效果标签（与 Python ToolRisk 对齐；用于默认安全策略）。 */
    public static final String RISK_LOW = "LOW";
}