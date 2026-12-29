package com.example.platform.agent.application;

import com.example.platform.agent.domain.agent.AgentConfig;
import com.example.platform.agent.domain.agent.AgentRepository;
import com.example.platform.agent.domain.agent.AgentToolBinding;
import com.example.platform.agent.domain.agent.AgentVersion;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.tool.ToolRepository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Agent 配置管理用例（DB-006 §6/§7/§10；M5.1）。
 *
 * <p>规则：
 * <ul>
 *   <li>创建 Agent 默认 DRAFT；同租户 code 唯一（409 AGENT_CODE_CONFLICT）；</li>
 *   <li>版本创建：definition 经 {@link AgentDefinitionValidator} 校验（422 AGENT_DEFINITION_INVALID）；</li>
 *   <li>发布：DRAFT/VALIDATED → PUBLISHED，Agent 置 PUBLISHED + published_version_id；</li>
 *   <li>绑定：必须指向明确 AgentVersion + ToolVersion（且 ToolVersion 存在且已发布），
 *       bindingCode 同版本内唯一（422 AGENT_TOOL_BINDING_INVALID）；</li>
 *   <li>⚠️ 绑定不等于调用权限（CONTRACT-005 §10.3）。</li>
 * </ul>
 */
public class AgentService {

    private final AgentRepository repository;
    private final ToolRepository toolRepository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public AgentService(AgentRepository repository, ToolRepository toolRepository,
                        IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.toolRepository = Objects.requireNonNull(toolRepository, "toolRepository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public record CreateAgentCommand(String code, String name, String description,
                                     String agentType) {
    }

    public record CreateAgentVersionCommand(String versionLabel, String definitionJson,
                                            String schemaVersion) {
    }

    public record CreateBindingCommand(long agentVersionId, long toolId, long toolVersionId,
                                       String bindingCode, String bindingConfigJson) {
    }

    // ---------------------------------------------------------------- agent

    public AgentConfig create(long tenantId, CreateAgentCommand command) {
        AgentConfig.validateForCreate(command.code(), command.name(), command.agentType());
        if (repository.findAgentByCode(tenantId, command.code().trim()).isPresent()) {
            throw new PlatformException(ErrorCode.AGENT_CODE_CONFLICT, 409,
                    "Agent code already exists.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        AgentConfig created = new AgentConfig(id, tenantId, command.code().trim(),
                command.name().trim(), command.description(), command.agentType(), null,
                "DRAFT", now, now, 0L);
        repository.insertAgent(created);
        return repository.findAgent(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Agent was not persisted."));
    }

    public AgentConfig get(long tenantId, long agentId) {
        return repository.findAgent(tenantId, agentId)
                .orElseThrow(() -> new PlatformException(ErrorCode.AGENT_NOT_FOUND, 404,
                        "Agent not found."));
    }

    public List<AgentConfig> list(long tenantId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        return repository.listAgents(tenantId, safeSize, (safePage - 1) * safeSize);
    }

    public long count(long tenantId) {
        return repository.countAgents(tenantId);
    }

    public AgentConfig disable(long tenantId, long agentId, long expectedRowVersion) {
        AgentConfig agent = get(tenantId, agentId);
        if (agent.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Agent version does not match.");
        }
        if (!"PUBLISHED".equals(agent.status()) && !"DRAFT".equals(agent.status())) {
            throw new PlatformException(ErrorCode.AGENT_STATE_CONFLICT, 409,
                    "Agent cannot be disabled in status " + agent.status());
        }
        if (repository.updateAgentStatus(tenantId, agentId, "DISABLED", expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Agent version does not match.");
        }
        return get(tenantId, agentId);
    }

    // ------------------------------------------------------------- versions

    public AgentVersion createVersion(long tenantId, long agentId,
                                      CreateAgentVersionCommand command) {
        AgentConfig agent = get(tenantId, agentId);
        AgentDefinitionValidator.validate(command.definitionJson());
        String definitionHash = sha256(command.definitionJson());
        repository.findLatestVersion(tenantId, agentId).ifPresent(latest -> {
            if (definitionHash.equals(latest.definitionHash())) {
                throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                        "Agent version content is unchanged.");
            }
        });
        int nextVersion = repository.findLatestVersion(tenantId, agentId)
                .map(AgentVersion::version).orElse(0) + 1;
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        AgentVersion version = new AgentVersion(id, tenantId, agent.id(), nextVersion,
                command.versionLabel(), command.definitionJson(), definitionHash,
                command.schemaVersion() == null || command.schemaVersion().isBlank()
                        ? "1.0" : command.schemaVersion().trim(),
                // dependencyHash 由绑定的 ToolVersion 集合决定（创建时无绑定 → 空集 hash）
                sha256("deps:[]"), "DRAFT", null, now, now, 0L);
        repository.insertVersion(version);
        return repository.findVersion(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Agent version was not persisted."));
    }

    public AgentVersion getVersion(long tenantId, long versionId) {
        return repository.findVersion(tenantId, versionId)
                .orElseThrow(() -> new PlatformException(ErrorCode.AGENT_VERSION_NOT_FOUND, 404,
                        "Agent version not found."));
    }

    public List<AgentVersion> listVersions(long tenantId, long agentId) {
        get(tenantId, agentId);
        return repository.listVersions(tenantId, agentId);
    }

    public AgentVersion publish(long tenantId, long agentId, long versionId,
                                long expectedRowVersion) {
        AgentConfig agent = get(tenantId, agentId);
        AgentVersion version = getVersion(tenantId, versionId);
        if (version.agentId() != agent.id()) {
            throw new PlatformException(ErrorCode.AGENT_VERSION_NOT_FOUND, 404,
                    "Agent version not found.");
        }
        if (version.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Agent version does not match.");
        }
        if (!"DRAFT".equals(version.status()) && !"VALIDATED".equals(version.status())) {
            throw new PlatformException(ErrorCode.AGENT_STATE_CONFLICT, 409,
                    "Agent version cannot be published in status " + version.status());
        }
        AgentDefinitionValidator.validate(version.definitionJson());
        Instant now = clock.instant();
        if (repository.publishVersion(tenantId, versionId, now, expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Agent version does not match.");
        }
        if (repository.updateAgentPublished(tenantId, agentId, versionId, "PUBLISHED",
                agent.rowVersion()) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Agent version does not match.");
        }
        return getVersion(tenantId, versionId);
    }

    public AgentVersion revokeVersion(long tenantId, long agentId, long versionId,
                                      long expectedRowVersion) {
        AgentConfig agent = get(tenantId, agentId);
        AgentVersion version = getVersion(tenantId, versionId);
        if (version.agentId() != agent.id()) {
            throw new PlatformException(ErrorCode.AGENT_VERSION_NOT_FOUND, 404,
                    "Agent version not found.");
        }
        if (!"PUBLISHED".equals(version.status())) {
            throw new PlatformException(ErrorCode.AGENT_STATE_CONFLICT, 409,
                    "Only PUBLISHED agent version can be revoked.");
        }
        if (version.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Agent version does not match.");
        }
        if (repository.revokeVersion(tenantId, versionId, expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Agent version does not match.");
        }
        return getVersion(tenantId, versionId);
    }

    // -------------------------------------------------------------- bindings

    /**
     * 绑定 Tool 版本到 Agent 版本。
     *
     * <p>⚠️ 必须指向明确的 AgentVersion + ToolVersion，且 ToolVersion 必须已发布
     * （DB-006 §10.1：禁止运行期自动选最新）。
     */
    public AgentToolBinding bindTool(long tenantId, long agentId,
                                     CreateBindingCommand command) {
        AgentConfig agent = get(tenantId, agentId);
        AgentVersion version = repository
                .findVersionOwned(tenantId, agent.id(), command.agentVersionId())
                .orElseThrow(() -> new PlatformException(ErrorCode.AGENT_VERSION_NOT_FOUND, 404,
                        "Agent version not found."));
        if (!"PUBLISHED".equals(version.status()) && !"VALIDATED".equals(version.status())
                && !"DRAFT".equals(version.status())) {
            throw new PlatformException(ErrorCode.AGENT_STATE_CONFLICT, 409,
                    "Agent version status does not allow binding: " + version.status());
        }
        if (command.toolId() <= 0 || command.toolVersionId() <= 0) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_BINDING_INVALID, 422,
                    "toolId and toolVersionId are required.");
        }
        if (command.bindingCode() == null || command.bindingCode().isBlank()
                || command.bindingCode().length() > 100) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_BINDING_INVALID, 422,
                    "bindingCode is required (max 100).");
        }
        // ToolVersion 必须存在、归属该 Tool 且已发布（或至少存在）
        var toolVersion = toolRepository
                .findVersionOwned(tenantId, command.toolId(), command.toolVersionId())
                .orElseThrow(() -> new PlatformException(ErrorCode.AGENT_TOOL_BINDING_INVALID, 422,
                        "Tool version not found for tool."));
        if (!"PUBLISHED".equals(toolVersion.status())) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_BINDING_INVALID, 422,
                    "Tool version must be PUBLISHED before binding.");
        }
        if (repository.findBindingByCode(tenantId, command.agentVersionId(),
                command.bindingCode().trim()).isPresent()) {
            throw new PlatformException(ErrorCode.AGENT_TOOL_BINDING_INVALID, 422,
                    "Binding code already exists in this agent version.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        AgentToolBinding binding = new AgentToolBinding(id, tenantId, agent.id(),
                command.agentVersionId(), command.toolId(), command.toolVersionId(),
                command.bindingCode().trim(),
                command.bindingConfigJson() == null || command.bindingConfigJson().isBlank()
                        ? "{}" : command.bindingConfigJson(),
                true, now, now, 0L);
        repository.insertBinding(binding);
        return repository.listBindings(tenantId, command.agentVersionId()).stream()
                .filter(b -> b.id() == id).findFirst()
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Binding was not persisted."));
    }

    public List<AgentToolBinding> listBindings(long tenantId, long agentId, long agentVersionId) {
        AgentConfig agent = get(tenantId, agentId);
        repository.findVersionOwned(tenantId, agent.id(), agentVersionId)
                .orElseThrow(() -> new PlatformException(ErrorCode.AGENT_VERSION_NOT_FOUND, 404,
                        "Agent version not found."));
        return repository.listBindings(tenantId, agentVersionId);
    }

    public AgentToolBinding setBindingEnabled(long tenantId, long agentId, long agentVersionId,
                                              long bindingId, boolean enabled,
                                              long expectedRowVersion) {
        AgentConfig agent = get(tenantId, agentId);
        repository.findVersionOwned(tenantId, agent.id(), agentVersionId)
                .orElseThrow(() -> new PlatformException(ErrorCode.AGENT_VERSION_NOT_FOUND, 404,
                        "Agent version not found."));
        AgentToolBinding binding = repository.listBindings(tenantId, agentVersionId).stream()
                .filter(b -> b.id() == bindingId).findFirst()
                .orElseThrow(() -> new PlatformException(ErrorCode.AGENT_TOOL_BINDING_INVALID, 422,
                        "Binding not found."));
        if (binding.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Binding version does not match.");
        }
        if (repository.updateBindingEnabled(tenantId, bindingId, enabled, expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Binding version does not match.");
        }
        return repository.listBindings(tenantId, agentVersionId).stream()
                .filter(b -> b.id() == bindingId).findFirst().orElse(binding);
    }

    // ---------------------------------------------------------------- helpers

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}