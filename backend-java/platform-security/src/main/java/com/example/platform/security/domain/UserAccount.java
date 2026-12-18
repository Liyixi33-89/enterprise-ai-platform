package com.example.platform.security.domain;

/**
 * 全局用户账号视图（sys_user；DEC-DB-003：全局身份，无 tenant_id）。
 *
 * @param userId       主键
 * @param username     登录名（全局唯一，忽略大小写）
 * @param status       ACTIVE / DISABLED / LOCKED
 * @param authEpoch    用户授权版本（撤权递增）
 * @param passwordHash 自适应密码哈希（BCrypt；永不明文）
 */
public record UserAccount(
        long userId,
        String username,
        String status,
        long authEpoch,
        String passwordHash) {

    public boolean active() {
        return "ACTIVE".equals(status);
    }
}