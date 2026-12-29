package com.example.platform.file.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.file.domain.FileDeletionJob;
import com.example.platform.file.domain.FileRecord;
import com.example.platform.file.domain.FileRepository;
import com.example.platform.file.domain.StoragePolicy;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 文件保留与删除政策用例（DB-012 / CONTRACT-011 / PRD-17；M6.2）。
 *
 * <p>核心规则（PRD-17 §3.2「先撤权、后清理」；CONTRACT-011 §12）：
 * <ol>
 *   <li>删除请求：法律保留（legal_hold）或保留期未到（retention_until &gt; now）→ 409
 *       FILE_RETENTION_BLOCKED，并创建 BLOCKED 删除任务留痕（不撤权、不删）；</li>
 *   <li>否则：文件状态 → DELETING（deleted_at 置位，立即撤权）+ 创建删除任务
 *       WAITING_ENGINE；</li>
 *   <li>Python 清理 ACK（engine_cleanup_status=COMPLETED）与对象存储清理
 *       （storage_cleanup_status=COMPLETED）**都确认**才允许 DELETING → DELETED
 *       （否则 409 FILE_DELETION_NOT_ACKNOWLEDGED）；</li>
 *   <li>任一清理失败：文件保持 DELETING，任务 RETRY_WAIT（不恢复访问权限，CONTRACT-011 §12.7）。</li>
 * </ol>
 *
 * <p>⚠️ 不提供「直接删库行」。
 */
public class FileLifecycleService {

