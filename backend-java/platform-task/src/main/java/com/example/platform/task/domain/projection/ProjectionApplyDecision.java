package com.example.platform.task.domain.projection;

import com.example.platform.task.domain.runtime.ProjectionMapping;
import com.example.platform.task.domain.runtime.RunStatus;
import com.example.platform.task.domain.runtime.TaskStatus;

/**
 * 纯领域判定：给定当前投影与一条候选事件描述，计算「应该如何处理」。
 *
 * <p>规则真源（CONTRACT-008 §8.4 / §8.5 / §7.6 / DEC-API-003）：
 * <ul>
 *   <li>{@code incoming.seq <= current.lastSeq} → {@link Outcome#STALE_IGNORED}（重复/旧事件不覆盖）；</li>
 *   <li>{@code incoming.seq > current.lastSeq + 1} → {@link Outcome#GAP_DEFERRED}（缺口，不推进状态，需对账）；</li>
 *   <li>终态保护：当前为终态且新状态不同 → {@link Outcome#TERMINAL_IGNORED}；</li>
 *   <li>正常推进 → {@link Outcome#APPLIED}。</li>
 * </ul>
 */
public final class ProjectionApplyDecision {

    public static final String REASON_SEQUENCE_GAP = "EVENT_SEQUENCE_GAP";
    public static final String WAITING_RECONCILIATION = ProjectionMapping.WAITING_RECONCILIATION;

    /** 当前投影的最小判定视图。 */
    public record Current(String status, Long lastEventSequence, Long pendingGapSequence) {
    }

    /** 候选事件（已通过 Schema 校验）。 */
    public record Incoming(long eventSeq, String eventId, RunStatus status, String waitingReason,
                           String errorCode, boolean reconciliationRequired,
                           Long executionId, java.time.Instant occurredAt) {
    }

    /** 判定结果。 */
    public record Decision(Outcome outcome, String waitingReason, String reconciliationReason,
                           boolean reconciliationRequired, Long pendingGapSequence) {
    }

    public enum Outcome {
        APPLIED,
        STALE_IGNORED,
        GAP_DEFERRED,
        TERMINAL_IGNORED
    }

    private ProjectionApplyDecision() {
    }

    public static Decision decide(Current current, Incoming incoming) {
        long lastSeq = current.lastEventSequence() == null ? 0L : current.lastEventSequence();

        // 1) 重复 / 旧事件：不覆盖
        if (incoming.eventSeq() <= lastSeq) {
            return new Decision(Outcome.STALE_IGNORED, null, null, false, current.pendingGapSequence());
        }
        // 2) 缺口：暂缓增量推进，记录待补序号（不跳过缺失事件盲目更新）
        if (incoming.eventSeq() > lastSeq + 1) {
            Long gap = current.pendingGapSequence() == null
                    ? incoming.eventSeq()
                    : Math.min(current.pendingGapSequence(), incoming.eventSeq());
            return new Decision(Outcome.GAP_DEFERRED, null, REASON_SEQUENCE_GAP, true, gap);
        }
        // 3) 终态保护：已确认终态不能被不同状态覆盖
        RunStatus currentStatus = RunStatus.fromCode(current.status()).orElse(null);
        if (currentStatus != null && currentStatus.terminal() && currentStatus != incoming.status()) {
            return new Decision(Outcome.TERMINAL_IGNORED, null, null, false,
                    current.pendingGapSequence());
        }
        // 4) 正常推进（seq == lastSeq + 1）
        String waitingReason = incoming.status() == RunStatus.WAITING
                ? normalizeWaitingReason(incoming.waitingReason(), incoming.reconciliationRequired())
                : null;
        boolean reconciliation = incoming.reconciliationRequired()
                || (incoming.status() == RunStatus.WAITING && WAITING_RECONCILIATION.equals(waitingReason));
        String reconciliationReason = reconciliation
                ? (incoming.errorCode() == null || incoming.errorCode().isBlank()
                    ? "EXECUTION_UNKNOWN" : incoming.errorCode())
                : null;
        Long pendingGap = current.pendingGapSequence();
        if (pendingGap != null && incoming.eventSeq() >= pendingGap) {
            pendingGap = null;
        }
        if (pendingGap != null) {
            // 仍有缺口未补齐：状态可推进但必须保持核验标记，直到缺口事件到达
            reconciliation = true;
            if (reconciliationReason == null || reconciliationReason.isBlank()) {
                reconciliationReason = REASON_SEQUENCE_GAP;
            }
        }
        return new Decision(Outcome.APPLIED, waitingReason, reconciliationReason, reconciliation, pendingGap);
    }

    /** Task 投影状态（同名映射，见 ProjectionMapping.toTaskStatus）。 */
    public static TaskStatus taskStatusFor(RunStatus runStatus) {
        return ProjectionMapping.toTaskStatus(runStatus);
    }

    private static String normalizeWaitingReason(String waitingReason, boolean reconciliationRequired) {
        if (waitingReason != null && !waitingReason.isBlank()) {
            return waitingReason;
        }
        return reconciliationRequired ? WAITING_RECONCILIATION : null;
    }
}