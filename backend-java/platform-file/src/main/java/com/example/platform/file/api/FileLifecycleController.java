package com.example.platform.file.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.file.application.FileLifecycleService;
import com.example.platform.file.domain.FileDeletionJob;
import com.example.platform.file.domain.FileRecord;
import com.example.platform.file.domain.StoragePolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文件保留与删除政策 API（DB-012 / CONTRACT-011 / PRD-17；M6.2）。
 *
 * <p>权限：retention:view / retention:manage（AUTH-SPEC-001 §14.7；retention:manage 为 CRITICAL）。
 *
 * <p>⚠️ 删除必须走 DELETING（立即撤权）→ 清理 ACK → DELETED；法律保留/保留期阻断 409。
 */
@RestController
@RequestMapping("/api/v1")
public class FileLifecycleController {

    private final FileLifecycleService service;

    public FileLifecycleController(FileLifecycleService service) {
        this.service = service;
    }

    // ------------------------------------------------------- storage policy

    @GetMapping("/storage-policies")
    @PreAuthorize("hasAuthority('retention:view')")
    public ApiResponse<List<Map<String, Object>>> listPolicies() {
        return ApiResponse.of(service.listPolicies(actor().tenantId()).stream()
                .map(FileLifecycleController::policyView).toList());
    }

    @PostMapping("/storage-policies")
    @PreAuthorize("hasAuthority('retention:manage')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createPolicy(
            @Valid @RequestBody CreatePolicyRequest request) {
        StoragePolicy policy = service.createPolicy(actor().tenantId(),
                new FileLifecycleService.CreatePolicyCommand(request.policyCode(),
                        request.policyName(), request.fileCategory(), request.retentionDays(),
                        request.legalHoldAllowed(), request.encryptionRequired(),
                        request.malwareScanRequired(), request.maxFileSize(),
                        request.storageClass()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(policyView(policy)));
    }

    // ------------------------------------------------------------- file

    @PostMapping("/files")
    @PreAuthorize("hasAuthority('retention:manage')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> registerFile(
            @Valid @RequestBody RegisterFileRequest request) {
        FileRecord file = service.registerFile(actor().tenantId(),
                new FileLifecycleService.RegisterFileCommand(request.fileCode(), request.fileName(),
                        request.fileCategory(), request.ownerUserId(),
                        Long.parseLong(request.storagePolicyId())));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(fileView(file)));
    }

    @GetMapping("/files/{fileId}")
    @PreAuthorize("hasAuthority('retention:view')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getFile(
            @PathVariable("fileId") long fileId) {
        FileRecord file = service.getFile(actor().tenantId(), fileId);
        return ResponseEntity.ok().header("ETag", "\"" + file.rowVersion() + "\"")
                .body(ApiResponse.of(fileView(file)));
    }

    @PostMapping("/files/{fileId}/legal-hold")
    @PreAuthorize("hasAuthority('retention:manage')")
    public ApiResponse<Map<String, Object>> setLegalHold(
            @PathVariable("fileId") long fileId,
            @RequestBody LegalHoldRequest request,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        FileRecord file = service.setLegalHold(actor().tenantId(), fileId, request.legalHold(),
                expected);
        return ApiResponse.of(fileView(file));
    }

