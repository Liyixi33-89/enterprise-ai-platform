package com.example.platform.model.infrastructure.secret;

import com.example.platform.model.domain.secret.SecretDecryptor;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * 信封加密解密实现（AES-256-GCM；JDK 内置，无外部 KMS 依赖）。
 *
 * <p>流程（DB-003 §5.4）：
 * <ol>
 *   <li>用 KEK 解包 wrapped_dek → DEK（AES-256-GCM 解密，nonce = kekNonce 前 12 字节前缀）；
 *   <li>用 DEK + nonce 解密 ciphertext → 明文，AAD = tenantId|providerId|apiKeyId|purpose。</li>
 * </ol>
 *
 * <p>⚠️ 线格式（契约未冻结——本实现自行约定并登记为范围限制）：
 * <ul>
 *   <li>{@code wrapped_dek} = kekNonce(12) || dekCiphertext(32 + tag 16)；</li>
 *   <li>{@code nonce} = 加密 ciphertext 的 GCM nonce（12 字节）；</li>
 *   <li>AAD 字符串 = {@code tenantId|providerId|apiKeyId|purpose}（UTF-8）。</li>
 * </ul>
 * KEK 由配置注入（32 字节 Base64），不在数据库/代码中硬编码。
 */
public class AesGcmSecretDecryptor implements SecretDecryptor {

    private static final int GCM_NONCE_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int DEK_BYTES = 32;

    private final byte[] kek;

    public AesGcmSecretDecryptor(String kekBase64) {
        if (kekBase64 == null || kekBase64.isBlank()) {
            this.kek = null;
            return;
        }
        byte[] decoded = java.util.Base64.getDecoder().decode(kekBase64.trim());
        if (decoded.length != 32) {
            throw new IllegalArgumentException("KEK must be 32 bytes (AES-256).");
        }
        this.kek = decoded;
    }

