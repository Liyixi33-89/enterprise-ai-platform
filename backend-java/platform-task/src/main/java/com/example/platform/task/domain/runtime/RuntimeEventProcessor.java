package com.example.platform.task.domain.runtime;

/**
 * 运行期事件处理器端口（domain 定义）。
 *
 * <p>task 模块自身处理 RunStatusChanged（状态投影）；其他事件（如 UsageMeasured）
 * 由 platform-integration 适配到 billing，经 bootstrap 组合根装配。
 */
public interface RuntimeEventProcessor {

    /** 是否处理该事件类型（如 {@code RunStatusChanged}）。 */
    boolean supports(String eventType);

    /** 处理事件（在调用方事务内执行；抛 PlatformException 表示拒绝）。 */
    ProcessOutcome process(RuntimeEventEnvelope event);
}