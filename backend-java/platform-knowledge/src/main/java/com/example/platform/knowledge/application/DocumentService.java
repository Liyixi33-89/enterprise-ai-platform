package com.example.platform.knowledge.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.knowledge.domain.DocumentRecord;
import com.example.platform.knowledge.domain.DocumentVersion;
import com.example.platform.knowledge.domain.KnowledgeBase;
import com.example.platform.knowledge.domain.KnowledgeRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 文档与文档版本管理用例（DB-005 §6/§7/§9；M4.1）。
 *
 * <p>规则：
 * <ul>
 *   <li>文档属于同租户知识库（DB-005 AC-007/008）；知识库 DISABLED 时拒绝新增文档；</li>
 *   <li>每个文档版本：object_key / sha256（64 hex）/ file_size>0 / mime 白名单（PRD-04 §6.1）
 *       / 首版 20 MiB 上限；版本号自增且不可变（AC-013/016/017/018）；</li>
 *   <li>上传后初始 UPLOADED → SCAN_PENDING（待 Python 处理）；处理结果回写由 Python 事件驱动；</li>
 *   <li>删除：ACTIVE/PENDING/FAILED → DELETING（立即撤权，deleted_at 置位，active_version_id 清空）
 *       —— 「Java 先撤权，Python 再清理」（DB-005 §12）；DELETED 需 Python ACK（本服务提供 ACK 入口）；</li>
 *   <li>⚠️ 不提供「直接删库行」：删除必须走 DELETING → DELETED 生命周期。</li>
 * </ul>
 */
public class DocumentService {

