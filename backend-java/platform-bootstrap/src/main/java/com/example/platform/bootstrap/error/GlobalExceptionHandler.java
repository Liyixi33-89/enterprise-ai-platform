package com.example.platform.bootstrap.error;

import com.example.platform.common.TraceContext;
import com.example.platform.common.TraceId;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.ErrorResponse;
import com.example.platform.common.error.PlatformException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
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
 *   <li>traceId 优先取请求上下文（TraceIdFilter 写入），缺失时生成占位值。</li>
 * </ul>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    public static final String TRACE_HEADER = TraceContext.HEADER;

    /** 业务异常（携带已注册错误码与 HTTP 状态）。 */
    @ExceptionHandler(PlatformException.class)
    public ResponseEntity<ErrorResponse> handlePlatform(PlatformException ex,
                                                        HttpServletRequest request) {
        var body = ErrorResponse.ErrorBody.of(ex.code(), ex.getMessage());
        return ResponseEntity.status(ex.httpStatus()).body(ErrorResponse.of(body, traceId(request)));
    }

    /** Bean Validation 失败 → 422 COMMON_SCHEMA_INVALID（details.errors 指向字段）。 */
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

    /** @PreAuthorize 拒绝 → 403 ACCESS_DENIED。 */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex,
                                                            HttpServletRequest request) {
        var body = ErrorResponse.ErrorBody.of(ErrorCode.ACCESS_DENIED, "Access denied.");
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ErrorResponse.of(body, traceId(request)));
    }

    /** Spring Security 认证失败 → 401 UNAUTHORIZED。 */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ErrorResponse> handleAuthentication(AuthenticationException ex,
                                                              HttpServletRequest request) {
        var body = ErrorResponse.ErrorBody.of(ErrorCode.UNAUTHORIZED, "Authentication required.");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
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
        String fromContext = TraceContext.current();
        if (fromContext != null && !fromContext.isBlank()) {
            return TraceId.of(fromContext);
        }
        String header = request.getHeader(TRACE_HEADER);
        return TraceId.of(header == null || header.isBlank() ? "trace-unavailable" : header);
    }
}