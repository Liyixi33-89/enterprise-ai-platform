package com.example.platform.agent.application;

import com.example.platform.agent.domain.agent.AgentConfig;
import com.example.platform.agent.domain.agent.AgentRepository;
import com.example.platform.agent.domain.agent.AgentToolBinding;
import com.example.platform.agent.domain.agent.AgentVersion;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.tool.ToolRepository;
import com.example.platform.tool.domain.tool.ToolVersion;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * AgentService 与 AgentDefinitionValidator 单测（DB-006 §6/§7/§10；M5.1）。
 */
class AgentServiceTest {

    private static final long TENANT = 500001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-29T05:00:00Z"), ZoneOffset.UTC);
    private static final String DEFINITION =
            "{\"schemaVersion\":\"1.0\",\"agentType\":\"RAG\","
                    + "\"modelRef\":{\"modelVersionId\":\"30001\"},"
                    + "\"promptRef\":{\"promptVersionId\":\"40001\"},"
                    + "\"ragConfig\":{\"enabled\":true,\"knowledgeBaseIds\":[\"50001\"]},"
                    + "\"runtimePolicy\":{\"maxSteps\":20,\"timeoutSeconds\":120}}";

    private static final class FakeAgentRepo implements AgentRepository {
        final Map<Long, AgentConfig> agents = new LinkedHashMap<>();
        final Map<Long, AgentVersion> versions = new LinkedHashMap<>();
        final Map<Long, AgentToolBinding> bindings = new LinkedHashMap<>();

