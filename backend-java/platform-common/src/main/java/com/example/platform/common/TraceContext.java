package com.example.platform.common;

import java.util.UUID;

/**
 * 当前请求的 traceId 上下文（由入口过滤器写入，请求结束清理）。
 *
 * <p>契约真源：contracts/errors/error-response.schema.json（traceId 必填）；
 * docs/07-接口与事件契约/API契约.md §1「单资源 {data,traceId}」。
 *
 * <p>⚠️ 必须在 finally 中 {@link #clear()}，避免线程复用导致跨请求串号。
 */
public final class TraceContext {

    public static final String HEADER = "X-Trace-Id";

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private TraceContext() {
    }

    public static void set(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            CURRENT.remove();
            return;
        }
        CURRENT.set(traceId);
    }

    public static String current() {
        return CURRENT.get();
    }

    /** 返回当前 traceId；缺失时生成一个新的（不写回上下文）。 */
    public static String currentOrGenerate() {
        String existing = CURRENT.get();
        return existing == null || existing.isBlank() ? UUID.randomUUID().toString() : existing;
    }

    public static void clear() {
        CURRENT.remove();
    }
}