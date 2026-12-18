package com.example.platform.tenant.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * POST /api/v1/tenants 请求体。
 *
 * <p>字段真源：PRD-01 §5.1 PRD01-004（租户名称/租户标识/联系人/联系邮箱/租户类型/默认时区）；
 * 命名 camelCase 对齐 TC-001 fixtures（code/name/contact/contactEmail/tenantType/timezone）。
 */
public record CreateTenantRequest(
        @NotBlank @Size(max = 64) @Pattern(regexp = "^[a-z0-9][a-z0-9-]*$",
                message = "must be lowercase alphanumeric with hyphens") String code,
        @NotBlank @Size(max = 128) String name,
        @NotBlank @Size(max = 128) String contact,
        @NotBlank @Email @Size(max = 320) String contactEmail,
        @NotBlank @Pattern(regexp = "^(ENTERPRISE|TEAM|TRIAL)$") String tenantType,
        @Size(max = 64) String timezone) {
}