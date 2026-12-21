package com.example.platform.task.domain.runtime;

import java.util.Optional;
import java.util.UUID;

/**
 * 运行期事件登记端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>依据：internal-v1.yaml {@code POST /internal/v1/runtime-events}「幂等登记；MQ 不可用时可作为
 * 受控补报」；PRD-06 AGENT-REQ-089「事实上报」；DB-011 §10（Inbox 消费状态与幂等）。
 *
 * <p>⚠️ 幂等：eventId → message_id（platform_inbox 唯一约束）；所有访问带 tenant_id。
 */
public interface RuntimeEventRepository {

    /**
     * 幂等登记运行期事件到 platform_inbox。
     *
     * @return true = 新登记；false = 已存在（幂等重复）
     */
    boolean registerOnce(RuntimeEventInsertion insertion);

    /** 是否已登记（按 tenant + message_id）。 */
    boolean exists(long tenantId, UUID messageId);

    /** 读取 Inbox 记录（消费状态判断：PROCESSED/IGNORED 幂等跳过，RETRY_WAIT 允许重投重处理）。 */
    Optional<InboxRecord> findByMessageId(long tenantId, UUID messageId);

    /** 更新 Inbox 消费状态（只更新 status/error_code/error_message/processed_at/retry_count）。 */
    void updateStatus(long tenantId, UUID messageId, String status, String errorCode,
                      String errorMessage);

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

    /** platform_inbox 记录视图。 */
    record InboxRecord(
            UUID messageId,
            long tenantId,
            String messageType,
            String schemaVersion,
            String producer,
            String payloadHash,
            String status,
            int retryCount) {
    }
}