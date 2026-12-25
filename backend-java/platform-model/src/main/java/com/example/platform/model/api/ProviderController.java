package com.example.platform.model.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.model.application.provider.ModelService;
import com.example.platform.model.application.provider.ProviderService;
import com.example.platform.model.domain.provider.ModelConfig;
import com.example.platform.model.domain.provider.ModelVersion;
import com.example.platform.model.domain.provider.ProviderConfig;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Provider / Model 配置管理 API（CONTRACT-013 §17.1；M3.1）。
 *
 * <p>端点：
 * <ul>
 *   <li>{@code GET/POST /api/v1/providers}、{@code GET/PUT /api/v1/providers/{providerId}}；</li>
 *   <li>{@code POST /api/v1/providers/{providerId}/activate|disable}（启停）；</li>
 *   <li>{@code GET/POST /api/v1/models}、{@code GET /api/v1/models/{modelId}}；</li>
 *   <li>{@code POST /api/v1/models/{modelId}/versions}（不可变版本 DRAFT）；</li>
 *   <li>{@code POST /api/v1/models/{modelId}/versions/{versionId}/publish}（发布）。</li>
 * </ul>
 *
 * <p>⚠️ 权限：查看 {@code provider:view}/{@code model:view}；创建/更新
 * {@code provider:create}/{@code provider:update}/{@code model:create}/{@code model:update}。
 * 租户取自 JWT 主体，不接受客户端自报（AI-RULE-SEC-004）。
 */
@RestController
@RequestMapping("/api/v1")
public class ProviderController {

    private final ProviderService providerService;
    private final ModelService modelService;
    private final com.example.platform.model.application.provider.ApiKeyService apiKeyService;

    public ProviderController(ProviderService providerService, ModelService modelService,
                              com.example.platform.model.application.provider.ApiKeyService apiKeyService) {
        this.providerService = providerService;
        this.modelService = modelService;
        this.apiKeyService = apiKeyService;
    }

    // ---------------------------------------------------------------- provider

    @GetMapping("/providers")
    @PreAuthorize("hasAuthority('provider:view')")
    public ApiResponse<Map<String, Object>> listProviders(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = providerService.list(tenantId, page, size).stream()
                .map(ProviderController::providerView).toList();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("total", providerService.count(tenantId));
        data.put("page", page);
        data.put("size", size);
        return ApiResponse.of(data);
    }

    @PostMapping("/providers")
    @PreAuthorize("hasAuthority('provider:create')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createProvider(
            @Valid @RequestBody CreateProviderRequest request) {
        ProviderConfig created = providerService.create(actor().tenantId(),
                new ProviderService.CreateProviderCommand(
                        request.code(), request.name(), request.providerType(), request.baseUrl(),
                        request.apiProtocol(), request.authType(), request.connectionConfig(),
                        request.egressPolicy(), request.timeoutConfig(), request.description()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(providerView(created)));
    }

    @GetMapping("/providers/{providerId}")
    @PreAuthorize("hasAuthority('provider:view')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getProvider(
            @PathVariable("providerId") long providerId) {
        ProviderConfig provider = providerService.get(actor().tenantId(), providerId);
        return ResponseEntity.ok()
                .header("ETag", "\"" + provider.rowVersion() + "\"")
                .body(ApiResponse.of(providerView(provider)));
    }

    @PutMapping("/providers/{providerId}")
    @PreAuthorize("hasAuthority('provider:update')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateProvider(
            @PathVariable("providerId") long providerId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch,
            @Valid @RequestBody UpdateProviderRequest request) {
        long expected = requireRowVersion(ifMatch);
        ProviderConfig updated = providerService.update(actor().tenantId(), providerId, expected,
                request.name(), request.baseUrl(), request.description(),
                request.connectionConfig(), request.egressPolicy(), request.timeoutConfig());
        return ResponseEntity.ok()
                .header("ETag", "\"" + updated.rowVersion() + "\"")
                .body(ApiResponse.of(providerView(updated)));
    }

    @PostMapping("/providers/{providerId}/activate")
    @PreAuthorize("hasAuthority('provider:update')")
    public ApiResponse<Map<String, Object>> activateProvider(
            @PathVariable("providerId") long providerId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        ProviderConfig updated = providerService.changeStatus(actor().tenantId(), providerId,
                expected, "ACTIVE");
        return ApiResponse.of(providerView(updated));
    }

    @PostMapping("/providers/{providerId}/disable")
    @PreAuthorize("hasAuthority('provider:disable')")
    public ApiResponse<Map<String, Object>> disableProvider(
            @PathVariable("providerId") long providerId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        ProviderConfig updated = providerService.changeStatus(actor().tenantId(), providerId,
                expected, "DISABLED");
        return ApiResponse.of(providerView(updated));
    }

    // -------------------------------------------------------------- api keys

    /**
     * 提交 Provider API Key（受控；provider:manage_secret，CRITICAL）。
     * 响应只返回 maskedValue/fingerprint/hasKey（明文不落库、不回显）。
     */
    @PostMapping("/providers/{providerId}/api-keys")
    @PreAuthorize("hasAuthority('provider:manage_secret')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createApiKey(
            @PathVariable("providerId") long providerId,
            @Valid @RequestBody CreateApiKeyRequest request) {
        com.example.platform.model.domain.provider.ApiKeyRepository.ApiKeyRecord record =
                apiKeyService.create(actor().tenantId(), providerId, request.keyName(),
                        request.purpose(), request.apiKey(), null);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(apiKeyView(record)));
    }

