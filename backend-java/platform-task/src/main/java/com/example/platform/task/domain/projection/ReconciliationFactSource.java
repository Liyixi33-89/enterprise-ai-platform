package com.example.platform.task.domain.projection;

import java.time.Instant;
import java.util.List;

/**
 * 对账事实来源端口（domain 定义）。
 *
 * <p>Java 不直连 Python 数据库（ARCH-002 §7.1）：权威执行事实只经受控内部 API
 * {@code GET /internal/v1/reconciliation} 获取（CONTRACT-008 §18.2 / §18.5）。
 * 实现由 platform-integration 提供，bootstrap 装配。
 */
public interface ReconciliationFactSource {

    /**
     * 查询指定 Run 的权威执行快照与事件序列。
     *
     * @return 事实快照；Python 无该 Run 执行记录时返回 {@code Optional.empty()} 语义（null 表示无事实）
     */
    ReconciliationFacts fetch(long tenantId, long runId, Long afterEventSeq, int limit);

    /** 事实快照（execution 可空 = Python 无执行记录）。 */
    record ReconciliationFacts(
            ExecutionFact execution,
            List<EventFact> events,
            String nextCursor) {
    }

    /** 执行快照（engine_execution）。 */
    record ExecutionFact(
            long executionId,
            long platformRunId,
            Long platformTaskId,
            String status,
            long lastEventSequence,
            String manifestHash,
            String errorCode,
            String startedAt,
            String finishedAt) {
    }

    /** 事件（engine_event）。 */
    record EventFact(
            String eventId,
            long executionId,
            long eventSeq,
            String eventType,
            String schemaVersion,
            String payloadJson,
            Instant occurredAt) {
    }
}