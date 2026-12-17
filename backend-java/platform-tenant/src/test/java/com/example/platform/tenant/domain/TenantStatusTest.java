package com.example.platform.tenant.domain;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 租户状态枚举与 DEC-DB-002 的 5 态一致（防止枚举漂移）。
 */
class TenantStatusTest {

    @Test
    void 应为五态且与DDL一致() {
        List<String> names = Arrays.stream(TenantStatus.values()).map(Enum::name).toList();
        assertEquals(List.of("PENDING", "ACTIVE", "SUSPENDED", "DELETING", "DELETED"), names);
    }
}