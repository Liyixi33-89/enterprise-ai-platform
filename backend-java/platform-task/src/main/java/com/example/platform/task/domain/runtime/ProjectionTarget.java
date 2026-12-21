package com.example.platform.task.domain.runtime;

/**
 * 执行层到投影层的映射结果（contracts/state/state-projection.yaml 单条映射）。
 *
 * @param taskStatus            Task 投影状态
 * @param runStatus             Run 投影状态
 * @param waitingReason         status=WAITING 时的等待原因（可空）
 * @param reconciliationRequired 是否需要核验（UNKNOWN → true，不得折叠为 FAILED）
 */
public record ProjectionTarget(
        TaskStatus taskStatus,
        RunStatus runStatus,
        String waitingReason,
        boolean reconciliationRequired) {
}