package com.example.platform.model.domain.secret;

/**
 * 密钥解密端口（domain 定义，infrastructure 实现）。
 *
 * <p>设计依据：DB-003 §5.4 信封加密——DEK 加密 API Key，KEK 包装 DEK；
 * AAD 绑定 tenantId / providerId / apiKeyId / purpose（DB-003 §5.4 列出的 4 字段）。
 *
 * <p>⚠️ 解密失败（AAD 不一致/密文损坏/KEK 不匹配）必须抛出异常，绝不返回占位值。
 */
public interface SecretDecryptor {

    /**
     * 解密 API Key 明文。
     *
     * @param apiKeyId 用于 AAD 绑定的密钥记录 ID
     * @throws SecretDecryptException 解密失败（拒绝签发租约）
     */
    String decrypt(long tenantId, long providerId, long apiKeyId, String purpose,
                   byte[] ciphertext, byte[] nonce, byte[] wrappedDek, String kekVersion,
                   String encryptionAlgorithm);

    /**
     * 信封加密 API Key 明文（受控写入；明文不落库/不回显）。
     *
     * @throws SecretDecryptException 加密失败（KEK 未配置或算法不支持）
     */
    Envelope encrypt(long tenantId, long providerId, long apiKeyId, String purpose,
                     String apiKeyPlaintext);

    /** 加密信封材料（ciphertext/nonce/wrappedDek）。 */
    record Envelope(byte[] ciphertext, byte[] nonce, byte[] wrappedDek) {
    }

    /** 解密失败。 */
    final class SecretDecryptException extends RuntimeException {
        public SecretDecryptException(String message) {
            super(message);
        }
    }
}