    @GetMapping("/providers/{providerId}/api-keys")
    @PreAuthorize("hasAuthority('provider:view')")
    public ApiResponse<List<Map<String, Object>>> listApiKeys(
            @PathVariable("providerId") long providerId) {
        List<Map<String, Object>> items = apiKeyService.list(actor().tenantId(), providerId)
                .stream().map(ProviderController::apiKeyView).toList();
        return ApiResponse.of(items);
    }

    @PostMapping("/providers/{providerId}/api-keys/{apiKeyId}/revoke")
    @PreAuthorize("hasAuthority('provider:manage_secret')")
    public ApiResponse<Map<String, Object>> revokeApiKey(
            @PathVariable("providerId") long providerId,
            @PathVariable("apiKeyId") long apiKeyId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        long tenantId = actor().tenantId();
        var record = apiKeyService.list(tenantId, providerId).stream()
                .filter(k -> k.id() == apiKeyId).findFirst()
                .orElseThrow(() -> new PlatformException(
                        ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404, "API key not found."));
        var updated = apiKeyService.changeStatus(tenantId, record.id(), expected, "REVOKED");
        return ApiResponse.of(apiKeyView(updated));
    }

    // ------------------------------------------------------------------ models

    @GetMapping("/models")
    @PreAuthorize("hasAuthority('model:view')")
    public ApiResponse<Map<String, Object>> listModels(
            @RequestParam(name = "providerId", required = false) Long providerId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = modelService.listModels(tenantId, providerId, page, size)
                .stream().map(ProviderController::modelView).toList();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("total", modelService.countModels(tenantId, providerId));
        data.put("page", page);
        data.put("size", size);
        return ApiResponse.of(data);
    }

