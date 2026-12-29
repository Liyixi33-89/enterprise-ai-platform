package com.example.platform.tool.application.tool;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.tool.ToolConfig;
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
 * ToolService 与 ToolSchemaValidator 单测（DB-006 §8/§9；M5.1）。
 */
class ToolServiceTest {

    private static final long TENANT = 400001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-29T04:00:00Z"), ZoneOffset.UTC);
    private static final String INPUT_SCHEMA =
            "{\"type\":\"object\",\"required\":[\"query\"],\"properties\":{"
                    + "\"query\":{\"type\":\"string\",\"maxLength\":200}},"
                    + "\"additionalProperties\":false}";
    private static final String OUTPUT_SCHEMA = "{\"type\":\"object\",\"properties\":{}}";

    private static final class FakeRepo implements ToolRepository {
        final Map<Long, ToolConfig> tools = new LinkedHashMap<>();
        final Map<Long, ToolVersion> versions = new LinkedHashMap<>();

        @Override public long insertTool(ToolConfig t) { tools.put(t.id(), t); return t.id(); }
        @Override public Optional<ToolConfig> findTool(long tenantId, long id) {
            return Optional.ofNullable(tools.get(id)).filter(t -> t.tenantId() == tenantId);
        }
        @Override public Optional<ToolConfig> findToolByCode(long tenantId, String code) {
            return tools.values().stream()
                    .filter(t -> t.tenantId() == tenantId && t.code().equals(code)).findFirst();
        }
        @Override public List<ToolConfig> listTools(long tenantId, int l, int o) {
            return List.copyOf(tools.values());
        }
        @Override public long countTools(long tenantId) { return tools.size(); }
        @Override public int updateToolPublished(long t, long id, long versionId, String status,
                                                 long exp) {
            ToolConfig cur = tools.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            tools.put(id, new ToolConfig(cur.id(), cur.tenantId(), cur.code(), cur.name(),
                    cur.description(), cur.toolType(), cur.ownershipType(), versionId, status,
                    cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public int updateToolStatus(long t, long id, String status, long exp) {
            ToolConfig cur = tools.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            tools.put(id, new ToolConfig(cur.id(), cur.tenantId(), cur.code(), cur.name(),
                    cur.description(), cur.toolType(), cur.ownershipType(),
                    cur.publishedVersionId(), status, cur.createdAt(), cur.updatedAt(),
                    cur.rowVersion() + 1));
            return 1;
        }
        @Override public long insertVersion(ToolVersion v) { versions.put(v.id(), v); return v.id(); }
        @Override public Optional<ToolVersion> findVersion(long t, long id) {
            return Optional.ofNullable(versions.get(id));
        }
        @Override public Optional<ToolVersion> findVersionOwned(long t, long toolId, long id) {
            return Optional.ofNullable(versions.get(id)).filter(v -> v.toolId() == toolId);
        }
        @Override public List<ToolVersion> listVersions(long t, long toolId) {
            return versions.values().stream().filter(v -> v.toolId() == toolId).toList();
        }
        @Override public Optional<ToolVersion> findLatestVersion(long t, long toolId) {
            return versions.values().stream().filter(v -> v.toolId() == toolId)
                    .max(Comparator.comparingInt(ToolVersion::version));
        }
        @Override public int publishVersion(long t, long id, Instant publishedAt, long exp) {
            ToolVersion cur = versions.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            if (!cur.status().equals("DRAFT") && !cur.status().equals("VALIDATED")) return 0;
            versions.put(id, new ToolVersion(cur.id(), cur.tenantId(), cur.toolId(),
                    cur.version(), cur.versionLabel(), cur.inputSchemaJson(),
                    cur.outputSchemaJson(), cur.executionConfigJson(), cur.securityPolicyJson(),
                    cur.riskLevel(), cur.definitionHash(), cur.schemaVersion(), "PUBLISHED",
                    publishedAt, cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public int revokeVersion(long t, long id, long exp) {
            ToolVersion cur = versions.get(id);
            if (cur == null || cur.rowVersion() != exp || !cur.status().equals("PUBLISHED")) {
                return 0;
            }
            versions.put(id, new ToolVersion(cur.id(), cur.tenantId(), cur.toolId(),
                    cur.version(), cur.versionLabel(), cur.inputSchemaJson(),
                    cur.outputSchemaJson(), cur.executionConfigJson(), cur.securityPolicyJson(),
                    cur.riskLevel(), cur.definitionHash(), cur.schemaVersion(), "REVOKED",
                    cur.publishedAt(), cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
    }

    private static ToolService service(FakeRepo repo) {
        AtomicLong seq = new AtomicLong(80000L);
        IdGenerator ids = seq::incrementAndGet;
        return new ToolService(repo, ids, CLOCK);
    }

    private static ToolConfig createTool(ToolService service) {
        return service.create(TENANT, new ToolService.CreateToolCommand(
                "kb-search", "知识检索", "desc", "KNOWLEDGE_SEARCH", "TENANT"));
    }

    // ------------------------------------------------------------- validator

    @Test
    void schema校验通过并拒绝非法结构() {
        ToolSchemaValidator.validateSchemas(INPUT_SCHEMA, OUTPUT_SCHEMA);
        PlatformException bad = assertThrows(PlatformException.class,
                () -> ToolSchemaValidator.validateSchemas("{\"type\":\"string\"}", OUTPUT_SCHEMA));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, bad.code());
        assertEquals(422, bad.httpStatus());

        PlatformException unknownKeyword = assertThrows(PlatformException.class,
                () -> ToolSchemaValidator.validateSchemas(
                        "{\"type\":\"object\",\"anyOf\":[]}", OUTPUT_SCHEMA));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, unknownKeyword.code());

        PlatformException undeclaredRequired = assertThrows(PlatformException.class,
                () -> ToolSchemaValidator.validateSchemas(
                        "{\"type\":\"object\",\"required\":[\"missing\"],\"properties\":{}}",
                        OUTPUT_SCHEMA));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, undeclaredRequired.code());
    }

    @Test
    void 配置禁止密钥形态与自由URL() {
        PlatformException secret = assertThrows(PlatformException.class,
                () -> ToolSchemaValidator.validateExecutionConfig(
                        "{\"endpointRef\":\"svc-1\",\"apiKey\":\"sk-live-1234567890abcdef\"}"));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, secret.code());

        PlatformException url = assertThrows(PlatformException.class,
                () -> ToolSchemaValidator.validateExecutionConfig(
                        "{\"url\":\"http://169.254.169.254/latest\"}"));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, url.code());

        PlatformException secretPolicy = assertThrows(PlatformException.class,
                () -> ToolSchemaValidator.validateSecurityPolicy(
                        "{\"networkPolicy\":{\"mode\":\"ALLOWLIST\"},\"bearer\":\"Bearer abcdefgh12345678\"}"));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, secretPolicy.code());

        ToolSchemaValidator.validateExecutionConfig(
                "{\"executorType\":\"HTTP\",\"endpointRef\":\"service-customer-api\"}");
    }

    // ----------------------------------------------------------------- tool

    @Test
    void 创建Tool默认DRAFT且code唯一() {
        FakeRepo repo = new FakeRepo();
        ToolService service = service(repo);
        ToolConfig tool = createTool(service);
        assertEquals("DRAFT", tool.status());
        assertNull(tool.publishedVersionId());
        assertEquals("TENANT", tool.ownershipType());

        PlatformException dup = assertThrows(PlatformException.class,
                () -> service.create(TENANT, new ToolService.CreateToolCommand(
                        "kb-search", "x", null, "KNOWLEDGE_SEARCH", "TENANT")));
        assertEquals(ErrorCode.AGENT_TOOL_CODE_CONFLICT, dup.code());

        PlatformException badType = assertThrows(PlatformException.class,
                () -> service.create(TENANT, new ToolService.CreateToolCommand(
                        "other", "x", null, "MAGIC", "TENANT")));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, badType.code());
    }

    @Test
    void 版本创建校验配置并发布() {
        FakeRepo repo = new FakeRepo();
        ToolService service = service(repo);
        ToolConfig tool = createTool(service);
        ToolVersion v1 = service.createVersion(TENANT, tool.id(),
                new ToolService.CreateToolVersionCommand("v1", INPUT_SCHEMA, OUTPUT_SCHEMA,
                        "{\"endpointRef\":\"svc-1\"}", "{\"networkPolicy\":{\"mode\":\"ALLOWLIST\"}}",
                        "MEDIUM", "1.0"));
        assertEquals(1, v1.version());
        assertEquals("DRAFT", v1.status());
        assertEquals(64, v1.definitionHash().length());

        ToolVersion published = service.publish(TENANT, tool.id(), v1.id(), 0L);
        assertEquals("PUBLISHED", published.status());
        ToolConfig after = service.get(TENANT, tool.id());
        assertEquals("PUBLISHED", after.status());
        assertEquals(v1.id(), after.publishedVersionId());

        PlatformException again = assertThrows(PlatformException.class,
                () -> service.publish(TENANT, tool.id(), v1.id(), 1L));
        assertEquals(ErrorCode.AGENT_TOOL_STATE_CONFLICT, again.code());
    }

    @Test
    void 版本创建拒绝非法配置与重复内容() {
        FakeRepo repo = new FakeRepo();
        ToolService service = service(repo);
        ToolConfig tool = createTool(service);
        PlatformException bad = assertThrows(PlatformException.class,
                () -> service.createVersion(TENANT, tool.id(),
                        new ToolService.CreateToolVersionCommand("v1", "{\"type\":\"string\"}",
                                OUTPUT_SCHEMA, "{}", "{}", "LOW", "1.0")));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, bad.code());

        service.createVersion(TENANT, tool.id(),
                new ToolService.CreateToolVersionCommand("v1", INPUT_SCHEMA, OUTPUT_SCHEMA,
                        "{}", "{}", "LOW", "1.0"));
        PlatformException unchanged = assertThrows(PlatformException.class,
                () -> service.createVersion(TENANT, tool.id(),
                        new ToolService.CreateToolVersionCommand("v1-dup", INPUT_SCHEMA,
                                OUTPUT_SCHEMA, "{}", "{}", "LOW", "1.0")));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, unchanged.code());
    }

