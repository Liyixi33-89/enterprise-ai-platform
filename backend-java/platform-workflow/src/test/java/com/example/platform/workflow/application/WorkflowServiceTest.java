package com.example.platform.workflow.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.workflow.domain.WorkflowConfig;
import com.example.platform.workflow.domain.WorkflowRepository;
import com.example.platform.workflow.domain.WorkflowVersion;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WorkflowService 与 WorkflowDefinitionValidator 单测（CONTRACT-007；M6.1）。
 */
class WorkflowServiceTest {

    private static final long TENANT = 600001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-29T06:00:00Z"), ZoneOffset.UTC);
    private static final String DEFINITION = "{\"schemaVersion\":\"1.0\","
            + "\"nodes\":[{\"nodeId\":\"start\",\"nodeType\":\"START\",\"config\":{}},"
            + "{\"nodeId\":\"llm\",\"nodeType\":\"LLM\",\"config\":{\"modelVersionId\":\"30001\","
            + "\"promptVersionId\":\"40001\",\"prompt\":\"hi\"}},"
            + "{\"nodeId\":\"end\",\"nodeType\":\"END\",\"config\":{}}],"
            + "\"edges\":[{\"edgeId\":\"e1\",\"sourceNodeId\":\"start\",\"targetNodeId\":\"llm\"},"
            + "{\"edgeId\":\"e2\",\"sourceNodeId\":\"llm\",\"targetNodeId\":\"end\"}],"
            + "\"uiMetadata\":{\"viewport\":{},\"positions\":{}}}";

    private static final class FakeRepo implements WorkflowRepository {
        final Map<Long, WorkflowConfig> workflows = new LinkedHashMap<>();
        final Map<Long, WorkflowVersion> versions = new LinkedHashMap<>();