        @Override public long insertAgent(AgentConfig a) { agents.put(a.id(), a); return a.id(); }
        @Override public Optional<AgentConfig> findAgent(long t, long id) {
            return Optional.ofNullable(agents.get(id)).filter(a -> a.tenantId() == t);
        }
        @Override public Optional<AgentConfig> findAgentByCode(long t, String code) {
            return agents.values().stream()
                    .filter(a -> a.tenantId() == t && a.code().equals(code)).findFirst();
        }
        @Override public List<AgentConfig> listAgents(long t, int l, int o) {
            return List.copyOf(agents.values());
        }
        @Override public long countAgents(long t) { return agents.size(); }
        @Override public int updateAgentPublished(long t, long id, long versionId, String status,
                                                  long exp) {
            AgentConfig cur = agents.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            agents.put(id, new AgentConfig(cur.id(), cur.tenantId(), cur.code(), cur.name(),
                    cur.description(), cur.agentType(), versionId, status, cur.createdAt(),
                    cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public int updateAgentStatus(long t, long id, String status, long exp) {
            AgentConfig cur = agents.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            agents.put(id, new AgentConfig(cur.id(), cur.tenantId(), cur.code(), cur.name(),
                    cur.description(), cur.agentType(), cur.publishedVersionId(), status,
                    cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public long insertVersion(AgentVersion v) { versions.put(v.id(), v); return v.id(); }
        @Override public Optional<AgentVersion> findVersion(long t, long id) {
            return Optional.ofNullable(versions.get(id));
        }
        @Override public Optional<AgentVersion> findVersionOwned(long t, long agentId, long id) {
            return Optional.ofNullable(versions.get(id)).filter(v -> v.agentId() == agentId);
        }
        @Override public List<AgentVersion> listVersions(long t, long agentId) {
            return versions.values().stream().filter(v -> v.agentId() == agentId).toList();
        }
        @Override public Optional<AgentVersion> findLatestVersion(long t, long agentId) {
            return versions.values().stream().filter(v -> v.agentId() == agentId)
                    .max(Comparator.comparingInt(AgentVersion::version));
        }
        @Override public int publishVersion(long t, long id, Instant publishedAt, long exp) {
            AgentVersion cur = versions.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            if (!cur.status().equals("DRAFT") && !cur.status().equals("VALIDATED")) return 0;
            versions.put(id, new AgentVersion(cur.id(), cur.tenantId(), cur.agentId(),
                    cur.version(), cur.versionLabel(), cur.definitionJson(),
                    cur.definitionHash(), cur.schemaVersion(), cur.dependencyHash(), "PUBLISHED",
                    publishedAt, cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public int revokeVersion(long t, long id, long exp) {
            AgentVersion cur = versions.get(id);
            if (cur == null || cur.rowVersion() != exp || !cur.status().equals("PUBLISHED")) {
                return 0;
            }
            versions.put(id, new AgentVersion(cur.id(), cur.tenantId(), cur.agentId(),
                    cur.version(), cur.versionLabel(), cur.definitionJson(),
                    cur.definitionHash(), cur.schemaVersion(), cur.dependencyHash(), "REVOKED",
                    cur.publishedAt(), cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public long insertBinding(AgentToolBinding b) {
            bindings.put(b.id(), b); return b.id();
        }
        @Override public List<AgentToolBinding> listBindings(long t, long agentVersionId) {
            return bindings.values().stream()
                    .filter(b -> b.agentVersionId() == agentVersionId).toList();
        }
        @Override public Optional<AgentToolBinding> findBindingByCode(long t, long agentVersionId,
                                                                      String code) {
            return bindings.values().stream()
                    .filter(b -> b.agentVersionId() == agentVersionId
                            && b.bindingCode().equals(code)).findFirst();
        }
        @Override public int deleteBinding(long t, long id) { bindings.remove(id); return 1; }
        @Override public int updateBindingEnabled(long t, long id, boolean enabled, long exp) {
            AgentToolBinding cur = bindings.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            bindings.put(id, new AgentToolBinding(cur.id(), cur.tenantId(), cur.agentId(),
                    cur.agentVersionId(), cur.toolId(), cur.toolVersionId(), cur.bindingCode(),
                    cur.bindingConfigJson(), enabled, cur.createdAt(), cur.updatedAt(),
                    cur.rowVersion() + 1));
            return 1;
        }
    }

    private static final class FakeToolRepo implements ToolRepository {
        final Map<Long, ToolVersion> versions = new LinkedHashMap<>();

        void put(long toolId, ToolVersion v) { versions.put(v.id(), v); }
        @Override public long insertTool(com.example.platform.tool.domain.tool.ToolConfig t) { return 0; }
        @Override public Optional<com.example.platform.tool.domain.tool.ToolConfig> findTool(long t, long id) { return Optional.empty(); }
        @Override public Optional<com.example.platform.tool.domain.tool.ToolConfig> findToolByCode(long t, String c) { return Optional.empty(); }
        @Override public List<com.example.platform.tool.domain.tool.ToolConfig> listTools(long t, int l, int o) { return List.of(); }
        @Override public long countTools(long t) { return 0; }
        @Override public int updateToolPublished(long t, long id, long v, String s, long e) { return 0; }
        @Override public int updateToolStatus(long t, long id, String s, long e) { return 0; }
        @Override public long insertVersion(ToolVersion v) { versions.put(v.id(), v); return v.id(); }
        @Override public Optional<ToolVersion> findVersion(long t, long id) {
            return Optional.ofNullable(versions.get(id));
        }
        @Override public Optional<ToolVersion> findVersionOwned(long t, long toolId, long id) {
            return Optional.ofNullable(versions.get(id)).filter(v -> v.toolId() == toolId);
        }
        @Override public List<ToolVersion> listVersions(long t, long toolId) { return List.of(); }
        @Override public Optional<ToolVersion> findLatestVersion(long t, long toolId) { return Optional.empty(); }
        @Override public int publishVersion(long t, long id, Instant p, long e) { return 0; }
        @Override public int revokeVersion(long t, long id, long e) { return 0; }
    }

    private static AgentService service(FakeAgentRepo repo, FakeToolRepo toolRepo) {
        AtomicLong seq = new AtomicLong(90000L);
        IdGenerator ids = seq::incrementAndGet;
        return new AgentService(repo, toolRepo, ids, CLOCK);
    }

    private static ToolVersion toolVersion(long toolId, long versionId, String status) {
        return new ToolVersion(versionId, TENANT, toolId, 1, "v1",
                "{\"type\":\"object\"}", "{\"type\":\"object\"}", "{}", "{}", "LOW",
                "a".repeat(64), "1.0", status, null, CLOCK.instant(), CLOCK.instant(), 0L);
    }

    // ------------------------------------------------------------ validator

    @Test
    void 定义校验通过并拒绝非法定义() {
        AgentDefinitionValidator.validate(DEFINITION);

        PlatformException latest = assertThrows(PlatformException.class,
                () -> AgentDefinitionValidator.validate(
                        "{\"agentType\":\"RAG\",\"modelRef\":{\"modelVersionId\":\"latest\"}}"));
        assertEquals(ErrorCode.AGENT_DEFINITION_INVALID, latest.code());

        PlatformException secret = assertThrows(PlatformException.class,
                () -> AgentDefinitionValidator.validate(
                        "{\"agentType\":\"RAG\",\"apiKey\":\"sk-live-1234567890abcdef\"}"));
        assertEquals(ErrorCode.AGENT_DEFINITION_INVALID, secret.code());

        PlatformException badType = assertThrows(PlatformException.class,
                () -> AgentDefinitionValidator.validate("{\"agentType\":\"MAGIC\"}"));
        assertEquals(ErrorCode.AGENT_DEFINITION_INVALID, badType.code());

        PlatformException badSteps = assertThrows(PlatformException.class,
                () -> AgentDefinitionValidator.validate(
                        "{\"runtimePolicy\":{\"maxSteps\":0}}"));
        assertEquals(ErrorCode.AGENT_DEFINITION_INVALID, badSteps.code());

        PlatformException badKb = assertThrows(PlatformException.class,
                () -> AgentDefinitionValidator.validate(
                        "{\"ragConfig\":{\"knowledgeBaseIds\":[\"abc\"]}}"));
        assertEquals(ErrorCode.AGENT_DEFINITION_INVALID, badKb.code());

        PlatformException evalKey = assertThrows(PlatformException.class,
                () -> AgentDefinitionValidator.validate("{\"eval\":\"1+1\"}"));
        assertEquals(ErrorCode.AGENT_DEFINITION_INVALID, evalKey.code());
    }

    // ----------------------------------------------------------------- agent

    @Test
    void 创建Agent与版本发布() {
        FakeAgentRepo repo = new FakeAgentRepo();
        FakeToolRepo toolRepo = new FakeToolRepo();
        AgentService service = service(repo, toolRepo);
        AgentConfig agent = service.create(TENANT, new AgentService.CreateAgentCommand(
                "rag-agent", "RAG 助手", "desc", "RAG"));
        assertEquals("DRAFT", agent.status());
        assertNull(agent.publishedVersionId());

        PlatformException dup = assertThrows(PlatformException.class,
                () -> service.create(TENANT, new AgentService.CreateAgentCommand(
                        "rag-agent", "x", null, "RAG")));
        assertEquals(ErrorCode.AGENT_CODE_CONFLICT, dup.code());

        AgentVersion v1 = service.createVersion(TENANT, agent.id(),
                new AgentService.CreateAgentVersionCommand("v1", DEFINITION, "1.0"));
        assertEquals(1, v1.version());
        assertEquals("DRAFT", v1.status());
        assertEquals(64, v1.definitionHash().length());

        AgentVersion published = service.publish(TENANT, agent.id(), v1.id(), 0L);
        assertEquals("PUBLISHED", published.status());
        AgentConfig after = service.get(TENANT, agent.id());
        assertEquals("PUBLISHED", after.status());
        assertEquals(v1.id(), after.publishedVersionId());
    }

    @Test
    void 定义非法时创建版本422() {
        FakeAgentRepo repo = new FakeAgentRepo();
        AgentService service = service(repo, new FakeToolRepo());
        AgentConfig agent = service.create(TENANT, new AgentService.CreateAgentCommand(
                "a", "A", null, "RAG"));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.createVersion(TENANT, agent.id(),
                        new AgentService.CreateAgentVersionCommand("v1",
                                "{\"modelRef\":{\"modelVersionId\":\"latest\"}}", "1.0")));
        assertEquals(ErrorCode.AGENT_DEFINITION_INVALID, ex.code());
        assertEquals(422, ex.httpStatus());
        assertEquals(0, repo.versions.size());
    }

    @Test
    void 重复定义内容版本被拒() {
        FakeAgentRepo repo = new FakeAgentRepo();
        AgentService service = service(repo, new FakeToolRepo());
        AgentConfig agent = service.create(TENANT, new AgentService.CreateAgentCommand(
                "a", "A", null, "RAG"));
        service.createVersion(TENANT, agent.id(),
                new AgentService.CreateAgentVersionCommand("v1", DEFINITION, "1.0"));
        PlatformException dup = assertThrows(PlatformException.class,
                () -> service.createVersion(TENANT, agent.id(),
                        new AgentService.CreateAgentVersionCommand("v1-dup", DEFINITION, "1.0")));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, dup.code());
    }

    // -------------------------------------------------------------- bindings

    @Test
    void 绑定工具必须指向已发布ToolVersion() {
        FakeAgentRepo repo = new FakeAgentRepo();
        FakeToolRepo toolRepo = new FakeToolRepo();
        AgentService service = service(repo, toolRepo);
        AgentConfig agent = service.create(TENANT, new AgentService.CreateAgentCommand(
                "a", "A", null, "RAG"));
        AgentVersion v1 = service.createVersion(TENANT, agent.id(),
                new AgentService.CreateAgentVersionCommand("v1", DEFINITION, "1.0"));
        toolRepo.put(70001L, toolVersion(70001L, 71001L, "DRAFT"));

        // DRAFT ToolVersion 不能绑定
        PlatformException draft = assertThrows(PlatformException.class,
                () -> service.bindTool(TENANT, agent.id(), new AgentService.CreateBindingCommand(
                        v1.id(), 70001L, 71001L, "kb-search", null)));
        assertEquals(ErrorCode.AGENT_TOOL_BINDING_INVALID, draft.code());

        toolRepo.put(70001L, toolVersion(70001L, 71002L, "PUBLISHED"));
        AgentToolBinding binding = service.bindTool(TENANT, agent.id(),
                new AgentService.CreateBindingCommand(v1.id(), 70001L, 71002L, "kb-search", null));
        assertEquals("kb-search", binding.bindingCode());
        assertEquals(71002L, binding.toolVersionId());
        assertEquals(true, binding.enabled());

        // 同版本 bindingCode 重复
        PlatformException dup = assertThrows(PlatformException.class,
                () -> service.bindTool(TENANT, agent.id(), new AgentService.CreateBindingCommand(
                        v1.id(), 70001L, 71002L, "kb-search", null)));
        assertEquals(ErrorCode.AGENT_TOOL_BINDING_INVALID, dup.code());

        // 停用绑定
        AgentToolBinding disabled = service.setBindingEnabled(TENANT, agent.id(), v1.id(),
                binding.id(), false, binding.rowVersion());
        assertEquals(false, disabled.enabled());
    }

    @Test
    void 绑定不存在的ToolVersion被拒() {
        FakeAgentRepo repo = new FakeAgentRepo();
        AgentService service = service(repo, new FakeToolRepo());
        AgentConfig agent = service.create(TENANT, new AgentService.CreateAgentCommand(
                "a", "A", null, "RAG"));
        AgentVersion v1 = service.createVersion(TENANT, agent.id(),
                new AgentService.CreateAgentVersionCommand("v1", DEFINITION, "1.0"));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.bindTool(TENANT, agent.id(), new AgentService.CreateBindingCommand(
                        v1.id(), 70001L, 71002L, "kb-search", null)));
        assertEquals(ErrorCode.AGENT_TOOL_BINDING_INVALID, ex.code());
    }

    @Test
    void 跨租户Agent不可见() {
        FakeAgentRepo repo = new FakeAgentRepo();
        AgentService service = service(repo, new FakeToolRepo());
        AgentConfig agent = service.create(TENANT, new AgentService.CreateAgentCommand(
                "a", "A", null, "RAG"));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.get(TENANT + 1, agent.id()));
        assertEquals(ErrorCode.AGENT_NOT_FOUND, ex.code());
    }
}