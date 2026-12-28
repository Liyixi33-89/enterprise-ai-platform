package com.example.platform.knowledge.domain;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.time.Instant;
import java.util.Set;

/**
 * 知识库主实体（DB-005 §5；表 {@code ai_knowledge_base}；M4.1）。
 *
 * <p>状态机：ACTIVE ↔ BUILDING → DISABLED → DELETING → DELETED。
 * {@code active_generation_id} 是指向 Python {@code rag_generation} 的**弱引用**（不建跨库外键）。
 * {@code generation_revision} 单调递增（激活 CAS 的乐观锁版本）。
 *
 * <p>⚠️ Java 管元数据/权限/生命周期；Python 管构建与检索（DB-005 §2）。
 */
public record KnowledgeBase(
        long id,
        long tenantId,
        String code,
        String name,
        String description,
        String profileVersion,
        String profileHash,
        String activeGenerationId,
        String status,
        long generationRevision,
        String metadataJson,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> STATUSES =
            Set.of("ACTIVE", "BUILDING", "DISABLED", "DELETING", "DELETED");

    public static void validateForCreate(String code, String name, String profileVersion,
                                         String profileHash) {
        if (code == null || code.isBlank() || code.length() > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "code is required (max 100).");
        }
        if (name == null || name.isBlank() || name.length() > 200) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "name is required (max 200).");
        }
        if (profileVersion == null || profileVersion.isBlank() || profileVersion.length() > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "profileVersion is required (max 100).");
        }
        if (profileHash == null || !profileHash.matches("^[0-9a-f]{64}$")) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "profileHash must be 64 lowercase hex characters.");
        }
    }
}