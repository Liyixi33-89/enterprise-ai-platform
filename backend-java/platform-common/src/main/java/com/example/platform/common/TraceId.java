package com.example.platform.common;

import java.util.Objects;

/**
 * 全链路追踪标识（统一错误响应与请求上下文使用）。
 *
 * <p>契约真源：contracts/errors/error-response.schema.json —— traceId 必填，minLength=1。
 */
public final class TraceId {

    private final String value;

    private TraceId(String value) {
        this.value = value;
    }

    public static TraceId of(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("traceId must not be blank");
        }
        return new TraceId(value);
    }

    public String value() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TraceId other)) {
            return false;
        }
        return value.equals(other.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(value);
    }

    @Override
    public String toString() {
        return value;
    }
}