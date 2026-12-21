package com.example.platform.common.service;

/**
 * 服务身份断言签发端口（common 契约）。
 *
 * <p>为什么在 common：{@code platform-integration} 调用 Python 内部 API 时需要以
 * {@code java-platform} 服务身份签发断言（CONTRACT-003 §10），但按模块依赖表
 * integration 不能依赖 platform-security；故以 common 端口解耦，由 bootstrap 装配
 * （实现委托 {@code ServiceIdentityVerifier#sign}）。
 */
public interface ServiceAssertionSigner {

    /**
     * 签发服务身份断言（{@code base64url(json).hex(hmac_sha256)}）。
     *
     * @param tenantId   租户上下文（服务身份绑定租户）
     * @param ttlSeconds 有效期（秒）
     */
    String sign(long tenantId, long ttlSeconds);
}