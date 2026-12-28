package com.example.platform.knowledge.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.knowledge.application.DocumentService;
import com.example.platform.knowledge.application.KnowledgeBaseService;
import com.example.platform.knowledge.domain.DocumentRecord;
import com.example.platform.knowledge.domain.KnowledgeBase;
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
 * 知识库管理 API（API契约 §2「POST/GET /api/v1/knowledge-bases」；DB-005；M4.1）。
 *
 * <p>权限：knowledge_base:view / knowledge_base:create / knowledge_base:update /
 * knowledge_base:disable（种子已有）。租户取自已认证主体。
 *
 * <p>⚠️ active_generation_id 为弱引用（Python rag_generation）；本 Controller 不做构建与检索。
 */
@RestController
@RequestMapping("/api/v1/knowledge-bases")
public class KnowledgeBaseController {

    private final KnowledgeBaseService kbService;
    private final DocumentService documentService;

    public KnowledgeBaseController(KnowledgeBaseService kbService, DocumentService documentService) {
        this.kbService = kbService;
        this.documentService = documentService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('knowledge_base:view')")
    public ApiResponse<Map<String, Object>> list(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = kbService.list(tenantId, page, size).stream()
                .map(KnowledgeBaseController::kbView).toList();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("total", kbService.count(tenantId));
        data.put("page", page);
        data.put("size", size);
        return ApiResponse.of(data);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('knowledge_base:create')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @Valid @RequestBody CreateKbRequest request) {
        KnowledgeBase created = kbService.create(actor().tenantId(),
                new KnowledgeBaseService.CreateKbCommand(request.code(), request.name(),
                        request.description(), request.profileVersion(), request.profileHash(),
                        request.metadata()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(kbView(created)));
    }

    @GetMapping("/{kbId}")
    @PreAuthorize("hasAuthority('knowledge_base:view')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> get(@PathVariable("kbId") long kbId) {
        KnowledgeBase kb = kbService.get(actor().tenantId(), kbId);
        return ResponseEntity.ok().header("ETag", "\"" + kb.rowVersion() + "\"")
                .body(ApiResponse.of(kbView(kb)));
    }

    @PostMapping("/{kbId}/disable")
    @PreAuthorize("hasAuthority('knowledge_base:disable')")
    public ApiResponse<Map<String, Object>> disable(
            @PathVariable("kbId") long kbId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        KnowledgeBase kb = kbService.disable(actor().tenantId(), kbId, expected);
        return ApiResponse.of(kbView(kb));
    }

    /**
     * 激活 Generation（generation_revision CAS；DB-005 §10.5）。
     * 请求体携带 generationId 与 expectedGenerationRevision。
     */
    @PostMapping("/{kbId}/active-generation")
    @PreAuthorize("hasAuthority('knowledge_base:update')")
    public ApiResponse<Map<String, Object>> activateGeneration(
            @PathVariable("kbId") long kbId,
            @Valid @RequestBody ActivateGenerationRequest request) {
        KnowledgeBase kb = kbService.activateGeneration(actor().tenantId(), kbId,
                request.generationId(), request.expectedGenerationRevision());
        return ApiResponse.of(kbView(kb));
    }

    // ---------------------------------------------------------------- documents

    @GetMapping("/{kbId}/documents")
    @PreAuthorize("hasAuthority('document:view')")
    public ApiResponse<Map<String, Object>> listDocuments(
            @PathVariable("kbId") long kbId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = documentService.listDocuments(tenantId, kbId, page, size)
                .stream().map(KnowledgeBaseController::documentView).toList();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("total", documentService.countDocuments(tenantId, kbId));
        data.put("page", page);
        data.put("size", size);
        return ApiResponse.of(data);
    }

    @PostMapping("/{kbId}/documents")
    @PreAuthorize("hasAuthority('document:upload')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createDocument(
            @PathVariable("kbId") long kbId,
            @Valid @RequestBody CreateDocumentRequest request) {
        DocumentRecord document = documentService.createDocument(actor().tenantId(), kbId,
                new DocumentService.CreateDocumentCommand(request.name(), request.description(),
                        request.metadata()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(documentView(document)));
    }

    // ---------------------------------------------------------------- helpers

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

    private static Map<String, Object> kbView(KnowledgeBase kb) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("kbId", String.valueOf(kb.id()));
        view.put("code", kb.code());
        view.put("name", kb.name());
        view.put("description", kb.description());
        view.put("profileVersion", kb.profileVersion());
        view.put("profileHash", kb.profileHash());
        view.put("activeGenerationId", kb.activeGenerationId());
        view.put("status", kb.status());
        view.put("generationRevision", kb.generationRevision());
        view.put("rowVersion", kb.rowVersion());
        return view;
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

    /** 创建知识库请求体。 */
    public record CreateKbRequest(
            @NotBlank String code,
            @NotBlank String name,
            String description,
            @NotBlank String profileVersion,
            @NotBlank String profileHash,
            String metadata) {
    }

    /** 激活 Generation 请求体。 */
    public record ActivateGenerationRequest(
            @NotBlank String generationId,
            long expectedGenerationRevision) {
    }

    /** 创建文档请求体。 */
    public record CreateDocumentRequest(
            @NotBlank String name,
            String description,
            String metadata) {
    }
}