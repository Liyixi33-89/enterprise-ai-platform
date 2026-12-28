package com.example.platform.knowledge.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.knowledge.domain.KnowledgeBase;
import com.example.platform.knowledge.domain.KnowledgeRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 知识库元数据管理用例（DB-005 §5 / API契约 §2；M4.1）。
 *
 * <p>规则：
 * <ul>
 *   <li>创建默认 ACTIVE（知识库可立即接收文档）；同租户 code 唯一（409）；</li>
 *   <li>profile_version / profile_hash 必填（DB-005 AC-003/AC-004）；</li>
 *   <li>停用：ACTIVE → DISABLED（DB-005 §5）；不支持物理删除（生命周期由 DELETE 流程管理）；</li>
 *   <li>激活 Generation 采用 CAS（generation_revision，DB-005 §10.5）：匹配才更新 +1；</li>
 *   <li>⚠️ 不创建跨库外键：active_generation_id 是 Python {@code rag_generation} 弱引用。</li>
 * </ul>
 */
public class KnowledgeBaseService {

    private final KnowledgeRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public KnowledgeBaseService(KnowledgeRepository repository, IdGenerator idGenerator,
                                Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** 创建知识库命令。 */
    public record CreateKbCommand(String code, String name, String description,
                                  String profileVersion, String profileHash,
                                  String metadataJson) {
    }

    public KnowledgeBase create(long tenantId, CreateKbCommand command) {
        KnowledgeBase.validateForCreate(command.code(), command.name(),
                command.profileVersion(), command.profileHash());
        if (repository.findKnowledgeBaseByCode(tenantId, command.code().trim()).isPresent()) {
            throw new PlatformException(ErrorCode.KB_CODE_CONFLICT, 409,
                    "Knowledge base code already exists.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        KnowledgeBase kb = new KnowledgeBase(
                id, tenantId, command.code().trim(), command.name().trim(), command.description(),
                command.profileVersion().trim(), command.profileHash().trim(), null, "ACTIVE",
                0L, defaultJson(command.metadataJson()), now, now, 0L);
        repository.insertKnowledgeBase(kb);
        return repository.findKnowledgeBase(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Knowledge base was not persisted."));
    }

    public KnowledgeBase get(long tenantId, long kbId) {
        return repository.findKnowledgeBase(tenantId, kbId)
                .orElseThrow(() -> new PlatformException(ErrorCode.KB_NOT_FOUND, 404,
                        "Knowledge base not found."));
    }

    public List<KnowledgeBase> list(long tenantId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        return repository.listKnowledgeBases(tenantId, safeSize, (safePage - 1) * safeSize);
    }

    public long count(long tenantId) {
        return repository.countKnowledgeBases(tenantId);
    }

    /** 停用（ACTIVE → DISABLED）。 */
    public KnowledgeBase disable(long tenantId, long kbId, long expectedRowVersion) {
        KnowledgeBase kb = get(tenantId, kbId);
        if (kb.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Knowledge base version does not match.");
        }
        if (!"ACTIVE".equals(kb.status()) && !"BUILDING".equals(kb.status())) {
            throw new PlatformException(ErrorCode.KB_STATE_CONFLICT, 409,
                    "Knowledge base cannot be disabled in status " + kb.status());
        }
        int updated = repository.updateKnowledgeBaseStatus(tenantId, kbId, "DISABLED",
                expectedRowVersion);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Knowledge base version does not match.");
        }
        return get(tenantId, kbId);
    }

    /**
     * 激活 Generation（DB-005 §10.5 CAS；generationId 为 Python {@code rag_generation.id}）。
     *
     * <p>⚠️ 本方法只做 Java 元数据指针更新；Python 检索侧投影由 ActivateGeneration 命令驱动
     * （激活协议 10 步见 DB-005 §10.4 / DEC-RAG-019）。
     */
    public KnowledgeBase activateGeneration(long tenantId, long kbId, String generationId,
                                            long expectedRevision) {
        KnowledgeBase kb = get(tenantId, kbId);
        if (generationId == null || generationId.isBlank() || generationId.length() > 128) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "generationId is required (max 128).");
        }
        if (!"ACTIVE".equals(kb.status()) && !"BUILDING".equals(kb.status())) {
            throw new PlatformException(ErrorCode.KB_STATE_CONFLICT, 409,
                    "Knowledge base status does not allow activation: " + kb.status());
        }
        if (kb.generationRevision() != expectedRevision) {
            throw new PlatformException(ErrorCode.KB_GENERATION_REVISION_MISMATCH, 412,
                    "Knowledge base generation revision does not match.");
        }
        int updated = repository.activateGeneration(tenantId, kbId, generationId,
                expectedRevision);
        if (updated == 0) {
            throw new PlatformException(ErrorCode.KB_GENERATION_REVISION_MISMATCH, 412,
                    "Knowledge base generation revision does not match.");
        }
        return get(tenantId, kbId);
    }

    private static String defaultJson(String raw) {
        return raw == null || raw.isBlank() ? "{}" : raw;
    }
}