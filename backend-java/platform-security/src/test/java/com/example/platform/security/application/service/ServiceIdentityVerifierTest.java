package com.example.platform.security.application.service;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.service.ServiceIdentity;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * ServiceIdentityVerifier 测试（CONTRACT-003 §10；AI-RULE-SEC-002/004）。
 *
 * <p>覆盖：合法断言通过、篡改签名被拒、未登记服务被拒、环境不符被拒、过期被拒、
 * 缺断言被拒、未配置密钥被拒（fail-closed）、租户上下文缺失被拒。
 */
class ServiceIdentityVerifierTest {

    private static final Instant NOW = Instant.parse("2026-12-18T03:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String SECRET = "service-identity-secret-0123456789";

    private static ServiceIdentityVerifier verifier() {
        return new ServiceIdentityVerifier(SECRET, "local", CLOCK, 300);
    }

    @Test
    void 合法断言通过并返回服务身份() {
        String assertion = verifier().sign("python-ai-engine", 100001L, 60);
        ServiceIdentity identity = verifier().verify(assertion);
        assertEquals("python-ai-engine", identity.serviceId());
        assertEquals("internal-service", identity.serviceType());
        assertEquals("local", identity.environment());
        assertEquals(100001L, identity.tenantId());
    }

    @Test
    void 缺断言被拒为SERVICE_IDENTITY_REJECTED() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> verifier().verify(null));
        assertEquals(ErrorCode.SERVICE_IDENTITY_REJECTED, ex.code());
        assertEquals(403, ex.httpStatus());
    }

    @Test
    void 篡改签名被拒() {
        String assertion = verifier().sign("python-ai-engine", 100001L, 60);
        String tampered = assertion.substring(0, assertion.length() - 1) + "0";
        PlatformException ex = assertThrows(PlatformException.class,
                () -> verifier().verify(tampered));
        assertEquals(ErrorCode.SERVICE_IDENTITY_REJECTED, ex.code());
    }

    @Test
    void 未登记服务被拒() {
        String assertion = verifier().sign("unknown-service", 100001L, 60);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> verifier().verify(assertion));
        assertEquals(ErrorCode.SERVICE_IDENTITY_REJECTED, ex.code());
    }

    @Test
    void 环境不符被拒() {
        String assertion = verifier().sign("python-ai-engine", 100001L, 60);
        ServiceIdentityVerifier production = new ServiceIdentityVerifier(SECRET, "production", CLOCK, 300);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> production.verify(assertion));
        assertEquals(ErrorCode.SERVICE_IDENTITY_REJECTED, ex.code());
    }

    @Test
    void 过期断言被拒() {
        String assertion = verifier().sign("python-ai-engine", 100001L, -1000);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> verifier().verify(assertion));
        assertEquals(ErrorCode.SERVICE_IDENTITY_REJECTED, ex.code());
    }

    @Test
    void 未配置密钥拒绝所有内部请求() {
        ServiceIdentityVerifier noSecret = new ServiceIdentityVerifier("", "local", CLOCK, 300);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> noSecret.verify("anything.here"));
        assertEquals(ErrorCode.SERVICE_IDENTITY_REJECTED, ex.code());
    }

    @Test
    void 租户为负数被拒() {
        String assertion = verifier().sign("python-ai-engine", -1L, 60);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> verifier().verify(assertion));
        assertEquals(ErrorCode.SERVICE_IDENTITY_REJECTED, ex.code());
    }

    @Test
    void 畸形断言格式被拒() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> verifier().verify("no-dot-format"));
        assertEquals(ErrorCode.SERVICE_IDENTITY_REJECTED, ex.code());
    }
}