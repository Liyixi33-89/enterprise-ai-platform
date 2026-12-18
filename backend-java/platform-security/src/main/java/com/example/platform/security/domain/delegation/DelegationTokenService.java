package com.example.platform.security.domain.delegation;

/**
 * Delegation 令牌编解码端口（domain 定义，infrastructure 用 JWT ES256 实现）。
 *
 * <p>⚠️ CONTRACT-003 §4.2：必须非对称签名；不得接受 {@code alg:none}；
 * 不得从 Token 自带 URL 加载公钥；验证端使用可信密钥注册表。
 */
public interface DelegationTokenService {

    /** 签发（返回紧凑 JWS 字符串）。 */
    String sign(DelegationClaims claims);

    /**
     * 校验签名并解析 Claims。
     *
     * @throws DelegationTokenInvalidException 签名/格式/算法非法（不得接受 alg:none 或 HMAC）
     * @throws DelegationTokenExpiredException exp 已到（当前时间 ≥ exp）
     */
    DelegationClaims verify(String token);

    /** 当前时间（Unix 秒），便于测试固定时钟。 */
    long nowEpochSeconds();

    final class DelegationTokenInvalidException extends RuntimeException {
        public DelegationTokenInvalidException(String message) {
            super(message);
        }
    }

    final class DelegationTokenExpiredException extends RuntimeException {
        public DelegationTokenExpiredException(String message) {
            super(message);
        }
    }
}