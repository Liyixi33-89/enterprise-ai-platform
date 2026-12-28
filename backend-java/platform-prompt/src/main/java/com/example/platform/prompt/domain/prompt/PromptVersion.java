package com.example.platform.prompt.domain.prompt;

import java.time.Instant;
import java.util.Set;

/**
 * Prompt 不可变版本（DB-004 §5；表 {@code ai_prompt_version}；M3.2）。
 *
 * <p>状态机：DRAFT → VALIDATING → VALIDATED → PUBLISHED → DEPRECATED → REVOKED。
 * ⚠️ 已发布版本不可原地修改：配置变更 = 新版本（管理不双写）。
 * ⚠️ template_format 首版只支持 {@code CHAT_MESSAGES_JSON}。
 */
public record PromptVersion(
        long id,
        long tenantId,
        long promptId,
        int version,
        String versionLabel,
        String templateFormat,
        String templateJson,
        String variablesJson,
        int schemaVersion,
        String definitionHash,
        String status,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final String TEMPLATE_FORMAT_CHAT_MESSAGES_JSON = "CHAT_MESSAGES_JSON";
    public static final Set<String> TEMPLATE_FORMATS = Set.of(TEMPLATE_FORMAT_CHAT_MESSAGES_JSON);
    public static final Set<String> STATUSES = Set.of(
            "DRAFT", "VALIDATING", "VALIDATED", "PUBLISHED", "DEPRECATED", "REVOKED");
}