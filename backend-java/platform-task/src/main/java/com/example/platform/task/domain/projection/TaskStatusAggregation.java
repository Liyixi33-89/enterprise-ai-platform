package com.example.platform.task.domain.projection;

import com.example.platform.task.domain.runtime.ProjectionMapping;
import com.example.platform.task.domain.runtime.RunStatus;
import com.example.platform.task.domain.runtime.TaskStatus;

import java.util.List;

/**
 * 多 Run 的 Task 状态聚合（DB-007 §17；contracts/state/state-projection.yaml {@code aggregateRules}）。
 *
 * <p>优先级从高到低（首次命中生效，对齐 aggregateRules.precedence）：
 * <ol>
 *   <li>任一 Run 需核验（UNKNOWN 语义）→ {@code WAITING}（不得宣告终态）；</li>
 *   <li>任一 Run 为 {@code CANCEL_REQUESTED} → {@code CANCEL_REQUESTED}；</li>
 *   <li>任一 Run 为 {@code RUNNING}（或等待审批的活跃执行）→ {@code RUNNING}；</li>
 *   <li>全部 Run 为 {@code SUCCEEDED} → {@code SUCCEEDED}；</li>
 *   <li>任一 Run 为 {@code FAILED} 且无活跃执行 → {@code FAILED}；</li>
 *   <li>全部 Run 为 {@code CANCELED} → {@code CANCELED}；</li>
 *   <li>全部 Run 为 {@code TIMED_OUT} → {@code TIMED_OUT}；</li>
 *   <li>其余情形：{@code REJECTED}（全部拒绝）/ 等待 {@code WAITING} / 首个终态。</li>
 * </ol>
 *
 * <p>单 Run 时退化为同名映射（与 {@link ProjectionMapping#toTaskStatus} 一致）。
 */
public final class TaskStatusAggregation {

    /** Run 投影快照（仅聚合所需字段）。 */
    public record RunState(String status, boolean reconciliationRequired, String waitingReason) {
    }

    private TaskStatusAggregation() {
    }

    public static TaskStatus aggregate(List<RunState> runs) {
        if (runs == null || runs.isEmpty()) {
            return TaskStatus.CREATED;
        }
        // 1) 任一需核验 → WAITING（UNKNOWN 不得折叠为 FAILED）
        if (runs.stream().anyMatch(RunState::reconciliationRequired)) {
            return TaskStatus.WAITING;
        }
        // 2) 任一取消意图（非终态）
        if (runs.stream().anyMatch(r -> RunStatus.CANCEL_REQUESTED.name().equals(r.status()))) {
            return TaskStatus.CANCEL_REQUESTED;
        }
        // 3) 活跃执行：RUNNING，或 WAITING 且原因=APPROVAL（执行层 WAITING_APPROVAL 折叠）
        boolean active = runs.stream().anyMatch(r ->
                RunStatus.RUNNING.name().equals(r.status())
                        || (RunStatus.WAITING.name().equals(r.status())
                        && "APPROVAL".equals(r.waitingReason())));
        if (active) {
            return TaskStatus.RUNNING;
        }
        // 4) 全部成功
        if (runs.stream().allMatch(r -> RunStatus.SUCCEEDED.name().equals(r.status()))) {
            return TaskStatus.SUCCEEDED;
        }
        // 5) 任一失败且无活跃执行
        if (runs.stream().anyMatch(r -> RunStatus.FAILED.name().equals(r.status()))) {
            return TaskStatus.FAILED;
        }
        // 6) 全部取消
        if (runs.stream().allMatch(r -> RunStatus.CANCELED.name().equals(r.status()))) {
            return TaskStatus.CANCELED;
        }
        // 7) 全部超时
        if (runs.stream().allMatch(r -> RunStatus.TIMED_OUT.name().equals(r.status()))) {
            return TaskStatus.TIMED_OUT;
        }
        // 8) 全部拒绝
        if (runs.stream().allMatch(r -> RunStatus.REJECTED.name().equals(r.status()))) {
            return TaskStatus.REJECTED;
        }
        // 9) 仍有等待（非审批原因）
        if (runs.stream().anyMatch(r -> RunStatus.WAITING.name().equals(r.status()))) {
            return TaskStatus.WAITING;
        }
        // 10) 未开始的排队/接受
        if (runs.stream().anyMatch(r -> RunStatus.QUEUED.name().equals(r.status()))) {
            return TaskStatus.QUEUED;
        }
        if (runs.stream().anyMatch(r -> RunStatus.ACCEPTED.name().equals(r.status()))) {
            return TaskStatus.ACCEPTED;
        }
        // 11) 混合终态兜底（含 SUCCEEDED 与其他终态）：按首个 Run 的状态映射
        return RunStatus.fromCode(runs.get(0).status())
                .map(ProjectionMapping::toTaskStatus)
                .orElse(TaskStatus.CREATED);
    }
}