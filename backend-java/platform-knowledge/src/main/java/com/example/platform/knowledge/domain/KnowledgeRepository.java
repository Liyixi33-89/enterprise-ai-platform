package com.example.platform.knowledge.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 知识库模块仓储端口（domain 定义；infrastructure MyBatis 实现）。
 *
 * <p>表所有权：knowledge 模块拥有 {@code ai_knowledge_base} / {@code ai_document} /
 * {@code ai_document_version}（V006）。
 */
public interface KnowledgeRepository {

    // ---------------------------------------------------------------------- KB

    long insertKnowledgeBase(KnowledgeBase kb);

    Optional<KnowledgeBase> findKnowledgeBase(long tenantId, long kbId);

    Optional<KnowledgeBase> findKnowledgeBaseByCode(long tenantId, String code);

    List<KnowledgeBase> listKnowledgeBases(long tenantId, int limit, int offset);

    long countKnowledgeBases(long tenantId);

    int updateKnowledgeBaseRowVersion(long tenantId, long kbId, long expectedRowVersion);

    int updateKnowledgeBaseStatus(long tenantId, long kbId, String status, long expectedRowVersion);

    /** 激活指针 CAS：generation_revision 匹配才更新 active_generation_id 并 +1。 */
    int activateGeneration(long tenantId, long kbId, String generationId, long expectedRevision);

    // ---------------------------------------------------------------- document

    long insertDocument(DocumentRecord document);

    Optional<DocumentRecord> findDocument(long tenantId, long documentId);

    List<DocumentRecord> listDocuments(long tenantId, long kbId, int limit, int offset);

    long countDocuments(long tenantId, long kbId);

    int updateDocumentStatus(long tenantId, long documentId, String status, Instant deletedAt,
                             Long activeVersionId, long expectedRowVersion);

    int updateDocumentActiveVersion(long tenantId, long documentId, long versionId,
                                    String status, long expectedRowVersion);

    // ----------------------------------------------------------------- version

    long insertVersion(DocumentVersion version);

    Optional<DocumentVersion> findVersion(long tenantId, long versionId);

    List<DocumentVersion> listVersions(long tenantId, long documentId);

    Optional<DocumentVersion> findLatestVersion(long tenantId, long documentId);

    int updateVersionStatus(long tenantId, long versionId, String status, String failureCode,
                            String failureMessage, String processingManifestHash,
                            Instant processedAt, long expectedRowVersion);
}