    @PostMapping("/models")
    @PreAuthorize("hasAuthority('model:create')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createModel(
            @Valid @RequestBody CreateModelRequest request) {
        ModelConfig created = modelService.createModel(actor().tenantId(),
                new ModelService.CreateModelCommand(
                        request.providerId(), request.code(), request.name(), request.modelCode(),
                        request.modelFamily(), request.modelType(), request.description()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(modelView(created)));
    }

    @GetMapping("/models/{modelId}")
    @PreAuthorize("hasAuthority('model:view')")
    public ApiResponse<Map<String, Object>> getModel(@PathVariable("modelId") long modelId) {
        ModelConfig model = modelService.getModel(actor().tenantId(), modelId);
        return ApiResponse.of(modelView(model));
    }

    @PostMapping("/models/{modelId}/versions")
    @PreAuthorize("hasAuthority('model:update')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createVersion(
            @PathVariable("modelId") long modelId,
            @Valid @RequestBody CreateModelVersionRequest request) {
        ModelVersion version = modelService.createVersion(actor().tenantId(), modelId,
                new ModelService.CreateVersionCommand(
                        request.versionLabel(), request.capabilities(), request.profile(),
                        request.priceVersion(), request.pricingSnapshot()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(versionView(version)));
    }

    @GetMapping("/models/{modelId}/versions")
    @PreAuthorize("hasAuthority('model:view')")
    public ApiResponse<List<Map<String, Object>>> listVersions(@PathVariable("modelId") long modelId) {
        List<Map<String, Object>> items = modelService.listVersions(actor().tenantId(), modelId)
                .stream().map(ProviderController::versionView).toList();
        return ApiResponse.of(items);
    }

    @PostMapping("/models/{modelId}/versions/{versionId}/publish")
    @PreAuthorize("hasAuthority('model:update')")
    public ApiResponse<Map<String, Object>> publishVersion(
            @PathVariable("modelId") long modelId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        ModelVersion published = modelService.publish(actor().tenantId(), modelId, versionId,
                expected);
        return ApiResponse.of(versionView(published));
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

    private static Map<String, Object> providerView(ProviderConfig p) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("providerId", String.valueOf(p.id()));
        view.put("code", p.code());
        view.put("name", p.name());
        view.put("providerType", p.providerType());
        view.put("baseUrl", p.baseUrl());
        view.put("apiProtocol", p.apiProtocol());
        view.put("authType", p.authType());
        view.put("status", p.status());
        view.put("description", p.description());
        view.put("rowVersion", p.rowVersion());
        return view;
    }

    private static Map<String, Object> apiKeyView(
            com.example.platform.model.domain.provider.ApiKeyRepository.ApiKeyRecord k) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("apiKeyId", String.valueOf(k.id()));
        view.put("providerId", String.valueOf(k.providerId()));
        view.put("keyName", k.keyName());
        view.put("purpose", k.purpose());
        view.put("maskedValue", k.maskedValue());
        view.put("fingerprint", k.fingerprint());
        view.put("hasKey", true);
        view.put("status", k.status());
        view.put("rowVersion", k.rowVersion());
        return view;
    }

    /** 提交 API Key 请求体（明文只出现在本请求中，响应不回显）。 */
    public record CreateApiKeyRequest(
            @NotBlank String keyName,
            @NotBlank String purpose,
            @NotBlank String apiKey) {
    }

    private static Map<String, Object> modelView(ModelConfig m) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("modelId", String.valueOf(m.id()));
        view.put("providerId", String.valueOf(m.providerId()));
        view.put("code", m.code());
        view.put("name", m.name());
        view.put("modelCode", m.modelCode());
        view.put("modelFamily", m.modelFamily());
        view.put("modelType", m.modelType());
        view.put("publishedVersionId",
                m.publishedVersionId() == null ? null : String.valueOf(m.publishedVersionId()));
        view.put("status", m.status());
        view.put("rowVersion", m.rowVersion());
        return view;
    }

    private static Map<String, Object> versionView(ModelVersion v) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("versionId", String.valueOf(v.id()));
        view.put("modelId", String.valueOf(v.modelId()));
        view.put("version", v.version());
        view.put("versionLabel", v.versionLabel());
        view.put("capabilities", v.capabilitiesJson());
        view.put("profile", v.profileJson());
        view.put("priceVersion", v.priceVersion());
        view.put("status", v.status());
        view.put("definitionHash", v.definitionHash());
        view.put("publishedAt", v.publishedAt() == null ? null : v.publishedAt().toString());
        view.put("rowVersion", v.rowVersion());
        return view;
    }

    // -------------------------------------------------------------- requests

    /** 创建 Provider 请求体。 */
    public record CreateProviderRequest(
            @NotBlank String code,
            @NotBlank String name,
            @NotBlank String providerType,
            String baseUrl,
            @NotBlank String apiProtocol,
            @NotBlank String authType,
            String connectionConfig,
            String egressPolicy,
            String timeoutConfig,
            String description) {
    }

    /** 更新 Provider 请求体。 */
    public record UpdateProviderRequest(
            String name,
            String baseUrl,
            String description,
            String connectionConfig,
            String egressPolicy,
            String timeoutConfig) {
    }

    /** 创建 Model 请求体。 */
    public record CreateModelRequest(
            @jakarta.validation.constraints.NotNull Long providerId,
            @NotBlank String code,
            String name,
            @NotBlank String modelCode,
            String modelFamily,
            @NotBlank String modelType,
            String description) {
    }

    /** 创建 ModelVersion 请求体。 */
    public record CreateModelVersionRequest(
            String versionLabel,
            @NotBlank String capabilities,
            String profile,
            String priceVersion,
            String pricingSnapshot) {
    }
}