        @Override public long insertWorkflow(WorkflowConfig w) {
            workflows.put(w.id(), w); return w.id();
        }
        @Override public Optional<WorkflowConfig> findWorkflow(long t, long id) {
            return Optional.ofNullable(workflows.get(id)).filter(w -> w.tenantId() == t);
        }
        @Override public Optional<WorkflowConfig> findByCode(long t, String code) {
            return workflows.values().stream()
                    .filter(w -> w.tenantId() == t && w.code().equals(code)).findFirst();
        }
        @Override public List<WorkflowConfig> listWorkflows(long t, int l, int o) {
            return List.copyOf(workflows.values());
        }
        @Override public long countWorkflows(long t) { return workflows.size(); }
        @Override public int updateWorkflowPublished(long t, long id, long v, String s, long e) {
            WorkflowConfig cur = workflows.get(id);
            if (cur == null || cur.rowVersion() != e) return 0;
            workflows.put(id, new WorkflowConfig(cur.id(), cur.tenantId(), cur.code(), cur.name(),
                    cur.description(), cur.workflowType(), v, s, cur.createdAt(), cur.updatedAt(),
                    cur.rowVersion() + 1));
            return 1;
        }
        @Override public int updateWorkflowStatus(long t, long id, String s, long e) {
            WorkflowConfig cur = workflows.get(id);
            if (cur == null || cur.rowVersion() != e) return 0;
            workflows.put(id, new WorkflowConfig(cur.id(), cur.tenantId(), cur.code(), cur.name(),
                    cur.description(), cur.workflowType(), cur.publishedVersionId(), s,
                    cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public long insertVersion(WorkflowVersion v) {
            versions.put(v.id(), v); return v.id();
        }
        @Override public Optional<WorkflowVersion> findVersion(long t, long id) {
            return Optional.ofNullable(versions.get(id));
        }
        @Override public Optional<WorkflowVersion> findVersionOwned(long t, long wf, long id) {
            return Optional.ofNullable(versions.get(id)).filter(v -> v.workflowId() == wf);
        }
        @Override public List<WorkflowVersion> listVersions(long t, long wf) {
            return versions.values().stream().filter(v -> v.workflowId() == wf).toList();
        }
        @Override public Optional<WorkflowVersion> findLatestVersion(long t, long wf) {
            return versions.values().stream().filter(v -> v.workflowId() == wf)
                    .max(Comparator.comparingInt(WorkflowVersion::version));
        }
        @Override public int publishVersion(long t, long id, Instant p, long e) {
            WorkflowVersion cur = versions.get(id);
            if (cur == null || cur.rowVersion() != e) return 0;
            if (!"DRAFT".equals(cur.status()) && !"VALIDATED".equals(cur.status())) return 0;
            versions.put(id, new WorkflowVersion(cur.id(), cur.tenantId(), cur.workflowId(),
                    cur.version(), cur.versionLabel(), cur.definitionJson(), cur.definitionHash(),
                    cur.schemaVersion(), cur.dependencyHash(), "PUBLISHED", p, cur.createdAt(),
                    cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public int revokeVersion(long t, long id, long e) {
            WorkflowVersion cur = versions.get(id);
            if (cur == null || cur.rowVersion() != e || !"PUBLISHED".equals(cur.status())) {
                return 0;
            }
            versions.put(id, new WorkflowVersion(cur.id(), cur.tenantId(), cur.workflowId(),
                    cur.version(), cur.versionLabel(), cur.definitionJson(), cur.definitionHash(),
                    cur.schemaVersion(), cur.dependencyHash(), "REVOKED", cur.publishedAt(),
                    cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public int markValidated(long t, long id, String status, long e) {
            WorkflowVersion cur = versions.get(id);
            if (cur == null || cur.rowVersion() != e) return 0;
            versions.put(id, new WorkflowVersion(cur.id(), cur.tenantId(), cur.workflowId(),
                    cur.version(), cur.versionLabel(), cur.definitionJson(), cur.definitionHash(),
                    cur.schemaVersion(), cur.dependencyHash(), status, cur.publishedAt(),
                    cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
    }

    private static WorkflowService service(FakeRepo repo) {
        AtomicLong seq = new AtomicLong(80000L);
        IdGenerator ids = seq::incrementAndGet;
        return new WorkflowService(repo, ids, CLOCK);
    }

    private static WorkflowConfig createWorkflow(WorkflowService service) {
        return service.create(TENANT, new WorkflowService.CreateWorkflowCommand(
                "rag-flow", "RAG 流程", "desc", "RAG"));
    }

    // ------------------------------------------------------------ validator

    @Test
    void 结构校验通过并拒绝非法结构() {
        WorkflowDefinitionValidator.validateStructure(DEFINITION);
        PlatformException bad = assertThrows(PlatformException.class,
                () -> WorkflowDefinitionValidator.validateStructure("{\"nodes\":[]}"));
        assertEquals(ErrorCode.AGENT_WORKFLOW_DEFINITION_INVALID, bad.code());
        assertEquals(422, bad.httpStatus());

        PlatformException secret = assertThrows(PlatformException.class,
                () -> WorkflowDefinitionValidator.validateStructure(
                        "{\"schemaVersion\":\"1.0\",\"nodes\":[],\"edges\":[],"
                                + "\"apiKey\":\"sk-live-1234567890abcdef\"}"));
        assertEquals(ErrorCode.AGENT_WORKFLOW_DEFINITION_INVALID, secret.code());
    }

    @Test
    void definitionHash忽略uiMetadata且与Python同口径() {
        String a = WorkflowService.definitionHash(DEFINITION);
        String b = WorkflowService.definitionHash(
                DEFINITION.replace("\"positions\":{}", "\"positions\":{\"x\":1}"));
        assertEquals(a, b);
        // 与 Python definition_hash 基准值一致（去 uiMetadata 的规范化 JSON 的 sha256）
        String simple = "{\"schemaVersion\":\"1.0\",\"nodes\":[{\"nodeId\":\"start\","
                + "\"nodeType\":\"START\",\"config\":{}}],\"edges\":[],"
                + "\"uiMetadata\":{\"a\":1}}";
        assertEquals("205fbd8a90082babbff0ea66503f45935b71c0b0914e36b9ae07cc38ef8ff6cc",
                WorkflowService.definitionHash(simple));
    }

    // -------------------------------------------------------------- service

    @Test
    void 创建Workflow与版本且code唯一() {
        FakeRepo repo = new FakeRepo();
        WorkflowService service = service(repo);
        WorkflowConfig workflow = createWorkflow(service);
        assertEquals("DRAFT", workflow.status());
        assertNull(workflow.publishedVersionId());

        PlatformException dup = assertThrows(PlatformException.class,
                () -> service.create(TENANT, new WorkflowService.CreateWorkflowCommand(
                        "rag-flow", "x", null, "RAG")));
        assertEquals(ErrorCode.AGENT_WORKFLOW_CODE_CONFLICT, dup.code());

        WorkflowVersion v1 = service.createVersion(TENANT, workflow.id(),
                new WorkflowService.CreateVersionCommand("v1", DEFINITION, "1.0"));
        assertEquals(1, v1.version());
        assertEquals("DRAFT", v1.status());
        assertEquals(64, v1.definitionHash().length());
    }

    @Test
    void 发布必须经VALIDATED_否则409() {
        FakeRepo repo = new FakeRepo();
        WorkflowService service = service(repo);
        WorkflowConfig workflow = createWorkflow(service);
        WorkflowVersion v1 = service.createVersion(TENANT, workflow.id(),
                new WorkflowService.CreateVersionCommand("v1", DEFINITION, "1.0"));

        // DRAFT 直接发布 → 409 AGENT_WORKFLOW_VALIDATION_REQUIRED
        PlatformException gate = assertThrows(PlatformException.class,
                () -> service.publish(TENANT, workflow.id(), v1.id(), 0L));
        assertEquals(ErrorCode.AGENT_WORKFLOW_VALIDATION_REQUIRED, gate.code());
        assertEquals(409, gate.httpStatus());

        // Python validate PASS → VALIDATED
        WorkflowVersion validated = service.markValidated(TENANT, workflow.id(), v1.id(), 0L);
        assertEquals("VALIDATED", validated.status());

        // 再发布成功
        WorkflowVersion published = service.publish(TENANT, workflow.id(), v1.id(), 1L);
        assertEquals("PUBLISHED", published.status());
        assertEquals("PUBLISHED", service.get(TENANT, workflow.id()).status());
        assertEquals(v1.id(), service.get(TENANT, workflow.id()).publishedVersionId());
    }

    @Test
    void 重复定义内容版本被拒() {
        FakeRepo repo = new FakeRepo();
        WorkflowService service = service(repo);
        WorkflowConfig workflow = createWorkflow(service);
        service.createVersion(TENANT, workflow.id(),
                new WorkflowService.CreateVersionCommand("v1", DEFINITION, "1.0"));
        PlatformException dup = assertThrows(PlatformException.class,
                () -> service.createVersion(TENANT, workflow.id(),
                        new WorkflowService.CreateVersionCommand("v1-dup", DEFINITION, "1.0")));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, dup.code());
    }

    @Test
    void 撤销版本与停用Workflow() {
        FakeRepo repo = new FakeRepo();
        WorkflowService service = service(repo);
        WorkflowConfig workflow = createWorkflow(service);
        WorkflowVersion v1 = service.createVersion(TENANT, workflow.id(),
                new WorkflowService.CreateVersionCommand("v1", DEFINITION, "1.0"));
        service.markValidated(TENANT, workflow.id(), v1.id(), 0L);
        service.publish(TENANT, workflow.id(), v1.id(), 1L);
        WorkflowVersion revoked = service.revokeVersion(TENANT, workflow.id(), v1.id(), 2L);
        assertEquals("REVOKED", revoked.status());

        WorkflowConfig disabled = service.disable(TENANT, workflow.id(),
                service.get(TENANT, workflow.id()).rowVersion());
        assertEquals("DISABLED", disabled.status());

        PlatformException again = assertThrows(PlatformException.class,
                () -> service.disable(TENANT, workflow.id(), disabled.rowVersion()));
        assertEquals(ErrorCode.AGENT_WORKFLOW_STATE_CONFLICT, again.code());
    }

    @Test
    void 跨租户不可见返回404() {
        FakeRepo repo = new FakeRepo();
        WorkflowService service = service(repo);
        WorkflowConfig workflow = createWorkflow(service);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.get(TENANT + 1, workflow.id()));
        assertEquals(ErrorCode.AGENT_WORKFLOW_NOT_FOUND, ex.code());
    }

    @Test
    void 定义非法时创建版本422() {
        FakeRepo repo = new FakeRepo();
        WorkflowService service = service(repo);
        WorkflowConfig workflow = createWorkflow(service);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.createVersion(TENANT, workflow.id(),
                        new WorkflowService.CreateVersionCommand("v1", "{\"nodes\":[]}", "1.0")));
        assertEquals(ErrorCode.AGENT_WORKFLOW_DEFINITION_INVALID, ex.code());
        assertTrue(repo.versions.isEmpty());
    }
}