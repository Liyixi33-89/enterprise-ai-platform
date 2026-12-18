package com.example.platform.tool.application.approval;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.approval.ApprovalPolicy;
import com.example.platform.tool.domain.approval.ApprovalPolicyInsert;
import com.example.platform.tool.domain.approval.ApprovalPolicyRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ApprovalPolicyService 单元测试（DB-008 §6）。
 */
class ApprovalPolicyServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final long TENANT = 100001L;

    private static final class FakeRepo implements ApprovalPolicyRepository {
        final Map<Long, ApprovalPolicy> rows = new LinkedHashMap<>();
        long seq = 1;
        long idSeq = 7001;

        @Override
        public Optional<ApprovalPolicy> findById(long tenantId, long policyId) {
            return Optional.ofNullable(rows.get(policyId));
        }

        @Override
        public List<ApprovalPolicy> list(long tenantId, int limit, int offset) {
            return rows.values().stream().skip(offset).limit(limit).toList();
        }

        @Override
        public long count(long tenantId) {
            return rows.size();
        }

        @Override
        public Optional<ApprovalPolicy> findLatestPublished(long tenantId, String policyCode) {
            return rows.values().stream().filter(p -> p.policyCode().equals(policyCode)
                    && "PUBLISHED".equals(p.status())).findFirst();
        }

        @Override
        public int maxVersion(long tenantId, String policyCode) {
            return rows.values().stream().filter(p -> p.policyCode().equals(policyCode))
                    .mapToInt(ApprovalPolicy::policyVersion).max().orElse(0);
        }

        @Override
        public long insert(ApprovalPolicyInsert i) {
            long id = i.id();
            rows.put(id, new ApprovalPolicy(id, i.tenantId(), i.policyCode(), i.policyName(),
                    i.policyVersion(), i.riskLevel(), i.approvalMode(), i.approvalConfigJson(),
                    i.status(), i.effectiveAt(), i.expiredAt(), 0L));
            return id;
        }

        @Override
        public int updateStatus(long tenantId, long policyId, String expectedStatus, String newStatus) {
            ApprovalPolicy old = rows.get(policyId);
            if (old == null || !old.status().equals(expectedStatus)) {
                return 0;
            }
            rows.put(policyId, new ApprovalPolicy(policyId, old.tenantId(), old.policyCode(),
                    old.policyName(), old.policyVersion(), old.riskLevel(), old.approvalMode(),
                    old.approvalConfigJson(), newStatus, old.effectiveAt(), old.expiredAt(),
                    old.rowVersion() + 1));
            return 1;
        }
    }

    private static ApprovalPolicyService service(FakeRepo repo) {
        return new ApprovalPolicyService(repo, () -> ++repo.idSeq, CLOCK);
    }

    private static ApprovalPolicyService.CreatePolicyCommand cmd() {
        return new ApprovalPolicyService.CreatePolicyCommand(
                "HIGH_TOOL_APPROVAL", "高风险工具审批策略", "HIGH", "SINGLE", "{}", null, null);
    }

    @Test
    void 创建策略版本号自增且初始DRAFT() {
        FakeRepo repo = new FakeRepo();
        ApprovalPolicyService svc = service(repo);
        ApprovalPolicy first = svc.create(TENANT, cmd());
        ApprovalPolicy second = svc.create(TENANT, cmd());

        assertEquals(1, first.policyVersion());
        assertEquals(2, second.policyVersion());
        assertEquals("DRAFT", first.status());
        assertTrue(repo.rows.size() == 2);
    }

    @Test
    void 发布策略DRAFT转PUBLISHED且已发布不可再发布() {
        FakeRepo repo = new FakeRepo();
        ApprovalPolicyService svc = service(repo);
        ApprovalPolicy created = svc.create(TENANT, cmd());

        ApprovalPolicy published = svc.publish(TENANT, created.id());
        assertEquals("PUBLISHED", published.status());

        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.publish(TENANT, created.id()));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, ex.code());
    }

    @Test
    void 非法风险等级或审批模式返回400() {
        FakeRepo repo = new FakeRepo();
        ApprovalPolicyService svc = service(repo);
        assertThrows(PlatformException.class, () -> svc.create(TENANT,
                new ApprovalPolicyService.CreatePolicyCommand("X", "n", "EXTREME", "SINGLE",
                        "{}", null, null)));
        assertThrows(PlatformException.class, () -> svc.create(TENANT,
                new ApprovalPolicyService.CreatePolicyCommand("X", "n", "HIGH", "ALL",
                        "{}", null, null)));
        assertThrows(PlatformException.class, () -> svc.create(TENANT,
                new ApprovalPolicyService.CreatePolicyCommand("", "n", "HIGH", "SINGLE",
                        "{}", null, null)));
    }

    @Test
    void 生效与失效时间倒挂返回400() {
        FakeRepo repo = new FakeRepo();
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).create(TENANT, new ApprovalPolicyService.CreatePolicyCommand(
                        "X", "n", "HIGH", "SINGLE", "{}",
                        NOW, NOW.minusSeconds(1))));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void 策略不存在返回404() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(new FakeRepo()).get(TENANT, 999L));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, ex.code());
    }
}