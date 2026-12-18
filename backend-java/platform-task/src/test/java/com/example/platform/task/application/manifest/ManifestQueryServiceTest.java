package com.example.platform.task.application.manifest;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.manifest.ManifestRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ManifestQueryService 单元测试（CONTRACT-004；internal-v1.yaml）。
 */
class ManifestQueryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
    private static final long TENANT = 100001L;
    private static final long RUN = 100004L;

    private static ManifestQueryService service(ManifestRepository.ManifestSnapshot snapshot) {
        return new ManifestQueryService(new ManifestRepository() {
            @Override
            public Optional<ManifestSnapshot> findByRun(long tenantId, long runId) {
                return snapshot == null ? Optional.empty() : Optional.of(snapshot);
            }
        });
    }

    private static ManifestRepository.ManifestSnapshot snapshot(String contentJson) {
        return new ManifestRepository.ManifestSnapshot(77L, TENANT, RUN, "a".repeat(64), "1.0",
                contentJson, "AGENT", 500L, 3, "b".repeat(64), null,
                NOW.plusSeconds(600), NOW);
    }

    @Test
    void 返回冻结快照内容与元数据() {
        Map<String, Object> view = service(snapshot("{\"manifestSchemaVersion\":\"1.0\",\"identity\":{\"runId\":\"100004\"}}"))
                .getByRun(TENANT, RUN);

        assertEquals("77", view.get("manifestId"));
        assertEquals("a".repeat(64), view.get("manifestHash"));
        assertEquals("1.0", view.get("manifestSchemaVersion"));
        assertEquals("AGENT", view.get("entryType"));
        assertEquals(3, view.get("dependencyCount"));
        // 冻结快照本体顶层字段被带入
        assertEquals("1.0", view.get("manifestSchemaVersion"));
        assertTrue(view.containsKey("identity"));
    }

    @Test
    void 无冻结Manifest返回404() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(null).getByRun(TENANT, RUN));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, ex.code());
    }

    @Test
    void 非对象content以content键返回() {
        Map<String, Object> view = service(snapshot("\"raw-string\"")).getByRun(TENANT, RUN);
        assertEquals("raw-string", view.get("content"));
    }
}