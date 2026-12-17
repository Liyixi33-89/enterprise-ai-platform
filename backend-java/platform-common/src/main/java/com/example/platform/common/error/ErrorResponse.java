package com.example.platform.common.error;

import com.example.platform.common.TraceId;

import java.util.List;
import java.util.Objects;

/**
 * 统一错误响应（Java 侧镜像；契约真源：contracts/errors/error-response.schema.json）。
 *
 * <p>字段约束：
 * <ul>
 *   <li>code：须在 contracts/errors/error-catalog.yaml 注册，不得含 SQL / Key / Provider 原始 body。</li>
 *   <li>message：面向客户端的脱敏消息，不含 SQL、堆栈、内部路径、完整 Key。</li>
 *   <li>traceId：必填。</li>
 * </ul>
 *
 * <p>注意：本类位于 platform-common，不依赖任何框架，故不携带 HTTP 注解；
 * HTTP 状态码映射由 platform-bootstrap 的异常处理层完成（ARCH-002 §17）。
 */
public final class ErrorResponse {

    private final ErrorBody error;
    private final TraceId traceId;

    private ErrorResponse(ErrorBody error, TraceId traceId) {
        this.error = Objects.requireNonNull(error, "error");
        this.traceId = Objects.requireNonNull(traceId, "traceId");
    }

    public static ErrorResponse of(ErrorBody error, TraceId traceId) {
        return new ErrorResponse(error, traceId);
    }

    public ErrorBody error() {
        return error;
    }

    public TraceId traceId() {
        return traceId;
    }

    /** 错误主体（对应 ErrorBody：code / message / details）。 */
    public record ErrorBody(String code, String message, ErrorDetails details) {

        public ErrorBody {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
            if (code.isBlank() || message.isBlank()) {
                throw new IllegalArgumentException("code and message must not be blank");
            }
        }

        public static ErrorBody of(String code, String message) {
            return new ErrorBody(code, message, null);
        }
    }

    /** 可选补充信息；errors 仅用于 422 类校验失败。 */
    public record ErrorDetails(List<FieldError> errors) {

        public ErrorDetails {
            errors = errors == null ? List.of() : List.copyOf(errors);
        }
    }
}