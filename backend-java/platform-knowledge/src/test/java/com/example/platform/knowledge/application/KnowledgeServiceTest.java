package com.example.platform.knowledge.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.knowledge.domain.DocumentRecord;
import com.example.platform.knowledge.domain.DocumentVersion;
import com.example.platform.knowledge.domain.KnowledgeBase;
import com.example.platform.knowledge.domain.KnowledgeRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 知识库 / 文档 / 文档版本服务单测（DB-005；M4.1）。
 */
class KnowledgeServiceTest {

    private static final long TENANT = 200001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-28T04:00:00Z"), ZoneOffset.UTC);
    private static final String SHA = "a".repeat(64);

    private static final class FakeRepo implements KnowledgeRepository {
        final Map<Long, KnowledgeBase> kbs = new LinkedHashMap<>();
        final Map<Long, DocumentRecord> docs = new LinkedHashMap<>();
        final Map<Long, DocumentVersion> versions = new LinkedHashMap<>();

        @Override public long insertKnowledgeBase(KnowledgeBase kb) { kbs.put(kb.id(), kb); return kb.id(); }
        @Override public Optional<KnowledgeBase> findKnowledgeBase(long t, long id) {
            return Optional.ofNullable(kbs.get(id)).filter(k -> k.tenantId() == t);
        }
        @Override public Optional<KnowledgeBase> findKnowledgeBaseByCode(long t, String code) {
            return kbs.values().stream()
                    .filter(k -> k.tenantId() == t && k.code().equals(code)).findFirst();
        }
        @Override public List<KnowledgeBase> listKnowledgeBases(long t, int limit, int offset) {
            return List.copyOf(kbs.values());
        }
        @Override public long countKnowledgeBases(long t) { return kbs.size(); }
        @Override public int updateKnowledgeBaseRowVersion(long t, long id, long exp) { return 1; }
        @Override public int updateKnowledgeBaseStatus(long t, long id, String status, long exp) {
            KnowledgeBase cur = kbs.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            kbs.put(id, new KnowledgeBase(cur.id(), cur.tenantId(), cur.code(), cur.name(),
                    cur.description(), cur.profileVersion(), cur.profileHash(),
                    cur.activeGenerationId(), status, cur.generationRevision(),
                    cur.metadataJson(), cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public int activateGeneration(long t, long id, String gen, long expRev) {
            KnowledgeBase cur = kbs.get(id);
            if (cur == null || cur.generationRevision() != expRev) return 0;
            kbs.put(id, new KnowledgeBase(cur.id(), cur.tenantId(), cur.code(), cur.name(),
                    cur.description(), cur.profileVersion(), cur.profileHash(), gen,
                    cur.status(), cur.generationRevision() + 1, cur.metadataJson(),
                    cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public long insertDocument(DocumentRecord d) { docs.put(d.id(), d); return d.id(); }
        @Override public Optional<DocumentRecord> findDocument(long t, long id) {
            return Optional.ofNullable(docs.get(id)).filter(d -> d.tenantId() == t);
        }
        @Override public List<DocumentRecord> listDocuments(long t, long kb, int l, int o) {
            return docs.values().stream().filter(d -> d.kbId() == kb).toList();
        }
        @Override public long countDocuments(long t, long kb) { return docs.size(); }
        @Override public int updateDocumentStatus(long t, long id, String status, Instant deletedAt,
                                                  Long activeVersionId, long exp) {
            DocumentRecord cur = docs.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            docs.put(id, new DocumentRecord(cur.id(), cur.tenantId(), cur.kbId(), cur.name(),
                    cur.description(), activeVersionId, status, deletedAt, cur.metadataJson(),
                    cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public int updateDocumentActiveVersion(long t, long id, long versionId,
                                                         String status, long exp) {
            DocumentRecord cur = docs.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            docs.put(id, new DocumentRecord(cur.id(), cur.tenantId(), cur.kbId(), cur.name(),
                    cur.description(), versionId, status, cur.deletedAt(), cur.metadataJson(),
                    cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
        @Override public long insertVersion(DocumentVersion v) { versions.put(v.id(), v); return v.id(); }
        @Override public Optional<DocumentVersion> findVersion(long t, long id) {
            return Optional.ofNullable(versions.get(id));
        }
        @Override public List<DocumentVersion> listVersions(long t, long docId) {
            return versions.values().stream().filter(v -> v.documentId() == docId).toList();
        }
        @Override public Optional<DocumentVersion> findLatestVersion(long t, long docId) {
            return versions.values().stream().filter(v -> v.documentId() == docId)
                    .max(Comparator.comparingInt(DocumentVersion::version));
        }
        @Override public int updateVersionStatus(long t, long id, String status, String failureCode,
                                                 String failureMessage, String manifestHash,
                                                 Instant processedAt, long exp) {
            DocumentVersion cur = versions.get(id);
            if (cur == null || cur.rowVersion() != exp) return 0;
            versions.put(id, new DocumentVersion(cur.id(), cur.tenantId(), cur.documentId(),
                    cur.version(), cur.objectKey(), cur.sha256(), cur.fileSize(), cur.mime(),
                    cur.originalFilename(), status, manifestHash, failureCode, failureMessage,
                    processedAt, cur.createdAt(), cur.updatedAt(), cur.rowVersion() + 1));
            return 1;
        }
    }

    private static KnowledgeBaseService kbService(FakeRepo repo) {
        AtomicLong seq = new AtomicLong(60000L);
        IdGenerator ids = seq::incrementAndGet;
        return new KnowledgeBaseService(repo, ids, CLOCK);
    }

    private static DocumentService docService(FakeRepo repo) {
        AtomicLong seq = new AtomicLong(70000L);
        IdGenerator ids = seq::incrementAndGet;
        return new DocumentService(repo, ids, CLOCK);
    }

    // ---------------------------------------------------------------- KB

    @Test
    void 创建知识库默认ACTIVE且code唯一() {
        FakeRepo repo = new FakeRepo();
        KnowledgeBaseService service = kbService(repo);
        KnowledgeBase kb = service.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                "hr-kb", "人事知识库", "desc", "profile-v1", SHA, null));
        assertEquals("ACTIVE", kb.status());
        assertEquals(0L, kb.generationRevision());
        assertNull(kb.activeGenerationId());

        PlatformException dup = assertThrows(PlatformException.class,
                () -> service.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                        "hr-kb", "other", null, "profile-v1", SHA, null)));
        assertEquals(ErrorCode.KB_CODE_CONFLICT, dup.code());
    }

    @Test
    void 创建知识库拒绝非法profileHash() {
        FakeRepo repo = new FakeRepo();
        KnowledgeBaseService service = kbService(repo);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                        "kb", "name", null, "v1", "not-a-hash", null)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void 停用知识库与停用后不接受文档() {
        FakeRepo repo = new FakeRepo();
        KnowledgeBaseService kbSvc = kbService(repo);
        DocumentService docSvc = docService(repo);
        KnowledgeBase kb = kbSvc.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                "kb", "name", null, "v1", SHA, null));
        KnowledgeBase disabled = kbSvc.disable(TENANT, kb.id(), 0L);
        assertEquals("DISABLED", disabled.status());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> docSvc.createDocument(TENANT, kb.id(),
                        new DocumentService.CreateDocumentCommand("a.txt", null, null)));
        assertEquals(ErrorCode.KB_STATE_CONFLICT, ex.code());
    }

    @Test
    void 激活代次使用revision_CAS() {
        FakeRepo repo = new FakeRepo();
        KnowledgeBaseService service = kbService(repo);
        KnowledgeBase kb = service.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                "kb", "name", null, "v1", SHA, null));
        KnowledgeBase activated = service.activateGeneration(TENANT, kb.id(), "gen-1", 0L);
        assertEquals("gen-1", activated.activeGenerationId());
        assertEquals(1L, activated.generationRevision());
        PlatformException stale = assertThrows(PlatformException.class,
                () -> service.activateGeneration(TENANT, kb.id(), "gen-0", 0L));
        assertEquals(ErrorCode.KB_GENERATION_REVISION_MISMATCH, stale.code());
    }

    // ----------------------------------------------------------- document

    @Test
    void 创建文档与文档版本_版本号自增() {
        FakeRepo repo = new FakeRepo();
        KnowledgeBaseService kbSvc = kbService(repo);
        DocumentService docSvc = docService(repo);
        KnowledgeBase kb = kbSvc.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                "kb", "name", null, "v1", SHA, null));
        DocumentRecord doc = docSvc.createDocument(TENANT, kb.id(),
                new DocumentService.CreateDocumentCommand("员工手册.pdf", "desc", null));
        assertEquals("PENDING", doc.status());
        assertNull(doc.activeVersionId());

        DocumentVersion v1 = docSvc.createVersion(TENANT, doc.id(),
                new DocumentService.CreateVersionCommand("obj://kb/1/v1.pdf", SHA, 1024,
                        "application/pdf", "员工手册.pdf", null));
        assertEquals(1, v1.version());
        assertEquals("UPLOADED", v1.status());
        DocumentVersion v2 = docSvc.createVersion(TENANT, doc.id(),
                new DocumentService.CreateVersionCommand("obj://kb/1/v2.pdf", SHA, 2048,
                        "application/pdf", "员工手册-v2.pdf", null));
        assertEquals(2, v2.version());
    }

