package com.example.platform.security.api.internal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * POST /internal/v1/authorizations/check 请求体（SC-003）。
 *
 * <p>字段对齐 contracts/security/authorization-check-request.schema.json。
 */
public record AuthorizationCheckRequest(
        @NotBlank String delegationId,
        @NotBlank @Pattern(regexp = "^[1-9][0-9]*$") String tenantId,
        @NotBlank @Pattern(regexp = "^[1-9][0-9]*$") String userId,
        @NotBlank @Pattern(regexp = "^[1-9][0-9]*$") String runId,
        @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String manifestHash,
        @NotNull Long authEpoch,
        @NotBlank String action,
        @Valid @NotNull Resource resource,
        @NotBlank String requestId) {

    /** 被访问的具体资源（resourceId 必填，不允许类型级通配）。 */
    public record Resource(
            @NotBlank String resourceType,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]*$") String resourceId) {
    }
}