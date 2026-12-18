package com.example.platform.tenant.application;

import com.example.platform.common.audit.AuditEvent;
import com.example.platform.common.audit.AuditSink;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tenant.domain.NewTenant;
import com.example.platform.tenant.domain.Tenant;
import com.example.platform.tenant.domain.TenantRepository;
import com.example.platform.tenant.domain.TenantStatus;
import com.example.platform.tenant.domain.TenantType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 租户创建用例测试（TenantService）。
 *
 * <p>覆盖：创建成功（初始 PENDING + policy 默认 {} + createdBy 记录 + 审计事件 +
 * 调用默认配置初始化）、重复 code → 409 TENANT_ALREADY_EXISTS、初始化失败时异常上抛
 * （事务回滚由 @Transactional 负责，不留下 ACTIVE 租户）。
 */
class TenantServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T02:00:00Z");

    /** 内存版 TenantRepository。 */
    private static final class FakeRepo implements TenantRepository {
        final Map<Long, Tenant> byId = new LinkedHashMap<>();
        final List<String> provisioned = new ArrayList<>();
        long seq = 1;

        @Override
        public boolean existsByCode(String code) {
            return byId.values().stream().anyMatch(t -> t.code().equals(code));
        }

        @Override
        public Optional<Tenant> findByCode(String code) {
            return byId.values().stream().filter(t -> t.code().equals(code)).findFirst();
        }

        @Override
        public Optional<Tenant> findById(long id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public long insert(NewTenant n) {
            long id = seq++;
            byId.put(id, new Tenant(id, n.code(), n.name(), n.contactName(), n.contactEmail(),
                    n.tenantType(), n.defaultTimezone(), n.createdBy(), TenantStatus.PENDING,
                    n.policyJson(), 0L, NOW, NOW, 0L));
            return id;
        }

        @Override
        public List<Tenant> findAll(int limit, int offset) {
            return byId.values().stream().skip(offset).limit(limit).toList();
        }

        @Override
        public long count() {
            return byId.size();
        }
    }

    private static final class FakeProvisioner implements TenantProvisioner {
        final List<Long> provisioned = new ArrayList<>();
        boolean fail;

        @Override
        public void provisionDefaultConfig(long tenantId, String tenantCode) {
            if (fail) {
                throw new IllegalStateException("default config init failed");
            }
            provisioned.add(tenantId);
        }
    }

    private static NewTenant newTenant(String code) {
        return new NewTenant(code, "新租户", "张三", "admin@acme.example.com",
                TenantType.ENTERPRISE, "Asia/Shanghai", 9L, null);
    }

    @Test
    void 创建租户初始状态为PENDING并初始化默认配置() {
        FakeRepo repo = new FakeRepo();
        FakeProvisioner provisioner = new FakeProvisioner();
        List<AuditEvent> audits = new ArrayList<>();
        AuditSink sink = audits::add;
        var service = new TenantService(repo, provisioner, sink);

        Tenant created = service.create(newTenant("acme-new-001"));

        assertEquals(TenantStatus.PENDING, created.status());
        assertEquals("{}", created.policyJson());
        assertEquals(9L, created.createdBy());
        assertEquals(TenantType.ENTERPRISE, created.tenantType());
        assertEquals(List.of(created.id()), provisioner.provisioned, "应调用默认配置初始化");
        assertEquals(1, audits.size());
        assertEquals("tenant:create", audits.get(0).actionCode());
        assertEquals("TENANT_CREATED", audits.get(0).eventType());
        assertEquals(String.valueOf(created.id()), audits.get(0).resourceId());
        assertNotNull(audits.get(0).occurredAt());
    }

    @Test
    void 重复租户标识返回409() {
        FakeRepo repo = new FakeRepo();
        var service = new TenantService(repo, new FakeProvisioner(), e -> { });
        service.create(newTenant("acme-a"));

        PlatformException ex = assertThrows(PlatformException.class,
                () -> service.create(newTenant("acme-a")));
        assertEquals(ErrorCode.TENANT_ALREADY_EXISTS, ex.code());
        assertEquals(409, ex.httpStatus());
    }

    @Test
    void 默认配置初始化失败时抛出异常不回传成功() {
        FakeRepo repo = new FakeRepo();
        FakeProvisioner provisioner = new FakeProvisioner();
        provisioner.fail = true;
        var service = new TenantService(repo, provisioner, e -> { });

        assertThrows(IllegalStateException.class, () -> service.create(newTenant("acme-fail")));
    }

    @Test
    void 查询不存在返回空() {
        var service = new TenantService(new FakeRepo(), new FakeProvisioner(), e -> { });
        assertEquals(Optional.empty(), service.findById(999L));
        assertEquals(Optional.empty(), service.findByCode("nope"));
    }

    @Test
    void 列表分页返回总数() {
        FakeRepo repo = new FakeRepo();
        var service = new TenantService(repo, new FakeProvisioner(), e -> { });
        service.create(newTenant("acme-1"));
        service.create(newTenant("acme-2"));
        var page = service.list(1, 20);
        assertEquals(2, page.total());
        assertEquals(2, page.items().size());
    }
}