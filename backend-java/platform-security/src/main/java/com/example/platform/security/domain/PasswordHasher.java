package com.example.platform.security.domain;

/**
 * 密码哈希端口（自适应哈希，永不明文；DB-001 §6.2）。
 *
 * <p>实现放 infrastructure（BCrypt）；domain 不依赖框架。
 */
public interface PasswordHasher {

    boolean matches(String rawPassword, String passwordHash);

    String hash(String rawPassword);
}