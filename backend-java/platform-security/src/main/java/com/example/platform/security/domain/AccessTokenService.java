package com.example.platform.security.domain;

import java.time.Duration;

/**
 * 访问令牌签发/校验端口（domain 定义，infrastructure 用 JWT 实现）。
 *
 * <p>⚠️ 校验必须验证签名与有效期（AUTH-SPEC-001；AI-RULE-SEC-005），不得跳过验签。
 */
public interface AccessTokenService {

    /** 签发访问令牌（JWT 字符串）。 */
    String issue(AccessTokenClaims claims);

    /**
     * 校验并解析访问令牌。
     *
     * @throws TokenExpiredException 令牌签名有效但已过期（→ 401 AUTH_TOKEN_EXPIRED）
     * @throws TokenInvalidException 令牌缺失/格式错误/签名不符/issuer/audience 不符（→ 401 UNAUTHORIZED）
     */
    AccessTokenClaims verify(String token);

    /** 访问令牌有效期（秒），用于登录响应 expiresIn。 */
    long accessTokenTtlSeconds();

    /** 默认访问令牌 TTL。 */
    Duration DEFAULT_ACCESS_TOKEN_TTL = Duration.ofMinutes(30);

    /** 过期（签名正确）。 */
    final class TokenExpiredException extends RuntimeException {
        public TokenExpiredException(String message) {
            super(message);
        }
    }

    /** 无效（签名/格式/issuer/audience）。 */
    final class TokenInvalidException extends RuntimeException {
        public TokenInvalidException(String message) {
            super(message);
        }
    }
}