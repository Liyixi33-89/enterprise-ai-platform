package com.example.platform.tool.api.internal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * POST /internal/v1/approvals/{approvalId}/consume 请求体。
 *
 * <p>契约：contracts/openapi/java-platform/internal-v1.yaml
 * required: runId / toolVersionId / userId / action / argsHash / nonce。
 */
public record ConsumeApprovalRequest(
        @NotBlank String runId,
        @NotBlank String toolVersionId,
        @NotBlank String userId,
        @NotBlank String action,
        @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String argsHash,
        @NotBlank String nonce) {
}