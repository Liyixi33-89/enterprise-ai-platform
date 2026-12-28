package com.example.platform.knowledge.infrastructure;

import com.example.platform.knowledge.domain.DocumentRecord;
import com.example.platform.knowledge.domain.DocumentVersion;
import com.example.platform.knowledge.domain.KnowledgeBase;
import com.example.platform.knowledge.domain.KnowledgeRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * KnowledgeRepository 的 MyBatis 实现（infrastructure 层；M4.1）。
 */
public class KnowledgeRepositoryAdapter implements KnowledgeRepository {

    private final KnowledgeMapper mapper;

    public KnowledgeRepositoryAdapter(KnowledgeMapper mapper) {
        this.mapper = mapper;
    }

    // -------------------------------------------------------------- KB

    @Override
    public long insertKnowledgeBase(KnowledgeBase kb) {
        KnowledgeMapper.KbRow row = new KnowledgeMapper.KbRow();
        row.setId(kb.id());
        row.setTenantId(kb.tenantId());
        row.setCode(kb.code());
        row.setName(kb.name());
        row.setDescription(kb.description());
        row.setProfileVersion(kb.profileVersion());
        row.setProfileHash(kb.profileHash());
        row.setActiveGenerationId(kb.activeGenerationId());
        row.setStatus(kb.status());
        row.setGenerationRevision(kb.generationRevision());
        row.setMetadataJson(kb.metadataJson());
        row.setCreatedAt(kb.createdAt());
        row.setUpdatedAt(kb.updatedAt());
        mapper.insertKnowledgeBase(row);
        return kb.id();
    }

    @Override
    public Optional<KnowledgeBase> findKnowledgeBase(long tenantId, long kbId) {
        return Optional.ofNullable(mapper.findKnowledgeBase(tenantId, kbId)).map(this::toKb);
    }

    @Override
    public Optional<KnowledgeBase> findKnowledgeBaseByCode(long tenantId, String code) {
        return Optional.ofNullable(mapper.findKnowledgeBaseByCode(tenantId, code)).map(this::toKb);
    }

    @Override
    public List<KnowledgeBase> listKnowledgeBases(long tenantId, int limit, int offset) {
        return mapper.listKnowledgeBases(tenantId, limit, offset).stream().map(this::toKb).toList();
    }

    @Override
    public long countKnowledgeBases(long tenantId) {
        return mapper.countKnowledgeBases(tenantId);
    }

    @Override
    public int updateKnowledgeBaseRowVersion(long tenantId, long kbId, long expectedRowVersion) {
        return mapper.updateKbRowVersion(tenantId, kbId, expectedRowVersion);
    }

    @Override
    public int updateKnowledgeBaseStatus(long tenantId, long kbId, String status,
                                       long expectedRowVersion) {
        return mapper.updateKbStatus(tenantId, kbId, status, expectedRowVersion);
    }

    @Override
    public int activateGeneration(long tenantId, long kbId, String generationId,
                                  long expectedRevision) {
        return mapper.activateGeneration(tenantId, kbId, generationId, expectedRevision);
    }

    // ---------------------------------------------------------- document

    @Override
    public long insertDocument(DocumentRecord d) {
        KnowledgeMapper.DocumentRow row = new KnowledgeMapper.DocumentRow();
        row.setId(d.id());
        row.setTenantId(d.tenantId());
        row.setKbId(d.kbId());
        row.setName(d.name());
        row.setDescription(d.description());
        row.setActiveVersionId(d.activeVersionId());
        row.setStatus(d.status());
        row.setDeletedAt(d.deletedAt());
        row.setMetadataJson(d.metadataJson());
        row.setCreatedAt(d.createdAt());
        row.setUpdatedAt(d.updatedAt());
        mapper.insertDocument(row);
        return d.id();
    }

    @Override
    public Optional<DocumentRecord> findDocument(long tenantId, long documentId) {
        return Optional.ofNullable(mapper.findDocument(tenantId, documentId)).map(this::toDocument);
    }

    @Override
    public List<DocumentRecord> listDocuments(long tenantId, long kbId, int limit, int offset) {
        return mapper.listDocuments(tenantId, kbId, limit, offset).stream()
                .map(this::toDocument).toList();
    }

