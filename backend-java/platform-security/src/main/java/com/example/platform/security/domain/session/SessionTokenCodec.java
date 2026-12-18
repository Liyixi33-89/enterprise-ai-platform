package com.example.platform.security.domain.session;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Refresh Token 编解码（高熵随机值 + SHA-256 摘要）。
 *
 * <p>DB-002 §5.1：不存明文，仅存 token 的密码学摘要（token_hash = SHA-256，32 字节）。
 */
public final class SessionTokenCodec {

    private static final SecureRandom RANDOM = new SecureRandom();

    private SessionTokenCodec() {
    }

    /** 生成 32 字节随机明文，Base64 URL（无 padding）编码返回。 */
    public static String newTokenPlaintext() {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }

    /** 计算明文 token 的 SHA-256 摘要（32 字节）。 */
    public static byte[] sha256(String tokenPlaintext) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(tokenPlaintext.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}