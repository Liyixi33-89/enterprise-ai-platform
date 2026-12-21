package com.example.platform.task.domain.projection;

import java.util.List;

/**
 * 投影对账仓储端口（domain 定义；infrastructure 用 MyBatis 实现）。
 *
 * <p>依据：CONTRACT-008 §18.2「Java 定期检查有 eventSeq 缺口的执行记录」；
 * DB-007 §15.4「投影恢复」。
 */
public interface ProjectionReconciliationRepository {

    /** 列出需要核验的 Run 投影（reconciliation_required = true，按投影时间升序）。 */
    List<ReconciliationCandidate> listReconciliationRequired(long tenantId, int limit);

    /** 记录对账结果：修正核验标记/待补缺口（保留投影序号与状态）。 */
    void updateReconciliationState(long tenantId, long runId, boolean reconciliationRequired,
                                   String reconciliationReason, Long pendingGapSequence);

    /** 投影缺口/核验候选。 */
    record ReconciliationCandidate(long runId, Long taskId, String status, Long lastEventSequence,
                                  Long pendingGapSequence, String reconciliationReason,
                                  Long currentExecutionId, String manifestHash) {
    }
}