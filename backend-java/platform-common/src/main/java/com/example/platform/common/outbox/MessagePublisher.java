package com.example.platform.common.outbox;

/**
 * 跨服务消息发布端口（common 契约；由 bootstrap 装配具体传输实现）。
 *
 * <p>Outbox Relay 使用：把 {@code platform_outbox} 中已抢占的消息投递到 Python AI Engine。
 * 传输实现可以是 RocketMQ（{@code platform.ai.commands}）或受控内部 HTTP 投递
 * （CONTRACT-001 §4.2 topic 约定；API契约 §3 内部 API）。
 *
 * <p>⚠️ 投递至少一次：实现抛异常即视为失败（Relay 记 RETRY_WAIT/DEAD）；
 * 重复投递由接收方 Inbox / commandId 去重语义处理（不承诺端到端 exactly-once）。
 */
public interface MessagePublisher {

    /**
     * 发布一条消息。
     *
     * @param topic       目标 topic（如 {@code platform.ai.commands}）
     * @param partitionKey 分区键（通常为 aggregateId / runId）
     * @param payloadJson 消息信封 JSON
     * @throws RuntimeException 投递失败（可重试）
     */
    void publish(String topic, String partitionKey, String payloadJson);

    /** 传输是否可用（false 时 Relay 跳过本轮抢占，避免无谓消耗 attempt_count）。 */
    boolean available();
}