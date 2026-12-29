package com.example.platform.agent.domain.agent;

import java.time.Instant;
import java.util.Set;

/**
 * Agent 不可变版本（DB-006 §7；表 {@code ai_agent_version}；M5.1）。
 *
 * <p>状态机：DRAFT → VALIDATING → VALIDATED → PUBLISHED → REVOKED / FAILED。
 * <p>⚠️ 已发布版本不得修改配置内容：变更 = 新版本（§7.4）。
 * <p>⚠️ definition_json 禁止 API Key / 任意表达式 / eval / 任意导入（§7.3）。
 * <p>⚠️ Prompt / Model / KB 必须引用明确版本，禁止 latest（§7.5）。
 */
public record AgentVersion(
        long id,
        long tenantId,
        long agentId,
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