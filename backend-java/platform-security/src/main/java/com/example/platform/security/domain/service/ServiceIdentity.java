package com.example.platform.security.domain.service;

import java.time.Instant;

/**
 * 已认证的服务身份（CONTRACT-003 §10；contracts/security/service-identity.schema.json）。
 *
 * <p>⚠️ Service Identity ≠ Delegation：
 * <ul>
 *   <li>Service Identity 证明「谁在调用」；</li>
 *   <li>Delegation 证明「代表哪个用户、针对哪个 Run、能做什么」。</li>
 * </ul>
 * 二者必须同时验证；mTLS 服务身份不能替代用户级授权。
 *
 * @param serviceId   服务标识（须在可信服务白名单中，如 python-ai-engine）
 * @param serviceType 服务类型（internal-service）
 * @param environment 运行环境（production/staging/test/local）
 * @param tenantId    服务身份绑定的租户上下文（0 = 无租户绑定；内部调用必须显式绑定）
 */
public record ServiceIdentity(
        String serviceId,
        String serviceType,
        String environment,
        long tenantId) {

    public ServiceIdentity {
        if (serviceId == null || serviceId.isBlank()) {
            throw new IllegalArgumentException("serviceId must not be blank");
        }
        if (serviceType == null || serviceType.isBlank()) {
            throw new IllegalArgumentException("serviceType must not be blank");
        }
        if (environment == null || environment.isBlank()) {
            throw new IllegalArgumentException("environment must not be blank");
        }
        if (tenantId < 0) {
            throw new IllegalArgumentException("tenantId must be >= 0");
        }
    }
}