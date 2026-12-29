package com.example.platform.file.infrastructure;

import com.example.platform.file.domain.FileDeletionJob;
import com.example.platform.file.domain.FileRecord;
import com.example.platform.file.domain.FileRepository;
import com.example.platform.file.domain.StoragePolicy;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * FileRepository 的 MyBatis 实现（infrastructure 层；M6.2）。
 */
public class FileRepositoryAdapter implements FileRepository {

    private final FileMapper mapper;

    public FileRepositoryAdapter(FileMapper mapper) {
        this.mapper = mapper;
    }

    // ------------------------------------------------------- storage policy

    @Override
    public long insertPolicy(StoragePolicy p) {
        FileMapper.PolicyRow row = new FileMapper.PolicyRow();
        row.setId(p.id());
        row.setTenantId(p.tenantId());
        row.setPolicyCode(p.policyCode());
        row.setPolicyName(p.policyName());
        row.setFileCategory(p.fileCategory());
        row.setRetentionDays(p.retentionDays());
        row.setLegalHoldAllowed(p.legalHoldAllowed());
        row.setEncryptionRequired(p.encryptionRequired());
        row.setMalwareScanRequired(p.malwareScanRequired());
        row.setMaxFileSize(p.maxFileSize());
        row.setStorageClass(p.storageClass());
        row.setEnabled(p.enabled());
        mapper.insertPolicy(row);
        return p.id();
    }

    @Override
    public Optional<StoragePolicy> findPolicy(long tenantId, long policyId) {
        return Optional.ofNullable(mapper.findPolicy(tenantId, policyId)).map(this::toPolicy);
    }

    @Override
    public Optional<StoragePolicy> findPolicyByCode(long tenantId, String policyCode) {
        return Optional.ofNullable(mapper.findPolicyByCode(tenantId, policyCode)).map(this::toPolicy);
    }

    @Override
    public List<StoragePolicy> listPolicies(long tenantId) {
        return mapper.listPolicies(tenantId).stream().map(this::toPolicy).toList();
    }

    @Override
    public int updatePolicyEnabled(long tenantId, long policyId, boolean enabled) {
        return mapper.updatePolicyEnabled(tenantId, policyId, enabled);
    }

    // ------------------------------------------------------------------- file

    @Override
    public long insertFile(FileRecord f) {
        FileMapper.FileRow row = new FileMapper.FileRow();
        row.setId(f.id());
        row.setTenantId(f.tenantId());
        row.setFileCode(f.fileCode());
        row.setFileName(f.fileName());
        row.setSourceType("PLATFORM");
        row.setFileCategory(f.fileCategory());
        row.setOwnerUserId(f.ownerUserId());
        row.setStoragePolicyId(f.storagePolicyId());
        row.setCurrentVersionId(f.currentVersionId());
        row.setStatus(f.status());
        row.setLegalHold(f.legalHold());
        row.setRetentionUntil(f.retentionUntil());
        mapper.insertFile(row);
        return f.id();
    }

    @Override
    public Optional<FileRecord> findFile(long tenantId, long fileId) {
        return Optional.ofNullable(mapper.findFile(tenantId, fileId)).map(this::toFile);
    }

    @Override
    public List<FileRecord> listFiles(long tenantId, int limit, int offset) {
        return mapper.listFiles(tenantId, limit, offset).stream().map(this::toFile).toList();
    }

    @Override
    public List<FileRecord> findRetentionExpired(long tenantId, int limit) {
        return mapper.findRetentionExpired(tenantId, Instant.now(), limit).stream()
                .map(this::toFile).toList();
    }

    @Override
    public int markFileDeleting(long tenantId, long fileId, Instant deletedAt,
                                long expectedRowVersion) {
        return mapper.markFileDeleting(tenantId, fileId, deletedAt, expectedRowVersion);
    }

    @Override
    public int markFileDeleted(long tenantId, long fileId, long expectedRowVersion) {
        return mapper.markFileDeleted(tenantId, fileId, expectedRowVersion);
    }

    @Override
    public int updateLegalHold(long tenantId, long fileId, boolean legalHold,
                               long expectedRowVersion) {
        return mapper.updateLegalHold(tenantId, fileId, legalHold, expectedRowVersion);
    }

    // ------------------------------------------------------------- deletion job

