package com.example.platform.knowledge.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.knowledge.application.KnowledgeSearchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 知识库检索与检索记录 API（CONTRACT-012；DEC-RAG-020；M4.2）。
 *
 * <p>端点：
 * <ul>
 *   <li>{@code POST /api/v1/knowledge-bases/{kbId}/search}（mode: execute|test）；
 *       权限：execute → retrieval:execute，test → retrieval:test；</li>
 *   <li>{@code GET /api/v1/retrievals/{retrievalRunId}}（retrieval:view_trace）；</li>
 *   <li>{@code GET /api/v1/retrievals/{retrievalRunId}/trace}（retrieval:view_trace；分层裁剪）。</li>
 * </ul>
 *
 * <p>⚠️ 浏览器不得直连 Python 检索接口；授权上下文由服务端从 JWT 主体生成。
 * ⚠️ 不接受客户端自报 tenantId / aclSubjets / generationId（Mandatory Filter 由服务端生成）。
 */
@RestController
@RequestMapping("/api/v1")
public class RetrievalController {

    private final KnowledgeSearchService searchService;

    public RetrievalController(KnowledgeSearchService searchService) {
        this.searchService = searchService;
    }

    @PostMapping("/knowledge-bases/{kbId}/search")
    @PreAuthorize("hasAnyAuthority('retrieval:execute','retrieval:test')")
    public ApiResponse<Map<String, Object>> search(
            @PathVariable("kbId") long kbId,
            @Valid @RequestBody SearchRequest request) {
        AuthenticatedActor actor = actor();
        String mode = request.mode() == null || request.mode().isBlank() ? "execute"
                : request.mode().trim();
        if (!"execute".equals(mode) && !"test".equals(mode)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "mode must be execute or test.");
        }
        requireModePermission(mode);
        Map<String, Object> outcome = searchService.search(actor.tenantId(), kbId,
                new KnowledgeSearchService.SearchCommand(request.query(), List.copyOf(actor.roles()),
                        actor.userId(), request.topK(), request.metadataFilter(), mode));
        return ApiResponse.of(outcome);
    }

    @GetMapping("/retrievals/{retrievalRunId}")
    @PreAuthorize("hasAuthority('retrieval:view_trace')")
    public ApiResponse<Map<String, Object>> getRetrieval(
            @PathVariable("retrievalRunId") String retrievalRunId) {
        return ApiResponse.of(searchService.getRetrieval(actor().tenantId(), retrievalRunId));
    }

    @GetMapping("/retrievals/{retrievalRunId}/trace")
    @PreAuthorize("hasAuthority('retrieval:view_trace')")
    public ApiResponse<Map<String, Object>> getTrace(
            @PathVariable("retrievalRunId") String retrievalRunId) {
        Map<String, Object> record = searchService.getRetrieval(actor().tenantId(), retrievalRunId);
        // 分层裁剪（DEC-RAG-020）：服务端按权限决定填充哪些字段
        Map<String, Object> traceMetadata = new java.util.LinkedHashMap<>();
        traceMetadata.put("retrievalRunId", record.get("retrievalRunId"));
        traceMetadata.put("generation", record.get("generation"));
        traceMetadata.put("queryHash", record.get("queryHash"));
        traceMetadata.put("timings", record.get("timings"));
        traceMetadata.put("profile", record.get("profile"));
        traceMetadata.put("contextRef", record.get("contextRef"));
        traceMetadata.put("evidenceCount", record.get("evidenceIds") == null ? 0
                : ((List<?>) record.get("evidenceIds")).size());
        Map<String, Object> view = new java.util.LinkedHashMap<>();
        view.put("traceMetadata", traceMetadata);
        view.put("status", record.get("status"));
        return ApiResponse.of(view);
    }

    // ---------------------------------------------------------------- helpers

    private static void requireModePermission(String mode) {
        String permission = "test".equals(mode) ? "retrieval:test" : "retrieval:execute";
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean allowed = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(permission));
        if (!allowed) {
            throw new PlatformException(ErrorCode.ACCESS_DENIED, 403,
                    "Missing permission: " + permission);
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

    /** 检索请求体（不含 tenantId / aclSubjects / generationId：由服务端生成）。 */
    public record SearchRequest(
            @NotBlank String query,
            Integer topK,
            Map<String, Object> metadataFilter,
            String mode) {
    }
}