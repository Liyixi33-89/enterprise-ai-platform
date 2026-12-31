package com.example.platform.evaluation.domain;

import java.time.Instant;
import java.util.Set;

/**
 * 评测任务（表 {@code ai_evaluation_job}；M7.1；CONTRACT-014 §6）。
 *
 * <p>状态投影：CREATED → VALIDATING → QUEUED → RUNNING → SUCCEEDED / PARTIAL_SUCCESS /
 * FAILED / TIMED_OUT / CANCELLED / UNKNOWN（CONTRACT-014 §6.5）。
 *
 * <p>⚠️ Java 的任务状态是**管理投影**；执行事实以 Python Execution 为准（§6.6）。
 * <p>⚠️ UNKNOWN 不得折叠 FAILED 或零费用（§6.5）。
 */
public record EvaluationJob(
        long id,
        long tenantId,
        long taskId,
        long datasetId,
        int datasetVersion,
        String configJson,
        String statusProjection,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> STATUSES = Set.of(
            "CREATED", "VALIDATING", "QUEUED", "RUNNING", "PAUSING", "PAUSED",
            "CANCELLING", "CANCELLED", "SUCCEEDED", "PARTIAL_SUCCESS", "FAILED",
            "TIMED_OUT", "UNKNOWN");
    public static final Set<String> TERMINAL_STATUSES = Set.of(
            "CANCELLED", "SUCCEEDED", "PARTIAL_SUCCESS", "FAILED", "TIMED_OUT", "UNKNOWN");

    public boolean terminal() {
        return TERMINAL_STATUSES.contains(statusProjection);
    }
}