    @Override
    public String decrypt(long tenantId, long providerId, long apiKeyId, String purpose,
                          byte[] ciphertext, byte[] nonce, byte[] wrappedDek, String kekVersion,
                          String encryptionAlgorithm) {
        if (kek == null) {
            throw new SecretDecryptException("KEK not configured");
        }
        if (!"AES-256-GCM".equals(encryptionAlgorithm)) {
            throw new SecretDecryptException("unsupported algorithm");
        }
        if (wrappedDek == null || wrappedDek.length <= GCM_NONCE_BYTES
                || nonce == null || nonce.length == 0
                || ciphertext == null || ciphertext.length == 0) {
            throw new SecretDecryptException("malformed ciphertext material");
        }
        try {
            byte[] kekNonce = new byte[GCM_NONCE_BYTES];
            System.arraycopy(wrappedDek, 0, kekNonce, 0, GCM_NONCE_BYTES);
            byte[] dekCipher = new byte[wrappedDek.length - GCM_NONCE_BYTES];
            System.arraycopy(wrappedDek, GCM_NONCE_BYTES, dekCipher, 0, dekCipher.length);

            Cipher unwrap = Cipher.getInstance("AES/GCM/NoPadding");
            unwrap.init(Cipher.DECRYPT_MODE, new SecretKeySpec(kek, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, kekNonce));
            byte[] dek = unwrap.doFinal(dekCipher);
            if (dek.length != DEK_BYTES) {
                throw new SecretDecryptException("unexpected DEK length");
            }

            Cipher decrypt = Cipher.getInstance("AES/GCM/NoPadding");
            decrypt.init(Cipher.DECRYPT_MODE, new SecretKeySpec(dek, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, nonce));
            decrypt.updateAAD(aad(tenantId, providerId, apiKeyId, purpose));
            byte[] plaintext = decrypt.doFinal(ciphertext);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (SecretDecryptException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new SecretDecryptException("secret decryption failed");
        }
    }

    /** AAD：tenantId|providerId|apiKeyId|purpose（DB-003 §5.4）。 */
    public static byte[] aad(long tenantId, long providerId, long apiKeyId, String purpose) {
        return (tenantId + "|" + providerId + "|" + apiKeyId + "|" + purpose)
                .getBytes(StandardCharsets.UTF_8);
    }

    /** 用当前 KEK 加密一个 API Key（生成 ciphertext/nonce/wrapped_dek，线格式与 decrypt 对应）。 */
    @Override
    public SecretDecryptor.Envelope encrypt(long tenantId, long providerId, long apiKeyId,
                                            String purpose, String apiKeyPlaintext) {
        if (kek == null) {
            throw new SecretDecryptException("KEK not configured");
        }
        try {
            byte[] dek = new byte[DEK_BYTES];
            new SecureRandom().nextBytes(dek);
            byte[] kekNonce = new byte[GCM_NONCE_BYTES];
            new SecureRandom().nextBytes(kekNonce);
            Cipher wrap = Cipher.getInstance("AES/GCM/NoPadding");
            wrap.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(kek, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, kekNonce));
            byte[] dekCipher = wrap.doFinal(dek);
            byte[] wrappedDek = new byte[GCM_NONCE_BYTES + dekCipher.length];
            System.arraycopy(kekNonce, 0, wrappedDek, 0, GCM_NONCE_BYTES);
            System.arraycopy(dekCipher, 0, wrappedDek, GCM_NONCE_BYTES, dekCipher.length);

            byte[] nonce = new byte[GCM_NONCE_BYTES];
            new SecureRandom().nextBytes(nonce);
            Cipher enc = Cipher.getInstance("AES/GCM/NoPadding");
            enc.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(dek, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, nonce));
            enc.updateAAD(aad(tenantId, providerId, apiKeyId, purpose));
            byte[] ciphertext = enc.doFinal(apiKeyPlaintext.getBytes(StandardCharsets.UTF_8));
            return new SecretDecryptor.Envelope(ciphertext, nonce, wrappedDek);
        } catch (SecretDecryptException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new SecretDecryptException("secret encryption failed");
        }
    }

    /** 测试/运维工具：用当前 KEK 加密一个 API Key（生成 ciphertext/nonce/wrapped_dek）。
     *  线格式与 {@link #decrypt} 对应；生产密钥由受控管理侧写入，本方法仅用于测试夹具。 */
    public static Envelope encryptForTest(String kekBase64, long tenantId, long providerId,
                                          long apiKeyId, String purpose, String apiKeyPlaintext) {
        try {
            byte[] kekBytes = java.util.Base64.getDecoder().decode(kekBase64.trim());
            byte[] dek = new byte[DEK_BYTES];
            new SecureRandom().nextBytes(dek);
            byte[] kekNonce = new byte[GCM_NONCE_BYTES];
            new SecureRandom().nextBytes(kekNonce);
            Cipher wrap = Cipher.getInstance("AES/GCM/NoPadding");
            wrap.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(kekBytes, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, kekNonce));
            byte[] dekCipher = wrap.doFinal(dek);
            byte[] wrappedDek = new byte[GCM_NONCE_BYTES + dekCipher.length];
            System.arraycopy(kekNonce, 0, wrappedDek, 0, GCM_NONCE_BYTES);
            System.arraycopy(dekCipher, 0, wrappedDek, GCM_NONCE_BYTES, dekCipher.length);

            byte[] nonce = new byte[GCM_NONCE_BYTES];
            new SecureRandom().nextBytes(nonce);
            Cipher enc = Cipher.getInstance("AES/GCM/NoPadding");
            enc.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(dek, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, nonce));
            enc.updateAAD(aad(tenantId, providerId, apiKeyId, purpose));
            byte[] ciphertext = enc.doFinal(apiKeyPlaintext.getBytes(StandardCharsets.UTF_8));
            return new Envelope(ciphertext, nonce, wrappedDek);
        } catch (Exception ex) {
            throw new IllegalStateException("test encryption failed", ex);
        }
    }

    /** 加密信封材料（测试工具用；与 {@link SecretDecryptor.Envelope} 等价）。 */
    public record Envelope(byte[] ciphertext, byte[] nonce, byte[] wrappedDek) {
    }
}