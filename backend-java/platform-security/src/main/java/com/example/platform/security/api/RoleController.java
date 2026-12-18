package com.example.platform.security.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.security.application.management.RoleService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 角色管理 API（/api/v1/roles）。
 *
 * <p>契约：contracts/openapi/java-platform/public-v1.yaml（createRole）；
 * API契约 §2「/api/v1/tenants、/users、/roles —— 平台/企业权限分别校验」；
 * AUTH-SPEC-001 §14（role:view / role:create / role:grant / role:revoke）。
 *
 * <p>⚠️ 租户上下文来自已认证主体（JWT），不接收客户端自报。
 */
@RestController
@RequestMapping("/api/v1/roles")
public class RoleController {

    private final RoleService service;

    public RoleController(RoleService service) {
        this.service = service;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('role:create')")
    public ResponseEntity<ApiResponse<RoleService.RoleView>> create(
            @Valid @RequestBody CreateRoleRequest request) {
        long tenantId = actor().tenantId();
        RoleService.RoleView view = service.create(tenantId,
                new RoleService.CreateRoleCommand(request.code(), request.name(), request.description()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(view));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('role:view')")
    public ApiResponse<PageResponse<RoleService.RoleView>> list(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<RoleService.RoleView> items = service.list(tenantId, page, size);
        return ApiResponse.of(new PageResponse<>(items, service.count(tenantId), page, size));
    }

    @GetMapping("/{roleId}")
    @PreAuthorize("hasAuthority('role:view')")
    public ApiResponse<RoleService.RoleView> get(@PathVariable("roleId") long roleId) {
        return ApiResponse.of(service.get(actor().tenantId(), roleId));
    }

    @PostMapping("/{roleId}/permissions")
    @PreAuthorize("hasAuthority('role:grant')")
    public ApiResponse<RoleService.RoleView> grant(
            @PathVariable("roleId") long roleId,
            @Valid @RequestBody GrantPermissionsRequest request) {
        return ApiResponse.of(service.grantPermissions(
                actor().tenantId(), roleId, request.permissionCodes()));
    }

    @DeleteMapping("/{roleId}/permissions/{permissionCode}")
    @PreAuthorize("hasAuthority('role:revoke')")
    public ApiResponse<RoleService.RoleView> revoke(
            @PathVariable("roleId") long roleId,
            @PathVariable("permissionCode") String permissionCode) {
        return ApiResponse.of(service.revokePermission(
                actor().tenantId(), roleId, permissionCode));
    }

    private static AuthenticatedActor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    /** 创建角色请求。 */
    public record CreateRoleRequest(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 128) String name,
            @Size(max = 512) String description) {
    }

    /** 授予权限请求（权限码列表）。 */
    public record GrantPermissionsRequest(
            @NotEmpty List<@NotBlank @Pattern(regexp = "^[a-z_]+:[a-z_]+$") String> permissionCodes) {
    }

    /** 分页响应。 */
    public record PageResponse<T>(List<T> items, long total, int page, int size) {
    }
}