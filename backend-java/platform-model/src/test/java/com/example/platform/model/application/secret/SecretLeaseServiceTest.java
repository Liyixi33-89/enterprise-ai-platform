package com.example.platform.model.application.secret;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.model.domain.secret.SecretDecryptor;
import com.example.platform.model.domain.secret.SecretLease;
import com.example.platform.model.domain.secret.SecretLeaseRepository;
import com.example.platform.model.domain.secret.SecretLeaseRequest;
import com.example.platform.model.infrastructure.secret.AesGcmSecretDecryptor;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SecretLeaseService 单元测试（DB-003 §5.6；internal-v1.yaml /secret-leases）。
 */
class SecretLeaseServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final long TENANT = 100001L;
    private static final long RUN = 100004L;
    private static final long PROVIDER = 20001L;
    private static final long MODEL_VERSION = 82001L;
    private static final long API_KEY = 81001L;
    private static final String JTI = "jti-valid-001";
    private static final String KEK = Base64.getEncoder()
            .encodeToString(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16,
                    17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32});

    private static final class FakeRepo implements SecretLeaseRepository {
        boolean delegationValid = true;
        String providerStatus = "ACTIVE";
        long modelProviderId = PROVIDER;
        boolean hasKey = true;
        ApiKeyView key;

        @Override
        public Optional<ProviderView> findActiveProvider(long tenantId, long providerId) {
            return Optional.of(new ProviderView(providerId, "openai", providerStatus));
        }

        @Override
        public Optional<ModelVersionView> findModelVersion(long tenantId, long modelVersionId) {
            return Optional.of(new ModelVersionView(modelVersionId, 30001L, modelProviderId, "PUBLISHED"));
        }

        @Override
        public Optional<ApiKeyView> findActiveApiKey(long tenantId, long providerId, String keyPurpose) {
            return hasKey ? Optional.ofNullable(key) : Optional.empty();
        }

        @Override
        public boolean isDelegationValid(long tenantId, long runId, byte[] jtiHash) {
            return delegationValid;
        }
    }

    private static FakeRepo repoWithEncryptedKey() {
        FakeRepo repo = new FakeRepo();
        AesGcmSecretDecryptor.Envelope envelope = AesGcmSecretDecryptor.encryptForTest(
                KEK, TENANT, PROVIDER, API_KEY, "CHAT", "sk-test-secret-value");
        repo.key = new SecretLeaseRepository.ApiKeyView(API_KEY, "ACTIVE", "CHAT",
                envelope.ciphertext(), envelope.nonce(), envelope.wrappedDek(), "kek-v1", "AES-256-GCM");
        return repo;
    }

    private static SecretLeaseService service(FakeRepo repo) {
        return new SecretLeaseService(repo, new AesGcmSecretDecryptor(KEK), CLOCK);
    }

    private static SecretLeaseRequest request() {
        return new SecretLeaseRequest(TENANT, RUN, PROVIDER, MODEL_VERSION, "provider-auth", JTI,
                "req-1", 300L);
    }

    @Test
    void 合法申请签发短期租约并解密出最小范围秘密() {
        FakeRepo repo = repoWithEncryptedKey();
        SecretLease lease = service(repo).issue(TENANT, request());

        assertEquals("sk-test-secret-value", lease.secretValue(), "应解密出 API Key 明文");
        assertEquals("python-ai-engine", lease.audience());
        assertEquals("provider-auth", lease.purpose());
        assertEquals(JTI, lease.delegationJti());
        assertEquals(String.valueOf(API_KEY), lease.apiKeyId());
        assertTrue(lease.expiresAt() > lease.issuedAt());
        assertEquals(300L, lease.expiresAt() - lease.issuedAt());
        assertNotNull(lease.jti());
        assertNotNull(lease.leaseId());
    }

    @Test
    void 无效Delegation被拒为403() {
        FakeRepo repo = repoWithEncryptedKey();
        repo.delegationValid = false;
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).issue(TENANT, request()));
        assertEquals(ErrorCode.DELEGATION_INVALID, ex.code());
    }

    @Test
    void Provider非ACTIVE被拒为403() {
        FakeRepo repo = repoWithEncryptedKey();
        repo.providerStatus = "DISABLED";
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).issue(TENANT, request()));
        assertEquals(ErrorCode.ACCESS_DENIED, ex.code());
    }

    @Test
    void 无ACTIVE密钥被拒为403() {
        FakeRepo repo = repoWithEncryptedKey();
        repo.hasKey = false;
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).issue(TENANT, request()));
        assertEquals(ErrorCode.ACCESS_DENIED, ex.code());
    }

    @Test
    void 模型版本不属于该Provider被拒为400() {
        FakeRepo repo = repoWithEncryptedKey();
        repo.modelProviderId = 99999L;
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).issue(TENANT, request()));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void 解密失败AAD不匹配被拒为403() {
        FakeRepo repo = new FakeRepo();
        // 用不同 tenant 加密 → AAD 不一致
        AesGcmSecretDecryptor.Envelope envelope = AesGcmSecretDecryptor.encryptForTest(
                KEK, 999L, PROVIDER, API_KEY, "CHAT", "sk-other");
        repo.key = new SecretLeaseRepository.ApiKeyView(API_KEY, "ACTIVE", "CHAT",
                envelope.ciphertext(), envelope.nonce(), envelope.wrappedDek(), "kek-v1", "AES-256-GCM");
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).issue(TENANT, request()));
        assertEquals(ErrorCode.ACCESS_DENIED, ex.code());
    }

    @Test
    void purpose非法返回400() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repoWithEncryptedKey()).issue(TENANT,
                        new SecretLeaseRequest(TENANT, RUN, PROVIDER, MODEL_VERSION, "unknown",
                                JTI, "req-1", 300L)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void TTL超上限返回400() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repoWithEncryptedKey()).issue(TENANT,
                        new SecretLeaseRequest(TENANT, RUN, PROVIDER, MODEL_VERSION,
                                "provider-auth", JTI, "req-1", 99999L)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void 未配置KEK拒绝解密() {
        AesGcmSecretDecryptor noKek = new AesGcmSecretDecryptor("");
        FakeRepo repo = repoWithEncryptedKey();
        PlatformException ex = assertThrows(PlatformException.class,
                () -> new SecretLeaseService(repo, noKek, CLOCK).issue(TENANT, request()));
        assertEquals(ErrorCode.ACCESS_DENIED, ex.code());
    }
}