package com.example.platform.billing.domain.usage;

import java.util.Optional;

/**
 * Usage 账本仓储端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：billing 模块拥有 ai_usage_record（ARCH-002 §7.2）。
 * 依据：CONTRACT-009 §12（Java 唯一 Usage 账本）；DB-008 §11。
 *
 * <p>⚠️ 两种去重同时存在（CONTRACT-009 §12.4）：
 * <ul>
 *   <li>eventId → platform_inbox.message_id（事件级，由 task 模块统一处理）；</li>
 *   <li>tenantId + callId + attemptNo → 账本业务幂等键；</li>
 *   <li>tenantId + sourceSystem + sourceUsageId → 来源事实级（DB uk_ai_usage_source）。</li>
 * </ul>
 */
public interface UsageLedgerRepository {

    /** 按业务幂等键（tenantId + callId + attemptNo）查找账本行。 */
    Optional<UsageLedgerEntry> findByCallAttempt(long tenantId, String callId, int attemptNo);

    /** 按来源事实（tenantId + sourceSystem + sourceUsageId）查找。 */
    Optional<UsageLedgerEntry> findBySourceUsage(long tenantId, String sourceSystem, String sourceUsageId);

    /**
     * 插入账本行。
     *
     * @return true = 新建；false = 唯一约束冲突（并发重复入账，视为幂等）
     */
    boolean insertOnce(UsageLedgerEntry entry);
}