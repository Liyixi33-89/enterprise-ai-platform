package com.example.platform.model.application.secret;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.model.domain.secret.SecretDecryptor;
import com.example.platform.model.domain.secret.SecretLease;
import com.example.platform.model.domain.secret.SecretLeaseRepository;
import com.example.platform.model.domain.secret.SecretLeaseRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 短期秘密租约签发用例（internal-v1.yaml {@code POST /internal/v1/secret-leases}；
 * DB-003 §5.6；ARCH-013 §11.3）。
 *
 * <p>规则：
 * <ul>
 *   <li>purpose ∈ {provider-auth, provider-test, embedding, rerank, evaluation}；</li>
 *   <li>Delegation jti 必须有效（同租户、同 run、ACTIVE 且未过期；jti_hash = SHA-256(jti)）；</li>
 *   <li>Provider 必须 ACTIVE；Model Version 必须属于该 Provider；</li>
 *   <li>Provider 下必须有 ACTIVE 的 API Key（purpose 精确匹配优先，其次 GENERAL）；
 *       Key 被禁用/撤销 → 拒绝签发新租约（CONFIG-032）；</li>
 *   <li>解密 → 生成租约（最小范围：tenant/run/provider/modelVersion/purpose/delegationJti/expiry/jti）；</li>
 *   <li>TTL 默认 300s、上限 600s（短期；不得续期，到期必须重新申请）。</li>
 * </ul>
 *
 * <p>⚠️ secretValue 只在响应中出现一次；不得写日志/DB/事件。
 */
public class SecretLeaseService {

    private static final Set<String> PURPOSES =
            Set.of("provider-auth", "provider-test", "embedding", "rerank", "evaluation");
    /** 租约 purpose → ai_api_key.purpose 的映射（ai_api_key 枚举为 CHAT/EMBEDDING/RERANK/MULTIMODAL/GENERAL）。 */
    private static final java.util.Map<String, String> KEY_PURPOSE_BY_LEASE_PURPOSE = java.util.Map.of(
            "provider-auth", "CHAT",
            "provider-test", "CHAT",
            "embedding", "EMBEDDING",
            "rerank", "RERANK",
            "evaluation", "CHAT");
    public static final long DEFAULT_TTL_SECONDS = 300L;
    public static final long MAX_TTL_SECONDS = 600L;

    private final SecretLeaseRepository repository;
    private final SecretDecryptor decryptor;
    private final Clock clock;

    public SecretLeaseService(SecretLeaseRepository repository, SecretDecryptor decryptor, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.decryptor = Objects.requireNonNull(decryptor, "decryptor");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public SecretLease issue(long tenantId, SecretLeaseRequest request) {
        if (request.purpose() == null || !PURPOSES.contains(request.purpose())) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "purpose is not supported.");
        }
        if (request.delegationJti() == null || request.delegationJti().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "delegationJti is required.");
        }
        if (!repository.isDelegationValid(tenantId, request.runId(),
                sha256(request.delegationJti()))) {
            throw new PlatformException(ErrorCode.DELEGATION_INVALID, 403, "Delegation invalid.");
        }

        SecretLeaseRepository.ProviderView provider = repository
                .findActiveProvider(tenantId, request.providerId())
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Provider not found."));
        if (!"ACTIVE".equals(provider.status())) {
            throw new PlatformException(ErrorCode.ACCESS_DENIED, 403, "Provider is not active.");
        }
        SecretLeaseRepository.ModelVersionView modelVersion = repository
                .findModelVersion(tenantId, request.modelVersionId())
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Model version not found."));
        if (modelVersion.providerId() != request.providerId()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Model version does not belong to provider.");
        }

        String keyPurpose = KEY_PURPOSE_BY_LEASE_PURPOSE.get(request.purpose());
        SecretLeaseRepository.ApiKeyView apiKey = repository
                .findActiveApiKey(tenantId, request.providerId(), keyPurpose)
                .orElseThrow(() -> new PlatformException(ErrorCode.ACCESS_DENIED, 403,
                        "No active API key available."));

        String secretValue;
        try {
            secretValue = decryptor.decrypt(tenantId, request.providerId(), apiKey.id(),
                    apiKey.purpose(), apiKey.ciphertext(), apiKey.nonce(), apiKey.wrappedDek(),
                    apiKey.kekVersion(), apiKey.encryptionAlgorithm());
        } catch (SecretDecryptor.SecretDecryptException ex) {
            throw new PlatformException(ErrorCode.ACCESS_DENIED, 403,
                    "Secret material is unavailable.");
        }

        long ttl = request.requestedTtlSeconds() == null || request.requestedTtlSeconds() <= 0
                ? DEFAULT_TTL_SECONDS : request.requestedTtlSeconds();
        if (ttl > MAX_TTL_SECONDS) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "requestedTtlSeconds exceeds maximum.");
        }
        long issuedAt = clock.instant().getEpochSecond();
        long expiresAt = issuedAt + ttl;
        String jti = "lease-" + UUID.randomUUID();
        return new SecretLease(
                String.valueOf(UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE),
                String.valueOf(tenantId),
                String.valueOf(request.runId()),
                String.valueOf(request.providerId()),
                String.valueOf(apiKey.id()),
                String.valueOf(request.modelVersionId()),
                "python-ai-engine",
                request.purpose(),
                request.delegationJti(),
                issuedAt,
                expiresAt,
                jti,
                true,
                null,
                secretValue,
                provider.baseUrl(),
                provider.apiProtocol());
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}