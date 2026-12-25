package com.example.platform.model.application.provider;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.model.domain.provider.ApiKeyRepository;
import com.example.platform.model.domain.provider.ProviderConfig;
import com.example.platform.model.domain.provider.ProviderRepository;
import com.example.platform.model.domain.secret.SecretDecryptor;
import com.example.platform.model.infrastructure.secret.AesGcmSecretDecryptor;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ApiKeyService 单测（信封加密 + 掩码 + 停用；API契约 §2；M3.1）。
 */
class ApiKeyServiceTest {

    private static final long TENANT = 100001L;
    private static final long PROVIDER = 80001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-25T02:00:00Z"), ZoneOffset.UTC);
    private static final String KEK = Base64.getEncoder()
            .encodeToString(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16,
                    17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32});

    private static final class FakeKeyRepo implements ApiKeyRepository {
        final Map<Long, ApiKeyRecord> rows = new LinkedHashMap<>();
        final List<String> statusHistory = new ArrayList<>();

        @Override public long insert(ApiKeyRecord key) { rows.put(key.id(), key); return key.id(); }

        @Override public Optional<ApiKeyRecord> findById(long tenantId, long apiKeyId) {
            return Optional.ofNullable(rows.get(apiKeyId));
        }

        @Override public List<ApiKeyRecord> listByProvider(long tenantId, long providerId) {
            return rows.values().stream().filter(k -> k.providerId() == providerId).toList();
        }

        @Override public Optional<ApiKeyRecord> findActive(long tenantId, long providerId,
                                                          String purpose) {
            return rows.values().stream()
                    .filter(k -> k.providerId() == providerId && "ACTIVE".equals(k.status()))
                    .findFirst();
        }

        @Override public int updateStatus(long tenantId, long apiKeyId, String status,
                                          long expectedRowVersion) {
            ApiKeyRecord cur = rows.get(apiKeyId);
            if (cur == null || cur.rowVersion() != expectedRowVersion) return 0;
            statusHistory.add(status);
            rows.put(apiKeyId, new ApiKeyRecord(cur.id(), cur.tenantId(), cur.providerId(),
                    cur.keyName(), cur.purpose(), cur.ciphertext(), cur.nonce(), cur.wrappedDek(),
                    cur.kekVersion(), cur.encryptionAlgorithm(), cur.fingerprint(),
                    cur.maskedValue(), status, cur.expiresAt(), cur.createdAt(),
                    cur.rowVersion() + 1));
            return 1;
        }
    }

    private static final class FakeProviderRepo implements ProviderRepository {
        ProviderConfig provider;

        @Override public long insertProvider(ProviderConfig p) { provider = p; return p.id(); }
        @Override public Optional<ProviderConfig> findProvider(long tenantId, long providerId) {
            return provider != null && provider.id() == providerId
                    ? Optional.of(provider) : Optional.empty();
        }
        @Override public Optional<ProviderConfig> findProviderByCode(long tenantId, String code) {
            return Optional.empty();
        }
        @Override public List<ProviderConfig> listProviders(long t, int limit, int offset) {
            return List.of();
        }
        @Override public long countProviders(long tenantId) { return provider == null ? 0 : 1; }
        @Override public int updateProvider(long t, long p, String n, String b, String d,
                                            String c, String e, String tm, long rv) { return 0; }
        @Override public int updateProviderStatus(long t, long p, String s, long rv) { return 0; }
        @Override public long insertModel(com.example.platform.model.domain.provider.ModelConfig m) {
            return 0;
        }
        @Override public Optional<com.example.platform.model.domain.provider.ModelConfig> findModel(
                long t, long id) { return Optional.empty(); }
        @Override public Optional<com.example.platform.model.domain.provider.ModelConfig>
                findModelByCode(long t, long p, String c) { return Optional.empty(); }
        @Override public List<com.example.platform.model.domain.provider.ModelConfig> listModels(
                long t, Long p, int limit, int offset) { return List.of(); }
        @Override public long countModels(long t, Long p) { return 0; }
        @Override public int updateModelPublishedVersion(long t, long m, long v, String s, long rv) {
            return 0;
        }
        @Override public long insertModelVersion(
                com.example.platform.model.domain.provider.ModelVersion v) { return 0; }
        @Override public Optional<com.example.platform.model.domain.provider.ModelVersion>
                findModelVersion(long t, long id) { return Optional.empty(); }
        @Override public List<com.example.platform.model.domain.provider.ModelVersion>
                listModelVersions(long t, long m) { return List.of(); }
        @Override public Optional<com.example.platform.model.domain.provider.ModelVersion>
                findLatestModelVersion(long t, long m) { return Optional.empty(); }
        @Override public int publishModelVersion(long t, long v, Instant at, long rv) { return 0; }
        @Override public int revokeModelVersion(long t, long v, long rv) { return 0; }
    }

    private static ProviderConfig provider() {
        Instant now = Instant.parse("2026-12-25T01:00:00Z");
        return new ProviderConfig(PROVIDER, TENANT, "openai", "OpenAI", "OPENAI_COMPATIBLE",
                "https://api.openai.com/v1", "OPENAI", "API_KEY", "{}", "{}", "{}", "ACTIVE",
                null, now, now, 0L);
    }

    private static ApiKeyService service(FakeKeyRepo repo, FakeProviderRepo providers,
                                         SecretDecryptor decryptor) {
        AtomicLong seq = new AtomicLong(81000L);
        IdGenerator ids = seq::incrementAndGet;
        return new ApiKeyService(repo, providers, decryptor, ids, CLOCK);
    }

    @Test
    void 提交明文后只存密文并返回掩码() {
        FakeKeyRepo repo = new FakeKeyRepo();
        FakeProviderRepo providers = new FakeProviderRepo();
        providers.provider = provider();
        AesGcmSecretDecryptor decryptor = new AesGcmSecretDecryptor(KEK);
        ApiKeyService service = service(repo, providers, decryptor);

        ApiKeyRepository.ApiKeyRecord record = service.create(TENANT, PROVIDER, "主 Key", "CHAT",
                "sk-live-abcdef1234567890", null);
        assertTrue(record.ciphertext().length > 0);
        assertTrue(record.maskedValue().startsWith("sk-"));
        assertTrue(record.maskedValue().contains("****"));
        assertFalse(record.maskedValue().contains("abcdef1234567890"));
        assertEquals(64, record.fingerprint().length());
        assertEquals("ACTIVE", record.status());
        // 密文可用同一 KEK + AAD 解密回原文
        String decrypted = decryptor.decrypt(TENANT, PROVIDER, record.id(), "CHAT",
                record.ciphertext(), record.nonce(), record.wrappedDek(), record.kekVersion(),
                record.encryptionAlgorithm());
        assertEquals("sk-live-abcdef1234567890", decrypted);
        // 不同 purpose 的 AAD 无法解出
        assertThrows(SecretDecryptor.SecretDecryptException.class,
                () -> decryptor.decrypt(TENANT, PROVIDER, record.id(), "EMBEDDING",
                        record.ciphertext(), record.nonce(), record.wrappedDek(),
                        record.kekVersion(), record.encryptionAlgorithm()));
    }

    @Test
    void KEK未配置时拒绝写入() {
        FakeKeyRepo repo = new FakeKeyRepo();
        FakeProviderRepo providers = new FakeProviderRepo();
        providers.provider = provider();
        ApiKeyService service = service(repo, providers, new AesGcmSecretDecryptor(""));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.create(TENANT, PROVIDER, "k", "CHAT", "sk-live-xyz", null));
        assertEquals(ErrorCode.ACCESS_DENIED, ex.code());
        assertTrue(repo.rows.isEmpty());
    }

    @Test
    void 吊销后状态变更且版本检查生效() {
        FakeKeyRepo repo = new FakeKeyRepo();
        FakeProviderRepo providers = new FakeProviderRepo();
        providers.provider = provider();
        ApiKeyService service = service(repo, providers, new AesGcmSecretDecryptor(KEK));
        var record = service.create(TENANT, PROVIDER, "k", "CHAT", "sk-live-abcdef123456", null);
        var revoked = service.changeStatus(TENANT, record.id(), 0L, "REVOKED");
        assertEquals("REVOKED", revoked.status());

        PlatformException stale = assertThrows(PlatformException.class,
                () -> service.changeStatus(TENANT, record.id(), 0L, "DISABLED"));
        assertEquals(ErrorCode.COMMON_VERSION_MISMATCH, stale.code());
    }

    @Test
    void 不支持的purpose与长密钥被拒() {
        FakeKeyRepo repo = new FakeKeyRepo();
        FakeProviderRepo providers = new FakeProviderRepo();
        providers.provider = provider();
        ApiKeyService service = service(repo, providers, new AesGcmSecretDecryptor(KEK));
        assertThrows(PlatformException.class,
                () -> service.create(TENANT, PROVIDER, "k", "UNKNOWN", "sk-xxx", null));
        assertThrows(PlatformException.class,
                () -> service.create(TENANT, PROVIDER, "k", "CHAT", "x".repeat(5000), null));
    }

    @Test
    void 掩码保留首三末四() {
        assertEquals("sk-****7890", ApiKeyService.mask("sk-abcdef1234567890"));
        assertEquals("****", ApiKeyService.mask("short"));
        assertNotEquals(ApiKeyService.mask("sk-abcdef1234567890"),
                ApiKeyService.fingerprint("sk-abcdef1234567890").substring(0, 7));
    }
}