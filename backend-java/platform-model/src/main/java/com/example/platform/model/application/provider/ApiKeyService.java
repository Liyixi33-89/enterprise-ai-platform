package com.example.platform.model.application.provider;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.model.domain.provider.ApiKeyRepository;
import com.example.platform.model.domain.provider.ApiKeyRepository.ApiKeyRecord;
import com.example.platform.model.domain.provider.ProviderRepository;
import com.example.platform.model.domain.secret.SecretDecryptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Provider API Key 受控管理（API契约 §2「Key 另受控提交/轮换，返回 maskedKey/hasKey」；M3.1）。
 *
 * <p>规则：
 * <ul>
 *   <li>提交明文 → 立即 AES-256-GCM 信封加密（KEK 来自配置）；明文不落库、不回显；</li>
 *   <li>响应只返回 maskedValue / fingerprint / hasKey；</li>
 *   <li>同 Provider 同 purpose 可有多个 Key；Secret Lease 优先精确 purpose 再 GENERAL；</li>
 *   <li>停用/轮换由管理员操作（provider:manage_secret，CRITICAL 权限）；</li>
 *   <li>KEK 未配置 → 拒绝写入（fail-closed，绝不明文存储）。</li>
 * </ul>
 */
public class ApiKeyService {

    public static final Set<String> PURPOSES = Set.of(
            "CHAT", "EMBEDDING", "RERANK", "MULTIMODAL", "GENERAL");
    public static final Set<String> STATUSES = Set.of(
            "ACTIVE", "ROTATING", "DISABLED", "EXPIRED", "REVOKED", "DESTROYED");

    private final ApiKeyRepository apiKeyRepository;
    private final ProviderRepository providerRepository;
    private final SecretDecryptor encryptor;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public ApiKeyService(ApiKeyRepository apiKeyRepository, ProviderRepository providerRepository,
                         SecretDecryptor encryptor, IdGenerator idGenerator, Clock clock) {
        this.apiKeyRepository = Objects.requireNonNull(apiKeyRepository, "apiKeyRepository");
        this.providerRepository = Objects.requireNonNull(providerRepository, "providerRepository");
        this.encryptor = Objects.requireNonNull(encryptor, "encryptor");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** 提交 API Key（受控；返回掩码，不返回明文）。 */
    public ApiKeyRecord create(long tenantId, long providerId, String keyName, String purpose,
                               String apiKeyPlaintext, Instant expiresAt) {
        providerRepository.findProvider(tenantId, providerId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Provider not found."));
        if (keyName == null || keyName.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "keyName is required.");
        }
        if (purpose == null || !PURPOSES.contains(purpose)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "purpose is not supported.");
        }
        if (apiKeyPlaintext == null || apiKeyPlaintext.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "apiKey is required.");
        }
        if (apiKeyPlaintext.length() > 4096) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "apiKey is too long.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        SecretDecryptor.Envelope envelope;
        try {
            envelope = encryptor.encrypt(tenantId, providerId, id, purpose, apiKeyPlaintext);
        } catch (RuntimeException ex) {
            throw new PlatformException(ErrorCode.ACCESS_DENIED, 403,
                    "Secret storage is unavailable (KEK not configured).");
        }
        ApiKeyRecord record = new ApiKeyRecord(
                id, tenantId, providerId, keyName.trim(), purpose,
                envelope.ciphertext(), envelope.nonce(), envelope.wrappedDek(),
                "kek-v1", "AES-256-GCM", fingerprint(apiKeyPlaintext),
                mask(apiKeyPlaintext), "ACTIVE", expiresAt, now, 0L);
        apiKeyRepository.insert(record);
        return apiKeyRepository.findById(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "API key was not persisted."));
    }

    public List<ApiKeyRecord> list(long tenantId, long providerId) {
        providerRepository.findProvider(tenantId, providerId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Provider not found."));
        return apiKeyRepository.listByProvider(tenantId, providerId);
    }

    /** 停用/吊销（DISABLED / REVOKED）；停用后 Secret Lease 不再签发该 Key。 */
    public ApiKeyRecord changeStatus(long tenantId, long apiKeyId, long expectedRowVersion,
                                     String targetStatus) {
        ApiKeyRecord current = apiKeyRepository.findById(tenantId, apiKeyId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "API key not found."));
        if (targetStatus == null || !STATUSES.contains(targetStatus)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "status is not supported.");
        }
        if (current.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "API key version does not match.");
        }
        int updated = apiKeyRepository.updateStatus(tenantId, apiKeyId, targetStatus,
                expectedRowVersion);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "API key version does not match.");
        }
        return apiKeyRepository.findById(tenantId, apiKeyId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "API key not found."));
    }

    /** 掩码：仅保留首 3 位与末 4 位（长度不足则全部遮蔽）。 */
    static String mask(String plaintext) {
        if (plaintext.length() <= 8) {
            return "****";
        }
        return plaintext.substring(0, 3) + "****" + plaintext.substring(plaintext.length() - 4);
    }

    static String fingerprint(String plaintext) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(plaintext.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /** 权限辅助：仅用于 Controller 的权限码判断文档化。 */
    public static boolean canManageSecrets(AuthenticatedActor actor) {
        return actor.hasRole("PLATFORM_ADMIN");
    }
}