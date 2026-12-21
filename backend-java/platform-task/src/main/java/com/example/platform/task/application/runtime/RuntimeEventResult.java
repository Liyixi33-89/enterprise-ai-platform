package com.example.platform.task.application.runtime;

import com.example.platform.task.domain.runtime.ProcessOutcome;

/**
 * 运行期事件登记与处理结果（internal-v1.yaml /runtime-events 回执）。
 *
 * @param eventId 事件 ID
 * @param created true = 本次新登记；false = 事件 ID 已存在（幂等重投）
 * @param outcome 处理结果（PROCESSED / IGNORED / RETRY_WAIT / DEAD）
 */
public record RuntimeEventResult(String eventId, boolean created, ProcessOutcome outcome) {

    public String outcomeName() {
        return outcome == null ? null : outcome.name();
    }
}