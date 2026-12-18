package com.example.platform.bootstrap.config;

import com.example.platform.audit.infrastructure.AuditLogMapper;
import com.example.platform.audit.infrastructure.AuditLogSink;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.SnowflakeIdGenerator;
import com.example.platform.common.audit.AuditSink;
import com.example.platform.security.application.AuthenticationService;
import com.example.platform.security.application.acl.ResourceAclService;
import com.example.platform.security.application.delegation.AuthorizationCheckService;
import com.example.platform.security.application.delegation.DelegationIssuer;
import com.example.platform.security.application.delegation.DelegationVerifier;
import com.example.platform.security.application.service.ServiceIdentityVerifier;
import com.example.platform.security.domain.AccessTokenService;
import com.example.platform.security.domain.AuthorizationCheckRepository;
import com.example.platform.security.domain.acl.ResourceAclRepository;
import com.example.platform.security.domain.PasswordHasher;
import com.example.platform.security.domain.SecurityRepository;
import com.example.platform.security.domain.delegation.DelegationRepository;
import com.example.platform.security.domain.delegation.DelegationTokenService;
import com.example.platform.security.infrastructure.BCryptPasswordHasher;
import com.example.platform.security.infrastructure.JwtAccessTokenService;
import com.example.platform.security.infrastructure.SecurityMapper;
import com.example.platform.security.infrastructure.SecurityRepositoryAdapter;
import com.example.platform.security.infrastructure.TenantProvisionerImpl;
import com.example.platform.security.infrastructure.TenantProvisioningMapper;
import com.example.platform.security.infrastructure.acl.ResourceAclMapper;
import com.example.platform.security.infrastructure.acl.ResourceAclRepositoryAdapter;
import com.example.platform.security.infrastructure.delegation.AuthorizationCheckMapper;
import com.example.platform.security.infrastructure.delegation.AuthorizationCheckRepositoryAdapter;
import com.example.platform.security.infrastructure.delegation.DelegationMapper;
import com.example.platform.security.infrastructure.delegation.DelegationRepositoryAdapter;
import com.example.platform.security.infrastructure.delegation.JwtDelegationTokenService;
import com.example.platform.security.infrastructure.service.ServiceIdentityFilter;
import com.example.platform.tenant.application.TenantProvisioner;
import com.example.platform.tenant.application.TenantService;
import com.example.platform.tenant.domain.TenantRepository;
import com.example.platform.tenant.infrastructure.TenantMapper;
import com.example.platform.tenant.infrastructure.TenantRepositoryAdapter;
import com.example.platform.tool.application.approval.ApprovalConsumeService;
import com.example.platform.tool.application.approval.ApprovalDecisionService;
import com.example.platform.tool.domain.approval.ApprovalRepository;
import com.example.platform.tool.infrastructure.approval.ApprovalMapper;
import com.example.platform.tool.infrastructure.approval.ApprovalRepositoryAdapter;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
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

    // ------------------------------------------------------------------ 服务身份（内部 API）
    @Bean
    public ServiceIdentityVerifier serviceIdentityVerifier(
            @Value("${platform.security.service-identity-secret:}") String secret,
            @Value("${platform.environment:local}") String environment,
            @Value("${platform.security.service-assertion-max-skew-seconds:300}") long maxSkew,
            Clock clock) {
        return new ServiceIdentityVerifier(secret, environment, clock, maxSkew);
    }

    @Bean
    public ServiceIdentityFilter serviceIdentityFilter(ServiceIdentityVerifier verifier) {
        return new ServiceIdentityFilter(verifier);
    }

    // ------------------------------------------------------------------ Delegation / 授权检查
    @Bean
    public DelegationRepository delegationRepository(DelegationMapper mapper) {
        return new DelegationRepositoryAdapter(mapper);
    }

    @Bean
    public DelegationTokenService delegationTokenService(
            @Value("${platform.security.delegation-signing-key:}") String signingKey,
            @Value("${platform.security.delegation-verify-key:}") String verifyKey,
            Clock clock) {
        KeyPair keys = resolveDelegationKeys(signingKey, verifyKey);
        return new JwtDelegationTokenService(keys.getPrivate(), keys.getPublic(), clock);
    }

    @Bean
    public DelegationVerifier delegationVerifier(DelegationTokenService tokenService,
                                                 DelegationRepository repository) {
        return new DelegationVerifier(tokenService, repository);
    }

    @Bean
    public DelegationIssuer delegationIssuer(DelegationTokenService tokenService,
                                             DelegationRepository repository) {
        return new DelegationIssuer(tokenService, repository, DelegationVerifier.EXPECTED_AUDIENCE);
    }

    @Bean
    public AuthorizationCheckRepository authorizationCheckRepository(AuthorizationCheckMapper mapper) {
        return new AuthorizationCheckRepositoryAdapter(mapper);
    }

    @Bean
    public AuthorizationCheckService authorizationCheckService(DelegationVerifier verifier,
                                                                AuthorizationCheckRepository repository) {
        return new AuthorizationCheckService(verifier, repository);
    }

    // ------------------------------------------------------------------ 资源 ACL 管理
    @Bean
    public ResourceAclRepository resourceAclRepository(ResourceAclMapper mapper) {
        return new ResourceAclRepositoryAdapter(mapper);
    }

    @Bean
    public ResourceAclService resourceAclService(ResourceAclRepository repository, Clock clock) {
        return new ResourceAclService(repository, clock);
    }

    // ------------------------------------------------------------------ 审批消费
    @Bean
    public ApprovalRepository approvalRepository(ApprovalMapper mapper) {
        return new ApprovalRepositoryAdapter(mapper);
    }

    @Bean
    public ApprovalConsumeService approvalConsumeService(ApprovalRepository repository,
                                                         IdGenerator idGenerator,
                                                         Clock clock) {
        return new ApprovalConsumeService(repository, idGenerator, clock);
    }

    @Bean
    public ApprovalDecisionService approvalDecisionService(ApprovalRepository repository,
                                                           IdGenerator idGenerator,
                                                           Clock clock) {
        return new ApprovalDecisionService(repository, idGenerator, clock);
    }

    /**
     * Delegation 密钥解析（ES256 非对称签名；CONTRACT-003 §4.2）。
     *
     * <p>配置：{@code platform.security.delegation-signing-key} = PKCS#8 Base64 私钥；
     * {@code platform.security.delegation-verify-key} = X.509 SPKI Base64 公钥。
     * 未配置时生成进程内 ES256 密钥对（仅本地/测试；重启后旧令牌失效）。
     */
    private static KeyPair resolveDelegationKeys(String signingKey, String verifyKey) {
        if (signingKey != null && !signingKey.isBlank() && verifyKey != null && !verifyKey.isBlank()) {
            try {
                byte[] priv = java.util.Base64.getDecoder().decode(signingKey.trim());
                byte[] pub = java.util.Base64.getDecoder().decode(verifyKey.trim());
                var keyFactory = java.security.KeyFactory.getInstance("EC");
                PrivateKey privateKey = keyFactory.generatePrivate(
                        new java.security.spec.PKCS8EncodedKeySpec(priv));
                PublicKey publicKey = keyFactory.generatePublic(
                        new java.security.spec.X509EncodedKeySpec(pub));
                // KeyPair 构造为 (public, private)
                return new KeyPair(publicKey, privateKey);
            } catch (Exception ex) {
                throw new IllegalStateException("invalid delegation key configuration", ex);
            }
        }
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(256);
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("EC key generation failed", ex);
        }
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