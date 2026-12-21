package com.example.platform.common.inbox;

import java.util.Optional;
import java.util.UUID;

/**
 * Java Inbox 端口（common 契约；由基础设施组件 {@code platform-inbox} 实现，bootstrap 装配）。
 *
 * <p>设计依据：
 * <ul>
 *   <li>ARCH-002 §7.2：{@code platform_inbox} 由基础设施组件唯一维护，<b>不归任何业务模块</b>，
 *       业务模块经 {@code InboxPort} 写入，禁止直接操作表；</li>
 *   <li>ARCH-005 §3.1/§3.2：Inbox 归属消费方；物理表由平台 Inbox 基础设施组件维护；</li>
 *   <li>DB-011 §10：Inbox 幂等键 = {@code platform_inbox.message_id}（唯一约束），
 *       消费状态 RECEIVED / PROCESSING / PROCESSED / RETRY_WAIT / DEAD / IGNORED。</li>
 * </ul>
 *
 * <p>与 {@code common.audit.AuditSink} 同模式：端口放 common 以避免业务模块反向依赖基础设施。
 */
public interface InboxPort {

    /**
     * 幂等登记（{@code INSERT ... ON CONFLICT DO NOTHING} 语义）。
     *
     * @return true = 新登记；false = message_id 已存在（幂等重复）
     */
    boolean registerOnce(InboxInsertion insertion);

    /** 按 tenant + message_id 读取 Inbox 记录（消费状态判断）。 */
    Optional<InboxRecord> findByMessageId(long tenantId, UUID messageId);

    /**
     * 更新消费状态（仅 status / error_code / error_message / processed_at / retry_count）。
     *
     * @param status 允许值：RECEIVED / PROCESSING / PROCESSED / RETRY_WAIT / DEAD / IGNORED
     */
    void updateStatus(long tenantId, UUID messageId, String status, String errorCode,
                      String errorMessage);

    /**
     * 列出待消费/待重试记录（RECEIVED / RETRY_WAIT，按接收时间升序）。
     *
     * <p>⚠️ 供内部重试调度扫描（跨租户内部状态索引）；业务读取仍须带 tenant_id。
     */
    java.util.List<PendingInbox> listPending(int limit);

    /** 登记参数。 */
    record InboxInsertion(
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

    /** 待消费/待重试记录（含 payload，供重试调度重投）。 */
    record PendingInbox(
            UUID messageId,
            long tenantId,
            String messageType,
            String schemaVersion,
            String producer,
            String payloadJson,
            String payloadHash,
            String status,
            int retryCount) {
    }
}