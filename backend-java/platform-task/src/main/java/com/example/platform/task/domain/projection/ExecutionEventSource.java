package com.example.platform.task.domain.projection;

import java.util.List;

/**
 * 执行事件源端口（domain 定义；infrastructure 调 Python internal API 实现）。
 *
 * <p>依据：CONTRACT-008 §16（持久事件续传）/ API契约 §2
 * （{@code GET /internal/v1/executions/{runId}/events}；Java 代理不改 eventId/type/payload 语义）。
 */
public interface ExecutionEventSource {

    /**
     * 读取执行持久事件（按 eventSeq 升序；cursor 为空 = 从头重放）。
     *
     * @param tenantId     租户（服务身份绑定，不接受客户端自报）
     * @param runId        Run 标识（Python 侧按 platform_run_id 查找 execution）
     * @param lastEventSeq 游标（Last-Event-ID 对应的 eventSeq；null = 从头）
     * @param limit        最大事件数
     * @return 事件集合；执行不存在时返回 empty 结果
     * @throws com.example.platform.common.error.PlatformException
     *         410 过期游标 / 422 未来或非法游标 / 404 执行不存在 / 503 上游不可用
     */
    EventBatch fetch(long tenantId, long runId, Long lastEventSeq, int limit);

    /** 事件批次。 */
    record EventBatch(long lastEventSequence, List<ExecutionEvent> events, boolean more) {
        public static EventBatch empty() {
            return new EventBatch(0L, List.of(), false);
        }
    }

    /** 单条执行事件（Java 代理原样透传 eventId/type/payload 语义）。 */
    record ExecutionEvent(long eventId, long eventSeq, String eventType, String schemaVersion,
                          String payloadJson, String occurredAt) {
    }
}