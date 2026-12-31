package com.example.platform.bootstrap.config;

import com.example.platform.audit.infrastructure.AuditLogMapper;
import com.example.platform.audit.infrastructure.AuditLogSink;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.SnowflakeIdGenerator;
import com.example.platform.common.audit.AuditSink;
import com.example.platform.security.application.AuthenticationService;
import com.example.platform.security.application.acl.ResourceAclService;
import com.example.platform.security.application.delegation.AuthorizationCheckService;
import com.example.platform.security.application.management.RoleService;
import com.example.platform.security.application.management.UserService;
import com.example.platform.security.application.session.SessionTokenService;
import com.example.platform.security.application.delegation.DelegationIssuer;
import com.example.platform.security.application.delegation.DelegationVerifier;
import com.example.platform.security.application.service.ServiceIdentityVerifier;
import com.example.platform.security.domain.AccessTokenService;
import com.example.platform.security.domain.AuthorizationCheckRepository;
import com.example.platform.security.domain.acl.ResourceAclRepository;
import com.example.platform.security.domain.management.RoleRepository;
import com.example.platform.security.domain.management.UserRepository;
import com.example.platform.security.domain.session.SessionRepository;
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
import com.example.platform.security.infrastructure.management.RoleMapper;
import com.example.platform.security.infrastructure.management.RoleRepositoryAdapter;
import com.example.platform.security.infrastructure.management.UserMapper;
import com.example.platform.security.infrastructure.management.UserRepositoryAdapter;
import com.example.platform.security.infrastructure.session.SessionMapper;
import com.example.platform.security.infrastructure.session.SessionRepositoryAdapter;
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
import com.example.platform.model.application.secret.SecretLeaseService;
import com.example.platform.model.domain.secret.SecretDecryptor;
import com.example.platform.model.domain.secret.SecretLeaseRepository;
import com.example.platform.model.infrastructure.secret.AesGcmSecretDecryptor;
import com.example.platform.model.infrastructure.secret.SecretLeaseMapper;
import com.example.platform.model.infrastructure.secret.SecretLeaseRepositoryAdapter;
import com.example.platform.billing.application.usage.PriceVersionService;
import com.example.platform.billing.application.usage.UsageLedgerService;
import com.example.platform.billing.application.usage.UsagePricingService;
import com.example.platform.billing.application.usage.UsageQueryService;
import com.example.platform.billing.domain.usage.BillingChargeRepository;
import com.example.platform.billing.domain.usage.PriceVersionRepository;
import com.example.platform.billing.domain.usage.UsageLedgerRepository;
import com.example.platform.billing.infrastructure.usage.BillingChargeMapper;
import com.example.platform.billing.infrastructure.usage.BillingChargeRepositoryAdapter;
import com.example.platform.billing.infrastructure.usage.PriceVersionMapper;
import com.example.platform.billing.infrastructure.usage.PriceVersionRepositoryAdapter;
import com.example.platform.billing.infrastructure.usage.UsageLedgerMapper;
import com.example.platform.billing.infrastructure.usage.UsageLedgerRepositoryAdapter;
import com.example.platform.integration.application.event.UsageMeasuredEventAdapter;
import com.example.platform.task.application.manifest.ManifestQueryService;
import com.example.platform.task.application.projection.RunStatusProjectionService;
import com.example.platform.task.application.runtime.RunBindingQuery;
import com.example.platform.task.application.runtime.RunBindingQueryService;
import com.example.platform.task.application.runtime.RuntimeEventService;
import com.example.platform.task.domain.manifest.ManifestRepository;
import com.example.platform.task.domain.projection.RunProjectionRepository;
import com.example.platform.task.domain.runtime.RuntimeEventProcessor;
import com.example.platform.task.infrastructure.manifest.ManifestMapper;
import com.example.platform.task.infrastructure.manifest.ManifestRepositoryAdapter;
import com.example.platform.task.infrastructure.projection.RunProjectionMapper;
import com.example.platform.task.infrastructure.projection.RunProjectionRepositoryAdapter;
import com.example.platform.common.inbox.InboxPort;
import com.example.platform.inbox.infrastructure.PlatformInboxAdapter;
import com.example.platform.inbox.infrastructure.PlatformInboxMapper;
import com.example.platform.tool.application.approval.ApprovalPolicyService;
import com.example.platform.tool.application.approval.ApprovalRequestService;
import com.example.platform.tool.domain.approval.ApprovalPolicyRepository;
import com.example.platform.tool.domain.approval.ApprovalRepository;
import com.example.platform.tool.infrastructure.approval.ApprovalMapper;
import com.example.platform.tool.infrastructure.approval.ApprovalPolicyMapper;
import com.example.platform.tool.infrastructure.approval.ApprovalPolicyRepositoryAdapter;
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
    public SessionRepository sessionRepository(SessionMapper mapper) {
        return new SessionRepositoryAdapter(mapper);
    }

    @Bean
    public SessionTokenService sessionTokenService(SessionRepository sessionRepository,
                                                   SecurityRepository securityRepository,
                                                   AccessTokenService tokenService,
                                                   Clock clock,
                                                   org.springframework.transaction.PlatformTransactionManager txManager) {
        // 重放撤销必须在独立事务（REQUIRES_NEW）提交：随后抛 401 会让当前事务回滚
        org.springframework.transaction.support.TransactionTemplate revokeTx =
                new org.springframework.transaction.support.TransactionTemplate(txManager);
        revokeTx.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return new SessionTokenService(sessionRepository, securityRepository, tokenService, clock,
                revokeTx);
    }

    @Bean
    public AuthenticationService authenticationService(SecurityRepository repository,
                                                       PasswordHasher passwordHasher,
                                                       AccessTokenService tokenService,
                                                       Clock clock,
                                                       SessionTokenService sessionTokenService) {
        return new AuthenticationService(repository, passwordHasher, tokenService, clock,
                sessionTokenService);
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

    // ------------------------------------------------------------------ 角色 / 用户管理
    @Bean
    public RoleRepository roleRepository(RoleMapper mapper) {
        return new RoleRepositoryAdapter(mapper);
    }

    @Bean
    public RoleService roleService(RoleRepository repository) {
        return new RoleService(repository);
    }

    @Bean
    public UserRepository userRepository(UserMapper mapper) {
        return new UserRepositoryAdapter(mapper);
    }

    @Bean
    public UserService userService(UserRepository repository, PasswordHasher passwordHasher) {
        return new UserService(repository, passwordHasher);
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

    @Bean
    public ApprovalPolicyRepository approvalPolicyRepository(ApprovalPolicyMapper mapper) {
        return new ApprovalPolicyRepositoryAdapter(mapper);
    }

    @Bean
    public ApprovalPolicyService approvalPolicyService(ApprovalPolicyRepository repository,
                                                       IdGenerator idGenerator,
                                                       Clock clock) {
        return new ApprovalPolicyService(repository, idGenerator, clock);
    }

    @Bean
    public ApprovalRequestService approvalRequestService(ApprovalRepository repository,
                                                         ApprovalPolicyRepository policyRepository,
                                                         IdGenerator idGenerator,
                                                         Clock clock) {
        return new ApprovalRequestService(repository, policyRepository, idGenerator, clock);
    }

    // ------------------------------------------------------------------ 冻结 Manifest
    @Bean
    public ManifestRepository manifestRepository(ManifestMapper mapper) {
        return new ManifestRepositoryAdapter(mapper);
    }

    @Bean
    public ManifestQueryService manifestQueryService(ManifestRepository repository) {
        return new ManifestQueryService(repository);
    }

    // ------------------------------------------------------------------ 状态投影（M1.3）
    @Bean
    public RunProjectionRepository runProjectionRepository(RunProjectionMapper mapper) {
        return new RunProjectionRepositoryAdapter(mapper);
    }

    @Bean
    public RunStatusProjectionService runStatusProjectionService(RunProjectionRepository repository,
                                                                 IdGenerator idGenerator,
                                                                 Clock clock) {
        return new RunStatusProjectionService(repository, idGenerator, clock);
    }

    @Bean
    public RunBindingQuery runBindingQuery(RunProjectionRepository repository) {
        return new RunBindingQueryService(repository);
    }

    // ------------------------------------------------------------------ Usage 账本（M1.3）
    @Bean
    public UsageLedgerRepository usageLedgerRepository(UsageLedgerMapper mapper) {
        return new UsageLedgerRepositoryAdapter(mapper);
    }

    @Bean
    public UsageLedgerService usageLedgerService(UsageLedgerRepository repository,
                                                 IdGenerator idGenerator,
                                                 Clock clock) {
        return new UsageLedgerService(repository, idGenerator, clock);
    }

    @Bean
    public UsageMeasuredEventAdapter usageMeasuredEventAdapter(UsageLedgerService usageLedgerService,
                                                               RunBindingQuery runBindingQuery,
                                                               UsagePricingService usagePricingService) {
        return new UsageMeasuredEventAdapter(usageLedgerService, runBindingQuery, usagePricingService);
    }

    // ------------------------------------------------------------------ 计价 / 查询（M1.3 遗留补齐）
    @Bean
    public PriceVersionRepository priceVersionRepository(PriceVersionMapper mapper) {
        return new PriceVersionRepositoryAdapter(mapper);
    }

    @Bean
    public BillingChargeRepository billingChargeRepository(BillingChargeMapper mapper) {
        return new BillingChargeRepositoryAdapter(mapper);
    }

    @Bean
    public PriceVersionService priceVersionService(PriceVersionRepository repository,
                                                   IdGenerator idGenerator,
                                                   Clock clock) {
        return new PriceVersionService(repository, idGenerator, clock);
    }

    @Bean
    public UsagePricingService usagePricingService(PriceVersionRepository priceRepository,
                                                   BillingChargeRepository chargeRepository,
                                                   UsageLedgerRepository ledgerRepository,
                                                   IdGenerator idGenerator,
                                                   Clock clock) {
        return new UsagePricingService(priceRepository, chargeRepository, ledgerRepository,
                idGenerator, clock);
    }

    @Bean
    public UsageQueryService usageQueryService(UsageLedgerRepository ledgerRepository,
                                               UsagePricingService pricingService) {
        return new UsageQueryService(ledgerRepository, pricingService);
    }

    // ------------------------------------------------------------------ 预算 / 账单 / 账本更正（V019）
    @Bean
    public com.example.platform.billing.domain.budget.BudgetRepository budgetRepository(
            com.example.platform.billing.infrastructure.budget.BudgetMapper mapper) {
        return new com.example.platform.billing.infrastructure.budget.BudgetRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.billing.application.budget.BudgetService budgetService(
            com.example.platform.billing.domain.budget.BudgetRepository repository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.billing.application.budget.BudgetService(
                repository, idGenerator, clock);
    }

    @Bean
    public com.example.platform.billing.domain.bill.BillRepository billRepository(
            com.example.platform.billing.infrastructure.bill.BillMapper mapper) {
        return new com.example.platform.billing.infrastructure.bill.BillRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.billing.application.bill.BillReconciliationService
            billReconciliationService(
                    com.example.platform.billing.domain.bill.BillRepository repository,
                    AuditSink auditSink, IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.billing.application.bill.BillReconciliationService(
                repository, auditSink, idGenerator, clock);
    }

    @Bean
    public com.example.platform.billing.domain.correction.UsageCorrectionRepository
            usageCorrectionRepository(
                    com.example.platform.billing.infrastructure.correction.UsageCorrectionMapper mapper) {
        return new com.example.platform.billing.infrastructure.correction.UsageCorrectionRepositoryAdapter(
                mapper);
    }

    @Bean
    public com.example.platform.billing.application.correction.UsageCorrectionService
            usageCorrectionService(
                    com.example.platform.billing.domain.correction.UsageCorrectionRepository repository,
                    UsageLedgerRepository ledgerRepository, AuditSink auditSink,
                    IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.billing.application.correction.UsageCorrectionService(
                repository, ledgerRepository, auditSink, idGenerator, clock);
    }

    // ------------------------------------------------------------------ Inbox 基础设施组件（ARCH-002 §7.2）
    @Bean
    public InboxPort inboxPort(PlatformInboxMapper mapper) {
        return new PlatformInboxAdapter(mapper);
    }

    // ------------------------------------------------------------------ Outbox 基础设施组件（ARCH-002 §7.2；M2.1）
    @Bean
    public com.example.platform.common.outbox.OutboxPort outboxPort(
            com.example.platform.outbox.infrastructure.PlatformOutboxMapper mapper) {
        return new com.example.platform.outbox.infrastructure.PlatformOutboxAdapter(mapper);
    }

    @Bean
    public com.example.platform.task.domain.run.RunRepository runRepository(
            com.example.platform.task.infrastructure.run.RunCreateMapper mapper) {
        return new com.example.platform.task.infrastructure.run.RunRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.task.application.run.RunCreateService runCreateService(
            com.example.platform.task.domain.run.RunRepository runRepository,
            com.example.platform.task.domain.manifest.ManifestRepository manifestRepository,
            com.example.platform.common.outbox.OutboxPort outboxPort,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.task.application.run.RunCreateService(
                runRepository, manifestRepository, outboxPort, idGenerator, clock);
    }

    @Bean
    public com.example.platform.task.application.run.RunControlService runControlService(
            com.example.platform.task.domain.run.RunRepository runRepository,
            com.example.platform.task.domain.projection.RunProjectionRepository projectionRepository,
            com.example.platform.common.outbox.OutboxPort outboxPort, Clock clock) {
        return new com.example.platform.task.application.run.RunControlService(
                runRepository, projectionRepository, outboxPort, clock);
    }

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
            name = "platform.mq.enabled", havingValue = "true")
    public com.example.platform.common.outbox.MessagePublisher rocketMqMessagePublisher(
            @Value("${rocketmq.name-server:}") String nameServer,
            @Value("${platform.mq.commands-topic:platform.ai.commands}") String commandsTopic,
            @Value("${platform.mq.producer-group:java-platform-command-publisher}") String producerGroup) {
        return new com.example.platform.bootstrap.mq.RocketMqMessagePublisher(
                nameServer, commandsTopic.replace('.', '_'), producerGroup);
    }

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean(
            com.example.platform.common.outbox.MessagePublisher.class)
    public com.example.platform.common.outbox.MessagePublisher messagePublisher(
            @Value("${platform.python-engine.base-url:http://127.0.0.1:8090}") String pythonEngineBaseUrl,
            com.example.platform.common.service.ServiceAssertionSigner signer) {
        // 默认：受控 HTTP 投递（MQ 不可用时的兜底路径；platform.mq.enabled=true 时改用 MQ）
        return new com.example.platform.integration.infrastructure.http.CommandApiClient(
                pythonEngineBaseUrl, signer);
    }

    @Bean
    public com.example.platform.outbox.application.OutboxRelay outboxRelay(
            com.example.platform.common.outbox.OutboxPort outboxPort,
            com.example.platform.common.outbox.MessagePublisher messagePublisher,
            Clock clock,
            @Value("${platform.outbox.relay-id:java-outbox-relay}") String relayId) {
        return new com.example.platform.outbox.application.OutboxRelay(
                outboxPort, messagePublisher, clock, relayId);
    }

    // ------------------------------------------------------------------ 投影缺口对账（CONTRACT-008 §18；M1.3 遗留补齐）
    @Bean
    public com.example.platform.task.domain.projection.ProjectionReconciliationRepository
            projectionReconciliationRepository(RunProjectionMapper mapper) {
        return new com.example.platform.task.infrastructure.projection.ProjectionReconciliationAdapter(mapper);
    }

    @Bean
    public com.example.platform.common.service.ServiceAssertionSigner serviceAssertionSigner(
            ServiceIdentityVerifier verifier) {
        // 以 java-platform 服务身份签发断言（供 integration 调用 Python 内部 API）
        return (tenantId, ttlSeconds) -> verifier.sign("java-platform", tenantId, ttlSeconds);
    }

    @Bean
    public com.example.platform.task.domain.projection.ReconciliationFactSource reconciliationFactSource(
            @Value("${platform.python-engine.base-url:http://127.0.0.1:8090}") String pythonEngineBaseUrl,
            com.example.platform.common.service.ServiceAssertionSigner signer) {
        return new com.example.platform.integration.infrastructure.http.ReconciliationApiClient(
                pythonEngineBaseUrl, signer);
    }

    // ------------------------------------------------------------------ 事件续传 / SSE 代理（CONTRACT-008 §16；M2.2）
    @Bean
    public com.example.platform.task.domain.projection.ExecutionEventSource executionEventSource(
            @Value("${platform.python-engine.base-url:http://127.0.0.1:8090}") String pythonEngineBaseUrl,
            com.example.platform.common.service.ServiceAssertionSigner signer) {
        return new com.example.platform.integration.infrastructure.http.ExecutionEventApiClient(
                pythonEngineBaseUrl, signer);
    }

    @Bean
    public com.example.platform.task.application.projection.RunEventProxyService runEventProxyService(
            com.example.platform.task.domain.projection.RunProjectionRepository projectionRepository,
            com.example.platform.task.domain.projection.ExecutionEventSource eventSource) {
        return new com.example.platform.task.application.projection.RunEventProxyService(
                projectionRepository, eventSource);
    }

    @Bean
    public com.example.platform.task.application.projection.ProjectionReconciliationService
            projectionReconciliationService(
                    com.example.platform.task.domain.projection.ProjectionReconciliationRepository repository,
                    com.example.platform.task.domain.projection.ReconciliationFactSource factSource,
                    RunStatusProjectionService projectionService,
                    Clock clock) {
        return new com.example.platform.task.application.projection.ProjectionReconciliationService(
                repository, factSource, projectionService, clock);
    }

    // ------------------------------------------------------------------ 运行期事件（M1.3：登记 + 分发）
    @Bean
    public RuntimeEventService runtimeEventService(InboxPort inbox,
                                                   java.util.List<RuntimeEventProcessor> processors,
                                                   Clock clock) {
        return new RuntimeEventService(inbox, processors, clock);
    }

    // ------------------------------------------------------------------ 秘密租约
    @Bean
    public SecretLeaseRepository secretLeaseRepository(SecretLeaseMapper mapper) {
        return new SecretLeaseRepositoryAdapter(mapper);
    }

    // ------------------------------------------------------------------ Provider / Model 配置管理（M3.1）
    @Bean
    public com.example.platform.model.domain.provider.ProviderRepository providerRepository(
            com.example.platform.model.infrastructure.provider.ProviderMapper mapper) {
        return new com.example.platform.model.infrastructure.provider.ProviderRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.model.application.provider.ProviderService providerService(
            com.example.platform.model.domain.provider.ProviderRepository repository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.model.application.provider.ProviderService(
                repository, idGenerator, clock);
    }

    @Bean
    public com.example.platform.model.application.provider.ModelService modelService(
            com.example.platform.model.domain.provider.ProviderRepository repository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.model.application.provider.ModelService(
                repository, idGenerator, clock);
    }

    @Bean
    public com.example.platform.model.domain.provider.ApiKeyRepository apiKeyRepository(
            com.example.platform.model.infrastructure.provider.ApiKeyMapper mapper) {
        return new com.example.platform.model.infrastructure.provider.ApiKeyRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.model.application.provider.ApiKeyService apiKeyService(
            com.example.platform.model.domain.provider.ApiKeyRepository apiKeyRepository,
            com.example.platform.model.domain.provider.ProviderRepository providerRepository,
            SecretDecryptor secretDecryptor,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.model.application.provider.ApiKeyService(
                apiKeyRepository, providerRepository, secretDecryptor, idGenerator, clock);
    }

    // ------------------------------------------------------------------ Prompt 配置管理（M3.2）
    @Bean
    public com.example.platform.prompt.domain.prompt.PromptRepository promptRepository(
            com.example.platform.prompt.infrastructure.prompt.PromptMapper mapper) {
        return new com.example.platform.prompt.infrastructure.prompt.PromptRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.prompt.application.PromptService promptService(
            com.example.platform.prompt.domain.prompt.PromptRepository repository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.prompt.application.PromptService(
                repository, idGenerator, clock);
    }

    // -------------------------------------------------------- 知识库与文档（M4.1）
    @Bean
    public com.example.platform.knowledge.domain.KnowledgeRepository knowledgeRepository(
            com.example.platform.knowledge.infrastructure.KnowledgeMapper mapper) {
        return new com.example.platform.knowledge.infrastructure.KnowledgeRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.knowledge.application.KnowledgeBaseService knowledgeBaseService(
            com.example.platform.knowledge.domain.KnowledgeRepository repository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.knowledge.application.KnowledgeBaseService(
                repository, idGenerator, clock);
    }

    @Bean
    public com.example.platform.knowledge.application.DocumentService documentService(
            com.example.platform.knowledge.domain.KnowledgeRepository repository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.knowledge.application.DocumentService(
                repository, idGenerator, clock);
    }

    // ------------------------------------------------- Agent / Tool 配置（M5.1）
    @Bean
    public com.example.platform.tool.domain.tool.ToolRepository toolRepository(
            com.example.platform.tool.infrastructure.tool.ToolMapper mapper) {
        return new com.example.platform.tool.infrastructure.tool.ToolRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.tool.application.tool.ToolService toolService(
            com.example.platform.tool.domain.tool.ToolRepository repository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.tool.application.tool.ToolService(
                repository, idGenerator, clock);
    }

    @Bean
    public com.example.platform.agent.domain.agent.AgentRepository agentRepository(
            com.example.platform.agent.infrastructure.AgentMapper mapper) {
        return new com.example.platform.agent.infrastructure.AgentRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.agent.application.AgentService agentService(
            com.example.platform.agent.domain.agent.AgentRepository repository,
            com.example.platform.tool.domain.tool.ToolRepository toolRepository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.agent.application.AgentService(
                repository, toolRepository, idGenerator, clock);
    }

    // ------------------------------------------------------- Workflow 配置（M6.1）
    @Bean
    public com.example.platform.workflow.domain.WorkflowRepository workflowRepository(
            com.example.platform.workflow.infrastructure.WorkflowMapper mapper) {
        return new com.example.platform.workflow.infrastructure.WorkflowRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.workflow.application.WorkflowService workflowService(
            com.example.platform.workflow.domain.WorkflowRepository repository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.workflow.application.WorkflowService(
                repository, idGenerator, clock);
    }

    // ------------------------------------------------------ 评测治理（M7.1）
    @Bean
    public com.example.platform.evaluation.domain.EvaluationRepository evaluationRepository(
            com.example.platform.evaluation.infrastructure.EvaluationMapper mapper) {
        return new com.example.platform.evaluation.infrastructure.EvaluationRepositoryAdapter(
                mapper);
    }

    @Bean
    public com.example.platform.evaluation.application.EvaluationDatasetService
            evaluationDatasetService(
            com.example.platform.evaluation.domain.EvaluationRepository repository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.evaluation.application.EvaluationDatasetService(
                repository, idGenerator, clock);
    }

    @Bean
    public com.example.platform.evaluation.application.EvaluationJobService
            evaluationJobService(
            com.example.platform.evaluation.domain.EvaluationRepository repository,
            IdGenerator idGenerator, Clock clock,
            com.example.platform.evaluation.domain.EvaluationGateway evaluationGateway) {
        com.example.platform.evaluation.application.EvaluationJobService service =
                new com.example.platform.evaluation.application.EvaluationJobService(
                        repository, idGenerator, clock);
        service.setGateway(evaluationGateway);
        return service;
    }

    // ------------------------------------------------ 文件保留与删除（M6.2）
    @Bean
    public com.example.platform.file.domain.FileRepository fileRepository(
            com.example.platform.file.infrastructure.FileMapper mapper) {
        return new com.example.platform.file.infrastructure.FileRepositoryAdapter(mapper);
    }

    @Bean
    public com.example.platform.file.application.FileLifecycleService fileLifecycleService(
            com.example.platform.file.domain.FileRepository repository,
            IdGenerator idGenerator, Clock clock) {
        return new com.example.platform.file.application.FileLifecycleService(
                repository, idGenerator, clock);
    }

    @Bean
    public SecretDecryptor secretDecryptor(@Value("${platform.security.kek:}") String kekBase64) {
        return new AesGcmSecretDecryptor(kekBase64);
    }

    @Bean
    public SecretLeaseService secretLeaseService(SecretLeaseRepository repository,
                                                 SecretDecryptor decryptor, Clock clock) {
        return new SecretLeaseService(repository, decryptor, clock);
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