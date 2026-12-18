package com.example.platform.tenant.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.page.Paginated;
import com.example.platform.tenant.application.TenantService;
import com.example.platform.tenant.domain.NewTenant;
import com.example.platform.tenant.domain.Tenant;
import com.example.platform.tenant.domain.TenantType;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 租户公网 API（/api/v1/tenants）。
 *
 * <p>设计依据：API契约 §2「/api/v1/tenants、/users、/roles —— 平台/企业权限分别校验」；
 * PRD-01 §5.1 PRD01-004；DEC-API-005（错误码）。
 *
 * <p>⚠️ 不接收客户端自报 tenantId / role（ARCH-002 §11.1）。
 * 权限：创建需 {@code tenant:create}，查看需 {@code tenant:view}（平台管理员）。
 */
@RestController
@RequestMapping("/api/v1/tenants")
public class TenantController {

    private final TenantService service;

    public TenantController(TenantService service) {
        this.service = service;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('tenant:create')")
    public ResponseEntity<ApiResponse<TenantResponse>> create(
            @Valid @RequestBody CreateTenantRequest request,
            org.springframework.security.core.Authentication authentication) {
        long createdBy = createdBy(authentication);
        NewTenant input = new NewTenant(
                request.code(),
                request.name(),
                request.contact(),
                request.contactEmail(),
                TenantType.valueOf(request.tenantType()),
                request.timezone() == null || request.timezone().isBlank() ? "UTC" : request.timezone(),
                createdBy,
                "{}");
        Tenant created = service.create(input);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(TenantResponse.from(created)));
    }

    @GetMapping("/{tenantId}")
    @PreAuthorize("hasAuthority('tenant:view')")
    public ApiResponse<TenantResponse> get(@PathVariable("tenantId") long tenantId) {
        Tenant tenant = service.findById(tenantId)
                .orElseThrow(() -> new PlatformException(ErrorCode.TENANT_NOT_FOUND, 404,
                        "Tenant not found."));
        return ApiResponse.of(TenantResponse.from(tenant));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('tenant:view')")
    public ApiResponse<Paginated<TenantResponse>> list(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "page must be >= 1 and size must be in [1,100].");
        }
        Paginated<Tenant> result = service.list(page, size);
        Paginated<TenantResponse> mapped = new Paginated<>(
                result.items().stream().map(TenantResponse::from).toList(),
                result.total(), result.page(), result.size());
        return ApiResponse.of(mapped);
    }

    private static long createdBy(org.springframework.security.core.Authentication authentication) {
        if (authentication == null) {
            return 0L;
        }
        if (authentication.getPrincipal() instanceof com.example.platform.common.identity.AuthenticatedActor actor) {
            return actor.userId();
        }
        return 0L;
    }
}