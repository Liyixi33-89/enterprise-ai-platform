package com.example.platform.common.error;

import java.util.Objects;

/**
 * 字段级校验错误（对应 contracts/errors/error-response.schema.json 的 details.errors[]）。
 *
 * <p>path 使用 JSON Pointer（~ -> ~0, / -> ~1），不得混用 Java 字段路径。
 */
public record FieldError(String path, String code, String message) {

    public FieldError {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
    }
}