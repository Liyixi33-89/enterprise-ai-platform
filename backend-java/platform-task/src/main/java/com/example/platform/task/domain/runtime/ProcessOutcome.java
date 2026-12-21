package com.example.platform.task.domain.runtime;

/**
 * 运行期事件处理结果（用于 Inbox 状态迁移与响应回执）。
 *
 * <p>对应 DB-011 platform_inbox.status：
 * <ul>
 *   <li>{@link #PROCESSED} / {@link #IGNORED} → PROCESSED / IGNORED；</li>
 *   <li>{@link #RETRY_WAIT} → RETRY_WAIT（如事件序号缺口，待补事件或对账）；</li>
 *   <li>{@link #DEAD} → DEAD（Schema 校验失败 / 绑定不一致 / 未知消息类型，不得静默丢弃）。</li>
 * </ul>
 */
public enum ProcessOutcome {
    /** 已应用（状态投影或账本发生写入）。 */
    PROCESSED,
    /** 已受理但无需变更（重复/旧事件/终态保护）。 */
    IGNORED,
    /** 事件序号缺口：暂缓推进，待补齐事件或对账。 */
    RETRY_WAIT,
    /** 未知事件类型：已保存并隔离，不静默丢弃。 */
    DEAD;

    /** platform_inbox.status 映射。 */
    public String inboxStatus() {
        return switch (this) {
            case PROCESSED -> "PROCESSED";
            case IGNORED -> "IGNORED";
            case RETRY_WAIT -> "RETRY_WAIT";
            case DEAD -> "DEAD";
        };
    }
}