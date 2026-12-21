package com.example.platform.task.domain.runtime;

import java.util.Objects;

/**
 * 状态映射（唯一真源：contracts/state/state-projection.yaml {@code projectionMapping}）。
 *
 * <p>⚠️ 关键语义（DEC-API-003）：
 * <ul>
 *   <li>执行层 {@code SUCCESS} → 投影层 {@code SUCCEEDED}（非同名）；</li>
 *   <li>{@code UNKNOWN} → {@code WAITING} + waitingReason=RECONCILIATION + reconciliationRequired，
 *       <b>不得</b>折叠为 FAILED；</li>
 *   <li>{@code WAITING_APPROVAL} → {@code WAITING} + waitingReason=APPROVAL；</li>
 *   <li>{@code CANCEL_REQUESTED} 只表取消意图，不得映射为 CANCELED。</li>
 * </ul>
 */
public final class ProjectionMapping {

    public static final String WAITING_APPROVAL = "APPROVAL";
    public static final String WAITING_RECONCILIATION = "RECONCILIATION";

    private ProjectionMapping() {
    }

    public static ProjectionTarget map(ExecutionStatus execution) {
        Objects.requireNonNull(execution, "execution");
        return switch (execution) {
            case ACCEPTED -> new ProjectionTarget(TaskStatus.ACCEPTED, RunStatus.ACCEPTED, null, false);
            case QUEUED -> new ProjectionTarget(TaskStatus.QUEUED, RunStatus.QUEUED, null, false);
            case RUNNING -> new ProjectionTarget(TaskStatus.RUNNING, RunStatus.RUNNING, null, false);
            case WAITING -> new ProjectionTarget(TaskStatus.WAITING, RunStatus.WAITING, null, false);
            case WAITING_APPROVAL -> new ProjectionTarget(
                    TaskStatus.WAITING, RunStatus.WAITING, WAITING_APPROVAL, false);
            case CANCEL_REQUESTED -> new ProjectionTarget(
                    TaskStatus.CANCEL_REQUESTED, RunStatus.CANCEL_REQUESTED, null, false);
            case SUCCESS -> new ProjectionTarget(TaskStatus.SUCCEEDED, RunStatus.SUCCEEDED, null, false);
            case FAILED -> new ProjectionTarget(TaskStatus.FAILED, RunStatus.FAILED, null, false);
            case CANCELED -> new ProjectionTarget(TaskStatus.CANCELED, RunStatus.CANCELED, null, false);
            case UNKNOWN -> new ProjectionTarget(
                    TaskStatus.WAITING, RunStatus.WAITING, WAITING_RECONCILIATION, true);
            case TIMED_OUT -> new ProjectionTarget(TaskStatus.TIMED_OUT, RunStatus.TIMED_OUT, null, false);
        };
    }

    /** 投影层 Run 状态 → Task 投影状态（同名集合，任务聚合见 DB-007 §17）。 */
    public static TaskStatus toTaskStatus(RunStatus runStatus) {
        Objects.requireNonNull(runStatus, "runStatus");
        return switch (runStatus) {
            case ACCEPTED -> TaskStatus.ACCEPTED;
            case QUEUED -> TaskStatus.QUEUED;
            case RUNNING -> TaskStatus.RUNNING;
            case WAITING -> TaskStatus.WAITING;
            case SUCCEEDED -> TaskStatus.SUCCEEDED;
            case FAILED -> TaskStatus.FAILED;
            case CANCEL_REQUESTED -> TaskStatus.CANCEL_REQUESTED;
            case CANCELED -> TaskStatus.CANCELED;
            case TIMED_OUT -> TaskStatus.TIMED_OUT;
            case REJECTED -> TaskStatus.REJECTED;
        };
    }
}