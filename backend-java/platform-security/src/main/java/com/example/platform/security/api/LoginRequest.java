package com.example.platform.security.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * POST /api/v1/auth/login 请求体。
 *
 * <p>字段：username / password（必填）；tenantId 可选（多租户成员必须显式指定，
 * 不信任客户端自报——服务端仍以成员关系校验）；tenantCode 可选（租户编码，同 tenantId 语义）。
 */
public record LoginRequest(
        @NotBlank @Size(max = 128) String username,
        @NotBlank @Size(max = 256) String password,
        @Size(max = 20) String tenantId,
        @Size(max = 64) String tenantCode) {
}