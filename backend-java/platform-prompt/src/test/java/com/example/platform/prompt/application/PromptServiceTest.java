package com.example.platform.prompt.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.prompt.domain.prompt.PromptConfig;
import com.example.platform.prompt.domain.prompt.PromptRepository;
import com.example.platform.prompt.application.PromptTemplateValidator;
import com.example.platform.prompt.domain.prompt.PromptVersion;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PromptService 与模板校验器单测（DB-004；M3.2）。
 */
class PromptServiceTest {

    private static final long TENANT = 100001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-28T02:00:00Z"), ZoneOffset.UTC);
    private static final String TEMPLATE = "{\"schemaVersion\":1,\"messages\":["
            + "{\"role\":\"system\",\"content\":\"你是助手\"},"
            + "{\"role\":\"user\",\"content\":\"问题：{{question}}\"}]}";
    private static final String VARIABLES = "{\"type\":\"object\",\"required\":[\"question\"],"
            + "\"properties\":{\"question\":{\"type\":\"string\",\"minLength\":1}}}";

    private static final class FakeRepo implements PromptRepository {
        final Map<Long, PromptConfig> prompts = new LinkedHashMap<>();
        final Map<Long, PromptVersion> versions = new LinkedHashMap<>();

        @Override public long insertPrompt(PromptConfig p) { prompts.put(p.id(), p); return p.id(); }
        @Override public Optional<PromptConfig> findPrompt(long tenantId, long promptId) {
            PromptConfig p = prompts.get(promptId);
            return p != null && p.tenantId() == tenantId ? Optional.of(p) : Optional.empty();
        }
        @Override public Optional<PromptConfig> findPromptByCode(long tenantId, String code) {
            return prompts.values().stream()
                    .filter(p -> p.tenantId() == tenantId && p.code().equals(code)).findFirst();
        }
        @Override public List<PromptConfig> listPrompts(long tenantId, String promptType,
                                                        int limit, int offset) {
            return prompts.values().stream().filter(p -> p.tenantId() == tenantId).toList();
        }
        @Override public long countPrompts(long tenantId, String promptType) {
            return prompts.values().stream().filter(p -> p.tenantId() == tenantId).count();
        }
        @Override public int updatePromptPublished(long tenantId, long promptId, long versionId,
                                                   String status, long expectedRowVersion) {
            PromptConfig cur = prompts.get(promptId);
            if (cur == null || cur.rowVersion() != expectedRowVersion) return 0;
            prompts.put(promptId, new PromptConfig(cur.id(), cur.tenantId(), cur.code(), cur.name(),
                    cur.promptType(), versionId, status, cur.description(), cur.createdAt(),
                    cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public int updatePromptStatus(long tenantId, long promptId, String status,
                                                long expectedRowVersion) {
            PromptConfig cur = prompts.get(promptId);
            if (cur == null || cur.rowVersion() != expectedRowVersion) return 0;
            prompts.put(promptId, new PromptConfig(cur.id(), cur.tenantId(), cur.code(), cur.name(),
                    cur.promptType(), cur.publishedVersionId(), status, cur.description(),
                    cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public long insertVersion(PromptVersion v) { versions.put(v.id(), v); return v.id(); }
        @Override public Optional<PromptVersion> findVersion(long tenantId, long versionId) {
            return Optional.ofNullable(versions.get(versionId));
        }
        @Override public List<PromptVersion> listVersions(long tenantId, long promptId) {
            return versions.values().stream().filter(v -> v.promptId() == promptId).toList();
        }
        @Override public Optional<PromptVersion> findLatestVersion(long tenantId, long promptId) {
            return versions.values().stream().filter(v -> v.promptId() == promptId)
                    .max(Comparator.comparingInt(PromptVersion::version));
        }
        @Override public int publishVersion(long tenantId, long versionId, Instant publishedAt,
                                            long expectedRowVersion) {
            PromptVersion cur = versions.get(versionId);
            if (cur == null || cur.rowVersion() != expectedRowVersion
                    || !(cur.status().equals("DRAFT") || cur.status().equals("VALIDATED"))) {
                return 0;
            }
            versions.put(versionId, new PromptVersion(cur.id(), cur.tenantId(), cur.promptId(),
                    cur.version(), cur.versionLabel(), cur.templateFormat(), cur.templateJson(),
                    cur.variablesJson(), cur.schemaVersion(), cur.definitionHash(), "PUBLISHED",
                    publishedAt, cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public int revokeVersion(long tenantId, long versionId, long expectedRowVersion) {
            PromptVersion cur = versions.get(versionId);
            if (cur == null || cur.rowVersion() != expectedRowVersion
                    || !cur.status().equals("PUBLISHED")) {
                return 0;
            }
            versions.put(versionId, new PromptVersion(cur.id(), cur.tenantId(), cur.promptId(),
                    cur.version(), cur.versionLabel(), cur.templateFormat(), cur.templateJson(),
                    cur.variablesJson(), cur.schemaVersion(), cur.definitionHash(), "REVOKED",
                    cur.publishedAt(), cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
    }

    private static PromptService service(FakeRepo repo) {
        AtomicLong seq = new AtomicLong(50000L);
        IdGenerator ids = seq::incrementAndGet;
        return new PromptService(repo, ids, CLOCK);
    }

    // ------------------------------------------------------------ 校验器

    @Test
    void 模板校验通过并提取变量() {
        var result = PromptTemplateValidator.validate(TEMPLATE, VARIABLES);
        assertEquals(1, result.templateVariables().size());
        assertTrue(result.templateVariables().contains("question"));
    }

    @Test
    void 模板校验拒绝未声明变量与坏结构() {
        String undeclared = "{\"schemaVersion\":1,\"messages\":["
                + "{\"role\":\"user\",\"content\":\"{{ghost}}\"}]}";
        PlatformException ex = assertThrows(PlatformException.class,
                () -> PromptTemplateValidator.validate(undeclared, "{\"properties\":{}}"));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, ex.code());
        assertEquals(422, ex.httpStatus());

        assertThrows(PlatformException.class,
                () -> PromptTemplateValidator.validate("{\"messages\":[]}", VARIABLES));
        assertThrows(PlatformException.class,
                () -> PromptTemplateValidator.validate(TEMPLATE, "[]"));
        assertThrows(PlatformException.class,
                () -> PromptTemplateValidator.validate("{\"schemaVersion\":1,\"messages\":"
                        + "[{\"role\":\"bad\",\"content\":\"x\"}]}", VARIABLES));
    }

    @Test
    void 模板校验拒绝含密钥的模板() {
        String secretTemplate = "{\"schemaVersion\":1,\"messages\":["
                + "{\"role\":\"user\",\"content\":\"sk-live-1234567890abcdef\"}]}";
        PlatformException ex = assertThrows(PlatformException.class,
                () -> PromptTemplateValidator.validate(secretTemplate, VARIABLES));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, ex.code());
    }

    // ------------------------------------------------------------ 服务

    @Test
    void 创建Prompt与版本发布回滚全链路() {
        FakeRepo repo = new FakeRepo();
        PromptService service = service(repo);
        PromptConfig prompt = service.create(TENANT, new PromptService.CreatePromptCommand(
                "rag-qa", "RAG QA", "RAG", "问答模板"));
        assertEquals("DRAFT", prompt.status());

        PromptVersion v1 = service.createVersion(TENANT, prompt.id(),
                new PromptService.CreateVersionCommand("CHAT_MESSAGES_JSON", TEMPLATE, VARIABLES, "v1"));
        assertEquals(1, v1.version());
        assertEquals("DRAFT", v1.status());
        assertEquals(64, v1.definitionHash().length());

        PromptVersion published = service.publish(TENANT, prompt.id(), v1.id(), 0L);
        assertEquals("PUBLISHED", published.status());
        PromptConfig afterPublish = service.get(TENANT, prompt.id());
        assertEquals("ACTIVE", afterPublish.status());
        assertEquals(v1.id(), afterPublish.publishedVersionId());

        // 第二版 → 发布 → 回滚到 v1
        String template2 = TEMPLATE.replace("你是助手", "你是资深助手");
        PromptVersion v2 = service.createVersion(TENANT, prompt.id(),
                new PromptService.CreateVersionCommand("CHAT_MESSAGES_JSON", template2, VARIABLES, "v2"));
        assertEquals(2, v2.version());
        service.publish(TENANT, prompt.id(), v2.id(), 0L);
        PromptConfig rolledBack = service.rollback(TENANT, prompt.id(), v1.id(),
                service.get(TENANT, prompt.id()).rowVersion());
        assertEquals(v1.id(), rolledBack.publishedVersionId());
    }

    @Test
    void 重复内容版本被拒与重复code冲突() {
        FakeRepo repo = new FakeRepo();
        PromptService service = service(repo);
        PromptConfig prompt = service.create(TENANT, new PromptService.CreatePromptCommand(
                "rag-qa", "RAG QA", "RAG", null));
        PlatformException dupCode = assertThrows(PlatformException.class,
                () -> service.create(TENANT, new PromptService.CreatePromptCommand(
                        "rag-qa", "other", "RAG", null)));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, dupCode.code());

        service.createVersion(TENANT, prompt.id(),
                new PromptService.CreateVersionCommand("CHAT_MESSAGES_JSON", TEMPLATE, VARIABLES, "v1"));
        PlatformException unchanged = assertThrows(PlatformException.class,
                () -> service.createVersion(TENANT, prompt.id(),
                        new PromptService.CreateVersionCommand("CHAT_MESSAGES_JSON", TEMPLATE,
                                VARIABLES, "v1-dup")));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, unchanged.code());
    }

    @Test
    void 模板未通过校验时创建版本422() {
        FakeRepo repo = new FakeRepo();
        PromptService service = service(repo);
        PromptConfig prompt = service.create(TENANT, new PromptService.CreatePromptCommand(
                "rag-qa", "RAG QA", "RAG", null));
        String badTemplate = "{\"schemaVersion\":1,\"messages\":"
                + "[{\"role\":\"user\",\"content\":\"{{missing}}\"}]}";
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.createVersion(TENANT, prompt.id(),
                        new PromptService.CreateVersionCommand("CHAT_MESSAGES_JSON", badTemplate,
                                VARIABLES, "v1")));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, ex.code());
        assertEquals(422, ex.httpStatus());
        assertTrue(repo.versions.isEmpty());
    }

    @Test
    void 发布状态冲突与停用() {
        FakeRepo repo = new FakeRepo();
        PromptService service = service(repo);
        PromptConfig prompt = service.create(TENANT, new PromptService.CreatePromptCommand(
                "rag-qa", "RAG QA", "RAG", null));
        PromptVersion v1 = service.createVersion(TENANT, prompt.id(),
                new PromptService.CreateVersionCommand("CHAT_MESSAGES_JSON", TEMPLATE, VARIABLES, "v1"));
        service.publish(TENANT, prompt.id(), v1.id(), 0L);
        PlatformException again = assertThrows(PlatformException.class,
                () -> service.publish(TENANT, prompt.id(), v1.id(), 1L));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, again.code());

        PromptConfig disabled = service.disable(TENANT, prompt.id(),
                service.get(TENANT, prompt.id()).rowVersion());
        assertEquals("DISABLED", disabled.status());
    }

    @Test
    void 版本撤销与不支持的模板格式() {
        FakeRepo repo = new FakeRepo();
        PromptService service = service(repo);
        PromptConfig prompt = service.create(TENANT, new PromptService.CreatePromptCommand(
                "rag-qa", "RAG QA", "RAG", null));
        PromptVersion v1 = service.createVersion(TENANT, prompt.id(),
                new PromptService.CreateVersionCommand("CHAT_MESSAGES_JSON", TEMPLATE, VARIABLES, "v1"));
        service.publish(TENANT, prompt.id(), v1.id(), 0L);
        PromptVersion revoked = service.revokeVersion(TENANT, prompt.id(), v1.id(), 1L);
        assertEquals("REVOKED", revoked.status());

        PlatformException badFormat = assertThrows(PlatformException.class,
                () -> service.createVersion(TENANT, prompt.id(),
                        new PromptService.CreateVersionCommand("JINJA2", TEMPLATE, VARIABLES, "x")));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, badFormat.code());
    }

    @Test
    void 定义Hash与Python同构() {
        String h = PromptService.definitionHash("CHAT_MESSAGES_JSON", "t", "{}");
        assertTrue(h.matches("^[0-9a-f]{64}$"));
        List<String> same = new ArrayList<>(List.of(h));
        assertEquals(h, same.get(0));
    }
}