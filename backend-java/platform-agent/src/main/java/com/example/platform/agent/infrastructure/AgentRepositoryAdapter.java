package com.example.platform.agent.infrastructure;

import com.example.platform.agent.domain.agent.AgentConfig;
import com.example.platform.agent.domain.agent.AgentRepository;
import com.example.platform.agent.domain.agent.AgentToolBinding;
import com.example.platform.agent.domain.agent.AgentVersion;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * AgentRepository 的 MyBatis 实现（infrastructure 层；M5.1）。
 */
public class AgentRepositoryAdapter implements AgentRepository {

    private final AgentMapper mapper;

    public AgentRepositoryAdapter(AgentMapper mapper) {
        this.mapper = mapper;
    }

    // ----------------------------------------------------------------- agent

    @Override
    public long insertAgent(AgentConfig a) {
        AgentMapper.AgentRow row = new AgentMapper.AgentRow();
        row.setId(a.id());
        row.setTenantId(a.tenantId());
        row.setCode(a.code());
        row.setName(a.name());
        row.setDescription(a.description());
        row.setAgentType(a.agentType());
        row.setPublishedVersionId(a.publishedVersionId());
        row.setStatus(a.status());
        row.setCreatedAt(a.createdAt());
        row.setUpdatedAt(a.updatedAt());
        mapper.insertAgent(row);
        return a.id();
    }

    @Override
    public Optional<AgentConfig> findAgent(long tenantId, long agentId) {
        return Optional.ofNullable(mapper.findAgent(tenantId, agentId)).map(this::toAgent);
    }

    @Override
    public Optional<AgentConfig> findAgentByCode(long tenantId, String code) {
        return Optional.ofNullable(mapper.findAgentByCode(tenantId, code)).map(this::toAgent);
    }

    @Override
    public List<AgentConfig> listAgents(long tenantId, int limit, int offset) {
        return mapper.listAgents(tenantId, limit, offset).stream().map(this::toAgent).toList();
    }

    @Override
    public long countAgents(long tenantId) {
        return mapper.countAgents(tenantId);
    }

    @Override
    public int updateAgentPublished(long tenantId, long agentId, long versionId, String status,
                                    long expectedRowVersion) {
        return mapper.updateAgentPublished(tenantId, agentId, versionId, status,
                expectedRowVersion);
    }

    @Override
    public int updateAgentStatus(long tenantId, long agentId, String status,
                                 long expectedRowVersion) {
        return mapper.updateAgentStatus(tenantId, agentId, status, expectedRowVersion);
    }

    // --------------------------------------------------------------- version

    @Override
    public long insertVersion(AgentVersion v) {
        AgentMapper.AgentVersionRow row = new AgentMapper.AgentVersionRow();
        row.setId(v.id());
        row.setTenantId(v.tenantId());
        row.setAgentId(v.agentId());
        row.setVersion(v.version());
        row.setVersionLabel(v.versionLabel());
        row.setDefinitionJson(v.definitionJson());
        row.setDefinitionHash(v.definitionHash());
        row.setSchemaVersion(v.schemaVersion());
        row.setDependencyHash(v.dependencyHash());
        row.setStatus(v.status());
        row.setPublishedAt(v.publishedAt());
        row.setCreatedAt(v.createdAt());
        row.setUpdatedAt(v.updatedAt());
        mapper.insertVersion(row);
        return v.id();
    }

    @Override
    public Optional<AgentVersion> findVersion(long tenantId, long versionId) {
        return Optional.ofNullable(mapper.findVersion(tenantId, versionId)).map(this::toVersion);
    }

    @Override
    public Optional<AgentVersion> findVersionOwned(long tenantId, long agentId, long versionId) {
        return Optional.ofNullable(mapper.findVersionOwned(tenantId, agentId, versionId))
                .map(this::toVersion);
    }

