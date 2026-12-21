package com.example.platform.task.domain.runtime;

import java.util.Optional;

/**
 * Execution 执行层状态（11 态；真源：database/ai_engine_db/ddl/01_engine_core.sql
 * {@code ck_engine_execution_status}；DEC-API-003 §2.1）。
 *
 * <p>⚠️ 执行层用 {@code SUCCESS}，投影层用 {@code SUCCEEDED}（故意不同名）。
 */
public enum ExecutionStatus {
    ACCEPTED,
    QUEUED,
    RUNNING,
    WAITING,
    WAITING_APPROVAL,
    CANCEL_REQUESTED,
    SUCCESS,
    FAILED,
    CANCELED,
    UNKNOWN,
    TIMED_OUT;

    public static Optional<ExecutionStatus> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (ExecutionStatus s : values()) {
            if (s.name().equals(code)) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    public boolean terminal() {
        return this == SUCCESS || this == FAILED || this == CANCELED || this == TIMED_OUT;
    }
}