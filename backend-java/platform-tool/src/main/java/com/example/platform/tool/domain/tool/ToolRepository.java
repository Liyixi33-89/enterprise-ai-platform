package com.example.platform.tool.domain.tool;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Tool 配置仓储端口（domain 定义；infrastructure MyBatis 实现；M5.1）。
 *
 * <p>表所有权：platform-tool 拥有 {@code ai_tool_config} / {@code ai_tool_version}
 * （{@code ai_agent_tool} 绑定表归 platform-agent）。
 */
public interface ToolRepository {

    long insertTool(ToolConfig tool);

    Optional<ToolConfig> findTool(long tenantId, long toolId);

    Optional<ToolConfig> findToolByCode(long tenantId, String code);

    List<ToolConfig> listTools(long tenantId, int limit, int offset);

    long countTools(long tenantId);

    int updateToolPublished(long tenantId, long toolId, long versionId, String status,
                            long expectedRowVersion);

    int updateToolStatus(long tenantId, long toolId, String status, long expectedRowVersion);

    long insertVersion(ToolVersion version);

    Optional<ToolVersion> findVersion(long tenantId, long versionId);

    Optional<ToolVersion> findVersionOwned(long tenantId, long toolId, long versionId);

    List<ToolVersion> listVersions(long tenantId, long toolId);

    Optional<ToolVersion> findLatestVersion(long tenantId, long toolId);

    int publishVersion(long tenantId, long versionId, Instant publishedAt,
                       long expectedRowVersion);

    int revokeVersion(long tenantId, long versionId, long expectedRowVersion);
}