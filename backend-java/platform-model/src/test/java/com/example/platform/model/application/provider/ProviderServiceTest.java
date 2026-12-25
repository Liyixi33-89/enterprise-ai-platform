package com.example.platform.model.application.provider;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.model.domain.provider.ModelConfig;
import com.example.platform.model.domain.provider.ModelVersion;
import com.example.platform.model.domain.provider.ProviderConfig;
import com.example.platform.model.domain.provider.ProviderRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ProviderService / ModelService 单测（CONTRACT-013 §17.1；M3.1）。
 */
class ProviderServiceTest {

    private static final long TENANT = 100001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-25T02:00:00Z"), ZoneOffset.UTC);

    private static final class FakeRepo implements ProviderRepository {
        final Map<Long, ProviderConfig> providers = new LinkedHashMap<>();
        final Map<Long, ModelConfig> models = new LinkedHashMap<>();
        final Map<Long, ModelVersion> versions = new LinkedHashMap<>();
        long counter = 1L;

        @Override public long insertProvider(ProviderConfig p) { providers.put(p.id(), p); return p.id(); }

        @Override public Optional<ProviderConfig> findProvider(long tenantId, long providerId) {
            ProviderConfig p = providers.get(providerId);
            return p != null && p.tenantId() == tenantId ? Optional.of(p) : Optional.empty();
        }

        @Override public Optional<ProviderConfig> findProviderByCode(long tenantId, String code) {
            return providers.values().stream()
                    .filter(p -> p.tenantId() == tenantId && p.code().equals(code)).findFirst();
        }

        @Override public List<ProviderConfig> listProviders(long tenantId, int limit, int offset) {
            return providers.values().stream().filter(p -> p.tenantId() == tenantId).toList();
        }

        @Override public long countProviders(long tenantId) {
            return providers.values().stream().filter(p -> p.tenantId() == tenantId).count();
        }

