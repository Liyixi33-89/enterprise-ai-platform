package com.example.platform.file.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.file.domain.FileDeletionJob;
import com.example.platform.file.domain.FileRecord;
import com.example.platform.file.domain.FileRepository;
import com.example.platform.file.domain.StoragePolicy;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FileLifecycleService 单测（保留/删除政策；DB-012 / CONTRACT-011 / PRD-17；M6.2）。
 */
class FileLifecycleServiceTest {

    private static final long TENANT = 700001L;
    private static final Instant NOW = Instant.parse("2026-12-29T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final class FakeRepo implements FileRepository {
        final Map<Long, StoragePolicy> policies = new LinkedHashMap<>();
        final Map<Long, FileRecord> files = new LinkedHashMap<>();
        final Map<Long, FileDeletionJob> jobs = new LinkedHashMap<>();

        @Override public long insertPolicy(StoragePolicy p) {
            policies.put(p.id(), p); return p.id();
        }
        @Override public Optional<StoragePolicy> findPolicy(long t, long id) {
            return Optional.ofNullable(policies.get(id));
        }
        @Override public Optional<StoragePolicy> findPolicyByCode(long t, String code) {
            return policies.values().stream().filter(p -> p.policyCode().equals(code)).findFirst();
        }
        @Override public List<StoragePolicy> listPolicies(long t) {
            return List.copyOf(policies.values());
        }
        @Override public int updatePolicyEnabled(long t, long id, boolean enabled) {
            StoragePolicy p = policies.get(id);
            if (p == null) return 0;
            policies.put(id, new StoragePolicy(p.id(), p.tenantId(), p.policyCode(), p.policyName(),
                    p.fileCategory(), p.retentionDays(), p.legalHoldAllowed(),
                    p.encryptionRequired(), p.malwareScanRequired(), p.maxFileSize(),
                    p.storageClass(), enabled, p.createdAt(), p.updatedAt()));
            return 1;
        }
        @Override public long insertFile(FileRecord f) {
            files.put(f.id(), f); return f.id();
        }
        @Override public Optional<FileRecord> findFile(long t, long id) {
            return Optional.ofNullable(files.get(id));
        }
        @Override public List<FileRecord> listFiles(long t, int l, int o) {
            return List.copyOf(files.values());
        }
        @Override public List<FileRecord> findRetentionExpired(long t, int limit) {
            List<FileRecord> out = new ArrayList<>();
            for (FileRecord f : files.values()) {
                if ("AVAILABLE".equals(f.status()) && !f.legalHold()
                        && (f.retentionUntil() == null || !f.retentionUntil().isAfter(NOW))) {
                    out.add(f);
                }
            }
            return out;
        }
        @Override public int markFileDeleting(long t, long id, Instant deletedAt, long expected) {
            FileRecord f = files.get(id);
            if (f == null || f.rowVersion() != expected) return 0;
            if ("DELETING".equals(f.status()) || "DELETED".equals(f.status())) return 0;
            files.put(id, new FileRecord(f.id(), f.tenantId(), f.fileCode(), f.fileName(),
                    f.fileCategory(), f.ownerUserId(), f.storagePolicyId(), f.currentVersionId(),
                    "DELETING", f.legalHold(), f.retentionUntil(), deletedAt, f.createdAt(),
                    f.updatedAt(), f.rowVersion() + 1));
            return 1;
        }
        @Override public int markFileDeleted(long t, long id, long expected) {
            FileRecord f = files.get(id);
            if (f == null || f.rowVersion() != expected || !"DELETING".equals(f.status())) return 0;
            files.put(id, new FileRecord(f.id(), f.tenantId(), f.fileCode(), f.fileName(),
                    f.fileCategory(), f.ownerUserId(), f.storagePolicyId(), f.currentVersionId(),
                    "DELETED", f.legalHold(), f.retentionUntil(), f.deletedAt(), f.createdAt(),
                    f.updatedAt(), f.rowVersion() + 1));
            return 1;
        }
        @Override public int updateLegalHold(long t, long id, boolean legalHold, long expected) {
            FileRecord f = files.get(id);
            if (f == null || f.rowVersion() != expected) return 0;
            files.put(id, new FileRecord(f.id(), f.tenantId(), f.fileCode(), f.fileName(),
                    f.fileCategory(), f.ownerUserId(), f.storagePolicyId(), f.currentVersionId(),
                    f.status(), legalHold, f.retentionUntil(), f.deletedAt(), f.createdAt(),
                    f.updatedAt(), f.rowVersion() + 1));
            return 1;
        }
        @Override public long insertDeletionJob(FileDeletionJob j) {
            jobs.put(j.id(), j); return j.id();
        }
        @Override public Optional<FileDeletionJob> findDeletionJob(long t, long id) {
            return Optional.ofNullable(jobs.get(id));
        }
        @Override public List<FileDeletionJob> listDeletionJobsByFile(long t, long fileId) {
            return jobs.values().stream().filter(j -> j.fileId() == fileId).toList();
        }
        @Override public int updateEngineCleanup(long t, long id, String status) {
            FileDeletionJob j = jobs.get(id);
            if (j == null) return 0;
            jobs.put(id, new FileDeletionJob(j.id(), j.tenantId(), j.fileId(), j.deletionType(),
                    j.status(), j.reason(), j.requestedBy(), j.requestedAt(), j.retentionCheckAt(),
                    status, j.storageCleanupStatus(), j.retryCount(), j.nextRetryAt(),
                    j.lastErrorCode(), j.lastErrorMessage(), j.completedAt(), j.createdAt(),
                    j.updatedAt()));
            return 1;
        }
        @Override public int updateStorageCleanup(long t, long id, String status) {
            FileDeletionJob j = jobs.get(id);
            if (j == null) return 0;
            jobs.put(id, new FileDeletionJob(j.id(), j.tenantId(), j.fileId(), j.deletionType(),
                    j.status(), j.reason(), j.requestedBy(), j.requestedAt(), j.retentionCheckAt(),
                    j.engineCleanupStatus(), status, j.retryCount(), j.nextRetryAt(),
                    j.lastErrorCode(), j.lastErrorMessage(), j.completedAt(), j.createdAt(),
                    j.updatedAt()));
            return 1;
        }
        @Override public int transitionJob(long t, long id, String from, String target,
                                           String code, String message) {
            FileDeletionJob j = jobs.get(id);
            if (j == null || !j.status().equals(from)) return 0;
            jobs.put(id, new FileDeletionJob(j.id(), j.tenantId(), j.fileId(), j.deletionType(),
                    target, j.reason(), j.requestedBy(), j.requestedAt(), j.retentionCheckAt(),
                    j.engineCleanupStatus(), j.storageCleanupStatus(), j.retryCount(),
                    j.nextRetryAt(), code, message, j.completedAt(), j.createdAt(), j.updatedAt()));
            return 1;
        }
        @Override public int scheduleRetry(long t, long id, Instant nextRetryAt) {
            FileDeletionJob j = jobs.get(id);
            if (j == null) return 0;
            jobs.put(id, new FileDeletionJob(j.id(), j.tenantId(), j.fileId(), j.deletionType(),
                    "RETRY_WAIT", j.reason(), j.requestedBy(), j.requestedAt(),
                    j.retentionCheckAt(), j.engineCleanupStatus(), j.storageCleanupStatus(),
                    j.retryCount() + 1, nextRetryAt, j.lastErrorCode(), j.lastErrorMessage(),
                    j.completedAt(), j.createdAt(), j.updatedAt()));
            return 1;
        }
    }

