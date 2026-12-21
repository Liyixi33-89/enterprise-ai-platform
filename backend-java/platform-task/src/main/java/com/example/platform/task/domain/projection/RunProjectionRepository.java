package com.example.platform.task.domain.projection;

import java.time.Instant;
import java.util.Optional;

/**
 * Run 状态投影仓储端口（domain 定义；infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：task 模块拥有 platform_run / platform_run_projection / platform_task
 * （ARCH-002 §7.2）。依据：CONTRACT-008 §8（状态投影契约）；DB-007 §10。
 */
public interface RunProjectionRepository {

    /** 读取 Run 基本信息（含绑定 taskId 与 manifestHash）。 */
    Optional<RunRef> findRun(long tenantId, long runId);

    /** 行锁读取 Run（串行化同一 Run 的投影更新）。 */
    Optional<RunRef> lockRun(long tenantId, long runId);

    /** 行锁读取投影（不存在返回 empty）。 */
    Optional<RunProjection> lockProjection(long tenantId, long runId);

    /** 插入初始投影（last_event_sequence = 0）。 */
    void insertProjection(RunProjection projection);

    /** 更新投影字段（row_version + 1）。 */
    void updateProjection(RunProjection projection);

    /** 行锁读取 Task（用于投影写入与终态保护判断）。 */
    Optional<TaskRef> lockTask(long tenantId, long taskId);

    /** 读取 Task（只读绑定校验）。 */
    Optional<TaskRef> findTask(long tenantId, long taskId);

    /** 同步 Task 投影状态。 */
    void updateTaskStatus(long tenantId, long taskId, String status);

    /** 列出 Task 下全部 Run 的投影状态（多 Run 聚合用；无投影的 Run 返回 null 状态）。 */
    java.util.List<TaskStatusAggregation.RunState> listRunStatesByTask(long tenantId, long taskId);

    /** platform_run 行（投影绑定校验用）。 */
    record RunRef(long id, long tenantId, Long taskId, String manifestHash) {
    }

    /** platform_run_projection 行。 */
    record RunProjection(
            long id,
            long tenantId,
            long runId,
            String status,
            Integer progressPercent,
            String currentStage,
            String statusMessage,
            String lastEventId,
            Long lastEventSequence,
            String waitingReason,
            String errorCode,
            boolean reconciliationRequired,
            String reconciliationReason,
            Long pendingGapSequence,
            Long currentExecutionId,
            Instant sourceUpdatedAt,
            Instant projectedAt,
            long rowVersion) {
    }

    /** platform_task 行（仅需 id/status）。 */
    record TaskRef(long id, String status) {
    }
}