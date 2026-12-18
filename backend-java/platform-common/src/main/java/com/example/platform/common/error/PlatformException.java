package com.example.platform.common.error;

import java.util.Objects;

/**
 * 平台业务异常（携带契约错误码与 HTTP 状态）。
 *
 * <p>约定：
 * <ul>
 *   <li>{@code code} 必须是 contracts/errors/error-catalog.yaml 已注册的码（本类不自造码）；</li>
 *   <li>message 面向客户端，脱敏，不得包含 SQL / 堆栈 / 内部路径 / Key；</li>
 *   <li>domain / application / infrastructure 均可抛出，由 platform-bootstrap 的
 *       {@code GlobalExceptionHandler} 映射为统一错误响应（ARCH-002 §17）。</li>
 * </ul>
 *
 * <p>本类位于 platform-common，不依赖任何框架（无 HTTP 注解）。
 */
public final class PlatformException extends RuntimeException {

    private final String code;
    private final int httpStatus;

    public PlatformException(String code, int httpStatus, String message) {
        super(Objects.requireNonNull(message, "message"));
        this.code = Objects.requireNonNull(code, "code");
        this.httpStatus = httpStatus;
        if (code.isBlank() || message.isBlank()) {
            throw new IllegalArgumentException("code and message must not be blank");
        }
    }

    public String code() {
        return code;
    }

    public int httpStatus() {
        return httpStatus;
    }
}