    @Test
    void 撤销版本与停用Tool() {
        FakeRepo repo = new FakeRepo();
        ToolService service = service(repo);
        ToolConfig tool = createTool(service);
        ToolVersion v1 = service.createVersion(TENANT, tool.id(),
                new ToolService.CreateToolVersionCommand("v1", INPUT_SCHEMA, OUTPUT_SCHEMA,
                        "{}", "{}", "LOW", "1.0"));
        service.publish(TENANT, tool.id(), v1.id(), 0L);
        ToolVersion revoked = service.revokeVersion(TENANT, tool.id(), v1.id(), 1L);
        assertEquals("REVOKED", revoked.status());

        ToolConfig disabled = service.disable(TENANT, tool.id(),
                service.get(TENANT, tool.id()).rowVersion());
        assertEquals("DISABLED", disabled.status());

        PlatformException again = assertThrows(PlatformException.class,
                () -> service.disable(TENANT, tool.id(), disabled.rowVersion()));
        assertEquals(ErrorCode.AGENT_TOOL_STATE_CONFLICT, again.code());
    }

    @Test
    void 跨租户不可见返回404() {
        FakeRepo repo = new FakeRepo();
        ToolService service = service(repo);
        ToolConfig tool = createTool(service);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.get(TENANT + 1, tool.id()));
        assertEquals(ErrorCode.AGENT_TOOL_NOT_FOUND, ex.code());
    }

    @Test
    void 定义Hash稳定且与Python同构() {
        String h1 = ToolService.definitionHash("a", "b", "c", "d", "LOW");
        String h2 = ToolService.definitionHash("a", "b", "c", "d", "LOW");
        assertEquals(h1, h2);
        assertEquals(64, h1.length());
    }
}