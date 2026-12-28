package com.example.platform.prompt.domain.prompt;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Prompt 配置仓储端口（domain 定义；infrastructure MyBatis 实现）。
 *
 * <p>表所有权：prompt 模块拥有 {@code ai_prompt} / {@code ai_prompt_version}。
 */
public interface PromptRepository {

    long insertPrompt(PromptConfig prompt);

    Optional<PromptConfig> findPrompt(long tenantId, long promptId);

    Optional<PromptConfig> findPromptByCode(long tenantId, String code);

    List<PromptConfig> listPrompts(long tenantId, String promptType, int limit, int offset);

    long countPrompts(long tenantId, String promptType);

    int updatePromptPublished(long tenantId, long promptId, long versionId, String status,
                              long expectedRowVersion);

    int updatePromptStatus(long tenantId, long promptId, String status, long expectedRowVersion);

    long insertVersion(PromptVersion version);

    Optional<PromptVersion> findVersion(long tenantId, long versionId);

    List<PromptVersion> listVersions(long tenantId, long promptId);

    Optional<PromptVersion> findLatestVersion(long tenantId, long promptId);

    int publishVersion(long tenantId, long versionId, Instant publishedAt,
                       long expectedRowVersion);

    int revokeVersion(long tenantId, long versionId, long expectedRowVersion);
}