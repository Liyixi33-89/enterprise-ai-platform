package com.example.platform.bootstrap.mq;

import com.example.platform.integration.application.event.RuntimeEventMqHandler;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.MessageExt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.nio.charset.StandardCharsets;

/**
 * RocketMQ 运行期事件消费入口（bootstrap 基础设施装配；CONTRACT-001 §MQ Topic 基线）。
 *
 * <p>订阅事实 topic {@code engine.platform.events}（Python → Java），消息体为
 * {@code contracts/events/envelope/event-envelope.schema.json} 信封；
 * 解析后交给 {@link RuntimeEventMqHandler} → {@code RuntimeEventService.register}
 * 幂等登记与分发（与 HTTP 受控补报共用同一 Inbox 去重与处理链路）。
 *
 * <p>⚠️ 仅当 {@code platform.mq.enabled=true} 且配置 {@code rocketmq.name-server} 时启动；
 * 未启用时 MQ 不可用的受控补报路径（{@code POST /internal/v1/runtime-events}）仍可用。
 * 启动失败不阻断应用启动（记录错误日志，补报路径兜底）。
 */
public class RocketMqRuntimeEventConsumer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(RocketMqRuntimeEventConsumer.class);

    private final RuntimeEventMqHandler handler;
    private final String nameServer;
    private final String topic;
    private final String consumerGroup;
    private volatile boolean running;
    private DefaultMQPushConsumer consumer;

    public RocketMqRuntimeEventConsumer(RuntimeEventMqHandler handler, String nameServer,
                                        String topic, String consumerGroup) {
        this.handler = handler;
        this.nameServer = nameServer;
        this.topic = topic;
        this.consumerGroup = consumerGroup;
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        try {
            DefaultMQPushConsumer pushConsumer = new DefaultMQPushConsumer(consumerGroup);
            pushConsumer.setNamesrvAddr(nameServer);
            pushConsumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_LAST_OFFSET);
            // 毒消息有限重投后进入 DLQ（%DLQ%<consumerGroup>）
            pushConsumer.setMaxReconsumeTimes(16);
            // 逻辑 topic 可能含点号（契约 platform.ai.commands）；RocketMQ 只允许 [%|a-zA-Z0-9_-]
            pushConsumer.subscribe(topic.replace('.', '_'), "*");
            pushConsumer.registerMessageListener((org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently)
                    (msgs, context) -> {
                        ConsumeConcurrentlyStatus status = ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                        for (MessageExt msg : msgs) {
                            String body = new String(msg.getBody(), StandardCharsets.UTF_8);
                            RuntimeEventMqHandler.ConsumeResult result = handler.handle(body);
                            if (result == RuntimeEventMqHandler.ConsumeResult.RETRY) {
                                status = ConsumeConcurrentlyStatus.RECONSUME_LATER;
                            }
                        }
                        return status;
                    });
            pushConsumer.start();
            this.consumer = pushConsumer;
            this.running = true;
            log.info("RocketMQ runtime event consumer started topic={} group={}", topic, consumerGroup);
        } catch (MQClientException ex) {
            // 不阻断应用启动：补报 API 仍可用（PRD-16 §9.4 MQ 不可用有明确补报路径）
            log.error("RocketMQ runtime event consumer failed to start: {}", ex.getMessage());
        }
    }

    @Override
    public void stop() {
        if (consumer != null) {
            try {
                consumer.shutdown();
            } catch (RuntimeException ex) {
                log.warn("RocketMQ consumer shutdown error: {}", ex.getMessage());
            }
            consumer = null;
        }
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** 启动顺序：晚于 Web 容器就绪。 */
    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 1000;
    }
}