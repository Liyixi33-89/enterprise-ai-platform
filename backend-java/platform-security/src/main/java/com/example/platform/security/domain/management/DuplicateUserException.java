package com.example.platform.security.domain.management;

/**
 * 用户名或邮箱重复（全局唯一；infrastructure 抛出，application 转换为 409）。
 */
public final class DuplicateUserException extends RuntimeException {

    public DuplicateUserException(String message) {
        super(message);
    }
}