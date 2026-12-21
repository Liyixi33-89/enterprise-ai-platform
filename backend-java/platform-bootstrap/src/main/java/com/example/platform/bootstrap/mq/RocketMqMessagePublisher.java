package com.example.platform.bootstrap.mq;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.outbox.MessagePublisher;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.nio.charset.StandardCharsets;

/**
 * Java Outbox 的 RocketMQ 生产者（bootstrap 基础设施装配；CONTRACT-001 §4.2）。
 *
 * <p>实现 {@link MessagePublisher}：把 Outbox Relay 抢占到的命令信封发往
 * {@code platform.ai.commands}（Java → Python 命令 topic）。
 *
 * <p>⚠️ RocketMQ 物理 topic 名不允许 `.`（只允许 {@code ^[%|a-zA-Z0-9_-]+$}）：
 * 逻辑 topic {@code platform.ai.commands} 映射为物理 {@code platform_ai_commands}。
 * ⚠️ 启动失败不阻断应用启动（`available()` 返回 false，Outbox 消息保留 PENDING，由补报路径兜底）。
 * ⚠️ 只发 Java 自己产生的命令（ARCH-005 §3.3）；Python 事实由 Python Outbox Relay 发布。
 */
public class RocketMqMessagePublisher implements MessagePublisher, SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(RocketMqMessagePublisher.class);

    private final String nameServer;
    private final String physicalTopic;
    private final String producerGroup;
    private volatile boolean available;
    private DefaultMQProducer producer;

    public RocketMqMessagePublisher(String nameServer, String physicalTopic, String producerGroup) {
        this.nameServer = nameServer;
        this.physicalTopic = physicalTopic;
        this.producerGroup = producerGroup;
    }

    @Override
    public void start() {
        if (available) {
            return;
        }
        try {
            DefaultMQProducer pushProducer = new DefaultMQProducer(producerGroup);
            pushProducer.setNamesrvAddr(nameServer);
            pushProducer.setSendMsgTimeout(5000);
            pushProducer.start();
            this.producer = pushProducer;
            this.available = true;
            log.info("RocketMQ message publisher started topic={} group={}", physicalTopic,
                    producerGroup);
        } catch (org.apache.rocketmq.client.exception.MQClientException ex) {
            // 不阻断应用启动：Outbox 消息保留 PENDING，受控 HTTP 补报路径兜底
            log.error("RocketMQ message publisher failed to start: {}", ex.getMessage());
        } catch (RuntimeException ex) {
            log.error("RocketMQ message publisher failed to start: {}", ex.getMessage());
        }
    }

    @Override
    public void stop() {
        if (producer != null) {
            try {
                producer.shutdown();
            } catch (RuntimeException ex) {
                log.warn("RocketMQ producer shutdown error: {}", ex.getMessage());
            }
            producer = null;
        }
        available = false;
    }

    @Override
    public boolean isRunning() {
        return available;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 900;
    }

    @Override
    public boolean available() {
        return available;
    }

    @Override
    public void publish(String topic, String partitionKey, String payloadJson) {
        if (!available || producer == null) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "RocketMQ publisher is not available.");
        }
        // 逻辑 topic（platform.ai.commands）→ 物理 topic（platform_ai_commands）
        String physical = topic == null ? physicalTopic : topic.replace('.', '_');
        try {
            Message message = new Message(physical, payloadJson.getBytes(StandardCharsets.UTF_8));
            if (partitionKey != null && !partitionKey.isBlank()) {
                message.setKeys(partitionKey);
            }
            SendResult result = producer.send(message);
            if (result == null || result.getSendStatus() != SendStatus.SEND_OK) {
                throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                        "RocketMQ publish failed: "
                                + (result == null ? "no result" : result.getSendStatus()));
            }
        } catch (PlatformException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new PlatformException(ErrorCode.UPSTREAM_UNAVAILABLE, 503,
                    "RocketMQ publish failed: " + ex.getClass().getSimpleName());
        }
    }
}