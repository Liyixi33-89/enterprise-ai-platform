package com.example.platform.billing.domain.usage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Usage 标准化规则单测（CONTRACT-009 §4.4 / §11；DB-008 §11）。
 */
class UsageNormalizationTest {

    @Test
    void UNKNOWN时quantity为null且账本状态需核对() {
        assertNull(UsageNormalization.totalTokens("UNKNOWN", null, null));
        assertEquals("CORRECTION_REQUIRED", UsageNormalization.ledgerStatusFor("UNKNOWN"));
    }

    @Test
    void UNKNOWN不得携带数值token() {
        assertThrows(IllegalArgumentException.class,
                () -> UsageNormalization.validateTokens("UNKNOWN", 100, null));
        assertThrows(IllegalArgumentException.class,
                () -> UsageNormalization.validateTokens("UNKNOWN", null, 20));
    }

    @Test
    void VERIFIED求和input与output() {
        assertEquals(BigDecimal.valueOf(1500),
                UsageNormalization.totalTokens("VERIFIED", 1200, 300));
        assertEquals("VALIDATED", UsageNormalization.ledgerStatusFor("VERIFIED"));
    }

    @Test
    void PARTIAL仅对已知维度求和不补零伪造() {
        assertEquals(BigDecimal.valueOf(1200),
                UsageNormalization.totalTokens("PARTIAL", 1200, null));
        assertEquals(BigDecimal.valueOf(300),
                UsageNormalization.totalTokens("PARTIAL", null, 300));
        assertNull(UsageNormalization.totalTokens("PARTIAL", null, null));
        assertEquals("VALIDATED", UsageNormalization.ledgerStatusFor("PARTIAL"));
    }

    @Test
    void 负token被拒绝() {
        assertThrows(IllegalArgumentException.class,
                () -> UsageNormalization.validateTokens("VERIFIED", -1, 10));
        assertThrows(IllegalArgumentException.class,
                () -> UsageNormalization.validateTokens("VERIFIED", 10, -1));
    }
}