package com.example.platform.tool.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.tool.application.tool.ToolService;
import com.example.platform.tool.domain.tool.ToolConfig;
import com.example.platform.tool.domain.tool.ToolVersion;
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
 * Tool 配置管理 API（API契约 §2「POST / GET /api/v1/tools」；DB-006 §8/§9；M5.1）。
 *
 * <p>权限：tool:view / tool:create / tool:update / tool:publish / tool:disable（种子已有）。
 *
 * <p>⚠️ Tool 类型不等于执行权限；配置中不得保存 API Key（DB-006 §9.5）。
 */
@RestController
@RequestMapping("/api/v1/tools")
public class ToolController {

    private final ToolService service;

    public ToolController(ToolService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('tool:view')")
    public ApiResponse<Map<String, Object>> list(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = service.list(tenantId, page, size).stream()
                .map(ToolController::toolView).toList();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("total", service.count(tenantId));
        data.put("page", page);
        data.put("size", size);
        return ApiResponse.of(data);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('tool:create')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @Valid @RequestBody CreateToolRequest request) {
        ToolConfig created = service.create(actor().tenantId(),
                new ToolService.CreateToolCommand(request.code(), request.name(),
                        request.description(), request.toolType(), request.ownershipType()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(toolView(created)));
    }

    @GetMapping("/{toolId}")
    @PreAuthorize("hasAuthority('tool:view')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> get(@PathVariable("toolId") long toolId) {
        ToolConfig tool = service.get(actor().tenantId(), toolId);
        return ResponseEntity.ok().header("ETag", "\"" + tool.rowVersion() + "\"")
                .body(ApiResponse.of(toolView(tool)));
    }

    @PostMapping("/{toolId}/disable")
    @PreAuthorize("hasAuthority('tool:disable')")
    public ApiResponse<Map<String, Object>> disable(
            @PathVariable("toolId") long toolId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        ToolConfig tool = service.disable(actor().tenantId(), toolId, expected);
        return ApiResponse.of(toolView(tool));
    }

    @PostMapping("/{toolId}/versions")
    @PreAuthorize("hasAuthority('tool:update')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createVersion(
            @PathVariable("toolId") long toolId,
            @Valid @RequestBody CreateToolVersionRequest request) {
        ToolVersion version = service.createVersion(actor().tenantId(), toolId,
                new ToolService.CreateToolVersionCommand(request.versionLabel(),
                        request.inputSchema(), request.outputSchema(), request.executionConfig(),
                        request.securityPolicy(), request.riskLevel(), request.schemaVersion()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(versionView(version)));
    }

    @GetMapping("/{toolId}/versions")
    @PreAuthorize("hasAuthority('tool:view')")
    public ApiResponse<List<Map<String, Object>>> listVersions(@PathVariable("toolId") long toolId) {
        List<Map<String, Object>> items = service.listVersions(actor().tenantId(), toolId)
                .stream().map(ToolController::versionView).toList();
        return ApiResponse.of(items);
    }

    @PostMapping("/{toolId}/versions/{versionId}/publish")
    @PreAuthorize("hasAuthority('tool:publish')")
    public ApiResponse<Map<String, Object>> publish(
            @PathVariable("toolId") long toolId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        ToolVersion published = service.publish(actor().tenantId(), toolId, versionId, expected);
        return ApiResponse.of(versionView(published));
    }

    @PostMapping("/{toolId}/versions/{versionId}/revoke")
    @PreAuthorize("hasAuthority('tool:publish')")
    public ApiResponse<Map<String, Object>> revokeVersion(
            @PathVariable("toolId") long toolId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        ToolVersion revoked = service.revokeVersion(actor().tenantId(), toolId, versionId,
                expected);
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

    private static Map<String, Object> toolView(ToolConfig t) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("toolId", String.valueOf(t.id()));
        view.put("code", t.code());
        view.put("name", t.name());
        view.put("description", t.description());
        view.put("toolType", t.toolType());
        view.put("ownershipType", t.ownershipType());
        view.put("publishedVersionId", t.publishedVersionId() == null ? null
                : String.valueOf(t.publishedVersionId()));
        view.put("status", t.status());
        view.put("rowVersion", t.rowVersion());
        return view;
    }

    private static Map<String, Object> versionView(ToolVersion v) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("versionId", String.valueOf(v.id()));
        view.put("toolId", String.valueOf(v.toolId()));
        view.put("version", v.version());
        view.put("versionLabel", v.versionLabel());
        view.put("riskLevel", v.riskLevel());
        view.put("definitionHash", v.definitionHash());
        view.put("schemaVersion", v.schemaVersion());
        view.put("status", v.status());
        view.put("publishedAt", v.publishedAt() == null ? null : v.publishedAt().toString());
        view.put("rowVersion", v.rowVersion());
        return view;
    }

    /** 创建 Tool 请求体。 */
    public record CreateToolRequest(
            @NotBlank String code,
            @NotBlank String name,
            String description,
            @NotBlank String toolType,
            @NotBlank String ownershipType) {
    }

    /** 创建 Tool 版本请求体。 */
    public record CreateToolVersionRequest(
            String versionLabel,
            @NotBlank String inputSchema,
            String outputSchema,
            String executionConfig,
            String securityPolicy,
            String riskLevel,
            String schemaVersion) {
    }
}