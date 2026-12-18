package com.example.platform.security.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.application.AuthenticationService;
import com.example.platform.security.application.CurrentUserView;
import com.example.platform.security.application.LoginResult;
import com.example.platform.security.application.session.SessionTokenService;
import com.example.platform.security.domain.SecurityPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

/**
 * 认证公网 API（/api/v1/auth/login、/api/v1/auth/me、/api/v1/auth/refresh）。
 *
 * <p>契约真源：contracts/openapi/java-platform/public-v1.yaml；API契约 §2
 * 「/api/v1/auth/login / /api/v1/auth/me —— Java认证；me含tenant/user/roles/permissions/
 * authEpoch/authorizationEpoch，不接收自报role」。
 *
 * <p>⚠️ /auth/me 的 tenantId 与权限都来自已验证的令牌 + 当前 DB 状态（服务端），
 * 不接受客户端自报 role / tenantId（ARCH-002 §11）。
 * <p>⚠️ /auth/refresh 走 refresh token（不走访问令牌）；响应 no-store。
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthenticationService authenticationService;
    private final SessionTokenService sessionTokenService;

    public AuthController(AuthenticationService authenticationService,
                          SessionTokenService sessionTokenService) {
        this.authenticationService = authenticationService;
        this.sessionTokenService = sessionTokenService;
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse.LoginData> login(@Valid @RequestBody LoginRequest request) {
        Long requestedTenantId = parseTenantId(request.tenantId());
        LoginResult result = authenticationService.login(
                request.username(), request.password(), requestedTenantId);
        return ApiResponse.of(new AuthResponse.LoginData(
                result.accessToken(),
                result.refreshToken(),
                result.expiresInSeconds(),
                new AuthResponse.UserData(
                        result.user().userId(),
                        result.user().tenantId(),
                        result.user().roles(),
                        result.user().permissions(),
                        result.user().authEpoch(),
                        result.user().authorizationEpoch())));
    }

    /**
     * Refresh Token 轮换（POST /api/v1/auth/refresh）。
     *
     * <p>⚠️ 响应 no-store；旧 refresh token 原子消费；重复提交已消费 token 按重放处理
     * （撤销整族 + 撤销会话，要求重新登录）。
     */
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<AuthResponse.LoginData>> refresh(
            @Valid @RequestBody RefreshRequest request) {
        SessionTokenService.RefreshResult result = sessionTokenService.refresh(request.refreshToken());
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .body(ApiResponse.of(new AuthResponse.LoginData(
                        result.accessToken(),
                        result.refreshToken(),
                        result.expiresInSeconds(),
                        new AuthResponse.UserData(
                                String.valueOf(result.userId()),
                                String.valueOf(result.tenantId()),
                                result.roles(),
                                result.permissions(),
                                result.authEpoch(),
                                result.authorizationEpoch()))));
    }

    @GetMapping("/me")
    public ApiResponse<AuthResponse.UserData> me() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof SecurityPrincipal principal)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        CurrentUserView view = authenticationService.currentUser(principal);
        return ApiResponse.of(new AuthResponse.UserData(
                view.userId(),
                view.tenantId(),
                view.roles(),
                view.permissions(),
                view.authEpoch(),
                view.authorizationEpoch()));
    }

    /** Refresh 请求体。 */
    public record RefreshRequest(@NotBlank @Size(max = 512) String refreshToken) {
    }

    private static Long parseTenantId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long value = Long.parseLong(raw.trim());
            if (value < 0) {
                throw new NumberFormatException("negative");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "tenantId must be a non-negative integer string.");
        }
    }
}