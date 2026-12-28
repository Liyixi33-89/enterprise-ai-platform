package com.example.platform.knowledge.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.knowledge.application.DocumentService;
import com.example.platform.knowledge.domain.DocumentRecord;
import com.example.platform.knowledge.domain.DocumentVersion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文档管理 API（API契约 §2「GET /api/v1/documents/{id}」；DB-005 §6/§7/§12；M4.1）。
 *
 * <p>端点：
 * <ul>
 *   <li>{@code GET /api/v1/documents/{documentId}}；</li>
 *   <li>{@code POST /api/v1/documents/{documentId}/versions}（新增不可变版本）；</li>
 *   <li>{@code GET /api/v1/documents/{documentId}/versions}；</li>
 *   <li>{@code POST /api/v1/documents/{documentId}/versions/{versionId}/scan-pending}；</li>
 *   <li>{@code POST /api/v1/documents/{documentId}/versions/{versionId}/processed}（Python 回写）；</li>
 *   <li>{@code DELETE 语义用 POST /api/v1/documents/{documentId}/delete}（先撤权 → DELETING）；</li>
 *   <li>{@code POST /api/v1/documents/{documentId}/delete-ack}（Python ACK → DELETED）。</li>
 * </ul>
 *
 * <p>⚠️ 删除必须先 DELETING（立即撤权）再等 Python ACK，禁止直接物理删除行（DB-005 §12）。
 */
@RestController
@RequestMapping("/api/v1/documents")
public class DocumentController {

    private final DocumentService service;

    public DocumentController(DocumentService service) {
        this.service = service;
    }

    @GetMapping("/{documentId}")
    @PreAuthorize("hasAuthority('document:view')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> get(
            @PathVariable("documentId") long documentId) {
        DocumentRecord document = service.getDocument(actor().tenantId(), documentId);
        return ResponseEntity.ok().header("ETag", "\"" + document.rowVersion() + "\"")
                .body(ApiResponse.of(documentView(document)));
    }

    @GetMapping("/{documentId}/versions")
    @PreAuthorize("hasAuthority('document:view')")
    public ApiResponse<List<Map<String, Object>>> listVersions(
            @PathVariable("documentId") long documentId) {
        List<Map<String, Object>> items = service.listVersions(actor().tenantId(), documentId)
                .stream().map(DocumentController::versionView).toList();
        return ApiResponse.of(items);
    }

    @PostMapping("/{documentId}/versions")
    @PreAuthorize("hasAuthority('document:update')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createVersion(
            @PathVariable("documentId") long documentId,
            @Valid @RequestBody CreateVersionRequest request) {
        DocumentVersion version = service.createVersion(actor().tenantId(), documentId,
                new DocumentService.CreateVersionCommand(request.objectKey(), request.sha256(),
                        request.fileSize(), request.mime(), request.originalFilename(),
                        request.metadata()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(versionView(version)));
    }

    @PostMapping("/{documentId}/versions/{versionId}/scan-pending")
    @PreAuthorize("hasAuthority('document:reprocess')")
    public ApiResponse<Map<String, Object>> markScanPending(
            @PathVariable("documentId") long documentId,
            @PathVariable("versionId") long versionId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        DocumentVersion version = requireOwnedVersion(documentId, versionId);
        return ApiResponse.of(versionView(
                service.markScanPending(actor().tenantId(), version.id(), expected)));
    }

    @PostMapping("/{documentId}/versions/{versionId}/processed")
    @PreAuthorize("hasAuthority('document:reprocess')")
    public ApiResponse<Map<String, Object>> markProcessed(
            @PathVariable("documentId") long documentId,
            @PathVariable("versionId") long versionId,
            @Valid @RequestBody ProcessedRequest request) {
        DocumentVersion version = requireOwnedVersion(documentId, versionId);
        DocumentVersion processed = service.markProcessed(actor().tenantId(), version.id(),
                request.outcome(), request.failureCode(), request.failureMessage(),
                request.processingManifestHash());
        return ApiResponse.of(versionView(processed));
    }

    @PostMapping("/{documentId}/delete")
    @PreAuthorize("hasAuthority('document:delete')")
    public ApiResponse<Map<String, Object>> beginDelete(
            @PathVariable("documentId") long documentId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        DocumentRecord document = service.beginDelete(actor().tenantId(), documentId, expected);
        return ApiResponse.of(documentView(document));
    }

    @PostMapping("/{documentId}/delete-ack")
    @PreAuthorize("hasAuthority('document:delete')")
    public ApiResponse<Map<String, Object>> completeDelete(
            @PathVariable("documentId") long documentId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        DocumentRecord document = service.completeDeleteAck(actor().tenantId(), documentId,
                expected);
        return ApiResponse.of(documentView(document));
    }

    // ---------------------------------------------------------------- helpers

    private DocumentVersion requireOwnedVersion(long documentId, long versionId) {
        DocumentVersion version = service.getVersion(actor().tenantId(), versionId);
        if (version.documentId() != documentId) {
            throw new PlatformException(ErrorCode.KB_DOCUMENT_VERSION_NOT_FOUND, 404,
                    "Document version not found.");
        }
        return version;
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

    private static Map<String, Object> documentView(DocumentRecord doc) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("documentId", String.valueOf(doc.id()));
        view.put("kbId", String.valueOf(doc.kbId()));
        view.put("name", doc.name());
        view.put("description", doc.description());
        view.put("activeVersionId", doc.activeVersionId() == null ? null
                : String.valueOf(doc.activeVersionId()));
        view.put("status", doc.status());
        view.put("deletedAt", doc.deletedAt() == null ? null : doc.deletedAt().toString());
        view.put("rowVersion", doc.rowVersion());
        return view;
    }

    private static Map<String, Object> versionView(DocumentVersion v) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("versionId", String.valueOf(v.id()));
        view.put("documentId", String.valueOf(v.documentId()));
        view.put("version", v.version());
        view.put("objectKey", v.objectKey());
        view.put("sha256", v.sha256());
        view.put("fileSize", v.fileSize());
        view.put("mime", v.mime());
        view.put("originalFilename", v.originalFilename());
        view.put("status", v.status());
        view.put("failureCode", v.failureCode());
        view.put("failureMessage", v.failureMessage());
        view.put("processingManifestHash", v.processingManifestHash());
        view.put("processedAt", v.processedAt() == null ? null : v.processedAt().toString());
        view.put("rowVersion", v.rowVersion());
        return view;
    }

    /** 新增文档版本请求体。 */
    public record CreateVersionRequest(
            @NotBlank String objectKey,
            @NotBlank String sha256,
            @Min(1) long fileSize,
            @NotBlank String mime,
            @NotBlank String originalFilename,
            String metadata) {
    }

    /** Python 处理结果回写请求体。 */
    public record ProcessedRequest(
            @NotBlank String outcome,
            String failureCode,
            String failureMessage,
            String processingManifestHash) {
    }
}