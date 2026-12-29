package com.example.platform.workflow.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.workflow.application.WorkflowService;
import com.example.platform.workflow.domain.WorkflowConfig;
import com.example.platform.workflow.domain.WorkflowVersion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Workflow 配置管理 API（API契约 §2「POST / GET /api/v1/workflows」；DB-006 §11/§12；M6.1）。
 *
 * <p>权限：workflow:view / workflow:create / workflow:update / workflow:publish /
 * workflow:disable（种子已有）。
 *
 * <p>⚠️ 发布门禁（ADR-205 决策 3）：版本必须经 Python validate PASS（VALIDATED）才能发布。
 */
@RestController
@RequestMapping("/api/v1/workflows")
public class WorkflowController {

    private final WorkflowService service;

    public WorkflowController(WorkflowService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('workflow:view')")
    public ApiResponse<Map<String, Object>> list(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = service.list(tenantId, page, size).stream()
                .map(WorkflowController::workflowView).toList();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("total", service.count(tenantId));
        data.put("page", page);
        data.put("size", size);
        return ApiResponse.of(data);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('workflow:create')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @Valid @RequestBody CreateWorkflowRequest request) {
        WorkflowConfig created = service.create(actor().tenantId(),
                new WorkflowService.CreateWorkflowCommand(request.code(), request.name(),
                        request.description(), request.workflowType()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(workflowView(created)));
    }

    @GetMapping("/{workflowId}")
    @PreAuthorize("hasAuthority('workflow:view')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> get(
            @PathVariable("workflowId") long workflowId) {
        WorkflowConfig workflow = service.get(actor().tenantId(), workflowId);
        return ResponseEntity.ok().header("ETag", "\"" + workflow.rowVersion() + "\"")
                .body(ApiResponse.of(workflowView(workflow)));
    }

    @PostMapping("/{workflowId}/disable")
    @PreAuthorize("hasAuthority('workflow:disable')")
    public ApiResponse<Map<String, Object>> disable(
            @PathVariable("workflowId") long workflowId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        return ApiResponse.of(workflowView(
                service.disable(actor().tenantId(), workflowId, expected)));
    }

    @PostMapping("/{workflowId}/versions")
    @PreAuthorize("hasAuthority('workflow:update')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createVersion(
            @PathVariable("workflowId") long workflowId,
            @Valid @RequestBody CreateWorkflowVersionRequest request) {
        WorkflowVersion version = service.createVersion(actor().tenantId(), workflowId,
                new WorkflowService.CreateVersionCommand(request.versionLabel(),
                        request.definition(), request.schemaVersion()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(versionView(version)));
    }

    @GetMapping("/{workflowId}/versions")
    @PreAuthorize("hasAuthority('workflow:view')")
    public ApiResponse<List<Map<String, Object>>> listVersions(
            @PathVariable("workflowId") long workflowId) {
        List<Map<String, Object>> items = service.listVersions(actor().tenantId(), workflowId)
                .stream().map(WorkflowController::versionView).toList();
        return ApiResponse.of(items);
    }

    /** Python validate PASS 后置 VALIDATED（发布门禁前置条件）。 */
    @PostMapping("/{workflowId}/versions/{versionId}/validated")
    @PreAuthorize("hasAuthority('workflow:update')")
    public ApiResponse<Map<String, Object>> markValidated(
            @PathVariable("workflowId") long workflowId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        WorkflowVersion version = service.markValidated(actor().tenantId(), workflowId, versionId,
                expected);
        return ApiResponse.of(versionView(version));
    }

    @PostMapping("/{workflowId}/versions/{versionId}/publish")
    @PreAuthorize("hasAuthority('workflow:publish')")
    public ApiResponse<Map<String, Object>> publish(
            @PathVariable("workflowId") long workflowId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        WorkflowVersion published = service.publish(actor().tenantId(), workflowId, versionId,
                expected);
        return ApiResponse.of(versionView(published));
    }

    @PostMapping("/{workflowId}/versions/{versionId}/revoke")
    @PreAuthorize("hasAuthority('workflow:publish')")
    public ApiResponse<Map<String, Object>> revokeVersion(
            @PathVariable("workflowId") long workflowId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        WorkflowVersion revoked = service.revokeVersion(actor().tenantId(), workflowId,
                versionId, expected);
        return ApiResponse.of(versionView(revoked));
    }

    // ---------------------------------------------------------------- helpers

    private static long requireRowVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_PRECONDITION_REQUIRED, 428,
                    "If-Match header is required.");
        }
        String raw = ifMatch.trim();
        if (raw.startsWith("W/")) {
            raw = raw.substring(2);
        }
        if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length() >= 2) {
            raw = raw.substring(1, raw.length() - 1);
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "If-Match must be a row version.");
        }
    }

    private static AuthenticatedActor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    private static Map<String, Object> workflowView(WorkflowConfig w) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("workflowId", String.valueOf(w.id()));
        view.put("code", w.code());
        view.put("name", w.name());
        view.put("description", w.description());
        view.put("workflowType", w.workflowType());
        view.put("publishedVersionId", w.publishedVersionId() == null ? null
                : String.valueOf(w.publishedVersionId()));
        view.put("status", w.status());
        view.put("rowVersion", w.rowVersion());
        return view;
    }

    private static Map<String, Object> versionView(WorkflowVersion v) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("versionId", String.valueOf(v.id()));
        view.put("workflowId", String.valueOf(v.workflowId()));
        view.put("version", v.version());
        view.put("versionLabel", v.versionLabel());
        view.put("definitionHash", v.definitionHash());
        view.put("schemaVersion", v.schemaVersion());
        view.put("dependencyHash", v.dependencyHash());
        view.put("status", v.status());
        view.put("publishedAt", v.publishedAt() == null ? null : v.publishedAt().toString());
        view.put("rowVersion", v.rowVersion());
        return view;
    }

    /** 创建 Workflow 请求体。 */
    public record CreateWorkflowRequest(
            @NotBlank String code,
            @NotBlank String name,
            String description,
            @NotBlank String workflowType) {
    }

    /** 创建 Workflow 版本请求体（definition 为 JSON 字符串）。 */
    public record CreateWorkflowVersionRequest(
            String versionLabel,
            @NotBlank String definition,
            String schemaVersion) {
    }
}