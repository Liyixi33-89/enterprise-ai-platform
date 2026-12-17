package com.example.platform.security.domain;

import java.util.Objects;

/**
 * 统一 Action 码（AUTH-SPEC-001 §4）：{@code resource:action}，如 {@code tenant:view}。
 *
 * <p>真源：AUTH-SPEC-001 §14 统一 Action Registry（101 动作）；
 * 数据库种子：database/platform_db/seeds/01_dictionary.sql（sys_permission）。
 */
public record ActionCode(String value) {

    public ActionCode {
        Objects.requireNonNull(value, "value");
        if (!value.matches("[a-z][a-z0-9_]*:[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException(
                    "action code must match resource:action (lowercase snake): " + value);
        }
    }

    public static ActionCode of(String value) {
        return new ActionCode(value);
    }

    public String resourceType() {
        return value.substring(0, value.indexOf(':'));
    }

    public String action() {
        return value.substring(value.indexOf(':') + 1);
    }
}