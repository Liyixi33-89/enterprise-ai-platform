package com.example.platform.common.error;

import com.example.platform.common.TraceId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 统一错误响应与契约字段约束（contracts/errors/error-response.schema.json）。
 */
class ErrorResponseTest {

    @Test
    void 错误响应必须含error与traceId() {
        var details = new ErrorResponse.ErrorDetails(
                List.of(new FieldError("/name", "REQUIRED", "name is required")));
        var body = new ErrorResponse.ErrorBody(ErrorCode.COMMON_SCHEMA_INVALID, "Request validation failed.", details);
        var resp = ErrorResponse.of(body, TraceId.of("trace-1"));

        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, resp.error().code());
        assertEquals("trace-1", resp.traceId());
        assertEquals(1, resp.error().details().errors().size());
    }

    @Test
    void 空traceId与空message必须拒绝() {
        assertThrows(IllegalArgumentException.class, () -> TraceId.of(" "));
        assertThrows(IllegalArgumentException.class,
                () -> ErrorResponse.ErrorBody.of(ErrorCode.COMMON_INVALID_ARGUMENT, ""));
        assertThrows(IllegalArgumentException.class,
                () -> new ErrorResponse(ErrorResponse.ErrorBody.of(ErrorCode.COMMON_INVALID_ARGUMENT, "x"), " "));
    }

    @Test
    void details为空时返回空列表而非null() {
        var details = new ErrorResponse.ErrorDetails(null);
        assertNotNull(details.errors());
        assertTrue(details.errors().isEmpty());
    }

    @Test
    void details为null时构造出空errors而非JSONnull() {
        var body = ErrorResponse.ErrorBody.of(ErrorCode.COMMON_INVALID_ARGUMENT, "bad");
        assertNotNull(body.details());
        assertNotNull(body.details().errors());
        assertTrue(body.details().errors().isEmpty());
    }
}