    @Test
    void 文档版本拒绝非法文件参数() {
        FakeRepo repo = new FakeRepo();
        KnowledgeBaseService kbSvc = kbService(repo);
        DocumentService docSvc = docService(repo);
        KnowledgeBase kb = kbSvc.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                "kb", "name", null, "v1", SHA, null));
        DocumentRecord doc = docSvc.createDocument(TENANT, kb.id(),
                new DocumentService.CreateDocumentCommand("a.txt", null, null));

        PlatformException badSha = assertThrows(PlatformException.class,
                () -> docSvc.createVersion(TENANT, doc.id(),
                        new DocumentService.CreateVersionCommand("obj://a", "bad", 10,
                                "text/plain", "a.txt", null)));
        assertEquals(ErrorCode.KB_DOCUMENT_FILE_INVALID, badSha.code());

        PlatformException badMime = assertThrows(PlatformException.class,
                () -> docSvc.createVersion(TENANT, doc.id(),
                        new DocumentService.CreateVersionCommand("obj://a", SHA, 10,
                                "application/zip", "a.zip", null)));
        assertEquals(ErrorCode.KB_DOCUMENT_FILE_INVALID, badMime.code());

        PlatformException tooBig = assertThrows(PlatformException.class,
                () -> docSvc.createVersion(TENANT, doc.id(),
                        new DocumentService.CreateVersionCommand("obj://a", SHA,
                                20L * 1024 * 1024 + 1, "text/plain", "a.txt", null)));
        assertEquals(ErrorCode.KB_DOCUMENT_FILE_INVALID, tooBig.code());
    }

    @Test
    void 处理完成READY后文档ACTIVE且版本激活() {
        FakeRepo repo = new FakeRepo();
        KnowledgeBaseService kbSvc = kbService(repo);
        DocumentService docSvc = docService(repo);
        KnowledgeBase kb = kbSvc.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                "kb", "name", null, "v1", SHA, null));
        DocumentRecord doc = docSvc.createDocument(TENANT, kb.id(),
                new DocumentService.CreateDocumentCommand("a.txt", null, null));
        DocumentVersion v1 = docSvc.createVersion(TENANT, doc.id(),
                new DocumentService.CreateVersionCommand("obj://a", SHA, 10, "text/plain",
                        "a.txt", null));
        docSvc.markScanPending(TENANT, v1.id(), 0L);
        DocumentVersion ready = docSvc.markProcessed(TENANT, v1.id(), "READY", null, null, SHA);
        assertEquals("READY", ready.status());
        DocumentRecord after = docSvc.getDocument(TENANT, doc.id());
        assertEquals("ACTIVE", after.status());
        assertEquals(v1.id(), after.activeVersionId());
    }

    @Test
    void 处理失败必须带failureCode且不覆盖有效版本() {
        FakeRepo repo = new FakeRepo();
        KnowledgeBaseService kbSvc = kbService(repo);
        DocumentService docSvc = docService(repo);
        KnowledgeBase kb = kbSvc.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                "kb", "name", null, "v1", SHA, null));
        DocumentRecord doc = docSvc.createDocument(TENANT, kb.id(),
                new DocumentService.CreateDocumentCommand("a.txt", null, null));
        DocumentVersion v1 = docSvc.createVersion(TENANT, doc.id(),
                new DocumentService.CreateVersionCommand("obj://a", SHA, 10, "text/plain",
                        "a.txt", null));
        docSvc.markScanPending(TENANT, v1.id(), 0L);
        PlatformException noCode = assertThrows(PlatformException.class,
                () -> docSvc.markProcessed(TENANT, v1.id(), "FAILED", null, null, null));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, noCode.code());

        DocumentVersion failed = docSvc.markProcessed(TENANT, v1.id(), "FAILED",
                "PARSE_FAILED", "bad file", null);
        assertEquals("FAILED", failed.status());
        assertNull(docSvc.getDocument(TENANT, doc.id()).activeVersionId());
    }

    @Test
    void 删除先DELETING后ACK才DELETED并清空activeVersion() {
        FakeRepo repo = new FakeRepo();
        KnowledgeBaseService kbSvc = kbService(repo);
        DocumentService docSvc = docService(repo);
        KnowledgeBase kb = kbSvc.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                "kb", "name", null, "v1", SHA, null));
        DocumentRecord doc = docSvc.createDocument(TENANT, kb.id(),
                new DocumentService.CreateDocumentCommand("a.txt", null, null));
        DocumentRecord deleting = docSvc.beginDelete(TENANT, doc.id(), 0L);
        assertEquals("DELETING", deleting.status());
        assertTrue(deleting.deletedAt() != null);
        assertNull(deleting.activeVersionId());

        DocumentRecord deleted = docSvc.completeDeleteAck(TENANT, doc.id(), deleting.rowVersion());
        assertEquals("DELETED", deleted.status());
        PlatformException again = assertThrows(PlatformException.class,
                () -> docSvc.beginDelete(TENANT, doc.id(), deleted.rowVersion()));
        assertEquals(ErrorCode.KB_DOCUMENT_STATE_CONFLICT, again.code());
    }

    @Test
    void 跨租户不可见() {
        FakeRepo repo = new FakeRepo();
        KnowledgeBaseService kbSvc = kbService(repo);
        KnowledgeBase kb = kbSvc.create(TENANT, new KnowledgeBaseService.CreateKbCommand(
                "kb", "name", null, "v1", SHA, null));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> kbSvc.get(TENANT + 1, kb.id()));
        assertEquals(ErrorCode.KB_NOT_FOUND, ex.code());
    }
}