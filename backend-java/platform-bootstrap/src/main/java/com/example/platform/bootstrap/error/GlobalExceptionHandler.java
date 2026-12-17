package com.example.platform.bootstrap.error;

import com.example.platform.common.TraceId;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 统一异常处理（ARCH-002 §17 异常处理规范）。
 *
 * <p>约定：
 * <ul>
 *   <li>响应结构必须符合 contracts/errors/error-response.schema.json（error + traceId）。</li>
 *   <li>错误消息不得包含 SQL、堆栈、内部路径、完整 Key 或 Provider 原始 body。</li>
 *   <li>traceId 优先取请求头 {@code X-Trace-Id}，缺失时生成占位值（后续由链路追踪组件替换）。</li>
 * </ul>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    public static final String TRACE_HEADER = "X-Trace-Id";

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex,
                                                          HttpServletRequest request) {
        var details = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new com.example.platform.common.error.FieldError(
                        "/" + fe.getField(),
                        fe.getCode() == null ? "INVALID" : fe.getCode(),
                        fe.getDefaultMessage() == null ? "invalid" : fe.getDefaultMessage()))
                .toList();
        var body = new ErrorResponse.ErrorBody(
                ErrorCode.COMMON_SCHEMA_INVALID,
                "Request validation failed.",
                new ErrorResponse.ErrorDetails(details));
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(ErrorResponse.of(body, traceId(request)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgument(IllegalArgumentException ex,
                                                               HttpServletRequest request) {
        var body = ErrorResponse.ErrorBody.of(
                ErrorCode.COMMON_INVALID_ARGUMENT, "Invalid request argument.");
        return ResponseEntity.badRequest().body(ErrorResponse.of(body, traceId(request)));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex, HttpServletRequest request) {
        // 不把异常堆栈/SQL/内部路径返回给客户端（ARCH-002 §17）
        // 500 码：INTERNAL_UNEXPECTED_ERROR（DEC-API-009 / CONTRACT-015 §5.1）；
        // 不得借用 UPSTREAM_UNAVAILABLE（503 语义）。
        var body = ErrorResponse.ErrorBody.of(
                ErrorCode.INTERNAL_UNEXPECTED_ERROR, "Unexpected internal error.");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ErrorResponse.of(body, traceId(request)));
    }

    private TraceId traceId(HttpServletRequest request) {
        String header = request.getHeader(TRACE_HEADER);
        return TraceId.of(header == null || header.isBlank() ? "trace-unavailable" : header);
    }
}