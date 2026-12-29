package com.example.platform.agent.domain.agent;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.time.Instant;
import java.util.Set;

/**
 * Agent 主实体（DB-006 §6；表 {@code ai_agent_config}；M5.1）。
 *
 * <p>状态机：DRAFT → PUBLISHED → DISABLED → DELETING → DELETED。
 * <p>⚠️ agent_type 只用于业务分类与运行能力选择，不代表权限（DB-006 §6.3）。
 * <p>⚠️ DISABLED 后不允许创建新的 Run（§6.4）。
 */
public record AgentConfig(
        long id,
        long tenantId,
        String code,
        String name,
        String description,
        String agentType,
        Long publishedVersionId,
        String status,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> AGENT_TYPES =
            Set.of("GENERAL", "RAG", "WORKFLOW", "ASSISTANT", "SPECIALIZED");
    public static final Set<String> STATUSES =
            Set.of("DRAFT", "PUBLISHED", "DISABLED", "DELETING", "DELETED");

    public static void validateForCreate(String code, String name, String agentType) {
        if (code == null || code.isBlank() || code.length() > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "code is required (max 100).");
        }
        if (name == null || name.isBlank() || name.length() > 200) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "name is required (max 200).");
        }
        if (agentType == null || !AGENT_TYPES.contains(agentType)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "agentType is not supported.");
        }
    }
}