    @Override
    public long countDocuments(long tenantId, long kbId) {
        return mapper.countDocuments(tenantId, kbId);
    }

    @Override
    public int updateDocumentStatus(long tenantId, long documentId, String status,
                                    Instant deletedAt, Long activeVersionId,
                                    long expectedRowVersion) {
        return mapper.updateDocumentStatus(tenantId, documentId, status, deletedAt,
                activeVersionId, expectedRowVersion);
    }

    @Override
    public int updateDocumentActiveVersion(long tenantId, long documentId, long versionId,
                                           String status, long expectedRowVersion) {
        return mapper.updateDocumentActiveVersion(tenantId, documentId, versionId, status,
                expectedRowVersion);
    }

    // ----------------------------------------------------------- version

    @Override
    public long insertVersion(DocumentVersion v) {
        KnowledgeMapper.VersionRow row = new KnowledgeMapper.VersionRow();
        row.setId(v.id());
        row.setTenantId(v.tenantId());
        row.setDocumentId(v.documentId());
        row.setVersion(v.version());
        row.setObjectKey(v.objectKey());
        row.setSha256(v.sha256());
        row.setFileSize(v.fileSize());
        row.setMime(v.mime());
        row.setOriginalFilename(v.originalFilename());
        row.setStatus(v.status());
        row.setProcessingManifestHash(v.processingManifestHash());
        row.setFailureCode(v.failureCode());
        row.setFailureMessage(v.failureMessage());
        row.setProcessedAt(v.processedAt());
        row.setCreatedAt(v.createdAt());
        row.setUpdatedAt(v.updatedAt());
        mapper.insertVersion(row);
        return v.id();
    }

    @Override
    public Optional<DocumentVersion> findVersion(long tenantId, long versionId) {
        return Optional.ofNullable(mapper.findVersion(tenantId, versionId)).map(this::toVersion);
    }

    @Override
    public List<DocumentVersion> listVersions(long tenantId, long documentId) {
        return mapper.listVersions(tenantId, documentId).stream().map(this::toVersion).toList();
    }

    @Override
    public Optional<DocumentVersion> findLatestVersion(long tenantId, long documentId) {
        return Optional.ofNullable(mapper.findLatestVersion(tenantId, documentId))
                .map(this::toVersion);
    }

    @Override
    public int updateVersionStatus(long tenantId, long versionId, String status,
                                   String failureCode, String failureMessage,
                                   String processingManifestHash, Instant processedAt,
                                   long expectedRowVersion) {
        return mapper.updateVersionStatus(tenantId, versionId, status, failureCode,
                failureMessage, processingManifestHash, processedAt, expectedRowVersion);
    }

    // ----------------------------------------------------------- mapping

    private KnowledgeBase toKb(KnowledgeMapper.KbRow r) {
        return new KnowledgeBase(orZero(r.getId()), orZero(r.getTenantId()), r.getCode(),
                r.getName(), r.getDescription(), r.getProfileVersion(), r.getProfileHash(),
                r.getActiveGenerationId(), r.getStatus(), orZero(r.getGenerationRevision()),
                r.getMetadataJson(), r.getCreatedAt(), r.getUpdatedAt(), orZero(r.getRowVersion()));
    }

    private DocumentRecord toDocument(KnowledgeMapper.DocumentRow r) {
        return new DocumentRecord(orZero(r.getId()), orZero(r.getTenantId()), orZero(r.getKbId()),
                r.getName(), r.getDescription(), r.getActiveVersionId(), r.getStatus(),
                r.getDeletedAt(), r.getMetadataJson(), r.getCreatedAt(), r.getUpdatedAt(),
                orZero(r.getRowVersion()));
    }

    private DocumentVersion toVersion(KnowledgeMapper.VersionRow r) {
        return new DocumentVersion(orZero(r.getId()), orZero(r.getTenantId()),
                orZero(r.getDocumentId()), r.getVersion() == null ? 0 : r.getVersion(),
                r.getObjectKey(), r.getSha256(), orZero(r.getFileSize()), r.getMime(),
                r.getOriginalFilename(), r.getStatus(), r.getProcessingManifestHash(),
                r.getFailureCode(), r.getFailureMessage(), r.getProcessedAt(), r.getCreatedAt(),
                r.getUpdatedAt(), orZero(r.getRowVersion()));
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }
}