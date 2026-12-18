package com.example.platform.common;

/**
 * 全局主键 ID 生成器（用于无数据库 Identity 的表，如 ai_audit_log）。
 *
 * <p>设计依据：ARCH-002 §3.3「基础 ID 类型」属 common；DB-001 §4「ID 使用数据库生成的 Identity」
 * 适用于带 IDENTITY 的表；对 {@code id BIGINT PRIMARY KEY}（无 Identity）的追加写入表，
 * 由应用层生成单调唯一 ID。
 */
public interface IdGenerator {

    long nextId();
}