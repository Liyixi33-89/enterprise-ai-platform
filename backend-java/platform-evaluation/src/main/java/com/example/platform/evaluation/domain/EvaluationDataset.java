package com.example.platform.evaluation.domain;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.time.Instant;
import java.util.Set;

/**
 * 评测数据集（DB-008 §14；表 {@code ai_evaluation_dataset}；M7.1；CONTRACT-014 §5）。
 *
 * <p>⚠️ 不可变性（CONTRACT-014 §5.5）：已发布版本不得原地修改样本；
 * 变更必须创建新版本（code + version 唯一）。
 *
 * <p>状态：DRAFT → ACTIVE → ARCHIVED → DELETING → DELETED。
 */
public record EvaluationDataset(
        long id,
        long tenantId,
        String code,
        int version,
        String sampleObjectRef,
        String sourcePolicyJson,
        String aclPolicyJson,
        String hash,
        String status,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> STATUSES =
            Set.of("DRAFT", "ACTIVE", "ARCHIVED", "DELETING", "DELETED");

    public static void validateForCreate(String code, String hash) {
        if (code == null || code.isBlank() || code.length() > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "code is required (max 100).");
        }
        if (hash == null || !hash.matches("^[0-9a-f]{64}$")) {
            throw new PlatformException(ErrorCode.EVAL_DATASET_SCHEMA_INVALID, 422,
                    "hash must be 64 lowercase hex.");
        }
    }
}