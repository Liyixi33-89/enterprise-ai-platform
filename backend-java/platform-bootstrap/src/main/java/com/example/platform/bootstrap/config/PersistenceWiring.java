package com.example.platform.bootstrap.config;

import com.example.platform.audit.infrastructure.AuditLogMapper;
import com.example.platform.audit.infrastructure.AuditLogSink;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.SnowflakeIdGenerator;
import com.example.platform.common.audit.AuditSink;
import com.example.platform.security.application.AuthenticationService;
import com.example.platform.security.domain.AccessTokenService;
import com.example.platform.security.domain.PasswordHasher;
import com.example.platform.security.domain.SecurityRepository;
import com.example.platform.security.infrastructure.BCryptPasswordHasher;
import com.example.platform.security.infrastructure.JwtAccessTokenService;
import com.example.platform.security.infrastructure.SecurityMapper;
import com.example.platform.security.infrastructure.SecurityRepositoryAdapter;
import com.example.platform.security.infrastructure.TenantProvisionerImpl;
import com.example.platform.security.infrastructure.TenantProvisioningMapper;
import com.example.platform.tenant.application.TenantProvisioner;
import com.example.platform.tenant.application.TenantService;
import com.example.platform.tenant.domain.TenantRepository;
import com.example.platform.tenant.infrastructure.TenantMapper;
import com.example.platform.tenant.infrastructure.TenantRepositoryAdapter;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;

/**
 * 持久化与认证装配（bootstrap 组合根，ARCH-002 §3.2）。
 *
 * <p>装配：MyBatis Mapper（仅扫描带 {@code @Mapper} 注解的接口）→ Repository Adapter →
 * Application Service。依赖倒置：domain 定义端口（interface），infrastructure 提供实现，
 * bootstrap 装配（模块划分 §3「bootstrap/apps → 装配实现与入口」）。
 *
 * <p>⚠️ {@code platform.persistence.enabled=false} 时本配置（含 Mapper 扫描）不生效；
 * 默认 true。
 */
@Configuration
@ConditionalOnProperty(name = "platform.persistence.enabled", havingValue = "true", matchIfMissing = true)
@MapperScan(basePackages = "com.example.platform", annotationClass = Mapper.class)
public class PersistenceWiring {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public IdGenerator idGenerator() {
        return new SnowflakeIdGenerator(0L);
    }

    // ------------------------------------------------------------------ 审计
    @Bean
    public AuditSink auditSink(AuditLogMapper mapper, IdGenerator idGenerator) {
        return new AuditLogSink(mapper, idGenerator);
    }

    // ------------------------------------------------------------------ 租户
    @Bean
    public TenantRepository tenantRepository(TenantMapper mapper) {
        return new TenantRepositoryAdapter(mapper);
    }

    @Bean
    public TenantProvisioner tenantProvisioner(TenantProvisioningMapper mapper) {
        return new TenantProvisionerImpl(mapper);
    }

    @Bean
    public TenantService tenantService(TenantRepository repository,
                                       TenantProvisioner provisioner,
                                       AuditSink auditSink) {
        return new TenantService(repository, provisioner, auditSink);
    }

    // ------------------------------------------------------------------ 认证
    @Bean
    public SecurityRepository securityRepository(SecurityMapper mapper) {
        return new SecurityRepositoryAdapter(mapper);
    }

    @Bean
    public PasswordHasher passwordHasher() {
        return new BCryptPasswordHasher();
    }

    @Bean
    public AccessTokenService accessTokenService(
            @Value("${platform.security.jwt-secret:}") String secret,
            @Value("${platform.security.access-token-ttl-seconds:1800}") long ttlSeconds,
            Clock clock) {
        String effectiveSecret = resolveSecret(secret);
        return new JwtAccessTokenService(effectiveSecret, clock, Duration.ofSeconds(ttlSeconds));
    }

    @Bean
    public AuthenticationService authenticationService(SecurityRepository repository,
                                                       PasswordHasher passwordHasher,
                                                       AccessTokenService tokenService,
                                                       Clock clock) {
        return new AuthenticationService(repository, passwordHasher, tokenService, clock);
    }

    /**
     * JWT 密钥解析：优先环境变量/配置（≥32 字节）；未配置时生成进程内随机密钥。
     *
     * <p>⚠️ 不得在代码中硬编码密钥（AI-RULE-SEC-018）；未配置随机密钥只用于本地开发，
     * 重启后旧令牌失效（生产必须通过 PLATFORM_JWT_SECRET 注入）。
     */
    private static String resolveSecret(String configured) {
        if (configured != null && configured.getBytes(java.nio.charset.StandardCharsets.UTF_8).length >= 32) {
            return configured;
        }
        byte[] random = new byte[48];
        new SecureRandom().nextBytes(random);
        return Base64.getEncoder().encodeToString(random);
    }
}