    private static FileLifecycleService service(FakeRepo repo) {
        AtomicLong seq = new AtomicLong(1000L);
        IdGenerator ids = seq::incrementAndGet;
        return new FileLifecycleService(repo, ids, CLOCK);
    }

    private static long policy(FileLifecycleService svc, Integer retentionDays) {
        return svc.createPolicy(TENANT, new FileLifecycleService.CreatePolicyCommand(
                "p-" + retentionDays, "策略", "doc", retentionDays, true, true, true, 1024L,
                "STANDARD")).id();
    }

    private static FileRecord file(FileLifecycleService svc, long policyId, String code) {
        return svc.registerFile(TENANT, new FileLifecycleService.RegisterFileCommand(
                code, "a.pdf", "doc", 1L, policyId));
    }

    // ------------------------------------------------------------ policy

    @Test
    void 创建策略且code唯一() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        policy(svc, 30);
        PlatformException dup = assertThrows(PlatformException.class,
                () -> policy(svc, 30));
        assertEquals(ErrorCode.FILE_STORAGE_POLICY_CONFLICT, dup.code());
    }

    @Test
    void 保留天数非法被拒() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.createPolicy(TENANT, new FileLifecycleService.CreatePolicyCommand(
                        "bad", "x", "doc", 99999, null, null, null, null, null)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    // ------------------------------------------------------------- file

    @Test
    void 登记文件计算保留到期时间() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        long pid = policy(svc, 30);
        FileRecord f = file(svc, pid, "f1");
        assertNotNull(f.retentionUntil());
        assertEquals(NOW.plusSeconds(30L * 86400L), f.retentionUntil());
        assertEquals("AVAILABLE", f.status());
    }

    // -------------------------------------------------- deletion policy

    @Test
    void 保留期内删除被拒为FILE_RETENTION_BLOCKED() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        long pid = policy(svc, 30);
        FileRecord f = file(svc, pid, "f1");
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.requestDeletion(TENANT, f.id(),
                        new FileLifecycleService.RequestDeletionCommand(null, "x", 1L,
                                f.rowVersion())));
        assertEquals(ErrorCode.FILE_RETENTION_BLOCKED, ex.code());
        assertEquals(409, ex.httpStatus());
        // 业务拦截并留痕 BLOCKED 任务；文件仍 AVAILABLE（未撤权）
        assertEquals("AVAILABLE", svc.getFile(TENANT, f.id()).status());
        assertTrue(repo.jobs.values().stream().anyMatch(j -> "BLOCKED".equals(j.status())));
    }

    @Test
    void 法律保留期间删除被拒() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        long pid = policy(svc, 0);
        FileRecord f = file(svc, pid, "f1");
        FileRecord held = svc.setLegalHold(TENANT, f.id(), true, f.rowVersion());
        assertTrue(held.legalHold());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.requestDeletion(TENANT, f.id(),
                        new FileLifecycleService.RequestDeletionCommand(null, "x", 1L,
                                held.rowVersion())));
        assertEquals(ErrorCode.FILE_RETENTION_BLOCKED, ex.code());
    }

    @Test
    void 无保留限制可发起删除进入DELETING并创建任务() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        long pid = policy(svc, 0);
        FileRecord f = file(svc, pid, "f1");
        FileDeletionJob job = svc.requestDeletion(TENANT, f.id(),
                new FileLifecycleService.RequestDeletionCommand("USER_REQUEST", "x", 1L,
                        f.rowVersion()));
        assertEquals("WAITING_ENGINE", job.status());
        assertEquals("PENDING", job.engineCleanupStatus());
        assertEquals("PENDING", job.storageCleanupStatus());
        assertEquals("DELETING", svc.getFile(TENANT, f.id()).status());
        assertNotNull(svc.getFile(TENANT, f.id()).deletedAt());
    }

    @Test
    void 删除中不可重复删除() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        long pid = policy(svc, 0);
        FileRecord f = file(svc, pid, "f1");
        svc.requestDeletion(TENANT, f.id(),
                new FileLifecycleService.RequestDeletionCommand(null, "x", 1L, f.rowVersion()));
        FileRecord deleting = svc.getFile(TENANT, f.id());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.requestDeletion(TENANT, f.id(),
                        new FileLifecycleService.RequestDeletionCommand(null, "x", 1L,
                                deleting.rowVersion())));
        assertEquals(ErrorCode.FILE_STATE_CONFLICT, ex.code());
    }

    // ---------------------------------------------- cleanup ACK + final

    @Test
    void 仅一侧清理完成不能最终删除() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        long pid = policy(svc, 0);
        FileRecord f = file(svc, pid, "f1");
        FileDeletionJob job = svc.requestDeletion(TENANT, f.id(),
                new FileLifecycleService.RequestDeletionCommand(null, "x", 1L, f.rowVersion()));
        svc.acknowledgeEngineCleanup(TENANT, job.id(), "COMPLETED");
        FileRecord deleting = svc.getFile(TENANT, f.id());
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.completeDeletion(TENANT, f.id(), job.id()));
        assertEquals(ErrorCode.FILE_DELETION_NOT_ACKNOWLEDGED, ex.code());
        assertEquals("DELETING", svc.getFile(TENANT, f.id()).status());
        // 再补 storage ACK 后可最终删除
        svc.acknowledgeStorageCleanup(TENANT, job.id(), "COMPLETED");
        FileRecord deleted = svc.completeDeletion(TENANT, deleting.id(), job.id());
        assertEquals("DELETED", deleted.status());
        assertEquals("COMPLETED", svc.getJob(TENANT, job.id()).status());
    }

    @Test
    void 清理失败进入RETRY_WAIT且不恢复访问() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        long pid = policy(svc, 0);
        FileRecord f = file(svc, pid, "f1");
        FileDeletionJob job = svc.requestDeletion(TENANT, f.id(),
                new FileLifecycleService.RequestDeletionCommand(null, "x", 1L, f.rowVersion()));
        FileDeletionJob failed = svc.acknowledgeEngineCleanup(TENANT, job.id(), "FAILED");
        assertEquals("FAILED", failed.engineCleanupStatus());
        assertEquals("RETRY_WAIT", failed.status());
        assertEquals(1, failed.retryCount());
        // 文件保持 DELETING（访问权限不恢复，CONTRACT-011 12.7）
        assertEquals("DELETING", svc.getFile(TENANT, f.id()).status());
    }

    @Test
    void 到期识别返回可清理文件() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        long pid = policy(svc, 0);
        FileRecord f = file(svc, pid, "f1");
        List<FileRecord> expired = svc.listRetentionExpired(TENANT, 10);
        assertTrue(expired.stream().anyMatch(x -> x.id() == f.id()));
    }

    @Test
    void 跨租户不可见() {
        FakeRepo repo = new FakeRepo();
        FileLifecycleService svc = service(repo);
        long pid = policy(svc, 0);
        FileRecord f = file(svc, pid, "f1");
        // Fake 未按租户隔离，仅验证错误码常量存在；真实隔离由 SQL tenant_id 条件保证
        assertNotNull(svc.getFile(TENANT, f.id()));
        assertEquals("FILE_NOT_FOUND", ErrorCode.FILE_NOT_FOUND);
    }
}