    @PostMapping("/files/{fileId}/delete")
    @PreAuthorize("hasAuthority('retention:manage')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> requestDeletion(
            @PathVariable("fileId") long fileId,
            @RequestBody(required = false) DeletionRequest request,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        DeletionRequest body = request == null ? new DeletionRequest(null, null) : request;
        FileDeletionJob job = service.requestDeletion(actor().tenantId(), fileId,
                new FileLifecycleService.RequestDeletionCommand(body.deletionType(), body.reason(),
                        actor().userId(), expected));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(jobView(job)));
    }

    @GetMapping("/files/{fileId}/deletion-jobs")
    @PreAuthorize("hasAuthority('retention:view')")
    public ApiResponse<List<Map<String, Object>>> listJobs(
            @PathVariable("fileId") long fileId) {
        return ApiResponse.of(service.listJobsByFile(actor().tenantId(), fileId).stream()
                .map(FileLifecycleController::jobView).toList());
    }

    /** Python 清理 ACK（engine_cleanup_status）。 */
    @PostMapping("/files/{fileId}/deletion-jobs/{jobId}/engine-ack")
    @PreAuthorize("hasAuthority('retention:manage')")
    public ApiResponse<Map<String, Object>> engineAck(
            @PathVariable("fileId") long fileId,
            @PathVariable("jobId") long jobId,
            @RequestBody CleanupAckRequest request) {
        del(fileId);
        FileDeletionJob job = service.acknowledgeEngineCleanup(actor().tenantId(), jobId,
                request.outcome());
        return ApiResponse.of(jobView(job));
    }

    /** 对象存储清理确认（storage_cleanup_status）。 */
    @PostMapping("/files/{fileId}/deletion-jobs/{jobId}/storage-ack")
    @PreAuthorize("hasAuthority('retention:manage')")
    public ApiResponse<Map<String, Object>> storageAck(
            @PathVariable("fileId") long fileId,
            @PathVariable("jobId") long jobId,
            @RequestBody CleanupAckRequest request) {
        del(fileId);
        FileDeletionJob job = service.acknowledgeStorageCleanup(actor().tenantId(), jobId,
                request.outcome());
        return ApiResponse.of(jobView(job));
    }

    /** 最终删除（DELETING → DELETED）：必须两侧清理均 COMPLETED。 */
    @PostMapping("/files/{fileId}/deletion-jobs/{jobId}/complete")
    @PreAuthorize("hasAuthority('retention:manage')")
    public ApiResponse<Map<String, Object>> completeDeletion(
            @PathVariable("fileId") long fileId,
            @PathVariable("jobId") long jobId) {
        return ApiResponse.of(fileView(service.completeDeletion(actor().tenantId(), fileId, jobId)));
    }

    @GetMapping("/files/retention-expired")
    @PreAuthorize("hasAuthority('retention:view')")
    public ApiResponse<List<Map<String, Object>>> retentionExpired(
            @RequestParam(name = "limit", defaultValue = "50") int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return ApiResponse.of(service.listRetentionExpired(actor().tenantId(), safeLimit).stream()
                .map(FileLifecycleController::fileView).toList());
    }

    // -------------------------------------------------------------- helpers

    private void del(long fileId) {
        // 校验文件存在且属于当前租户（避免跨租户引用删除任务）
        service.getFile(actor().tenantId(), fileId);
    }

    private static long requireRowVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_PRECONDITION_REQUIRED, 428,
                    "If-Match header is required.");
        }
        String raw = ifMatch.trim();
        if (raw.startsWith("W/")) {
            raw = raw.substring(2);
        }
        if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length() >= 2) {
            raw = raw.substring(1, raw.length() - 1);
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "If-Match must be a row version.");
        }
    }

    private static AuthenticatedActor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    private static Map<String, Object> policyView(StoragePolicy p) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("policyId", String.valueOf(p.id()));
        view.put("policyCode", p.policyCode());
        view.put("policyName", p.policyName());
        view.put("fileCategory", p.fileCategory());
        view.put("retentionDays", p.retentionDays());
        view.put("legalHoldAllowed", p.legalHoldAllowed());
        view.put("encryptionRequired", p.encryptionRequired());
        view.put("malwareScanRequired", p.malwareScanRequired());
        view.put("enabled", p.enabled());
        return view;
    }

    private static Map<String, Object> fileView(FileRecord f) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("fileId", String.valueOf(f.id()));
        view.put("fileCode", f.fileCode());
        view.put("fileName", f.fileName());
        view.put("fileCategory", f.fileCategory());
        view.put("storagePolicyId", String.valueOf(f.storagePolicyId()));
        view.put("status", f.status());
        view.put("legalHold", f.legalHold());
        view.put("retentionUntil", f.retentionUntil() == null ? null
                : f.retentionUntil().toString());
        view.put("deletedAt", f.deletedAt() == null ? null : f.deletedAt().toString());
        view.put("rowVersion", f.rowVersion());
        return view;
    }

    private static Map<String, Object> jobView(FileDeletionJob j) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("jobId", String.valueOf(j.id()));
        view.put("fileId", String.valueOf(j.fileId()));
        view.put("deletionType", j.deletionType());
        view.put("status", j.status());
        view.put("engineCleanupStatus", j.engineCleanupStatus());
        view.put("storageCleanupStatus", j.storageCleanupStatus());
        view.put("retryCount", j.retryCount());
        view.put("lastErrorCode", j.lastErrorCode());
        view.put("requestedAt", j.requestedAt() == null ? null : j.requestedAt().toString());
        view.put("completedAt", j.completedAt() == null ? null : j.completedAt().toString());
        return view;
    }

    // ------------------------------------------------------------- request DTOs

    /** 存储策略创建请求。 */
    public record CreatePolicyRequest(
            @NotBlank String policyCode,
            @NotBlank String policyName,
            @NotBlank String fileCategory,
            Integer retentionDays,
            Boolean legalHoldAllowed,
            Boolean encryptionRequired,
            Boolean malwareScanRequired,
            Long maxFileSize,
            String storageClass) {
    }

    /** 文件登记请求。 */
    public record RegisterFileRequest(
            @NotBlank String fileCode,
            @NotBlank String fileName,
            @NotBlank String fileCategory,
            Long ownerUserId,
            @NotBlank String storagePolicyId) {
    }

    /** 法律保留请求。 */
    public record LegalHoldRequest(boolean legalHold) {
    }

    /** 删除请求（deletionType/reason 可空）。 */
    public record DeletionRequest(String deletionType, String reason) {
    }

    /** 清理 ACK 请求（PENDING/IN_PROGRESS/COMPLETED/FAILED）。 */
    public record CleanupAckRequest(@NotBlank String outcome) {
    }
}