    private final KnowledgeRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public DocumentService(KnowledgeRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** 创建文档命令。 */
    public record CreateDocumentCommand(String name, String description, String metadataJson) {
    }

    /** 创建文档版本命令。 */
    public record CreateVersionCommand(String objectKey, String sha256, long fileSize,
                                       String mime, String originalFilename,
                                       String metadataJson) {
    }

    // ------------------------------------------------------------------ 文档

    public DocumentRecord createDocument(long tenantId, long kbId, CreateDocumentCommand command) {
        KnowledgeBase kb = requireKb(tenantId, kbId);
        if ("DISABLED".equals(kb.status()) || "DELETING".equals(kb.status())
                || "DELETED".equals(kb.status())) {
            throw new PlatformException(ErrorCode.KB_STATE_CONFLICT, 409,
                    "Knowledge base does not accept documents in status " + kb.status());
        }
        if (command.name() == null || command.name().isBlank() || command.name().length() > 255) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "name is required (max 255).");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        DocumentRecord document = new DocumentRecord(id, tenantId, kbId, command.name().trim(),
                command.description(), null, "PENDING", null, defaultJson(command.metadataJson()),
                now, now, 0L);
        repository.insertDocument(document);
        return repository.findDocument(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Document was not persisted."));
    }

    public DocumentRecord getDocument(long tenantId, long documentId) {
        return repository.findDocument(tenantId, documentId)
                .orElseThrow(() -> new PlatformException(ErrorCode.KB_DOCUMENT_NOT_FOUND, 404,
                        "Document not found."));
    }

    public List<DocumentRecord> listDocuments(long tenantId, long kbId, int page, int size) {
        requireKb(tenantId, kbId);
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        return repository.listDocuments(tenantId, kbId, safeSize, (safePage - 1) * safeSize);
    }

    public long countDocuments(long tenantId, long kbId) {
        return repository.countDocuments(tenantId, kbId);
    }

    // ------------------------------------------------------------- 文档版本

    /** 创建新文档版本（不可变版本号自增；初始 UPLOADED）。 */
    public DocumentVersion createVersion(long tenantId, long documentId,
                                         CreateVersionCommand command) {
        DocumentRecord document = getDocument(tenantId, documentId);
        if ("DELETING".equals(document.status()) || "DELETED".equals(document.status())) {
            throw new PlatformException(ErrorCode.KB_DOCUMENT_STATE_CONFLICT, 409,
                    "Document is being deleted.");
        }
        validateVersion(command);
        int nextVersion = repository.findLatestVersion(tenantId, documentId)
                .map(DocumentVersion::version).orElse(0) + 1;
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        DocumentVersion version = new DocumentVersion(id, tenantId, documentId, nextVersion,
                command.objectKey().trim(), command.sha256().trim(), command.fileSize(),
                command.mime().trim(), command.originalFilename().trim(), "UPLOADED", null,
                null, null, null, now, now, 0L);
        repository.insertVersion(version);
        return repository.findVersion(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Document version was not persisted."));
    }

    public DocumentVersion getVersion(long tenantId, long versionId) {
        return repository.findVersion(tenantId, versionId)
                .orElseThrow(() -> new PlatformException(ErrorCode.KB_DOCUMENT_VERSION_NOT_FOUND, 404,
                        "Document version not found."));
    }

    public List<DocumentVersion> listVersions(long tenantId, long documentId) {
        getDocument(tenantId, documentId);
        return repository.listVersions(tenantId, documentId);
    }

    /** 置为待扫描（UPLOADED → SCAN_PENDING）。 */
    public DocumentVersion markScanPending(long tenantId, long versionId, long expectedRowVersion) {
        DocumentVersion version = getVersion(tenantId, versionId);
        requireStatus(version.status(), "UPLOADED", expectedRowVersion, version.rowVersion());
        int updated = repository.updateVersionStatus(tenantId, versionId, "SCAN_PENDING", null,
                null, null, null, expectedRowVersion);
        requireUpdated(updated);
        return getVersion(tenantId, versionId);
    }

    /**
     * Python 处理完成回写（READY 或 FAILED；FAILED 必须带 failure_code）。
     *
     * <p>⚠️ READY ≠ 已激活 Generation（DB-005 AC-019）；FAILED 不覆盖当前有效版本（AC-020）。
     */
    public DocumentVersion markProcessed(long tenantId, long versionId, String outcome,
                                         String failureCode, String failureMessage,
                                         String processingManifestHash) {
        DocumentVersion version = getVersion(tenantId, versionId);
        if (!"SCAN_PENDING".equals(version.status()) && !"PROCESSING".equals(version.status())) {
            throw new PlatformException(ErrorCode.KB_DOCUMENT_STATE_CONFLICT, 409,
                    "Document version is not processing: " + version.status());
        }
        if (!"READY".equals(outcome) && !"FAILED".equals(outcome)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "outcome must be READY or FAILED.");
        }
        if ("FAILED".equals(outcome) && (failureCode == null || failureCode.isBlank())) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "failureCode is required when FAILED.");
        }
        if (processingManifestHash != null && !processingManifestHash.isBlank()
                && !processingManifestHash.matches("^[0-9a-f]{64}$")) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "processingManifestHash must be 64 lowercase hex characters.");
        }
        Instant processedAt = clock.instant();
        int updated = repository.updateVersionStatus(tenantId, versionId, outcome, failureCode,
                failureMessage, processingManifestHash, processedAt, version.rowVersion());
        requireUpdated(updated);
        DocumentVersion processed = getVersion(tenantId, versionId);
        if ("READY".equals(outcome)) {
            DocumentRecord document = getDocument(tenantId, processed.documentId());
            repository.updateDocumentActiveVersion(tenantId, document.id(), versionId, "ACTIVE",
                    document.rowVersion());
        }
        return processed;
    }

    // ------------------------------------------------------------------ 删除

    /**
     * 发起删除（Java 先撤权）：文档 → DELETING（deleted_at 置位、active_version_id 清空）。
     */
    public DocumentRecord beginDelete(long tenantId, long documentId, long expectedRowVersion) {
        DocumentRecord document = getDocument(tenantId, documentId);
        if (document.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Document version does not match.");
        }
        if (!"ACTIVE".equals(document.status()) && !"PENDING".equals(document.status())
                && !"FAILED".equals(document.status())) {
            throw new PlatformException(ErrorCode.KB_DOCUMENT_STATE_CONFLICT, 409,
                    "Document cannot be deleted in status " + document.status());
        }
        int updated = repository.updateDocumentStatus(tenantId, documentId, "DELETING",
                clock.instant(), null, expectedRowVersion);
        requireUpdated(updated);
        return getDocument(tenantId, documentId);
    }

    /** Python 清理 ACK 后完成删除（DELETING → DELETED）。 */
    public DocumentRecord completeDeleteAck(long tenantId, long documentId, long expectedRowVersion) {
        DocumentRecord document = getDocument(tenantId, documentId);
        if (!"DELETING".equals(document.status())) {
            throw new PlatformException(ErrorCode.KB_DOCUMENT_STATE_CONFLICT, 409,
                    "Document is not DELETING.");
        }
        if (document.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Document version does not match.");
        }
        int updated = repository.updateDocumentStatus(tenantId, documentId, "DELETED",
                document.deletedAt() == null ? clock.instant() : document.deletedAt(), null,
                expectedRowVersion);
        requireUpdated(updated);
        return getDocument(tenantId, documentId);
    }

    // ---------------------------------------------------------------- helpers

    private KnowledgeBase requireKb(long tenantId, long kbId) {
        return repository.findKnowledgeBase(tenantId, kbId)
                .orElseThrow(() -> new PlatformException(ErrorCode.KB_NOT_FOUND, 404,
                        "Knowledge base not found."));
    }

    private static void requireStatus(String actual, String expected, long gotRowVersion,
                                      long actualRowVersion) {
        if (actualRowVersion != gotRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Document version does not match.");
        }
        if (!expected.equals(actual)) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Document version status must be " + expected + " but was " + actual);
        }
    }

    private static void requireUpdated(int updated) {
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Document version does not match.");
        }
    }

    private static void validateVersion(CreateVersionCommand command) {
        if (command.objectKey() == null || command.objectKey().isBlank()
                || command.objectKey().length() > 1024) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "objectKey is required (max 1024).");
        }
        if (command.sha256() == null || !command.sha256().matches("^[0-9a-f]{64}$")) {
            throw new PlatformException(ErrorCode.KB_DOCUMENT_FILE_INVALID, 422,
                    "sha256 must be 64 lowercase hex characters.");
        }
        if (command.fileSize() <= 0 || command.fileSize() > DocumentVersion.MAX_FILE_SIZE) {
            throw new PlatformException(ErrorCode.KB_DOCUMENT_FILE_INVALID, 422,
                    "fileSize must be in (0, 20 MiB].");
        }
        if (command.mime() == null || !DocumentVersion.ALLOWED_MIMES.contains(command.mime().trim())) {
            throw new PlatformException(ErrorCode.KB_DOCUMENT_FILE_INVALID, 422,
                    "mime is not supported.");
        }
        if (command.originalFilename() == null || command.originalFilename().isBlank()
                || command.originalFilename().length() > 255) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "originalFilename is required (max 255).");
        }
    }

    private static String defaultJson(String raw) {
        return raw == null || raw.isBlank() ? "{}" : raw;
    }
}