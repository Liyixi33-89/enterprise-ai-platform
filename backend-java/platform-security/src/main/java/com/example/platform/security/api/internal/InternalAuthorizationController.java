package com.example.platform.security.api.internal;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.application.delegation.AuthorizationCheckService;
import com.example.platform.security.application.delegation.DelegationVerifier;
import com.example.platform.security.application.service.ServiceIdentityContext;
import com.example.platform.security.domain.AuthorizationDecision;
import com.example.platform.security.domain.AuthorizationResult;
import com.example.platform.security.domain.delegation.DelegationClaims;
import com.example.platform.security.domain.delegation.DelegationTokenService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;

/**
 * Java 内部 API：动态授权检查（供 Python AI Engine 调用）。
 *
 * <p>契约：contracts/openapi/java-platform/internal-v1.yaml →
 * POST /internal/v1/authorizations/check（SC-003 请求 / SC-004 响应）。
 *
 * <p>⚠️ 三层验证缺一不可：
 * <ol>
 *   <li>服务身份（{@code ServiceIdentityFilter}）：证明谁在调用；</li>
 *   <li>Delegation（{@code X-Delegation-Token} 头）：证明代表哪个用户、针对哪个 Run、能做什么；</li>
 *   <li>当前用户授权（权限 + ACL + epoch）：证明现在仍然允许。</li>
 * </ol>
 * 不接受裸 role / 裸 userId 头；请求体 tenantId 必须与服务身份绑定租户一致；
 * 请求体 delegationId（jti）必须与令牌 jti 一致。
 */
@RestController
@RequestMapping("/internal/v1/authorizations")
public class InternalAuthorizationController {

    public static final String DELEGATION_TOKEN_HEADER = "X-Delegation-Token";
    private static final String AUDIENCE = DelegationVerifier.EXPECTED_AUDIENCE;

    private final AuthorizationCheckService checkService;
    private final DelegationTokenService tokenService;
    private final Clock clock;

    public InternalAuthorizationController(AuthorizationCheckService checkService,
                                           DelegationTokenService tokenService,
                                           Clock clock) {
        this.checkService = checkService;
        this.tokenService = tokenService;
        this.clock = clock;
    }

    @PostMapping("/check")
    public ResponseEntity<AuthorizationCheckResponse> check(
            @Valid @RequestBody AuthorizationCheckRequest request,
            @RequestHeader(name = DELEGATION_TOKEN_HEADER, required = false) String delegationToken) {
        long tenantId = parseLong(request.tenantId());
        long userId = parseLong(request.userId());
        long runId = parseLong(request.runId());

        // 请求体 tenantId 必须与服务身份绑定租户一致（CONTRACT-003 §9.3；不能仅信任请求体）
        long serviceTenant = ServiceIdentityContext.require().tenantId();
        if (serviceTenant != tenantId) {
            throw new PlatformException(ErrorCode.TENANT_CONTEXT_MISMATCH, 403,
                    "Request identity does not match tenant context.");
        }

        // delegationId（jti）必须与令牌一致：先验签解析，再由 checkService 完整校验
        if (delegationToken == null || delegationToken.isBlank()) {
            throw new PlatformException(ErrorCode.DELEGATION_INVALID, 403, "Delegation invalid.");
        }
        DelegationClaims parsed;
        try {
            parsed = tokenService.verify(delegationToken);
        } catch (DelegationTokenService.DelegationTokenExpiredException ex) {
            throw new PlatformException(ErrorCode.DELEGATION_EXPIRED, 403, "Delegation expired.");
        } catch (DelegationTokenService.DelegationTokenInvalidException ex) {
            throw new PlatformException(ErrorCode.DELEGATION_INVALID, 403, "Delegation invalid.");
        }
        if (!parsed.jti().equals(request.delegationId())) {
            throw new PlatformException(ErrorCode.DELEGATION_INVALID, 403, "Delegation invalid.");
        }

        Instant now = clock.instant();
        AuthorizationCheckService.CheckContext context = new AuthorizationCheckService.CheckContext(
                tenantId, userId, runId, request.manifestHash(), AUDIENCE,
                request.authEpoch(), request.action(),
                request.resource().resourceType(), request.resource().resourceId());
        AuthorizationResult result = checkService.check(delegationToken, context, now);
        return ResponseEntity.ok(AuthorizationCheckResponse.of(
                result.decision().name(),
                result.authorizationStatus().name(),
                now,
                result.authEpoch(),
                result.reasonCode().name()));
    }

    private static long parseLong(String raw) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Request argument is invalid.");
        }
    }
}