    private final FileRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public FileLifecycleService(FileRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ------------------------------------------------------- storage policy

    public record CreatePolicyCommand(String policyCode, String policyName, String fileCategory,
                                      Integer retentionDays, Boolean legalHoldAllowed,
                                      Boolean encryptionRequired, Boolean malwareScanRequired,
                                      Long maxFileSize, String storageClass) {
    }

    public StoragePolicy createPolicy(long tenantId, CreatePolicyCommand command) {
        if (command.policyCode() == null || command.policyCode().isBlank()
                || command.policyCode().length() > 64) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "policyCode is required (max 64).");
        }
        if (command.policyName() == null || command.policyName().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "policyName is required.");
        }
        if (command.fileCategory() == null || command.fileCategory().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "fileCategory is required.");
        }
        StoragePolicy.validateRetentionDays(command.retentionDays());
        if (repository.findPolicyByCode(tenantId, command.policyCode()).isPresent()) {
            throw new PlatformException(ErrorCode.FILE_STORAGE_POLICY_CONFLICT, 409,
                    "Storage policy code already exists.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        StoragePolicy policy = new StoragePolicy(id, tenantId, command.policyCode().trim(),
                command.policyName().trim(), command.fileCategory().trim(),
                command.retentionDays(),
                command.legalHoldAllowed() == null || command.legalHoldAllowed(),
                command.encryptionRequired() == null || command.encryptionRequired(),
                command.malwareScanRequired() == null || command.malwareScanRequired(),
                command.maxFileSize(), command.storageClass(), true, now, now);
        repository.insertPolicy(policy);
        return repository.findPolicy(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Storage policy was not persisted."));
    }

    public StoragePolicy getPolicy(long tenantId, long policyId) {
        return repository.findPolicy(tenantId, policyId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Storage policy not found."));
    }

    public List<StoragePolicy> listPolicies(long tenantId) {
        return repository.listPolicies(tenantId);
    }

    // ------------------------------------------------------------- file

    public record RegisterFileCommand(String fileCode, String fileName, String fileCategory,
                                      Long ownerUserId, long storagePolicyId) {
    }

    /**
     * 登记文件（AVAILABLE）：按所绑定存储策略计算 retention_until（DB-012 §4.1）。
     */
    public FileRecord registerFile(long tenantId, RegisterFileCommand command) {
        if (command.fileCode() == null || command.fileCode().isBlank()
                || command.fileCode().length() > 64) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "fileCode is required (max 64).");
        }
        if (command.fileName() == null || command.fileName().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "fileName is required.");
        }
        if (command.fileCategory() == null || command.fileCategory().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "fileCategory is required.");
        }
        StoragePolicy policy = repository.findPolicy(tenantId, command.storagePolicyId())
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Storage policy not found."));
        if (!policy.enabled()) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Storage policy is disabled.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        FileRecord record = new FileRecord(id, tenantId, command.fileCode().trim(),
                command.fileName().trim(), command.fileCategory().trim(), command.ownerUserId(),
                policy.id(), null, "AVAILABLE", false, policy.retentionUntil(now), null, now, now,
                0L);
        repository.insertFile(record);
        return repository.findFile(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "File was not persisted."));
    }

    public FileRecord getFile(long tenantId, long fileId) {
        return repository.findFile(tenantId, fileId)
                .orElseThrow(() -> new PlatformException(ErrorCode.FILE_NOT_FOUND, 404,
                        "File not found."));
    }

    public List<FileRecord> listFiles(long tenantId, int limit, int offset) {
        return repository.listFiles(tenantId, limit, offset);
    }

    /** 设置/解除法律保留；法律保留期间禁止删除（DB-012）。 */
    public FileRecord setLegalHold(long tenantId, long fileId, boolean legalHold,
                                   long expectedRowVersion) {
        FileRecord file = getFile(tenantId, fileId);
        if (file.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "File version does not match.");
        }
        if (file.deletingOrDeleted() && legalHold) {
            throw new PlatformException(ErrorCode.FILE_STATE_CONFLICT, 409,
                    "Cannot apply legal hold to a deleting/deleted file.");
        }
        if (repository.updateLegalHold(tenantId, fileId, legalHold, expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "File version does not match.");
        }
        return getFile(tenantId, fileId);
    }

    // ------------------------------------------------------- deletion policy

    public record RequestDeletionCommand(String deletionType, String reason, Long requestedBy,
                                         long expectedRowVersion) {
    }

    /**
     * 发起删除（先撤权 → 后清理）：
     * - 法律保留/保留期未到 → 409 FILE_RETENTION_BLOCKED（并创建 BLOCKED 任务留痕）；
     * - 否则：文件 → DELETING（deleted_at 置位）+ 删除任务 WAITING_ENGINE。
     */
    public FileDeletionJob requestDeletion(long tenantId, long fileId,
                                           RequestDeletionCommand command) {
        FileRecord file = getFile(tenantId, fileId);
        if (file.rowVersion() != command.expectedRowVersion()) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "File version does not match.");
        }
        if (file.deletingOrDeleted()) {
            throw new PlatformException(ErrorCode.FILE_STATE_CONFLICT, 409,
                    "File is already deleting or deleted.");
        }
        Instant now = clock.instant();
        long jobId = idGenerator.nextId();
        if (blockedByRetention(file, now)) {
            FileDeletionJob blocked = new FileDeletionJob(jobId, tenantId, fileId,
                    command.deletionType() == null || command.deletionType().isBlank()
                            ? "USER_REQUEST" : command.deletionType(),
                    "BLOCKED", command.reason(), command.requestedBy(), now, null, "PENDING",
                    "PENDING", 0, null, "FILE_RETENTION_BLOCKED",
                    "File is under legal hold or retention period.", null, now, now);
            repository.insertDeletionJob(blocked);
            throw new PlatformException(ErrorCode.FILE_RETENTION_BLOCKED, 409,
                    "File is under legal hold or retention period.");
        }
        if (repository.markFileDeleting(tenantId, fileId, now, command.expectedRowVersion()) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "File version does not match.");
        }
        FileDeletionJob job = new FileDeletionJob(jobId, tenantId, fileId,
                command.deletionType() == null || command.deletionType().isBlank()
                        ? "USER_REQUEST" : command.deletionType(),
                "WAITING_ENGINE", command.reason(), command.requestedBy(), now, now, "PENDING",
                "PENDING", 0, null, null, null, null, now, now);
        repository.insertDeletionJob(job);
        return repository.findDeletionJob(tenantId, jobId)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Deletion job was not persisted."));
    }

    /** 到期识别：AVAILABLE 且 legal_hold=false 且 retention_until &lt;= now（PRD-17）。 */
    public List<FileRecord> listRetentionExpired(long tenantId, int limit) {
        return repository.findRetentionExpired(tenantId, limit);
    }

    /** Python 清理 ACK（engine_cleanup_status）。COMPLETED 后推进任务状态。 */
    public FileDeletionJob acknowledgeEngineCleanup(long tenantId, long jobId, String outcome) {
        FileDeletionJob job = getJob(tenantId, jobId);
        String normalized = normalizeCleanupOutcome(outcome);
        repository.updateEngineCleanup(tenantId, jobId, normalized);
        if ("FAILED".equals(normalized)) {
            repository.scheduleRetry(tenantId, jobId, clock.instant().plusSeconds(60));
        } else if (job.readyForFinalDelete() || ("COMPLETED".equals(normalized)
                && "COMPLETED".equals(job.storageCleanupStatus()))) {
            repository.transitionJob(tenantId, jobId, job.status(), "DELETING", null, null);
        }
        return getJob(tenantId, jobId);
    }

    /** 对象存储清理状态（storage_cleanup_status）。 */
    public FileDeletionJob acknowledgeStorageCleanup(long tenantId, long jobId, String outcome) {
        FileDeletionJob job = getJob(tenantId, jobId);
        String normalized = normalizeCleanupOutcome(outcome);
        repository.updateStorageCleanup(tenantId, jobId, normalized);
        if ("FAILED".equals(normalized)) {
            repository.scheduleRetry(tenantId, jobId, clock.instant().plusSeconds(60));
        } else if ("COMPLETED".equals(normalized)
                && "COMPLETED".equals(job.engineCleanupStatus())) {
            repository.transitionJob(tenantId, jobId, job.status(), "DELETING", null, null);
        }
        return getJob(tenantId, jobId);
    }

    /**
     * 最终删除（DELETING → DELETED）：**必须** Python 清理 ACK 与对象存储清理均 COMPLETED
     * （CONTRACT-011 §12.9），否则 409 FILE_DELETION_NOT_ACKNOWLEDGED。
     */
    public FileRecord completeDeletion(long tenantId, long fileId, long jobId) {
        FileRecord file = getFile(tenantId, fileId);
        if (!"DELETING".equals(file.status())) {
            throw new PlatformException(ErrorCode.FILE_STATE_CONFLICT, 409,
                    "File is not DELETING.");
        }
        FileDeletionJob job = getJob(tenantId, jobId);
        if (!job.readyForFinalDelete()) {
            throw new PlatformException(ErrorCode.FILE_DELETION_NOT_ACKNOWLEDGED, 409,
                    "File deletion requires engine and storage cleanup ACK.");
        }
        if (repository.markFileDeleted(tenantId, fileId, file.rowVersion()) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "File version does not match.");
        }
        repository.transitionJob(tenantId, jobId, job.status(), "COMPLETED", null, null);
        return getFile(tenantId, fileId);
    }

    public FileDeletionJob getJob(long tenantId, long jobId) {
        return repository.findDeletionJob(tenantId, jobId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Deletion job not found."));
    }

    public List<FileDeletionJob> listJobsByFile(long tenantId, long fileId) {
        return repository.listDeletionJobsByFile(tenantId, fileId);
    }

    // -------------------------------------------------------------- helpers

    private static boolean blockedByRetention(FileRecord file, Instant now) {
        if (file.legalHold()) {
            return true;
        }
        return file.retentionUntil() != null && file.retentionUntil().isAfter(now);
    }

    private static String normalizeCleanupOutcome(String outcome) {
        String normalized = outcome == null ? "" : outcome.trim().toUpperCase();
        if (!FileDeletionJob.CLEANUP_STATUSES.contains(normalized)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "outcome must be PENDING/IN_PROGRESS/COMPLETED/FAILED.");
        }
        return normalized;
    }
}