    @Override
    public long insertDeletionJob(FileDeletionJob j) {
        FileMapper.DeletionJobRow row = new FileMapper.DeletionJobRow();
        row.setId(j.id());
        row.setTenantId(j.tenantId());
        row.setFileId(j.fileId());
        row.setDeletionType(j.deletionType());
        row.setStatus(j.status());
        row.setReason(j.reason());
        row.setRequestedBy(j.requestedBy());
        row.setRequestedAt(j.requestedAt());
        row.setRetentionCheckAt(j.retentionCheckAt());
        row.setEngineCleanupStatus(j.engineCleanupStatus());
        row.setStorageCleanupStatus(j.storageCleanupStatus());
        row.setRetryCount(j.retryCount());
        row.setNextRetryAt(j.nextRetryAt());
        row.setLastErrorCode(j.lastErrorCode());
        row.setLastErrorMessage(j.lastErrorMessage());
        row.setCompletedAt(j.completedAt());
        row.setCreatedAt(j.createdAt());
        row.setUpdatedAt(j.updatedAt());
        mapper.insertDeletionJob(row);
        return j.id();
    }

    @Override
    public Optional<FileDeletionJob> findDeletionJob(long tenantId, long jobId) {
        return Optional.ofNullable(mapper.findDeletionJob(tenantId, jobId)).map(this::toJob);
    }

    @Override
    public List<FileDeletionJob> listDeletionJobsByFile(long tenantId, long fileId) {
        return mapper.listDeletionJobsByFile(tenantId, fileId).stream().map(this::toJob).toList();
    }

    @Override
    public int updateEngineCleanup(long tenantId, long jobId, String engineCleanupStatus) {
        return mapper.updateEngineCleanup(tenantId, jobId, engineCleanupStatus);
    }

    @Override
    public int updateStorageCleanup(long tenantId, long jobId, String storageCleanupStatus) {
        return mapper.updateStorageCleanup(tenantId, jobId, storageCleanupStatus);
    }

    @Override
    public int transitionJob(long tenantId, long jobId, String fromStatus, String targetStatus,
                             String lastErrorCode, String lastErrorMessage) {
        return mapper.transitionJob(tenantId, jobId, fromStatus, targetStatus, lastErrorCode,
                lastErrorMessage);
    }

    @Override
    public int scheduleRetry(long tenantId, long jobId, Instant nextRetryAt) {
        return mapper.scheduleRetry(tenantId, jobId, nextRetryAt);
    }

    // --------------------------------------------------------------- mapping

    private StoragePolicy toPolicy(FileMapper.PolicyRow r) {
        return new StoragePolicy(orZero(r.getId()), orZero(r.getTenantId()), r.getPolicyCode(),
                r.getPolicyName(), r.getFileCategory(), r.getRetentionDays(),
                Boolean.TRUE.equals(r.getLegalHoldAllowed()),
                Boolean.TRUE.equals(r.getEncryptionRequired()),
                Boolean.TRUE.equals(r.getMalwareScanRequired()), r.getMaxFileSize(),
                r.getStorageClass(), Boolean.TRUE.equals(r.getEnabled()), r.getCreatedAt(),
                r.getUpdatedAt());
    }

    private FileRecord toFile(FileMapper.FileRow r) {
        return new FileRecord(orZero(r.getId()), orZero(r.getTenantId()), r.getFileCode(),
                r.getFileName(), r.getFileCategory(), r.getOwnerUserId(),
                orZero(r.getStoragePolicyId()), r.getCurrentVersionId(), r.getStatus(),
                Boolean.TRUE.equals(r.getLegalHold()), r.getRetentionUntil(), r.getDeletedAt(),
                r.getCreatedAt(), r.getUpdatedAt(), orZero(r.getRowVersion()));
    }

    private FileDeletionJob toJob(FileMapper.DeletionJobRow r) {
        return new FileDeletionJob(orZero(r.getId()), orZero(r.getTenantId()),
                orZero(r.getFileId()), r.getDeletionType(), r.getStatus(), r.getReason(),
                r.getRequestedBy(), r.getRequestedAt(), r.getRetentionCheckAt(),
                r.getEngineCleanupStatus(), r.getStorageCleanupStatus(),
                r.getRetryCount() == null ? 0 : r.getRetryCount(), r.getNextRetryAt(),
                r.getLastErrorCode(), r.getLastErrorMessage(), r.getCompletedAt(),
                r.getCreatedAt(), r.getUpdatedAt());
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }
}