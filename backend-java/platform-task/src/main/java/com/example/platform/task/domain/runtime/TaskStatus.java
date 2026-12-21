package com.example.platform.task.domain.runtime;

import java.util.Optional;

/**
 * Task 投影层状态（12 态；真源：contracts/state/task-state.schema.json / DEC-API-003）。
 */
public enum TaskStatus {
    CREATED,
    QUEUED,
    DISPATCHING,
    ACCEPTED,
    RUNNING,
    WAITING,
    CANCEL_REQUESTED,
    SUCCEEDED,
    FAILED,
    CANCELED,
    TIMED_OUT,
    REJECTED;

    public static Optional<TaskStatus> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (TaskStatus s : values()) {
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