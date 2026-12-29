package com.example.platform.knowledge.application;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.knowledge.domain.DocumentRecord;
import com.example.platform.knowledge.domain.KnowledgeBase;
import com.example.platform.knowledge.domain.KnowledgeRepository;
import com.example.platform.knowledge.domain.RetrievalGateway;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 知识库检索代理（CONTRACT-012；M4.2）。
 *
 * <p>Java 是授权权威中心：
 * <ol>
 *   <li>校验知识库可见（同租户）、状态、激活代次（可检索双条件之一：Java 指针存在）；</li>
 *   <li><b>由服务端生成 Mandatory Filter 输入</b>：授权文档集合 = 该 KB 下 ACTIVE 且有
 *       activeVersionId 的文档；授权版本集合 = 对应 activeVersionId；代次 = KB.active_generation_id；
 *       epoch = 生成时间戳；</li>
 *   <li>Python 只按这些授权输入执行检索（ACL 在召回前过滤 + 输出前复查）。</li>
 * </ol>
 *
 * <p>⚠️ 空授权集合 → 403（KB_RETRIEVAL_EMPTY_AUTHORIZATION），不得退化为「仅租户过滤」。
 * 请求中的 kbId 只是「访问意图」，不是授权证明（CONTRACT-012 §5.2）。
 */
public class KnowledgeSearchService {

    private final KnowledgeRepository repository;
    private final RetrievalGateway retrievalGateway;

    public KnowledgeSearchService(KnowledgeRepository repository,
                                 RetrievalGateway retrievalGateway) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.retrievalGateway = Objects.requireNonNull(retrievalGateway, "retrievalGateway");
    }

    /** 检索请求（Java 侧入口）。 */
    public record SearchCommand(String query, List<String> roles, Long userId, Integer topK,
                               Map<String, Object> metadataFilter, String mode) {
    }

    /** 执行检索。 */
    public Map<String, Object> search(long tenantId, long kbId, SearchCommand command) {
        KnowledgeBase kb = repository.findKnowledgeBase(tenantId, kbId)
                .orElseThrow(() -> new PlatformException(ErrorCode.KB_NOT_FOUND, 404,
                        "Knowledge base not found."));
        if (!"ACTIVE".equals(kb.status()) && !"BUILDING".equals(kb.status())) {
            throw new PlatformException(ErrorCode.KB_STATE_CONFLICT, 409,
                    "Knowledge base status does not allow retrieval: " + kb.status());
        }
        String generationId = kb.activeGenerationId();
        if (generationId == null || generationId.isBlank()) {
            throw new PlatformException(ErrorCode.KB_RETRIEVAL_GENERATION_UNAVAILABLE, 409,
                    "Knowledge base has no active generation.");
        }
        // ---- Mandatory Filter 输入由服务端生成（授权文档集合）
        List<String> authorizedDocIds = new ArrayList<>();
        List<String> authorizedVersionIds = new ArrayList<>();
        for (DocumentRecord document : repository.listDocuments(tenantId, kbId, 1000, 0)) {
            if (!"ACTIVE".equals(document.status()) || document.activeVersionId() == null) {
                continue;
            }
            authorizedDocIds.add(String.valueOf(document.id()));
            authorizedVersionIds.add(String.valueOf(document.activeVersionId()));
        }
        if (authorizedDocIds.isEmpty()) {
            throw new PlatformException(ErrorCode.KB_RETRIEVAL_EMPTY_AUTHORIZATION, 403,
                    "No authorized documents for retrieval.");
        }
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("userId", command.userId() == null ? 0L : command.userId());
        request.put("roles", command.roles() == null ? List.of() : command.roles());
        request.put("knowledgeBaseId", kbId);
        request.put("generationId", generationId);
        request.put("query", command.query() == null ? "" : command.query());
        request.put("authorizedDocumentIds", authorizedDocIds);
        request.put("authorizedDocumentVersionIds", authorizedVersionIds);
        request.put("authorizationEpoch", kb.generationRevision());
        if (command.topK() != null) {
            request.put("topK", command.topK());
        }
        if (command.metadataFilter() != null) {
            request.put("metadataFilter", command.metadataFilter());
        }
        request.put("mode", command.mode() == null ? "execute" : command.mode());
        return retrievalGateway.retrieve(tenantId, request);
    }

    /** 检索记录详情（同租户校验由检索记录自身 tenant 保证）。 */
    public Map<String, Object> getRetrieval(long tenantId, String retrievalRunId) {
        if (retrievalRunId == null || retrievalRunId.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "retrievalRunId is required.");
        }
        return retrievalGateway.getRetrieval(tenantId, retrievalRunId);
    }

    /** 引用补充核验（引用仅限本次 Evidence Map）。 */
    public Map<String, Object> verifyCitations(long tenantId, String retrievalRunId,
                                               List<Map<String, Object>> citations) {
        return retrievalGateway.verifyCitations(tenantId, retrievalRunId, citations);
    }
}