    @Override
    public List<AgentVersion> listVersions(long tenantId, long agentId) {
        return mapper.listVersions(tenantId, agentId).stream().map(this::toVersion).toList();
    }

    @Override
    public Optional<AgentVersion> findLatestVersion(long tenantId, long agentId) {
        return Optional.ofNullable(mapper.findLatestVersion(tenantId, agentId))
                .map(this::toVersion);
    }

    @Override
    public int publishVersion(long tenantId, long versionId, Instant publishedAt,
                              long expectedRowVersion) {
        return mapper.publishVersion(tenantId, versionId, publishedAt, expectedRowVersion);
    }

    @Override
    public int revokeVersion(long tenantId, long versionId, long expectedRowVersion) {
        return mapper.revokeVersion(tenantId, versionId, expectedRowVersion);
    }

    // --------------------------------------------------------------- binding

    @Override
    public long insertBinding(AgentToolBinding b) {
        AgentMapper.BindingRow row = new AgentMapper.BindingRow();
        row.setId(b.id());
        row.setTenantId(b.tenantId());
        row.setAgentId(b.agentId());
        row.setAgentVersionId(b.agentVersionId());
        row.setToolId(b.toolId());
        row.setToolVersionId(b.toolVersionId());
        row.setBindingCode(b.bindingCode());
        row.setBindingConfigJson(b.bindingConfigJson());
        row.setEnabled(b.enabled());
        row.setCreatedAt(b.createdAt());
        row.setUpdatedAt(b.updatedAt());
        mapper.insertBinding(row);
        return b.id();
    }

    @Override
    public List<AgentToolBinding> listBindings(long tenantId, long agentVersionId) {
        return mapper.listBindings(tenantId, agentVersionId).stream().map(this::toBinding).toList();
    }

    @Override
    public Optional<AgentToolBinding> findBindingByCode(long tenantId, long agentVersionId,
                                                        String code) {
        return Optional.ofNullable(mapper.findBindingByCode(tenantId, agentVersionId, code))
                .map(this::toBinding);
    }

    @Override
    public int deleteBinding(long tenantId, long bindingId) {
        return mapper.deleteBinding(tenantId, bindingId);
    }

    @Override
    public int updateBindingEnabled(long tenantId, long bindingId, boolean enabled,
                                    long expectedRowVersion) {
        return mapper.updateBindingEnabled(tenantId, bindingId, enabled, expectedRowVersion);
    }

    // --------------------------------------------------------------- mapping

    private AgentConfig toAgent(AgentMapper.AgentRow r) {
        return new AgentConfig(orZero(r.getId()), orZero(r.getTenantId()), r.getCode(),
                r.getName(), r.getDescription(), r.getAgentType(), r.getPublishedVersionId(),
                r.getStatus(), r.getCreatedAt(), r.getUpdatedAt(), orZero(r.getRowVersion()));
    }

    private AgentVersion toVersion(AgentMapper.AgentVersionRow r) {
        return new AgentVersion(orZero(r.getId()), orZero(r.getTenantId()), orZero(r.getAgentId()),
                r.getVersion() == null ? 0 : r.getVersion(), r.getVersionLabel(),
                r.getDefinitionJson(), r.getDefinitionHash(), r.getSchemaVersion(),
                r.getDependencyHash(), r.getStatus(), r.getPublishedAt(), r.getCreatedAt(),
                r.getUpdatedAt(), orZero(r.getRowVersion()));
    }

    private AgentToolBinding toBinding(AgentMapper.BindingRow r) {
        return new AgentToolBinding(orZero(r.getId()), orZero(r.getTenantId()),
                orZero(r.getAgentId()), orZero(r.getAgentVersionId()), orZero(r.getToolId()),
                orZero(r.getToolVersionId()), r.getBindingCode(), r.getBindingConfigJson(),
                Boolean.TRUE.equals(r.getEnabled()), r.getCreatedAt(), r.getUpdatedAt(),
                orZero(r.getRowVersion()));
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }
}