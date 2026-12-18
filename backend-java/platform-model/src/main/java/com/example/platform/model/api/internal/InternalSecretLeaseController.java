package com.example.platform.model.api.internal;

import com.example.platform.model.application.secret.SecretLeaseService;
import com.example.platform.model.domain.secret.SecretLease;
import com.example.platform.model.domain.secret.SecretLeaseRequest;
import com.example.platform.security.application.service.ServiceIdentityContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Java 内部 API：申请短期秘密租约（internal-v1.yaml {@code POST /internal/v1/secret-leases}）。
 *
 * <p>⚠️ 响应必须 no-store（Cache-Control: no-store）；secretValue 只在响应出现一次；
 * 租户取自已验证的服务身份（ServiceIdentityFilter），请求体 tenantId 仅做一致性校验。
 */
@RestController
@RequestMapping("/internal/v1/secret-leases")
public class InternalSecretLeaseController {

    private final SecretLeaseService service;

    public InternalSecretLeaseController(SecretLeaseService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<SecretLease> issue(@Valid @RequestBody SecretLeaseBody request) {
        long serviceTenant = ServiceIdentityContext.require().tenantId();
        long requestedTenant = Long.parseLong(request.tenantId());
        if (serviceTenant != requestedTenant) {
            throw new com.example.platform.common.error.PlatformException(
                    com.example.platform.common.error.ErrorCode.TENANT_CONTEXT_MISMATCH, 403,
                    "Request identity does not match tenant context.");
        }
        SecretLease lease = service.issue(serviceTenant, new SecretLeaseRequest(
                serviceTenant,
                Long.parseLong(request.runId()),
                Long.parseLong(request.providerId()),
                Long.parseLong(request.modelVersionId()),
                request.purpose(),
                request.delegationJti(),
                request.requestId(),
                request.requestedTtlSeconds()));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(lease);
    }

    /** 租约申请体（字段对齐 secret-lease-request.schema.json；请求侧不含秘密）。 */
    public record SecretLeaseBody(
            @NotBlank @Pattern(regexp = "^[1-9][0-9]*$") String tenantId,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]*$") String runId,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]*$") String providerId,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]*$") String modelVersionId,
            @NotBlank @Pattern(regexp = "^(provider-auth|provider-test|embedding|rerank|evaluation)$")
            String purpose,
            @NotBlank String delegationJti,
            @NotBlank String requestId,
            Long requestedTtlSeconds) {
    }
}