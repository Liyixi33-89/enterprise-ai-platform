package com.example.platform.common.api;

import com.example.platform.common.TraceContext;

import java.util.Objects;

/**
 * 单资源响应信封：{@code {data, traceId}}。
 *
 * <p>契约真源：docs/07-接口与事件契约/API契约.md §1「单资源 {data,traceId}」。
 * 分页响应为 {@code {data:{items,total,page,size},traceId}}，同样使用本信封（data 为 Paginated）。
 *
 * <p>本 record 位于 platform-common，不依赖框架；Jackson 按字段名序列化。
 */
public record ApiResponse<T>(T data, String traceId) {

    public ApiResponse {
        Objects.requireNonNull(data, "data");
        if (traceId == null || traceId.isBlank()) {
            throw new IllegalArgumentException("traceId must not be blank");
        }
    }

    /** 以当前请求 traceId（缺失时生成）构造成功响应。 */
    public static <T> ApiResponse<T> of(T data) {
        return new ApiResponse<>(data, TraceContext.currentOrGenerate());
    }
}