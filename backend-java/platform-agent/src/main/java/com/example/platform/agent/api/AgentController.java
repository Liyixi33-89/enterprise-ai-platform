package com.example.platform.agent.api;

import com.example.platform.agent.application.AgentService;
import com.example.platform.agent.domain.agent.AgentConfig;
import com.example.platform.agent.domain.agent.AgentToolBinding;
import com.example.platform.agent.domain.agent.AgentVersion;
import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
 * Agent 配置管理 API（API契约 §2「POST / GET /api/v1/agents」；DB-006 §6/§7/§10；M5.1）。
 *
 * <p>权限：agent:view / agent:create / agent:update / agent:publish / agent:disable（种子已有）。
 *
 * <p>⚠️ 绑定必须指向明确 AgentVersion + ToolVersion；绑定不等于调用权限。
 */
@RestController
@RequestMapping("/api/v1/agents")
public class AgentController {

    private final AgentService service;

    public AgentController(AgentService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('agent:view')")
    public ApiResponse<Map<String, Object>> list(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = service.list(tenantId, page, size).stream()
                .map(AgentController::agentView).toList();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("total", service.count(tenantId));
        data.put("page", page);
        data.put("size", size);
        return ApiResponse.of(data);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('agent:create')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @Valid @RequestBody CreateAgentRequest request) {
        AgentConfig created = service.create(actor().tenantId(),
                new AgentService.CreateAgentCommand(request.code(), request.name(),
                        request.description(), request.agentType()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(agentView(created)));
    }

    @GetMapping("/{agentId}")
    @PreAuthorize("hasAuthority('agent:view')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> get(@PathVariable("agentId") long agentId) {
        AgentConfig agent = service.get(actor().tenantId(), agentId);
        return ResponseEntity.ok().header("ETag", "\"" + agent.rowVersion() + "\"")
                .body(ApiResponse.of(agentView(agent)));
    }

    @PostMapping("/{agentId}/disable")
    @PreAuthorize("hasAuthority('agent:disable')")
    public ApiResponse<Map<String, Object>> disable(
            @PathVariable("agentId") long agentId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        return ApiResponse.of(agentView(service.disable(actor().tenantId(), agentId, expected)));
    }

    @PostMapping("/{agentId}/versions")
    @PreAuthorize("hasAuthority('agent:update')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createVersion(
            @PathVariable("agentId") long agentId,
            @Valid @RequestBody CreateAgentVersionRequest request) {
        AgentVersion version = service.createVersion(actor().tenantId(), agentId,
                new AgentService.CreateAgentVersionCommand(request.versionLabel(),
                        request.definition(), request.schemaVersion()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(versionView(version)));
    }

    @GetMapping("/{agentId}/versions")
    @PreAuthorize("hasAuthority('agent:view')")
    public ApiResponse<List<Map<String, Object>>> listVersions(@PathVariable("agentId") long agentId) {
        List<Map<String, Object>> items = service.listVersions(actor().tenantId(), agentId)
                .stream().map(AgentController::versionView).toList();
        return ApiResponse.of(items);
    }

    @PostMapping("/{agentId}/versions/{versionId}/publish")
    @PreAuthorize("hasAuthority('agent:publish')")
    public ApiResponse<Map<String, Object>> publish(
            @PathVariable("agentId") long agentId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        AgentVersion published = service.publish(actor().tenantId(), agentId, versionId, expected);
        return ApiResponse.of(versionView(published));
    }

    @PostMapping("/{agentId}/versions/{versionId}/revoke")
    @PreAuthorize("hasAuthority('agent:publish')")
    public ApiResponse<Map<String, Object>> revokeVersion(
            @PathVariable("agentId") long agentId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        AgentVersion revoked = service.revokeVersion(actor().tenantId(), agentId, versionId,
                expected);
        return ApiResponse.of(versionView(revoked));
    }

    // ---------------------------------------------------------------- bindings

    @GetMapping("/{agentId}/versions/{versionId}/tools")
    @PreAuthorize("hasAuthority('agent:view')")
    public ApiResponse<List<Map<String, Object>>> listBindings(
            @PathVariable("agentId") long agentId,
            @PathVariable("versionId") long versionId) {
        List<Map<String, Object>> items = service.listBindings(actor().tenantId(), agentId,
                        versionId).stream().map(AgentController::bindingView).toList();
        return ApiResponse.of(items);
    }

    @PostMapping("/{agentId}/versions/{versionId}/tools")
    @PreAuthorize("hasAuthority('agent:update')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> bindTool(
            @PathVariable("agentId") long agentId,
            @PathVariable("versionId") long versionId,
            @Valid @RequestBody BindToolRequest request) {
        AgentToolBinding binding = service.bindTool(actor().tenantId(), agentId,
                new AgentService.CreateBindingCommand(versionId, request.toolId(),
                        request.toolVersionId(), request.bindingCode(), request.bindingConfig()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(bindingView(binding)));
    }

    @PostMapping("/{agentId}/versions/{versionId}/tools/{bindingId}/enabled")
    @PreAuthorize("hasAuthority('agent:update')")
    public ApiResponse<Map<String, Object>> setBindingEnabled(
            @PathVariable("agentId") long agentId,
            @PathVariable("versionId") long versionId,
            @PathVariable("bindingId") long bindingId,
            @Valid @RequestBody BindingEnabledRequest request,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        AgentToolBinding binding = service.setBindingEnabled(actor().tenantId(), agentId,
                versionId, bindingId, request.enabled(), expected);
        return ApiResponse.of(bindingView(binding));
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

    private static Map<String, Object> agentView(AgentConfig a) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("agentId", String.valueOf(a.id()));
        view.put("code", a.code());
        view.put("name", a.name());
        view.put("description", a.description());
        view.put("agentType", a.agentType());
        view.put("publishedVersionId", a.publishedVersionId() == null ? null
                : String.valueOf(a.publishedVersionId()));
        view.put("status", a.status());
        view.put("rowVersion", a.rowVersion());
        return view;
    }

    private static Map<String, Object> versionView(AgentVersion v) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("versionId", String.valueOf(v.id()));
        view.put("agentId", String.valueOf(v.agentId()));
        view.put("version", v.version());
        view.put("versionLabel", v.versionLabel());
        view.put("definitionHash", v.definitionHash());
        view.put("dependencyHash", v.dependencyHash());
        view.put("schemaVersion", v.schemaVersion());
        view.put("status", v.status());
        view.put("publishedAt", v.publishedAt() == null ? null : v.publishedAt().toString());
        view.put("rowVersion", v.rowVersion());
        return view;
    }

    private static Map<String, Object> bindingView(AgentToolBinding b) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("bindingId", String.valueOf(b.id()));
        view.put("agentId", String.valueOf(b.agentId()));
        view.put("agentVersionId", String.valueOf(b.agentVersionId()));
        view.put("toolId", String.valueOf(b.toolId()));
        view.put("toolVersionId", String.valueOf(b.toolVersionId()));
        view.put("bindingCode", b.bindingCode());
        view.put("enabled", b.enabled());
        view.put("rowVersion", b.rowVersion());
        return view;
    }

    /** 创建 Agent 请求体。 */
    public record CreateAgentRequest(
            @NotBlank String code,
            @NotBlank String name,
            String description,
            @NotBlank String agentType) {
    }

    /** 创建 Agent 版本请求体。 */
    public record CreateAgentVersionRequest(
            String versionLabel,
            @NotBlank String definition,
            String schemaVersion) {
    }

    /** 绑定工具请求体（必须带明确 ToolVersion）。 */
    public record BindToolRequest(
            @NotNull Long toolId,
            @NotNull Long toolVersionId,
            @NotBlank String bindingCode,
            String bindingConfig) {
    }

    /** 绑定启用/停用请求体。 */
    public record BindingEnabledRequest(@NotNull Boolean enabled) {
    }
}