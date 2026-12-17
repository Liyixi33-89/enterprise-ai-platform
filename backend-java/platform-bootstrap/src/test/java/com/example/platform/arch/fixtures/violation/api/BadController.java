package com.example.platform.arch.fixtures.violation.api;

import com.example.platform.arch.fixtures.violation.infrastructure.BadMapper;

/**
 * 故意违规反例（ArchUnit 必须拦住）：
 * API 层直接依赖 infrastructure（违反 ARCH-002 §4.2「禁止直接调用 Mapper」）。
 */
public class BadController {

    public Object load() {
        return new BadMapper();
    }
}