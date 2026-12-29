package com.example.platform.tool.application.approval;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.approval.ApprovalConsumption;
import com.example.platform.tool.domain.approval.ApprovalDecision;
import com.example.platform.tool.domain.approval.ApprovalPolicy;
import com.example.platform.tool.domain.approval.ApprovalPolicyInsert;
import com.example.platform.tool.domain.approval.ApprovalPolicyRepository;
import com.example.platform.tool.domain.approval.ApprovalRecord;
import com.example.platform.tool.domain.approval.ApprovalRepository;
import com.example.platform.tool.domain.approval.ApprovalRequestRecord;
import com.example.platform.tool.domain.approval.ApprovalStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * ApprovalRequestService 单元测试（CONTRACT-010 §14.2；ADR-207 §6）。
 */
class ApprovalRequestServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final long TENANT = 100001L;
    private static final String HASH = "a".repeat(64);
    private static final IdGenerator IDS = () -> 9001L;

    private static final class FakeApprovalRepo implements ApprovalRepository {
        final Map<Long, ApprovalRecord> byId = new LinkedHashMap<>();

        @Override
        public Optional<ApprovalRecord> lockById(long tenantId, long approvalId) {
            return Optional.ofNullable(byId.get(approvalId));
        }

        @Override
        public Optional<ApprovalRecord> findById(long tenantId, long approvalId) {
            return Optional.ofNullable(byId.get(approvalId));
        }

        @Override
        public java.util.List<ApprovalRecord> listByRun(long tenantId, long runId) {
            return byId.values().stream().filter(r -> r.runId() == runId).toList();
        }

        @Override
        public void insertApproval(ApprovalRequestRecord r) {
            byId.put(r.id(), new ApprovalRecord(r.id(), r.tenantId(), r.approvalCode(), r.runId(),
                    r.taskId(), r.requesterUserId(), r.toolId(), r.toolVersionId(), r.policyId(),
                    r.policyVersion(), r.actionCode(), r.inputHash(), ApprovalStatus.PENDING,
                    r.expiresAt(), 0L));
        }

        @Override
        public Optional<ApprovalConsumption> findConsumptionByApproval(long tenantId, long approvalId) {
            return Optional.empty();
        }

        @Override
        public int casConsume(long tenantId, long approvalId) {
            return 0;
        }

        @Override
        public void insertConsumption(ApprovalConsumptionInsert insertion) {
        }

        @Override
        public int markExpired(long tenantId, long approvalId) {
            return 0;
        }

        @Override
        public int casDecide(long tenantId, long approvalId, String targetStatus) {
            return 0;
        }

        @Override
        public boolean hasDecision(long tenantId, long approvalId, long approverUserId) {
            return false;
        }

        @Override
        public void insertDecision(ApprovalDecisionInsert insertion) {
        }
    }

    private static final class FakePolicyRepo implements ApprovalPolicyRepository {
        ApprovalPolicy policy;

        @Override
        public Optional<ApprovalPolicy> findById(long tenantId, long policyId) {
            return policy != null && policy.id() == policyId ? Optional.of(policy) : Optional.empty();
        }

        @Override
        public List<ApprovalPolicy> list(long tenantId, int limit, int offset) {
            return List.of();
        }

        @Override
        public long count(long tenantId) {
            return 0;
        }

        @Override
        public Optional<ApprovalPolicy> findLatestPublished(long tenantId, String policyCode) {
            return Optional.empty();
        }

        @Override
        public int maxVersion(long tenantId, String policyCode) {
            return 0;
        }

        @Override
        public long insert(ApprovalPolicyInsert insertion) {
            return 0;
        }

        @Override
        public int updateStatus(long tenantId, long policyId, String expectedStatus, String newStatus) {
            return 0;
        }
    }

    private static ApprovalPolicy policy(String status) {
        return new ApprovalPolicy(500L, TENANT, "P", "n", 3, "HIGH", "SINGLE", "{}", status,
                null, null, 0L);
    }

    private static ApprovalRequestService.CreateApprovalCommand cmd() {
        return new ApprovalRequestService.CreateApprovalCommand(
                "100004", null, "100002", "50001", "50002", "500", "tool.invoke", HASH,
                "{}", "{}", 600L);
    }

    private static ApprovalRequestService service(FakeApprovalRepo ar, FakePolicyRepo pr) {
        return new ApprovalRequestService(ar, pr, IDS, CLOCK);
    }

    @Test
    void 创建审批PENDING并绑定策略版本() {
        FakeApprovalRepo ar = new FakeApprovalRepo();
        FakePolicyRepo pr = new FakePolicyRepo();
        pr.policy = policy("PUBLISHED");

        ApprovalRecord created = service(ar, pr).create(TENANT, cmd());

        assertNotNull(created);
        assertEquals(ApprovalStatus.PENDING, created.status());
        assertEquals(3, created.policyVersion());
        assertEquals(500L, created.policyId());
        assertEquals(HASH, created.inputHash());
        assertEquals(NOW.plusSeconds(600), created.expiresAt());
        assertEquals(9001L, created.id());
    }

    @Test
    void 策略未发布返回409() {
        FakeApprovalRepo ar = new FakeApprovalRepo();
        FakePolicyRepo pr = new FakePolicyRepo();
        pr.policy = policy("DRAFT");
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(ar, pr).create(TENANT, cmd()));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, ex.code());
    }

    @Test
    void 策略不存在返回404() {
        FakeApprovalRepo ar = new FakeApprovalRepo();
        FakePolicyRepo pr = new FakePolicyRepo();
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(ar, pr).create(TENANT, cmd()));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, ex.code());
    }

    @Test
    void inputHash非64位hex返回400() {
        FakeApprovalRepo ar = new FakeApprovalRepo();
        FakePolicyRepo pr = new FakePolicyRepo();
        pr.policy = policy("PUBLISHED");
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(ar, pr).create(TENANT, new ApprovalRequestService.CreateApprovalCommand(
                        "100004", null, "100002", "50001", "50002", "500", "tool.invoke",
                        "NOT-A-HASH", "{}", "{}", 600L)));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void 非法字段返回400() {
        FakeApprovalRepo ar = new FakeApprovalRepo();
        FakePolicyRepo pr = new FakePolicyRepo();
        pr.policy = policy("PUBLISHED");
        ApprovalRequestService svc = service(ar, pr);
        // runId 非法
        assertThrows(PlatformException.class, () -> svc.create(TENANT,
                new ApprovalRequestService.CreateApprovalCommand(
                        "abc", null, "100002", "50001", "50002", "500", "tool.invoke",
                        HASH, "{}", "{}", 600L)));
        // policyId 非正整数
        assertThrows(PlatformException.class, () -> svc.create(TENANT,
                new ApprovalRequestService.CreateApprovalCommand(
                        "100004", null, "100002", "50001", "50002", "0", "tool.invoke",
                        HASH, "{}", "{}", 600L)));
        // ttl 超上限
        assertThrows(PlatformException.class, () -> svc.create(TENANT,
                new ApprovalRequestService.CreateApprovalCommand(
                        "100004", null, "100002", "50001", "50002", "500", "tool.invoke",
                        HASH, "{}", "{}", 99999L)));
    }
}