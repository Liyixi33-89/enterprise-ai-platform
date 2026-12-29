package com.example.platform.knowledge.application;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.knowledge.domain.DocumentRecord;
import com.example.platform.knowledge.domain.DocumentVersion;
import com.example.platform.knowledge.domain.KnowledgeBase;
import com.example.platform.knowledge.domain.KnowledgeRepository;
import com.example.platform.knowledge.domain.RetrievalGateway;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 检索代理服务单测（CONTRACT-012；M4.2）。
 *
 * <p>覆盖：Mandatory Filter 由服务端生成（授权文档集合来自 Java 仓库）、
 * 空授权集合 403、无激活代次 409、停用知识库 409、跨租户 404、检索请求不回传客户端自报字段。
 */
class KnowledgeSearchServiceTest {

    private static final long TENANT = 300001L;
    private static final Instant NOW = Instant.parse("2026-12-29T02:00:00Z");

    private static final class FakeRepo implements KnowledgeRepository {
        final Map<Long, KnowledgeBase> kbs = new LinkedHashMap<>();
        final Map<Long, DocumentRecord> docs = new LinkedHashMap<>();
        final Map<Long, DocumentVersion> versions = new LinkedHashMap<>();

        @Override public long insertKnowledgeBase(KnowledgeBase kb) { kbs.put(kb.id(), kb); return kb.id(); }
        @Override public Optional<KnowledgeBase> findKnowledgeBase(long t, long id) {
            return Optional.ofNullable(kbs.get(id)).filter(k -> k.tenantId() == t);
        }
        @Override public Optional<KnowledgeBase> findKnowledgeBaseByCode(long t, String code) { return Optional.empty(); }
        @Override public List<KnowledgeBase> listKnowledgeBases(long t, int l, int o) { return List.of(); }
        @Override public long countKnowledgeBases(long t) { return 0; }
        @Override public int updateKnowledgeBaseRowVersion(long t, long id, long exp) { return 1; }
        @Override public int updateKnowledgeBaseStatus(long t, long id, String s, long exp) { return 1; }
        @Override public int activateGeneration(long t, long id, String g, long exp) { return 1; }
        @Override public long insertDocument(DocumentRecord d) { docs.put(d.id(), d); return d.id(); }
        @Override public Optional<DocumentRecord> findDocument(long t, long id) {
            return Optional.ofNullable(docs.get(id));
        }
        @Override public List<DocumentRecord> listDocuments(long t, long kb, int l, int o) {
            List<DocumentRecord> out = new ArrayList<>();
            for (DocumentRecord d : docs.values()) {
                if (d.tenantId() == t && d.kbId() == kb) out.add(d);
            }
            return out;
        }
        @Override public long countDocuments(long t, long kb) { return docs.size(); }
        @Override public int updateDocumentStatus(long t, long id, String s, Instant at, Long v, long exp) { return 1; }
        @Override public int updateDocumentActiveVersion(long t, long id, long v, String s, long exp) { return 1; }
        @Override public long insertVersion(DocumentVersion v) { versions.put(v.id(), v); return v.id(); }
        @Override public Optional<DocumentVersion> findVersion(long t, long id) { return Optional.empty(); }
        @Override public List<DocumentVersion> listVersions(long t, long doc) { return List.of(); }
        @Override public Optional<DocumentVersion> findLatestVersion(long t, long doc) { return Optional.empty(); }
        @Override public int updateVersionStatus(long t, long id, String s, String c, String m,
                                                 String h, Instant at, long exp) { return 1; }
    }

    private static final class RecordingGateway implements RetrievalGateway {
        Map<String, Object> lastRequest;
        int calls;

        @Override public Map<String, Object> retrieve(long tenantId, Map<String, Object> request) {
            this.lastRequest = request;
            this.calls++;
            return Map.of("status", "OK", "evidences", List.of());
        }

        @Override public Map<String, Object> getRetrieval(long tenantId, String runId) {
            return Map.of("retrievalRunId", runId);
        }

        @Override public Map<String, Object> verifyCitations(long tenantId, String runId,
                                                             List<Map<String, Object>> citations) {
            return Map.of("results", citations);
        }
    }

    private static KnowledgeBase kb(FakeRepo repo, String status, String generationId) {
        KnowledgeBase base = new KnowledgeBase(10L, TENANT, "kb", "KB", null, "v1", "a".repeat(64),
                generationId, status, 3L, "{}", NOW, NOW, 1L);
        repo.kbs.put(base.id(), base);
        return base;
    }

    private static DocumentRecord doc(FakeRepo repo, long id, long kbId, String status, Long versionId) {
        DocumentRecord record = new DocumentRecord(id, TENANT, kbId, "doc-" + id, null, versionId,
                status, null, "{}", NOW, NOW, 1L);
        repo.docs.put(id, record);
        return record;
    }

