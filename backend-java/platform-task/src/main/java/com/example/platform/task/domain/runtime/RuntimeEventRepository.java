package com.example.platform.task.domain.runtime;

import java.util.UUID;

/**
 * 运行期事件登记端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>依据：internal-v1.yaml {@code POST /internal/v1/runtime-events}「幂等登记；MQ 不可用时可作为
 * 受控补报」；PRD-06 AGENT-REQ-089「事实上报」。
 *
 * <p>⚠️ 幂等：eventId → message_id（platform_inbox 唯一约束），重复登记不报错（返回已有记录）。
 */
public interface RuntimeEventRepository {

    /**
     * 幂等登记运行期事件到 platform_inbox。
     *
     * @return true = 新登记；false = 已存在（幂等重复）
     */
    boolean registerOnce(RuntimeEventInsertion insertion);

    /** 是否已登记（按 message_id）。 */
    boolean exists(UUID messageId);

    /** 登记参数。 */
    record RuntimeEventInsertion(
            UUID messageId,
            long tenantId,
            String messageType,
            String schemaVersion,
            String producer,
            String payloadJson,
            String payloadHash) {
    }
}