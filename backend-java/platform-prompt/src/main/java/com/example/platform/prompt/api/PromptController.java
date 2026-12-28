package com.example.platform.prompt.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.prompt.application.PromptService;
import com.example.platform.prompt.domain.prompt.PromptConfig;
import com.example.platform.prompt.domain.prompt.PromptVersion;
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
 * Prompt 配置管理 API（API契约 §2「POST / GET /api/v1/prompts」；DB-004；M3.2）。
 *
 * <p>端点：
 * <ul>
 *   <li>{@code GET/POST /api/v1/prompts}；{@code GET /api/v1/prompts/{promptId}}；</li>
 *   <li>{@code POST/GET /api/v1/prompts/{promptId}/versions}；</li>
 *   <li>{@code POST /api/v1/prompts/{promptId}/versions/{versionId}/publish}（If-Match）；</li>
 *   <li>{@code POST /api/v1/prompts/{promptId}/versions/{versionId}/revoke}；</li>
 *   <li>{@code POST /api/v1/prompts/{promptId}/rollback/{versionId}}（发布指针回滚）；</li>
 *   <li>{@code POST /api/v1/prompts/{promptId}/disable}。</li>
 * </ul>
 *
 * <p>⚠️ 权限：prompt:view / prompt:create / prompt:update / prompt:publish / prompt:rollback /
 * prompt:disable（种子已有）。租户取自 JWT 主体。
 * ⚠️ 模板正文读取需 {@code prompt:view_content}（列表不返回正文）。
 */
@RestController
@RequestMapping("/api/v1/prompts")
public class PromptController {

    private final PromptService service;
    private final com.example.platform.prompt.domain.prompt.PromptRenderGateway renderGateway;