    @Test
    void 检索请求由服务端生成MandatoryFilter输入() {
        FakeRepo repo = new FakeRepo();
        kb(repo, "ACTIVE", "gen-1");
        doc(repo, 101, 10, "ACTIVE", 201L);
        doc(repo, 102, 10, "PENDING", null);           // 未激活文档不进入授权集合
        doc(repo, 103, 10, "DELETING", 203L);          // 删除中文档不进入授权集合
        RecordingGateway gateway = new RecordingGateway();
        KnowledgeSearchService service = new KnowledgeSearchService(repo, gateway);

        service.search(TENANT, 10, new KnowledgeSearchService.SearchCommand(
                "怎么报销", List.of("USER"), 555L, 5, null, "execute"));

        assertEquals(1, gateway.calls);
        Map<String, Object> request = gateway.lastRequest;
        assertEquals(10L, request.get("knowledgeBaseId"));
        assertEquals("gen-1", request.get("generationId"));
        assertEquals(List.of("101"), request.get("authorizedDocumentIds"));
        assertEquals(List.of("201"), request.get("authorizedDocumentVersionIds"));
        assertEquals(3L, request.get("authorizationEpoch"));
        assertEquals(555L, request.get("userId"));
        // 客户端不能自报 tenant / acl / generation（请求里没有这些字段）
        assertTrue(!request.containsKey("tenantId"));
        assertTrue(!request.containsKey("aclSubjects"));
    }

    @Test
    void 空授权集合返回403() {
        FakeRepo repo = new FakeRepo();
        kb(repo, "ACTIVE", "gen-1");
        doc(repo, 101, 10, "PENDING", null);
        KnowledgeSearchService service = new KnowledgeSearchService(repo, new RecordingGateway());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.search(TENANT, 10, new KnowledgeSearchService.SearchCommand(
                        "q", List.of("USER"), 1L, 5, null, "execute")));
        assertEquals(ErrorCode.KB_RETRIEVAL_EMPTY_AUTHORIZATION, ex.code());
        assertEquals(403, ex.httpStatus());
    }

    @Test
    void 无激活代次返回409() {
        FakeRepo repo = new FakeRepo();
        kb(repo, "ACTIVE", null);
        doc(repo, 101, 10, "ACTIVE", 201L);
        KnowledgeSearchService service = new KnowledgeSearchService(repo, new RecordingGateway());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.search(TENANT, 10, new KnowledgeSearchService.SearchCommand(
                        "q", List.of("USER"), 1L, 5, null, "execute")));
        assertEquals(ErrorCode.KB_RETRIEVAL_GENERATION_UNAVAILABLE, ex.code());
        assertEquals(409, ex.httpStatus());
    }

    @Test
    void 停用知识库拒绝检索() {
        FakeRepo repo = new FakeRepo();
        kb(repo, "DISABLED", "gen-1");
        doc(repo, 101, 10, "ACTIVE", 201L);
        KnowledgeSearchService service = new KnowledgeSearchService(repo, new RecordingGateway());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.search(TENANT, 10, new KnowledgeSearchService.SearchCommand(
                        "q", List.of("USER"), 1L, 5, null, "execute")));
        assertEquals(ErrorCode.KB_STATE_CONFLICT, ex.code());
    }

    @Test
    void 跨租户知识库不可见返回404() {
        FakeRepo repo = new FakeRepo();
        kb(repo, "ACTIVE", "gen-1");
        KnowledgeSearchService service = new KnowledgeSearchService(repo, new RecordingGateway());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.search(TENANT + 1, 10, new KnowledgeSearchService.SearchCommand(
                        "q", List.of("USER"), 1L, 5, null, "execute")));
        assertEquals(ErrorCode.KB_NOT_FOUND, ex.code());
    }

    @Test
    void 透传检索查询与metadataFilter给Python() {
        FakeRepo repo = new FakeRepo();
        kb(repo, "ACTIVE", "gen-1");
        doc(repo, 101, 10, "ACTIVE", 201L);
        RecordingGateway gateway = new RecordingGateway();
        KnowledgeSearchService service = new KnowledgeSearchService(repo, gateway);
        Map<String, Object> filter = Map.of("field", "documentType", "operator", "EQ",
                "values", List.of("POLICY"));
        service.search(TENANT, 10, new KnowledgeSearchService.SearchCommand(
                "报销流程", List.of("USER", "ADMIN"), 9L, 3, filter, "test"));
        assertEquals("报销流程", gateway.lastRequest.get("query"));
        assertEquals(3, gateway.lastRequest.get("topK"));
        assertEquals("test", gateway.lastRequest.get("mode"));
        assertEquals(filter, gateway.lastRequest.get("metadataFilter"));
        assertEquals(List.of("USER", "ADMIN"), gateway.lastRequest.get("roles"));
    }

    @Test
    void 检索记录详情与引用核验透传() {
        FakeRepo repo = new FakeRepo();
        RecordingGateway gateway = new RecordingGateway();
        KnowledgeSearchService service = new KnowledgeSearchService(repo, gateway);
        assertEquals("r-1", service.getRetrieval(TENANT, "r-1").get("retrievalRunId"));
        Map<String, Object> verified = service.verifyCitations(TENANT, "r-1",
                List.of(Map.of("evidenceId", "evidence_001")));
        assertEquals(1, ((List<?>) verified.get("results")).size());
    }
}