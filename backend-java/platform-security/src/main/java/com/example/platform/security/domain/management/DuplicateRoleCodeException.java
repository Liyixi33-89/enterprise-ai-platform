package com.example.platform.security.domain.management;

/**
 * 角色编码重复（同租户 code 唯一；infrastructure 抛出，application 转换为 409）。
 */
public final class DuplicateRoleCodeException extends RuntimeException {

    public DuplicateRoleCodeException(String message) {
        super(message);
    }
}