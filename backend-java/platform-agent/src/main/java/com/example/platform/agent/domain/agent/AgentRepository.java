package com.example.platform.agent.domain.agent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Agent 配置仓储端口（domain 定义；infrastructure MyBatis 实现；M5.1）。
 *
 * <p>表所有权：platform-agent 拥有 {@code ai_agent_config} / {@code ai_agent_version} /
 * {@code ai_agent_tool}。
 */
public interface AgentRepository {

    long insertAgent(AgentConfig agent);

    Optional<AgentConfig> findAgent(long tenantId, long agentId);

    Optional<AgentConfig> findAgentByCode(long tenantId, String code);

    List<AgentConfig> listAgents(long tenantId, int limit, int offset);

    long countAgents(long tenantId);

    int updateAgentPublished(long tenantId, long agentId, long versionId, String status,
                             long expectedRowVersion);

    int updateAgentStatus(long tenantId, long agentId, String status, long expectedRowVersion);

    long insertVersion(AgentVersion version);

    Optional<AgentVersion> findVersion(long tenantId, long versionId);

    Optional<AgentVersion> findVersionOwned(long tenantId, long agentId, long versionId);

    List<AgentVersion> listVersions(long tenantId, long agentId);

    Optional<AgentVersion> findLatestVersion(long tenantId, long agentId);

    int publishVersion(long tenantId, long versionId, Instant publishedAt,
                       long expectedRowVersion);

    int revokeVersion(long tenantId, long versionId, long expectedRowVersion);

    // ---- 绑定

    long insertBinding(AgentToolBinding binding);

    List<AgentToolBinding> listBindings(long tenantId, long agentVersionId);

    Optional<AgentToolBinding> findBindingByCode(long tenantId, long agentVersionId, String code);

    int deleteBinding(long tenantId, long bindingId);

    int updateBindingEnabled(long tenantId, long bindingId, boolean enabled,
                             long expectedRowVersion);
}