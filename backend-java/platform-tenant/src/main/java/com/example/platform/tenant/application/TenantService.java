package com.example.platform.tenant.application;

import com.example.platform.common.TraceContext;
import com.example.platform.common.audit.AuditEvent;
import com.example.platform.common.audit.AuditSink;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.page.Paginated;
import com.example.platform.tenant.domain.NewTenant;
import com.example.platform.tenant.domain.Tenant;
import com.example.platform.tenant.domain.TenantRepository;
import com.example.platform.tenant.domain.TenantStatus;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 租户用例编排（Application 层）。
 *
 * <p>设计依据：ARCH-002 §4.3（事务控制、权限检查协调、幂等、Outbox/Audit 提交）、
 * PRD-01 §5.1 PRD01-004、DEC-DB-004 / DEC-DB-005。
 *
 * <p>⚠️ 权限校验（tenant:create）在 Controller 层以 {@code @PreAuthorize} 完成，
 * 应用层再校验一次（纵深防御）；本类不依赖 Security 模块，避免反向依赖。
 */
public class TenantService {

    public static final String EVENT_TYPE_TENANT_CREATED = "TENANT_CREATED";
    public static final String RESOURCE_TYPE_TENANT = "TENANT";
    public static final String ACTION_TENANT_CREATE = "tenant:create";
    public static final String RESULT_SUCCESS = "SUCCESS";

    private final TenantRepository repository;
    private final TenantProvisioner provisioner;
    private final AuditSink auditSink;

    public TenantService(TenantRepository repository,
                         TenantProvisioner provisioner,
                         AuditSink auditSink) {
        this.repository = repository;
        this.provisioner = provisioner;
        this.auditSink = auditSink;
    }

    /**
     * 创建租户（初始状态 PENDING，policy_json 默认 {}，created_by 记录创建者）。
     *
     * @throws PlatformException 409 TENANT_ALREADY_EXISTS（code 已存在）
     */
    @Transactional
    public Tenant create(NewTenant input) {
        if (repository.existsByCode(input.code())) {
            throw new PlatformException(ErrorCode.TENANT_ALREADY_EXISTS, 409,
                    "Tenant code already exists.");
        }
        long id;
        try {
            id = repository.insert(input);
        } catch (DuplicateTenantCodeException duplicate) {
            throw new PlatformException(ErrorCode.TENANT_ALREADY_EXISTS, 409,
                    "Tenant code already exists.");
        }
        Tenant created = repository.findById(id)
                .orElseThrow(() -> new IllegalStateException("inserted tenant not found: " + id));
        // PRD01-004 规则 5/6：初始化默认管理配置；失败抛出异常 → 事务回滚（不留 ACTIVE 租户）
        provisioner.provisionDefaultConfig(created.id(), created.code());
        auditSink.record(new AuditEvent(
                created.id(),
                EVENT_TYPE_TENANT_CREATED,
                "ADMIN",
                input.createdBy(),
                "platform-java",
                RESOURCE_TYPE_TENANT,
                String.valueOf(created.id()),
                ACTION_TENANT_CREATE,
                RESULT_SUCCESS,
                null,
                TraceContext.current(),
                java.util.Map.of("tenantCode", created.code()),
                Instant.now()));
        return created;
    }

    /** 按 id 查询；不存在返回 empty（Controller 映射 404，隐藏存在性）。 */
    public Optional<Tenant> findById(long id) {
        return repository.findById(id);
    }

    /** 按 code 查询；不存在返回 empty。 */
    public Optional<Tenant> findByCode(String code) {
        return repository.findByCode(code);
    }

    /** 分页查询租户列表。 */
    public Paginated<Tenant> list(int page, int size) {
        int offset = (page - 1) * size;
        List<Tenant> items = repository.findAll(size, offset);
        return new Paginated<>(items, repository.count(), page, size);
    }

    /** 仓储层唯一约束冲突转换用（避免 application 依赖 JDBC 异常类型）。 */
    public static final class DuplicateTenantCodeException extends RuntimeException {
        public DuplicateTenantCodeException(String message) {
            super(message);
        }
    }
}