        @Override public int updateProvider(long tenantId, long providerId, String name, String baseUrl,
                                          String description, String connectionConfigJson,
                                          String egressPolicyJson, String timeoutConfigJson,
                                          long expectedRowVersion) {
            ProviderConfig cur = providers.get(providerId);
            if (cur == null || cur.rowVersion() != expectedRowVersion) return 0;
            providers.put(providerId, new ProviderConfig(cur.id(), cur.tenantId(), cur.code(), name,
                    cur.providerType(), baseUrl, cur.apiProtocol(), cur.authType(),
                    connectionConfigJson, egressPolicyJson, timeoutConfigJson, cur.status(),
                    description, cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }

        @Override public int updateProviderStatus(long tenantId, long providerId, String status,
                                                 long expectedRowVersion) {
            ProviderConfig cur = providers.get(providerId);
            if (cur == null || cur.rowVersion() != expectedRowVersion) return 0;
            providers.put(providerId, new ProviderConfig(cur.id(), cur.tenantId(), cur.code(),
                    cur.name(), cur.providerType(), cur.baseUrl(), cur.apiProtocol(), cur.authType(),
                    cur.connectionConfigJson(), cur.egressPolicyJson(), cur.timeoutConfigJson(),
                    status, cur.description(), cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }

        @Override public long insertModel(ModelConfig m) { models.put(m.id(), m); return m.id(); }

        @Override public Optional<ModelConfig> findModel(long tenantId, long modelId) {
            ModelConfig m = models.get(modelId);
            return m != null && m.tenantId() == tenantId ? Optional.of(m) : Optional.empty();
        }

        @Override public Optional<ModelConfig> findModelByCode(long tenantId, long providerId,
                                                             String code) {
            return models.values().stream().filter(m -> m.tenantId() == tenantId
                    && m.providerId() == providerId && m.code().equals(code)).findFirst();
        }

        @Override public List<ModelConfig> listModels(long tenantId, Long providerId, int limit,
                                                     int offset) {
            return models.values().stream().filter(m -> m.tenantId() == tenantId
                    && (providerId == null || m.providerId() == providerId)).toList();
        }

        @Override public long countModels(long tenantId, Long providerId) {
            return listModels(tenantId, providerId, 100, 0).size();
        }

        @Override public int updateModelPublishedVersion(long tenantId, long modelId, long versionId,
                                                         String status, long expectedRowVersion) {
            ModelConfig cur = models.get(modelId);
            if (cur == null || cur.rowVersion() != expectedRowVersion) return 0;
            models.put(modelId, new ModelConfig(cur.id(), cur.tenantId(), cur.providerId(),
                    cur.code(), cur.name(), cur.modelCode(), cur.modelFamily(), cur.modelType(),
                    versionId, status, cur.description(), cur.createdAt(), cur.updatedAt(),
                    cur.rowVersion() + 1));
            return 1;
        }

        @Override public long insertModelVersion(ModelVersion v) { versions.put(v.id(), v); return v.id(); }

        @Override public Optional<ModelVersion> findModelVersion(long tenantId, long versionId) {
            return Optional.ofNullable(versions.get(versionId));
        }

        @Override public List<ModelVersion> listModelVersions(long tenantId, long modelId) {
            return versions.values().stream().filter(v -> v.modelId() == modelId).toList();
        }

        @Override public Optional<ModelVersion> findLatestModelVersion(long tenantId, long modelId) {
            return versions.values().stream().filter(v -> v.modelId() == modelId)
                    .max(java.util.Comparator.comparingInt(ModelVersion::version));
        }

        @Override public int publishModelVersion(long tenantId, long versionId, Instant publishedAt,
                                                 long expectedRowVersion) {
            ModelVersion cur = versions.get(versionId);
            if (cur == null || cur.rowVersion() != expectedRowVersion
                    || !(cur.status().equals("DRAFT") || cur.status().equals("VALIDATED"))) {
                return 0;
            }
            versions.put(versionId, new ModelVersion(cur.id(), cur.tenantId(), cur.modelId(),
                    cur.version(), cur.versionLabel(), cur.capabilitiesJson(), cur.profileJson(),
                    cur.priceVersion(), cur.pricingSnapshotJson(), cur.schemaVersion(),
                    cur.definitionHash(), "PUBLISHED", publishedAt, cur.createdAt(),
                    cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }

        @Override public int revokeModelVersion(long tenantId, long versionId,
                                                long expectedRowVersion) {
            ModelVersion cur = versions.get(versionId);
            if (cur == null || cur.rowVersion() != expectedRowVersion
                    || !cur.status().equals("PUBLISHED")) {
                return 0;
            }
            versions.put(versionId, new ModelVersion(cur.id(), cur.tenantId(), cur.modelId(),
                    cur.version(), cur.versionLabel(), cur.capabilitiesJson(), cur.profileJson(),
                    cur.priceVersion(), cur.pricingSnapshotJson(), cur.schemaVersion(),
                    cur.definitionHash(), "REVOKED", cur.publishedAt(), cur.createdAt(),
                    cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
    }

    private static IdGenerator ids() {
        AtomicLong seq = new AtomicLong(1000L);
        return seq::incrementAndGet;
    }

    @Test
    void 创建Provider默认DRAFT且校验出口() {
        FakeRepo repo = new FakeRepo();
        ProviderService service = new ProviderService(repo, ids(), CLOCK);
        ProviderConfig created = service.create(TENANT, new ProviderService.CreateProviderCommand(
                "openai", "OpenAI", "OPENAI_COMPATIBLE", "https://api.openai.com/v1", "OPENAI",
                "API_KEY", null, null, null, "主供应商"));
        assertEquals("DRAFT", created.status());
        assertEquals("https://api.openai.com/v1", created.baseUrl());
        assertEquals(0L, created.rowVersion());

        PlatformException badUrl = assertThrows(PlatformException.class, () -> service.create(TENANT,
                new ProviderService.CreateProviderCommand("x", "X", "OPENAI_COMPATIBLE",
                        "http://127.0.0.1:8080/v1", "OPENAI", "API_KEY", null, null, null, null)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, badUrl.code());
    }

    @Test
    void Provider编码重复与未知类型被拒() {
        FakeRepo repo = new FakeRepo();
        ProviderService service = new ProviderService(repo, ids(), CLOCK);
        service.create(TENANT, new ProviderService.CreateProviderCommand("openai", "OpenAI",
                "OPENAI_COMPATIBLE", "https://api.openai.com/v1", "OPENAI", "API_KEY",
                null, null, null, null));
        PlatformException dup = assertThrows(PlatformException.class, () -> service.create(TENANT,
                new ProviderService.CreateProviderCommand("openai", "OpenAI2", "OPENAI_COMPATIBLE",
                        "https://api.openai.com/v1", "OPENAI", "API_KEY", null, null, null, null)));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, dup.code());

        PlatformException type = assertThrows(PlatformException.class, () -> service.create(TENANT,
                new ProviderService.CreateProviderCommand("x", "X", "UNKNOWN_TYPE",
                        "https://api.openai.com/v1", "OPENAI", "API_KEY", null, null, null, null)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, type.code());
    }

    @Test
    void Provider状态机与版本冲突() {
        FakeRepo repo = new FakeRepo();
        ProviderService service = new ProviderService(repo, ids(), CLOCK);
        ProviderConfig created = service.create(TENANT, new ProviderService.CreateProviderCommand(
                "openai", "OpenAI", "OPENAI_COMPATIBLE", "https://api.openai.com/v1", "OPENAI",
                "API_KEY", null, null, null, null));
        ProviderConfig active = service.changeStatus(TENANT, created.id(), 0L, "ACTIVE");
        assertEquals("ACTIVE", active.status());
        assertTrue(active.rowVersion() > created.rowVersion());

        PlatformException stale = assertThrows(PlatformException.class,
                () -> service.changeStatus(TENANT, created.id(), 0L, "DISABLED"));
        assertEquals(ErrorCode.COMMON_VERSION_MISMATCH, stale.code());
    }

    @Test
    void 创建模型需要同租户Provider() {
        FakeRepo repo = new FakeRepo();
        ProviderService providerService = new ProviderService(repo, ids(), CLOCK);
        ModelService modelService = new ModelService(repo, ids(), CLOCK);
        ProviderConfig provider = providerService.create(TENANT,
                new ProviderService.CreateProviderCommand("openai", "OpenAI", "OPENAI_COMPATIBLE",
                        "https://api.openai.com/v1", "OPENAI", "API_KEY", null, null, null, null));

        ModelConfig model = modelService.createModel(TENANT, new ModelService.CreateModelCommand(
                provider.id(), "gpt-4o", "GPT-4o", "gpt-4o", "gpt", "CHAT", "旗舰"));
        assertEquals("DRAFT", model.status());
        assertEquals(provider.id(), model.providerId());

        PlatformException otherTenant = assertThrows(PlatformException.class,
                () -> modelService.createModel(TENANT + 1, new ModelService.CreateModelCommand(
                        provider.id(), "gpt-4o", "GPT-4o", "gpt-4o", "gpt", "CHAT", null)));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, otherTenant.code());
    }

    @Test
    void 模型版本创建为DRAFT发布后Model置ACTIVE() {
        FakeRepo repo = new FakeRepo();
        ProviderService providerService = new ProviderService(repo, ids(), CLOCK);
        ModelService modelService = new ModelService(repo, ids(), CLOCK);
        ProviderConfig provider = providerService.create(TENANT,
                new ProviderService.CreateProviderCommand("openai", "OpenAI", "OPENAI_COMPATIBLE",
                        "https://api.openai.com/v1", "OPENAI", "API_KEY", null, null, null, null));
        ModelConfig model = modelService.createModel(TENANT, new ModelService.CreateModelCommand(
                provider.id(), "gpt-4o", "GPT-4o", "gpt-4o", "gpt", "CHAT", null));

        ModelVersion v1 = modelService.createVersion(TENANT, model.id(),
                new ModelService.CreateVersionCommand("v1",
                        "{\"supportsTools\":true,\"maxContextTokens\":128000}", "{}",
                        "price-v1", "{}"));
        assertEquals(1, v1.version());
        assertEquals("DRAFT", v1.status());
        assertEquals(64, v1.definitionHash().length());

        ModelVersion published = modelService.publish(TENANT, model.id(), v1.id(), 0L);
        assertEquals("PUBLISHED", published.status());
        ModelConfig after = modelService.getModel(TENANT, model.id());
        assertEquals("ACTIVE", after.status());
        assertEquals(v1.id(), after.publishedVersionId());

        ModelVersion v2 = modelService.createVersion(TENANT, model.id(),
                new ModelService.CreateVersionCommand("v2", "{\"supportsTools\":false}", "{}",
                        null, null));
        assertEquals(2, v2.version());
        assertEquals("DRAFT", v2.status());
    }

    @Test
    void 发布冲突与不可发布状态被拒() {
        FakeRepo repo = new FakeRepo();
        ProviderService providerService = new ProviderService(repo, ids(), CLOCK);
        ModelService modelService = new ModelService(repo, ids(), CLOCK);
        ProviderConfig provider = providerService.create(TENANT,
                new ProviderService.CreateProviderCommand("openai", "OpenAI", "OPENAI_COMPATIBLE",
                        "https://api.openai.com/v1", "OPENAI", "API_KEY", null, null, null, null));
        ModelConfig model = modelService.createModel(TENANT, new ModelService.CreateModelCommand(
                provider.id(), "gpt-4o", "GPT-4o", "gpt-4o", "gpt", "CHAT", null));
        ModelVersion v1 = modelService.createVersion(TENANT, model.id(),
                new ModelService.CreateVersionCommand("v1", "{\"supportsTools\":true}", "{}",
                        null, null));
        modelService.publish(TENANT, model.id(), v1.id(), 0L);

        PlatformException again = assertThrows(PlatformException.class,
                () -> modelService.publish(TENANT, model.id(), v1.id(), 1L));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, again.code());

        ModelVersion v2 = modelService.createVersion(TENANT, model.id(),
                new ModelService.CreateVersionCommand("v2", "{}", "{}", null, null));
        PlatformException stale = assertThrows(PlatformException.class,
                () -> modelService.publish(TENANT, model.id(), v2.id(), 99L));
        assertEquals(ErrorCode.COMMON_VERSION_MISMATCH, stale.code());
    }

    @Test
    void 撤销已发布版本() {
        FakeRepo repo = new FakeRepo();
        ProviderService providerService = new ProviderService(repo, ids(), CLOCK);
        ModelService modelService = new ModelService(repo, ids(), CLOCK);
        ProviderConfig provider = providerService.create(TENANT,
                new ProviderService.CreateProviderCommand("openai", "OpenAI", "OPENAI_COMPATIBLE",
                        "https://api.openai.com/v1", "OPENAI", "API_KEY", null, null, null, null));
        ModelConfig model = modelService.createModel(TENANT, new ModelService.CreateModelCommand(
                provider.id(), "gpt-4o", "GPT-4o", "gpt-4o", "gpt", "CHAT", null));
        ModelVersion v1 = modelService.createVersion(TENANT, model.id(),
                new ModelService.CreateVersionCommand("v1", "{}", "{}", null, null));
        modelService.publish(TENANT, model.id(), v1.id(), 0L);
        ModelVersion revoked = modelService.revoke(TENANT, v1.id(), 1L);
        assertEquals("REVOKED", revoked.status());
    }
}