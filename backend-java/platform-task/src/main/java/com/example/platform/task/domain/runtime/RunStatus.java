package com.example.platform.task.domain.runtime;

import java.util.Optional;

/**
 * Run 业务状态（投影层，10 态；真源：contracts/state/run-state.schema.json / DEC-API-003）。
 *
 * <p>⚠️ 不含 {@code SUCCESS}（执行层值）；{@code CANCEL_REQUESTED} 是控制意图非终态。
 */
public enum RunStatus {
    ACCEPTED,
    QUEUED,
    RUNNING,
    WAITING,
    SUCCEEDED,
    FAILED,
    CANCEL_REQUESTED,
    CANCELED,
    TIMED_OUT,
    REJECTED;

    public static Optional<RunStatus> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (RunStatus s : values()) {
            if (s.name().equals(code)) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    public boolean terminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELED
                || this == TIMED_OUT || this == REJECTED;
    }
}