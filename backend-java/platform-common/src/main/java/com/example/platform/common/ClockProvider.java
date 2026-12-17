package com.example.platform.common;

import java.time.Clock;

/**
 * 可注入时钟（避免业务代码直接调用 {@code Instant.now()} / {@code System.currentTimeMillis()}）。
 *
 * <p>用于时间相关逻辑的可测试性（ARCH-002 §3.3 允许的 Clock 抽象）。
 */
public interface ClockProvider {

    Clock clock();

    default java.time.Instant now() {
        return clock().instant();
    }
}