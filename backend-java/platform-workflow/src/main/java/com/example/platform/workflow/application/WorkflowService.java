package com.example.platform.workflow.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.workflow.domain.WorkflowConfig;
import com.example.platform.workflow.domain.WorkflowRepository;
import com.example.platform.workflow.domain.WorkflowVersion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Workflow 配置管理用例（DB-006 §11/§12；CONTRACT-007；M6.1）。
 *
 * <p>规则：
 * <ul>
 *   <li>创建 Workflow 默认 DRAFT；同租户 code 唯一（409 AGENT_WORKFLOW_CODE_CONFLICT）；</li>
 *   <li>版本创建：definition_json 校验（顶层对象、schemaVersion、nodes/edges 数组、uiMetadata 对象）
 *       → 422 AGENT_WORKFLOW_DEFINITION_INVALID；definitionHash 去重 409；版本号自增不可变；</li>
 *   <li>发布门禁（ADR-205 决策 3）：**必须 validationStatus == VALIDATED**（Python validate PASS
 *       后由 {@link #markValidated} 置位），否则 409 AGENT_WORKFLOW_VALIDATION_REQUIRED；</li>
 *   <li>⚠️ uiMetadata 不参与 definitionHash（CONTRACT-007 §3.4.5）。</li>
 * </ul>
 */
public class WorkflowService {

    private final WorkflowRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public WorkflowService(WorkflowRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public record CreateWorkflowCommand(String code, String name, String description,
                                        String workflowType) {
    }

    public record CreateVersionCommand(String versionLabel, String definitionJson,
                                       String schemaVersion) {
    }

    // -------------------------------------------------------------- workflow

    public WorkflowConfig create(long tenantId, CreateWorkflowCommand command) {
        WorkflowConfig.validateForCreate(command.code(), command.name(), command.workflowType());
        if (repository.findByCode(tenantId, command.code().trim()).isPresent()) {
            throw new PlatformException(ErrorCode.AGENT_WORKFLOW_CODE_CONFLICT, 409,
                    "Workflow code already exists.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        WorkflowConfig created = new WorkflowConfig(id, tenantId, command.code().trim(),
                command.name().trim(), command.description(), command.workflowType(), null,
                "DRAFT", now, now, 0L);
        repository.insertWorkflow(created);
        return repository.findWorkflow(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Workflow was not persisted."));
    }

    public WorkflowConfig get(long tenantId, long workflowId) {
        return repository.findWorkflow(tenantId, workflowId)
                .orElseThrow(() -> new PlatformException(ErrorCode.AGENT_WORKFLOW_NOT_FOUND, 404,
                        "Workflow not found."));
    }

    public List<WorkflowConfig> list(long tenantId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        return repository.listWorkflows(tenantId, safeSize, (safePage - 1) * safeSize);
    }

    public long count(long tenantId) {
        return repository.countWorkflows(tenantId);
    }

    public WorkflowConfig disable(long tenantId, long workflowId, long expectedRowVersion) {
        WorkflowConfig workflow = get(tenantId, workflowId);
        if (workflow.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Workflow version does not match.");
        }
        if (!"PUBLISHED".equals(workflow.status()) && !"DRAFT".equals(workflow.status())) {
            throw new PlatformException(ErrorCode.AGENT_WORKFLOW_STATE_CONFLICT, 409,
                    "Workflow cannot be disabled in status " + workflow.status());
        }
        if (repository.updateWorkflowStatus(tenantId, workflowId, "DISABLED", expectedRowVersion)
                == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Workflow version does not match.");
        }
        return get(tenantId, workflowId);
    }

    // ------------------------------------------------------------- versions

    public WorkflowVersion createVersion(long tenantId, long workflowId,
                                         CreateVersionCommand command) {
        WorkflowConfig workflow = get(tenantId, workflowId);
        WorkflowDefinitionValidator.validateStructure(command.definitionJson());
        String hash = definitionHash(command.definitionJson());
        repository.findLatestVersion(tenantId, workflowId).ifPresent(latest -> {
            if (hash.equals(latest.definitionHash())) {
                throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                        "Workflow version content is unchanged.");
            }
        });
        int nextVersion = repository.findLatestVersion(tenantId, workflowId)
                .map(WorkflowVersion::version).orElse(0) + 1;
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        WorkflowVersion version = new WorkflowVersion(id, tenantId, workflow.id(), nextVersion,
                command.versionLabel(), command.definitionJson(), hash,
                command.schemaVersion() == null || command.schemaVersion().isBlank()
                        ? "1.0" : command.schemaVersion().trim(),
                sha256("deps:[]"), "DRAFT", null, now, now, 0L);
        repository.insertVersion(version);
        return repository.findVersion(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Workflow version was not persisted."));
    }

    public WorkflowVersion getVersion(long tenantId, long versionId) {
        return repository.findVersion(tenantId, versionId)
                .orElseThrow(() -> new PlatformException(
                        ErrorCode.AGENT_WORKFLOW_VERSION_NOT_FOUND, 404,
                        "Workflow version not found."));
    }

    public List<WorkflowVersion> listVersions(long tenantId, long workflowId) {
        get(tenantId, workflowId);
        return repository.listVersions(tenantId, workflowId);
    }

    /** Python validate PASS 后置 VALIDATED（发布门禁的前置条件；ADR-205 决策 3）。 */
    public WorkflowVersion markValidated(long tenantId, long workflowId, long versionId,
                                         long expectedRowVersion) {
        WorkflowConfig workflow = get(tenantId, workflowId);
        WorkflowVersion version = getVersion(tenantId, versionId);
        if (version.workflowId() != workflow.id()) {
            throw new PlatformException(ErrorCode.AGENT_WORKFLOW_VERSION_NOT_FOUND, 404,
                    "Workflow version not found.");
        }
        if (version.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Workflow version does not match.");
        }
        if (!"DRAFT".equals(version.status()) && !"VALIDATING".equals(version.status())
                && !"VALIDATED".equals(version.status())) {
            throw new PlatformException(ErrorCode.AGENT_WORKFLOW_STATE_CONFLICT, 409,
                    "Workflow version cannot be validated in status " + version.status());
        }
        if (repository.markValidated(tenantId, versionId, "VALIDATED", expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Workflow version does not match.");
        }
        return getVersion(tenantId, versionId);
    }

    /** 发布（必须 VALIDATED；DRAFT 直接发布被拒 AGENT_WORKFLOW_VALIDATION_REQUIRED）。 */
    public WorkflowVersion publish(long tenantId, long workflowId, long versionId,
                                   long expectedRowVersion) {
        WorkflowConfig workflow = get(tenantId, workflowId);
        WorkflowVersion version = getVersion(tenantId, versionId);
        if (version.workflowId() != workflow.id()) {
            throw new PlatformException(ErrorCode.AGENT_WORKFLOW_VERSION_NOT_FOUND, 404,
                    "Workflow version not found.");
        }
        if (version.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Workflow version does not match.");
        }
        if ("DRAFT".equals(version.status()) || "VALIDATING".equals(version.status())) {
            // ADR-205 决策 3 发布门禁：只有 validationStatus == PASS 才允许发布
            throw new PlatformException(ErrorCode.AGENT_WORKFLOW_VALIDATION_REQUIRED, 409,
                    "Workflow version must pass Python validation before publish.");
        }
        if (!"VALIDATED".equals(version.status())) {
            throw new PlatformException(ErrorCode.AGENT_WORKFLOW_STATE_CONFLICT, 409,
                    "Workflow version cannot be published in status " + version.status());
        }
        Instant now = clock.instant();
        if (repository.publishVersion(tenantId, versionId, now, expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Workflow version does not match.");
        }
        if (repository.updateWorkflowPublished(tenantId, workflowId, versionId, "PUBLISHED",
                workflow.rowVersion()) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Workflow version does not match.");
        }
        return getVersion(tenantId, versionId);
    }

    public WorkflowVersion revokeVersion(long tenantId, long workflowId, long versionId,
                                         long expectedRowVersion) {
        WorkflowConfig workflow = get(tenantId, workflowId);
        WorkflowVersion version = getVersion(tenantId, versionId);
        if (version.workflowId() != workflow.id()) {
            throw new PlatformException(ErrorCode.AGENT_WORKFLOW_VERSION_NOT_FOUND, 404,
                    "Workflow version not found.");
        }
        if (!"PUBLISHED".equals(version.status())) {
            throw new PlatformException(ErrorCode.AGENT_WORKFLOW_STATE_CONFLICT, 409,
                    "Only PUBLISHED workflow version can be revoked.");
        }
        if (version.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Workflow version does not match.");
        }
        if (repository.revokeVersion(tenantId, versionId, expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Workflow version does not match.");
        }
        return getVersion(tenantId, versionId);
    }

    // -------------------------------------------------------------- helpers

    /** definitionHash（与 Python {@code workflow.validator.definition_hash} 同口径）。 */
    public static String definitionHash(String definitionJson) {
        String canonical = WorkflowDefinitionValidator.canonicalWithoutUiMetadata(definitionJson);
        return sha256(canonical);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}