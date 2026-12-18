package com.example.platform.tenant.infrastructure;

import com.example.platform.tenant.application.TenantService;
import com.example.platform.tenant.domain.NewTenant;
import com.example.platform.tenant.domain.Tenant;
import com.example.platform.tenant.domain.TenantRepository;
import com.example.platform.tenant.domain.TenantStatus;
import com.example.platform.tenant.domain.TenantType;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * {@link TenantRepository} 的 MyBatis 实现（Infrastructure 层）。
 *
 * <p>⚠️ 唯一约束冲突（23505 / uk_sys_tenant_code）转换为
 * {@link TenantService.DuplicateTenantCodeException}，由应用层映射为 409 TENANT_ALREADY_EXISTS。
 */
public class TenantRepositoryAdapter implements TenantRepository {

    private final TenantMapper mapper;

    public TenantRepositoryAdapter(TenantMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean existsByCode(String code) {
        return mapper.countByCode(code) > 0;
    }

    @Override
    public Optional<Tenant> findByCode(String code) {
        return Optional.ofNullable(mapper.findByCode(code)).map(TenantRepositoryAdapter::toDomain);
    }

    @Override
    public Optional<Tenant> findById(long id) {
        return Optional.ofNullable(mapper.findById(id)).map(TenantRepositoryAdapter::toDomain);
    }

    @Override
    public long insert(NewTenant tenant) {
        TenantMapper.TenantInsert row = new TenantMapper.TenantInsert();
        row.setCode(tenant.code());
        row.setName(tenant.name());
        row.setContactName(tenant.contactName());
        row.setContactEmail(tenant.contactEmail());
        row.setTenantType(tenant.tenantType().name());
        row.setDefaultTimezone(tenant.defaultTimezone());
        row.setCreatedBy(tenant.createdBy());
        row.setPolicyJson(tenant.policyJson());
        try {
            mapper.insert(row);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new TenantService.DuplicateTenantCodeException("duplicate tenant code: " + tenant.code());
            }
            throw ex;
        }
        if (row.getId() == null) {
            throw new IllegalStateException("generated tenant id was not returned");
        }
        return row.getId();
    }

    @Override
    public List<Tenant> findAll(int limit, int offset) {
        return mapper.findAll(limit, offset).stream().map(TenantRepositoryAdapter::toDomain).toList();
    }

    @Override
    public long count() {
        return mapper.count();
    }

    private static boolean isUniqueViolation(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private static Tenant toDomain(TenantMapper.TenantRow row) {
        return new Tenant(
                row.getId() == null ? 0L : row.getId(),
                row.getCode(),
                row.getName(),
                row.getContactName(),
                row.getContactEmail(),
                TenantType.valueOf(row.getTenantType()),
                row.getDefaultTimezone(),
                row.getCreatedBy() == null ? 0L : row.getCreatedBy(),
                TenantStatus.valueOf(row.getStatus()),
                row.getPolicyJson() == null ? "{}" : row.getPolicyJson(),
                row.getAuthorizationEpoch() == null ? 0L : row.getAuthorizationEpoch(),
                row.getCreatedAt(),
                row.getUpdatedAt(),
                row.getRowVersion() == null ? 0L : row.getRowVersion());
    }
}