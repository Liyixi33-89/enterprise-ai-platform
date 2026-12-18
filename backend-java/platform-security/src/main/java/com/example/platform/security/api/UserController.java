package com.example.platform.security.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.security.application.management.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户管理 API（/api/v1/users）。
 *
 * <p>契约：contracts/openapi/java-platform/public-v1.yaml（createUser）；
 * API契约 §2「/api/v1/tenants、/users、/roles —— 平台/企业权限分别校验」；
 * AUTH-SPEC-001 §14（user:view / user:create / role:grant）。
 *
 * <p>⚠️ 租户上下文来自已认证主体（JWT），不接收客户端自报；创建用户即建立本租户成员关系。
 */
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('user:create')")
    public ResponseEntity<ApiResponse<UserService.UserView>> create(
            @Valid @RequestBody CreateUserRequest request) {
        long tenantId = actor().tenantId();
        UserService.UserView view = service.create(tenantId,
                new UserService.CreateUserCommand(
                        request.username(), request.displayName(), request.email(),
                        request.password(), request.roleCodes()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(view));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('user:view')")
    public ApiResponse<RoleController.PageResponse<UserService.UserView>> list(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<UserService.UserView> items = service.listMembers(tenantId, page, size);
        return ApiResponse.of(new RoleController.PageResponse<>(
                items, service.countMembers(tenantId), page, size));
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasAuthority('user:view')")
    public ApiResponse<UserService.UserView> get(@PathVariable("userId") long userId) {
        return ApiResponse.of(service.getMember(actor().tenantId(), userId));
    }

    @PostMapping("/{userId}/roles")
    @PreAuthorize("hasAuthority('role:grant')")
    public ApiResponse<UserService.UserView> bindRoles(
            @PathVariable("userId") long userId,
            @Valid @RequestBody BindRolesRequest request) {
        return ApiResponse.of(service.bindRoles(actor().tenantId(), userId, request.roleCodes()));
    }

    private static AuthenticatedActor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    /** 创建用户请求。 */
    public record CreateUserRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @Size(max = 128) String displayName,
            @Email @Size(max = 320) String email,
            @NotBlank @Size(min = 8, max = 256) String password,
            List<@NotBlank @Size(max = 64) String> roleCodes) {
    }

    /** 绑定角色请求。 */
    public record BindRolesRequest(
            @jakarta.validation.constraints.NotEmpty List<@NotBlank @Size(max = 64) String> roleCodes) {
    }
}