    public PromptController(PromptService service,
                           com.example.platform.prompt.domain.prompt.PromptRenderGateway renderGateway) {
        this.service = service;
        this.renderGateway = renderGateway;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('prompt:view')")
    public ApiResponse<Map<String, Object>> list(
            @RequestParam(name = "promptType", required = false) String promptType,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = service.list(tenantId, promptType, page, size).stream()
                .map(PromptController::promptView).toList();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("total", service.count(tenantId, promptType));
        data.put("page", page);
        data.put("size", size);
        return ApiResponse.of(data);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('prompt:create')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @Valid @RequestBody CreatePromptRequest request) {
        PromptConfig created = service.create(actor().tenantId(),
                new PromptService.CreatePromptCommand(request.code(), request.name(),
                        request.promptType(), request.description()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(promptView(created)));
    }

    @GetMapping("/{promptId}")
    @PreAuthorize("hasAuthority('prompt:view')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> get(@PathVariable("promptId") long promptId) {
        PromptConfig prompt = service.get(actor().tenantId(), promptId);
        return ResponseEntity.ok()
                .header("ETag", "\"" + prompt.rowVersion() + "\"")
                .body(ApiResponse.of(promptView(prompt)));
    }

    @PostMapping("/{promptId}/versions")
    @PreAuthorize("hasAuthority('prompt:update')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createVersion(
            @PathVariable("promptId") long promptId,
            @Valid @RequestBody CreatePromptVersionRequest request) {
        PromptVersion version = service.createVersion(actor().tenantId(), promptId,
                new PromptService.CreateVersionCommand(request.templateFormat(),
                        request.template(), request.variables(), request.versionLabel()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(versionView(version)));
    }

    @GetMapping("/{promptId}/versions")
    @PreAuthorize("hasAuthority('prompt:view')")
    public ApiResponse<List<Map<String, Object>>> listVersions(@PathVariable("promptId") long promptId) {
        List<Map<String, Object>> items = service.listVersions(actor().tenantId(), promptId)
                .stream().map(PromptController::versionView).toList();
        return ApiResponse.of(items);
    }

    @PostMapping("/{promptId}/versions/{versionId}/publish")
    @PreAuthorize("hasAuthority('prompt:publish')")
    public ApiResponse<Map<String, Object>> publish(
            @PathVariable("promptId") long promptId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        PromptVersion published = service.publish(actor().tenantId(), promptId, versionId, expected);
        return ApiResponse.of(versionView(published));
    }

    @PostMapping("/{promptId}/versions/{versionId}/revoke")
    @PreAuthorize("hasAuthority('prompt:publish')")
    public ApiResponse<Map<String, Object>> revokeVersion(
            @PathVariable("promptId") long promptId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        PromptVersion revoked = service.revokeVersion(actor().tenantId(), promptId, versionId,
                expected);
        return ApiResponse.of(versionView(revoked));
    }

    @PostMapping("/{promptId}/rollback/{versionId}")
    @PreAuthorize("hasAuthority('prompt:rollback')")
    public ApiResponse<Map<String, Object>> rollback(
            @PathVariable("promptId") long promptId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        PromptConfig prompt = service.rollback(actor().tenantId(), promptId, versionId, expected);
        return ApiResponse.of(promptView(prompt));
    }

    /**
     * 调试渲染：按指定版本渲染模板（prompt:test；实际渲染在 Python 执行侧）。
     * 变量缺失/类型错/未知变量 → 422；超预算 → 422 MODEL_CONTEXT_EXCEEDED。
     */
    @PostMapping("/{promptId}/versions/{versionId}/render")
    @PreAuthorize("hasAuthority('prompt:test')")
    public ApiResponse<Map<String, Object>> render(
            @PathVariable("promptId") long promptId,
            @PathVariable("versionId") long versionId,
            @Valid @RequestBody RenderPromptRequest request) {
        long tenantId = actor().tenantId();
        com.example.platform.prompt.domain.prompt.PromptVersion version =
                service.getVersion(tenantId, versionId);
        if (version.promptId() != promptId) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Prompt version does not belong to prompt.");
        }
        com.example.platform.prompt.domain.prompt.PromptRenderGateway.RenderOutcome outcome =
                renderGateway.render(tenantId, versionId, version.templateFormat(),
                        version.templateJson(), version.variablesJson(),
                        request.values() == null ? Map.of() : request.values(),
                        request.tokenBudget());
        Map<String, Object> data = new LinkedHashMap<>();
        try {
            data.put("messages", com.fasterxml.jackson.databind.json.JsonMapper.builder()
                    .build().readTree(outcome.messagesJson()));
        } catch (Exception ex) {
            data.put("messages", outcome.messagesJson());
        }
        data.put("renderedHash", outcome.renderedHash());
        data.put("tokenEstimate", outcome.tokenEstimate());
        data.put("truncated", outcome.truncated());
        return ApiResponse.of(data);
    }

    @PostMapping("/{promptId}/disable")
    @PreAuthorize("hasAuthority('prompt:disable')")
    public ApiResponse<Map<String, Object>> disable(
            @PathVariable("promptId") long promptId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        PromptConfig prompt = service.disable(actor().tenantId(), promptId, expected);
        return ApiResponse.of(promptView(prompt));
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

    private static Map<String, Object> promptView(PromptConfig p) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("promptId", String.valueOf(p.id()));
        view.put("code", p.code());
        view.put("name", p.name());
        view.put("promptType", p.promptType());
        view.put("publishedVersionId", p.publishedVersionId() == null ? null
                : String.valueOf(p.publishedVersionId()));
        view.put("status", p.status());
        view.put("description", p.description());
        view.put("rowVersion", p.rowVersion());
        return view;
    }

    private static Map<String, Object> versionView(PromptVersion v) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("versionId", String.valueOf(v.id()));
        view.put("promptId", String.valueOf(v.promptId()));
        view.put("version", v.version());
        view.put("versionLabel", v.versionLabel());
        view.put("templateFormat", v.templateFormat());
        view.put("schemaVersion", v.schemaVersion());
        view.put("definitionHash", v.definitionHash());
        view.put("status", v.status());
        view.put("publishedAt", v.publishedAt() == null ? null : v.publishedAt().toString());
        view.put("rowVersion", v.rowVersion());
        return view;
    }

    /** 创建 Prompt 请求体。 */
    public record CreatePromptRequest(
            @NotBlank String code,
            @NotBlank String name,
            @NotBlank String promptType,
            String description) {
    }

    /** 创建 Prompt 版本请求体（template/variables 为 JSON 字符串）。 */
    public record CreatePromptVersionRequest(
            String templateFormat,
            @NotBlank String template,
            String variables,
            String versionLabel) {
    }

    /** 调试渲染请求体。 */
    public record RenderPromptRequest(Map<String, Object> values, Integer tokenBudget) {
    }
}